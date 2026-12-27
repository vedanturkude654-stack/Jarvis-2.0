package com.jarvis.assistant.ai

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/** Built-in AI provider presets using OpenAI-compatible endpoints (plus Custom). */
enum class AiProviderPreset(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val requiresApiKey: Boolean = true
) {
    GEMINI(
        id = "gemini",
        displayName = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-3.5-flash-lite"
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile"
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "google/gemini-2.5-flash-lite"
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4.1-mini"
    ),
    APINEX(
        id = "apinex",
        displayName = "APInex",
        defaultBaseUrl = "https://api.apinex.bond/v1",
        defaultModel = ""
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom",
        defaultBaseUrl = "",
        defaultModel = "",
        requiresApiKey = false
    );

    companion object {
        fun fromId(raw: String?): AiProviderPreset =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: GEMINI
    }
}

/** Normalized configuration passed into any [AiProviderAdapter]. */
data class AiProviderConfig(
    val provider: AiProviderPreset,
    val baseUrl: String,
    val apiKey: String,
    val model: String
)

enum class AiErrorKind(val code: String) {
    NO_INTERNET("no_internet"),
    INVALID_KEY("invalid_key"),
    NOT_FOUND("not_found"),
    RATE_LIMITED("rate_limited"),
    SERVER_ERROR("server_error"),
    TIMEOUT("timeout"),
    BAD_REQUEST("bad_request"),
    EMPTY_RESPONSE("empty_response"),
    UNKNOWN("unknown")
}

data class AiProviderError(
    val kind: AiErrorKind,
    val userMessage: String,
    val httpStatus: Int? = null,
    val detail: String? = null
)

data class AiToolDefinition(
    val name: String,
    val description: String,
    val parameters: JsonObject? = null
)

data class AiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

data class AiChatMessage(
    val role: String,
    val content: String? = null,
    val toolCalls: List<AiToolCall> = emptyList(),
    val toolCallId: String? = null,
    val name: String? = null
)

data class AiChatResult(
    val ok: Boolean,
    val text: String? = null,
    val toolCalls: List<AiToolCall> = emptyList(),
    val rawAssistantToolCallsJson: JsonArray? = null,
    val error: AiProviderError? = null,
    val latencyMs: Long = 0L
)

data class AiModelsResult(
    val ok: Boolean,
    val models: List<String> = emptyList(),
    val error: AiProviderError? = null
)

data class AiConnectionTestResult(
    val ok: Boolean,
    val message: String,
    val error: AiProviderError? = null,
    val latencyMs: Long = 0L
)
