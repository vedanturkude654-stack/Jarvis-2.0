package com.jarvis.assistant.agent

import androidx.compose.runtime.Immutable
import com.jarvis.assistant.service.JarvisRuntimeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/** High-level live execution states streamed over StateFlow to Compose UI, bubble, and voice. */
enum class AgentStepState(val label: String) {
    IDLE("idle"),
    OPENING_BROWSER("opening_browser"),
    FILLING_FORM("filling_form"),
    WAITING_OTP("waiting_otp"),
    DOWNLOADING_FILE("downloading_file"),
    SENDING_WHATSAPP("sending_whatsapp"),
    PAUSED_FOR_CONFIRMATION("paused_for_confirmation"),
    PAUSED_TAKEOVER("paused_takeover"),
    DONE("done"),
    FAILED("failed"),
    CANCELLED("cancelled")
}

/** DAG step types supported by [TaskPlanOrchestrator]. */
enum class PlanNodeKind {
    APP_LAUNCH,
    UI_INTERACT,
    EXTRACT_DATA,
    TRANSFORM_FILE,
    WAIT_EVENT,
    CONFIRM_GATE,
    SHARE_OR_COMMIT
}

/** Risk classification for every tool call and plan step. */
enum class RiskTier(val requiresConfirmationByDefault: Boolean) {
    READ_ONLY(false),
    MUTATING_LOW(false),
    SENSITIVE_EXTERNAL(true),
    FINANCIAL_OR_AUTH(true)
}

enum class PlanNodeStatus {
    PENDING,
    RUNNING,
    PAUSED,
    DONE,
    FAILED,
    SKIPPED
}

/** One node in an executable [TaskPlan] DAG / state machine. */
data class TaskPlanNode(
    val id: String,
    val kind: PlanNodeKind,
    val label: String,
    val toolName: String,
    val argsJson: String = "{}",
    val riskTier: RiskTier = RiskTier.READ_ONLY,
    val domainLock: String? = null,
    val dependsOn: List<String> = emptyList(),
    val timeoutMs: Long = 20_000L,
    val maxRetries: Int = 2,
    val onFailureBranchId: String? = null,
    val status: PlanNodeStatus = PlanNodeStatus.PENDING,
    val detail: String? = null
)

/** Explicit decomposed goal plan with checkpoint resume support. */
data class TaskPlan(
    val runId: String = UUID.randomUUID().toString(),
    val goal: String,
    val allowedDomain: String? = null,
    val nodes: List<TaskPlanNode>,
    val createdAtMs: Long = System.currentTimeMillis(),
    val checkpointIndex: Int = 0,
    val pausedReason: String? = null
) {
    fun completedNodeIds(): Set<String> =
        nodes.filter { it.status == PlanNodeStatus.DONE || it.status == PlanNodeStatus.SKIPPED }
            .map { it.id }
            .toSet()

    fun updateNode(
        nodeId: String,
        status: PlanNodeStatus,
        detail: String? = null
    ): TaskPlan = copy(
        nodes = nodes.map { node ->
            if (node.id == nodeId) node.copy(status = status, detail = detail ?: node.detail) else node
        }
    )
}

/**
 * Per-run isolated state container for variables, extracted IDs, downloaded URIs, intermediate notes,
 * and a wipe-on-read ephemeral secret slot for active OTP verification windows.
 * Never logs or persists raw secrets.
 */
class ExecutionContext(
    val runId: String,
    val goal: String,
    val allowedDomain: String? = null
) {
    private val variables = ConcurrentHashMap<String, String>()
    private val extractedIds = ConcurrentHashMap<String, String>()
    private val downloadedUris = CopyOnWriteArrayList<String>()
    private val notes = CopyOnWriteArrayList<String>()
    private val completedNodes = ConcurrentHashMap.newKeySet<String>()
    private val ephemeralSecret = AtomicReference<CharArray?>(null)

    @Volatile var sensitiveExternalPreApproved: Boolean = false

    fun putVar(key: String, value: String) {
        if (key.isNotBlank() && value.isNotBlank()) variables[key.trim()] = value.take(2_000)
    }

    fun getVar(key: String): String? = variables[key.trim()]

    fun allVars(): Map<String, String> = variables.toMap()

    fun putExtractedId(label: String, value: String) {
        if (label.isNotBlank() && value.isNotBlank()) extractedIds[label.trim()] = value.take(128)
    }

    fun getExtractedId(label: String): String? = extractedIds[label.trim()]

    fun addDownloadedUri(uriString: String) {
        val clean = uriString.trim()
        if (clean.isNotEmpty() && !downloadedUris.contains(clean)) downloadedUris.add(clean)
    }

    fun getDownloadedUris(): List<String> = downloadedUris.toList()

    fun latestDownloadedUri(): String? = downloadedUris.lastOrNull()

    fun addNote(note: String) {
        val clean = note.trim().take(240)
        if (clean.isNotEmpty()) notes.add(clean)
    }

    fun getNotes(): List<String> = notes.toList()

    fun markNodeCompleted(nodeId: String) {
        completedNodes.add(nodeId)
    }

    fun isNodeCompleted(nodeId: String): Boolean = completedNodes.contains(nodeId)

    fun completedNodeIds(): Set<String> = completedNodes.toSet()

    /** Stores an ephemeral secret strictly in memory (overwrites any previous buffer). */
    fun setEphemeralSecret(secret: String) {
        val previous = ephemeralSecret.getAndSet(secret.toCharArray())
        previous?.fill('\u0000')
    }

    /** Returns the ephemeral secret once and immediately wipes it from memory. */
    fun consumeEphemeralSecret(): String? {
        val chars = ephemeralSecret.getAndSet(null) ?: return null
        return try {
            String(chars)
        } finally {
            chars.fill('\u0000')
        }
    }

    fun hasEphemeralSecret(): Boolean = ephemeralSecret.get() != null

    /** Immediately zeros any buffered secret without returning it. */
    fun clearSecrets() {
        ephemeralSecret.getAndSet(null)?.fill('\u0000')
    }

    /** Non-sensitive summary snapshot suitable for checkpoint display or task history. */
    fun toRedactedArchive(): Map<String, Any> = mapOf(
        "runId" to runId,
        "goal" to goal.take(120),
        "allowedDomain" to (allowedDomain ?: ""),
        "completedNodes" to completedNodes.toList(),
        "downloadedCount" to downloadedUris.size,
        "noteCount" to notes.size
    )

    /** Clears all per-run data and zeros secrets on completion or cancellation. */
    fun clear() {
        clearSecrets()
        variables.clear()
        extractedIds.clear()
        downloadedUris.clear()
        notes.clear()
        completedNodes.clear()
        sensitiveExternalPreApproved = false
    }
}

/** Immutable UI/overlay snapshot published by [AgentExecutionBus]. */
@Immutable
data class AgentExecutionState(
    val runId: String? = null,
    val goal: String = "",
    val stepState: AgentStepState = AgentStepState.IDLE,
    val currentNodeLabel: String = "",
    val activeDomain: String? = null,
    val progressPercent: Int = 0,
    val pauseReason: String? = null,
    val confirmationPrompt: String? = null,
    val awaitingTakeover: Boolean = false,
    val isPaused: Boolean = false,
    val updatedAtMs: Long = 0L
) {
    val isActive: Boolean
        get() = stepState != AgentStepState.IDLE &&
            stepState != AgentStepState.DONE &&
            stepState != AgentStepState.FAILED &&
            stepState != AgentStepState.CANCELLED
}

/**
 * Shared control plane for autonomous task execution:
 * - Streams live [AgentStepState] updates to Compose UI & [com.jarvis.assistant.vision.FloatingJarvisOverlay].
 * - Mirrors milestones into [JarvisRuntimeState] for orb animation & throttled spoken updates.
 * - Coordinates Pause / Take Over / Resume / Abort safely across coroutines without touching AudioTrack.
 */
object AgentExecutionBus {
    private val _state = MutableStateFlow(AgentExecutionState())
    val state: StateFlow<AgentExecutionState> = _state.asStateFlow()

    @Volatile private var pauseRequested = false
    @Volatile private var takeoverRequested = false
    @Volatile private var abortRequested = false
    @Volatile private var confirmationApproved = false
    @Volatile private var activePlanRef: TaskPlan? = null
    @Volatile private var activeContextRef: ExecutionContext? = null

    fun currentPlan(): TaskPlan? = activePlanRef
    fun currentContext(): ExecutionContext? = activeContextRef

    fun beginRun(plan: TaskPlan, context: ExecutionContext) {
        pauseRequested = false
        takeoverRequested = false
        abortRequested = false
        confirmationApproved = false
        activePlanRef = plan
        activeContextRef = context
        _state.value = AgentExecutionState(
            runId = plan.runId,
            goal = plan.goal,
            stepState = AgentStepState.OPENING_BROWSER,
            currentNodeLabel = plan.nodes.firstOrNull()?.label.orEmpty(),
            activeDomain = plan.allowedDomain,
            progressPercent = 0,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun updatePlanSnapshot(plan: TaskPlan) {
        activePlanRef = plan
    }

    fun emit(
        stepState: AgentStepState,
        label: String,
        progressPercent: Int = _state.value.progressPercent,
        pauseReason: String? = null,
        confirmationPrompt: String? = null,
        awaitingTakeover: Boolean = stepState == AgentStepState.PAUSED_TAKEOVER,
        speakMilestone: String? = null
    ) {
        val now = System.currentTimeMillis()
        _state.update { cur ->
            cur.copy(
                stepState = stepState,
                currentNodeLabel = label.take(100),
                progressPercent = progressPercent.coerceIn(0, 100),
                pauseReason = pauseReason,
                confirmationPrompt = confirmationPrompt,
                awaitingTakeover = awaitingTakeover,
                isPaused = stepState == AgentStepState.PAUSED_TAKEOVER ||
                    stepState == AgentStepState.PAUSED_FOR_CONFIRMATION ||
                    pauseRequested,
                updatedAtMs = now
            )
        }
        when (stepState) {
            AgentStepState.PAUSED_FOR_CONFIRMATION ->
                JarvisRuntimeState.setWaitingConfirm(confirmationPrompt ?: label)
            AgentStepState.PAUSED_TAKEOVER ->
                JarvisRuntimeState.setPaused(pauseReason ?: "manual_step", label)
            AgentStepState.DONE ->
                JarvisRuntimeState.setDone(label, speakText = speakMilestone)
            AgentStepState.FAILED ->
                JarvisRuntimeState.setError(label, speakText = speakMilestone)
            AgentStepState.CANCELLED ->
                JarvisRuntimeState.setCancelled(label, speakText = speakMilestone)
            AgentStepState.IDLE -> Unit
            else ->
                JarvisRuntimeState.setExecuting(stepState.label, label, speakText = speakMilestone)
        }
    }

    fun requestPause(reason: String = "user_paused") {
        pauseRequested = true
        emit(
            stepState = AgentStepState.PAUSED_TAKEOVER,
            label = "Paused — tap Resume when ready",
            pauseReason = reason,
            awaitingTakeover = false,
            speakMilestone = "Task paused."
        )
    }

    fun requestTakeover(reason: String = "manual_takeover") {
        pauseRequested = true
        takeoverRequested = true
        emit(
            stepState = AgentStepState.PAUSED_TAKEOVER,
            label = "You have control — tap Resume when done",
            pauseReason = reason,
            awaitingTakeover = true,
            speakMilestone = "You have control. Tap resume when ready."
        )
    }

    fun requestResume(approvePendingConfirmation: Boolean = false) {
        if (approvePendingConfirmation) {
            confirmationApproved = true
        }
        pauseRequested = false
        takeoverRequested = false
        _state.update {
            it.copy(
                isPaused = false,
                awaitingTakeover = false,
                pauseReason = null,
                confirmationPrompt = null,
                updatedAtMs = System.currentTimeMillis()
            )
        }
        JarvisRuntimeState.setThinking("resuming task...", speakText = "Resuming task.")
    }

    fun requestAbort() {
        abortRequested = true
        pauseRequested = false
        takeoverRequested = false
        confirmationApproved = false
        ScopedOtpBridge.closeWindow()
        activeContextRef?.clearSecrets()
        emit(
            stepState = AgentStepState.CANCELLED,
            label = "Task aborted",
            speakMilestone = "Task stopped."
        )
    }

    fun isAbortRequested(): Boolean = abortRequested
    fun isPauseRequested(): Boolean = pauseRequested
    fun isTakeoverRequested(): Boolean = takeoverRequested

    fun consumeConfirmationApproval(): Boolean {
        val approved = confirmationApproved
        confirmationApproved = false
        return approved
    }

    /** Cooperatively waits while paused/takeover is active. Returns false if aborted. */
    suspend fun awaitIfPaused(pollMs: Long = 200L): Boolean {
        while (pauseRequested && !abortRequested) {
            delay(pollMs)
        }
        return !abortRequested
    }

    fun endRun(clearContext: Boolean = true) {
        if (clearContext) {
            activeContextRef?.clear()
            activeContextRef = null
            activePlanRef = null
        }
        pauseRequested = false
        takeoverRequested = false
        confirmationApproved = false
    }

    fun resetForTest() {
        abortRequested = false
        pauseRequested = false
        takeoverRequested = false
        confirmationApproved = false
        activePlanRef = null
        activeContextRef?.clear()
        activeContextRef = null
        _state.value = AgentExecutionState()
    }
}
