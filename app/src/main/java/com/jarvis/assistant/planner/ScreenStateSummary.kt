package com.jarvis.assistant.planner

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.security.SensitiveTextRedactor

/**
 * Pure JVM-testable representation of an AccessibilityNodeInfo node so compaction rules
 * (depth, child caps, wrapper collapse, text truncation, password filtering) can be unit tested.
 */
data class RawUiNode(
    val text: String = "",
    val contentDescription: String = "",
    val className: String = "",
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val clickable: Boolean = false,
    val enabled: Boolean = true,
    val editable: Boolean = false,
    val checkable: Boolean = false,
    val visible: Boolean = true,
    val isPassword: Boolean = false,
    val viewId: String = "",
    val children: List<RawUiNode> = emptyList()
)

/** One compacted visible UI element sent to Gemini inside the multi-step planning loop. */
data class CompactUiNode(
    val text: String,
    val contentDescription: String,
    val className: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val clickable: Boolean,
    val enabled: Boolean,
    val editable: Boolean = false,
    val viewIdShort: String = ""
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2

    fun toJson(): JsonObject = JsonObject().apply {
        if (text.isNotEmpty()) addProperty("text", text)
        if (contentDescription.isNotEmpty()) addProperty("contentDescription", contentDescription)
        if (className.isNotEmpty()) addProperty("className", className)
        add("bounds", JsonArray().apply {
            add(left); add(top); add(right); add(bottom)
        })
        addProperty("clickable", clickable)
        addProperty("enabled", enabled)
        if (editable) addProperty("editable", true)
        if (viewIdShort.isNotEmpty()) addProperty("id", viewIdShort)
    }
}

/** Compact screen snapshot for the multi-step closed-loop planner (works for apps & Chrome). */
data class CompactScreenState(
    val packageName: String,
    val isChrome: Boolean = ScreenStateCompactor.isChromePackage(packageName),
    val pageUrl: String = "",
    val elements: List<CompactUiNode> = emptyList(),
    val truncated: Boolean = false,
    val blockedReason: String? = null
) {
    /** Stable signature used to detect stuck / unchanged screens across loop iterations. */
    fun signature(): String = buildString {
        append(packageName).append('|').append(pageUrl).append('|')
        elements.take(50).forEach { el ->
            append(el.text).append(':')
                .append(el.contentDescription).append(':')
                .append(el.left).append(',').append(el.top).append(':')
                .append(el.clickable).append(':')
                .append(el.enabled).append(';')
        }
    }

    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("app", packageName)
        if (isChrome) addProperty("browser", "chrome")
        if (pageUrl.isNotEmpty()) addProperty("url", pageUrl)
        if (truncated) addProperty("truncated", true)
        val arr = JsonArray()
        elements.forEach { arr.add(it.toJson()) }
        add("elements", arr)
    }

    /** Formats screen state wrapped inside strict untrusted boundaries to prevent prompt injection. */
    fun formatUntrustedPromptBlock(): String = buildString {
        append(UNTRUSTED_START).append('\n')
        append(toJson().toString()).append('\n')
        append(UNTRUSTED_END)
    }

    fun combinedSafeText(): String = buildString {
        if (pageUrl.isNotBlank()) append(pageUrl).append(' ')
        elements.forEach { el ->
            if (el.text.isNotBlank()) append(el.text).append(' ')
            if (el.contentDescription.isNotBlank()) append(el.contentDescription).append(' ')
            if (el.viewIdShort.isNotBlank()) append(el.viewIdShort).append(' ')
        }
    }

    companion object {
        const val UNTRUSTED_START = "<UNTRUSTED_SCREEN_DATA>"
        const val UNTRUSTED_END = "</UNTRUSTED_SCREEN_DATA>"
    }
}

/**
 * Compacts an AccessibilityNodeInfo tree into a small JSON summary suitable for Gemini:
 * - Drops invisible nodes with no signal
 * - Collapses pure layout Group wrappers
 * - Caps depth at 14 and children per container at 24
 * - Truncates text/contentDescription fields at 80 chars (and redacts secrets/OTPs)
 * - Strictly masks password nodes
 * - Extracts Chrome address bar URL when foreground app is Chrome
 */
object ScreenStateCompactor {

    const val MAX_DEPTH = 14
    const val MAX_CHILDREN_PER_CONTAINER = 24
    const val MAX_TEXT_LENGTH = 80
    const val MAX_ELEMENTS = 100

    private val CHROME_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.chromium.chrome"
    )

    private val LAYOUT_WRAPPER_SUFFIXES = setOf(
        "ViewGroup",
        "FrameLayout",
        "LinearLayout",
        "RelativeLayout",
        "ConstraintLayout",
        "CoordinatorLayout",
        "ScrollView",
        "HorizontalScrollView",
        "NestedScrollView",
        "RecyclerView",
        "ListView",
        "GridView",
        "CardView",
        "View"
    )

    private val CHROME_URL_BAR_IDS = setOf("url_bar", "location_bar_status_icon_text", "omnibox_text_field")

    fun isChromePackage(packageName: String): Boolean =
        packageName.lowercase().trim() in CHROME_PACKAGES

    fun compact(packageName: String, roots: List<RawUiNode>): CompactScreenState {
        if (SafetyPolicy.isBlockedApp(packageName)) {
            return CompactScreenState(
                packageName = packageName,
                blockedReason = "blocked_sensitive_app"
            )
        }

        val isChrome = isChromePackage(packageName)
        val out = mutableListOf<CompactUiNode>()
        var truncated = false
        var detectedUrl = ""
        var sawPasswordNode = false

        fun visit(node: RawUiNode, depth: Int) {
            if (depth > MAX_DEPTH || out.size >= MAX_ELEMENTS) {
                truncated = true
                return
            }

            if (node.visible && node.isPassword) {
                sawPasswordNode = true
            }

            val shortCls = node.className.substringAfterLast('.').ifEmpty { node.className }
            val shortId = node.viewId.substringAfterLast('/')
            val hasBounds = node.right > node.left && node.bottom > node.top

            val safeText = if (node.isPassword) "" else sanitizeText(node.text)
            val safeDesc = if (node.isPassword) "" else sanitizeText(node.contentDescription)
            val hasSignal = node.isPassword ||
                safeText.isNotEmpty() ||
                safeDesc.isNotEmpty() ||
                node.clickable ||
                node.editable ||
                node.checkable

            // Drop invisible nodes with no signal (still recurse into children only if container itself is visible).
            if (!node.visible && !hasSignal) return

            if (isChrome && detectedUrl.isEmpty() && shortId in CHROME_URL_BAR_IDS && safeText.isNotEmpty()) {
                detectedUrl = safeText.take(MAX_TEXT_LENGTH)
            }

            val isPureLayoutWrapper = LAYOUT_WRAPPER_SUFFIXES.contains(shortCls) &&
                !node.isPassword &&
                safeText.isEmpty() &&
                safeDesc.isEmpty() &&
                !node.clickable &&
                !node.editable &&
                !node.checkable

            // Emit only meaningful visible nodes; pure layout Group wrappers are collapsed transparently.
            if (node.visible && hasBounds && !isPureLayoutWrapper && hasSignal) {
                out.add(
                    CompactUiNode(
                        text = if (node.isPassword) "[password_field]" else safeText,
                        contentDescription = if (node.isPassword) "" else safeDesc,
                        className = shortCls,
                        left = node.left,
                        top = node.top,
                        right = node.right,
                        bottom = node.bottom,
                        clickable = node.clickable,
                        enabled = node.enabled,
                        editable = node.editable,
                        viewIdShort = if (isChrome && shortId in CHROME_URL_BAR_IDS) shortId else ""
                    )
                )
            }

            if (node.children.isNotEmpty()) {
                if (depth >= MAX_DEPTH) {
                    truncated = true
                    return
                }
                val limit = node.children.size.coerceAtMost(MAX_CHILDREN_PER_CONTAINER)
                if (node.children.size > MAX_CHILDREN_PER_CONTAINER) truncated = true
                for (i in 0 until limit) {
                    if (out.size >= MAX_ELEMENTS) {
                        truncated = true
                        break
                    }
                    visit(node.children[i], depth + 1)
                }
            }
        }

        roots.forEach { visit(it, 0) }
        if (sawPasswordNode) {
            return CompactScreenState(
                packageName = packageName,
                isChrome = isChrome,
                blockedReason = "password"
            )
        }
        val state = CompactScreenState(
            packageName = packageName,
            isChrome = isChrome,
            pageUrl = detectedUrl,
            elements = out,
            truncated = truncated
        )
        val sensitiveGate = SafetyPolicy.detectSensitiveUserGate(packageName, state.combinedSafeText())
        if (sensitiveGate != null) {
            return CompactScreenState(
                packageName = packageName,
                isChrome = isChrome,
                blockedReason = sensitiveGate
            )
        }
        return state
    }

    private fun sanitizeText(raw: String): String {
        val clean = raw.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return ""
        return SensitiveTextRedactor.redact(clean).take(MAX_TEXT_LENGTH)
    }
}
