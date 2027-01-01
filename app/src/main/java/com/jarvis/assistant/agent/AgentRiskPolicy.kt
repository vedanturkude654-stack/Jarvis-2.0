package com.jarvis.assistant.agent

import com.google.gson.JsonObject
import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.scoped.DomainLockPolicy

/**
 * Classifies every tool call by [RiskTier], enforces domain scoping, detects sensitive documents
 * (e.g., Aadhaar/PAN/KYC) for WhatsApp handoff confirmation, and recognizes manual auth/CAPTCHA blockers.
 */
object AgentRiskPolicy {

    private val READ_ONLY_TOOLS = setOf(
        "read_screen",
        "read_screen_nodes",
        "inspect_screen",
        "capture_screen_snapshot",
        "get_device_status",
        "list_installed_apps",
        "list_music_apps",
        "list_routines",
        "list_notes",
        "recall_memories",
        "get_clipboard",
        "read_clipboard",
        "read_notifications",
        "manage_notifications",
        "query_media_downloads",
        "calculate",
        "answer_with_search",
        "scopedWebResearch",
        "scopedMediaLookup",
        "parse_or_format_data",
        "analyze_screen",
        "wait",
        "ask_user",
        "task_done"
    )

    private val FINANCIAL_OR_AUTH_TOOLS = setOf(
        "open_otp_window",
        "close_otp_window",
        "consume_otp",
        "pay",
        "checkout",
        "purchase",
        "login",
        "submit_form"
    )

    private val SENSITIVE_EXTERNAL_TOOLS = setOf(
        "send_whatsapp_message",
        "send_sms",
        "call_contact",
        "share_intent",
        "send_downloaded_file_whatsapp",
        "draft_email",
        "delete_note",
        "delete_routine",
        "forget_memory"
    )

    private val SENSITIVE_DOC_TOKENS = listOf(
        "aadhaar", "aadhar", "uidai", "pan", "pancard", "passport",
        "voter", "epic", "driving", "licence", "license", "dl_",
        "marksheet", "certificate", "bank", "statement", "passbook",
        "itr", "tax", "form16", "kyc", "cheque", "salary",
        "आधार", "पॅन", "पैन", "पासपोर्ट"
    )

    private val TAKEOVER_BLOCKERS = listOf(
        "captcha" to "CAPTCHA verification",
        "recaptcha" to "CAPTCHA verification",
        "hcaptcha" to "CAPTCHA verification",
        "turnstile" to "human verification check",
        "biometric" to "biometric authentication",
        "fingerprint" to "fingerprint authentication",
        "face id" to "face authentication",
        "digilocker" to "DigiLocker sign-in",
        "session expired" to "session lock / re-login",
        "session locked" to "session lock / re-login",
        "account locked" to "account security lock",
        "कॅप्चा" to "CAPTCHA verification",
        "कैप्चा" to "CAPTCHA verification"
    )

    fun classifyTool(toolName: String, args: JsonObject = JsonObject()): RiskTier {
        val name = toolName.trim()
        if (name in READ_ONLY_TOOLS) return RiskTier.READ_ONLY
        if (name in FINANCIAL_OR_AUTH_TOOLS) return RiskTier.FINANCIAL_OR_AUTH
        if (name in SENSITIVE_EXTERNAL_TOOLS) return RiskTier.SENSITIVE_EXTERNAL

        val targetHint = buildString {
            args.get("label")?.takeIf { it.isJsonPrimitive }?.asString?.let { append(it).append(' ') }
            args.get("text")?.takeIf { it.isJsonPrimitive }?.asString?.let { append(it).append(' ') }
            args.get("target")?.takeIf { it.isJsonPrimitive }?.asString?.let { append(it).append(' ') }
            args.get("filename")?.takeIf { it.isJsonPrimitive }?.asString?.let { append(it).append(' ') }
        }
        if (SafetyPolicy.requiresUserConfirmation(targetHint)) {
            return RiskTier.SENSITIVE_EXTERNAL
        }
        return RiskTier.MUTATING_LOW
    }

    /** True when a file name or sharing context likely refers to an ID/KYC/financial document. */
    fun isSensitiveDocument(filenameOrLabel: String): Boolean {
        val normalized = filenameOrLabel.trim().lowercase()
        if (normalized.isEmpty()) return false
        return SENSITIVE_DOC_TOKENS.any { token ->
            if (token.any { it.code > 127 }) {
                normalized.contains(token)
            } else {
                normalized.contains(token)
            }
        }
    }

    /** Detects blockers requiring manual user takeover (CAPTCHA, biometric, DigiLocker, session lock). */
    fun detectTakeoverBlocker(visibleText: String): String? {
        val lower = visibleText.lowercase().replace(Regex("\\s+"), " ").trim()
        if (lower.isEmpty()) return null
        return TAKEOVER_BLOCKERS.firstOrNull { (marker, _) -> lower.contains(marker) }?.second
    }

    /**
     * Checks whether [candidateUrl] stays inside [allowedDomain] (supports subdomains),
     * permitting explicit WhatsApp share handoff intents when [allowExternalShare] is true.
     */
    fun isUrlAllowedForRun(
        candidateUrl: String,
        allowedDomain: String?,
        allowExternalShare: Boolean = false
    ): Boolean {
        val domain = allowedDomain?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return true
        val lowerUrl = candidateUrl.trim().lowercase()
        if (allowExternalShare && (
                lowerUrl.startsWith("whatsapp://") ||
                lowerUrl.startsWith("https://wa.me/") ||
                lowerUrl.startsWith("https://api.whatsapp.com/")
            )
        ) {
            return true
        }
        val host = DomainLockPolicy.extractHostFromUrl(candidateUrl) ?: return false
        val normalizedAllowed = DomainLockPolicy.normalizeHost(domain) ?: return false
        return DomainLockPolicy.isAllowed(host, normalizedAllowed, allowedSubdomains = true)
    }

    fun requiresConfirmation(
        tier: RiskTier,
        context: ExecutionContext?,
        explicitFlag: Boolean,
        sensitiveDoc: Boolean = false
    ): Boolean {
        if (explicitFlag) return false
        if (tier == RiskTier.FINANCIAL_OR_AUTH) return true
        if (sensitiveDoc) {
            return context?.sensitiveExternalPreApproved != true
        }
        if (tier == RiskTier.SENSITIVE_EXTERNAL) {
            return context?.sensitiveExternalPreApproved != true
        }
        return false
    }

    /** Human-readable spoken prompt for a confirmation gate. */
    fun confirmationPromptFor(toolName: String, label: String, sensitiveDoc: Boolean = false): String =
        when {
            sensitiveDoc -> "This looks like a sensitive document ($label). Should I share it on WhatsApp now?"
            toolName == "send_whatsapp_message" || toolName == "send_downloaded_file_whatsapp" ->
                "Confirm sending \"$label\" on WhatsApp?"
            toolName == "send_sms" -> "Confirm sending SMS: $label?"
            toolName == "call_contact" -> "Confirm placing a call to $label?"
            else -> "Confirm before I proceed with: $label?"
        }
}
