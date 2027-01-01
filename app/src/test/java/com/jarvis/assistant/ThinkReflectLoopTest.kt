package com.jarvis.assistant

import com.google.gson.JsonObject
import com.jarvis.assistant.planner.LoopDecision
import com.jarvis.assistant.planner.LoopUiAction
import com.jarvis.assistant.planner.MultiStepLoopController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkReflectLoopTest {

    @Test
    fun parseLoopDecisionExtractsThoughtAcrossAllDecisionTypes() {
        val actions = MultiStepLoopController.parseLoopDecision(
            """{"status":"IN_PROGRESS","thought":"Need to tap Search first","actions":[{"type":"CLICK","x":500,"y":900}]}"""
        )
        assertTrue(actions is LoopDecision.Actions)
        assertEquals("Need to tap Search first", (actions as LoopDecision.Actions).thought)

        val wait = MultiStepLoopController.parseLoopDecision(
            """{"status":"IN_PROGRESS","thought":"Page is still loading","action":"NONE"}"""
        )
        assertTrue(wait is LoopDecision.Wait)
        assertEquals("Page is still loading", (wait as LoopDecision.Wait).thought)

        val done = MultiStepLoopController.parseLoopDecision(
            """{"status":"COMPLETED","thought":"Alarm confirmed on screen","summary":"Alarm set."}"""
        )
        assertTrue(done is LoopDecision.Completed)
        assertEquals("Alarm confirmed on screen", (done as LoopDecision.Completed).thought)
    }

    @Test
    fun shouldAutoRetryOnlyAllowsTransientErrors() {
        assertTrue(MultiStepLoopController.shouldAutoRetryActionError("timeout"))
        assertTrue(MultiStepLoopController.shouldAutoRetryActionError("stale_screen"))
        assertTrue(MultiStepLoopController.shouldAutoRetryActionError("screen_busy"))

        assertFalse(MultiStepLoopController.shouldAutoRetryActionError("tap_failed"))
        assertFalse(MultiStepLoopController.shouldAutoRetryActionError("type_failed"))
        assertFalse(MultiStepLoopController.shouldAutoRetryActionError("element_not_found"))
        assertFalse(MultiStepLoopController.shouldAutoRetryActionError("blocked_auto_browser"))
        assertFalse(MultiStepLoopController.shouldAutoRetryActionError(null))
    }

    @Test
    fun sameScreenUiActionDeduplicationClearsOnlyWhenScreenChanges() {
        val ctrl = MultiStepLoopController()
        ctrl.recordScreenProgress("screen_A")
        val click = LoopUiAction(type = "CLICK", x = 540f, y = 1200f)

        assertFalse(ctrl.isRepeatedUiActionOnCurrentScreen(click))
        ctrl.recordUiActionOnCurrentScreen(click)
        assertTrue(ctrl.isRepeatedUiActionOnCurrentScreen(click))

        // Unchanged screen keeps blocking the exact same click.
        ctrl.recordScreenProgress("screen_A")
        assertTrue(ctrl.isRepeatedUiActionOnCurrentScreen(click))

        // New screen allows interacting with coordinates again.
        ctrl.recordScreenProgress("screen_B")
        assertFalse(ctrl.isRepeatedUiActionOnCurrentScreen(click))
    }

    @Test
    fun duplicateToolCacheExplainsPassVsFailAndStopsAfterTwoRepeats() {
        val ctrl = MultiStepLoopController()
        val args = JsonObject().apply { addProperty("hour", 7); addProperty("minute", 0) }
        val passResp = JsonObject().apply { addProperty("ok", true) }
        ctrl.cacheToolResult("set_alarm", args, passResp)

        val dupPass = ctrl.checkDuplicateCall("set_alarm", args)
        assertTrue(dupPass != null)
        assertTrue(dupPass!!.get("notice").asString.contains("already PASSED"))

        val failArgs = JsonObject().apply { addProperty("name", "MissingApp") }
        val failResp = JsonObject().apply { addProperty("ok", false); addProperty("error", "app_not_found") }
        ctrl.cacheToolResult("open_app", failArgs, failResp)

        val dupFail = ctrl.checkDuplicateCall("open_app", failArgs)
        assertTrue(dupFail != null)
        assertTrue(dupFail!!.get("notice").asString.contains("already FAILED"))

        assertFalse(ctrl.recordDuplicateCall())
        assertTrue(ctrl.recordDuplicateCall())
        ctrl.clearDuplicateCallStreak()
        assertEquals(0, ctrl.consecutiveDuplicateCalls)
    }

    @Test
    fun outcomeReflectionBlockCoversPassUnchangedAndFail() {
        val passNative = MultiStepLoopController.buildOutcomeReflectionBlock("Set alarm", ok = true, isUiTool = false)
        assertTrue(passNative.contains("PASSED"))
        assertTrue(passNative.contains("Do NOT repeat"))

        val passUnchanged = MultiStepLoopController.buildOutcomeReflectionBlock(
            "Tap button", ok = true, isUiTool = true, screenChanged = false
        )
        assertTrue(passUnchanged.contains("SCREEN UNCHANGED"))
        assertTrue(passUnchanged.contains("Do NOT blindly repeat"))

        val fail = MultiStepLoopController.buildOutcomeReflectionBlock(
            "Open app", ok = false, errorCode = "app_not_found", detail = "Not installed", isUiTool = true
        )
        assertTrue(fail.contains("FAILED"))
        assertTrue(fail.contains("why did it fail"))
        assertTrue(fail.contains("app_not_found"))
    }
}
