package com.jarvis.assistant.tools

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.notifications.JarvisNotificationListenerService
import com.jarvis.assistant.planner.TaskPlanner
import com.jarvis.assistant.search.GroundedAnswer
import com.jarvis.assistant.search.GroundedSearchRepository
import com.jarvis.assistant.search.PlaceholderGroundedSearchRepository
import com.jarvis.assistant.service.ServiceLogBuffer

data class ToolOutcome(
    val response: JsonObject,
    val switchVoiceTo: VoiceOption? = null,
    val shouldCloseSession: Boolean = false
)

/** Routes all Gemini Live tool calls to device, search, screen, planner, notification, or voice handlers. */
class ToolDispatcher(
    private val context: Context,
    private val preferences: JarvisPreferences,
    private val planner: TaskPlanner = TaskPlanner(),
    private val searchRepository: GroundedSearchRepository = PlaceholderGroundedSearchRepository(),
    private val memoryStore: com.jarvis.assistant.memory.MemoryStore? = null,
    private val onGroundedAnswer: (GroundedAnswer) -> Unit = {},
    private val onVoiceUpdated: (VoiceOption) -> Unit = {}
) {
    private val deviceExecutor = DeviceToolExecutor(context)
    private val screenExecutor = ScreenToolExecutor(planner)

    fun resetTaskPlanner() {
        planner.reset()
    }

    fun cancelCurrentTask() {
        planner.cancel()
    }

    suspend fun execute(name: String, args: JsonObject): ToolOutcome {
        ServiceLogBuffer.log("tool", "call $name")
        return when (name) {
            "answer_with_search" -> handleGroundedSearch(args)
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
}
