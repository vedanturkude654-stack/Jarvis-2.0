package com.jarvis.assistant.persona

/**
 * Strictly routes voice personality switching ONLY on explicit:
 * "send <name>" or "activate <name>" (including custom renamed display names).
 */
class PersonaRouter(
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private var lastSwitchAtMs: Long = 0L

    fun maybeRoute(
        transcript: String,
        current: Persona,
        enabled: Boolean,
        customNames: Map<Persona, String> = emptyMap()
    ): Persona {
        if (!enabled) return current
        val now = clockMs()
        if (lastSwitchAtMs > 0L && now - lastSwitchAtMs < cooldownMs) return current

        val matched = detectRequestedPersona(transcript, customNames)
        if (matched != null && matched != current) {
            lastSwitchAtMs = now
            return matched
        }
        return current
    }

    /** Matches strictly "send <name>" or "activate <name>" (English + custom renamed names). */
    fun detectRequestedPersona(
        transcript: String,
        customNames: Map<Persona, String> = emptyMap()
    ): Persona? {
        val text = transcript.trim().lowercase().replace(Regex("\\s+"), " ")
        if (text.isBlank()) return null

        // Check each persona's built-in id and custom display name strictly with send/activate prefix.
        for (persona in Persona.entries) {
            val candidates = linkedSetOf(persona.id)
            val custom = customNames[persona]?.trim()?.lowercase().orEmpty()
            if (custom.length >= 2) candidates.add(custom)

            for (name in candidates) {
                if (matchesSendOrActivate(text, name)) return persona
            }
        }
        return null
    }

    private fun matchesSendOrActivate(text: String, name: String): Boolean {
        val escaped = Regex.escape(name)
        val pattern = Regex("\\b(?:send|activate)\\s+$escaped\\b")
        return pattern.containsMatchIn(text)
    }

    /** Short spoken confirmation line used after switching cleanly. */
    fun handoffLineFor(target: Persona, displayName: String = target.label.replaceFirstChar { it.uppercase() }): String =
        when (target) {
            Persona.JARVIS -> "$displayName online. How can I help?"
            Persona.MAYA -> "Hey! $displayName is here. What's on your mind?"
            Persona.FRIDAY -> "Hey, $displayName here. What's the plan?"
            Persona.ULTRON -> "$displayName active. State your objective."
            Persona.VENOM -> "$displayName is up! Let's go!"
        }

    fun resetCooldown() {
        lastSwitchAtMs = 0L
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 1_500L
    }
}
