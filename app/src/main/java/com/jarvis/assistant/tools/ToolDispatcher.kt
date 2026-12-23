package com.jarvis.assistant.tools

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.notifications.JarvisNotificationListenerService
import com.jarvis.assistant.planner.TaskPlanner

data class ToolOutcome(
    val response: JsonObject,
    val switchVoiceTo: VoiceOption? = null,
    val shouldCloseSession: Boolean = false
)

/** Routes all Gemini Live tool calls to device, screen, planner, notification, or voice handlers. */
class ToolDispatcher(
    private val context: Context,
    private val preferences: JarvisPreferences,
    private val planner: TaskPlanner = TaskPlanner(),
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

    suspend fun execute(name: String, args: JsonObject): ToolOutcome = when (name) {
        "set_alarm" -> ToolOutcome(deviceExecutor.setAlarm(args))
        "set_timer" -> ToolOutcome(deviceExecutor.setTimer(args))
        "open_url" -> ToolOutcome(deviceExecutor.openUrl(args))
        "call_contact" -> ToolOutcome(deviceExecutor.callContact(args))
        "media_control" -> ToolOutcome(deviceExecutor.mediaControl(args))
        "set_volume" -> ToolOutcome(deviceExecutor.setVolume(args))
        "set_flashlight" -> ToolOutcome(deviceExecutor.setFlashlight(args))
        "open_app" -> ToolOutcome(deviceExecutor.openApp(args))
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
        else -> ToolOutcome(JsonObject().apply {
            addProperty("ok", false)
            addProperty("error", "unknown_tool")
        })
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
}
