package com.jarvis.assistant.tools

import com.google.gson.JsonObject
import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.planner.ScreenSnapshot
import com.jarvis.assistant.planner.TaskPlanner
import com.jarvis.assistant.service.JarvisAccessibilityService
import kotlinx.coroutines.delay

/**
 * Executes safe on-screen UI automation through [JarvisAccessibilityService]:
 * inspect, tap (by ID, text, or normalized coords), find-and-tap with auto-scroll,
 * long-press, type text (+ submit), scroll, swipe, global navigation keys, and smart wait.
 *
 * Strictly enforces:
 * - Banking/UPI/payment/password-manager apps blocked (`SafetyPolicy.isBlockedApp`).
 * - Password/OTP/PIN/CVV fields never read or typed into (`SafetyPolicy.isSensitiveInput`).
 * - OS permission popups pause cleanly for user interaction (`permission_required`).
 * - High-risk confirmation buttons require `user_confirmed=true`.
 */
class ScreenToolExecutor(private val planner: TaskPlanner) {

    suspend fun inspectScreen(args: JsonObject = JsonObject()): JsonObject {
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val waitMs = (args.get("timeout_ms")?.asLong ?: 3_500L).coerceIn(500L, 8_000L)
        val snap = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true, timeoutMs = waitMs)
        if (SafetyPolicy.isBlockedApp(snap.packageName)) {
            return err("blocked_sensitive_app", "This app is protected for your safety, so I can't control it.")
        }
        planner.recordSnapshot(snap)
        return enrichSnapshotJson(snap, screenChanged = null)
    }

    suspend fun tap(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val confirmed = args.get("user_confirmed")?.asBoolean ?: false

        val hasElement = args.has("element") && !args.get("element").isJsonNull
        val textQuery = args.get("text")?.asString?.trim().orEmpty()
        val hasCoords = args.has("x") && args.has("y") && !args.get("x").isJsonNull && !args.get("y").isJsonNull

        val before = planner.latestSnapshot
            ?: service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true).also(planner::recordSnapshot)

        if (SafetyPolicy.isBlockedApp(before.packageName)) {
            return err("blocked_sensitive_app", "This app is protected for your safety, so I can't tap in it.")
        }
        if (SafetyPolicy.isRuntimePermissionDialog(before.packageName)) {
            return err(
                "permission_required",
                "Android is showing a permission popup. Please tap Allow or Deny yourself, then tell me to continue."
            )
        }

        // Coordinate fallback when element has no accessibility node (e.g. canvas/custom widget).
        if (!hasElement && textQuery.isBlank() && hasCoords) {
            val nx = args.get("x").asFloat
            val ny = args.get("y").asFloat
            val ok = service.performTapAtNormalized(nx, ny)
            if (!ok) return err("tap_failed")
            delay(380)
            val after = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
            val changed = after.signature() != before.signature()
            planner.recordSnapshot(after)
            return enrichSnapshotJson(after, changed).apply { addProperty("ok", true) }
        }

        // Resolve element by ID first, otherwise smart text search (refreshing snapshot once if stale).
        var elem = when {
            hasElement -> {
                val id = args.get("element").asInt
                val expectedLabel = args.get("label")?.asString.orEmpty()
                if (expectedLabel.isNotBlank()) {
                    planner.validateElement(id, expectedLabel).getOrNull()
                } else {
                    before.elements.firstOrNull { it.id == id }
                }
            }
            textQuery.isNotBlank() -> planner.findElementByText(textQuery)
            else -> return err("missing_target", "Provide element id, text label, or x/y coordinates.")
        }

        // Refresh snapshot once automatically if element wasn't found.
        if (elem == null && textQuery.isNotBlank()) {
            val fresh = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
            if (SafetyPolicy.isBlockedApp(fresh.packageName)) return err("blocked_sensitive_app")
            planner.recordSnapshot(fresh)
            elem = planner.findElementByText(textQuery)
        }

        if (elem == null) {
            return err("element_not_found", if (textQuery.isNotBlank()) "Could not find \"$textQuery\" on screen." else "Element is stale; call inspect_screen again.")
        }

        if (SafetyPolicy.isRestrictedPermissionTap(planner.latestSnapshot ?: before, elem)) {
            return err(
                "blocked_restricted_permission",
                "Please tap \"${elem.label}\" yourself to approve this Android permission."
            )
        }
        if (elem.isPassword || SafetyPolicy.isSensitiveInput(elem)) {
            return err("blocked_sensitive_input", "For your safety, I won't tap or type into password/OTP fields.")
        }
        if (!elem.enabled) return err("element_disabled")
        if (SafetyPolicy.requiresUserConfirmation(elem.label) && !confirmed) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "confirmation_required")
                addProperty("element", elem.label)
                addProperty("message", "Confirm before tapping \"${elem.label}\"?")
            }
        }

        val actionKey = "tap:${elem.id}:${elem.label}"
        val clicked = service.performClick(elem.id)
        if (!clicked) {
            val stuck = planner.recordFailure(actionKey)
            return err(if (stuck) "repeated_failure_stop" else "tap_failed")
        }
        delay(380)
        val after = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        if (changed) planner.clearFailure(actionKey) else planner.recordFailure(actionKey)
        return enrichSnapshotJson(after, changed).apply {
            addProperty("ok", true)
            addProperty("tapped", elem.label)
        }
    }

    /** Automatically scrolls down/up until [text] appears on screen, then taps it. */
    suspend fun findAndTap(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val target = args.get("text")?.asString?.trim().orEmpty()
        if (target.isBlank()) return err("missing_text")
        val maxScrolls = (args.get("max_scrolls")?.asInt ?: 4).coerceIn(1, 8)
        val direction = args.get("direction")?.asString?.lowercase()?.trim()?.ifEmpty { "down" } ?: "down"
        val confirmed = args.get("user_confirmed")?.asBoolean ?: false

        var lastSnap = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
        if (SafetyPolicy.isBlockedApp(lastSnap.packageName)) return err("blocked_sensitive_app")
        planner.recordSnapshot(lastSnap)

        for (attempt in 0..maxScrolls) {
            val found = planner.findElementByText(target)
            if (found != null) {
                return tap(JsonObject().apply {
                    addProperty("element", found.id)
                    addProperty("label", found.label)
                    addProperty("user_confirmed", confirmed)
                })
            }
            if (attempt == maxScrolls) break
            planner.nextStepOrLimitError()?.let { return err(it) }
            val scrolled = service.performScroll(direction)
            delay(380)
            val nextSnap = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
            val changed = nextSnap.signature() != lastSnap.signature()
            planner.recordSnapshot(nextSnap)
            lastSnap = nextSnap
            if (!scrolled && !changed) break
        }
        return err("element_not_found", "Scrolled looking for \"$target\" but couldn't find it.")
    }

    suspend fun longPress(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val before = planner.latestSnapshot
            ?: service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true).also(planner::recordSnapshot)
        if (SafetyPolicy.isBlockedApp(before.packageName)) return err("blocked_sensitive_app")
        if (SafetyPolicy.isRuntimePermissionDialog(before.packageName)) return err("permission_required")

        val textQuery = args.get("text")?.asString?.trim().orEmpty()
        val elem = when {
            args.has("element") && !args.get("element").isJsonNull -> before.elements.firstOrNull { it.id == args.get("element").asInt }
            textQuery.isNotBlank() -> planner.findElementByText(textQuery)
            else -> return err("missing_target")
        } ?: return err("element_not_found")

        if (elem.isPassword || SafetyPolicy.isSensitiveInput(elem)) return err("blocked_sensitive_input")
        val ok = service.performLongPress(elem.id)
        if (!ok) return err("long_press_failed")
        delay(420)
        val after = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        return enrichSnapshotJson(after, changed).apply {
            addProperty("ok", true)
            addProperty("long_pressed", elem.label)
        }
    }

    suspend fun typeText(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val text = args.get("text")?.asString ?: return err("missing_text")
        val submit = args.get("submit")?.asBoolean ?: false

        val before = planner.latestSnapshot
            ?: service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true).also(planner::recordSnapshot)
        if (SafetyPolicy.isBlockedApp(before.packageName)) return err("blocked_sensitive_app")

        val labelHint = args.get("label")?.asString.orEmpty()
        val elem = when {
            args.has("element") && !args.get("element").isJsonNull -> {
                val id = args.get("element").asInt
                if (labelHint.isNotBlank()) planner.validateElement(id, labelHint).getOrNull()
                else before.elements.firstOrNull { it.id == id }
            }
            labelHint.isNotBlank() -> planner.findElementByText(labelHint)
            else -> before.elements.firstOrNull { it.editable && !it.isPassword }
        } ?: return err("element_not_found", "Could not find an input box. Call inspect_screen first.")

        if (SafetyPolicy.isSensitiveInput(elem)) {
            return err("blocked_sensitive_input", "For your safety, I won't type into password, PIN, OTP, or card fields.")
        }

        val ok = service.performTypeText(elem.id, text, submit)
        if (!ok) return err("type_failed")
        delay(420)
        val after = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        return enrichSnapshotJson(after, changed).apply {
            addProperty("ok", true)
            addProperty("typed_into", elem.label)
        }
    }

    suspend fun scroll(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val direction = args.get("direction")?.asString?.lowercase()?.trim()?.ifEmpty { "down" } ?: "down"
        val before = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = false)
        if (SafetyPolicy.isBlockedApp(before.packageName)) return err("blocked_sensitive_app")
        val didScroll = service.performScroll(direction)
        delay(380)
        val after = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        return enrichSnapshotJson(after, changed || didScroll).apply { addProperty("ok", didScroll) }
    }

    suspend fun swipe(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val sx = args.get("start_x")?.asFloat ?: return err("missing_coordinates")
        val sy = args.get("start_y")?.asFloat ?: return err("missing_coordinates")
        val ex = args.get("end_x")?.asFloat ?: return err("missing_coordinates")
        val ey = args.get("end_y")?.asFloat ?: return err("missing_coordinates")
        val duration = (args.get("duration_ms")?.asLong ?: 320L).coerceIn(80L, 1200L)

        val before = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = false)
        if (SafetyPolicy.isBlockedApp(before.packageName)) return err("blocked_sensitive_app")
        val ok = service.performSwipe(sx, sy, ex, ey, duration)
        delay(380)
        val after = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        return enrichSnapshotJson(after, changed).apply { addProperty("ok", ok) }
    }

    suspend fun pressKey(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val key = args.get("key")?.asString?.lowercase()?.trim().orEmpty()
        val before = planner.latestSnapshot
        val ok = service.performGlobalKey(key)
        delay(380)
        val after = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true)
        val changed = before == null || after.signature() != before.signature()
        planner.recordSnapshot(after)
        return enrichSnapshotJson(after, changed).apply {
            addProperty("ok", ok)
            addProperty("key", key)
        }
    }

    suspend fun waitForScreen(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val ms = (args.get("timeout_ms")?.asLong ?: args.get("ms")?.asLong ?: 2_500L).coerceIn(300L, 8_000L)
        val snap = service.captureInteractiveSnapshot(planner.nextSnapshotId(), waitForStability = true, timeoutMs = ms)
        if (SafetyPolicy.isBlockedApp(snap.packageName)) return err("blocked_sensitive_app")
        planner.recordSnapshot(snap)
        return enrichSnapshotJson(snap, screenChanged = null).apply { addProperty("ok", true) }
    }

    private fun enrichSnapshotJson(snap: ScreenSnapshot, screenChanged: Boolean?): JsonObject =
        snap.toJson(screenChanged = screenChanged).apply {
            addProperty("ok", true)
            if (SafetyPolicy.isRuntimePermissionDialog(snap.packageName)) {
                addProperty("permission_dialog_detected", true)
                addProperty(
                    "notice",
                    "Android is showing a permission popup. Pause and ask the user to tap Allow or Deny."
                )
            }
        }

    private fun err(code: String, message: String? = null): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", code)
        if (!message.isNullOrBlank()) addProperty("message", message)
    }
}
