package com.jarvis.assistant.search

import android.net.Uri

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
 * Placeholder implementation used while Firebase AI Logic is disabled.
 * Returns clearly labeled preview content without calling external Gemini endpoints or opening a browser.
 */
class PlaceholderGroundedSearchRepository : GroundedSearchRepository {

    override suspend fun search(query: String, language: String): GroundedAnswer {
        val cleanQuery = query.trim().ifEmpty { "current info" }
        val encoded = Uri.encode(cleanQuery)
        val answer = when {
            language.startsWith("hi", ignoreCase = true) ->
                "\"$cleanQuery\" के लिए लाइव Google Search जवाब अभी उपलब्ध नहीं है। रीयल-टाइम समाचार, मौसम, दाम या स्कोर के लिए कृपया Firebase AI Logic चालू करें।"
            language.startsWith("mr", ignoreCase = true) ->
                "\"$cleanQuery\" साठी थेट Google Search उत्तर सध्या उपलब्ध नाही. ताज्या बातम्या, हवामान, किमती किंवा स्कोअरसाठी कृपया Firebase AI Logic चालू करा."
            else ->
                "Live Google Search grounding is paused because Firebase AI Logic is not enabled yet. Once Firebase is enabled, Jarvis will answer \"$cleanQuery\" right here with live sources."
        }
        return GroundedAnswer(
            query = cleanQuery,
            answerText = answer,
            sources = listOf(
                SearchSourceLink(
                    title = "Preview source: search \"$cleanQuery\" on Google",
                    url = "https://www.google.com/search?q=$encoded"
                ),
                SearchSourceLink(
                    title = "Preview source: Google News for \"$cleanQuery\"",
                    url = "https://news.google.com/search?q=$encoded"
                )
            ),
            suggestions = listOf(
                "$cleanQuery latest update",
                "$cleanQuery today",
                "$cleanQuery summary"
            ),
            isPlaceholder = true,
            notice = "Sample preview — enable Firebase AI Logic for live Grounding with Google Search."
        )
    }
}
