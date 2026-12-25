package com.jarvis.assistant.tools

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.notifications.JarvisNotificationListenerService
import com.jarvis.assistant.planner.StepState
import com.jarvis.assistant.planner.TaskPlanner
import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.routines.RoutineStep
import com.jarvis.assistant.routines.RoutineStore
import com.jarvis.assistant.search.GroundedAnswer
import com.jarvis.assistant.search.GroundedSearchRepository
import com.jarvis.assistant.search.PlaceholderGroundedSearchRepository
import com.jarvis.assistant.service.ServiceLogBuffer
import kotlinx.coroutines.delay

data class ToolOutcome(
    val response: JsonObject,
    val switchVoiceTo: VoiceOption? = null,
    val shouldCloseSession: Boolean = false
)

/** Routes all Gemini Live tool calls to device shortcuts, batch plans, routines, search, screen, memory, or voice handlers. */
class ToolDispatcher(
    private val context: Context,
    private val preferences: JarvisPreferences,
    val planner: TaskPlanner = TaskPlanner(),
    private val routineStore: RoutineStore? = null,
    private val searchRepository: GroundedSearchRepository = PlaceholderGroundedSearchRepository(),
    private val memoryStore: com.jarvis.assistant.memory.MemoryStore? = null,
    private val onGroundedAnswer: (GroundedAnswer) -> Unit = {},
    private val onVoiceUpdated: (VoiceOption) -> Unit = {}
) {
    private val deviceExecutor = DeviceToolExecutor(context)
    private val screenExecutor = ScreenToolExecutor(planner)
    @Volatile private var goalRunner: (suspend (goal: String, confirmed: Boolean) -> com.jarvis.assistant.planner.AgentGoalResult)? = null

    fun setGoalRunner(runner: suspend (goal: String, confirmed: Boolean) -> com.jarvis.assistant.planner.AgentGoalResult) {
        goalRunner = runner
    }

    fun resetTaskPlanner() {
        planner.reset()
    }

    fun cancelCurrentTask() {
        planner.cancel()
    }

    suspend fun execute(name: String, args: JsonObject): ToolOutcome {
        ServiceLogBuffer.log("tool", "call $name")
        return executeInternal(name, args, allowNestedBatch = true)
    }

    private suspend fun executeInternal(
        name: String,
        args: JsonObject,
        allowNestedBatch: Boolean
    ): ToolOutcome {
        return when (name) {
            "execute_goal" -> if (allowNestedBatch) handleExecuteGoal(args) else errOutcome("nested_goal_blocked")
            "run_command_batch" -> if (allowNestedBatch) handleRunBatch(args) else errOutcome("nested_batch_blocked")
            "run_routine" -> if (allowNestedBatch) handleRunRoutine(args) else errOutcome("nested_routine_blocked")
            "save_routine" -> handleSaveRoutine(args)
            "list_routines" -> handleListRoutines()
            "delete_routine" -> handleDeleteRoutine(args)
            "answer_with_search" -> handleGroundedSearch(args)
            "calculate" -> ToolOutcome(deviceExecutor.calculate(args))
            "get_device_status" -> ToolOutcome(deviceExecutor.getDeviceStatus())
            "send_whatsapp_message" -> ToolOutcome(deviceExecutor.sendWhatsAppMessage(args))
            "send_sms" -> ToolOutcome(deviceExecutor.sendSms(args))
            "navigate_to" -> ToolOutcome(deviceExecutor.navigateTo(args))
            "play_media_query" -> ToolOutcome(deviceExecutor.playMediaQuery(args))
            "open_system_setting" -> ToolOutcome(deviceExecutor.openSystemSetting(args))
            "set_alarm" -> ToolOutcome(deviceExecutor.setAlarm(args))
            "set_timer" -> ToolOutcome(deviceExecutor.setTimer(args))
            "open_url" -> ToolOutcome(deviceExecutor.openUrl(args))
            "open_chrome" -> ToolOutcome(deviceExecutor.openChrome(args))
            "call_contact" -> ToolOutcome(deviceExecutor.callContact(args))
            "media_control" -> ToolOutcome(deviceExecutor.mediaControl(args))
            "set_volume" -> ToolOutcome(deviceExecutor.setVolume(args))
            "set_flashlight" -> ToolOutcome(deviceExecutor.setFlashlight(args))
            "open_app" -> handleOpenApp(args)
            "inspect_screen" -> ToolOutcome(screenExecutor.inspectScreen())
            "tap" -> ToolOutcome(screenExecutor.tap(args))
            "type_text" -> ToolOutcome(screenExecutor.typeText(args))
            "scroll" -> ToolOutcome(screenExecutor.scroll(args))
            "press_key" -> ToolOutcome(screenExecutor.pressKey(args))
            "wait" -> ToolOutcome(screenExecutor.waitForScreen(args))
            "task_done" -> {
                val summary = args.get("summary")?.asString.orEmpty()
                planner.markDone(summary)
                ToolOutcome(JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("summary", summary)
                })
            }
            "set_voice" -> handleSetVoice(args)
            "read_notifications" -> handleReadNotifications(args)
            "save_memory" -> handleSaveMemory(args)
            "recall_memories" -> handleRecallMemories(args)
            "forget_memory" -> handleForgetMemory(args)
            else -> ToolOutcome(JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "unknown_tool")
                addProperty("message", "Ask the user to repeat clearly. Do not open a browser.")
            })
        }
    }

    /** Executes a JarvisRoutine directly (from UI pill tap or voice tool call) with live step progress. */
    suspend fun runRoutine(routine: JarvisRoutine): ToolOutcome {
        val steps = routine.steps.take(MAX_BATCH_STEPS)
        if (steps.isEmpty()) return errOutcome("routine_empty")
        planner.beginPlan(routine.name, steps.map { it.label })
        ServiceLogBuffer.log("routine", "running '${routine.name}' (${steps.size} steps)")

        val results = JsonArray()
        var succeeded = 0
        var failed = 0

        for ((index, step) in steps.withIndex()) {
            if (planner.isCancelled()) {
                planner.cancel()
                break
            }
            planner.updateStep(index, StepState.RUNNING)
            val parsedArgs = parseArgsObject(step.argsJson)
            val outcome = executeInternal(step.tool, parsedArgs, allowNestedBatch = false)
            val ok = outcome.response.get("ok")?.asBoolean == true
            val errCode = outcome.response.get("error")?.asString
            val isOptionalSkip = !ok && errCode in setOf(
                "notification_reader_off",
                "notification_access_denied",
                "dnd_permission_needed"
            )
            when {
                ok -> {
                    succeeded++
                    val detail = outcome.response.get("status")?.asString
                        ?: outcome.response.get("result")?.asString
                        ?: "done"
                    planner.updateStep(index, StepState.DONE, detail)
                }
                isOptionalSkip -> {
                    val reason = when (errCode) {
                        "dnd_permission_needed" -> "dnd blocked"
                        else -> "off in settings"
                    }
                    planner.updateStep(index, StepState.SKIPPED, reason)
                }
                else -> {
                    failed++
                    planner.updateStep(index, StepState.FAILED, errCode ?: "failed")
                }
            }
            results.add(JsonObject().apply {
                addProperty("step", step.label)
                addProperty("tool", step.tool)
                addProperty("ok", ok)
                addProperty("skipped", isOptionalSkip)
                add("output", outcome.response)
            })
            if (index < steps.lastIndex) delay(STEP_PACE_MS)
        }

        val cancelled = planner.isCancelled()
        val summary = when {
            cancelled -> "${routine.name} cancelled"
            failed == 0 -> "${routine.name} complete ($succeeded/${steps.size})"
            else -> "${routine.name}: $succeeded done, $failed failed"
        }
        if (!cancelled) {
            planner.finishPlan(summary)
        }
        ServiceLogBuffer.log("routine", summary)
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", !cancelled && succeeded > 0)
            addProperty("routine", routine.name)
            addProperty("summary", summary)
            addProperty("succeeded", succeeded)
            addProperty("failed", failed)
            add("results", results)
        })
    }

    private suspend fun handleExecuteGoal(args: JsonObject): ToolOutcome {
        val runner = goalRunner ?: return errOutcome("goal_runner_unavailable")
        val goal = args.get("goal")?.asString?.trim().orEmpty()
        if (goal.isBlank()) return errOutcome("missing_goal")
        val confirmed = args.get("user_confirmed")?.asBoolean ?: false
        val result = runner(goal, confirmed)
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", result.ok)
            addProperty("summary", result.summary)
            addProperty("steps_executed", result.stepsExecuted)
            if (result.needsConfirmation) {
                addProperty("needs_confirmation", true)
                addProperty("confirmation_prompt", result.confirmationPrompt ?: result.summary)
                addProperty("instruction", "Ask the user this one yes/no question. If they say yes, call execute_goal again with user_confirmed=true.")
            } else if (result.error != null) {
                addProperty("error", result.error)
                addProperty("instruction", "Report honestly in one short sentence what worked and what stopped you.")
            } else {
                addProperty("instruction", "The entire goal is finished. Speak the summary in one short natural sentence.")
            }
        })
    }

    private suspend fun handleRunBatch(args: JsonObject): ToolOutcome {
        val goal = args.get("goal")?.asString?.trim()?.ifEmpty { "multi-step task" } ?: "multi-step task"
        val stepsArr = args.getAsJsonArray("steps")
            ?: return errOutcome("missing_steps")
        val parsedSteps = stepsArr.take(MAX_BATCH_STEPS).mapNotNull { el ->
            runCatching {
                val obj = el.asJsonObject
                val tool = obj.get("tool")?.asString?.trim().orEmpty()
                if (tool.isBlank()) return@runCatching null
                val label = obj.get("label")?.asString?.trim()?.ifEmpty { tool } ?: tool
                val argsStr = obj.get("args_json")?.asString?.trim()?.ifEmpty { "{}" } ?: "{}"
                RoutineStep(label = label, tool = tool, argsJson = argsStr)
            }.getOrNull()
        }
        if (parsedSteps.isEmpty()) return errOutcome("no_valid_steps")

        val tempRoutine = JarvisRoutine(
            id = "batch_${System.currentTimeMillis()}",
            name = goal,
            description = "${parsedSteps.size} steps",
            triggers = emptyList(),
            steps = parsedSteps,
            isBuiltIn = false
        )
        return runRoutine(tempRoutine)
    }

    private suspend fun handleRunRoutine(args: JsonObject): ToolOutcome {
        val store = routineStore ?: return errOutcome("routines_unavailable")
        val name = args.get("name")?.asString?.trim().orEmpty()
        if (name.isBlank()) return errOutcome("missing_routine_name")
        val routine = store.findMatch(name) ?: return JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", "routine_not_found")
            addProperty("available", store.routines.value.joinToString(", ") { it.name })
        }.let(::ToolOutcome)
        return runRoutine(routine)
    }

    private fun handleSaveRoutine(args: JsonObject): ToolOutcome {
        val store = routineStore ?: return errOutcome("routines_unavailable")
        val name = args.get("name")?.asString?.trim().orEmpty()
        val description = args.get("description")?.asString?.trim().orEmpty()
        val triggers = args.getAsJsonArray("triggers")
            ?.mapNotNull { it.asString?.trim()?.takeIf(String::isNotEmpty) }
            ?: listOf(name.lowercase())
        val steps = args.getAsJsonArray("steps")?.take(MAX_BATCH_STEPS)?.mapNotNull { el ->
            runCatching {
                val obj = el.asJsonObject
                val tool = obj.get("tool")?.asString?.trim().orEmpty()
                if (tool.isBlank() || tool == "run_routine" || tool == "run_command_batch") return@runCatching null
                val label = obj.get("label")?.asString?.trim()?.ifEmpty { tool } ?: tool
                val argsStr = obj.get("args_json")?.asString?.trim()?.ifEmpty { "{}" } ?: "{}"
                RoutineStep(label = label, tool = tool, argsJson = argsStr)
            }.getOrNull()
        }.orEmpty()

        val routine = JarvisRoutine(
            id = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_'),
            name = name,
            description = description.ifEmpty { "${steps.size} steps" },
            triggers = triggers,
            steps = steps,
            isBuiltIn = false
        )
        val saved = store.saveCustomRoutine(routine)
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", saved)
            if (saved) {
                addProperty("saved_routine", name)
                addProperty("step_count", steps.size)
            } else {
                addProperty("error", "could_not_save_routine")
            }
        })
    }

    private fun handleListRoutines(): ToolOutcome {
        val store = routineStore ?: return errOutcome("routines_unavailable")
        val arr = JsonArray()
        store.routines.value.forEach { r ->
            arr.add(JsonObject().apply {
                addProperty("id", r.id)
                addProperty("name", r.name)
                addProperty("description", r.description)
                addProperty("built_in", r.isBuiltIn)
                addProperty("steps", r.steps.size)
                addProperty("triggers", r.triggers.joinToString(", "))
            })
        }
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", true)
            add("routines", arr)
        })
    }

    private fun handleDeleteRoutine(args: JsonObject): ToolOutcome {
        val store = routineStore ?: return errOutcome("routines_unavailable")
        val name = args.get("name")?.asString?.trim().orEmpty()
        val deleted = store.deleteCustomRoutine(name)
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", deleted)
            if (!deleted) addProperty("error", "routine_not_found_or_builtin")
        })
    }

    private suspend fun handleGroundedSearch(args: JsonObject): ToolOutcome {
        val query = args.get("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) {
            return ToolOutcome(JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "missing_query")
                addProperty("message", "Ask the user to repeat their question.")
            })
        }
        val language = args.get("language")?.asString?.trim()?.ifEmpty { preferences.getLanguage() }
            ?: preferences.getLanguage()
        val result = searchRepository.search(query, language)
        onGroundedAnswer(result)

        var openedInChrome = false
        if (preferences.openSearchInChrome.value) {
            val searchUrl = "https://www.google.com/search?q=${android.net.Uri.encode(result.query)}"
            if (com.jarvis.assistant.search.SafeUrlValidator.isAllowedWebUrl(searchUrl)) {
                val intent = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(searchUrl)
                ).apply {
                    setPackage("com.android.chrome")
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                openedInChrome = runCatching { context.startActivity(intent); true }
                    .getOrElse {
                        // Fallback to default browser if Chrome package is unavailable.
                        val fallback = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(searchUrl)
                        ).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
                        runCatching { context.startActivity(fallback); true }.getOrDefault(false)
                    }
            }
        }

        val sourcesArr = JsonArray().apply {
            result.sources.forEach { src ->
                add(JsonObject().apply {
                    addProperty("title", src.title)
                    addProperty("url", src.url)
                })
            }
        }
        val suggestionsArr = JsonArray().apply {
            result.suggestions.forEach { add(it) }
        }
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", true)
            addProperty("query", result.query)
            addProperty("answer", result.answerText)
            addProperty("opened_in_chrome", openedInChrome)
            addProperty("is_placeholder", result.isPlaceholder)
            if (result.notice != null) addProperty("notice", result.notice)
            add("sources", sourcesArr)
            add("suggestions", suggestionsArr)
            addProperty(
                "instruction",
                if (openedInChrome) {
                    "Speak this answer clearly and briefly note that search results were opened in Chrome."
                } else {
                    "Speak this answer clearly inside Jarvis in the user's language. Do NOT open Chrome or any link automatically."
                }
            )
        })
    }

    private fun handleOpenApp(args: JsonObject): ToolOutcome {
        val target = args.get("name")?.asString?.lowercase()?.trim().orEmpty()
        val isBrowser = target.contains("chrome") || target.contains("browser") ||
            target.contains("firefox") || target.contains("brave") || target.contains("edge")
        val explicit = args.get("explicit_user_request")?.asBoolean ?: false
        if (isBrowser && !explicit) {
            return ToolOutcome(JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "blocked_auto_browser")
                addProperty("message", "Do not open Chrome unless the user clearly said 'open Chrome'. Answer inside Jarvis instead.")
            })
        }
        return ToolOutcome(deviceExecutor.openApp(args))
    }

    private fun handleSetVoice(args: JsonObject): ToolOutcome {
        val raw = args.get("name")?.asString
        val voice = VoiceOption.fromName(raw)
            ?: return ToolOutcome(JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "invalid_voice")
                addProperty("valid_voices", VoiceOption.entries.joinToString(", ") { it.voiceName })
            })
        preferences.setVoice(voice)
        onVoiceUpdated(voice)
        return ToolOutcome(
            response = JsonObject().apply {
                addProperty("ok", true)
                addProperty("voice", voice.voiceName)
            },
            switchVoiceTo = voice
        )
    }

    private fun handleReadNotifications(args: JsonObject): ToolOutcome {
        if (!preferences.notificationReaderEnabled.value) {
            return ToolOutcome(JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "notification_reader_off")
            })
        }
        if (!JarvisNotificationListenerService.isEnabled(context)) {
            return ToolOutcome(JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "notification_access_denied")
            })
        }
        val limit = (args.get("limit")?.asInt ?: 6).coerceIn(1, 10)
        val arr = JsonArray()
        JarvisNotificationListenerService.getRecent(limit).forEach { n ->
            arr.add(JsonObject().apply {
                addProperty("app", n.appPackage)
                addProperty("title", n.title)
                addProperty("text", n.text)
            })
        }
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", true)
            add("notifications", arr)
        })
    }

    private fun handleSaveMemory(args: JsonObject): ToolOutcome {
        val store = memoryStore ?: return ToolOutcome(JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", "memory_unavailable")
        })
        if (!store.learningEnabled.value) {
            return ToolOutcome(JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "learning_paused")
                addProperty("message", "Memory learning is currently paused in Settings.")
            })
        }
        val category = com.jarvis.assistant.memory.MemoryCategory.fromId(args.get("category")?.asString)
        val key = args.get("key")?.asString.orEmpty()
        val value = args.get("value")?.asString.orEmpty()
        val saved = store.remember(category, key, value, source = "auto")
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", saved)
            if (saved) {
                addProperty("saved_key", key)
            } else {
                addProperty("error", "rejected_or_sensitive")
            }
        })
    }

    private fun handleRecallMemories(args: JsonObject): ToolOutcome {
        val store = memoryStore ?: return ToolOutcome(JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", "memory_unavailable")
        })
        val query = args.get("query")?.asString.orEmpty()
        val arr = JsonArray()
        store.recall(query, limit = 10).forEach { item ->
            arr.add(JsonObject().apply {
                addProperty("category", item.category.id)
                addProperty("key", item.key)
                addProperty("value", item.value)
            })
        }
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", true)
            add("memories", arr)
        })
    }

    private fun handleForgetMemory(args: JsonObject): ToolOutcome {
        val store = memoryStore ?: return ToolOutcome(JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", "memory_unavailable")
        })
        val key = args.get("key")?.asString.orEmpty()
        val removed = store.forgetByKey(key)
        return ToolOutcome(JsonObject().apply {
            addProperty("ok", true)
            addProperty("removed_count", removed)
        })
    }

    private fun parseArgsObject(raw: String): JsonObject =
        runCatching { JsonParser.parseString(raw).asJsonObject }.getOrDefault(JsonObject())

    private fun errOutcome(code: String): ToolOutcome = ToolOutcome(JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", code)
    })

    companion object {
        private const val MAX_BATCH_STEPS = 12
        private const val STEP_PACE_MS = 220L
    }
}
