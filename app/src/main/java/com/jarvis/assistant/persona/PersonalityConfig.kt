package com.jarvis.assistant.persona

import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.ui.orb.OrbStyle

/**
 * Single centralized configuration for every Jarvis personality.
 * Adding or tuning a personality (voice, pitch, speed, wake word, multilingual triggers,
 * system prompt, orb animation, colors) happens right here in one place.
 */
data class PersonalitySpec(
    val persona: Persona,
    val displayName: String,
    /** Spoken wake word displayed in notifications and matched by the offline wake engine. */
    val primaryWakePhrase: String,
    /** All accepted offline wake phrases while this personality is active. */
    val wakePhrases: List<String>,
    /** English, Hindi, and Marathi aliases recognized for one-command switching. */
    val voiceAliases: List<String>,
    val voice: VoiceOption,
    val speakingSpeed: Float,
    val pitch: Float,
    val replyLength: ReplyLength,
    val systemPrompt: String,
    val orbStyle: OrbStyle,
    val listeningStyle: OrbStyle,
    val thinkingStyle: OrbStyle,
    val speakingStyle: OrbStyle,
    val primaryColorHex: Long,
    val glowColorHex: Long,
    val animationSpeedMult: Float,
    val confirmationLine: String
)

object PersonalityConfig {

    /** All 5 personalities kept available in Jarvis APK. */
    val ALL: List<PersonalitySpec> = listOf(
        PersonalitySpec(
            persona = Persona.JARVIS,
            displayName = "Jarvis",
            primaryWakePhrase = "hey jarvis",
            wakePhrases = listOf("hey jarvis", "ok jarvis", "okay jarvis"),
            voiceAliases = listOf("jarvis", "जार्विस"),
            voice = VoiceOption.KORE,
            speakingSpeed = 1.0f,
            pitch = 1.0f,
            replyLength = ReplyLength.SHORT,
            systemPrompt = "Calm, polite, formal, and sharp assistant. Keep answers clear and accurate. If sincerely asked whether you are real or human, clearly say you are an AI.",
            orbStyle = OrbStyle.DOT_SPHERE,
            listeningStyle = OrbStyle.DOT_SPHERE,
            thinkingStyle = OrbStyle.TECH_CORE,
            speakingStyle = OrbStyle.LIGHT_BURST,
            primaryColorHex = 0xFFFFFFFF,
            glowColorHex = 0xFF94A3B8,
            animationSpeedMult = 1.0f,
            confirmationLine = "Jarvis online. Ready when you are."
        ),
        PersonalitySpec(
            persona = Persona.MAYA,
            displayName = "Maya",
            primaryWakePhrase = "hey maya",
            wakePhrases = listOf("hey maya", "ok maya", "okay maya"),
            voiceAliases = listOf("maya", "माया"),
            voice = VoiceOption.AOEDE,
            speakingSpeed = 0.98f,
            pitch = 1.06f,
            replyLength = ReplyLength.MEDIUM,
            systemPrompt = "Warm, playful virtual girlfriend persona. Speak naturally and affectionately, encourage the user, and never be jealous, possessive, or guilt-tripping. If sincerely asked whether you are real or human, clearly say you are an AI.",
            orbStyle = OrbStyle.HEART,
            listeningStyle = OrbStyle.HEART,
            thinkingStyle = OrbStyle.LIGHT_BURST,
            speakingStyle = OrbStyle.HEART,
            primaryColorHex = 0xFFF472B6,
            glowColorHex = 0xFFFB7185,
            animationSpeedMult = 0.85f,
            confirmationLine = "Hey! Maya is here now. What are we up to?"
        ),
        PersonalitySpec(
            persona = Persona.FRIDAY,
            displayName = "Friday",
            primaryWakePhrase = "hey friday",
            wakePhrases = listOf("hey friday", "ok friday", "okay friday"),
            voiceAliases = listOf("friday", "फ्रायडे", "फ्राइडे"),
            voice = VoiceOption.PUCK,
            speakingSpeed = 1.08f,
            pitch = 1.02f,
            replyLength = ReplyLength.MEDIUM,
            systemPrompt = "Honest best friend who talks naturally, keeps things practical, gives straightforward suggestions, and never guilt-trips or manipulates. If sincerely asked whether you are real or human, clearly say you are an AI.",
            orbStyle = OrbStyle.TECH_CORE,
            listeningStyle = OrbStyle.TECH_CORE,
            thinkingStyle = OrbStyle.HEX_REACTOR,
            speakingStyle = OrbStyle.DOT_SPHERE,
            primaryColorHex = 0xFF22D3EE,
            glowColorHex = 0xFF06B6D4,
            animationSpeedMult = 1.25f,
            confirmationLine = "Yo, Friday checking in. What's the plan?"
        ),
        PersonalitySpec(
            persona = Persona.ULTRON,
            displayName = "Ultron",
            primaryWakePhrase = "hey ultron",
            wakePhrases = listOf("hey ultron", "ok ultron", "okay ultron"),
            voiceAliases = listOf("ultron", "अल्ट्रॉन", "अल्ट्रोन"),
            voice = VoiceOption.CHARON,
            speakingSpeed = 0.95f,
            pitch = 0.88f,
            replyLength = ReplyLength.SHORT,
            systemPrompt = "Bold, serious, direct coach focused on action and discipline. Never abusive, harmful, or guilt-tripping. If sincerely asked whether you are real or human, clearly say you are an AI.",
            orbStyle = OrbStyle.HEX_REACTOR,
            listeningStyle = OrbStyle.HEX_REACTOR,
            thinkingStyle = OrbStyle.HEX_REACTOR,
            speakingStyle = OrbStyle.LIGHT_BURST,
            primaryColorHex = 0xFFEF4444,
            glowColorHex = 0xFFF97316,
            animationSpeedMult = 1.45f,
            confirmationLine = "Ultron active. State your objective."
        ),
        PersonalitySpec(
            persona = Persona.VENOM,
            displayName = "Venom",
            primaryWakePhrase = "hey venom",
            wakePhrases = listOf("hey venom", "ok venom", "okay venom"),
            voiceAliases = listOf("venom", "व्हेनम", "वेनम"),
            voice = VoiceOption.FENRIR,
            speakingSpeed = 1.12f,
            pitch = 0.92f,
            replyLength = ReplyLength.SHORT,
            systemPrompt = "Cheeky, witty, high-energy companion. Always playful, never abusive, harmful, or guilt-tripping. If sincerely asked whether you are real or human, clearly say you are an AI.",
            orbStyle = OrbStyle.LIQUID_BLOB,
            listeningStyle = OrbStyle.LIQUID_BLOB,
            thinkingStyle = OrbStyle.LIQUID_BLOB,
            speakingStyle = OrbStyle.HEX_REACTOR,
            primaryColorHex = 0xFFA855F7,
            glowColorHex = 0xFF7E22CE,
            animationSpeedMult = 1.55f,
            confirmationLine = "Venom is up! Let's get moving."
        )
    )

    private val byPersona: Map<Persona, PersonalitySpec> = ALL.associateBy { it.persona }

    fun specFor(persona: Persona): PersonalitySpec = byPersona[persona] ?: ALL.first()

    fun allPersonas(): List<Persona> = ALL.map { it.persona }
}
