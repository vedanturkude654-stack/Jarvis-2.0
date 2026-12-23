package com.jarvis.assistant.planner

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Tracks current task step budget, stale snapshot verification, and repeated failure detection. */
class TaskPlanner {
    private val snapshotCounter = AtomicLong(1L)
    private val cancelled = AtomicBoolean(false)
    private val failCounts = mutableMapOf<String, Int>()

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
        failCounts.clear()
        lastTaskSummary = null
    }

    fun cancel() {
        cancelled.set(true)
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
        return count > MAX_IDENTICAL_FAILURES
    }

    @Synchronized
    fun clearFailure(actionKey: String) {
        failCounts.remove(actionKey)
    }

    @Synchronized
    fun markDone(summary: String) {
        lastTaskSummary = summary
    }

    private fun labelsMatch(actual: String, expected: String): Boolean {
        val a = actual.trim().lowercase().replace(Regex("\\s+"), " ")
        val b = expected.trim().lowercase().replace(Regex("\\s+"), " ")
        return a == b || a.contains(b) || b.contains(a)
    }

    companion object {
        const val MAX_STEPS = 25
        const val MAX_IDENTICAL_FAILURES = 2
    }
}
