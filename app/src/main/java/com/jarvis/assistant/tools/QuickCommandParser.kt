package com.jarvis.assistant.tools

import com.google.gson.JsonObject
import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.routines.RoutineStore

data class ParsedQuickCommand(
    val tool: String,
    val args: JsonObject,
    val label: String
)

/**
 * Parses common silent/typed or offline commands directly into structured tool calls
 * so routines, timers, volume, flashlight, math, navigation, and device status execute instantaneously.
 */
object QuickCommandParser {

    fun matchRoutine(input: String, routineStore: RoutineStore): JarvisRoutine? =
        routineStore.findMatch(input)

    fun parseDirectCommand(input: String): ParsedQuickCommand? {
        val raw = input.trim()
        val lower = raw.lowercase()
        if (lower.isBlank()) return null

        // Flashlight
        if (Regex("(flashlight|torch)\\s+(on|enable)").containsMatchIn(lower) ||
            lower == "turn on flashlight" || lower == "turn on torch"
        ) {
            return ParsedQuickCommand("set_flashlight", JsonObject().apply { addProperty("enabled", true) }, "flashlight on")
        }
        if (Regex("(flashlight|torch)\\s+(off|disable)").containsMatchIn(lower) ||
            lower == "turn off flashlight" || lower == "turn off torch"
        ) {
            return ParsedQuickCommand("set_flashlight", JsonObject().apply { addProperty("enabled", false) }, "flashlight off")
        }

        // Volume percentage (e.g. "volume 60", "set ring volume to 30%")
        val volMatch = Regex("(?:set\\s+)?(?:(media|ring|alarm|call)\\s+)?volume\\s+(?:to\\s+)?(\\d{1,3})\\s*%?").find(lower)
        if (volMatch != null) {
            val stream = volMatch.groupValues[1].ifBlank { "media" }
            val level = volMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: 50
            return ParsedQuickCommand(
                "set_volume",
                JsonObject().apply {
                    addProperty("level", level)
                    addProperty("stream", stream)
                },
                "$stream volume → $level%"
            )
        }

        // Timer (e.g. "timer 5 min", "set a 90 second timer")
        val timerMatch = Regex("(?:timer|set\\s+(?:a\\s+)?)\\s*(\\d+)\\s*(sec|secs|second|seconds|min|mins|minute|minutes|hr|hour|hours)").find(lower)
        if (timerMatch != null && (lower.contains("timer") || lower.contains("countdown"))) {
            val value = timerMatch.groupValues[1].toIntOrNull() ?: 0
            val unit = timerMatch.groupValues[2]
            val seconds = when {
                unit.startsWith("h") -> value * 3600
                unit.startsWith("m") -> value * 60
                else -> value
            }
            if (seconds > 0) {
                return ParsedQuickCommand(
                    "set_timer",
                    JsonObject().apply {
                        addProperty("seconds", seconds)
                        addProperty("label", "Jarvis timer")
                    },
                    "timer set (${value}${unit.first()})"
                )
            }
        }

        // Navigate
        val navMatch = Regex("^(?:navigate|directions|take me|route)\\s+(?:to\\s+)(.+)").find(lower)
        if (navMatch != null) {
            val dest = raw.substring(navMatch.groups[1]!!.range).trim()
            if (dest.isNotBlank()) {
                return ParsedQuickCommand(
                    "navigate_to",
                    JsonObject().apply { addProperty("destination", dest) },
                    "navigating to $dest"
                )
            }
        }

        // Play media
        val playMatch = Regex("^play\\s+(.+)").find(lower)
        if (playMatch != null && playMatch.groupValues[1].trim() !in setOf("music", "media", "audio")) {
            val query = raw.substring(playMatch.groups[1]!!.range).trim()
            return ParsedQuickCommand(
                "play_media_query",
                JsonObject().apply { addProperty("query", query) },
                "playing $query"
            )
        }

        // Media transport controls
        when (lower) {
            "pause", "pause music", "pause media" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "pause") }, "media paused")
            "resume", "play", "resume music" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "play") }, "media resumed")
            "next", "next song", "skip", "skip track" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "next") }, "next track")
            "previous", "prev", "previous song" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "previous") }, "previous track")
        }

        // Battery / phone status
        if (lower.contains("battery") || lower == "status" || lower == "phone status" || lower == "device status") {
            return ParsedQuickCommand("get_device_status", JsonObject(), "checking phone status")
        }

        // Calculate (e.g. "calc 24*7", "calculate 1500 + 18%", or bare math expression)
        val calcPrefix = Regex("^(?:calc|calculate|what is|math)\\s+([0-9+\\-*/^().\\s×÷,]+)$").find(lower)
        val exprCandidate = calcPrefix?.groupValues?.get(1)?.trim()
            ?: if (Regex("^[0-9][0-9+\\-*/^().\\s×÷,]+[0-9)]$").matches(lower) &&
                lower.any { it in "+-*/^×÷" }
            ) {
                lower
            } else {
                null
            }
        if (!exprCandidate.isNullOrBlank()) {
            return ParsedQuickCommand(
                "calculate",
                JsonObject().apply { addProperty("expression", exprCandidate) },
                "calculating $exprCandidate"
            )
        }

        // System settings
        val settingMatch = Regex("^open\\s+(wifi|wi-fi|bluetooth|sound|display|brightness|battery|dnd|location|gps|airplane|settings)\\s*(?:settings)?$").find(lower)
        if (settingMatch != null) {
            val page = settingMatch.groupValues[1]
            return ParsedQuickCommand(
                "open_system_setting",
                JsonObject().apply { addProperty("setting", page) },
                "opening $page settings"
            )
        }

        return null
    }
}
