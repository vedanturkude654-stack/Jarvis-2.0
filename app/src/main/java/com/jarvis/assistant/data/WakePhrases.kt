package com.jarvis.assistant.data

import com.jarvis.assistant.persona.Persona

/** Supported offline wake-word language packs. */
enum class WakeLanguageMode(val id: String, val label: String) {
    EN_US("en-us", "en-us"),
    HINGLISH_MARATHI("hinglish+marathi", "hinglish+marathi");

    companion object {
        fun fromId(raw: String?): WakeLanguageMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: EN_US
    }
}

/** Single source of truth for offline wake phrases across English and Hinglish/Marathi packs. */
object WakePhrases {
    val PHRASES: List<String> = listOf("hey jarvis", "ok jarvis", "jarvis")

    val HINGLISH_MARATHI_PHRASES: List<String> = listOf(
        "are jarvis",
        "jarvis aik",
        "maya ko bulao",
        "friday ko bhejo",
        "ultron",
        "venom"
    )

    val EN_GRAMMAR_JSON: String =
        "[\"hey jarvis\",\"ok jarvis\",\"jarvis\",\"[unk]\"]"

    val HINGLISH_MARATHI_GRAMMAR_JSON: String = buildString {
        append('[')
        (PHRASES + HINGLISH_MARATHI_PHRASES).forEach { phrase ->
            append('"').append(phrase).append("\",")
        }
        append("\"[unk]\"]")
    }

    fun grammarFor(mode: WakeLanguageMode): String = when (mode) {
        WakeLanguageMode.EN_US -> EN_GRAMMAR_JSON
        WakeLanguageMode.HINGLISH_MARATHI -> HINGLISH_MARATHI_GRAMMAR_JSON
    }

    fun isExactWakePhrase(text: String, mode: WakeLanguageMode = WakeLanguageMode.EN_US): Boolean {
        val normalized = normalize(text)
        if (PHRASES.contains(normalized)) return true
        return mode == WakeLanguageMode.HINGLISH_MARATHI &&
            HINGLISH_MARATHI_PHRASES.contains(normalized)
    }

    /** Maps a finalized wake trigger to a target persona when using persona callouts. */
    fun targetPersonaFor(text: String): Persona? = when (normalize(text)) {
        "maya ko bulao" -> Persona.MAYA
        "friday ko bhejo" -> Persona.FRIDAY
        "ultron" -> Persona.ULTRON
        "venom" -> Persona.VENOM
        "hey jarvis", "ok jarvis", "jarvis", "are jarvis", "jarvis aik" -> Persona.JARVIS
        else -> null
    }

    private fun normalize(text: String): String =
        text.trim().lowercase().replace(Regex("\\s+"), " ")
}
