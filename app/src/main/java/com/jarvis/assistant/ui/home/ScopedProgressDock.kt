package com.jarvis.assistant.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jarvis.assistant.scoped.ProgressEvent
import com.jarvis.assistant.scoped.ScopedAgentEngine
import com.jarvis.assistant.scoped.ScopedStage
import com.jarvis.assistant.scoped.VerifiedDownloadArtifact
import com.jarvis.assistant.ui.theme.LocalCrystalGlass
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.crystalGlassCard
import com.jarvis.assistant.ui.theme.jellyPress

/**
 * Compact glassmorphic progress pill/card docked cleanly near the orb for domain-locked
 * web research, verified software downloads, and media lookup tasks.
 */
@Composable
fun ScopedProgressDock(
    event: ProgressEvent?,
    onCancel: (String) -> Unit,
    onConfirmArtifact: (VerifiedDownloadArtifact) -> Unit,
    onOpenVerifiedLink: (String) -> Unit,
    onDismiss: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showConfirmSheet by remember(event?.taskId, event?.pendingConfirm?.sha256Hex) {
        mutableStateOf(false)
    }

    AnimatedVisibility(
        visible = event != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        event?.let { ev ->
            val palette = LocalJarvisPalette.current
            val haptics = LocalJarvisHaptics.current
            val glassBlur = LocalCrystalGlass.current.clarityBlurDp.dp
            val accent = when (ev.stage) {
                ScopedStage.LOCKED_DOMAIN, ScopedStage.FETCHING, ScopedStage.PARSING -> Color(0xFF38BDF8)
                ScopedStage.DOWNLOADING, ScopedStage.VERIFYING -> Color(0xFFF59E0B)
                ScopedStage.READY_FOR_CONFIRM -> Color(0xFF34D399)
                ScopedStage.BLOCKED, ScopedStage.FAILED -> Color(0xFFF87171)
                ScopedStage.CANCELLED -> Color(0xFF94A3B8)
            }
            val stageTitle = when (ev.stage) {
                ScopedStage.LOCKED_DOMAIN -> "DOMAIN LOCKED"
                ScopedStage.FETCHING -> "FETCHING"
                ScopedStage.PARSING -> "PARSING"
                ScopedStage.DOWNLOADING -> "DOWNLOADING"
                ScopedStage.VERIFYING -> "VERIFYING"
                ScopedStage.READY_FOR_CONFIRM -> if (ev.pendingConfirm != null) "READY TO CONFIRM" else "VERIFIED"
                ScopedStage.BLOCKED -> ev.blocker.code
                ScopedStage.FAILED -> "FAILED"
                ScopedStage.CANCELLED -> "CANCELLED"
            }
            val pctFraction by animateFloatAsState(
                targetValue = ((ev.progressPercent ?: 0).coerceIn(0, 100)) / 100f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "scoped_progress_fill"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("scoped_progress_dock")
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .crystalGlassCard(cornerRadius = 20.dp, blurDp = glassBlur, topHighlightAlpha = 0.28f)
                        .border(0.75.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(20.dp))
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = stageTitle,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 9.5.sp,
                                    letterSpacing = 0.7.sp,
                                    color = accent,
                                    maxLines = 1
                                )
                                Text(
                                    text = "· ${ev.host}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = palette.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = ev.message,
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Light,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                color = palette.foreground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (ev.progressPercent != null && ev.stage.isActive) {
                            Text(
                                text = "${ev.progressPercent}%",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = palette.secondary,
                                maxLines = 1
                            )
                        }
                    }

                    // Show grounded summary snippet inline for research/media lookups when ready.
                    if (ev.stage == ScopedStage.READY_FOR_CONFIRM &&
                        ev.pendingConfirm == null &&
                        !ev.resultSummary.isNullOrBlank()
                    ) {
                        Text(
                            text = ev.resultSummary,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            color = palette.foreground.copy(alpha = 0.85f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (ev.stage.isActive && ev.progressPercent != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(pctFraction.coerceAtLeast(0.05f))
                                    .height(2.5.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(accent)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (ev.stage.isActive) {
                            ScopedActionPill(
                                label = "Cancel",
                                accent = Color(0xFFF87171),
                                testTag = "scoped_cancel_btn",
                                onClick = {
                                    haptics.confirm()
                                    onCancel(ev.taskId)
                                }
                            )
                        } else {
                            if (ev.stage == ScopedStage.READY_FOR_CONFIRM && ev.pendingConfirm != null) {
                                ScopedActionPill(
                                    label = if (ev.pendingConfirm.isInstallablePackage) "Review & Install" else "Review & Open",
                                    accent = Color(0xFF34D399),
                                    testTag = "scoped_confirm_btn",
                                    onClick = {
                                        haptics.confirm()
                                        showConfirmSheet = true
                                    }
                                )
                            } else if (ev.stage == ScopedStage.READY_FOR_CONFIRM && !ev.deepLinkUrl.isNullOrBlank()) {
                                ScopedActionPill(
                                    label = "Open on ${ev.host.take(16)}",
                                    accent = Color(0xFF34D399),
                                    testTag = "scoped_open_link_btn",
                                    onClick = {
                                        haptics.confirm()
                                        onOpenVerifiedLink(ev.deepLinkUrl)
                                    }
                                )
                            }
                            ScopedActionPill(
                                label = "Dismiss",
                                accent = palette.secondary,
                                testTag = "scoped_dismiss_btn",
                                onClick = {
                                    haptics.tap()
                                    onDismiss(ev.taskId)
                                }
                            )
                        }
                    }
                }
            }

            if (showConfirmSheet && ev.pendingConfirm != null) {
                VerifiedDownloadConfirmDialog(
                    artifact = ev.pendingConfirm,
                    onCancel = {
                        haptics.tap()
                        showConfirmSheet = false
                    },
                    onConfirm = {
                        haptics.confirm()
                        showConfirmSheet = false
                        onConfirmArtifact(ev.pendingConfirm)
                    }
                )
            }
        }
    }
}

@Composable
private fun ScopedActionPill(
    label: String,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val glassBlur = LocalCrystalGlass.current.clarityBlurDp.dp
    Box(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .testTag(testTag)
            .jellyPress(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .crystalGlassCard(cornerRadius = 999.dp, blurDp = glassBlur, topHighlightAlpha = 0.25f)
                .border(0.75.dp, accent.copy(alpha = 0.55f), CircleShape)
        )
        Text(
            text = label,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            color = accent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun VerifiedDownloadConfirmDialog(
    artifact: VerifiedDownloadArtifact,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val clipboard = LocalClipboardManager.current
    val glassBlur = LocalCrystalGlass.current.clarityBlurDp.dp
    var copiedHash by remember(artifact.sha256Hex) { mutableStateOf(false) }

    Dialog(onDismissRequest = onCancel) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("scoped_confirm_sheet")
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color(0xE005060A), RoundedCornerShape(24.dp))
                    .crystalGlassCard(cornerRadius = 24.dp, blurDp = glassBlur, topHighlightAlpha = 0.36f)
                    .border(0.75.dp, Color(0xFF34D399).copy(alpha = 0.45f), RoundedCornerShape(24.dp))
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (artifact.isInstallablePackage) "Confirm Verified Install" else "Confirm Verified File",
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = palette.foreground
                )
                ConfirmDetailRow(label = "FILE", value = artifact.fileName)
                ConfirmDetailRow(label = "HOST", value = artifact.host)
                ConfirmDetailRow(label = "SIZE", value = ScopedAgentEngine.formatBytes(artifact.sizeBytes))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        ConfirmDetailRow(label = "SHA-256", value = artifact.sha256Hex, mono = true)
                    }
                    ScopedActionPill(
                        label = if (copiedHash) "Copied" else "Copy",
                        accent = if (copiedHash) Color(0xFF34D399) else Color(0xFF38BDF8),
                        testTag = "copy_sha256_btn",
                        onClick = {
                            clipboard.setText(AnnotatedString(artifact.sha256Hex))
                            haptics.success()
                            copiedHash = true
                        }
                    )
                }
                Text(
                    text = if (artifact.isInstallablePackage) {
                        "Auto-install is blocked. Tapping Confirm Install hands this verified file to Android's system package installer."
                    } else {
                        "Verified via MediaStore. Tapping Confirm Open launches your default viewer."
                    },
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Light,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = palette.secondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ScopedActionPill(
                        label = "Cancel",
                        accent = palette.secondary,
                        testTag = "confirm_sheet_cancel",
                        onClick = onCancel
                    )
                    ScopedActionPill(
                        label = if (artifact.isInstallablePackage) "Confirm Install" else "Confirm Open",
                        accent = Color(0xFF34D399),
                        testTag = "confirm_sheet_ok",
                        onClick = onConfirm
                    )
                }
            }
        }
    }
}

@Composable
private fun ConfirmDetailRow(
    label: String,
    value: String,
    mono: Boolean = false
) {
    val palette = LocalJarvisPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            letterSpacing = 0.8.sp,
            color = palette.secondary
        )
        Text(
            text = value,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.SansSerif,
            fontSize = if (mono) 10.sp else 13.sp,
            lineHeight = if (mono) 14.sp else 17.sp,
            color = palette.foreground
        )
    }
}
