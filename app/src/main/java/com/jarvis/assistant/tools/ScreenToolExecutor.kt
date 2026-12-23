package com.jarvis.assistant.tools

import com.google.gson.JsonObject
import com.jarvis.assistant.planner.SafetyPolicy
import com.jarvis.assistant.planner.TaskPlanner
import com.jarvis.assistant.service.JarvisAccessibilityService
import kotlinx.coroutines.delay

/** Executes screen-control tools through JarvisAccessibilityService with planner and safety checks. */
class ScreenToolExecutor(
    private val planner: TaskPlanner
) {
    fun inspectScreen(): JsonObject {
        val service = JarvisAccessibilityService.instance
            ?: return err("accessibility_off")
        val snap = service.captureSnapshot(planner.nextSnapshotId())
        if (SafetyPolicy.isBlockedApp(snap.packageName)) {
            return err("blocked_sensitive_app")
        }
        planner.recordSnapshot(snap)
        return snap.toJson().apply { addProperty("ok", true) }
    }

    suspend fun tap(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val elementId = args.get("element")?.asInt ?: return err("missing element")
        val label = args.get("label")?.asString.orEmpty()
        val confirmed = args.get("user_confirmed")?.asBoolean ?: false

        val elem = planner.validateElement(elementId, label).getOrElse {
            return err(it.message ?: "stale_screen")
        }
        val before = planner.latestSnapshot ?: return err("stale_screen")
        if (SafetyPolicy.isBlockedApp(before.packageName)) return err("blocked_sensitive_app")
        if (SafetyPolicy.isRestrictedPermissionTap(before, elem)) return err("blocked_restricted_permission")
        if (!elem.enabled) return err("element_disabled")
        if (SafetyPolicy.requiresUserConfirmation(elem.label) && !confirmed) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "confirmation_required")
                addProperty("element", elem.label)
            }
        }

        val actionKey = "tap:${elem.id}:${elem.label}"
        val clicked = service.performClick(elem.id)
        if (!clicked) {
            val stuck = planner.recordFailure(actionKey)
            return err(if (stuck) "repeated_failure_stop" else "tap_failed")
        }
        delay(420)
        val after = service.captureSnapshot(planner.nextSnapshotId())
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        if (changed) planner.clearFailure(actionKey) else planner.recordFailure(actionKey)
        return after.toJson(screenChanged = changed).apply { addProperty("ok", true) }
    }

    suspend fun typeText(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val elementId = args.get("element")?.asInt ?: return err("missing element")
        val label = args.get("label")?.asString.orEmpty()
        val text = args.get("text")?.asString ?: return err("missing text")
        val submit = args.get("submit")?.asBoolean ?: false

        val elem = planner.validateElement(elementId, label).getOrElse {
            return err(it.message ?: "stale_screen")
        }
        val before = planner.latestSnapshot ?: return err("stale_screen")
        if (SafetyPolicy.isBlockedApp(before.packageName)) return err("blocked_sensitive_app")
        if (SafetyPolicy.isSensitiveInput(elem)) return err("blocked_sensitive_input")

        val ok = service.performTypeText(elem.id, text, submit)
        if (!ok) return err("type_failed")
        delay(420)
        val after = service.captureSnapshot(planner.nextSnapshotId())
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        return after.toJson(screenChanged = changed).apply { addProperty("ok", true) }
    }

    suspend fun scroll(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val direction = args.get("direction")?.asString?.lowercase()?.trim().orEmpty()
        val before = service.captureSnapshot(planner.nextSnapshotId())
        if (SafetyPolicy.isBlockedApp(before.packageName)) return err("blocked_sensitive_app")
        val didScroll = service.performScroll(direction)
        delay(380)
        val after = service.captureSnapshot(planner.nextSnapshotId())
        val changed = after.signature() != before.signature()
        planner.recordSnapshot(after)
        return after.toJson(screenChanged = changed || didScroll).apply { addProperty("ok", didScroll) }
    }

    suspend fun pressKey(args: JsonObject): JsonObject {
        planner.nextStepOrLimitError()?.let { return err(it) }
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val key = args.get("key")?.asString?.lowercase()?.trim().orEmpty()
        val before = planner.latestSnapshot
        val ok = service.performGlobalKey(key)
        delay(350)
        val after = service.captureSnapshot(planner.nextSnapshotId())
        val changed = before == null || after.signature() != before.signature()
        planner.recordSnapshot(after)
        return after.toJson(screenChanged = changed).apply { addProperty("ok", ok) }
    }

    suspend fun waitForScreen(args: JsonObject): JsonObject {
        val service = JarvisAccessibilityService.instance ?: return err("accessibility_off")
        val ms = (args.get("ms")?.asLong ?: 900L).coerceIn(200L, 3000L)
        delay(ms)
        val snap = service.captureSnapshot(planner.nextSnapshotId())
        planner.recordSnapshot(snap)
        return snap.toJson().apply { addProperty("ok", true) }
    }

    private fun err(code: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", code)
    }
}
