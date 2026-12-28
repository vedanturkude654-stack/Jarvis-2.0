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

    fun isStopPhrase(input: String): Boolean {
        val lower = input.lowercase().trim().replace(Regex("[.!?,।]+$"), "").trim()
        if (lower.isBlank() || lower.length > 36) return false
        return STOP_PHRASES.any { phrase ->
            if (phrase.all { it.code < 128 }) {
                Regex("\\b${Regex.escape(phrase)}\\b").containsMatchIn(lower)
            } else {
                lower == phrase || lower.split(Regex("\\s+")).contains(phrase) || lower.contains(phrase)
            }
        }
    }

    fun isResumePhrase(input: String): Boolean {
        val lower = input.lowercase().trim().replace(Regex("[.!?,।]+$"), "").trim()
        if (lower.isBlank() || lower.length > 48) return false
        return RESUME_PHRASES.any { phrase ->
            if (phrase.all { it.code < 128 }) {
                Regex("\\b${Regex.escape(phrase)}\\b").containsMatchIn(lower)
            } else {
                lower == phrase || lower.contains(phrase)
            }
        }
    }

    fun matchRoutine(input: String, routineStore: RoutineStore): JarvisRoutine? =
        routineStore.findMatch(input)

    fun parseDirectCommand(input: String): ParsedQuickCommand? {
        val raw = input.trim()
        val lower = raw.lowercase()
        if (lower.isBlank()) return null

        // Read Accessibility screen context (English, Hindi, Marathi)
        if (lower in setOf(
                "read my screen", "read screen", "what is on my screen", "what's on my screen",
                "स्क्रीन वाच", "स्क्रीनवर काय आहे", "स्क्रीन पर क्या है", "स्क्रीन पढ़ो"
            )
        ) {
            return ParsedQuickCommand("read_screen", JsonObject(), "reading screen...")
        }

        // Global Android navigation & system control shortcuts (English, Hindi, Marathi)
        val globalKey: Pair<String, String>? = when (lower) {
            "go back", "press back", "back", "मागे जा", "वापस जाओ", "पीछे जाओ" -> "back" to "going back"
            "go home", "home screen", "होम वर जा", "होम स्क्रीन", "होम पर जाओ" -> "home" to "going home"
            "open recents", "recent apps", "recents", "अलीकडील अ‍ॅप्स", "रीसेंट ऐप्स" -> "recents" to "opening recents"
            "open notifications", "show notifications", "pull down notifications", "नोटिफिकेशन उघड", "नोटिफिकेशन दिखाओ" -> "notifications" to "opening notifications"
            "open quick settings", "quick settings", "क्विक सेटिंग्ज उघड" -> "quick_settings" to "opening quick settings"
            "take screenshot", "take a screenshot", "screenshot", "स्क्रीनशॉट घे", "स्क्रीनशॉट लो" -> "screenshot" to "taking screenshot"
            "lock screen", "lock phone", "lock my phone", "फोन लॉक कर", "फोन लॉक करो" -> "lock_screen" to "locking phone"
            else -> null
        }
        if (globalKey != null) {
            return ParsedQuickCommand(
                "press_key",
                JsonObject().apply { addProperty("key", globalKey.first) },
                globalKey.second
            )
        }

        // Do Not Disturb direct toggles
        if (lower in setOf("turn on dnd", "enable dnd", "do not disturb on", "dnd on", "डीएनडी सुरू कर", "डीएनडी चालू करो")) {
            return ParsedQuickCommand("set_dnd", JsonObject().apply { addProperty("enabled", true) }, "DND → on")
        }
        if (lower in setOf("turn off dnd", "disable dnd", "do not disturb off", "dnd off", "डीएनडी बंद कर", "डीएनडी बंद करो")) {
            return ParsedQuickCommand("set_dnd", JsonObject().apply { addProperty("enabled", false) }, "DND → off")
        }

        // Screen brightness shortcut (English, Hindi, Marathi, Hinglish)
        val brightMatch = Regex("(?:set\\s+)?(?:brightness|ब्राइटनेस|चमक)\\s*(?:to|को|कर|करा)?\\s*(\\d{1,3})\\s*%?").find(lower)
        if (brightMatch != null) {
            val pct = brightMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 100)
            if (pct != null) {
                return ParsedQuickCommand(
                    "set_brightness",
                    JsonObject().apply { addProperty("level", pct) },
                    "brightness → $pct%"
                )
            }
        }

        // Screen Vision start/stop (English, Hindi, Marathi)
        if (lower in setOf(
                "look at my screen", "see my screen", "watch my screen",
                "माझी स्क्रीन बघ", "स्क्रीन बघ", "मेरी स्क्रीन देखो", "स्क्रीन देखो"
            )
        ) {
            return ParsedQuickCommand("start_screen_vision", JsonObject(), "starting screen vision")
        }
        if (lower in setOf(
                "stop looking", "stop screen vision", "stop screen share", "end screen vision",
                "बघणं थांबव", "स्क्रीन बघणे थांबव", "देखना बंद करो", "स्क्रीन शेयर बंद करो"
            )
        ) {
            return ParsedQuickCommand("stop_screen_vision", JsonObject(), "stopped screen vision")
        }

        // Music app preference (English, Marathi, Hindi)
        val prefEn = Regex("^(?:use|always use|set music app to)\\s+([a-z0-9 .]+?)\\s*(?:for music|for songs|from now|from now on)?$").find(lower)
        if (prefEn != null && (lower.contains("from now") || lower.contains("for music") || lower.contains("for songs") || lower.startsWith("always use") || lower.startsWith("set music app"))) {
            val appName = raw.substring(prefEn.groups[1]!!.range).trim()
            if (appName.isNotBlank()) {
                return ParsedQuickCommand(
                    "set_music_app",
                    JsonObject().apply { addProperty("app_name", appName) },
                    "music app → $appName"
                )
            }
        }
        val prefMr = Regex("(?:गाण्यासाठी|गाण्यांसाठी|म्युझिकसाठी)\\s+(.+?)\\s+(?:वापर|वापरा|वापरू)").find(raw)
        if (prefMr != null) {
            val appName = prefMr.groupValues[1].trim()
            if (appName.isNotBlank()) {
                return ParsedQuickCommand(
                    "set_music_app",
                    JsonObject().apply { addProperty("app_name", appName) },
                    "music app → $appName"
                )
            }
        }
        val prefHi = Regex("(?:गानों के लिए|गाने के लिए|म्यूजिक के लिए)\\s+(.+?)\\s+(?:यूज|इस्तेमाल|चलाओ|रखो|करो)").find(raw)
        if (prefHi != null) {
            val appName = prefHi.groupValues[1].trim()
            if (appName.isNotBlank()) {
                return ParsedQuickCommand(
                    "set_music_app",
                    JsonObject().apply { addProperty("app_name", appName) },
                    "music app → $appName"
                )
            }
        }

        // Flashlight (English, Hindi, Marathi, Hinglish)
        if (Regex("(flashlight|torch|टॉर्च|फ्लैशलाइट|फ्लॅशलाइट)\\s*(on|enable|chalu|shuru|चालू|सुरू|लावा|जलाओ)").containsMatchIn(lower) ||
            lower in setOf("turn on flashlight", "turn on torch", "torch chalu karo", "flashlight chalu karo", "टॉर्च चालू कर", "टॉर्च चालू करो")
        ) {
            return ParsedQuickCommand("set_flashlight", JsonObject().apply { addProperty("enabled", true) }, "flashlight on")
        }
        if (Regex("(flashlight|torch|टॉर्च|फ्लैशलाइट|फ्लॅशलाइट)\\s*(off|disable|band|बंद|बन्द|बंद कर|बंद करो)").containsMatchIn(lower) ||
            lower in setOf("turn off flashlight", "turn off torch", "torch band karo", "flashlight band karo", "टॉर्च बंद कर", "टॉर्च बंद करो")
        ) {
            return ParsedQuickCommand("set_flashlight", JsonObject().apply { addProperty("enabled", false) }, "flashlight off")
        }

        // Volume percentage (English, Hindi, Marathi, Hinglish)
        val volMatch = Regex("(?:set\\s+)?(?:(media|ring|alarm|call)\\s+)?(?:volume|vol|awaz|awaaz|awaj|आवाज|आवाज़|व्हॉल्यूम)\\s*(?:to|को|कर|करा)?\\s*(\\d{1,3})\\s*%?").find(lower)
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

        // Timer (English, Hindi, Marathi, Hinglish)
        val timerMatch = Regex("(?:timer|set\\s+(?:a\\s+)?)?\\s*(\\d+)\\s*(sec|secs|second|seconds|min|mins|minute|minutes|hr|hour|hours|सेकंड|मिनट|मिनिट|मिनिटांचा|तास|घंटे)").find(lower)
        if (timerMatch != null && (lower.contains("timer") || lower.contains("countdown") || lower.contains("टायमर") || lower.contains("टाइमर"))) {
            val value = timerMatch.groupValues[1].toIntOrNull() ?: 0
            val unit = timerMatch.groupValues[2]
            val seconds = when {
                unit.startsWith("h") || unit == "तास" || unit == "घंटे" -> value * 3600
                unit.startsWith("m") || unit.startsWith("मिन") -> value * 60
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

        // Play music using saved preferred music app
        val playMatch = Regex("^play\\s+(.+)").find(lower)
        if (playMatch != null && playMatch.groupValues[1].trim() !in setOf("music", "media", "audio")) {
            val query = raw.substring(playMatch.groups[1]!!.range).trim()
            return ParsedQuickCommand(
                "play_music",
                JsonObject().apply { addProperty("query", query) },
                "music: $query"
            )
        }

        // Media transport controls (English, Hindi, Marathi, Hinglish)
        when (lower) {
            "pause", "pause music", "pause media", "gana roko", "गाना रोको", "गाणं थांबव", "पॉज" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "pause") }, "media paused")
            "resume", "play", "resume music", "gana chalao", "गाना चलाओ", "गाणं सुरू कर" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "play") }, "media resumed")
            "next", "next song", "skip", "skip track", "agla gana", "अगला गाना", "पुढचं गाणं" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "next") }, "next track")
            "previous", "prev", "previous song", "pichla gana", "पिछला गाना", "मागील गाणं" ->
                return ParsedQuickCommand("media_control", JsonObject().apply { addProperty("action", "previous") }, "previous track")
        }

        // Battery / phone status (English, Hindi, Marathi, Hinglish)
        if (lower.contains("battery") || lower.contains("बैटरी") || lower.contains("बॅटरी") ||
            lower == "status" || lower == "phone status" || lower == "device status" ||
            lower == "फोन स्टेटस" || lower.contains("चार्जिंग")
        ) {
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

    val STOP_PHRASES = listOf(
        "stop", "stop it", "cancel", "never mind",
        "bas", "bas kar", "bas karo", "ruk", "ruko", "ruk jao", "band karo",
        "बस", "बस कर", "बस करो", "थांब", "थांबा", "थांबव", "रुक", "रुको", "बंद कर", "बंद करो"
    )

    val RESUME_PHRASES = listOf(
        "done", "i'm done", "im done", "finished", "continue", "resume",
        "go ahead", "proceed", "carry on", "next step",
        "ho gaya", "kar diya", "aage badho", "chalu rakho", "zala", "jhala", "pudhe ja",
        "हो गया", "कर दिया", "आगे बढ़ो", "जारी रखो", "झालं", "झाले", "केले", "पुढे जा"
    )
}
