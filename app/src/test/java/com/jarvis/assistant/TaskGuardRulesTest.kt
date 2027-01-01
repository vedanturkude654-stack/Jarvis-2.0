package com.jarvis.assistant

import com.jarvis.assistant.planner.AgentTaskRunner
import com.jarvis.assistant.tools.DeviceToolExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskGuardRulesTest {

    @Test
    fun packageAlreadyOpenMatchesCaseInsensitivelyAndRejectsBlanks() {
        assertTrue(DeviceToolExecutor.isPackageAlreadyOpen("com.whatsapp", "com.whatsapp"))
        assertTrue(DeviceToolExecutor.isPackageAlreadyOpen("com.WhatsApp", "com.whatsapp"))
        assertFalse(DeviceToolExecutor.isPackageAlreadyOpen("com.android.chrome", "com.whatsapp"))
        assertFalse(DeviceToolExecutor.isPackageAlreadyOpen(null, "com.whatsapp"))
        assertFalse(DeviceToolExecutor.isPackageAlreadyOpen("", "com.whatsapp"))
        assertFalse(DeviceToolExecutor.isPackageAlreadyOpen("com.whatsapp", "   "))
    }

    @Test
    fun agentLoopLimitIsCappedAtTenStepsAndTurns() {
        assertEquals(10, AgentTaskRunner.MAX_AGENT_TURNS)
        assertEquals(10, AgentTaskRunner.MAX_AGENT_STEPS)
    }
}
