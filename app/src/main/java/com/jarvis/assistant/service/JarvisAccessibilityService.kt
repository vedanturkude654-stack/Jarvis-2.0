package com.jarvis.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.planner.ScreenElement
import com.jarvis.assistant.planner.ScreenSnapshot
import com.jarvis.assistant.screen.ScreenOcrHelper
import com.jarvis.assistant.screen.ScreenReadResult
import com.jarvis.assistant.screen.ScreenStabilityDetector
import com.jarvis.assistant.screen.ScreenWindowText
import com.jarvis.assistant.screen.StabilityProbe
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * AccessibilityService supporting:
 * 1. Read-only screen reading across all visible windows (excluding Jarvis's own UI),
 *    with stability detection (no loading spinner + unchanged text, 8 s timeout) and
 *    on-device EN/Devanagari OCR fallback via takeScreenshot().
 * 2. Safe user-requested phone control (tap, long-press, type text + submit, scroll,
 *    swipe, global Back/Home/Recents/Notifications/Quick Settings/Screenshot/Lock)
 *    with node-action-first + gesture fallback for Compose/Flutter/WebView apps.
 *
 * Security invariants:
 * - Never reads or types into password or sensitive fields (OTP/PIN/CVV/card).
 * - Never interacts with banking/payment/UPI/wallet/password-manager apps.
 * - Never logs screen text anywhere (only non-content metadata).
 */
class JarvisAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cachedNodes = ConcurrentHashMap<Int, AccessibilityNodeInfo>()
    private val cachedBounds = ConcurrentHashMap<Int, Rect>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ServiceLogBuffer.log("screen", "accessibility connected (read + gesture control)")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        clearNodeCache()
        screenshotExecutor.shutdownNow()
        ServiceLogBuffer.log("screen", "accessibility disconnected")
        super.onDestroy()
    }

    private fun clearNodeCache() {
        cachedNodes.clear()
        cachedBounds.clear()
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

    /**
     * On-demand in-memory screenshot + English/Devanagari OCR fallback for screens whose
     * Accessibility tree returns no readable text (e.g. WebViews, canvas UIs). Never logs text.
     */
    suspend fun captureOcrFallbackText(): ScreenOcrHelper.OcrResult? {
        val shot = takeScreenshotBitmap() ?: return null
        return try {
            ScreenOcrHelper.recognizeEnglishAndDevanagari(shot)
        } finally {
            shot.recycle()
        }
    }

    /**
     * Captures a numbered interactive snapshot of the top non-Jarvis window (plus visible dialogs)
     * so Agent Mode can tap, long-press, type, scroll, and verify screen changes safely.
     */
    suspend fun captureInteractiveSnapshot(
        snapshotId: Long,
        waitForStability: Boolean = true,
        timeoutMs: Long = INTERACTIVE_STABILITY_TIMEOUT_MS
    ): ScreenSnapshot {
        if (waitForStability) {
            val ownPackage = packageName
            ScreenStabilityDetector.waitUntilStable(
                timeoutMs = timeoutMs,
                probe = {
                    val snap = collectAllVisibleWindows(ownPackage)
                    StabilityProbe(
                        signature = snap.signature,
                        hasReadableText = snap.windows.any { it.lines.isNotEmpty() },
                        isLoading = snap.isLoading
                    )
                }
            )
        }
        return buildInteractiveSnapshotNow(snapshotId)
    }

    fun buildInteractiveSnapshotNow(snapshotId: Long): ScreenSnapshot {
        val ownPackage = packageName
        val roots = getOrderedNonJarvisRoots(ownPackage)
        if (roots.isEmpty()) {
            clearNodeCache()
            return ScreenSnapshot(snapshotId, "", emptyList(), isLoading = false)
        }

        val primaryPkg = roots.first().second.packageName?.toString().orEmpty()
        if (roots.any { SafetyPolicy.isBlockedApp(it.second.packageName?.toString().orEmpty()) }) {
            clearNodeCache()
            return ScreenSnapshot(snapshotId, primaryPkg, emptyList(), isLoading = false)
        }

        val newNodes = mutableMapOf<Int, AccessibilityNodeInfo>()
        val newBounds = mutableMapOf<Int, Rect>()
        val elements = mutableListOf<ScreenElement>()
        val seenBoundsLabels = mutableSetOf<String>()
        var isLoading = false
        var nextId = 1

        for ((_, root) in roots) {
            var visited = 0
            fun walk(node: AccessibilityNodeInfo?, depth: Int) {
                if (node == null || depth > MAX_DEPTH || visited >= MAX_INTERACTIVE_NODES || nextId > MAX_ELEMENTS) return
                visited++
                if (!node.isVisibleToUser) return

                val cls = node.className?.toString().orEmpty()
                val isPass = node.isPassword || isSensitiveFieldNode(node)
                val rawText = if (isPass) "" else node.text?.toString()?.trim().orEmpty()
                val rawDesc = if (isPass) "" else node.contentDescription?.toString()?.trim().orEmpty()
                val rawHint = if (isPass) "" else runCatching { node.hintText?.toString()?.trim().orEmpty() }.getOrDefault("")
                val stateDesc = if (isPass) "" else runCatching { node.stateDescription?.toString()?.trim().orEmpty() }.getOrDefault("")
                val rangeIndeterminate = runCatching {
                    val ri = node.rangeInfo
                    ri != null && cls.contains("Progress", ignoreCase = true) && ri.current <= ri.min
                }.getOrDefault(false)

                if (ScreenStabilityDetector.isLoadingNode(
                        className = cls,
                        text = rawText,
                        contentDesc = rawDesc,
                        stateDesc = stateDesc,
                        hasIndeterminateRangeInfo = rangeIndeterminate
                    )
                ) {
                    isLoading = true
                }

                val clickable = node.isClickable || node.isLongClickable
                val editable = node.isEditable
                val checkable = node.isCheckable
                val viewId = node.viewIdResourceName.orEmpty()
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val hasValidBounds = rect.width() > 2 && rect.height() > 2

                val label = when {
                    isPass -> "password_field"
                    rawText.isNotEmpty() -> rawText
                    rawDesc.isNotEmpty() -> rawDesc
                    rawHint.isNotEmpty() -> rawHint
                    else -> ""
                }.take(MAX_LINE_LENGTH)

                val shouldInclude = hasValidBounds && (
                    isPass ||
                        clickable ||
                        editable ||
                        checkable ||
                        label.isNotEmpty()
                    )

                if (shouldInclude && (label.isNotEmpty() || editable || checkable)) {
                    val boundsKey = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                    val dedupKey = "$boundsKey|${label.lowercase()}"
                    if (seenBoundsLabels.add(dedupKey)) {
                        val id = nextId++
                        val role = shortRoleName(cls, editable, checkable)
                        newNodes[id] = node
                        newBounds[id] = rect
                        elements.add(
                            ScreenElement(
                                id = id,
                                label = label,
                                role = role,
                                clickable = clickable,
                                editable = editable,
                                checkable = checkable,
                                checked = node.isChecked,
                                enabled = node.isEnabled,
                                isPassword = isPass,
                                viewId = viewId,
                                boundsKey = boundsKey
                            )
                        )
                    }
                }

                for (i in 0 until node.childCount) {
                    if (visited >= MAX_INTERACTIVE_NODES || nextId > MAX_ELEMENTS) break
                    walk(node.getChild(i), depth + 1)
                }
            }
            walk(root, 0)
        }

        clearNodeCache()
        cachedNodes.putAll(newNodes)
        cachedBounds.putAll(newBounds)
        return ScreenSnapshot(snapshotId, primaryPkg, elements, isLoading = isLoading)
    }

    /** Clicks an element by cached snapshot ID, trying ACTION_CLICK (or parent click) then gesture tap fallback. */
    suspend fun performClick(elementId: Int): Boolean {
        val node = cachedNodes[elementId]
        if (node != null && !node.isPassword && !isSensitiveFieldNode(node)) {
            if (node.isClickable && runCatching { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
                return true
            }
            var parent = runCatching { node.parent }.getOrNull()
            var hops = 0
            while (parent != null && hops < 4) {
                if (parent.isClickable && runCatching { parent.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
                    return true
                }
                parent = runCatching { parent.parent }.getOrNull()
                hops++
            }
        }
        val rect = cachedBounds[elementId] ?: return false
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return dispatchTapGesture(rect.exactCenterX(), rect.exactCenterY(), durationMs = 55L)
    }

    /** Long-presses an element by ID, falling back to a 600 ms touch-and-hold gesture. */
    suspend fun performLongPress(elementId: Int): Boolean {
        val node = cachedNodes[elementId]
        if (node != null && !node.isPassword && !isSensitiveFieldNode(node)) {
            if (runCatching { node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) }.getOrDefault(false)) {
                return true
            }
        }
        val rect = cachedBounds[elementId] ?: return false
        if (rect.width() <= 0 || rect.height() <= 0) return false
        return dispatchTapGesture(rect.exactCenterX(), rect.exactCenterY(), durationMs = 620L)
    }

    /** Taps normalized (0.0..1.0) screen coordinates via Accessibility gesture dispatch. */
    suspend fun performTapAtNormalized(nx: Float, ny: Float): Boolean {
        val dm = resources.displayMetrics
        val x = (nx.coerceIn(0.02f, 0.98f) * dm.widthPixels)
        val y = (ny.coerceIn(0.02f, 0.98f) * dm.heightPixels)
        return dispatchTapGesture(x, y, durationMs = 55L)
    }

    /** Taps exact pixel screen coordinates (derived from element bounds center). */
    suspend fun performTapAtPixel(x: Float, y: Float): Boolean {
        val dm = resources.displayMetrics
        val clampedX = x.coerceIn(1f, (dm.widthPixels - 1).coerceAtLeast(1).toFloat())
        val clampedY = y.coerceIn(1f, (dm.heightPixels - 1).coerceAtLeast(1).toFloat())
        return dispatchTapGesture(clampedX, clampedY, durationMs = 55L)
    }

    /** Dispatches a swipe gesture using exact pixel screen coordinates. */
    suspend fun performSwipePixel(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long = 320L
    ): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.coerceAtLeast(1).toFloat()
        val h = dm.heightPixels.coerceAtLeast(1).toFloat()
        return performSwipe(
            startX = (x1 / w).coerceIn(0.02f, 0.98f),
            startY = (y1 / h).coerceIn(0.02f, 0.98f),
            endX = (x2 / w).coerceIn(0.02f, 0.98f),
            endY = (y2 / h).coerceIn(0.02f, 0.98f),
            durationMs = durationMs
        )
    }

    /**
     * Captures a compacted JSON-ready [CompactScreenState] across visible non-Jarvis windows
     * (depth <= 14, children <= 24, text <= 80 chars, pure layout wrappers collapsed,
     * invisible zero-signal nodes dropped, password/sensitive fields masked, Chrome URL extracted).
     */
    fun captureCompactScreenState(): com.jarvis.assistant.planner.CompactScreenState {
        val roots = getOrderedNonJarvisRoots(packageName)
        if (roots.isEmpty()) {
            return com.jarvis.assistant.planner.CompactScreenState(packageName = "", elements = emptyList())
        }
        val primaryPkg = roots.first().second.packageName?.toString().orEmpty()
        if (roots.any { SafetyPolicy.isBlockedApp(it.second.packageName?.toString().orEmpty()) }) {
            return com.jarvis.assistant.planner.CompactScreenState(
                packageName = primaryPkg,
                blockedReason = "blocked_sensitive_app"
            )
        }
        val rawTrees = roots.map { (_, root) ->
            toRawUiNode(root, depth = 0)
        }
        val compact = com.jarvis.assistant.planner.ScreenStateCompactor.compact(primaryPkg, rawTrees)
        val navBlocker = com.jarvis.assistant.scoped.DomainLockPolicy.checkActiveNavigation(compact.pageUrl)
        if (navBlocker != com.jarvis.assistant.scoped.ScopedBlocker.NONE) {
            return compact.copy(blockedReason = navBlocker.code)
        }
        return compact
    }

    private fun toRawUiNode(node: AccessibilityNodeInfo, depth: Int): com.jarvis.assistant.planner.RawUiNode {
        val isPass = node.isPassword || isSensitiveFieldNode(node)
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val children = if (depth < com.jarvis.assistant.planner.ScreenStateCompactor.MAX_DEPTH && node.childCount > 0) {
            val count = node.childCount.coerceAtMost(com.jarvis.assistant.planner.ScreenStateCompactor.MAX_CHILDREN_PER_CONTAINER)
            buildList(count) {
                for (i in 0 until count) {
                    val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                    add(toRawUiNode(child, depth + 1))
                }
            }
        } else {
            emptyList()
        }
        return com.jarvis.assistant.planner.RawUiNode(
            text = if (isPass) "" else node.text?.toString().orEmpty(),
            contentDescription = if (isPass) "" else node.contentDescription?.toString().orEmpty(),
            className = node.className?.toString().orEmpty(),
            left = rect.left,
            top = rect.top,
            right = rect.right,
            bottom = rect.bottom,
            clickable = node.isClickable || node.isLongClickable,
            enabled = node.isEnabled,
            editable = node.isEditable,
            checkable = node.isCheckable,
            visible = node.isVisibleToUser,
            isPassword = isPass,
            viewId = node.viewIdResourceName.orEmpty(),
            children = children
        )
    }

    /**
     * Sets text on a non-sensitive editable node found at optional pixel coords `(x, y)`,
     * currently focused input, or first editable node (supports Chrome address bar & web forms).
     */
    suspend fun performSetTextAt(
        text: String,
        x: Float? = null,
        y: Float? = null,
        submit: Boolean = false
    ): Boolean {
        val root = getOrderedNonJarvisRoots(packageName).firstOrNull()?.second ?: return false
        if (SafetyPolicy.isBlockedApp(root.packageName?.toString().orEmpty())) return false

        if (x != null && y != null) {
            performTapAtPixel(x, y)
            kotlinx.coroutines.delay(180)
        }
        val target = findEditableTarget(root, x, y) ?: return false
        if (target.isPassword || isSensitiveFieldNode(target)) return false

        runCatching { target.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var ok = runCatching { target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)
        if (!ok) {
            ok = pasteViaClipboard(target, text)
        }
        if (ok && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
        }
        return ok
    }

    private fun findEditableTarget(
        root: AccessibilityNodeInfo,
        x: Float?,
        y: Float?
    ): AccessibilityNodeInfo? {
        runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()?.let { focused ->
            if (focused.isEditable && focused.isVisibleToUser) return focused
        }
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var firstEditable: AccessibilityNodeInfo? = null
        var coordMatch: AccessibilityNodeInfo? = null
        var seen = 0
        while (queue.isNotEmpty() && seen < 180) {
            val n = queue.removeFirst()
            seen++
            if (!n.isVisibleToUser) continue
            if (n.isEditable && !n.isPassword && !isSensitiveFieldNode(n)) {
                if (firstEditable == null) firstEditable = n
                if (x != null && y != null) {
                    val r = Rect()
                    n.getBoundsInScreen(r)
                    if (r.contains(x.toInt(), y.toInt())) {
                        coordMatch = n
                        break
                    }
                }
            }
            for (i in 0 until n.childCount) {
                runCatching { n.getChild(i) }.getOrNull()?.let(queue::add)
            }
        }
        return coordMatch ?: firstEditable
    }

    /**
     * Types text into a non-sensitive input field using ACTION_SET_TEXT (with Clipboard paste
     * fallback for stubborn Compose/WebView editors), optionally pressing IME Enter/Search.
     */
    suspend fun performTypeText(elementId: Int, text: String, submit: Boolean): Boolean {
        val node = cachedNodes[elementId] ?: return false
        if (node.isPassword || isSensitiveFieldNode(node)) return false

        runCatching { node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }
        runCatching { node.performAction(AccessibilityNodeInfo.ACTION_CLICK) }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var ok = runCatching { node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) }.getOrDefault(false)

        if (!ok) {
            // Fallback: copy to clipboard briefly on main thread and paste.
            ok = pasteViaClipboard(node, text)
        }

        if (ok && submit) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
            }
        }
        return ok
    }

    private suspend fun pasteViaClipboard(node: AccessibilityNodeInfo, text: String): Boolean =
        suspendCancellableCoroutine { cont ->
            mainHandler.post {
                val pasted = runCatching {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val previous = cm.primaryClip
                    cm.setPrimaryClip(ClipData.newPlainText("jarvis_input", text))
                    val result = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                    if (previous != null) {
                        mainHandler.postDelayed({ runCatching { cm.setPrimaryClip(previous) } }, 450L)
                    }
                    result
                }.getOrDefault(false)
                if (cont.isActive) cont.resume(pasted)
            }
        }

    /** Scrolls the active screen (`down`, `up`, `left`, `right`) via node scroll then swipe gesture fallback. */
    suspend fun performScroll(direction: String): Boolean {
        val dir = direction.lowercase().trim().ifEmpty { "down" }
        val forward = dir == "down" || dir == "right" || dir == "forward"
        if (dir == "down" || dir == "up" || dir == "forward" || dir == "backward") {
            val root = getOrderedNonJarvisRoots(packageName).firstOrNull()?.second
            val scrollable = root?.let { findScrollableNode(it) }
            if (scrollable != null) {
                val action = if (forward) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                if (runCatching { scrollable.performAction(action) }.getOrDefault(false)) {
                    return true
                }
            }
        }
        return when (dir) {
            "up", "backward" -> performSwipe(0.5f, 0.28f, 0.5f, 0.78f, 340L)
            "left" -> performSwipe(0.20f, 0.5f, 0.85f, 0.5f, 300L)
            "right" -> performSwipe(0.85f, 0.5f, 0.20f, 0.5f, 300L)
            else -> performSwipe(0.5f, 0.78f, 0.5f, 0.26f, 340L)
        }
    }

    /** Dispatches a smooth swipe gesture using normalized (0.0..1.0) screen coordinates. */
    suspend fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 320L
    ): Boolean = suspendCancellableCoroutine { cont ->
        val dm = resources.displayMetrics
        val path = Path().apply {
            moveTo(startX.coerceIn(0.02f, 0.98f) * dm.widthPixels, startY.coerceIn(0.02f, 0.98f) * dm.heightPixels)
            lineTo(endX.coerceIn(0.02f, 0.98f) * dm.widthPixels, endY.coerceIn(0.02f, 0.98f) * dm.heightPixels)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(80L, 1200L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = runCatching {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            }, mainHandler)
        }.getOrDefault(false)
        if (!dispatched && cont.isActive) cont.resume(false)
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float, durationMs: Long): Boolean =
        suspendCancellableCoroutine { cont ->
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = runCatching {
                dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                }, mainHandler)
            }.getOrDefault(false)
            if (!dispatched && cont.isActive) cont.resume(false)
        }

    /** Executes global Android navigation/system actions. */
    fun performGlobalKey(key: String): Boolean {
        val action = when (key.lowercase().trim()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents", "recent", "overview" -> GLOBAL_ACTION_RECENTS
            "notifications", "notification_shade" -> GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings", "qs" -> GLOBAL_ACTION_QUICK_SETTINGS
            "lock", "lock_screen" -> GLOBAL_ACTION_LOCK_SCREEN
            "screenshot" -> GLOBAL_ACTION_TAKE_SCREENSHOT
            "power", "power_dialog" -> GLOBAL_ACTION_POWER_DIALOG
            else -> return false
        }
        return runCatching { performGlobalAction(action) }.getOrDefault(false)
    }

    private fun findScrollableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < 120) {
            val node = queue.removeFirst()
            seen++
            if (node.isVisibleToUser && node.isScrollable) return node
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::add)
            }
        }
        return null
    }

    private data class RawCapture(
        val windows: List<ScreenWindowText>,
        val signature: String,
        val isLoading: Boolean,
        val blockedAppDetected: Boolean
    )

    private fun getOrderedNonJarvisRoots(ownPackage: String): List<Pair<String, AccessibilityNodeInfo>> {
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
        return roots
    }

    private fun collectAllVisibleWindows(ownPackage: String): RawCapture {
        val roots = getOrderedNonJarvisRoots(ownPackage)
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
                    val safe = com.jarvis.assistant.security.SensitiveTextRedactor.redact(best)
                    lines.add(safe.take(MAX_LINE_LENGTH))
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

    private fun shortRoleName(cls: String, editable: Boolean, checkable: Boolean): String = when {
        editable -> "input"
        checkable -> "toggle"
        cls.contains("Button", ignoreCase = true) -> "button"
        cls.contains("Image", ignoreCase = true) -> "image"
        cls.contains("Text", ignoreCase = true) -> "text"
        cls.contains("RecyclerView", ignoreCase = true) || cls.contains("ScrollView", ignoreCase = true) -> "list"
        else -> cls.substringAfterLast('.').lowercase().ifEmpty { "view" }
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
        private const val MAX_INTERACTIVE_NODES = 350
        private const val MAX_ELEMENTS = 90
        private const val MAX_LINES_PER_WINDOW = 120
        private const val MAX_LINE_LENGTH = 200
        private const val MAX_TOTAL_CHARS = 6_000
        private const val INTERACTIVE_STABILITY_TIMEOUT_MS = 3_500L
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
