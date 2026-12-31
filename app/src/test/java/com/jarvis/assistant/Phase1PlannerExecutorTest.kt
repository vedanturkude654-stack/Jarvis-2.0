package com.jarvis.assistant

import com.google.gson.JsonArray
import com.jarvis.assistant.planner.LoopDecision
import com.jarvis.assistant.planner.MultiStepLoopController
import com.jarvis.assistant.service.AssistantPhase
import com.jarvis.assistant.service.JarvisRuntimeState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase1PlannerExecutorTest {

    @After
    fun tearDown() {
        JarvisRuntimeState.resetForTest()
    }

    @Test
    fun strictPlanStepsValidationEnforcesBoundsAndTypes() {
        assertTrue(MultiStepLoopController.validatePlanSteps(null).isFailure)
        assertTrue(MultiStepLoopController.validatePlanSteps(JsonArray()).isFailure)

        val tooMany = JsonArray().apply { repeat(13) { add("Step $it") } }
        assertTrue(MultiStepLoopController.validatePlanSteps(tooMany).isFailure)

        val blankStep = JsonArray().apply { add("Open YouTube"); add("   ") }
        assertTrue(MultiStepLoopController.validatePlanSteps(blankStep).isFailure)

        val valid = JsonArray().apply { add("Open YouTube"); add("Search lofi") }
        val res = MultiStepLoopController.validatePlanSteps(valid)
        assertTrue(res.isSuccess)
        assertEquals(listOf("Open YouTube", "Search lofi"), res.getOrThrow())
    }

    @Test
    fun strictLoopDecisionRejectsInvalidJsonAndUnsafeActions() {
        assertTrue(MultiStepLoopController.parseLoopDecision("") is LoopDecision.Invalid)
        assertTrue(MultiStepLoopController.parseLoopDecision("{broken json") is LoopDecision.Invalid)
        assertTrue(MultiStepLoopController.parseLoopDecision("""{"foo":"bar"}""") is LoopDecision.Invalid)
        assertTrue(MultiStepLoopController.parseLoopDecision("""{"status":"DONE_MAYBE"}""") is LoopDecision.Invalid)
        assertTrue(MultiStepLoopController.parseLoopDecision("""{"status":"IN_PROGRESS","actions":[]}""") is LoopDecision.Invalid)
        assertTrue(
            MultiStepLoopController.parseLoopDecision(
                """{"status":"IN_PROGRESS","actions":[{"type":"DELETE_EVERYTHING"}]}"""
            ) is LoopDecision.Invalid
        )
        assertTrue(
            MultiStepLoopController.parseLoopDecision(
                """{"status":"IN_PROGRESS","actions":[{"type":"CLICK","x":-5,"y":100}]}"""
            ) is LoopDecision.Invalid
        )
        assertTrue(
            MultiStepLoopController.parseLoopDecision(
                """{"status":"IN_PROGRESS","actions":[{"type":"OPEN_URL","url":"javascript:alert(1)"}]}"""
            ) is LoopDecision.Invalid
        )
        assertTrue(
            MultiStepLoopController.parseLoopDecision(
                """{"status":"IN_PROGRESS","actions":[{"type":"SET_TEXT","text":"   "}]}"""
            ) is LoopDecision.Invalid
        )

        val validClick = MultiStepLoopController.parseLoopDecision(
            """{"status":"IN_PROGRESS","actions":[{"type":"CLICK","x":540,"y":1200}]}"""
        )
        assertTrue(validClick is LoopDecision.Actions)
        assertEquals(1, (validClick as LoopDecision.Actions).actions.size)

        val validDone = MultiStepLoopController.parseLoopDecision(
            """{"status":"COMPLETED","summary":"Alarm set for 7 AM."}"""
        )
        assertTrue(validDone is LoopDecision.Completed)
    }

    @Test
    fun sharedRuntimeStateDrivesUiAndVoiceConsistently() {
        val spoken = mutableListOf<String>()
        JarvisRuntimeState.setVoiceListener { _, text -> spoken.add(text) }

        JarvisRuntimeState.setExecuting("tap", "tap \"Search\"")
        assertEquals(AssistantPhase.EXECUTING, JarvisRuntimeState.state.value.phase)
        assertEquals("tap", JarvisRuntimeState.state.value.activeTool)

        JarvisRuntimeState.setVerifying("verifying tap...")
        assertEquals(AssistantPhase.VERIFYING, JarvisRuntimeState.state.value.phase)

        JarvisRuntimeState.setWaitingConfirm("Send WhatsApp to Mom?")
        assertEquals(AssistantPhase.WAITING_CONFIRM, JarvisRuntimeState.state.value.phase)
        assertEquals(listOf("Send WhatsApp to Mom?"), spoken)

        JarvisRuntimeState.setPaused("otp", "Enter OTP yourself")
        assertEquals(AssistantPhase.PAUSED, JarvisRuntimeState.state.value.phase)
        assertEquals(2, spoken.size)

        JarvisRuntimeState.setCancelled("stopped", speakText = "Stopped.")
        assertEquals(AssistantPhase.CANCELLED, JarvisRuntimeState.state.value.phase)
        assertFalse(JarvisRuntimeState.state.value.audioLevel > 0f)
        assertEquals(3, spoken.size)
    }
}
