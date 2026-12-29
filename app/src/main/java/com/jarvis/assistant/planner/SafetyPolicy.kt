package com.jarvis.assistant.planner

/** Enforces hard safety boundaries on apps, sensitive fields, permissions, and destructive actions. */
object SafetyPolicy {

    private val BLOCKED_APP_TOKENS = listOf(
        "bank", "wallet", "pay", "gpay", "phonepe", "paytm", "venmo", "cashapp", "paypal",
        "chase", "wellsfargo", "citi", "hsbc", "barclays", "revolut", "stripe", "upi",
        "crypto", "metamask", "coinbase", "binance", "trustwallet", "phantom", "exodus",
        "ledger", "trezor", "blockchain", "web3wallet",
        "authenticator", "authy", "totp", "bitwarden", "1password", "lastpass", "keepass",
        "dashlane", "keychain", "passkey", "credential"
    )

    private val BLOCKED_PERMISSION_TOKENS = listOf(
        "accessibility", "device admin", "notification access", "screen recording",
        "unknown apps", "install unknown", "draw over", "display over", "overlay"
    )

    private val SENSITIVE_FIELD_TOKENS = listOf(
        "password", "passcode", "pin", "otp", "cvv", "cvc", "card number", "credit card",
        "debit card", "routing number", "ssn", "aadhaar", "pan number", "secret key"
    )

    private val CONFIRM_ACTION_TOKENS = listOf(
        "send", "post", "post now", "publish", "buy", "pay", "checkout", "purchase",
        "confirm purchase", "submit order", "place order",
        "book", "reserve", "order", "delete", "delete forever", "remove permanently", "uninstall", "transfer",
        "call", "bhej", "bhejo", "pathva", "hatva", "delete kar",
        "पाठवा", "भेजें", "भेजो", "हटवा", "मिटाएं", "डिलीट", "खरीदें", "खरेदी", "खरेदी करा",
        "पेमेंट", "पेमेंट करा", "पे", "पैसे", "बुक", "बुक करा", "ऑर्डर", "पोस्ट", "कॉल", "फोन कर"
    )

    private val PERMISSION_DIALOG_PACKAGES = listOf(
        "permissioncontroller",
        "packageinstaller",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    private val CAPTCHA_MARKERS = listOf(
        "recaptcha", "hcaptcha", "turnstile", "verify you are human",
        "i'm not a robot", "i am not a robot", "not a robot", "human verification",
        "security check", "captcha", "prove you are human",
        "कॅप्चा", "कैप्चा", "मानव आहात", "इंसान हैं"
    )

    private val OTP_MARKERS = listOf(
        "one time password", "one-time password", "verification code",
        "enter the code", "enter code", "6-digit code", "4-digit code",
        "two-factor", "2fa", "enter otp", "verify otp", "resend otp",
        "ओटीपी", "सत्यापन कोड", "पडताळणी कोड"
    )

    private val PASSWORD_MARKERS = listOf(
        "enter password", "enter your password", "current password",
        "new password", "confirm password", "enter passcode", "enter pin",
        "upi pin", "enter mpin", "mpin", "card pin", "atm pin",
        "पासवर्ड प्रविष्ट", "पासवर्ड टाका", "पासवर्ड दर्ज", "पिन टाका", "पिन दर्ज"
    )

    private val PAYMENT_MARKERS = listOf(
        "credit card", "debit card", "card number", "cvv", "cvc",
        "expiry date", "expiration date", "upi id", "pay now",
        "complete payment", "proceed to pay", "confirm payment",
        "net banking", "make payment", "payment method", "checkout",
        "place order", "confirm purchase", "submit order",
        "कार्ड नंबर", "पेमेंट करा", "पैसे द्या", "भुगतान करें", "ऑर्डर करा"
    )

    private val BLOCKED_DOWNLOAD_EXTENSIONS = setOf(
        ".apk", ".xapk", ".apks", ".aab", ".exe", ".msi", ".bat", ".cmd", ".sh", ".scr", ".dex", ".jar"
    )

    private val OTP_WORD_REGEX = Regex("\\botp\\b")

    fun isBlockedApp(packageName: String, appLabel: String = ""): Boolean {
        val pkg = packageName.lowercase()
        val label = appLabel.lowercase()
        // Never treat our own settings or standard non-payment apps matching "pay" loosely in word boundaries improperly.
        if (pkg == "com.jarvis.assistant") return false
        return BLOCKED_APP_TOKENS.any { token ->
            pkg.contains(token) || Regex("\\b${Regex.escape(token)}\\b").containsMatchIn(label)
        }
    }

    /**
     * Detects screens where the user must take over manually (CAPTCHA, OTP, password, or payment)
     * so Jarvis never sends those screens to any AI server and never logs their contents.
     */
    fun detectSensitiveUserGate(packageName: String, visibleText: String): String? {
        val pkg = packageName.lowercase()
        if (pkg != "com.jarvis.assistant" && isBlockedApp(pkg)) {
            return if (pkg.contains("auth") || pkg.contains("pass") || pkg.contains("bitwarden") ||
                pkg.contains("keepass") || pkg.contains("dashlane") || pkg.contains("keychain") ||
                pkg.contains("totp") || pkg.contains("credential")
            ) {
                "password"
            } else {
                "payment"
            }
        }
        val normalized = visibleText.lowercase().replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return null
        if (CAPTCHA_MARKERS.any { normalized.contains(it) }) return "captcha"
        if (OTP_MARKERS.any { normalized.contains(it) } || OTP_WORD_REGEX.containsMatchIn(normalized)) return "otp"
        if (PASSWORD_MARKERS.any { normalized.contains(it) }) return "password"
        if (PAYMENT_MARKERS.any { normalized.contains(it) }) return "payment"
        return null
    }

    fun detectSensitiveUserGate(snapshot: ScreenSnapshot): String? {
        if (isBlockedApp(snapshot.packageName)) {
            return detectSensitiveUserGate(snapshot.packageName, "")
        }
        if (snapshot.elements.any { it.editable && (it.isPassword || isSensitiveInput(it)) }) {
            return "password"
        }
        val combined = buildString {
            snapshot.elements.forEach { el ->
                if (!el.isPassword && el.label.isNotBlank()) {
                    append(el.label).append(' ')
                }
                if (el.viewId.isNotBlank()) {
                    append(el.viewId.substringAfterLast('/')).append(' ')
                }
            }
        }
        return detectSensitiveUserGate(snapshot.packageName, combined)
    }

    /** Validates download URLs: http/https only and blocks silent executable/APK downloads. */
    fun isSafeDownloadUrl(rawUrl: String): Pair<Boolean, String?> {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return false to "missing_url"
        val lower = trimmed.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return false to "blocked_url_scheme"
        }
        val pathPart = lower.substringBefore('?').substringBefore('#')
        if (BLOCKED_DOWNLOAD_EXTENSIONS.any { pathPart.endsWith(it) }) {
            return false to "blocked_executable_download"
        }
        return true to null
    }

    fun isSensitiveInput(element: ScreenElement): Boolean {
        if (element.isPassword) return true
        val label = element.label.lowercase()
        val viewId = element.viewId.lowercase()
        return SENSITIVE_FIELD_TOKENS.any { token ->
            label.contains(token) || viewId.contains(token)
        }
    }

    fun isRuntimePermissionDialog(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return PERMISSION_DIALOG_PACKAGES.any { pkg.contains(it) }
    }

    fun isRestrictedPermissionTap(snapshot: ScreenSnapshot, element: ScreenElement): Boolean {
        val combined = "${snapshot.packageName} ${snapshot.elements.joinToString(" ") { it.label }}".lowercase()
        val target = element.label.lowercase()
        val isAllowAction = target == "allow" || target == "enable" || target == "turn on" ||
            target == "grant" || target == "ok" || target == "activate" ||
            target.contains("while using") || target.contains("only this time")
        if (!isAllowAction) return false
        return isRuntimePermissionDialog(snapshot.packageName) ||
            BLOCKED_PERMISSION_TOKENS.any { combined.contains(it) }
    }

    fun requiresUserConfirmation(label: String): Boolean {
        val normalized = label.trim().lowercase()
        return CONFIRM_ACTION_TOKENS.any { token ->
            if (token.any { it.code > 127 }) {
                normalized.contains(token)
            } else {
                Regex("\\b${Regex.escape(token)}\\b").containsMatchIn(normalized)
            }
        }
    }
}
