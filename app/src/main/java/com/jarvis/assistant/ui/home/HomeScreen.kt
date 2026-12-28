package com.jarvis.assistant.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.R
import com.jarvis.assistant.memory.ConversationTurn
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.service.JarvisUiState
import com.jarvis.assistant.service.WakeServiceStatus
import com.jarvis.assistant.ui.components.PersonaArrivalOverlay
import com.jarvis.assistant.ui.components.PersonaOrbCanvas
import com.jarvis.assistant.ui.orb.OrbConfig
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.CrystalGlassBackdrop
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.crystalAuraColorsFor
import com.jarvis.assistant.ui.theme.crystalGlassCard
import com.jarvis.assistant.ui.theme.jellyPress
import com.jarvis.assistant.ui.theme.jellyPressScale
import kotlin.math.sin

/**
 * Finalized Full Transparent Crystal Glass Home Screen (0% frost default):
 * - Deep obsidian (#05060A) backdrop with faint micro-grid + dual-tone radial ambient aura.
 * - Minimal top bar: live status dot badge (left), wordmark (center), Mute + Settings icons (right).
 * - 5 distinct custom animated Canvas persona cores + 1.25s multi-stage arrival sequences.
 * - Quick voice-trigger pills (Jarvis, Maya, Friday, Ultron, Venom) above compact icon-first dock.
 * - Unified crystal-glass bottom prompt capsule with live 5-bar animated waveform.
 * - Slide-up translucent History drawer with spring-based vertical stretch/slide-in.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    uiState: JarvisUiState,
    orbConfig: OrbConfig,
    routines: List<JarvisRoutine>,
    recentTurns: List<ConversationTurn> = emptyList(),
    onOrbClick: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onRunRoutine: (JarvisRoutine) -> Unit,
    onSubmitCommand: (String) -> Unit,
    onCancelTask: () -> Unit,
    onDismissTaskProgress: () -> Unit,
    onToggleDebug: () -> Unit,
    onSelectDebugState: (OrbState) -> Unit,
    onChangeDebugAudio: (Float) -> Unit,
    onTogglePulse: () -> Unit,
    onCyclePersona: () -> Unit,
    onSwitchPersona: (Persona) -> Unit = { onCyclePersona() },
    onToggleSfxMute: (Boolean) -> Unit = {},
    onTapAnswerSource: (String) -> Unit,
    onTapAnswerSuggestion: (String) -> Unit,
    onDismissAnswer: () -> Unit,
    onPickImage: () -> Unit = {},
    onTakePhoto: () -> Unit = {},
    onToggleScreenVision: () -> Unit = {},
    onDismissVisionResult: () -> Unit = {}
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val settingsCd = stringResource(R.string.cd_settings_link)
    val aura = remember(uiState.activePersona) { crystalAuraColorsFor(uiState.activePersona) }
    val isSessionActive = uiState.orbState != OrbState.STANDBY

    var commandText by remember { mutableStateOf("") }
    var commandExpanded by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }
    var auraFlash by remember { mutableFloatStateOf(0f) }
    var jitterX by remember { mutableFloatStateOf(0f) }
    var jitterY by remember { mutableFloatStateOf(0f) }

    val wakeInteraction = remember { MutableInteractionSource() }
    val toggleCmdInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(uiState.transientError) {
        if (!uiState.transientError.isNullOrBlank()) haptics.error()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 0. Deep obsidian base (#05060A) + faint micro-grid + dual-tone radial ambient aura.
        CrystalGlassBackdrop(
            persona = uiState.activePersona,
            auraFlashAlpha = auraFlash
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = jitterX
                    translationY = jitterY
                }
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Minimal top bar: live status dot badge (left), wordmark (center), Mute + Settings icons (right).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val wakeLabel = when {
                    !uiState.wakeWordEnabled -> "off"
                    uiState.wakeServiceStatus == WakeServiceStatus.RUNNING -> "live"
                    uiState.wakeServiceStatus == WakeServiceStatus.STARTING -> "init"
                    uiState.wakeServiceStatus == WakeServiceStatus.PAUSED -> "paused"
                    uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> "err"
                    else -> "ready"
                }
                val dotColor = when {
                    uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.RUNNING -> Color(0xFF34D399)
                    uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> Color(0xFFF87171)
                    !uiState.wakeWordEnabled -> palette.foreground.copy(alpha = 0.25f)
                    else -> aura.badgeAccent
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .jellyPressScale(wakeInteraction)
                        .testTag("wake_status_pill")
                        .crystalGlassCard(
                            shape = CircleShape,
                            emphasized = uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.RUNNING
                        )
                        .clickable(
                            interactionSource = wakeInteraction,
                            indication = null
                        ) {
                            haptics.toggle(!uiState.wakeWordEnabled)
                            onToggleWakeWord(!uiState.wakeWordEnabled)
                        }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = wakeLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.4.sp,
                        maxLines = 1,
                        color = if (uiState.wakeWordEnabled) palette.foreground else palette.secondary
                    )
                }

                Text(
                    text = uiState.activePersonaDisplayName.lowercase(),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    letterSpacing = 2.6.sp,
                    color = palette.foreground.copy(alpha = 0.85f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Mute / Unmute SFX icon button synced with Settings toggle.
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("mute_sfx_button")
                            .semantics { contentDescription = if (uiState.sfxMuted) "Unmute SFX" else "Mute SFX" }
                            .crystalGlassCard(
                                shape = CircleShape,
                                emphasized = uiState.sfxMuted,
                                tintColor = if (uiState.sfxMuted) Color(0xFFF87171) else Color.Unspecified
                            )
                            .jellyPress {
                                haptics.toggle(!uiState.sfxMuted)
                                onToggleSfxMute(!uiState.sfxMuted)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        SpeakerIcon(
                            muted = uiState.sfxMuted,
                            color = if (uiState.sfxMuted) Color(0xFFF87171) else palette.foreground.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Settings icon button.
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("settings_link")
                            .semantics { contentDescription = settingsCd }
                            .crystalGlassCard(shape = CircleShape)
                            .jellyPress {
                                haptics.tap()
                                onOpenSettings()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        SlidersIcon(
                            color = palette.foreground.copy(alpha = 0.88f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 2. Center persona orb stage with arrival overlay + status pill + unified transcript card.
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                val orbSize = min(maxWidth * 0.68f, (maxHeight - 115.dp).coerceAtLeast(110.dp))
                    .coerceIn(110.dp, 290.dp)
                val showTranscript = maxHeight > 210.dp

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier.size(orbSize),
                        contentAlignment = Alignment.Center
                    ) {
                        PersonaOrbCanvas(
                            persona = uiState.activePersona,
                            state = uiState.orbState,
                            audioLevel = uiState.audioLevel,
                            pulseEnabled = uiState.pulseEnabled,
                            contentDescriptionText = stringResource(R.string.cd_jarvis_orb),
                            onClick = {
                                haptics.confirm()
                                onOrbClick()
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        PersonaArrivalOverlay(
                            persona = uiState.activePersona,
                            triggerToken = uiState.personalitySwitchToken,
                            onAuraFlash = { auraFlash = it },
                            onJitterChange = { x, y ->
                                jitterX = x
                                jitterY = y
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Status pill (long-press opens debug panel as before).
                    if (orbConfig.showStatusText || uiState.transientError != null || !uiState.hasApiKey) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .testTag("status_line")
                                .crystalGlassCard(
                                    shape = CircleShape,
                                    emphasized = uiState.transientError != null || !uiState.hasApiKey,
                                    tintColor = if (uiState.transientError != null) Color(0xFFF87171) else aura.badgeAccent.copy(alpha = 0.7f)
                                )
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        haptics.longPress()
                                        onToggleDebug()
                                    }
                                )
                                .padding(horizontal = 15.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = uiState.statusText,
                                style = JarvisStatusStyle,
                                color = palette.foreground.copy(alpha = if (uiState.transientError != null) 1f else 0.80f),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 30.dp)
                                .testTag("status_line")
                                .combinedClickable(onClick = {}, onLongClick = onToggleDebug)
                        )
                    }

                    // Unified crystal glass message + reply card.
                    AnimatedVisibility(
                        visible = showTranscript && (
                            !uiState.lastUserTranscript.isNullOrBlank() ||
                                !uiState.lastAssistantTranscript.isNullOrBlank()
                            ),
                        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
                        exit = fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .fillMaxWidth()
                                .widthIn(max = 440.dp)
                                .testTag("transcript_glass_box")
                                .crystalGlassCard(
                                    shape = RoundedCornerShape(22.dp),
                                    emphasized = true
                                )
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            uiState.lastUserTranscript?.let { line ->
                                Text(
                                    text = "“$line”",
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    color = palette.foreground.copy(alpha = 0.68f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            uiState.lastAssistantTranscript?.let { reply ->
                                Text(
                                    text = reply,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.5.sp,
                                    lineHeight = 19.sp,
                                    color = palette.foreground,
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 3. Bottom area: cards + quick voice-trigger pills + icon-first dock + unified prompt capsule.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(
                    visible = uiState.latestAnswer != null,
                    enter = fadeIn() + slideInVertically { it / 3 },
                    exit = fadeOut() + slideOutVertically { it / 3 }
                ) {
                    uiState.latestAnswer?.let { answer ->
                        GroundedAnswerPanel(
                            answer = answer,
                            onTapSource = onTapAnswerSource,
                            onTapSuggestion = onTapAnswerSuggestion,
                            onDismiss = onDismissAnswer,
                            modifier = Modifier.heightIn(max = 240.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = uiState.debugVisible, enter = fadeIn(), exit = fadeOut()) {
                    DebugControlCard(
                        uiState = uiState,
                        onSelectDebugState = onSelectDebugState,
                        onChangeDebugAudio = onChangeDebugAudio,
                        onTogglePulse = onTogglePulse,
                        onCyclePersona = onCyclePersona
                    )
                }

                if (!uiState.debugVisible && uiState.latestAnswer == null) {
                    AnimatedVisibility(
                        visible = uiState.activeVisionResult != null,
                        enter = fadeIn() + slideInVertically { it / 2 },
                        exit = fadeOut() + slideOutVertically { it / 2 }
                    ) {
                        uiState.activeVisionResult?.let { vr ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp)
                                    .testTag("vision_result_card")
                                    .crystalGlassCard(shape = RoundedCornerShape(22.dp), emphasized = true)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (vr.isProtectedOrUnreadable) "vision · protected" else "vision",
                                        style = JarvisStatusStyle,
                                        color = palette.foreground
                                    )
                                    Text(
                                        text = "close",
                                        style = JarvisStatusStyle,
                                        color = palette.foreground.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .jellyPress {
                                                haptics.tap()
                                                onDismissVisionResult()
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 135.dp)
                                        .verticalScroll(rememberScrollState())
                                ) {
                                    Text(
                                        text = vr.answerText,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Light,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = palette.foreground
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = uiState.taskProgress != null,
                        enter = fadeIn() + slideInVertically { it / 2 },
                        exit = fadeOut() + slideOutVertically { it / 2 }
                    ) {
                        uiState.taskProgress?.let { prog ->
                            TaskProgressCard(
                                progress = prog,
                                onCancel = onCancelTask,
                                onDismiss = onDismissTaskProgress
                            )
                        }
                    }

                    // Quick voice-trigger persona pills (Jarvis, Maya, Friday, Ultron, Venom).
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Persona.entries.forEach { persona ->
                            val selected = uiState.activePersona == persona
                            val pAura = crystalAuraColorsFor(persona)
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .testTag("persona_pill_${persona.id}")
                                    .crystalGlassCard(
                                        shape = CircleShape,
                                        emphasized = selected,
                                        tintColor = if (selected) pAura.badgeAccent else Color.Unspecified
                                    )
                                    .jellyPress {
                                        haptics.confirm()
                                        onSwitchPersona(persona)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(pAura.badgeAccent.copy(alpha = if (selected) 1f else 0.55f))
                                )
                                Text(
                                    text = persona.label.replaceFirstChar { it.uppercase() },
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    letterSpacing = 1.0.sp,
                                    maxLines = 1,
                                    color = if (selected) palette.foreground else palette.foreground.copy(alpha = 0.68f)
                                )
                            }
                        }
                    }

                    // Compact icon-first action dock: Camera, Gallery, Screen, Morning, Focus (+ custom routines).
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DockTile("Camera", "◉", false, "home_vision_camera", onTakePhoto)
                        DockTile("Gallery", "▦", false, "home_vision_gallery", onPickImage)
                        DockTile(
                            label = if (uiState.screenVisionActive) "Stop" else "Screen",
                            glyph = if (uiState.screenVisionActive) "■" else "▣",
                            emphasized = uiState.screenVisionActive,
                            testTag = "home_vision_screen",
                            onClick = onToggleScreenVision
                        )
                        routines.forEach { routine ->
                            val glyph = when {
                                routine.id.contains("morning") -> "☀"
                                routine.id.contains("focus") -> "◎"
                                routine.id.contains("bed") || routine.id.contains("night") -> "☾"
                                routine.id.contains("drive") -> "➤"
                                routine.id.contains("music") -> "♫"
                                else -> "◆"
                            }
                            DockTile(
                                label = routine.name.take(10),
                                glyph = glyph,
                                emphasized = false,
                                testTag = "home_routine_${routine.id}",
                                onClick = { onRunRoutine(routine) }
                            )
                        }
                    }
                }

                // Unified crystal-glass bottom prompt capsule with live 5-bar waveform.
                if (!uiState.debugVisible) {
                    val taskRunning = uiState.taskProgress?.isRunning == true
                    AnimatedVisibility(
                        visible = commandExpanded || taskRunning,
                        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
                        exit = fadeOut()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .crystalGlassCard(shape = RoundedCornerShape(24.dp), emphasized = true)
                                .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (commandText.isEmpty()) {
                                    Text(
                                        text = if (taskRunning) "correct task or type 'bas'..." else "ask, research, or give a goal...",
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Light,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = palette.foreground.copy(alpha = 0.55f)
                                    )
                                }
                                BasicTextField(
                                    value = commandText,
                                    onValueChange = { commandText = it },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontFamily = FontFamily.SansSerif,
                                        fontSize = 14.sp,
                                        color = palette.foreground
                                    ),
                                    cursorBrush = SolidColor(palette.foreground),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(
                                        onSend = {
                                            val q = commandText.trim()
                                            if (q.isNotEmpty()) {
                                                haptics.confirm()
                                                commandText = ""
                                                if (!taskRunning) commandExpanded = false
                                                onSubmitCommand(q)
                                            }
                                        }
                                    ),
                                    modifier = Modifier.fillMaxWidth().testTag("quick_command_input")
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .crystalGlassCard(shape = CircleShape, emphasized = true, tintColor = aura.badgeAccent)
                                    .jellyPress {
                                        val q = commandText.trim()
                                        if (q.isNotEmpty()) {
                                            haptics.confirm()
                                            commandText = ""
                                            if (!taskRunning) commandExpanded = false
                                            onSubmitCommand(q)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (taskRunning) "send" else "run",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    letterSpacing = 1.4.sp,
                                    color = palette.foreground
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // History drawer trigger
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("open_history_drawer")
                                .crystalGlassCard(shape = CircleShape, emphasized = historyOpen)
                                .jellyPress {
                                    haptics.tap()
                                    historyOpen = !historyOpen
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "≡",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 18.sp,
                                color = palette.foreground.copy(alpha = 0.85f)
                            )
                        }

                        // Prompt capsule with live 5-bar animated waveform during listening/speaking
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .jellyPressScale(toggleCmdInteraction)
                                .testTag("toggle_command_input")
                                .crystalGlassCard(shape = RoundedCornerShape(25.dp))
                                .clickable(
                                    interactionSource = toggleCmdInteraction,
                                    indication = null
                                ) {
                                    haptics.tap()
                                    commandExpanded = !commandExpanded
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (commandExpanded) "hide input" else "ask or command...",
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Light,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = palette.foreground.copy(alpha = 0.78f),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            LiveWaveformBars(
                                active = uiState.orbState == OrbState.LISTENING ||
                                    uiState.orbState == OrbState.HEARING_YOU ||
                                    uiState.orbState == OrbState.SPEAKING,
                                audioLevel = uiState.audioLevel,
                                color = aura.badgeAccent,
                                modifier = Modifier.size(width = 28.dp, height = 18.dp)
                            )
                        }

                        // Talk / Stop crystal glass button
                        Box(
                            modifier = Modifier
                                .width(98.dp)
                                .heightIn(min = 50.dp)
                                .testTag("talk_button")
                                .crystalGlassCard(
                                    shape = RoundedCornerShape(25.dp),
                                    emphasized = true,
                                    tintColor = if (isSessionActive) Color(0xFFF87171) else aura.badgeAccent
                                )
                                .jellyPress {
                                    haptics.confirm()
                                    onOrbClick()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSessionActive) "stop" else "talk",
                                style = JarvisStatusStyle,
                                color = palette.foreground
                            )
                        }
                    }
                }
            }
        }

        // Slide-up translucent History drawer with spring-based vertical stretch/slide-in.
        AnimatedVisibility(
            visible = historyOpen,
            enter = fadeIn() + slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                initialOffsetY = { it }
            ),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { historyOpen = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .heightIn(max = 420.dp)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("history_bottom_sheet")
                        .crystalGlassCard(shape = RoundedCornerShape(24.dp), emphasized = true)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.25f))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "RECENT HISTORY",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            letterSpacing = 1.8.sp,
                            color = palette.foreground.copy(alpha = 0.65f)
                        )
                        Text(
                            text = "close",
                            style = JarvisStatusStyle,
                            color = aura.badgeAccent,
                            modifier = Modifier
                                .jellyPress {
                                    haptics.tap()
                                    historyOpen = false
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    if (recentTurns.isEmpty() && uiState.lastUserTranscript.isNullOrBlank()) {
                        Text(
                            text = "No recent commands yet. Tap Talk or type a command below.",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 13.sp,
                            color = palette.secondary,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recentTurns.takeLast(12).reversed().forEach { turn ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .crystalGlassCard(shape = RoundedCornerShape(16.dp))
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = turn.role.uppercase(),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        letterSpacing = 1.3.sp,
                                        color = if (turn.role.equals("user", true)) Color.White.copy(0.55f) else aura.badgeAccent
                                    )
                                    Text(
                                        text = turn.text,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Light,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = palette.foreground
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockTile(
    label: String,
    glyph: String,
    emphasized: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    Column(
        modifier = Modifier
            .widthIn(min = 66.dp)
            .heightIn(min = 56.dp)
            .testTag(testTag)
            .crystalGlassCard(shape = RoundedCornerShape(20.dp), emphasized = emphasized)
            .jellyPress {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = glyph,
            fontSize = 14.sp,
            color = palette.foreground.copy(alpha = if (emphasized) 1f else 0.85f)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            letterSpacing = 0.8.sp,
            maxLines = 1,
            color = palette.foreground.copy(alpha = 0.78f)
        )
    }
}

/** Live 5-bar animated waveform displayed inside the unified prompt capsule. */
@Composable
private fun LiveWaveformBars(
    active: Boolean,
    audioLevel: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var visible by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            visible = event == Lifecycle.Event.ON_RESUME || (visible && event != Lifecycle.Event.ON_PAUSE && event != Lifecycle.Event.ON_STOP)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, visible) {
        if (!active || !visible) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last == 0L) last = now
                else {
                    t += ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f) * 9f
                    last = now
                }
            }
        }
    }

    Canvas(modifier = modifier) {
        val bars = 5
        val barW = size.width / (bars * 1.9f)
        val gap = (size.width - bars * barW) / (bars - 1)
        val cy = size.height / 2f
        for (i in 0 until bars) {
            val hFrac = if (active) {
                val wave = ((sin(t + i * 0.9f) + 1f) * 0.5f)
                (0.24f + wave * (0.48f + audioLevel.coerceIn(0f, 1f) * 0.28f)).coerceIn(0.20f, 0.96f)
            } else {
                when (i) { 2 -> 0.42f; 1, 3 -> 0.28f; else -> 0.18f }
            }
            val barH = size.height * hFrac
            val x = i * (barW + gap)
            drawRoundRect(
                color = color.copy(alpha = if (active) 0.95f else 0.45f),
                topLeft = Offset(x, cy - barH / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
private fun SpeakerIcon(muted: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val speaker = Path().apply {
            moveTo(w * 0.14f, h * 0.36f)
            lineTo(w * 0.34f, h * 0.36f)
            lineTo(w * 0.58f, h * 0.18f)
            lineTo(w * 0.58f, h * 0.82f)
            lineTo(w * 0.34f, h * 0.64f)
            lineTo(w * 0.14f, h * 0.64f)
            close()
        }
        drawPath(speaker, color = color, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
        if (muted) {
            drawLine(color, Offset(w * 0.70f, h * 0.32f), Offset(w * 0.92f, h * 0.68f), 1.6.dp.toPx(), StrokeCap.Round)
            drawLine(color, Offset(w * 0.92f, h * 0.32f), Offset(w * 0.70f, h * 0.68f), 1.6.dp.toPx(), StrokeCap.Round)
        } else {
            drawArc(color, -45f, 90f, false, Offset(w * 0.56f, h * 0.28f), Size(w * 0.26f, h * 0.44f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun SlidersIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = 1.5.dp.toPx()
        listOf(0.24f to 0.38f, 0.50f to 0.68f, 0.76f to 0.34f).forEach { (yf, xf) ->
            drawLine(color.copy(alpha = 0.72f), Offset(w * 0.12f, h * yf), Offset(w * 0.88f, h * yf), sw, StrokeCap.Round)
            drawCircle(color, radius = w * 0.10f, center = Offset(w * xf, h * yf))
        }
    }
}

@Composable
private fun DebugControlCard(
    uiState: JarvisUiState,
    onSelectDebugState: (OrbState) -> Unit,
    onChangeDebugAudio: (Float) -> Unit,
    onTogglePulse: () -> Unit,
    onCyclePersona: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .crystalGlassCard(shape = RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OrbState.entries.forEach { state ->
                val selected = uiState.orbState == state
                Box(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .testTag("debug_state_${state.name.lowercase()}")
                        .jellyPress { onSelectDebugState(state) }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = state.statusLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.5.sp,
                        color = if (selected) palette.foreground else palette.secondary
                    )
                }
            }
        }
        Slider(
            value = uiState.audioLevel,
            onValueChange = onChangeDebugAudio,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = palette.foreground,
                activeTrackColor = palette.foreground,
                inactiveTrackColor = palette.hairline
            ),
            modifier = Modifier.fillMaxWidth().testTag("debug_audio_slider")
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (uiState.pulseEnabled) "pulse:on" else "pulse:off",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = palette.foreground,
                modifier = Modifier.testTag("debug_pulse_toggle").jellyPress(onClick = onTogglePulse).padding(8.dp)
            )
            Text(
                text = "persona:${uiState.activePersona.label}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = palette.foreground,
                modifier = Modifier.testTag("debug_persona_cycle").jellyPress(onClick = onCyclePersona).padding(8.dp)
            )
            Text(
                text = "lock:${"%.2f".format(uiState.voiceLockScore)}",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = palette.secondary,
                modifier = Modifier.testTag("debug_voice_lock_score").padding(8.dp)
            )
        }
    }
}
