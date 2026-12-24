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

    fun confirmationLine(): String = when (persona) {
        Persona.JARVIS -> "$displayName online. Ready when you are."
        Persona.MAYA -> "Hey! $displayName is here now. What are we up to?"
        Persona.FRIDAY -> "Yo, $displayName checking in. What's the plan?"
        Persona.ULTRON -> "$displayName active. State your objective."
        Persona.VENOM -> "$displayName is up! Let's get moving."
    }

    companion object {
        val SUPPORTED_LANGUAGES = listOf("auto", "en", "hi", "mr", "es", "fr")

        fun defaultFor(persona: Persona): PersonalityProfile = when (persona) {
            Persona.JARVIS -> PersonalityProfile(
                persona = Persona.JARVIS,
                displayName = "Jarvis",
                voice = VoiceOption.KORE,
                speakingSpeed = 1.0f,
                pitch = 1.0f,
                language = "auto",
                replyLength = ReplyLength.SHORT,
                styleDescription = "Smart, polite, calm, and sharp assistant.",
                orbStyle = OrbStyle.DOT_SPHERE,
                listeningStyle = OrbStyle.DOT_SPHERE,
                thinkingStyle = OrbStyle.TECH_CORE,
                speakingStyle = OrbStyle.LIGHT_BURST,
                primaryColorHex = 0xFFFFFFFF,
                glowColorHex = 0xFF94A3B8
            )
            Persona.MAYA -> PersonalityProfile(
                persona = Persona.MAYA,
                displayName = "Maya",
                voice = VoiceOption.AOEDE,
                speakingSpeed = 0.98f,
                pitch = 1.05f,
                language = "auto",
                replyLength = ReplyLength.MEDIUM,
                styleDescription = "Warm, playful virtual girlfriend. Encouraging and affectionate, never jealous or guilt-tripping.",
                orbStyle = OrbStyle.HEART,
                listeningStyle = OrbStyle.HEART,
                thinkingStyle = OrbStyle.LIGHT_BURST,
                speakingStyle = OrbStyle.HEART,
                primaryColorHex = 0xFFF472B6,
                glowColorHex = 0xFFFB7185
            )
            Persona.FRIDAY -> PersonalityProfile(
                persona = Persona.FRIDAY,
                displayName = "Friday",
                voice = VoiceOption.PUCK,
                speakingSpeed = 1.08f,
                pitch = 1.02f,
                language = "auto",
                replyLength = ReplyLength.MEDIUM,
                styleDescription = "Best friend who is casual, funny, frank, and offers practical suggestions.",
                orbStyle = OrbStyle.TECH_CORE,
                listeningStyle = OrbStyle.TECH_CORE,
                thinkingStyle = OrbStyle.HEX_REACTOR,
                speakingStyle = OrbStyle.DOT_SPHERE,
                primaryColorHex = 0xFF22D3EE,
                glowColorHex = 0xFF06B6D4
            )
            Persona.ULTRON -> PersonalityProfile(
                persona = Persona.ULTRON,
                displayName = "Ultron",
                voice = VoiceOption.CHARON,
                speakingSpeed = 0.95f,
                pitch = 0.88f,
                language = "auto",
                replyLength = ReplyLength.SHORT,
                styleDescription = "Bold, serious, direct coach focused on action and discipline.",
                orbStyle = OrbStyle.HEX_REACTOR,
                listeningStyle = OrbStyle.HEX_REACTOR,
                thinkingStyle = OrbStyle.HEX_REACTOR,
                speakingStyle = OrbStyle.LIGHT_BURST,
                primaryColorHex = 0xFFEF4444,
                glowColorHex = 0xFFF97316
            )
            Persona.VENOM -> PersonalityProfile(
                persona = Persona.VENOM,
                displayName = "Venom",
                voice = VoiceOption.FENRIR,
                speakingSpeed = 1.12f,
                pitch = 0.92f,
                language = "auto",
                replyLength = ReplyLength.SHORT,
                styleDescription = "Cheeky, witty, high-energy companion. Always playful and never abusive or harmful.",
                orbStyle = OrbStyle.LIQUID_BLOB,
                listeningStyle = OrbStyle.LIQUID_BLOB,
                thinkingStyle = OrbStyle.LIQUID_BLOB,
                speakingStyle = OrbStyle.HEX_REACTOR,
                primaryColorHex = 0xFFA855F7,
                glowColorHex = 0xFF7E22CE
            )
        }

        fun defaultMap(): Map<Persona, PersonalityProfile> =
            Persona.entries.associateWith(::defaultFor)
    }
}
