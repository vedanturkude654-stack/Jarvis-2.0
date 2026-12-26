package com.jarvis.assistant.data

import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.persona.PersonalityConfig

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
 * Single source of truth for dynamic offline wake phrases.
 * Active wake word follows the selected personality from [PersonalityConfig]
 * (e.g. "Hey Jarvis", "Hey Maya", "Hey Friday", "Hey Ultron", "Hey Venom").
 */
object WakePhrases {
    val PHRASES: List<String> = PersonalityConfig.specFor(Persona.JARVIS).wakePhrases + listOf("jarvis")

    val SEND_ACTIVATE_PHRASES: List<String> = PersonalityConfig.ALL.flatMap { spec ->
        val name = spec.persona.id.lowercase()
        listOf("send $name", "activate $name", "$name mode", "switch to $name")
    }

    val HINGLISH_MARATHI_PHRASES: List<String> = localizedPhrasesFor(Persona.JARVIS) + SEND_ACTIVATE_PHRASES

    fun primaryPhraseFor(persona: Persona): String =
        PersonalityConfig.specFor(persona).primaryWakePhrase

    private fun localizedPhrasesFor(persona: Persona): List<String> {
        val name = persona.id.lowercase()
        return listOf("are $name", "sun $name", "$name aik")
    }

    fun phrasesFor(
        mode: WakeLanguageMode,
        activePersona: Persona = Persona.JARVIS
    ): List<String> {
        val spec = PersonalityConfig.specFor(activePersona)
        val activeBase = spec.wakePhrases + listOf(spec.persona.id.lowercase())
        val localized = if (mode == WakeLanguageMode.HINGLISH_MARATHI) {
            localizedPhrasesFor(activePersona)
        } else {
            emptyList()
        }
        return (activeBase + localized + SEND_ACTIVATE_PHRASES).distinct()
    }

    fun grammarFor(
        mode: WakeLanguageMode,
        activePersona: Persona = Persona.JARVIS
    ): String = buildString {
        append('[')
        phrasesFor(mode, activePersona).forEach { phrase ->
            append('"').append(phrase).append("\",")
        }
        append("\"[unk]\"]")
    }

    fun isExactWakePhrase(
        text: String,
        mode: WakeLanguageMode = WakeLanguageMode.EN_US,
        activePersona: Persona = Persona.JARVIS
    ): Boolean {
        val normalized = normalize(text)
        return phrasesFor(mode, activePersona).contains(normalized)
    }

    /**
     * Matches multi-word wake phrases inside streaming Vosk partial output so activation
     * does not wait for trailing silence. Deliberately skips bare single-word names
     * in partials to avoid false triggers during normal conversation or TV audio.
     */
    fun matchWakePhraseInPartial(
        text: String,
        mode: WakeLanguageMode = WakeLanguageMode.EN_US,
        activePersona: Persona = Persona.JARVIS
    ): String? {
        val normalized = normalize(text)
        if (normalized.isEmpty() || normalized == "[unk]") return null

        val candidates = phrasesFor(mode, activePersona)
            .filter { it.contains(' ') }
            .sortedByDescending { it.length }
        for (phrase in candidates) {
            val pattern = Regex("(^|\\s)${Regex.escape(phrase)}(\\s|$)")
            if (pattern.containsMatchIn(normalized)) return phrase
        }
        return null
    }

    /** Maps explicit wake-time persona switch phrases to the target persona. */
    fun targetPersonaFor(text: String): Persona? {
        val norm = normalize(text)
        for (spec in PersonalityConfig.ALL) {
            val id = spec.persona.id.lowercase()
            if (norm == "send $id" || norm == "activate $id" || norm == "$id mode" || norm == "switch to $id") {
                return spec.persona
            }
        }
        return null
    }

    private fun normalize(text: String): String =
        text.trim().lowercase().replace(Regex("\\s+"), " ")
}
