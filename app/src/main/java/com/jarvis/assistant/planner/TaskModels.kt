package com.jarvis.assistant.planner

enum class StepState {
    PENDING,
    RUNNING,
    DONE,
    FAILED,
    SKIPPED
}

data class TaskStepProgress(
    val index: Int,
    val label: String,
    val state: StepState = StepState.PENDING,
    val detail: String? = null
)

data class TaskProgress(
    val goal: String,
    val steps: List<TaskStepProgress>,
    val isRunning: Boolean,
    val summary: String? = null,
    val cancelled: Boolean = false
) {
    val completedCount: Int
        get() = steps.count { it.state == StepState.DONE }

    val failedCount: Int
        get() = steps.count { it.state == StepState.FAILED }

    val currentStepIndex: Int
        get() = steps.indexOfFirst { it.state == StepState.RUNNING }
            .takeIf { it >= 0 }
            ?: completedCount.coerceAtMost((steps.size - 1).coerceAtLeast(0))

    val fraction: Float
        get() = if (steps.isEmpty()) 0f else (steps.count { it.state == StepState.DONE || it.state == StepState.SKIPPED }.toFloat() / steps.size).coerceIn(0f, 1f)
}
