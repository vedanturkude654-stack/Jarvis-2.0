package com.jarvis.assistant

import com.jarvis.assistant.planner.StepState
import com.jarvis.assistant.planner.TaskPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPlannerTest {

    @Test
    fun tracksLiveMultiStepProgressAndCompletion() {
        val planner = TaskPlanner()
        planner.beginPlan("Focus", listOf("Mute ring", "Lower media", "Start timer"))
        val start = planner.progress.value
        assertNotNull(start)
        assertTrue(start!!.isRunning)
        assertEquals(0f, start.fraction, 1e-4f)

        planner.updateStep(0, StepState.RUNNING)
        planner.updateStep(0, StepState.DONE, "muted")
        assertEquals(1, planner.progress.value!!.completedCount)
        assertEquals(1f / 3f, planner.progress.value!!.fraction, 1e-3f)

        planner.updateStep(1, StepState.DONE)
        planner.updateStep(2, StepState.DONE)
        planner.finishPlan("Focus complete (3/3)")
        assertFalse(planner.progress.value!!.isRunning)
        assertEquals(1f, planner.progress.value!!.fraction, 1e-3f)
        assertEquals("Focus complete (3/3)", planner.lastTaskSummary)

        planner.clearProgress()
        assertNull(planner.progress.value)
    }

    @Test
    fun cancelMarksPendingStepsSkipped() {
        val planner = TaskPlanner()
        planner.beginPlan("Morning", listOf("Step 1", "Step 2"))
        planner.updateStep(0, StepState.DONE)
        planner.cancel()
        val p = planner.progress.value!!
        assertTrue(p.cancelled)
        assertFalse(p.isRunning)
        assertEquals(StepState.DONE, p.steps[0].state)
        assertEquals(StepState.SKIPPED, p.steps[1].state)
    }
}
