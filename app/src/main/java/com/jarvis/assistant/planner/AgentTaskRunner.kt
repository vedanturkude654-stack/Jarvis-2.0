package com.jarvis.assistant.planner

import android.net.Uri
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.ai.AiChatMessage
import com.jarvis.assistant.ai.AiErrorKind
import com.jarvis.assistant.ai.AiProviderConfig
import com.jarvis.assistant.ai.AiProviderPreset
import com.jarvis.assistant.ai.AiProviderRegistry
import com.jarvis.assistant.ai.AiProviderStore
import com.jarvis.assistant.ai.AiToolCall
import com.jarvis.assistant.ai.AiToolDefinition
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.live.ToolDeclarations
import com.jarvis.assistant.network.GeminiApiDiagnostics
import com.jarvis.assistant.network.GeminiApiError
import com.jarvis.assistant.network.GeminiErrorKind
import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.routines.RoutineStep
import com.jarvis.assistant.routines.RoutineStore
import com.jarvis.assistant.service.ServiceLogBuffer
import com.jarvis.assistant.tools.ToolOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentLinkedQueue

data class AgentGoalResult(
    val ok: Boolean,
    val summary: String,
    val stepsExecuted: Int,
    val doneItems: List<String> = emptyList(),
    val failedItems: List<String> = emptyList(),
    val needsConfirmation: Boolean = false,
    val confirmationPrompt: String? = null,
    val error: String? = null
)

/**
 * Autonomous Agent Mode task runner powered by Jarvis's direct Android tools AND safe Accessibility
 * UI automation (inspect, tap, find_and_tap, long_press, type_text, scroll, swipe, press_key, wait).
 * Runs complex multi-step workflows end-to-end without asking after every step, pausing ONLY for
 * OS permissions, blocked banking/password apps, or mandatory high-risk confirmations.
 */
class AgentTaskRunner(
    private val preferences: JarvisPreferences,
    private val planner: TaskPlanner,
    private val executeTool: suspend (name: String, args: JsonObject) -> ToolOutcome,
    private val taskHistoryStore: TaskHistoryStore? = null,
    private val routineStore: RoutineStore? = null,
    private val aiProviderStore: AiProviderStore? = null,
    private val onStatusHint: (String) -> Unit = {},
    private val onProgressSpeak: (String) -> Unit = {},
    private val httpClient: OkHttpClient = GeminiApiDiagnostics.buildRestClient()
) {
    private val steeringQueue = ConcurrentLinkedQueue<String>()
    @Volatile private var running = false
    @Volatile private var activeHttpCall: okhttp3.Call? = null

    fun isRunning(): Boolean = running

    /** Immediately aborts any in-flight planning HTTP request so Stop/"bas" reacts without waiting 35s. */
    fun cancelActiveRequest() {
        runCatching { activeHttpCall?.cancel() }
        activeHttpCall = null
    }

    /** Queues a correction or change from the user while Agent Mode is actively running. */
    fun steer(instruction: String) {
        val clean = instruction.trim()
        if (clean.isEmpty()) return
        steeringQueue.add(clean)
        onStatusHint("updating plan: ${clean.take(32)}")
        onProgressSpeak("Got it, adjusting the task.")
        ServiceLogBuffer.log("agent", "steered: ${clean.take(80)}")
    }

    suspend fun runGoal(goal: String, userConfirmed: Boolean = false): AgentGoalResult =
        withContext(Dispatchers.IO) {
            val cleanGoal = goal.trim()
            if (cleanGoal.isBlank()) {
                return@withContext AgentGoalResult(false, "No goal provided.", 0, error = "empty_goal")
            }
            val activeCfg: AiProviderConfig? = aiProviderStore?.getActiveConfig()
            val useOpenAiAdapter = activeCfg != null && activeCfg.provider != AiProviderPreset.GEMINI
            val apiKey = activeCfg?.apiKey?.takeIf { it.isNotBlank() } ?: preferences.getApiKey()
            if (useOpenAiAdapter && activeCfg != null) {
                if (activeCfg.provider.requiresApiKey && activeCfg.apiKey.isBlank()) {
                    return@withContext AgentGoalResult(
                        ok = false,
                        summary = "Add an API key for ${activeCfg.provider.displayName} in Settings -> AI Provider.",
                        stepsExecuted = 0,
                        error = "missing_api_key"
                    )
                }
                if (activeCfg.model.isBlank()) {
                    return@withContext AgentGoalResult(
                        ok = false,
                        summary = "Select or type a model ID for ${activeCfg.provider.displayName} in Settings -> AI Provider.",
                        stepsExecuted = 0,
                        error = "missing_model"
                    )
                }
            } else if (apiKey.isNullOrBlank()) {
                return@withContext AgentGoalResult(
                    ok = false,
                    summary = "Add an API key in Settings -> AI Provider to run Agent Mode tasks.",
                    stepsExecuted = 0,
                    error = "missing_api_key"
                )
            }

            steeringQueue.clear()
            running = true
            planner.reset()
            val stepLabels = mutableListOf<String>()
            val doneItems = mutableListOf<String>()
            val failedItems = mutableListOf<String>()
            val historySteps = mutableListOf<TaskHistoryStep>()
            val learnableSteps = mutableListOf<RoutineStep>()
            planner.beginPlan(cleanGoal, listOf("Planning steps..."))
            ServiceLogBuffer.log("agent", "start goal=\"${cleanGoal.take(80)}\" provider=${activeCfg?.provider?.id ?: "gemini"}")

            val contents = JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply {
                            addProperty(
                                "text",
                                buildString {
                                    append("Complete this goal completely end-to-end using direct Android tools first, and safe screen control (inspect_screen, find_and_tap, tap, type_text, scroll, swipe, press_key, wait) whenever needed inside apps.\n")
                                    append("Do NOT ask the user between normal steps—pause ONLY for OS permissions, blocked banking/password screens, or mandatory confirmation (sending/calling/deleting/paying).\n")
                                    append("First call set_plan(steps) so the user sees your plan on screen, then run each step, check results, and finish with task_done(summary) reporting what was done, what failed, and why.\n")
                                    append("Goal: ").append(cleanGoal)
                                    if (userConfirmed) {
                                        append("\n(The user has explicitly confirmed performing this sending/calling/deleting/paying action.)")
                                    }
                                }
                            )
                        })
                    })
                })
            }

            val tools = buildAgentToolsArray()
            val openAiTools = if (useOpenAiAdapter) buildOpenAiToolsList(tools) else emptyList()
            val goalPromptText = buildString {
                append("Complete this goal completely end-to-end using direct Android tools first, and safe screen control (inspect_screen, find_and_tap, tap, type_text, scroll, swipe, press_key, wait) whenever needed inside apps.\n")
                append("Do NOT ask the user between normal steps—pause ONLY for OS permissions, blocked banking/password screens, or mandatory confirmation (sending/calling/deleting/paying).\n")
                append("First call set_plan(steps) so the user sees your plan on screen, then run each step, check results, and finish with task_done(summary) reporting what was done, what failed, and why.\n")
                append("Goal: ").append(cleanGoal)
                if (userConfirmed) {
                    append("\n(The user has explicitly confirmed performing this sending/calling/deleting/paying action.)")
                }
            }
            val openAiMessages = mutableListOf<AiChatMessage>()
            if (useOpenAiAdapter) {
                openAiMessages.add(AiChatMessage(role = "system", content = AGENT_SYSTEM_PROMPT))
                openAiMessages.add(AiChatMessage(role = "user", content = goalPromptText))
            }

            var stepsExecuted = 0
            var lastTextReply = ""
            var consecutiveErrors = 0
            var confirmedForRun = userConfirmed

            try {
                for (turn in 0 until MAX_AGENT_TURNS) {
                    if (planner.isCancelled()) {
                        return@withContext finishAndRecord(
                            goal = cleanGoal,
                            ok = false,
                            status = "cancelled",
                            summary = buildReport("Cancelled by user.", doneItems, failedItems),
                            stepsExecuted = stepsExecuted,
                            doneItems = doneItems,
                            failedItems = failedItems,
                            historySteps = historySteps,
                            error = "cancelled",
                            markCancelled = true
                        )
                    }

                    // Inject any mid-run user corrections or changes before the next planning turn.
                    val steered = drainSteering()
                    if (steered.isNotEmpty()) {
                        val steerText = "USER UPDATED/CORRECTED THE TASK WHILE RUNNING: ${steered.joinToString(" | ")}. Update the plan if needed and continue."
                        if (useOpenAiAdapter) {
                            openAiMessages.add(AiChatMessage(role = "user", content = steerText))
                        } else {
                            contents.add(JsonObject().apply {
                                addProperty("role", "user")
                                add("parts", JsonArray().apply {
                                    add(JsonObject().apply { addProperty("text", steerText) })
                                })
                            })
                        }
                    }

                    val functionCalls = mutableListOf<JsonObject>()
                    val textParts = mutableListOf<String>()

                    if (useOpenAiAdapter && activeCfg != null) {
                        val adapter = AiProviderRegistry.adapterFor(activeCfg.provider)
                        val chatRes = adapter.chatCompletions(
                            config = activeCfg,
                            messages = openAiMessages,
                            tools = openAiTools
                        )
                        if (!chatRes.ok) {
                            val err = chatRes.error
                            consecutiveErrors++
                            val failFast = err?.kind == AiErrorKind.INVALID_KEY ||
                                err?.kind == AiErrorKind.RATE_LIMITED ||
                                err?.kind == AiErrorKind.NO_INTERNET
                            if (failFast || consecutiveErrors >= 2) {
                                val msg = buildReport(
                                    err?.userMessage ?: "Planner error from ${activeCfg.provider.displayName}.",
                                    doneItems,
                                    failedItems
                                )
                                return@withContext finishAndRecord(
                                    goal = cleanGoal,
                                    ok = false,
                                    status = if (doneItems.isNotEmpty()) "partial" else "failed",
                                    summary = msg,
                                    stepsExecuted = stepsExecuted,
                                    doneItems = doneItems,
                                    failedItems = failedItems,
                                    historySteps = historySteps,
                                    error = err?.kind?.code ?: "unknown"
                                )
                            }
                            delay(500)
                            continue
                        }
                        consecutiveErrors = 0
                        openAiMessages.add(
                            AiChatMessage(
                                role = "assistant",
                                content = chatRes.text,
                                toolCalls = chatRes.toolCalls
                            )
                        )
                        if (!chatRes.text.isNullOrBlank()) {
                            textParts.add(chatRes.text)
                        }
                        chatRes.toolCalls.forEach { tc: AiToolCall ->
                            val argsObj = runCatching {
                                JsonParser.parseString(tc.argumentsJson).asJsonObject
                            }.getOrElse { JsonObject() }
                            functionCalls.add(JsonObject().apply {
                                addProperty("id", tc.id)
                                addProperty("name", tc.name)
                                add("args", argsObj)
                            })
                        }
                    } else {
                        val (modelObj, plannerErr) = callPlannerModel(apiKey.orEmpty(), contents, tools)
                        if (modelObj == null) {
                            val err = plannerErr ?: GeminiApiError(
                                GeminiErrorKind.UNKNOWN,
                                "Planner did not receive a valid response from Gemini."
                            )
                            consecutiveErrors++
                            val failFast = err.kind == GeminiErrorKind.INVALID_KEY ||
                                err.kind == GeminiErrorKind.QUOTA_EXCEEDED ||
                                err.kind == GeminiErrorKind.NO_INTERNET
                            if (failFast || consecutiveErrors >= 2) {
                                val msg = buildReport(
                                    err.userMessage,
                                    doneItems,
                                    failedItems
                                )
                                return@withContext finishAndRecord(
                                    goal = cleanGoal,
                                    ok = false,
                                    status = if (doneItems.isNotEmpty()) "partial" else "failed",
                                    summary = msg,
                                    stepsExecuted = stepsExecuted,
                                    doneItems = doneItems,
                                    failedItems = failedItems,
                                    historySteps = historySteps,
                                    error = err.kind.code
                                )
                            }
                            delay(500)
                            continue
                        }
                        consecutiveErrors = 0

                        val parts = modelObj.getAsJsonArray("parts") ?: JsonArray()
                        contents.add(JsonObject().apply {
                            addProperty("role", "model")
                            add("parts", parts)
                        })

                        parts.forEach { el ->
                            val obj = el.asJsonObject
                            if (obj.has("functionCall")) {
                                functionCalls.add(obj.getAsJsonObject("functionCall"))
                            } else if (obj.has("text")) {
                                val t = obj.get("text")?.asString?.trim().orEmpty()
                                if (t.isNotEmpty()) textParts.add(t)
                            }
                        }
                    }
                    if (textParts.isNotEmpty()) {
                        lastTextReply = textParts.joinToString(" ").trim()
                    }

                    if (functionCalls.isEmpty()) {
                        val summary = lastTextReply.ifBlank {
                            buildReport("Task finished.", doneItems, failedItems)
                        }.take(320)
                        if (failedItems.isEmpty() && doneItems.size >= 2) {
                            maybeSaveLearnedRoutine(cleanGoal, learnableSteps)
                        }
                        return@withContext finishAndRecord(
                            goal = cleanGoal,
                            ok = failedItems.isEmpty(),
                            status = if (failedItems.isEmpty()) "done" else if (doneItems.isNotEmpty()) "partial" else "failed",
                            summary = summary,
                            stepsExecuted = stepsExecuted,
                            doneItems = doneItems,
                            failedItems = failedItems,
                            historySteps = historySteps
                        )
                    }

                    val responseParts = JsonArray()
                    for (call in functionCalls) {
                        if (planner.isCancelled()) {
                            return@withContext finishAndRecord(
                                goal = cleanGoal,
                                ok = false,
                                status = "cancelled",
                                summary = buildReport("Cancelled by user.", doneItems, failedItems),
                                stepsExecuted = stepsExecuted,
                                doneItems = doneItems,
                                failedItems = failedItems,
                                historySteps = historySteps,
                                error = "cancelled",
                                markCancelled = true
                            )
                        }

                        val name = call.get("name")?.asString?.trim().orEmpty()
                        val callId = call.get("id")?.asString?.trim()?.takeIf { it.isNotEmpty() }
                        val args = call.getAsJsonObject("args") ?: JsonObject()

                        // Local planning tool: display the planned steps upfront on screen.
                        if (name == "set_plan") {
                            val planned = args.getAsJsonArray("steps")
                                ?.mapNotNull { it.asString?.trim()?.takeIf(String::isNotEmpty) }
                                .orEmpty()
                            if (planned.isNotEmpty()) {
                                stepLabels.clear()
                                stepLabels.addAll(planned)
                                planner.beginPlan(cleanGoal, planned)
                                onStatusHint("plan ready (${planned.size} steps)")
                            }
                            val planResp = JsonObject().apply {
                                addProperty("ok", true)
                                addProperty("shown_steps", planned.size)
                            }
                            if (useOpenAiAdapter) {
                                openAiMessages.add(
                                    AiChatMessage(
                                        role = "tool",
                                        content = planResp.toString(),
                                        toolCallId = callId,
                                        name = name
                                    )
                                )
                            } else {
                                responseParts.add(JsonObject().apply {
                                    add("functionResponse", JsonObject().apply {
                                        if (callId != null) addProperty("id", callId)
                                        addProperty("name", name)
                                        add("response", planResp)
                                    })
                                })
                            }
                            continue
                        }

                        if (confirmedForRun && name in CONFIRMABLE_TOOLS) {
                            args.addProperty("user_confirmed", true)
                        }

                        if (name == "task_done") {
                            val rawSummary = args.get("summary")?.asString?.trim().orEmpty()
                            val finalSummary = rawSummary.ifEmpty {
                                buildReport("Task finished.", doneItems, failedItems)
                            }.take(320)
                            if (failedItems.isEmpty() && doneItems.size >= 2) {
                                maybeSaveLearnedRoutine(cleanGoal, learnableSteps)
                            }
                            return@withContext finishAndRecord(
                                goal = cleanGoal,
                                ok = failedItems.isEmpty(),
                                status = if (failedItems.isEmpty()) "done" else if (doneItems.isNotEmpty()) "partial" else "failed",
                                summary = finalSummary,
                                stepsExecuted = stepsExecuted,
                                doneItems = doneItems,
                                failedItems = failedItems,
                                historySteps = historySteps
                            )
                        }

                        val stepIndex = stepsExecuted++
                        val label = humanLabelFor(name, args)
                        if (stepIndex < stepLabels.size) {
                            stepLabels[stepIndex] = label
                        } else {
                            stepLabels.add(label)
                        }
                        syncPlanSteps(cleanGoal, stepLabels, activeIndex = stepIndex)
                        onStatusHint(label.lowercase())
                        if (stepsExecuted <= 4) {
                            onProgressSpeak(label)
                        }

                        val outcome = executeTool(name, args)
                        val resp = outcome.response
                        val ok = resp.get("ok")?.asBoolean == true
                        val errCode = resp.get("error")?.asString

                        if (errCode == "confirmation_required") {
                            val confirmMsg = resp.get("message")?.asString
                                ?: "Confirm before I proceed with \"$label\"?"
                            updateStepState(stepIndex, StepState.SKIPPED, "awaiting confirm")
                            historySteps.add(TaskHistoryStep(label, "skipped", "awaiting confirmation"))
                            return@withContext finishAndRecord(
                                goal = cleanGoal,
                                ok = false,
                                status = if (doneItems.isNotEmpty()) "partial" else "failed",
                                summary = confirmMsg,
                                stepsExecuted = stepsExecuted,
                                doneItems = doneItems,
                                failedItems = failedItems + "$label (needs confirmation)",
                                historySteps = historySteps,
                                needsConfirmation = true,
                                confirmationPrompt = confirmMsg,
                                error = "confirmation_required"
                            )
                        }

                        if (errCode in PERMISSION_PAUSE_ERRORS) {
                            val permMsg = resp.get("message")?.asString?.takeIf { it.isNotBlank() }
                                ?: when (errCode) {
                                    "accessibility_off" -> "Please enable Jarvis in Accessibility settings so I can control your phone, then tell me to continue."
                                    "write_settings_permission_needed" -> "Please allow 'Modify system settings' for Jarvis, then tell me to continue."
                                    "dnd_permission_needed" -> "Please allow Do Not Disturb access for Jarvis, then tell me to continue."
                                    else -> "Please grant the Android permission shown on screen, then tell me to continue."
                                }
                            updateStepState(stepIndex, StepState.SKIPPED, "needs permission")
                            historySteps.add(TaskHistoryStep(label, "skipped", permMsg))
                            return@withContext finishAndRecord(
                                goal = cleanGoal,
                                ok = false,
                                status = if (doneItems.isNotEmpty()) "partial" else "failed",
                                summary = permMsg,
                                stepsExecuted = stepsExecuted,
                                doneItems = doneItems,
                                failedItems = failedItems + "$label ($errCode)",
                                historySteps = historySteps,
                                needsConfirmation = false,
                                error = errCode
                            )
                        }

                        if (errCode == "blocked_sensitive_app" || errCode == "blocked_restricted_permission" || errCode == "blocked_sensitive_input") {
                            val blockedMsg = resp.get("message")?.asString?.takeIf { it.isNotBlank() }
                                ?: "Stopped for safety: cannot touch restricted app, password field, or system permission."
                            updateStepState(stepIndex, StepState.FAILED, errCode)
                            historySteps.add(TaskHistoryStep(label, "failed", errCode))
                            failedItems.add("$label ($errCode)")
                            return@withContext finishAndRecord(
                                goal = cleanGoal,
                                ok = false,
                                status = if (doneItems.isNotEmpty()) "partial" else "failed",
                                summary = buildReport(blockedMsg, doneItems, failedItems),
                                stepsExecuted = stepsExecuted,
                                doneItems = doneItems,
                                failedItems = failedItems,
                                historySteps = historySteps,
                                error = errCode
                            )
                        }

                        val detail = when {
                            ok -> resp.get("status")?.asString ?: resp.get("result")?.asString ?: "done"
                            else -> resp.get("message")?.asString?.take(48) ?: errCode ?: "failed"
                        }
                        updateStepState(stepIndex, if (ok) StepState.DONE else StepState.FAILED, detail)
                        if (ok) {
                            doneItems.add(label)
                            historySteps.add(TaskHistoryStep(label, "done", detail))
                            if (name in LEARNABLE_ROUTINE_TOOLS) {
                                learnableSteps.add(RoutineStep(label = label, tool = name, argsJson = args.toString()))
                            }
                        } else {
                            failedItems.add("$label ($detail)")
                            historySteps.add(TaskHistoryStep(label, "failed", detail))
                        }

                        if (useOpenAiAdapter) {
                            openAiMessages.add(
                                AiChatMessage(
                                    role = "tool",
                                    content = resp.toString(),
                                    toolCallId = callId,
                                    name = name
                                )
                            )
                        } else {
                            responseParts.add(JsonObject().apply {
                                add("functionResponse", JsonObject().apply {
                                    if (callId != null) addProperty("id", callId)
                                    addProperty("name", name)
                                    add("response", resp)
                                })
                            })
                        }
                    }

                    if (!useOpenAiAdapter && responseParts.size() > 0) {
                        contents.add(JsonObject().apply {
                            addProperty("role", "user")
                            add("parts", responseParts)
                        })
                    }
                }

                val limitMsg = buildReport(
                    "Stopped after $MAX_AGENT_TURNS planning turns ($stepsExecuted steps).",
                    doneItems,
                    failedItems
                )
                return@withContext finishAndRecord(
                    goal = cleanGoal,
                    ok = false,
                    status = if (doneItems.isNotEmpty()) "partial" else "failed",
                    summary = limitMsg,
                    stepsExecuted = stepsExecuted,
                    doneItems = doneItems,
                    failedItems = failedItems,
                    historySteps = historySteps,
                    error = "step_limit_reached"
                )
            } finally {
                running = false
                steeringQueue.clear()
            }
        }

    private fun drainSteering(): List<String> {
        val items = mutableListOf<String>()
        while (true) {
            val next = steeringQueue.poll() ?: break
            items.add(next)
        }
        return items
    }

    private fun finishAndRecord(
        goal: String,
        ok: Boolean,
        status: String,
        summary: String,
        stepsExecuted: Int,
        doneItems: List<String>,
        failedItems: List<String>,
        historySteps: List<TaskHistoryStep>,
        needsConfirmation: Boolean = false,
        confirmationPrompt: String? = null,
        error: String? = null,
        markCancelled: Boolean = false
    ): AgentGoalResult {
        if (markCancelled) {
            planner.cancel()
        } else {
            planner.finishPlan(summary)
        }
        taskHistoryStore?.record(
            TaskHistoryEntry(
                goal = goal,
                status = status,
                summary = summary,
                doneItems = doneItems,
                failedItems = failedItems,
                steps = historySteps
            )
        )
        ServiceLogBuffer.log("agent", "$status ($stepsExecuted steps): ${summary.take(120)}")
        return AgentGoalResult(
            ok = ok,
            summary = summary,
            stepsExecuted = stepsExecuted,
            doneItems = doneItems,
            failedItems = failedItems,
            needsConfirmation = needsConfirmation,
            confirmationPrompt = confirmationPrompt,
            error = error
        )
    }

    private fun maybeSaveLearnedRoutine(goal: String, steps: List<RoutineStep>) {
        val store = routineStore ?: return
        if (steps.size < 2 || steps.size > 6) return
        // Avoid duplicating an existing routine that already matches this phrase.
        if (store.findMatch(goal) != null) return
        val name = goal.take(28).trim()
        val routine = JarvisRoutine(
            id = "learned_${name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { System.currentTimeMillis().toString() }}",
            name = name,
            description = "Learned: ${steps.joinToString(", ") { it.label }.take(80)}",
            triggers = listOf(goal.lowercase().trim()),
            steps = steps.distinctBy { "${it.tool}:${it.argsJson}" },
            isBuiltIn = false
        )
        if (routine.steps.size >= 2) {
            store.saveCustomRoutine(routine)
            ServiceLogBuffer.log("routine", "learned routine '${routine.name}' (${routine.steps.size} steps)")
        }
    }

    private fun buildReport(prefix: String, done: List<String>, failed: List<String>): String = buildString {
        append(prefix)
        if (done.isNotEmpty()) append(" Done: ${done.joinToString(", ")}.")
        if (failed.isNotEmpty()) append(" Failed: ${failed.joinToString(", ")}.")
    }.trim()

    private fun callPlannerModel(
        apiKey: String,
        contents: JsonArray,
        tools: JsonArray
    ): Pair<JsonObject?, GeminiApiError?> {
        val body = JsonObject().apply {
            add("systemInstruction", JsonObject().apply {
                add("parts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", AGENT_SYSTEM_PROMPT) })
                })
            })
            add("contents", contents)
            add("tools", tools)
        }

        var lastError: GeminiApiError? = null
        for (model in GeminiApiDiagnostics.REST_MODELS) {
            val url = GeminiApiDiagnostics.generateContentUrl(model)
            val req = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey.trim())
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            val call = httpClient.newCall(req)
            activeHttpCall = call
            val (candidate, err) = try {
                call.execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        GeminiApiDiagnostics.logHttpError("agent", model, res.code, raw)
                        return@use null to GeminiApiDiagnostics.classifyHttpError(res.code, raw, model)
                    }
                    val root = JsonParser.parseString(raw).asJsonObject
                    val content = root.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject?.getAsJsonObject("content")
                    if (content == null) {
                        GeminiApiDiagnostics.logInfo("agent", "$model returned empty candidates")
                        null to GeminiApiError(GeminiErrorKind.UNKNOWN, "Gemini returned an empty plan ($model).", model = model)
                    } else {
                        content to null
                    }
                }
            } catch (e: Throwable) {
                if (planner.isCancelled()) {
                    return null to GeminiApiError(GeminiErrorKind.UNKNOWN, "Task cancelled by user.", model = model)
                }
                GeminiApiDiagnostics.logException("agent", model, e)
                null to GeminiApiDiagnostics.classifyThrowable(e, model)
            } finally {
                if (activeHttpCall === call) activeHttpCall = null
            }

            if (candidate != null) return candidate to null
            lastError = err
            if (err != null && !err.shouldTryFallbackModel) {
                return null to err
            }
        }
        return null to (lastError ?: GeminiApiError(GeminiErrorKind.UNKNOWN, "All Gemini planner models failed."))
    }

    private fun buildAgentToolsArray(): JsonArray {
        val base = ToolDeclarations.buildToolsArray()
        val decls = base.firstOrNull()?.asJsonObject?.getAsJsonArray("functionDeclarations") ?: return base
        val filtered = JsonArray()
        // Local-only tool so the model reveals its step-by-step plan upfront on screen.
        filtered.add(JsonObject().apply {
            addProperty("name", "set_plan")
            addProperty("description", "Displays the planned step-by-step list on screen before running the tools.")
            add("parameters", JsonObject().apply {
                addProperty("type", "OBJECT")
                add("properties", JsonObject().apply {
                    add("steps", JsonObject().apply {
                        addProperty("type", "ARRAY")
                        addProperty("description", "Short ordered step descriptions in the user's language or English.")
                        add("items", JsonObject().apply { addProperty("type", "STRING") })
                    })
                })
                add("required", JsonArray().apply { add("steps") })
            })
        })
        decls.forEach { el ->
            val name = el.asJsonObject.get("name")?.asString.orEmpty()
            // Prevent recursive self-calls from inside Agent Mode.
            if (name != "execute_goal" && name != "run_command_batch") {
                filtered.add(el)
            }
        }
        return JsonArray().apply {
            add(JsonObject().apply { add("functionDeclarations", filtered) })
        }
    }

    private fun buildOpenAiToolsList(geminiTools: JsonArray): List<AiToolDefinition> {
        val decls = geminiTools.firstOrNull()?.asJsonObject?.getAsJsonArray("functionDeclarations")
            ?: return emptyList()
        return decls.mapNotNull { el ->
            val obj = el.asJsonObject
            val name = obj.get("name")?.asString?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            val description = obj.get("description")?.asString.orEmpty()
            val params = obj.get("parameters")?.let { normalizeSchemaForOpenAi(it) } as? JsonObject
            AiToolDefinition(name = name, description = description, parameters = params)
        }
    }

    /** Recursively lowercases Gemini schema "type" strings ("OBJECT" -> "object") for OpenAI tools. */
    private fun normalizeSchemaForOpenAi(element: JsonElement): JsonElement = when {
        element.isJsonObject -> {
            val out = JsonObject()
            element.asJsonObject.entrySet().forEach { (k, v) ->
                if (k == "type" && v.isJsonPrimitive && v.asJsonPrimitive.isString) {
                    out.addProperty(k, v.asString.lowercase())
                } else {
                    out.add(k, normalizeSchemaForOpenAi(v))
                }
            }
            out
        }
        element.isJsonArray -> {
            val out = JsonArray()
            element.asJsonArray.forEach { out.add(normalizeSchemaForOpenAi(it)) }
            out
        }
        else -> element.deepCopy()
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
        private const val MAX_AGENT_TURNS = 25
        private val PERMISSION_PAUSE_ERRORS = setOf(
            "permission_required",
            "accessibility_off",
            "write_settings_permission_needed",
            "dnd_permission_needed"
        )
        private val CONFIRMABLE_TOOLS = setOf(
            "send_whatsapp_message",
            "send_sms",
            "call_contact",
            "delete_note",
            "delete_routine",
            "forget_memory",
            "tap",
            "find_and_tap"
        )
        private val LEARNABLE_ROUTINE_TOOLS = setOf(
            "set_alarm",
            "set_timer",
            "set_volume",
            "set_brightness",
            "set_dnd",
            "set_flashlight",
            "media_control",
            "play_music",
            "open_system_setting",
            "get_device_status",
            "create_note",
            "read_notifications"
        )

        fun humanLabelFor(tool: String, args: JsonObject): String = when (tool) {
            "open_app" -> "Open ${args.get("name")?.asString ?: "app"}"
            "open_app_settings" -> "Open ${args.get("name")?.asString ?: "app"} info"
            "list_installed_apps" -> "Check installed apps"
            "set_volume" -> "Set ${args.get("stream")?.asString ?: "media"} volume to ${args.get("level")?.asInt ?: 0}%"
            "set_brightness" -> "Set brightness to ${args.get("level")?.asInt ?: 50}%"
            "set_dnd" -> if (args.get("enabled")?.asBoolean == true) "Turn DND on" else "Turn DND off"
            "set_flashlight" -> if (args.get("enabled")?.asBoolean == true) "Turn flashlight on" else "Turn flashlight off"
            "set_alarm" -> "Set alarm ${args.get("hour")?.asInt ?: 0}:${"%02d".format(args.get("minute")?.asInt ?: 0)}"
            "set_timer" -> "Start ${args.get("seconds")?.asInt ?: 0}s timer"
            "set_clipboard" -> "Copy text to clipboard"
            "get_clipboard" -> "Read clipboard"
            "share_text" -> "Open share sheet"
            "draft_email" -> "Draft email \"${args.get("subject")?.asString?.take(22) ?: ""}\"".trim()
            "create_calendar_event" -> "Calendar event \"${args.get("title")?.asString?.take(22) ?: "event"}\""
            "create_note" -> "Save note \"${args.get("title")?.asString?.take(24) ?: "note"}\""
            "list_notes" -> "Check notes"
            "delete_note" -> "Delete note \"${args.get("id_or_title")?.asString?.take(20) ?: ""}\""
            "media_control" -> "Media: ${args.get("action")?.asString ?: "toggle"}"
            "play_music", "play_media_query" -> "Play ${args.get("query")?.asString ?: "music"}"
            "list_music_apps" -> "List music apps"
            "set_music_app" -> "Set music app to ${args.get("app_name")?.asString ?: "app"}"
            "navigate_to" -> "Navigate to ${args.get("destination")?.asString ?: "place"}"
            "send_whatsapp_message" -> "WhatsApp to ${args.get("target")?.asString ?: "contact"}"
            "send_sms" -> "SMS to ${args.get("target")?.asString ?: "contact"}"
            "call_contact" -> "Call ${args.get("target")?.asString ?: "contact"}"
            "open_system_setting" -> "Open ${args.get("setting")?.asString ?: "system"} settings"
            "get_device_status" -> "Check phone status"
            "answer_with_search" -> "Research: ${args.get("query")?.asString?.take(28) ?: "web"}"
            "calculate" -> "Calc ${args.get("expression")?.asString ?: ""}".trim()
            "run_routine" -> "Run ${args.get("name")?.asString ?: "routine"}"
            "save_routine" -> "Save routine ${args.get("name")?.asString ?: ""}".trim()
            "delete_routine" -> "Delete routine ${args.get("name")?.asString ?: ""}".trim()
            "read_notifications" -> "Read notifications"
            "read_screen" -> "Read current screen"
            "inspect_screen" -> "Inspect screen controls"
            "tap" -> "Tap ${args.get("text")?.asString ?: args.get("label")?.asString ?: "control"}"
            "find_and_tap" -> "Find & tap \"${args.get("text")?.asString?.take(24) ?: "item"}\""
            "long_press" -> "Long press ${args.get("text")?.asString ?: "control"}"
            "type_text" -> "Type \"${args.get("text")?.asString?.take(24) ?: "text"}\""
            "scroll" -> "Scroll ${args.get("direction")?.asString ?: "down"}"
            "swipe" -> "Swipe screen"
            "press_key" -> "Press ${args.get("key")?.asString ?: "key"}"
            "wait" -> "Wait for screen to settle"
            "start_screen_vision" -> "Start Screen Vision"
            "stop_screen_vision" -> "Stop Screen Vision"
            "analyze_screen" -> "Analyze current screen"
            "save_memory" -> "Remember ${args.get("key")?.asString ?: "preference"}"
            "recall_memories" -> "Recall saved preferences"
            "forget_memory" -> "Forget ${args.get("key")?.asString ?: "memory"}"
            else -> tool.replace('_', ' ')
        }

        private const val AGENT_SYSTEM_PROMPT = """You are Jarvis Agent Mode on Android with FULL autonomous phone control.
Your job is to complete ANY user goal end-to-end without asking the user between normal steps.
You understand Marathi, Hindi, Hinglish, and English (e.g. "उद्या सकाळी ७ चा अलार्म लाव आणि अभ्यासाची नोट बनव").

WORKFLOW RULES:
1. FIRST call set_plan(steps) with a clear short ordered list so the user sees your plan on screen.
2. Prefer fast native Android tools first whenever one exists:
   set_alarm, set_timer, create_note, list_notes, delete_note, play_music, list_music_apps, set_music_app, media_control, set_volume, set_brightness, set_dnd, set_flashlight, navigate_to, open_system_setting, open_app, open_app_settings, list_installed_apps, set_clipboard, get_clipboard, share_text, draft_email, create_calendar_event, get_device_status, answer_with_search, calculate, run_routine, save_routine, send_whatsapp_message, send_sms, call_contact, read_notifications, save_memory, recall_memories, forget_memory.
3. For ANY in-app UI workflow where no direct intent completes the task, use Accessibility screen control autonomously:
   - inspect_screen() to see numbered interactive elements (automatically waits for loading to settle).
   - find_and_tap(text) to auto-scroll and click matching buttons/rows/items.
   - tap(element/text/x,y), long_press, type_text(text, submit=true/false), scroll(down/up/left/right), swipe, press_key(back/home/recents/notifications/quick_settings/lock_screen/screenshot), and wait().
   - read_screen() when you need full readable text (with EN/Devanagari OCR fallback).
4. Check every tool result before deciding the next step:
   - For play_music: if error="music_app_not_set", tell the user which music apps are installed and ask once which one to remember.
   - For play_music: if auto_started=false, you may inspect_screen/tap the matching song when appropriate, or tell the user clearly if tapping failed. NEVER claim playback started unless confirmed.
5. INTERACT WITH THE USER ONLY WHEN REQUIRED:
   - If a permission popup appears (permission_required, accessibility_off, write_settings_permission_needed, dnd_permission_needed), STOP immediately and tell the user which permission to grant.
   - Always pause and ask BEFORE sending messages, calling someone, deleting notes/routines/memories, buying, paying, or booking. If a tool returns confirmation_required, STOP and ask that exact yes/no question.
   - Never open Chrome/browser automatically to answer research questions; use answer_with_search.
   - Never touch banking, payment, UPI, wallet, authenticator, or password-manager apps, and never read or type into password/PIN/OTP/card fields.
6. If a step fails (e.g. element not found or wrong screen), inspect_screen, scroll, or try ONE sensible alternative automatically before giving up.
7. If the user corrects or changes the task mid-run, adapt immediately.
8. Finish with task_done(summary) clearly stating what was done, what failed (if anything), and why. Reply in the user's language (Marathi/Hindi/English)."""
    }
}
