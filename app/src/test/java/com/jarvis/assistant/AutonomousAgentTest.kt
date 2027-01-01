package com.jarvis.assistant

import com.google.gson.JsonObject
import com.jarvis.assistant.agent.AgentExecutionBus
import com.jarvis.assistant.agent.AgentRiskPolicy
import com.jarvis.assistant.agent.ExecutionContext
import com.jarvis.assistant.agent.PlanNodeKind
import com.jarvis.assistant.agent.RiskTier
import com.jarvis.assistant.agent.ScopedOtpBridge
import com.jarvis.assistant.agent.TaskPlan
import com.jarvis.assistant.agent.TaskPlanNode
import com.jarvis.assistant.agent.TaskPlanOrchestrator
import com.jarvis.assistant.tools.ToolOutcome
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutonomousAgentTest {

    @After
    fun tearDown() {
        ScopedOtpBridge.closeWindow()
        AgentExecutionBus.resetForTest()
    }

    @Test
    fun executionContextWipesEphemeralSecretOnRead() {
        val ctx = ExecutionContext(runId = "r1", goal = "test", allowedDomain = "uidai.gov.in")
        ctx.setEphemeralSecret("482913")
        assertTrue(ctx.hasEphemeralSecret())
        assertEquals("482913", ctx.consumeEphemeralSecret())
        assertFalse(ctx.hasEphemeralSecret())
        assertNull(ctx.consumeEphemeralSecret())

        ctx.putVar("ref", "abc123")
        ctx.addDownloadedUri("content://downloads/1")
        ctx.setEphemeralSecret("999000")
        ctx.clear()
        assertNull(ctx.getVar("ref"))
        assertTrue(ctx.getDownloadedUris().isEmpty())
        assertNull(ctx.consumeEphemeralSecret())
    }

    @Test
    fun scopedOtpBridgeCapturesOnlyInsideActiveWindowAndWipes() {
        // Closed window must reject OTPs.
        assertFalse(ScopedOtpBridge.onIncomingText("VM-UIDAI", "Your OTP is 123456"))
        assertNull(ScopedOtpBridge.consumeOtp())

        // Open window with sender hint.
        ScopedOtpBridge.openWindow(senderHints = listOf("uidai"), expectedLengths = setOf(6), ttlMs = 60_000L, nowMs = 1_000L)
        assertFalse(ScopedOtpBridge.onIncomingText("SPAM", "Your OTP is 555555", nowMs = 2_000L))
        assertTrue(ScopedOtpBridge.onIncomingText("VM-UIDAI", "Your Aadhaar OTP is 654321. Do not share.", nowMs = 3_000L))
        assertTrue(ScopedOtpBridge.hasCapturedOtp(nowMs = 4_000L))
        assertEquals("654321", ScopedOtpBridge.consumeOtp(nowMs = 4_000L))
        // Immediately wiped and closed after single read.
        assertNull(ScopedOtpBridge.consumeOtp(nowMs = 4_500L))
        assertFalse(ScopedOtpBridge.isWindowActive(nowMs = 4_500L))

        // Expired window must wipe and reject.
        ScopedOtpBridge.openWindow(ttlMs = 15_000L, nowMs = 10_000L)
        assertTrue(ScopedOtpBridge.onIncomingText("BANK", "Verification code: 4488", nowMs = 12_000L))
        assertNull(ScopedOtpBridge.consumeOtp(nowMs = 30_000L))
    }

    @Test
    fun riskPolicyClassifiesToolsDocsBlockersAndDomains() {
        assertEquals(RiskTier.READ_ONLY, AgentRiskPolicy.classifyTool("read_screen_nodes"))
        assertEquals(RiskTier.READ_ONLY, AgentRiskPolicy.classifyTool("query_media_downloads"))
        assertEquals(RiskTier.MUTATING_LOW, AgentRiskPolicy.classifyTool("scroll_screen"))
        assertEquals(RiskTier.SENSITIVE_EXTERNAL, AgentRiskPolicy.classifyTool("send_downloaded_file_whatsapp"))
        assertEquals(RiskTier.FINANCIAL_OR_AUTH, AgentRiskPolicy.classifyTool("open_otp_window"))

        assertTrue(AgentRiskPolicy.isSensitiveDocument("eAadhaar_2027.pdf"))
        assertTrue(AgentRiskPolicy.isSensitiveDocument("pan_card_copy.jpg"))
        assertTrue(AgentRiskPolicy.isSensitiveDocument("आधार कार्ड.pdf"))
        assertFalse(AgentRiskPolicy.isSensitiveDocument("lecture_notes.pdf"))

        assertEquals("CAPTCHA verification", AgentRiskPolicy.detectTakeoverBlocker("Please solve the reCAPTCHA to continue"))
        assertEquals("DigiLocker sign-in", AgentRiskPolicy.detectTakeoverBlocker("Authenticate via DigiLocker"))
        assertEquals("biometric authentication", AgentRiskPolicy.detectTakeoverBlocker("Use fingerprint biometric"))
        assertNull(AgentRiskPolicy.detectTakeoverBlocker("Welcome to your dashboard"))

        assertTrue(AgentRiskPolicy.isUrlAllowedForRun("https://myaadhaar.uidai.gov.in/portal", "uidai.gov.in"))
        assertFalse(AgentRiskPolicy.isUrlAllowedForRun("https://evil-phish.example/login", "uidai.gov.in"))
        assertTrue(AgentRiskPolicy.isUrlAllowedForRun("https://wa.me/919999999999", "uidai.gov.in", allowExternalShare = true))
    }

    @Test
    fun orchestratorSupportsBranchingAndCheckpointResume() = runBlocking {
        val executed = mutableListOf<String>()
        val orchestrator = TaskPlanOrchestrator { name, _ ->
            executed.add(name)
            when (name) {
                "primary_fail" -> ToolOutcome(JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "not_found")
                })
                else -> ToolOutcome(JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("result", "ok_$name")
                })
            }
        }

        val plan = TaskPlan(
            goal = "branch test",
            nodes = listOf(
                TaskPlanNode(
                    id = "n1",
                    kind = PlanNodeKind.UI_INTERACT,
                    label = "Try primary",
                    toolName = "primary_fail",
                    maxRetries = 0,
                    onFailureBranchId = "n2"
                ),
                TaskPlanNode(
                    id = "n2",
                    kind = PlanNodeKind.UI_INTERACT,
                    label = "Fallback step",
                    toolName = "fallback_ok",
                    maxRetries = 0
                )
            )
        )
        val ctx = ExecutionContext(runId = plan.runId, goal = plan.goal)
        val res = orchestrator.runPlan(plan, ctx, initialBackoffMs = 1L)
        assertTrue(res.ok)
        assertEquals(listOf("primary_fail", "fallback_ok"), executed)

        // Checkpoint resume must skip already completed node IDs.
        executed.clear()
        val resumePlan = TaskPlan(
            goal = "resume test",
            nodes = listOf(
                TaskPlanNode(id = "a", kind = PlanNodeKind.APP_LAUNCH, label = "Already done", toolName = "step_a"),
                TaskPlanNode(id = "b", kind = PlanNodeKind.UI_INTERACT, label = "Remaining", toolName = "step_b", dependsOn = listOf("a"))
            )
        )
        val resumeCtx = ExecutionContext(runId = resumePlan.runId, goal = resumePlan.goal)
        resumeCtx.markNodeCompleted("a")
        val res2 = orchestrator.runPlan(resumePlan, resumeCtx, initialBackoffMs = 1L)
        assertTrue(res2.ok)
        assertEquals(listOf("step_b"), executed)
    }

    @Test
    fun orchestratorPausesOnSensitiveDocumentAndBlocksOffDomain() = runBlocking {
        val orchestrator = TaskPlanOrchestrator { _, _ ->
            ToolOutcome(JsonObject().apply { addProperty("ok", true) })
        }

        val sensitivePlan = TaskPlan(
            goal = "share aadhaar",
            nodes = listOf(
                TaskPlanNode(
                    id = "share",
                    kind = PlanNodeKind.SHARE_OR_COMMIT,
                    label = "Share eAadhaar.pdf on WhatsApp",
                    toolName = "send_downloaded_file_whatsapp",
                    argsJson = "{\"filename\":\"eAadhaar.pdf\"}"
                )
            )
        )
        val pausedRes = orchestrator.runPlan(sensitivePlan, ExecutionContext(sensitivePlan.runId, sensitivePlan.goal))
        assertFalse(pausedRes.ok)
        assertTrue(pausedRes.pausedForConfirmation)
        assertNotNull(pausedRes.confirmationPrompt)

        val offDomainPlan = TaskPlan(
            goal = "open portal",
            allowedDomain = "uidai.gov.in",
            nodes = listOf(
                TaskPlanNode(
                    id = "nav",
                    kind = PlanNodeKind.APP_LAUNCH,
                    label = "Open external link",
                    toolName = "open_url_in_browser",
                    argsJson = "{\"url\":\"https://example.org/phish\"}"
                )
            )
        )
        val blockedRes = orchestrator.runPlan(offDomainPlan, ExecutionContext(offDomainPlan.runId, offDomainPlan.goal, "uidai.gov.in"))
        assertFalse(blockedRes.ok)
        assertTrue(blockedRes.summary.contains("off-domain", ignoreCase = true))
    }

    @Test
    fun parseOrFormatDataFormatsJsonAndLines() {
        val jsonRes = TaskPlanOrchestrator.parseOrFormatData("{\"a\":1}", mode = "pretty_json")
        assertTrue(jsonRes.get("ok").asBoolean)
        assertTrue(jsonRes.get("result").asString.contains("\n"))

        val linesRes = TaskPlanOrchestrator.parseOrFormatData("one\n\ntwo\nthree", mode = "extract_lines")
        assertTrue(linesRes.get("ok").asBoolean)
        assertEquals(3, linesRes.get("count").asInt)
    }
}
