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

/**
 * Single source of truth for offline wake phrases.
 * "Hey Jarvis" stays active in every mode. Personality switching accepts strictly "send <name>" / "activate <name>".
 */
object WakePhrases {
    val PHRASES: List<String> = listOf("hey jarvis", "ok jarvis", "okay jarvis", "jarvis")

    val SEND_ACTIVATE_PHRASES: List<String> = listOf(
        "send jarvis", "activate jarvis",
        "send maya", "activate maya",
        "send friday", "activate friday",
        "send ultron", "activate ultron",
        "send venom", "activate venom"
    )

    val HINGLISH_MARATHI_PHRASES: List<String> = listOf(
        "are jarvis",
        "jarvis aik"
    ) + SEND_ACTIVATE_PHRASES

    val EN_GRAMMAR_JSON: String = buildString {
        append('[')
        (PHRASES + SEND_ACTIVATE_PHRASES).distinct().forEach { phrase ->
            append('"').append(phrase).append("\",")
        }
        append("\"[unk]\"]")
    }

    val HINGLISH_MARATHI_GRAMMAR_JSON: String = buildString {
        append('[')
        (PHRASES + HINGLISH_MARATHI_PHRASES).distinct().forEach { phrase ->
            append('"').append(phrase).append("\",")
        }
        append("\"[unk]\"]")
    }

    fun grammarFor(mode: WakeLanguageMode): String = when (mode) {
        WakeLanguageMode.EN_US -> EN_GRAMMAR_JSON
        WakeLanguageMode.HINGLISH_MARATHI -> HINGLISH_MARATHI_GRAMMAR_JSON
    }

    fun phrasesFor(mode: WakeLanguageMode): List<String> = when (mode) {
        WakeLanguageMode.EN_US -> (PHRASES + SEND_ACTIVATE_PHRASES).distinct()
        WakeLanguageMode.HINGLISH_MARATHI -> (PHRASES + HINGLISH_MARATHI_PHRASES).distinct()
    }

    fun isExactWakePhrase(text: String, mode: WakeLanguageMode = WakeLanguageMode.EN_US): Boolean {
        val normalized = normalize(text)
        if (PHRASES.contains(normalized) || SEND_ACTIVATE_PHRASES.contains(normalized)) return true
        return mode == WakeLanguageMode.HINGLISH_MARATHI &&
            HINGLISH_MARATHI_PHRASES.contains(normalized)
    }

    /**
     * Matches multi-word wake phrases inside streaming Vosk partial output so activation
     * does not wait for trailing silence. Deliberately skips bare single-word "jarvis"
     * in partials to avoid false triggers during normal conversation or TV audio.
     */
    fun matchWakePhraseInPartial(text: String, mode: WakeLanguageMode = WakeLanguageMode.EN_US): String? {
        val normalized = normalize(text)
        if (normalized.isEmpty() || normalized == "[unk]") return null

        val candidates = phrasesFor(mode)
            .filter { it.contains(' ') }
            .sortedByDescending { it.length }
        for (phrase in candidates) {
            val pattern = Regex("(^|\\s)${Regex.escape(phrase)}(\\s|$)")
            if (pattern.containsMatchIn(normalized)) return phrase
        }
        return null
    }

    /** Maps strictly "send <name>" / "activate <name>" wake triggers to a target persona. */
    fun targetPersonaFor(text: String): Persona? = when (normalize(text)) {
        "send jarvis", "activate jarvis" -> Persona.JARVIS
        "send maya", "activate maya" -> Persona.MAYA
        "send friday", "activate friday" -> Persona.FRIDAY
        "send ultron", "activate ultron" -> Persona.ULTRON
        "send venom", "activate venom" -> Persona.VENOM
        else -> null
    }

    private fun normalize(text: String): String =
        text.trim().lowercase().replace(Regex("\\s+"), " ")
}
