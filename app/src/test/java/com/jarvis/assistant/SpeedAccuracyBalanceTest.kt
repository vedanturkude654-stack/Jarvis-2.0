package com.jarvis.assistant

import com.jarvis.assistant.network.GeminiApiDiagnostics
import com.jarvis.assistant.planner.MultiStepLoopController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedAccuracyBalanceTest {

    @Test
    fun isComplexGoalRoutesSimpleFastAndComplexToStrongPlanner() {
        // Simple single-step commands stay fast.
        assertFalse(MultiStepLoopController.isComplexGoal("turn on flashlight"))
        assertFalse(MultiStepLoopController.isComplexGoal("set alarm for 7 am"))
        assertFalse(MultiStepLoopController.isComplexGoal("open YouTube"))
        assertFalse(MultiStepLoopController.isComplexGoal(""))

        // Complex multi-step / EN / HI / MR / Hinglish goals use strong planning model on turn 0.
        assertTrue(MultiStepLoopController.isComplexGoal("set alarm for 7 am and create a study note"))
        assertTrue(MultiStepLoopController.isComplexGoal("उद्या सकाळी ७ चा अलार्म लाव आणि अभ्यासाची नोट बनव"))
        assertTrue(MultiStepLoopController.isComplexGoal("YouTube kholo aur lofi song play karo"))
        assertTrue(MultiStepLoopController.isComplexGoal("compare phone prices on Chrome"))
        assertTrue(MultiStepLoopController.isComplexGoal("open settings, turn on DND, lower brightness"))
    }

    @Test
    fun retryPolicyCapsRetriesAtOnceAndNeverRetriesIrreversibleTools() {
        assertEquals(1, MultiStepLoopController.MAX_ACTION_RETRIES)

        assertTrue("send_whatsapp_message" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)
        assertTrue("send_sms" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)
        assertTrue("call_contact" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)
        assertTrue("delete_note" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)
        assertTrue("delete_routine" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)
        assertTrue("forget_memory" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)

        assertFalse("open_app" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)
        assertFalse("set_alarm" in MultiStepLoopController.IRREVERSIBLE_NO_RETRY_TOOLS)
    }

    @Test
    fun strongPlanningModelsPreferStrongerModelFirst() {
        assertTrue(GeminiApiDiagnostics.PLANNING_MODELS.isNotEmpty())
        assertEquals("gemini-3.6-flash", GeminiApiDiagnostics.PLANNING_MODELS.first())
        assertEquals("gemini-3.5-flash-lite", GeminiApiDiagnostics.REST_MODELS.first())
    }
}
