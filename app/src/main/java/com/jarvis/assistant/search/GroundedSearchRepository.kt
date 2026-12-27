package com.jarvis.assistant.search

import android.net.Uri
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.ai.AiChatMessage
import com.jarvis.assistant.ai.AiProviderPreset
import com.jarvis.assistant.ai.AiProviderRegistry
import com.jarvis.assistant.ai.AiProviderStore
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.network.GeminiApiDiagnostics
import com.jarvis.assistant.network.GeminiApiError
import com.jarvis.assistant.network.GeminiErrorKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class SearchSourceLink(
    val title: String,
    val url: String
)

data class GroundedAnswer(
    val query: String,
    val answerText: String,
    val sources: List<SearchSourceLink>,
    val suggestions: List<String>,
    val isPlaceholder: Boolean,
    val notice: String? = null
)

/** Single abstraction for in-app grounded search answers. */
interface GroundedSearchRepository {
    suspend fun search(query: String, language: String): GroundedAnswer
}

/** Safe URL validator allowing only http/https links before opening in a browser on user tap. */
object SafeUrlValidator {
    fun isAllowedWebUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }
}

/**
 * Real in-app research repository powered by Gemini REST generateContent with Google Search grounding,
 * OR any configured OpenAI-compatible provider (Groq, OpenRouter, OpenAI, APInex, Custom) via [AiProviderRegistry].
 */
class GeminiGroundedSearchRepository(
    private val preferences: JarvisPreferences,
    private val aiProviderStore: AiProviderStore? = null,
    private val httpClient: OkHttpClient = GeminiApiDiagnostics.buildRestClient()
) : GroundedSearchRepository {

    override suspend fun search(query: String, language: String): GroundedAnswer =
        withContext(Dispatchers.IO) {
            val cleanQuery = query.trim().ifEmpty { "current news" }

            // Route non-Gemini providers through the separated OpenAI-compatible adapter layer.
            val activeCfg = aiProviderStore?.getActiveConfig()
            if (activeCfg != null && activeCfg.provider != AiProviderPreset.GEMINI) {
                val adapter = AiProviderRegistry.adapterFor(activeCfg.provider)
                val langHint = when {
                    language.startsWith("hi", ignoreCase = true) -> "Reply in natural Hindi."
                    language.startsWith("mr", ignoreCase = true) -> "Reply in natural Marathi."
                    language.equals("auto", ignoreCase = true) || language.isBlank() ->
                        "Reply in the same language as the question (supports English, Hindi, Hinglish, Marathi)."
                    else -> "Reply in language code: $language."
                }
                val result = adapter.chatCompletions(
                    config = activeCfg,
                    messages = listOf(
                        AiChatMessage(
                            role = "system",
                            content = "You are Jarvis answering inside a phone app. Give a clear, concise, factual answer (2-5 short sentences, plain text, no markdown bullets). $langHint"
                        ),
                        AiChatMessage(role = "user", content = cleanQuery)
                    )
                )
                return@withContext if (result.ok && !result.text.isNullOrBlank()) {
                    GroundedAnswer(
                        query = cleanQuery,
                        answerText = result.text,
                        sources = emptyList(),
                        suggestions = listOf("$cleanQuery summary"),
                        isPlaceholder = false,
                        notice = "Answered by ${activeCfg.provider.displayName} (${activeCfg.model})."
                    )
                } else {
                    val err = result.error
                    GroundedAnswer(
                        query = cleanQuery,
                        answerText = err?.userMessage ?: "No response from ${activeCfg.provider.displayName}.",
                        sources = emptyList(),
                        suggestions = listOf("$cleanQuery summary"),
                        isPlaceholder = false,
                        notice = err?.detail?.take(120) ?: err?.kind?.code
                    )
                }
            }

            val apiKey = activeCfg?.apiKey?.takeIf { it.isNotBlank() } ?: preferences.getApiKey()
            if (apiKey.isNullOrBlank()) {
                return@withContext GroundedAnswer(
                    query = cleanQuery,
                    answerText = "Add an API key in Settings -> AI Provider so Jarvis can research \"$cleanQuery\" and answer right here.",
                    sources = emptyList(),
                    suggestions = emptyList(),
                    isPlaceholder = true,
                    notice = "API key required for live in-app research."
                )
            }

            var lastError: GeminiApiError? = null

            // Try search-grounded active Gemini models in order.
            for (model in GeminiApiDiagnostics.REST_MODELS) {
                val (grounded, err) = callGemini(apiKey, model, cleanQuery, language, useSearchTool = true)
                if (grounded != null) return@withContext grounded
                lastError = err
                if (err != null && !err.shouldTryFallbackModel) {
                    return@withContext errorAnswer(cleanQuery, err)
                }
            }

            // Fallback: direct Gemini answer without search tool if grounding isn't available on the key/model.
            for (model in GeminiApiDiagnostics.REST_MODELS) {
                val (direct, err) = callGemini(apiKey, model, cleanQuery, language, useSearchTool = false)
                if (direct != null) return@withContext direct
                lastError = err
                if (err != null && !err.shouldTryFallbackModel) {
                    return@withContext errorAnswer(cleanQuery, err)
                }
            }

            val finalErr = lastError ?: GeminiApiError(
                kind = GeminiErrorKind.UNKNOWN,
                userMessage = "Research failed without a response from Gemini."
            )
            errorAnswer(cleanQuery, finalErr)
        }

    private fun errorAnswer(query: String, err: GeminiApiError): GroundedAnswer = GroundedAnswer(
        query = query,
        answerText = err.userMessage,
        sources = emptyList(),
        suggestions = listOf("$query summary"),
        isPlaceholder = false,
        notice = err.detail?.take(120) ?: err.kind.code
    )

    private fun callGemini(
        apiKey: String,
        model: String,
        query: String,
        language: String,
        useSearchTool: Boolean
    ): Pair<GroundedAnswer?, GeminiApiError?> {
        val langHint = when {
            language.startsWith("hi", ignoreCase = true) -> "Reply in natural Hindi."
            language.startsWith("mr", ignoreCase = true) -> "Reply in natural Marathi."
            language.equals("auto", ignoreCase = true) || language.isBlank() ->
                "Reply in the same language as the question (supports English, Hindi, Hinglish, Marathi)."
            else -> "Reply in language code: $language."
        }
        val prompt = buildString {
            append("You are Jarvis answering inside a phone app. ")
            append("Give a clear, concise, factual answer (2-5 short sentences, plain text, no markdown bullets). ")
            append(langHint).append(' ')
            append("Question: ").append(query)
        }

        val bodyJson = JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("role", "user")
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", prompt) })
                    })
                })
            })
            if (useSearchTool) {
                add("tools", JsonArray().apply {
                    add(JsonObject().apply { add("google_search", JsonObject()) })
                })
            }
        }

        val url = GeminiApiDiagnostics.generateContentUrl(model)
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey.trim())
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    GeminiApiDiagnostics.logHttpError("search", "$model(grounded=$useSearchTool)", response.code, raw)
                    return null to GeminiApiDiagnostics.classifyHttpError(response.code, raw, model)
                }
                val parsed = parseGroundedResponse(raw, query, useSearchTool)
                if (parsed == null) {
                    GeminiApiDiagnostics.logInfo("search", "$model returned empty candidate (grounded=$useSearchTool)")
                    return null to GeminiApiError(GeminiErrorKind.UNKNOWN, "Gemini returned an empty answer for \"$query\".", model = model)
                }
                parsed to null
            }
        } catch (err: Throwable) {
            GeminiApiDiagnostics.logException("search", model, err)
            null to GeminiApiDiagnostics.classifyThrowable(err, model)
        }
    }

    private fun parseGroundedResponse(raw: String, query: String, grounded: Boolean): GroundedAnswer? {
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return null
        val candidate = root.getAsJsonArray("candidates")?.firstOrNull()?.asJsonObject ?: return null
        val parts = candidate.getAsJsonObject("content")?.getAsJsonArray("parts") ?: return null
        val answerText = parts.mapNotNull { el ->
            el.asJsonObject.get("text")?.asString?.trim()?.takeIf(String::isNotEmpty)
        }.joinToString("\n").trim()
        if (answerText.isBlank()) return null

        val metadata = candidate.getAsJsonObject("groundingMetadata")
        val sources = mutableListOf<SearchSourceLink>()
        metadata?.getAsJsonArray("groundingChunks")?.forEach { el ->
            val web = el.asJsonObject.getAsJsonObject("web") ?: return@forEach
            val url = web.get("uri")?.asString?.trim().orEmpty()
            val title = web.get("title")?.asString?.trim()?.ifEmpty { url } ?: url
            if (SafeUrlValidator.isAllowedWebUrl(url) && sources.none { it.url == url }) {
                sources.add(SearchSourceLink(title = title, url = url))
            }
        }

        val suggestions = metadata?.getAsJsonArray("webSearchQueries")
            ?.mapNotNull { it.asString?.trim()?.takeIf(String::isNotEmpty) }
            ?.distinct()
            ?.take(4)
            .orEmpty()

        return GroundedAnswer(
            query = query,
            answerText = answerText,
            sources = sources.take(5),
            suggestions = suggestions,
            isPlaceholder = false,
            notice = if (grounded && sources.isNotEmpty()) null
            else if (!grounded) "Answered directly by Gemini (live web search unavailable)."
            else null
        )
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

/**
 * Fallback placeholder kept only for previews/tests when no GeminiGroundedSearchRepository is provided.
 */
class PlaceholderGroundedSearchRepository : GroundedSearchRepository {

    override suspend fun search(query: String, language: String): GroundedAnswer {
        val cleanQuery = query.trim().ifEmpty { "current info" }
        return GroundedAnswer(
            query = cleanQuery,
            answerText = "Add your Gemini API key in Settings so Jarvis can research \"$cleanQuery\" right here.",
            sources = emptyList(),
            suggestions = emptyList(),
            isPlaceholder = true,
            notice = "API key required for live in-app research."
        )
    }
}
