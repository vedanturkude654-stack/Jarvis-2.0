package com.jarvis.assistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.assistant.planner.ScreenElement
import com.jarvis.assistant.planner.ScreenSnapshot

/** Accessibility service exposing safe node inspection and element-based screen actions. */
class JarvisAccessibilityService : AccessibilityService() {

    private val nodeMap = mutableMapOf<Int, AccessibilityNodeInfo>()
    private val mapLock = Any()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        clearNodes()
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun captureSnapshot(snapshotId: Long): ScreenSnapshot {
        val root = rootInActiveWindow
            ?: return ScreenSnapshot(snapshotId, "", emptyList(), isLoading = true)
        val packageName = root.packageName?.toString().orEmpty()
        val elements = mutableListOf<ScreenElement>()
        val newNodes = mutableMapOf<Int, AccessibilityNodeInfo>()
        var isLoading = false
        var nextId = 1

        fun traverse(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 20 || elements.size >= MAX_ELEMENTS) return
            if (!node.isVisibleToUser) return

            val cls = node.className?.toString().orEmpty()
            if (cls.contains("ProgressBar", ignoreCase = true)) {
                isLoading = true
            }

            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = node.hintText?.toString()?.trim().orEmpty()
            val label = text.ifEmpty { desc }.ifEmpty { hint }
            val interactive = node.isClickable || node.isEditable || node.isCheckable

            if (interactive || label.isNotEmpty()) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                if (rect.width() > 0 && rect.height() > 0) {
                    val role = cls.substringAfterLast('.').ifEmpty { "View" }
                    val safeLabel = label.ifEmpty { role }.take(120)
                    val id = nextId++
                    elements.add(
                        ScreenElement(
                            id = id,
                            label = safeLabel,
                            role = role,
                            clickable = node.isClickable,
                            editable = node.isEditable,
                            checkable = node.isCheckable,
                            checked = node.isChecked,
                            enabled = node.isEnabled,
                            isPassword = node.isPassword,
                            viewId = node.viewIdResourceName.orEmpty(),
                            boundsKey = "${rect.left},${rect.top},${rect.right},${rect.bottom}"
                        )
                    )
                    newNodes[id] = node
                }
            }

            for (i in 0 until node.childCount) {
                if (elements.size >= MAX_ELEMENTS) break
                traverse(node.getChild(i), depth + 1)
            }
        }

        traverse(root, 0)
        synchronized(mapLock) {
            nodeMap.clear()
            nodeMap.putAll(newNodes)
        }
        return ScreenSnapshot(snapshotId, packageName, elements, isLoading)
    }

    fun performClick(elementId: Int): Boolean {
        val node = synchronized(mapLock) { nodeMap[elementId] } ?: return false
        var cursor: AccessibilityNodeInfo? = node
        var hops = 0
        while (cursor != null && hops < 4) {
            if (cursor.isClickable && cursor.isEnabled) {
                return cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cursor = cursor.parent
            hops++
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun performTypeText(elementId: Int, text: String, submit: Boolean): Boolean {
        val node = synchronized(mapLock) { nodeMap[elementId] } ?: return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val typed = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (typed && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return typed
    }

    fun performScroll(direction: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val forward = direction == "down" || direction == "right" || direction.isBlank()
        val scrollable = findScrollable(root)
        if (scrollable != null) {
            val action = if (forward) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (scrollable.performAction(action)) return true
        }
        return performGestureScroll(direction)
    }

    fun performGlobalKey(key: String): Boolean {
        val action = when (key) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return performGlobalAction(action)
    }

    private fun findScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            val found = findScrollable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun performGestureScroll(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val cx = metrics.widthPixels * 0.5f
        val cy = metrics.heightPixels * 0.5f
        val path = Path()
        when (direction) {
            "up" -> {
                path.moveTo(cx, metrics.heightPixels * 0.30f)
                path.lineTo(cx, metrics.heightPixels * 0.72f)
            }
            "left" -> {
                path.moveTo(metrics.widthPixels * 0.25f, cy)
                path.lineTo(metrics.widthPixels * 0.80f, cy)
            }
            "right" -> {
                path.moveTo(metrics.widthPixels * 0.80f, cy)
                path.lineTo(metrics.widthPixels * 0.25f, cy)
            }
            else -> {
                path.moveTo(cx, metrics.heightPixels * 0.72f)
                path.lineTo(cx, metrics.heightPixels * 0.30f)
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 260)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun clearNodes() {
        synchronized(mapLock) { nodeMap.clear() }
    }

    companion object {
        private const val MAX_ELEMENTS = 100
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
