package com.jarvis.assistant.agent

import java.util.concurrent.atomic.AtomicReference

/**
 * Strictly scoped, time-boxed OTP capture bridge.
 *
 * Security invariants:
 * - Only captures OTP codes during an ACTIVE user-initiated verification window (`openWindow`).
 * - Stores captured digits purely in an in-memory [CharArray] (never logged, never written to disk,
 *   never added to notification history, and never sent to any AI server).
 * - Immediately zeros (`'\u0000'`) the buffer on read (`consumeOtp`), close (`closeWindow`), or TTL expiry.
 */
object ScopedOtpBridge {

    const val DEFAULT_WINDOW_TTL_MS = 120_000L

    private data class OtpWindow(
        val senderHints: List<String>,
        val expectedLengths: Set<Int>,
        val openedAtMs: Long,
        val expiresAtMs: Long
    )

    private val activeWindow = AtomicReference<OtpWindow?>(null)
    private val capturedChars = AtomicReference<CharArray?>(null)
    @Volatile private var capturedAtMs: Long = 0L

    private val OTP_CONTEXT_HINT = Regex(
        "(?i)(otp|one[\\s-]*time|verification\\s*code|verify\\s*code|security\\s*code|passcode|login\\s*code|ओटीपी|सत्यापन|पडताळणी)"
    )
    private val DIGIT_RUN = Regex("(?<!\\d)(\\d{4,8})(?!\\d)")

    fun openWindow(
        senderHints: List<String> = emptyList(),
        expectedLengths: Set<Int> = setOf(4, 6),
        ttlMs: Long = DEFAULT_WINDOW_TTL_MS,
        nowMs: Long = System.currentTimeMillis()
    ) {
        clearCapturedBuffer()
        val boundedTtl = ttlMs.coerceIn(15_000L, 180_000L)
        activeWindow.set(
            OtpWindow(
                senderHints = senderHints.map { it.trim().lowercase() }.filter { it.isNotEmpty() },
                expectedLengths = expectedLengths.ifEmpty { setOf(4, 6) },
                openedAtMs = nowMs,
                expiresAtMs = nowMs + boundedTtl
            )
        )
    }

    fun isWindowActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        val window = activeWindow.get() ?: return false
        if (nowMs >= window.expiresAtMs) {
            closeWindow()
            return false
        }
        return true
    }

    fun hasCapturedOtp(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isWindowActive(nowMs)) return false
        return capturedChars.get() != null
    }

    /**
     * Evaluates an incoming notification/SMS strictly when a verification window is open.
     * Returns `true` only if a matching OTP was captured in memory (caller should still never cache/log it).
     */
    fun onIncomingText(
        sender: String,
        body: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val window = activeWindow.get() ?: return false
        if (nowMs >= window.expiresAtMs) {
            closeWindow()
            return false
        }
        val combined = "$sender $body"
        if (!OTP_CONTEXT_HINT.containsMatchIn(combined)) return false

        if (window.senderHints.isNotEmpty()) {
            val lowerSender = sender.lowercase()
            val lowerBody = body.lowercase()
            val senderMatched = window.senderHints.any { hint ->
                lowerSender.contains(hint) || lowerBody.contains(hint)
            }
            if (!senderMatched) return false
        }

        val code = extractCode(body, window.expectedLengths) ?: return false
        val previous = capturedChars.getAndSet(code.toCharArray())
        previous?.fill('\u0000')
        capturedAtMs = nowMs
        return true
    }

    /** Returns the captured OTP once, immediately zeros the memory buffer, and closes the window. */
    fun consumeOtp(nowMs: Long = System.currentTimeMillis()): String? {
        if (!isWindowActive(nowMs)) return null
        val chars = capturedChars.getAndSet(null) ?: return null
        return try {
            String(chars)
        } finally {
            chars.fill('\u0000')
            capturedAtMs = 0L
            activeWindow.set(null)
        }
    }

    fun closeWindow() {
        activeWindow.set(null)
        clearCapturedBuffer()
    }

    fun capturedTimestampMs(): Long = capturedAtMs

    private fun clearCapturedBuffer() {
        capturedChars.getAndSet(null)?.fill('\u0000')
        capturedAtMs = 0L
    }

    internal fun extractCode(text: String, expectedLengths: Set<Int>): String? {
        val candidates = DIGIT_RUN.findAll(text).map { it.groupValues[1] }.toList()
        return candidates.firstOrNull { it.length in expectedLengths }
            ?: candidates.firstOrNull()
    }
}
