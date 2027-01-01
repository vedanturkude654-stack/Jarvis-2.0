package com.jarvis.assistant.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.planner.StepState
import com.jarvis.assistant.planner.TaskProgress
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalCrystalGlass
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.crystalGlassCard
import com.jarvis.assistant.ui.theme.jellyPress

/** Compact scrollable live step-by-step progress card shown during routines or batch commands. */
@Composable
fun TaskProgressCard(
    progress: TaskProgress,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val glassBlur = LocalCrystalGlass.current.clarityBlurDp.dp
    val animatedFraction by animateFloatAsState(
        targetValue = progress.fraction,
        animationSpec = tween(durationMillis = 280),
        label = "task_progress_fill"
    )

    LaunchedEffect(progress.isRunning, progress.cancelled, progress.steps.count { it.state == StepState.FAILED }) {
        if (!progress.isRunning) {
            when {
                progress.cancelled -> haptics.tap()
                progress.steps.any { it.state == StepState.FAILED } -> haptics.error()
                else -> haptics.success()
            }
        }
    }

    Box(modifier = modifier.fillMaxWidth().testTag("task_progress_card")) {
        Box(modifier = Modifier.matchParentSize().crystalGlassCard(cornerRadius = 18.dp, blurDp = glassBlur))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = progress.goal.lowercase(),
                        style = JarvisStatusStyle,
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val statusLabel = when {
                        progress.cancelled -> "cancelled"
                        progress.isRunning -> "step ${(progress.completedCount + 1).coerceAtMost(progress.steps.size)} of ${progress.steps.size}"
                        else -> progress.summary ?: "done"
                    }
                    Text(
                        text = statusLabel,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Light,
                        fontSize = 12.sp,
                        color = palette.secondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .testTag(if (progress.isRunning) "cancel_task_button" else "dismiss_task_button")
                        .jellyPress {
                            if (progress.isRunning) {
                                haptics.confirm()
                                onCancel()
                            } else {
                                haptics.tap()
                                onDismiss()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (progress.isRunning) "stop / थांब" else "done",
                        style = JarvisStatusStyle,
                        color = if (progress.isRunning) palette.foreground else palette.secondary
                    )
                }
            }

        val agentState by com.jarvis.assistant.agent.AgentExecutionBus.state.collectAsStateWithLifecycle()
        if (agentState.isActive || agentState.isPaused) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = agentState.stepState.label.uppercase(),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    letterSpacing = 1.sp,
                    color = palette.foreground,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (agentState.isPaused) "resume" else "pause",
                    style = JarvisStatusStyle,
                    color = palette.foreground,
                    modifier = Modifier
                        .testTag("agent_pause_resume_button")
                        .jellyPress {
                            haptics.tap()
                            if (agentState.isPaused) {
                                com.jarvis.assistant.agent.AgentExecutionBus.requestResume(
                                    approvePendingConfirmation = agentState.stepState == com.jarvis.assistant.agent.AgentStepState.PAUSED_FOR_CONFIRMATION
                                )
                            } else {
                                com.jarvis.assistant.agent.AgentExecutionBus.requestPause()
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                Text(
                    text = "take over",
                    style = JarvisStatusStyle,
                    color = palette.secondary,
                    modifier = Modifier
                        .testTag("agent_takeover_button")
                        .jellyPress {
                            haptics.tap()
                            com.jarvis.assistant.agent.AgentExecutionBus.requestTakeover()
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(palette.hairline)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction.coerceAtLeast(if (progress.isRunning) 0.06f else 0f))
                    .height(2.dp)
                    .background(palette.foreground)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 156.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            progress.steps.forEach { step ->
                val marker = when (step.state) {
                    StepState.DONE -> "✓"
                    StepState.RUNNING -> "›"
                    StepState.FAILED -> "✕"
                    StepState.SKIPPED -> "–"
                    StepState.PENDING -> "·"
                }
                val color = when (step.state) {
                    StepState.RUNNING -> palette.foreground
                    StepState.DONE -> palette.foreground.copy(alpha = 0.8f)
                    StepState.FAILED -> palette.foreground
                    StepState.SKIPPED, StepState.PENDING -> palette.secondary
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = marker,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = color
                    )
                    Text(
                        text = step.label,
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = if (step.state == StepState.RUNNING) FontWeight.Normal else FontWeight.Light,
                        fontSize = 12.sp,
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!step.detail.isNullOrBlank() && step.state != StepState.PENDING) {
                        Text(
                            text = step.detail.lowercase().take(20),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = palette.secondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
}
