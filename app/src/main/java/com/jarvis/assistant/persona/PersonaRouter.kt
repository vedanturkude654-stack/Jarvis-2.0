package com.jarvis.assistant.persona

/** Routes multi-persona handoffs from finalized transcripts with a 1500 ms cooldown. */
class PersonaRouter(
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private var lastSwitchAtMs: Long = 0L

    fun maybeRoute(transcript: String, current: Persona, enabled: Boolean): Persona {
        if (!enabled) return Persona.JARVIS
        val now = clockMs()
        if (lastSwitchAtMs > 0L && now - lastSwitchAtMs < cooldownMs) return current

        val text = transcript.lowercase()
        val matched = when {
            containsAny(text, "switch to maya", "talk to maya", "hey maya", "maya ko bulao") -> Persona.MAYA
            containsAny(text, "switch to friday", "talk to friday", "hey friday", "friday ko bhejo") -> Persona.FRIDAY
            containsAny(text, "switch to ultron", "talk to ultron", "hey ultron", "ultron") -> Persona.ULTRON
            containsAny(text, "switch to venom", "talk to venom", "hey venom", "venom") -> Persona.VENOM
            containsAny(text, "switch to jarvis", "back to jarvis", "hey jarvis", "are jarvis", "jarvis aik") -> Persona.JARVIS
            else -> null
        }

        if (matched != null && matched != current) {
            lastSwitchAtMs = now
            return matched
        }
        return current
    }

    /** Short spoken handoff line sent when transitioning cleanly between personas. */
    fun handoffLineFor(target: Persona): String = when (target) {
        Persona.JARVIS -> "Bringing Jarvis back."
        Persona.MAYA -> "Handing you over to Maya."
        Persona.FRIDAY -> "Routing to Friday."
        Persona.ULTRON -> "Passing control to Ultron."
        Persona.VENOM -> "Letting Venom take over."
    }

    fun resetCooldown() {
        lastSwitchAtMs = 0L
    }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any { phrase -> Regex("\\b${Regex.escape(phrase)}\\b").containsMatchIn(text) }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 1_500L
    }
}
