package com.jarvis.assistant.search

import android.net.Uri
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.service.ServiceLogBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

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
 * Real in-app research repository powered by Gemini REST generateContent with Google Search grounding.
 * Uses the user's locally stored Gemini API key so all research, answers, and citations happen
 * strictly inside Jarvis without launching Chrome.
 */
class GeminiGroundedSearchRepository(
    private val preferences: JarvisPreferences,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
) : GroundedSearchRepository {

    override suspend fun search(query: String, language: String): GroundedAnswer =
        withContext(Dispatchers.IO) {
            val cleanQuery = query.trim().ifEmpty { "current news" }
            val apiKey = preferences.getApiKey()
            if (apiKey.isNullOrBlank()) {
                return@withContext GroundedAnswer(
                    query = cleanQuery,
                    answerText = "Add your Gemini API key in Settings so Jarvis can research \"$cleanQuery\" and answer right here.",
                    sources = emptyList(),
                    suggestions = emptyList(),
                    isPlaceholder = true,
                    notice = "API key required for live in-app research."
                )
            }

            // Try search-grounded Gemini models in order.
            for (model in SEARCH_MODELS) {
                val grounded = callGemini(apiKey, model, cleanQuery, language, useSearchTool = true)
                if (grounded != null) return@withContext grounded
            }

            // Fallback: direct Gemini answer without search tool if grounding isn't available on the key/model.
            val direct = callGemini(apiKey, SEARCH_MODELS.first(), cleanQuery, language, useSearchTool = false)
            if (direct != null) return@withContext direct

            ServiceLogBuffer.log("search", "all Gemini research attempts failed for query")
            GroundedAnswer(
                query = cleanQuery,
                answerText = "Couldn't complete live research for \"$cleanQuery\" right now. Check your internet connection or API key in Settings.",
                sources = emptyList(),
                suggestions = listOf("$cleanQuery summary"),
                isPlaceholder = false,
                notice = "Research request failed."
            )
        }

    private fun callGemini(
        apiKey: String,
        model: String,
        query: String,
        language: String,
        useSearchTool: Boolean
    ): GroundedAnswer? {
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
            add("generationConfig", JsonObject().apply {
                addProperty("temperature", 0.3)
            })
        }

        val encodedKey = Uri.encode(apiKey.trim())
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$encodedKey"
        val request = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return runCatching {
            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    ServiceLogBuffer.log("search", "$model HTTP ${response.code} (search=$useSearchTool)")
                    return null
                }
                parseGroundedResponse(raw, query, useSearchTool)
            }
        }.onFailure { err ->
            ServiceLogBuffer.log("search", "$model error: ${err.javaClass.simpleName}")
        }.getOrNull()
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
        private val SEARCH_MODELS = listOf(
            "gemini-2.5-flash",
            "gemini-2.0-flash"
        )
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
