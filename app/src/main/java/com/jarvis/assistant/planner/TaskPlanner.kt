package com.jarvis.assistant.planner

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks current task step budget, stale snapshot verification, repeated failure detection,
 * and live UI-observable multi-step execution progress for routines, batches, and screen loops.
 */
class TaskPlanner {
    private val snapshotCounter = AtomicLong(1L)
    private val cancelled = AtomicBoolean(false)
    private val failCounts = mutableMapOf<String, Int>()
    private var consecutiveFailures: Int = 0

    private val _progress = MutableStateFlow<TaskProgress?>(null)
    val progress: StateFlow<TaskProgress?> = _progress.asStateFlow()

    @Volatile var latestSnapshot: ScreenSnapshot? = null
        private set
    @Volatile var stepCount: Int = 0
        private set
    @Volatile var lastTaskSummary: String? = null
        private set

    fun nextSnapshotId(): Long = snapshotCounter.incrementAndGet()

    @Synchronized
    fun recordSnapshot(snapshot: ScreenSnapshot) {
        latestSnapshot = snapshot
    }

    @Synchronized
    fun reset() {
        cancelled.set(false)
        stepCount = 0
        consecutiveFailures = 0
        failCounts.clear()
        lastTaskSummary = null
        _progress.value = null
    }

    @Synchronized
    fun beginPlan(goal: String, stepLabels: List<String>) {
        cancelled.set(false)
        val steps = stepLabels.mapIndexed { idx, label ->
            TaskStepProgress(index = idx, label = label.trim().ifEmpty { "Step ${idx + 1}" })
        }
        _progress.value = TaskProgress(
            goal = goal.trim().ifEmpty { "task" },
            steps = steps,
            isRunning = true
        )
    }

    @Synchronized
    fun replaceProgress(progress: TaskProgress) {
        _progress.value = progress
    }

    @Synchronized
    fun updateStep(index: Int, state: StepState, detail: String? = null) {
        val current = _progress.value ?: return
        if (index !in current.steps.indices) return
        val updated = current.steps.mapIndexed { idx, step ->
            if (idx == index) step.copy(state = state, detail = detail) else step
        }
        _progress.value = current.copy(steps = updated)
    }

    @Synchronized
    fun finishPlan(summary: String, cancelledFlag: Boolean = false) {
        lastTaskSummary = summary
        val current = _progress.value
        if (current != null) {
            _progress.value = current.copy(
                isRunning = false,
                summary = summary,
                cancelled = cancelledFlag
            )
        }
    }

    @Synchronized
    fun clearProgress() {
        _progress.value = null
    }

    @Synchronized
    fun cancel() {
        cancelled.set(true)
        val current = _progress.value
        if (current != null && current.isRunning) {
            val updatedSteps = current.steps.map { step ->
                if (step.state == StepState.PENDING || step.state == StepState.RUNNING) {
                    step.copy(state = StepState.SKIPPED, detail = "cancelled")
                } else {
                    step
                }
            }
            _progress.value = current.copy(
                steps = updatedSteps,
                isRunning = false,
                summary = "cancelled",
                cancelled = true
            )
        }
    }

    fun isCancelled(): Boolean = cancelled.get()

    @Synchronized
    fun nextStepOrLimitError(): String? {
        if (cancelled.get()) return "task_cancelled"
        if (stepCount >= MAX_STEPS) return "step_limit_reached"
        stepCount++
        return null
    }

    @Synchronized
    fun validateElement(elementId: Int, expectedLabel: String): Result<ScreenElement> {
        val snap = latestSnapshot ?: return Result.failure(IllegalStateException("stale_screen"))
        val elem = snap.elements.firstOrNull { it.id == elementId }
            ?: return Result.failure(IllegalStateException("stale_screen"))
        if (!labelsMatch(elem.label, expectedLabel)) {
            return Result.failure(IllegalStateException("label_mismatch"))
        }
        return Result.success(elem)
    }

    @Synchronized
    fun recordFailure(actionKey: String): Boolean {
        val count = (failCounts[actionKey] ?: 0) + 1
        failCounts[actionKey] = count
        return count >= MAX_IDENTICAL_FAILURES
    }

    @Synchronized
    fun clearFailure(actionKey: String) {
        failCounts.remove(actionKey)
    }

    @Synchronized
    fun recordConsecutiveFailure(): Boolean {
        consecutiveFailures++
        return consecutiveFailures >= MAX_CONSECUTIVE_FAILURES
    }

    @Synchronized
    fun resetConsecutiveFailures() {
        consecutiveFailures = 0
    }

    @Synchronized
    fun markDone(summary: String) {
        lastTaskSummary = summary
        val current = _progress.value
        if (current != null && current.isRunning) {
            finishPlan(summary)
        }
    }

    @Synchronized
    fun findElementByText(query: String): ScreenElement? {
        val snap = latestSnapshot ?: return null
        val q = query.trim().lowercase().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return null
        val normalized = snap.elements.map { it to it.label.trim().lowercase().replace(Regex("\\s+"), " ") }
        return normalized.firstOrNull { (el, lbl) -> lbl == q && el.enabled }?.first
            ?: normalized.firstOrNull { (el, lbl) -> lbl.startsWith(q) && el.enabled }?.first
            ?: normalized.firstOrNull { (el, lbl) -> lbl.contains(q) && el.enabled }?.first
            ?: normalized.firstOrNull { (_, lbl) -> lbl == q }?.first
            ?: normalized.firstOrNull { (_, lbl) -> lbl.contains(q) }?.first
    }

    private fun labelsMatch(actual: String, expected: String): Boolean {
        val a = actual.trim().lowercase().replace(Regex("\\s+"), " ")
        val b = expected.trim().lowercase().replace(Regex("\\s+"), " ")
        return a == b || a.contains(b) || b.contains(a)
    }

    companion object {
        const val MAX_STEPS = 40
        const val MAX_IDENTICAL_FAILURES = 2
        const val MAX_CONSECUTIVE_FAILURES = 2
    }
}
