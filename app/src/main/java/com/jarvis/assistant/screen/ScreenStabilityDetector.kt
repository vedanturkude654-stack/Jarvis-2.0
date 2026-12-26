package com.jarvis.assistant.screen

import kotlinx.coroutines.delay

/** Pure-Kotlin stability and loading heuristics shared by JarvisAccessibilityService and unit tests. */
data class ScreenWindowText(
    val packageName: String,
    val title: String,
    val lines: List<String>
)

data class ScreenReadResult(
    val ok: Boolean,
    val source: String, // "accessibility", "ocr", "protected", "unreadable", "accessibility_off"
    val windows: List<ScreenWindowText> = emptyList(),
    val rawText: String = "",
    val isLoading: Boolean = false,
    val timedOutWaiting: Boolean = false,
    val isProtectedOrUnreadable: Boolean = false,
    val message: String? = null
)

data class StabilityProbe(
    val signature: String,
    val hasReadableText: Boolean,
    val isLoading: Boolean
)

object ScreenStabilityDetector {

    const val DEFAULT_TIMEOUT_MS = 8_000L
    const val POLL_INTERVAL_MS = 350L
    const val REQUIRED_STABLE_CHECKS = 3

    private val LOADING_CLASS_TOKENS = listOf(
        "ProgressBar",
        "CircularProgressIndicator",
        "LinearProgressIndicator",
        "ContentLoadingProgressBar",
        "SwipeRefreshLayout",
        "Shimmer",
        "Skeleton",
        "LoadingIndicator",
        "ActivityIndicator",
        "Spinner"
    )

    private val LOADING_TEXT_TOKENS = listOf(
        "loading",
        "please wait",
        "fetching",
        "refreshing",
        "लोड होत",
        "लोड हो रहा",
        "कृपया थांबा",
        "कृपया प्रतीक्षा"
    )

    fun isLoadingNode(
        className: String,
        text: String = "",
        contentDesc: String = "",
        stateDesc: String = "",
        hasIndeterminateRangeInfo: Boolean = false
    ): Boolean {
        if (hasIndeterminateRangeInfo) return true
        if (className.isNotBlank() && LOADING_CLASS_TOKENS.any { className.contains(it, ignoreCase = true) }) {
            // Note: android.widget.Spinner is a dropdown, not a loading indicator!
            if (!className.equals("android.widget.Spinner", ignoreCase = true) &&
                !className.endsWith(".AppCompatSpinner", ignoreCase = true)
            ) {
                return true
            }
        }
        val combined = "$text $contentDesc $stateDesc".lowercase().trim()
        if (combined.isNotEmpty() && combined.length <= 48 && LOADING_TEXT_TOKENS.any { combined.contains(it) }) {
            return true
        }
        return false
    }

    /**
     * Polls [probe] until the screen reports no loading indicators and the exact same content
     * signature across [requiredStableChecks] consecutive checks, or until [timeoutMs] expires.
     */
    suspend fun waitUntilStable(
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        pollIntervalMs: Long = POLL_INTERVAL_MS,
        requiredStableChecks: Int = REQUIRED_STABLE_CHECKS,
        clockMs: () -> Long = System::currentTimeMillis,
        sleepMs: suspend (Long) -> Unit = { delay(it) },
        probe: suspend () -> StabilityProbe
    ): Pair<StabilityProbe, Boolean> {
        val startMs = clockMs()
        var lastSignature: String? = null
        var stableStreak = 0
        var latest = probe()

        while (true) {
            if (!latest.isLoading && latest.signature == lastSignature) {
                stableStreak++
            } else {
                lastSignature = latest.signature
                stableStreak = if (!latest.isLoading) 1 else 0
            }

            if (stableStreak >= requiredStableChecks) {
                return latest to false
            }

            val elapsed = clockMs() - startMs
            if (elapsed >= timeoutMs) {
                return latest to true
            }

            val remaining = (timeoutMs - elapsed).coerceAtLeast(1L)
            sleepMs(minOf(pollIntervalMs, remaining))
            latest = probe()
        }
    }
}
