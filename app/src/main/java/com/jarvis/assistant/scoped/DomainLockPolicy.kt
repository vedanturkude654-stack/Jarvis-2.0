package com.jarvis.assistant.scoped

import android.net.Uri
import java.net.URI
import java.util.Locale

/**
 * Enforces strict host allowlist rules across initial URLs, HTTP redirects,
 * WebView/CustomTab launches, and Accessibility navigation.
 *
 * Uses Android `Uri.parse()` at runtime and safely falls back to `java.net.URI`
 * when running inside plain JVM unit tests.
 */
object DomainLockPolicy {

    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val HOST_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*$")
    private val PIRACY_TOKENS = listOf(
        "magnet:", ".torrent", "piratebay", "thepiratebay", "1337x", "rarbg",
        "yts.", "kickasstorrent", "nyaa.si", "rutracker", "ext.to", "torrentgalaxy",
        "fmovies", "123movies", "putlocker", "soap2day", "vegamovies", "hdhub4u",
        "filmyzilla", "mp4moviez", "pagalworld", "cracked apk", "mod apk", "warez"
    )

    /** Currently active domain lock (checked by open_url / Accessibility guards). */
    @Volatile
    var activeLock: ScopedTaskRequest? = null
        private set

    fun activateLock(request: ScopedTaskRequest) {
        activeLock = request.copy(
            allowedHost = normalizeHost(request.allowedHost).orEmpty()
        )
    }

    fun releaseLock(taskId: String? = null) {
        val current = activeLock ?: return
        if (taskId == null || current.taskId == taskId) {
            activeLock = null
        }
    }

    private val NON_HOST_SCHEMES = setOf(
        "javascript", "data", "file", "content", "intent", "mailto", "tel", "sms", "blob", "about", "magnet"
    )

    /** Extracts and normalizes a hostname from a full URL or bare host string. */
    fun normalizeHost(rawHostOrUrl: String?): String? {
        if (rawHostOrUrl.isNullOrBlank()) return null
        val trimmed = rawHostOrUrl.trim()
        if (trimmed.any { it <= ' ' || it == '\u007f' }) return null

        // Block opaque URI schemes without "://" (e.g., javascript:alert(1), data:..., tel:123)
        if (!trimmed.contains("://")) {
            val firstColon = trimmed.indexOf(':')
            if (firstColon >= 0) {
                val beforeColon = trimmed.substring(0, firstColon).lowercase(Locale.ROOT)
                val afterColon = trimmed.substring(firstColon + 1)
                    .substringBefore('/').substringBefore('?').substringBefore('#')
                val isNumericPort = afterColon.isNotEmpty() && afterColon.all { it.isDigit() }
                if (!isNumericPort || beforeColon in NON_HOST_SCHEMES) return null
            }
        }

        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val scheme = extractScheme(withScheme)
        if (scheme == null || scheme !in ALLOWED_SCHEMES) return null

        // Block userinfo spoofing such as https://github.com@evil.com/file.apk
        val afterScheme = withScheme.substringAfter("://")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.contains('@')) return null
        if (authority.contains(':')) {
            val port = authority.substringAfter(':')
            if (port.isNotEmpty() && !port.all { it.isDigit() }) return null
        }

        val rawHost = parseHostSafely(withScheme) ?: authority.substringBefore(':')
        val cleaned = rawHost
            .trim()
            .trimEnd('.')
            .lowercase(Locale.ROOT)
        if (cleaned.isEmpty() || cleaned.length > 253) return null
        if (!HOST_REGEX.matches(cleaned)) return null
        return cleaned
    }

    /** Extracts the lowercase scheme (`http`, `https`, `javascript`, etc.). */
    fun extractScheme(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        val parsed = runCatching { Uri.parse(trimmed)?.scheme }.getOrNull()
        val fallback = if (parsed.isNullOrBlank()) {
            runCatching { URI(trimmed).scheme }.getOrNull()
        } else {
            parsed
        }
        return (fallback ?: trimmed.substringBefore(':', missingDelimiterValue = "")
            .takeIf { it.isNotEmpty() && !it.contains('/') && !it.contains('?') })
            ?.lowercase(Locale.ROOT)
    }

    /** Extracts a normalized host from a full URL only (returns null if no valid scheme/host). */
    fun extractHostFromUrl(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        val scheme = extractScheme(trimmed) ?: return null
        if (scheme !in ALLOWED_SCHEMES) return null
        return normalizeHost(trimmed)
    }

    /**
     * Checks whether [candidateUrlOrHost] strictly belongs to [allowedHost]
     * (exact match, or dot-boundary subdomain match when [allowedSubdomains] is true).
     */
    fun isAllowed(
        candidateUrlOrHost: String?,
        allowedHost: String?,
        allowedSubdomains: Boolean = true
    ): Boolean {
        val targetAllowed = normalizeHost(allowedHost) ?: return false
        val candidate = normalizeHost(candidateUrlOrHost) ?: return false
        if (candidate == targetAllowed) return true
        return allowedSubdomains && candidate.endsWith(".$targetAllowed")
    }

    /** Validates a full navigation URL against [request]. */
    fun validateNavigation(
        url: String?,
        request: ScopedTaskRequest,
        requireHttps: Boolean = false
    ): ScopedBlocker {
        if (url.isNullOrBlank()) return ScopedBlocker.INVALID_URL
        val trimmed = url.trim()
        val scheme = extractScheme(trimmed) ?: return ScopedBlocker.INVALID_URL
        if (scheme !in ALLOWED_SCHEMES) return ScopedBlocker.UNSAFE_SCHEME
        if (requireHttps && scheme != "https") return ScopedBlocker.UNSAFE_SCHEME
        val candidateHost = extractHostFromUrl(trimmed) ?: return ScopedBlocker.INVALID_URL
        return if (isAllowed(candidateHost, request.allowedHost, request.allowedSubdomains)) {
            ScopedBlocker.NONE
        } else {
            ScopedBlocker.BLOCKED_DOMAIN
        }
    }

    /** Resolves an HTTP redirect `Location` header against [baseUrl] and verifies it stays in domain. */
    fun resolveAndValidateRedirect(
        baseUrl: String,
        locationHeader: String?,
        request: ScopedTaskRequest,
        requireHttps: Boolean = false
    ): Pair<String?, ScopedBlocker> {
        if (locationHeader.isNullOrBlank()) return null to ScopedBlocker.INVALID_URL
        val resolved = runCatching {
            URI(baseUrl).resolve(locationHeader.trim()).toString()
        }.getOrNull() ?: return null to ScopedBlocker.INVALID_URL

        val blocker = validateNavigation(resolved, request, requireHttps = requireHttps)
        return if (blocker == ScopedBlocker.NONE) {
            resolved to ScopedBlocker.NONE
        } else {
            resolved to blocker
        }
    }

    /**
     * Checks an observed Accessibility/CustomTab/WebView URL or host against [activeLock].
     * Returns `ScopedBlocker.NONE` if no lock is active or navigation stays in the allowlist.
     */
    fun checkActiveNavigation(currentUrlOrHost: String?): ScopedBlocker {
        val lock = activeLock ?: return ScopedBlocker.NONE
        if (currentUrlOrHost.isNullOrBlank()) return ScopedBlocker.NONE
        val normalized = normalizeHost(currentUrlOrHost) ?: return ScopedBlocker.BLOCKED_DOMAIN
        return if (isAllowed(normalized, lock.allowedHost, lock.allowedSubdomains)) {
            ScopedBlocker.NONE
        } else {
            ScopedBlocker.BLOCKED_DOMAIN
        }
    }

    /** Rejects torrent/magnet/piracy-mirror tokens during scoped media lookup. */
    fun isPiracyOrTorrentText(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val lower = raw.lowercase(Locale.ROOT)
        return PIRACY_TOKENS.any { lower.contains(it) }
    }

    /** Normalizes a user-supplied URL or query into an initial HTTPS URL inside [request.allowedHost]. */
    fun buildInitialUrl(request: ScopedTaskRequest): Pair<String?, ScopedBlocker> {
        val allowed = normalizeHost(request.allowedHost) ?: return null to ScopedBlocker.INVALID_URL
        val input = request.queryOrUrl.trim()
        if (input.isBlank()) return "https://$allowed/" to ScopedBlocker.NONE

        val looksLikeUrl = input.contains("://") ||
            (input.contains('.') && !input.contains(' ') && !input.startsWith('.'))
        if (looksLikeUrl) {
            val candidate = if (input.contains("://")) input else "https://$input"
            val blocker = validateNavigation(
                candidate,
                request,
                requireHttps = request.mode == TaskMode.SOFTWARE_DOWNLOAD
            )
            return if (blocker == ScopedBlocker.NONE) candidate to ScopedBlocker.NONE else null to blocker
        }
        return "https://$allowed/" to ScopedBlocker.NONE
    }

    private fun parseHostSafely(url: String): String? {
        val androidHost = runCatching { Uri.parse(url)?.host }.getOrNull()
        if (!androidHost.isNullOrBlank()) return androidHost
        return runCatching { URI(url).host }.getOrNull()
    }
}
