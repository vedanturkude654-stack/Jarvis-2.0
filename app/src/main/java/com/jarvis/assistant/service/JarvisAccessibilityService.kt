package com.jarvis.assistant.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.provider.Settings
import android.text.TextUtils
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.screen.ScreenOcrHelper
import com.jarvis.assistant.screen.ScreenReadResult
import com.jarvis.assistant.screen.ScreenStabilityDetector
import com.jarvis.assistant.screen.ScreenWindowText
import com.jarvis.assistant.screen.StabilityProbe
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Strictly READ-ONLY AccessibilityService for on-demand screen context reading:
 * - Reads all visible interactive windows, excluding Jarvis's own UI.
 * - Never taps, types, scrolls, or performs gestures in other apps.
 * - Skips all password and sensitive input fields completely.
 * - Never logs screen text anywhere (logs only non-content status metadata).
 * - Waits for screen stability (no loading spinner + unchanged text across checks, 8 s timeout).
 * - Falls back to AccessibilityService.takeScreenshot() + on-device EN/Devanagari OCR when needed.
 */
class JarvisAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ServiceLogBuffer.log("screen", "read-only accessibility connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        screenshotExecutor.shutdownNow()
        ServiceLogBuffer.log("screen", "read-only accessibility disconnected")
        super.onDestroy()
    }

    /**
     * Waits until the visible screen is stable (no loading indicator + unchanged text across
     * consecutive checks, up to [timeoutMs]), reads all non-Jarvis visible windows while skipping
     * password/sensitive fields, and falls back to screenshot + English/Devanagari OCR if empty.
     */
    suspend fun captureStableScreen(
        timeoutMs: Long = ScreenStabilityDetector.DEFAULT_TIMEOUT_MS
    ): ScreenReadResult {
        val ownPackage = packageName
        var latestWindows: List<ScreenWindowText> = emptyList()
        var blockedAppDetected = false

        val (finalProbe, timedOut) = ScreenStabilityDetector.waitUntilStable(
            timeoutMs = timeoutMs,
            probe = {
                val snap = collectAllVisibleWindows(ownPackage)
                latestWindows = snap.windows
                blockedAppDetected = snap.blockedAppDetected
                StabilityProbe(
                    signature = snap.signature,
                    hasReadableText = snap.windows.any { it.lines.isNotEmpty() },
                    isLoading = snap.isLoading
                )
            }
        )

        // Never read or guess contents of banking/payment/UPI/password-manager apps.
        if (blockedAppDetected) {
            ServiceLogBuffer.log("screen", "read blocked: protected app")
            return ScreenReadResult(
                ok = false,
                source = "protected",
                isLoading = finalProbe.isLoading,
                timedOutWaiting = timedOut,
                isProtectedOrUnreadable = true,
                message = "This app is protected for your safety, so I can't read its screen."
            )
        }

        val combinedText = formatWindows(latestWindows)
        if (combinedText.isNotBlank()) {
            ServiceLogBuffer.log(
                "screen",
                "read ok (source=accessibility windows=${latestWindows.size} timedOut=$timedOut loading=${finalProbe.isLoading})"
            )
            return ScreenReadResult(
                ok = true,
                source = "accessibility",
                windows = latestWindows,
                rawText = combinedText,
                isLoading = finalProbe.isLoading,
                timedOutWaiting = timedOut,
                message = if (timedOut && finalProbe.isLoading) {
                    "Screen was still loading after 8 seconds, so I read what is currently visible."
                } else {
                    null
                }
            )
        }

        // Fallback: API 30+ AccessibilityService.takeScreenshot() + on-device English/Devanagari OCR.
        val shot = takeScreenshotBitmap()
        if (shot == null) {
            ServiceLogBuffer.log("screen", "screenshot unavailable or protected")
            return ScreenReadResult(
                ok = false,
                source = "protected",
                isLoading = finalProbe.isLoading,
                timedOutWaiting = timedOut,
                isProtectedOrUnreadable = true,
                message = "This screen appears protected or unreadable, so I can't read its contents."
            )
        }

        val ocr = try {
            ScreenOcrHelper.recognizeEnglishAndDevanagari(shot)
        } finally {
            shot.recycle()
        }

        if (ocr.isProtectedOrBlank) {
            ServiceLogBuffer.log("screen", "ocr skipped: blank/FLAG_SECURE frame")
            return ScreenReadResult(
                ok = false,
                source = "protected",
                isLoading = finalProbe.isLoading,
                timedOutWaiting = timedOut,
                isProtectedOrUnreadable = true,
                message = "This screen is protected (blank/FLAG_SECURE), so I can't read it."
            )
        }

        if (ocr.failed || ocr.text.isBlank()) {
            ServiceLogBuffer.log("screen", "ocr returned no readable text (failed=${ocr.failed})")
            return ScreenReadResult(
                ok = false,
                source = "unreadable",
                isLoading = finalProbe.isLoading,
                timedOutWaiting = timedOut,
                isProtectedOrUnreadable = true,
                message = "I couldn't read clear text from this screen, so I won't guess its contents."
            )
        }

        ServiceLogBuffer.log("screen", "read ok (source=ocr timedOut=$timedOut)")
        return ScreenReadResult(
            ok = true,
            source = "ocr",
            rawText = ocr.text,
            isLoading = finalProbe.isLoading,
            timedOutWaiting = timedOut,
            message = if (timedOut && finalProbe.isLoading) {
                "Screen was still loading after 8 seconds; read visible text via OCR."
            } else {
                null
            }
        )
    }

    private data class RawCapture(
        val windows: List<ScreenWindowText>,
        val signature: String,
        val isLoading: Boolean,
        val blockedAppDetected: Boolean
    )

    private fun collectAllVisibleWindows(ownPackage: String): RawCapture {
        val interactiveWindows: List<AccessibilityWindowInfo> = runCatching { windows }.getOrDefault(emptyList())
        val roots = mutableListOf<Pair<String, AccessibilityNodeInfo>>()

        if (interactiveWindows.isNotEmpty()) {
            interactiveWindows
                .filter { w ->
                    w.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                }
                .sortedByDescending { w -> w.layer }
                .forEach { w ->
                    val root = runCatching { w.root }.getOrNull() ?: return@forEach
                    val pkg = root.packageName?.toString().orEmpty()
                    if (pkg.isBlank() || pkg == ownPackage || pkg == JARVIS_PACKAGE) return@forEach
                    val title = runCatching { w.title?.toString()?.trim().orEmpty() }.getOrDefault("")
                    roots.add(title to root)
                }
        } else {
            val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
            val pkg = activeRoot?.packageName?.toString().orEmpty()
            if (activeRoot != null && pkg.isNotBlank() && pkg != ownPackage && pkg != JARVIS_PACKAGE) {
                roots.add("" to activeRoot)
            }
        }

        var isLoading = false
        var blocked = false
        val collected = mutableListOf<ScreenWindowText>()
        val sigBuilder = StringBuilder()

        for ((title, root) in roots) {
            val pkg = root.packageName?.toString().orEmpty()
            if (SafetyPolicy.isBlockedApp(pkg)) {
                blocked = true
                continue
            }
            val lines = linkedSetOf<String>()
            var visited = 0

            fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > MAX_DEPTH || visited >= MAX_NODES_PER_WINDOW) return
                visited++
                if (!node.isVisibleToUser) return
                // Strictly skip password & sensitive fields — never read their text or hints.
                if (node.isPassword || isSensitiveFieldNode(node)) return

                val cls = node.className?.toString().orEmpty()
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val stateDesc = runCatching { node.stateDescription?.toString()?.trim().orEmpty() }.getOrDefault("")
                val rangeIndeterminate = runCatching {
                    val ri = node.rangeInfo
                    ri != null && cls.contains("Progress", ignoreCase = true) && ri.current <= ri.min
                }.getOrDefault(false)

                if (ScreenStabilityDetector.isLoadingNode(
                        className = cls,
                        text = text,
                        contentDesc = desc,
                        stateDesc = stateDesc,
                        hasIndeterminateRangeInfo = rangeIndeterminate
                    )
                ) {
                    isLoading = true
                }

                val best = text.ifEmpty { desc }
                if (best.isNotEmpty() && lines.size < MAX_LINES_PER_WINDOW) {
                    lines.add(best.take(MAX_LINE_LENGTH))
                }

                for (i in 0 until node.childCount) {
                    if (visited >= MAX_NODES_PER_WINDOW) break
                    traverse(node.getChild(i), depth + 1)
                }
            }

            traverse(root, 0)
            if (lines.isNotEmpty() || title.isNotBlank()) {
                val winLines = lines.toList()
                collected.add(ScreenWindowText(packageName = pkg, title = title, lines = winLines))
                sigBuilder.append(pkg).append('|').append(winLines.size).append(':')
                sigBuilder.append(winLines.take(30).joinToString(";").hashCode()).append('#')
            }
        }

        return RawCapture(
            windows = collected,
            signature = sigBuilder.toString(),
            isLoading = isLoading,
            blockedAppDetected = blocked
        )
    }

    private fun isSensitiveFieldNode(node: AccessibilityNodeInfo): Boolean {
        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        val hint = node.hintText?.toString()?.lowercase().orEmpty()
        return SENSITIVE_TOKENS.any { token -> viewId.contains(token) || hint.contains(token) }
    }

    private suspend fun takeScreenshotBitmap(): Bitmap? = suspendCancellableCoroutine { cont ->
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                screenshotExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hw = screenshot.hardwareBuffer
                        val bmp = try {
                            val wrapped = Bitmap.wrapHardwareBuffer(hw, screenshot.colorSpace)
                            val copy = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                            wrapped?.recycle()
                            copy
                        } catch (_: Exception) {
                            null
                        } finally {
                            hw.close()
                        }
                        if (cont.isActive) cont.resume(bmp)
                    }

                    override fun onFailure(errorCode: Int) {
                        ServiceLogBuffer.log("screen", "takeScreenshot errorCode=$errorCode")
                        if (cont.isActive) cont.resume(null)
                    }
                }
            )
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    }

    private fun formatWindows(windows: List<ScreenWindowText>): String {
        if (windows.isEmpty()) return ""
        return buildString {
            for (win in windows) {
                if (win.lines.isEmpty()) continue
                if (isNotEmpty()) append("\n---\n")
                append("[").append(win.title.ifEmpty { win.packageName }).append("]\n")
                win.lines.forEach { append(it).append('\n') }
            }
        }.trim().take(MAX_TOTAL_CHARS)
    }

    companion object {
        private const val JARVIS_PACKAGE = "com.jarvis.assistant"
        private const val MAX_DEPTH = 24
        private const val MAX_NODES_PER_WINDOW = 300
        private const val MAX_LINES_PER_WINDOW = 120
        private const val MAX_LINE_LENGTH = 200
        private const val MAX_TOTAL_CHARS = 6_000
        private val SENSITIVE_TOKENS = listOf(
            "password", "passcode", "pin", "otp", "cvv", "cvc",
            "card_number", "credit_card", "debit_card", "secret_key"
        )

        @Volatile var instance: JarvisAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = ComponentName(context, JarvisAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabled)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expected) return true
            }
            return false
        }
    }
}
