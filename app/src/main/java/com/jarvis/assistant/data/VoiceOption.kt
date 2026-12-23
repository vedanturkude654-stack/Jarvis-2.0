package com.jarvis.assistant.data

/** Supported Gemini Live prebuilt voices. */
enum class VoiceOption(
    val voiceName: String,
    val isFemale: Boolean
) {
    AOEDE("Aoede", true),
    CHARON("Charon", false),
    KORE("Kore", true),
    FENRIR("Fenrir", false),
    PUCK("Puck", false),
    LEDA("Leda", true),
    ORUS("Orus", false),
    ZEPHYR("Zephyr", true);

    val displayName: String
        get() = voiceName.lowercase()

    companion object {
        val DEFAULT: VoiceOption = KORE

        fun fromName(raw: String?): VoiceOption? {
            if (raw.isNullOrBlank()) return null
            val normalized = raw.trim()
            return entries.firstOrNull { it.voiceName.equals(normalized, ignoreCase = true) }
        }
    }
}
