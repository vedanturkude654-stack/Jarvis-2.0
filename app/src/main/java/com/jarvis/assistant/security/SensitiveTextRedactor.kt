package com.jarvis.assistant.security

/**
 * Centralized redactor blocking OTPs, PINs, passwords, CVVs, bearer tokens, and API keys
 * from ever being logged, persisted in memory, or sent to any AI server.
 */
object SensitiveTextRedactor {

    private val API_KEY_PATTERNS = listOf(
        Regex("Bearer\\s+[A-Za-z0-9._\\-+/=]{8,}", RegexOption.IGNORE_CASE),
        Regex("([?&]key=)[^&\\s\"']+"),
        Regex("\\bsk-[A-Za-z0-9_\\-]{8,}"),
        Regex("\\bgsk_[A-Za-z0-9_\\-]{8,}"),
        Regex("\\bAIza[A-Za-z0-9_\\-]{8,}"),
        Regex("\\bgh[pousr]_[A-Za-z0-9_]{12,}")
    )

    // Matches key/label + value for passwords, PINs, CVVs, secrets, and tokens (EN, HI, MR).
    private val LABELED_SECRET_PATTERN = Regex(
        "(?i)(password|passcode|passphrase|pin|otp|cvv|cvc|secret|api[\\s_-]*key|access[\\s_-]*token|पासवर्ड|पिन|ओटीपी)\\s*(?:is|code|:|=|-|है|आहे)?\\s*([A-Za-z0-9@#\$%^&*!._\\-]{4,32})"
    )

    // Matches 4-8 digit OTP/verification codes appearing in OTP/verification context (EN, HI, MR).
    private val OTP_CONTEXT_PATTERN = Regex(
        "(?i)\\b(otp|one[\\s-]*time[\\s-]*password|verification[\\s-]*code|verify[\\s-]*code|security[\\s-]*code|login[\\s-]*code|auth[\\s-]*code|mpin|upi\\s*pin)\\b"
    )
    private val DEVANAGARI_OTP_CONTEXT = listOf("ओटीपी", "सत्यापन कोड", "पिन", "पासवर्ड")
    private val OTP_DIGITS_PATTERN = Regex("(?<!\\d)\\d{4,8}(?!\\d)")

    private val SENSITIVE_KEYWORDS = listOf(
        "password", "passcode", "passphrase", "pin code", "mpin", "upi pin",
        "cvv", "cvc", "otp", "api key", "apikey", "aiza", "sk-", "gsk_",
        "bearer ", "access token", "secret key", "credit card", "debit card",
        "bank account", "ssn", "aadhaar", "पासवर्ड", "ओटीपी", "यूपीआय पिन"
    )

    /** Returns true when text likely contains a password, OTP, PIN, CVV, API key, or card/ID number. */
    fun containsSensitiveSecret(raw: String): Boolean {
        if (raw.isBlank()) return false
        val lower = raw.lowercase()
        if (SENSITIVE_KEYWORDS.any { lower.contains(it) }) return true
        if (API_KEY_PATTERNS.any { it.containsMatchIn(raw) }) return true
        if (OTP_CONTEXT_PATTERN.containsMatchIn(raw) && OTP_DIGITS_PATTERN.containsMatchIn(raw)) return true
        if (DEVANAGARI_OTP_CONTEXT.any { raw.contains(it) } && OTP_DIGITS_PATTERN.containsMatchIn(raw)) return true
        // Block sequences of 10+ digits (phone, account, card, Aadhaar numbers).
        return Regex("\\d{10,}").containsMatchIn(raw.replace(" ", "").replace("-", ""))
    }

    /** True when a notification message contains an OTP/PIN/password/API key that must never be forwarded. */
    fun isSensitiveNotification(title: String, text: String): Boolean {
        val combined = "$title $text"
        val lower = combined.lowercase()
        if (OTP_CONTEXT_PATTERN.containsMatchIn(combined) && OTP_DIGITS_PATTERN.containsMatchIn(combined)) return true
        if (DEVANAGARI_OTP_CONTEXT.any { combined.contains(it) }) return true
        return listOf("one-time password", "do not share", "verification code", "security code", "api key", "password", "cvv", "cvc", "upi pin", "mpin")
            .any { lower.contains(it) }
    }

    /** Masks API keys, bearer tokens, labeled secrets, and OTP digit codes inside any string. */
    fun redact(raw: String): String {
        if (raw.isBlank()) return raw
        var out = raw
            .replace(API_KEY_PATTERNS[0], "Bearer [REDACTED]")
            .replace(API_KEY_PATTERNS[1], "$1[REDACTED]")
            .replace(API_KEY_PATTERNS[2], "sk-[REDACTED]")
            .replace(API_KEY_PATTERNS[3], "gsk_[REDACTED]")
            .replace(API_KEY_PATTERNS[4], "AIza[REDACTED]")
            .replace(API_KEY_PATTERNS[5], "[REDACTED_TOKEN]")

        out = LABELED_SECRET_PATTERN.replace(out) { m ->
            "${m.groupValues[1]}: [REDACTED]"
        }

        val hasOtpContext = OTP_CONTEXT_PATTERN.containsMatchIn(out) ||
            DEVANAGARI_OTP_CONTEXT.any { out.contains(it) }
        if (hasOtpContext) {
            out = OTP_DIGITS_PATTERN.replace(out, "[OTP_REDACTED]")
        }
        return out
    }
}
