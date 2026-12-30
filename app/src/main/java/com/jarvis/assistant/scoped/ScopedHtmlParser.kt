package com.jarvis.assistant.scoped

import java.net.URI
import java.util.Locale

/** Pure Kotlin HTML/metadata parser for grounded, strictly in-domain extraction. */
object ScopedHtmlParser {

    private val TITLE_REGEX = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val COMMENT_REGEX = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val SCRIPT_STYLE_REGEX = Regex("<(script|style|noscript|svg)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val TAG_REGEX = Regex("<[^>]+>")
    private val META_TAG_REGEX = Regex("<meta\\s+[^>]*>", RegexOption.IGNORE_CASE)
    private val LINK_TAG_REGEX = Regex("<link\\s+[^>]*>", RegexOption.IGNORE_CASE)
    private val ANCHOR_REGEX = Regex("<a\\s+[^>]*href\\s*=\\s*[\"']([^\"'#]+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ATTR_REGEX = Regex("([a-zA-Z0-9:_-]+)\\s*=\\s*[\"']([^\"']*)[\"']")
    private val DOWNLOAD_EXT_REGEX = Regex("\\.(apk|xapk|zip|tar\\.gz|tgz|pdf|dmg|exe|msi|deb|rpm|appimage)(\\?.*)?$", RegexOption.IGNORE_CASE)
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "what", "how", "why", "who",
        "where", "when", "can", "you", "get", "find", "download", "latest", "official",
        "about", "into", "your", "have", "are", "was", "were", "will", "hai", "aur", "par", "se", "ka", "ki", "ke"
    )

    fun extractTitle(html: String): String {
        val raw = TITLE_REGEX.find(html)?.groupValues?.getOrNull(1).orEmpty()
        return decodeEntities(raw).replace(Regex("\\s+"), " ").trim().take(140)
    }

    fun extractMeta(html: String, key: String): String? {
        val target = key.lowercase(Locale.ROOT)
        for (m in META_TAG_REGEX.findAll(html)) {
            val attrs = parseAttributes(m.value)
            val name = attrs["property"] ?: attrs["name"] ?: attrs["itemprop"]
            if (name?.equals(target, ignoreCase = true) == true) {
                val content = attrs["content"]?.let(::decodeEntities)?.trim()
                if (!content.isNullOrBlank()) return content.take(360)
            }
        }
        return null
    }

    fun extractCanonicalUrl(html: String, baseUrl: String): String? {
        for (m in LINK_TAG_REGEX.findAll(html)) {
            val attrs = parseAttributes(m.value)
            if (attrs["rel"]?.equals("canonical", ignoreCase = true) == true) {
                val href = attrs["href"]?.trim() ?: continue
                return runCatching { URI(baseUrl).resolve(href).toString() }.getOrNull()
            }
        }
        return null
    }

    fun extractMediaMetadata(html: String, pageUrl: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        extractMeta(html, "og:title")?.let { map["title"] = it }
            ?: extractTitle(html).takeIf { it.isNotBlank() }?.let { map["title"] = it }
        extractMeta(html, "og:description")?.let { map["description"] = it }
            ?: extractMeta(html, "description")?.let { map["description"] = it }
        extractMeta(html, "og:type")?.let { map["type"] = it }
        extractMeta(html, "og:image")?.let { map["thumbnail"] = it }
        extractMeta(html, "article:published_time")?.let { map["published"] = it }
        extractMeta(html, "author")?.let { map["author"] = it }
        Regex("\"duration\"\\s*:\\s*\"([^\"]{2,32})\"").find(html)?.groupValues?.getOrNull(1)?.let {
            map["duration"] = it
        }
        val canonical = extractCanonicalUrl(html, pageUrl) ?: extractMeta(html, "og:url")
        if (!canonical.isNullOrBlank()) map["canonical_url"] = canonical
        return map
    }

    fun stripHtmlToText(html: String): String {
        val withoutNoise = html
            .replace(COMMENT_REGEX, " ")
            .replace(SCRIPT_STYLE_REGEX, " ")
            .replace(Regex("<(br|p|div|li|h[1-6]|tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .replace(TAG_REGEX, " ")
        return decodeEntities(withoutNoise)
            .lines()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 24 }
            .joinToString("\n")
    }

    fun tokenizeQuery(query: String): Set<String> =
        query.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()

    /** Returns grounded snippets strictly from [html] and a 0.0..1.0 match confidence score. */
    fun extractGroundedExcerpts(
        html: String,
        pageUrl: String,
        query: String,
        maxExcerpts: Int = 4
    ): Pair<List<GroundedExcerpt>, Double> {
        val title = extractTitle(html).ifBlank { pageUrl }
        val lines = stripHtmlToText(html).lines().filter { it.length >= 30 }
        if (lines.isEmpty()) return emptyList<GroundedExcerpt>() to 0.0

        val tokens = tokenizeQuery(query)
        if (tokens.isEmpty()) {
            val top = lines.take(maxExcerpts).map {
                GroundedExcerpt(title = title, url = pageUrl, snippet = it.take(280))
            }
            return top to if (top.isNotEmpty()) 0.55 else 0.0
        }

        val scored = lines.mapNotNull { line ->
            val lower = line.lowercase(Locale.ROOT)
            val hits = tokens.count { lower.contains(it) }
            if (hits == 0) null else Pair(hits, line)
        }.sortedByDescending { it.first }

        if (scored.isEmpty()) return emptyList<GroundedExcerpt>() to 0.0

        val matchedTokens = mutableSetOf<String>()
        val selected = mutableListOf<GroundedExcerpt>()
        val seenSnippets = mutableSetOf<String>()
        for ((_, line) in scored) {
            if (selected.size >= maxExcerpts) break
            val snippet = line.take(280)
            if (!seenSnippets.add(snippet)) continue
            val lower = snippet.lowercase(Locale.ROOT)
            tokens.forEach { if (lower.contains(it)) matchedTokens.add(it) }
            selected.add(GroundedExcerpt(title = title, url = pageUrl, snippet = snippet))
        }
        val coverage = matchedTokens.size.toDouble() / tokens.size.toDouble()
        val confidence = (0.35 + 0.60 * coverage).coerceIn(0.0, 0.95)
        return selected to confidence
    }

    /** Collects candidate follow-up links strictly inside [request.allowedHost]. */
    fun extractSameDomainLinks(
        html: String,
        baseUrl: String,
        request: ScopedTaskRequest,
        queryTokens: Set<String>,
        limit: Int = 5
    ): List<String> {
        val candidates = mutableListOf<Pair<Int, String>>()
        val seen = mutableSetOf<String>()
        for (m in ANCHOR_REGEX.findAll(html)) {
            val rawHref = m.groupValues[1].trim()
            if (rawHref.startsWith("javascript:", true) || rawHref.startsWith("mailto:", true)) continue
            val resolved = runCatching { URI(baseUrl).resolve(rawHref).toString() }.getOrNull() ?: continue
            if (DomainLockPolicy.validateNavigation(resolved, request) != ScopedBlocker.NONE) continue
            if (DomainLockPolicy.isPiracyOrTorrentText(resolved)) continue
            val normalized = resolved.substringBefore('#')
            if (!seen.add(normalized)) continue
            val label = decodeEntities(m.groupValues[2].replace(TAG_REGEX, " ")).lowercase(Locale.ROOT)
            val urlLower = normalized.lowercase(Locale.ROOT)
            val score = queryTokens.count { label.contains(it) || urlLower.contains(it) }
            if (score > 0) candidates.add(score to normalized)
        }
        return candidates
            .sortedByDescending { it.first }
            .take(limit)
            .map { it.second }
    }

    /** Finds a direct software download link strictly inside [request.allowedHost]. */
    fun extractDownloadCandidateUrl(
        html: String,
        baseUrl: String,
        request: ScopedTaskRequest
    ): String? {
        val queryTokens = tokenizeQuery(request.queryOrUrl)
        var bestScore = -1
        var bestUrl: String? = null
        for (m in ANCHOR_REGEX.findAll(html)) {
            val rawHref = m.groupValues[1].trim()
            val resolved = runCatching { URI(baseUrl).resolve(rawHref).toString() }.getOrNull() ?: continue
            if (DomainLockPolicy.validateNavigation(resolved, request, requireHttps = true) != ScopedBlocker.NONE) {
                continue
            }
            val label = decodeEntities(m.groupValues[2].replace(TAG_REGEX, " ")).lowercase(Locale.ROOT)
            val lowerUrl = resolved.lowercase(Locale.ROOT)
            val hasExt = DOWNLOAD_EXT_REGEX.containsMatchIn(lowerUrl)
            val looksDownload = hasExt || lowerUrl.contains("download") || label.contains("download")
            if (!looksDownload) continue
            val score = (if (hasExt) 10 else 0) +
                (if (lowerUrl.contains("arm64") || lowerUrl.contains("android") || lowerUrl.endsWith(".apk")) 5 else 0) +
                queryTokens.count { lowerUrl.contains(it) || label.contains(it) } * 2
            if (score > bestScore) {
                bestScore = score
                bestUrl = resolved
            }
        }
        return bestUrl
    }

    fun isDirectDownloadUrl(url: String): Boolean =
        DOWNLOAD_EXT_REGEX.containsMatchIn(url.lowercase(Locale.ROOT))

    private fun parseAttributes(tag: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        for (m in ATTR_REGEX.findAll(tag)) {
            map[m.groupValues[1].lowercase(Locale.ROOT)] = m.groupValues[2]
        }
        return map
    }

    private fun decodeEntities(input: String): String = input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value
        }
}
