package com.jarvis.assistant.ai

/**
 * Single registry mapping each [AiProviderPreset] to its [AiProviderAdapter].
 * Providers with a different wire format can be plugged in here without changing callers.
 */
object AiProviderRegistry {
    private val openAiAdapter by lazy { OpenAiCompatibleAdapter() }

    fun adapterFor(preset: AiProviderPreset): AiProviderAdapter = when (preset) {
        AiProviderPreset.GEMINI,
        AiProviderPreset.GROQ,
        AiProviderPreset.OPENROUTER,
        AiProviderPreset.OPENAI,
        AiProviderPreset.APINEX,
        AiProviderPreset.CUSTOM -> openAiAdapter
    }
}
