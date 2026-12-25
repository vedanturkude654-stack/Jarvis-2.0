package com.jarvis.assistant.planner

import android.net.Uri
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.live.ToolDeclarations
import com.jarvis.assistant.service.ServiceLogBuffer
import com.jarvis.assistant.tools.ToolOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class AgentGoalResult(
    val ok: Boolean,
    val summary: String,
    val stepsExecuted: Int,
    val needsConfirmation: Boolean = false,
    val confirmationPrompt: String? = null,
    val error: String? = null
)

/**
 * Autonomous multi-step ReAct task runner powered by Gemini REST function calling.
 * Completes complex goals end-to-end in a single prompt without stopping after every step
 * to ask the user what to do next, while enforcing every SafetyPolicy guard and live UI progress.
 */
class AgentTaskRunner(
    private val preferences: JarvisPreferences,
    private val planner: TaskPlanner,
    private val executeTool: suspend (name: String, args: JsonObject) -> ToolOutcome,
    private val onStatusHint: (String) -> Unit = {},
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {

    suspend fun runGoal(goal: String, userConfirmed: Boolean = false): AgentGoalResult =
        withContext(Dispatchers.IO) {
            val cleanGoal = goal.trim()
            if (cleanGoal.isBlank()) {
                return@withContext AgentGoalResult(false, "No goal provided.", 0, error = "empty_goal")
            }
            val apiKey = preferences.getApiKey()
            if (apiKey.isNullOrBlank()) {
                return@withContext AgentGoalResult(
                    ok = false,
                    summary = "Add your Gemini API key in Settings to run multi-step tasks.",
                    stepsExecuted = 0,
                    error = "missing_api_key"
                )
            }

            planner.reset()
            val stepLabels = mutableListOf<String>()
            planner.beginPlan(cleanGoal, listOf("Planning steps..."))
            ServiceLogBuffer.log("agent", "start goal=\"${cleanGoal.take(80)}\"")

            val contents = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty(
                                "text",
                                buildString {
                                    append("Complete this goal completely end-to-end without stopping early:\n")
                                    append(cleanGoal)
                                    if (userConfirmed) {
                                        append("\n(The user has explicitly confirmed performing this action.)")
                                    }
                                }
                            )
                        })
                    })
                })
            }

            val tools = buildAgentToolsArray()
            var stepsExecuted = 0
            var lastTextReply = ""
            var consecutiveErrors = 0

            for (turn in 0 until MAX_AGENT_TURNS) {
                if (planner.isCancelled()) {
                    planner.cancel()
                    return@withContext AgentGoalResult(false, "Cancelled.", stepsExecuted, error = "cancelled")
                }

                val modelObj = callPlannerModel(apiKey, contents, tools)
                    ?: run {
                        consecutiveErrors++
                        if (consecutiveErrors >= 2) {
                            val msg = "Planner connection failed after $stepsExecuted steps."
                            planner.finishPlan(msg)
                            return@withContext AgentGoalResult(false, msg, stepsExecuted, error = "planner_network_error")
                        }
                        delay(500)
                        continue
                    }
                consecutiveErrors = 0

                val parts = modelObj.getAsJsonArray("parts") ?: JsonArray()
                // Append model turn verbatim to preserve functionCall / thought signatures.
                contents.add(JsonObject().apply {
                    addProperty("role", "model")
                    add("parts", parts)
                })

                val functionCalls = mutableListOf<JsonObject>()
                val textParts = mutableListOf<String>()
                parts.forEach { el ->
                    val obj = el.asJsonObject
                    if (obj.has("functionCall")) {
                        functionCalls.add(obj.getAsJsonObject("functionCall"))
                    } else if (obj.has("text")) {
                        val t = obj.get("text")?.asString?.trim().orEmpty()
                        if (t.isNotEmpty()) textParts.add(t)
                    }
                }
                if (textParts.isNotEmpty()) {
                    lastTextReply = textParts.joinToString(" ").trim()
                }

                // If the model replied with plain text and no more tool calls, we're done.
                if (functionCalls.isEmpty()) {
                    val summary = lastTextReply.ifBlank { "Done." }.take(180)
                    planner.finishPlan(summary)
                    ServiceLogBuffer.log("agent", "finished in $stepsExecuted steps: $summary")
                    return@withContext AgentGoalResult(true, summary, stepsExecuted)
                }

                val responseParts = JsonArray()
                for (call in functionCalls) {
                    if (planner.isCancelled()) {
                        planner.cancel()
                        return@withContext AgentGoalResult(false, "Cancelled.", stepsExecuted, error = "cancelled")
                    }

                    val name = call.get("name")?.asString?.trim().orEmpty()
                    val args = call.getAsJsonObject("args") ?: JsonObject()
                    if (userConfirmed && (name == "tap" || name == "call_contact")) {
                        args.addProperty("user_confirmed", true)
                    }

                    if (name == "task_done") {
                        val summary = args.get("summary")?.asString?.trim()?.ifEmpty { "Task complete." }
                            ?: "Task complete."
                        planner.finishPlan(summary)
                        ServiceLogBuffer.log("agent", "task_done after $stepsExecuted steps: $summary")
                        return@withContext AgentGoalResult(true, summary, stepsExecuted)
                    }

                    val stepIndex = stepsExecuted++
                    val label = humanLabelFor(name, args)
                    stepLabels.add(label)
                    syncPlanSteps(cleanGoal, stepLabels, activeIndex = stepIndex)
                    onStatusHint(label.lowercase())

                    val outcome = executeTool(name, args)
                    val resp = outcome.response
                    val ok = resp.get("ok")?.asBoolean == true
                    val errCode = resp.get("error")?.asString

                    if (errCode == "confirmation_required") {
                        val elementLabel = resp.get("element")?.asString ?: "this action"
                        val confirmMsg = resp.get("message")?.asString
                            ?: "Confirm before I proceed with \"$elementLabel\"?"
                        updateStepState(stepIndex, StepState.SKIPPED, "awaiting confirm")
                        planner.finishPlan(confirmMsg)
                        ServiceLogBuffer.log("agent", "paused for confirmation: $elementLabel")
                        return@withContext AgentGoalResult(
                            ok = false,
                            summary = confirmMsg,
                            stepsExecuted = stepsExecuted,
                            needsConfirmation = true,
                            confirmationPrompt = confirmMsg,
                            error = "confirmation_required"
                        )
                    }

                    if (errCode == "blocked_sensitive_app" || errCode == "blocked_restricted_permission") {
                        val blockedMsg = "Stopped for safety: cannot touch restricted app or system permission."
                        updateStepState(stepIndex, StepState.FAILED, errCode)
                        planner.finishPlan(blockedMsg)
                        return@withContext AgentGoalResult(false, blockedMsg, stepsExecuted, error = errCode)
                    }

                    val detail = when {
                        ok -> resp.get("status")?.asString ?: resp.get("result")?.asString ?: "done"
                        else -> errCode ?: "failed"
                    }
                    updateStepState(stepIndex, if (ok) StepState.DONE else StepState.FAILED, detail)

                    responseParts.add(JsonObject().apply {
                        add("functionResponse", JsonObject().apply {
                            addProperty("name", name)
                            add("response", resp)
                        })
                    })

                    // Brief settle delay after UI-changing actions so the next screen snapshot is fresh.
                    if (name in UI_SETTLE_TOOLS) {
                        delay(350)
                    }
                }

                contents.add(JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", responseParts)
                })
            }

            val limitMsg = "Stopped after $MAX_AGENT_TURNS planning turns ($stepsExecuted steps). ${lastTextReply.take(100)}"
            planner.finishPlan(limitMsg.trim())
            AgentGoalResult(false, limitMsg.trim(), stepsExecuted, error = "step_limit_reached")
        }

    private fun callPlannerModel(
        apiKey: String,
        contents: JsonArray,
        tools: JsonArray
    ): JsonObject? {
        val body = JsonObject().apply {
            add("systemInstruction", JsonObject().apply {
                add("parts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", AGENT_SYSTEM_PROMPT) })
                })
            })
            add("contents", contents)
            add("tools", tools)
            add("generationConfig", JsonObject().apply {
                addProperty("temperature", 0.2)
            })
        }

        val encodedKey = Uri.encode(apiKey.trim())
        for (model in PLANNER_MODELS) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$encodedKey"
            val req = Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val candidate = runCatching {
                httpClient.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        ServiceLogBuffer.log("agent", "$model HTTP ${res.code}")
                        return@use null
                    }
                    val root = JsonParser.parseString(raw).asJsonObject
                    root.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject?.getAsJsonObject("content")
                }
            }.onFailure { err ->
                ServiceLogBuffer.log("agent", "$model err: ${err.javaClass.simpleName}")
            }.getOrNull()

            if (candidate != null) return candidate
        }
        return null
    }

    private fun buildAgentToolsArray(): JsonArray {
        val base = ToolDeclarations.buildToolsArray()
        val decls = base.firstOrNull()?.asJsonObject?.getAsJsonArray("functionDeclarations") ?: return base
        val filtered = JsonArray()
        decls.forEach { el ->
            val name = el.asJsonObject.get("name")?.asString.orEmpty()
            // Prevent recursive self-calls from inside the autonomous planner.
            if (name != "execute_goal" && name != "run_command_batch") {
                filtered.add(el)
            }
        }
        return JsonArray().apply {
            add(JsonObject().apply { add("functionDeclarations", filtered) })
        }
    }

    private fun syncPlanSteps(goal: String, labels: List<String>, activeIndex: Int) {
        val existing = planner.progress.value?.steps.orEmpty()
        val updated = labels.mapIndexed { idx, lbl ->
            when {
                idx < existing.size && idx != activeIndex -> existing[idx]
                idx == activeIndex -> TaskStepProgress(idx, lbl, StepState.RUNNING)
                else -> TaskStepProgress(idx, lbl, StepState.PENDING)
            }
        }
        planner.replaceProgress(TaskProgress(goal = goal, steps = updated, isRunning = true))
    }

    private fun updateStepState(index: Int, state: StepState, detail: String?) {
        planner.updateStep(index, state, detail)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val PLANNER_MODELS = listOf("gemini-2.5-flash", "gemini-2.0-flash")
        private const val MAX_AGENT_TURNS = 15
        private val UI_SETTLE_TOOLS = setOf("open_app", "tap", "type_text", "scroll", "press_key")

        fun humanLabelFor(tool: String, args: JsonObject): String = when (tool) {
            "open_app" -> "Open ${args.get("name")?.asString ?: "app"}"
            "set_volume" -> "Set ${args.get("stream")?.asString ?: "media"} volume to ${args.get("level")?.asInt ?: 0}%"
            "set_flashlight" -> if (args.get("enabled")?.asBoolean == true) "Turn flashlight on" else "Turn flashlight off"
            "set_alarm" -> "Set alarm ${args.get("hour")?.asInt ?: 0}:${"%02d".format(args.get("minute")?.asInt ?: 0)}"
            "set_timer" -> "Start ${args.get("seconds")?.asInt ?: 0}s timer"
            "media_control" -> "Media: ${args.get("action")?.asString ?: "toggle"}"
            "play_media_query" -> "Play ${args.get("query")?.asString ?: "media"}"
            "navigate_to" -> "Navigate to ${args.get("destination")?.asString ?: "place"}"
            "send_whatsapp_message" -> "Draft WhatsApp to ${args.get("target")?.asString ?: "contact"}"
            "send_sms" -> "Draft SMS to ${args.get("target")?.asString ?: "contact"}"
            "call_contact" -> "Call ${args.get("target")?.asString ?: "contact"}"
            "open_system_setting" -> "Open ${args.get("setting")?.asString ?: "system"} settings"
            "get_device_status" -> "Check phone status"
            "answer_with_search" -> "Research: ${args.get("query")?.asString?.take(28) ?: "web"}"
            "calculate" -> "Calc ${args.get("expression")?.asString ?: ""}".trim()
            "inspect_screen" -> "Inspect screen"
            "tap" -> "Tap ${args.get("label")?.asString?.take(24) ?: "item"}"
            "type_text" -> "Type \"${args.get("text")?.asString?.take(20) ?: ""}\""
            "scroll" -> "Scroll ${args.get("direction")?.asString ?: "down"}"
            "press_key" -> "Press ${args.get("key")?.asString ?: "back"}"
            "wait" -> "Wait for screen"
            "run_routine" -> "Run ${args.get("name")?.asString ?: "routine"}"
            "read_notifications" -> "Read notifications"
            else -> tool.replace('_', ' ')
        }

        private const val AGENT_SYSTEM_PROMPT = """You are Jarvis's autonomous Android task executor.
Your job is to COMPLETE the user's entire goal end-to-end in ONE run without asking the user for each next step.

RULES:
1. Keep calling tools until the FULL goal is verifiably complete, then call task_done(summary) with one short factual sentence.
2. Always prefer the fastest direct tool FIRST (answer_with_search, calculate, get_device_status, set_alarm, set_timer, set_volume, set_flashlight, media_control, play_media_query, navigate_to, open_system_setting, send_whatsapp_message, send_sms, call_contact, run_routine, open_app).
3. You MAY call multiple independent direct tools in the same turn.
4. Only use inspect_screen -> tap/type_text/scroll/press_key/wait when no direct tool finishes the step. After each screen action, inspect the returned updated screen before choosing the next action.
5. Never open Chrome or any browser automatically to answer questions or research; ALWAYS use answer_with_search so all answers stay inside Jarvis.
6. Never stop after just opening an app if the user asked you to do something inside that app (search, select, navigate, toggle, draft, etc.). Keep going until done!
7. Safety rules are mandatory:
   - Never touch banking, payment, wallet, authenticator, or password-manager apps.
   - Never type passwords, PINs, OTPs, or card numbers.
   - For send/post/buy/pay/book/order/delete or unknown phone calls, stop cleanly and let the tool's confirmation_required pause for the user's yes.
   - If an action fails twice with the same error, try an alternative approach (scroll, back, or direct shortcut). If truly blocked, call task_done explaining plainly what worked and what blocked you.
"""
    }
}
