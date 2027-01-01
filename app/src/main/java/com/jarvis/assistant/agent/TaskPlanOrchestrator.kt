package com.jarvis.assistant.agent

import android.content.Context
import android.os.Environment
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.tools.ToolOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.math.pow

data class PlanRunResult(
    val ok: Boolean,
    val plan: TaskPlan,
    val summary: String,
    val pausedForConfirmation: Boolean = false,
    val pausedForTakeover: Boolean = false,
    val confirmationPrompt: String? = null,
    val completedCount: Int = 0,
    val failedCount: Int = 0
)

/**
 * General-purpose DAG / state-machine orchestrator supporting:
 * - Ordered & conditional execution with `dependsOn`
 * - Branching (`onFailureBranchId`)
 * - Per-step timeout + exponential backoff retries
 * - Risk-tier confirmation gates (auto-runs READ_ONLY / MUTATING_LOW; pauses on SENSITIVE_EXTERNAL / FINANCIAL_OR_AUTH)
 * - Cooperative Pause / Take Over / Resume / Abort via [AgentExecutionBus]
 * - Checkpoint resume so mid-task failures continue from the last uncompleted node
 * - Guaranteed ephemeral secret wipe in `finally`
 */
class TaskPlanOrchestrator(
    private val executeTool: suspend (name: String, args: JsonObject) -> ToolOutcome
) {

    suspend fun runPlan(
        initialPlan: TaskPlan,
        context: ExecutionContext,
        preApproveSensitiveExternal: Boolean = false,
        initialBackoffMs: Long = 350L
    ): PlanRunResult {
        context.sensitiveExternalPreApproved = preApproveSensitiveExternal || context.sensitiveExternalPreApproved
        var plan = initialPlan
        AgentExecutionBus.beginRun(plan, context)

        val queue = ArrayDeque(plan.nodes.filter { !context.isNodeCompleted(it.id) })
        val visitedFailures = mutableSetOf<String>()
        var doneCount = context.completedNodeIds().size
        var failedCount = 0

        try {
            while (queue.isNotEmpty()) {
                if (!AgentExecutionBus.awaitIfPaused()) {
                    return PlanRunResult(
                        ok = false,
                        plan = plan,
                        summary = "Task cancelled by user.",
                        completedCount = doneCount,
                        failedCount = failedCount
                    )
                }

                val node = queue.removeFirst()
                if (context.isNodeCompleted(node.id)) continue

                // Skip nodes whose dependencies did not finish cleanly.
                val missingDep = node.dependsOn.firstOrNull { !context.isNodeCompleted(it) }
                if (missingDep != null) {
                    plan = plan.updateNode(node.id, PlanNodeStatus.SKIPPED, "dependency_unmet:$missingDep")
                    AgentExecutionBus.updatePlanSnapshot(plan)
                    continue
                }

                val args = parseArgs(node.argsJson)
                val effectiveDomain = node.domainLock ?: plan.allowedDomain
                val targetUrl = args.get("url")?.takeIf { it.isJsonPrimitive }?.asString
                if (!targetUrl.isNullOrBlank() && !AgentRiskPolicy.isUrlAllowedForRun(
                        targetUrl,
                        effectiveDomain,
                        allowExternalShare = node.kind == PlanNodeKind.SHARE_OR_COMMIT
                    )
                ) {
                    failedCount++
                    plan = plan.updateNode(node.id, PlanNodeStatus.FAILED, "blocked_off_domain")
                    AgentExecutionBus.updatePlanSnapshot(plan)
                    AgentExecutionBus.emit(
                        AgentStepState.FAILED,
                        "Blocked off-domain redirect for ${node.label}",
                        progressPercent = pct(doneCount, plan.nodes.size),
                        speakMilestone = "Stopped because the link left the requested website."
                    )
                    return PlanRunResult(
                        ok = false,
                        plan = plan,
                        summary = "Blocked off-domain navigation outside $effectiveDomain.",
                        completedCount = doneCount,
                        failedCount = failedCount
                    )
                }

                val filenameHint = args.get("filename")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val sensitiveDoc = AgentRiskPolicy.isSensitiveDocument(filenameHint) ||
                    AgentRiskPolicy.isSensitiveDocument(node.label)
                val computedTier = maxOf(node.riskTier, AgentRiskPolicy.classifyTool(node.toolName, args))
                val alreadyApproved = args.get("user_confirmed")?.takeIf { it.isJsonPrimitive }?.asBoolean == true ||
                    AgentExecutionBus.consumeConfirmationApproval()

                if (node.kind == PlanNodeKind.CONFIRM_GATE ||
                    AgentRiskPolicy.requiresConfirmation(computedTier, context, alreadyApproved, sensitiveDoc)
                ) {
                    val prompt = AgentRiskPolicy.confirmationPromptFor(node.toolName, node.label, sensitiveDoc)
                    plan = plan.updateNode(node.id, PlanNodeStatus.PAUSED, "awaiting_confirmation")
                    AgentExecutionBus.updatePlanSnapshot(plan)
                    AgentExecutionBus.emit(
                        AgentStepState.PAUSED_FOR_CONFIRMATION,
                        node.label,
                        progressPercent = pct(doneCount, plan.nodes.size),
                        pauseReason = "confirmation_required",
                        confirmationPrompt = prompt,
                        speakMilestone = prompt
                    )
                    return PlanRunResult(
                        ok = false,
                        plan = plan,
                        summary = prompt,
                        pausedForConfirmation = true,
                        confirmationPrompt = prompt,
                        completedCount = doneCount,
                        failedCount = failedCount
                    )
                }

                // Mark active state for UI / floating pill / voice feedback.
                val liveStepState = mapNodeToStepState(node)
                plan = plan.updateNode(node.id, PlanNodeStatus.RUNNING)
                AgentExecutionBus.updatePlanSnapshot(plan)
                AgentExecutionBus.emit(
                    liveStepState,
                    node.label,
                    progressPercent = pct(doneCount, plan.nodes.size),
                    speakMilestone = if (node.kind == PlanNodeKind.WAIT_EVENT) "Waiting for ${node.label}" else null
                )

                var succeeded = false
                var lastErr = "step_failed"
                val maxAttempts = (node.maxRetries.coerceIn(0, 4)) + 1

                for (attempt in 0 until maxAttempts) {
                    if (!AgentExecutionBus.awaitIfPaused()) {
                        return PlanRunResult(
                            ok = false,
                            plan = plan,
                            summary = "Task cancelled by user.",
                            completedCount = doneCount,
                            failedCount = failedCount
                        )
                    }
                    val execArgs = args.deepCopy().apply {
                        if (alreadyApproved || context.sensitiveExternalPreApproved) {
                            addProperty("user_confirmed", true)
                        }
                    }
                    val outcome = withTimeoutOrNull(node.timeoutMs.coerceIn(2_000L, 120_000L)) {
                        runCatching { executeTool(node.toolName, execArgs) }.getOrNull()
                    }
                    if (outcome != null && outcome.response.get("ok")?.asBoolean != false) {
                        succeeded = true
                        outcome.response.get("uri")?.takeIf { it.isJsonPrimitive }?.asString?.let {
                            context.addDownloadedUri(it)
                        }
                        outcome.response.get("extracted_id")?.takeIf { it.isJsonPrimitive }?.asString?.let {
                            context.putExtractedId(node.id, it)
                        }
                        outcome.response.get("result")?.takeIf { it.isJsonPrimitive }?.asString?.let {
                            context.putVar(node.id, it)
                        }
                        break
                    }

                    val respErr = outcome?.response?.get("error")?.takeIf { it.isJsonPrimitive }?.asString
                    val respMsg = outcome?.response?.get("message")?.takeIf { it.isJsonPrimitive }?.asString
                    lastErr = respErr ?: if (outcome == null) "timeout" else "step_failed"

                    // Hand control to the user immediately on CAPTCHA, DigiLocker, biometric, or confirmation gates.
                    if (lastErr == "confirmation_required") {
                        val prompt = respMsg ?: AgentRiskPolicy.confirmationPromptFor(node.toolName, node.label, sensitiveDoc)
                        plan = plan.updateNode(node.id, PlanNodeStatus.PAUSED, "confirmation_required")
                        AgentExecutionBus.updatePlanSnapshot(plan)
                        AgentExecutionBus.emit(
                            AgentStepState.PAUSED_FOR_CONFIRMATION,
                            node.label,
                            progressPercent = pct(doneCount, plan.nodes.size),
                            pauseReason = "confirmation_required",
                            confirmationPrompt = prompt,
                            speakMilestone = prompt
                        )
                        return PlanRunResult(
                            ok = false,
                            plan = plan,
                            summary = prompt,
                            pausedForConfirmation = true,
                            confirmationPrompt = prompt,
                            completedCount = doneCount,
                            failedCount = failedCount
                        )
                    }
                    if (lastErr == "user_step_required" || lastErr == "permission_required") {
                        val prompt = respMsg ?: "Please complete this verification step, then tap Resume."
                        plan = plan.updateNode(node.id, PlanNodeStatus.PAUSED, lastErr)
                        AgentExecutionBus.updatePlanSnapshot(plan)
                        AgentExecutionBus.emit(
                            AgentStepState.PAUSED_TAKEOVER,
                            prompt,
                            progressPercent = pct(doneCount, plan.nodes.size),
                            pauseReason = lastErr,
                            awaitingTakeover = true,
                            speakMilestone = prompt
                        )
                        return PlanRunResult(
                            ok = false,
                            plan = plan,
                            summary = prompt,
                            pausedForTakeover = true,
                            completedCount = doneCount,
                            failedCount = failedCount
                        )
                    }

                    // Never retry non-idempotent/destructive external actions blindly.
                    if (computedTier != RiskTier.READ_ONLY && computedTier != RiskTier.MUTATING_LOW) break
                    if (attempt < maxAttempts - 1) {
                        val delayMs = (initialBackoffMs * 2.0.pow(attempt.toDouble())).toLong().coerceAtMost(5_000L)
                        delay(delayMs)
                    }
                }

                if (succeeded) {
                    doneCount++
                    context.markNodeCompleted(node.id)
                    plan = plan.updateNode(node.id, PlanNodeStatus.DONE, "ok")
                    AgentExecutionBus.updatePlanSnapshot(plan)
                    AgentExecutionBus.emit(
                        liveStepState,
                        "Done: ${node.label}",
                        progressPercent = pct(doneCount, plan.nodes.size)
                    )
                } else {
                    // Check conditional branch before failing the run.
                    val branchId = node.onFailureBranchId
                    if (!branchId.isNullOrBlank() && visitedFailures.add(node.id)) {
                        val branchNode = plan.nodes.firstOrNull { it.id == branchId }
                        if (branchNode != null) {
                            plan = plan.updateNode(node.id, PlanNodeStatus.SKIPPED, "branched:$branchId")
                            AgentExecutionBus.updatePlanSnapshot(plan)
                            queue.addFirst(branchNode)
                            continue
                        }
                    }
                    failedCount++
                    plan = plan.updateNode(node.id, PlanNodeStatus.FAILED, lastErr)
                    AgentExecutionBus.updatePlanSnapshot(plan)
                    AgentExecutionBus.emit(
                        AgentStepState.FAILED,
                        "Failed: ${node.label} ($lastErr)",
                        progressPercent = pct(doneCount, plan.nodes.size),
                        speakMilestone = "Step failed: ${node.label}."
                    )
                    return PlanRunResult(
                        ok = false,
                        plan = plan,
                        summary = "Stopped at \"${node.label}\" ($lastErr).",
                        completedCount = doneCount,
                        failedCount = failedCount
                    )
                }
            }

            val finalSummary = "Completed all $doneCount step(s) for \"${plan.goal}\"."
            AgentExecutionBus.emit(
                AgentStepState.DONE,
                finalSummary,
                progressPercent = 100,
                speakMilestone = "Task complete."
            )
            return PlanRunResult(
                ok = true,
                plan = plan,
                summary = finalSummary,
                completedCount = doneCount,
                failedCount = failedCount
            )
        } finally {
            context.clearSecrets()
            ScopedOtpBridge.closeWindow()
            val paused = AgentExecutionBus.state.value.isPaused
            if (!paused) AgentExecutionBus.endRun(clearContext = true)
        }
    }

    private fun mapNodeToStepState(node: TaskPlanNode): AgentStepState = when (node.kind) {
        PlanNodeKind.APP_LAUNCH -> AgentStepState.OPENING_BROWSER
        PlanNodeKind.UI_INTERACT -> AgentStepState.FILLING_FORM
        PlanNodeKind.WAIT_EVENT ->
            if (node.toolName.contains("otp", true)) AgentStepState.WAITING_OTP else AgentStepState.FILLING_FORM
        PlanNodeKind.TRANSFORM_FILE -> AgentStepState.DOWNLOADING_FILE
        PlanNodeKind.SHARE_OR_COMMIT ->
            if (node.toolName.contains("whatsapp", true)) AgentStepState.SENDING_WHATSAPP else AgentStepState.PAUSED_FOR_CONFIRMATION
        PlanNodeKind.CONFIRM_GATE -> AgentStepState.PAUSED_FOR_CONFIRMATION
        PlanNodeKind.EXTRACT_DATA -> AgentStepState.FILLING_FORM
    }

    private fun pct(done: Int, total: Int): Int =
        if (total <= 0) 0 else ((done.toFloat() / total) * 100f).toInt().coerceIn(0, 100)

    private fun parseArgs(raw: String): JsonObject = runCatching {
        JsonParser.parseString(raw.ifBlank { "{}" }).asJsonObject
    }.getOrElse { JsonObject() }

    companion object {
        /** Formats JSON/CSV/key-value/lines cleanly for Data & Files tool capability. */
        fun parseOrFormatData(raw: String, mode: String = "summary"): JsonObject {
            val clean = raw.trim()
            if (clean.isEmpty()) {
                return JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "empty_data")
                }
            }
            return when (mode.lowercase().trim()) {
                "pretty_json" -> runCatching {
                    val el = JsonParser.parseString(clean)
                    val pretty = GsonBuilder().setPrettyPrinting().create().toJson(el)
                    JsonObject().apply {
                        addProperty("ok", true)
                        addProperty("mode", "pretty_json")
                        addProperty("result", pretty.take(4_000))
                    }
                }.getOrElse {
                    JsonObject().apply {
                        addProperty("ok", false)
                        addProperty("error", "invalid_json")
                    }
                }
                "extract_lines" -> {
                    val lines = clean.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(80)
                    JsonObject().apply {
                        addProperty("ok", true)
                        addProperty("mode", "extract_lines")
                        addProperty("count", lines.size)
                        add("lines", JsonArray().apply { lines.forEach(::add) })
                    }
                }
                else -> {
                    val words = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }.size
                    val lines = clean.lines().size
                    JsonObject().apply {
                        addProperty("ok", true)
                        addProperty("mode", "summary")
                        addProperty("chars", clean.length)
                        addProperty("words", words)
                        addProperty("lines", lines)
                        addProperty("preview", clean.take(400))
                    }
                }
            }
        }

        /** Writes an exported file into app-private Downloads/jarvis_exports and returns a FileProvider URI. */
        fun createOrExportFile(
            context: Context,
            filename: String,
            content: String
        ): JsonObject {
            val safeName = filename.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .take(80)
                .ifBlank { "jarvis_export_${System.currentTimeMillis()}.txt" }
            if (safeName.endsWith(".apk", true) || safeName.endsWith(".sh", true) || safeName.endsWith(".exe", true)) {
                return JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "blocked_executable_extension")
                }
            }
            return runCatching {
                val baseDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "jarvis_exports")
                baseDir.mkdirs()
                val outFile = File(baseDir, safeName)
                outFile.writeText(content)
                val uri = DownloadWhatsAppBridge.resolveFileProviderUri(context, outFile)
                JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("filename", safeName)
                    addProperty("size_bytes", outFile.length())
                    addProperty("path", outFile.absolutePath)
                    if (uri != null) addProperty("uri", uri.toString())
                }
            }.getOrElse { err ->
                JsonObject().apply {
                    addProperty("ok", false)
                    addProperty("error", "export_failed")
                    addProperty("message", err.message ?: "Could not write file.")
                }
            }
        }
    }
}
