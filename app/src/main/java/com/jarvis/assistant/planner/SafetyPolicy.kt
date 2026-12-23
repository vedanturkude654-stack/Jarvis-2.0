package com.jarvis.assistant.planner

/** Enforces hard safety boundaries on apps, sensitive fields, permissions, and destructive actions. */
object SafetyPolicy {

    private val BLOCKED_APP_TOKENS = listOf(
        "bank", "wallet", "pay", "gpay", "phonepe", "paytm", "venmo", "cashapp", "paypal",
        "chase", "wellsfargo", "citi", "hsbc", "barclays", "revolut", "stripe", "upi",
        "authenticator", "authy", "totp", "bitwarden", "1password", "lastpass", "keepass",
        "dashlane", "keychain", "passkey", "credential"
    )

    private val BLOCKED_PERMISSION_TOKENS = listOf(
        "accessibility", "device admin", "notification access", "screen recording",
        "unknown apps", "install unknown", "draw over", "display over", "overlay"
    )

    private val SENSITIVE_FIELD_TOKENS = listOf(
        "password", "passcode", "pin", "cvv", "cvc", "card number", "credit card",
        "debit card", "routing number", "ssn", "aadhaar", "pan number", "secret key"
    )

    private val CONFIRM_ACTION_TOKENS = listOf(
        "send", "post", "publish", "buy", "pay", "checkout", "purchase",
        "book", "reserve", "order", "delete", "remove permanently", "uninstall", "transfer"
    )

    fun isBlockedApp(packageName: String, appLabel: String = ""): Boolean {
        val pkg = packageName.lowercase()
        val label = appLabel.lowercase()
        // Never treat our own settings or standard non-payment apps matching "pay" loosely in word boundaries improperly.
        if (pkg == "com.jarvis.assistant") return false
        return BLOCKED_APP_TOKENS.any { token ->
            pkg.contains(token) || Regex("\\b${Regex.escape(token)}\\b").containsMatchIn(label)
        }
    }

    fun isSensitiveInput(element: ScreenElement): Boolean {
        if (element.isPassword) return true
        val label = element.label.lowercase()
        val viewId = element.viewId.lowercase()
        return SENSITIVE_FIELD_TOKENS.any { token ->
            label.contains(token) || viewId.contains(token)
        }
    }

    fun isRestrictedPermissionTap(snapshot: ScreenSnapshot, element: ScreenElement): Boolean {
        val combined = "${snapshot.packageName} ${snapshot.elements.joinToString(" ") { it.label }}".lowercase()
        val target = element.label.lowercase()
        val isAllowAction = target == "allow" || target == "enable" || target == "turn on" ||
            target == "grant" || target == "ok" || target == "activate"
        if (!isAllowAction) return false
        return BLOCKED_PERMISSION_TOKENS.any { combined.contains(it) }
    }

    fun requiresUserConfirmation(label: String): Boolean {
        val normalized = label.trim().lowercase()
        return CONFIRM_ACTION_TOKENS.any { token ->
            Regex("\\b${Regex.escape(token)}\\b").containsMatchIn(normalized)
        }
    }
}
