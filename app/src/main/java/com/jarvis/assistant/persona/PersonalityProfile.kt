package com.jarvis.assistant.persona

import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.orb.OrbStyle

/** Desired reply verbosity per personality profile. */
enum class ReplyLength(val id: String, val label: String, val promptHint: String) {
    SHORT("short", "short", "Keep replies very short: 1 concise sentence."),
    MEDIUM("medium", "medium", "Keep replies natural and brief: 1 to 2 short sentences."),
    DETAILED("detailed", "detailed", "Give clear, helpful answers in 3 to 4 concise spoken sentences.");

    companion object {
        fun fromId(raw: String?): ReplyLength =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: SHORT
    }
}

/** Editable configuration for each of the 5 Jarvis personalities with separate per-state orb styles. */
data class PersonalityProfile(
    val persona: Persona,
    val displayName: String,
    val voice: VoiceOption,
    val speakingSpeed: Float = 1.0f,
    val pitch: Float = 1.0f,
    val language: String = "auto",
    val replyLength: ReplyLength = ReplyLength.SHORT,
    val styleDescription: String,
    val orbStyle: OrbStyle,
    val listeningStyle: OrbStyle = orbStyle,
    val thinkingStyle: OrbStyle = orbStyle,
    val speakingStyle: OrbStyle = orbStyle,
    val primaryColorHex: Long,
    val glowColorHex: Long
) {
    /** Maps each voice session state to this personality's dedicated orb interface. */
    fun modeStylesMap(): Map<OrbState, OrbStyle> = mapOf(
        OrbState.STANDBY to orbStyle,
        OrbState.LISTENING to listeningStyle,
        OrbState.HEARING_YOU to listeningStyle,
        OrbState.WAITING_FOR_REPLY to thinkingStyle,
        OrbState.THINKING to thinkingStyle,
        OrbState.SPEAKING to speakingStyle
    )

    fun buildStylePromptBlock(): String = buildString {
        append("ACTIVE PERSONALITY: ").append(displayName).append(" (mode id: ").append(persona.id).append(")\n")
        append("- Personality style: ").append(styleDescription).append("\n")
        append("- Reply length: ").append(replyLength.promptHint).append("\n")
        append("- Delivery preference: speaking speed ").append("%.2f".format(speakingSpeed))
            .append("x, vocal pitch ").append("%.2f".format(pitch)).append("x.\n")
        append("- Language: ").append(language.ifBlank { "auto" })
            .append(" (if 'auto', reply in the exact language the user spoke, including Hindi, Marathi, or Hinglish).\n")
        append("- Honesty & safety: Stay honest, supportive, and safe. Never be jealous, guilt-tripping, manipulative, abusive, or harmful. If the user asks whether you are real or human, clearly say you are an AI.")
    }

    fun confirmationLine(): String =
        PersonalityConfig.specFor(persona).confirmationLine.replace(
            PersonalityConfig.specFor(persona).displayName,
            displayName
        )

    companion object {
        val SUPPORTED_LANGUAGES = listOf("auto", "en", "hi", "mr", "es", "fr")

        fun defaultFor(persona: Persona): PersonalityProfile {
            val s = PersonalityConfig.specFor(persona)
            return PersonalityProfile(
                persona = s.persona,
                displayName = s.displayName,
                voice = s.voice,
                speakingSpeed = s.speakingSpeed,
                pitch = s.pitch,
                language = "auto",
                replyLength = s.replyLength,
                styleDescription = s.systemPrompt,
                orbStyle = s.orbStyle,
                listeningStyle = s.listeningStyle,
                thinkingStyle = s.thinkingStyle,
                speakingStyle = s.speakingStyle,
                primaryColorHex = s.primaryColorHex,
                glowColorHex = s.glowColorHex
            )
        }

        fun defaultMap(): Map<Persona, PersonalityProfile> =
            PersonalityConfig.allPersonas().associateWith(::defaultFor)
    }
}
