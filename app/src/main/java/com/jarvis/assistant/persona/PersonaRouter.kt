package com.jarvis.assistant.persona

/**
 * Routes one-command voice/text personality switches in English, Hindi, and Marathi
 * (e.g. "Maya mode", "switch to Friday", "माया मोड", "फ्रायडे सुरू कर", "activate Ultron").
 * Reads all built-in aliases from [PersonalityConfig] so adding a personality works automatically.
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

    /** Matches English, Hindi, and Marathi explicit personality-switch phrases. */
    fun detectRequestedPersona(
        transcript: String,
        customNames: Map<Persona, String> = emptyMap()
    ): Persona? {
        val text = transcript.trim().lowercase().replace(Regex("\\s+"), " ")
        if (text.isBlank()) return null

        for (spec in PersonalityConfig.ALL) {
            val candidates = linkedSetOf<String>()
            candidates.add(spec.persona.id.lowercase())
            spec.voiceAliases.forEach { alias ->
                val clean = alias.trim().lowercase()
                if (clean.length >= 2) candidates.add(clean)
            }
            val custom = customNames[spec.persona]?.trim()?.lowercase().orEmpty()
            if (custom.length >= 2) candidates.add(custom)

            for (name in candidates) {
                if (matchesSwitchPhrase(text, name)) return spec.persona
            }
        }
        return null
    }

    private fun matchesSwitchPhrase(text: String, name: String): Boolean {
        val e = Regex.escape(name)
        val isAscii = name.all { it.code < 128 }
        val wbStart = if (isAscii) "\\b" else "(?:^|\\s)"
        val wbEnd = if (isAscii) "\\b" else "(?:$|\\s)"
        val patterns = listOf(
            // English: "switch to Maya", "change to Friday", "Maya mode", "talk to Maya", "send/activate/call X"
            Regex("${wbStart}(?:send|activate|switch to|change to|talk to|be|enable|start)${wbEnd}\\s*$e$wbEnd"),
            Regex("$wbStart$e\\s*(?:mode|मोड|mod)$wbEnd"),
            // Hindi / Hinglish: "माया से बात करो", "फ्राइडे को बुलाओ", "माया चालू करो", "maya bana do"
            Regex("$wbStart$e\\s*(?:से बात|को बुला|चालू|शुरू|लगा|बना|se baat|ko bula|chalu|shuru|bana)"),
            // Marathi: "फ्रायडे सुरू कर", "माया चालू कर", "मायाला बोलव", "मायाशी बोल"
            Regex("$wbStart$e\\s*(?:सुरू कर|चालू कर|ला बोलव|शी बोल|लाव|suru kar|chalu kar|la bolav|shi bol)")
        )
        return patterns.any { it.containsMatchIn(text) }
    }

    /** Short spoken confirmation line used after switching cleanly. */
    fun handoffLineFor(target: Persona, displayName: String = PersonalityConfig.specFor(target).displayName): String {
        val spec = PersonalityConfig.specFor(target)
        return spec.confirmationLine.replace(spec.displayName, displayName)
    }

    fun resetCooldown() {
        lastSwitchAtMs = 0L
    }

    companion object {
        const val DEFAULT_COOLDOWN_MS = 1_500L
    }
}
