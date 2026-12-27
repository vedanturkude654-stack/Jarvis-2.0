package com.jarvis.assistant.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
import com.jarvis.assistant.R
import com.jarvis.assistant.persona.PersonalityConfig
import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.service.JarvisUiState
import com.jarvis.assistant.service.WakeServiceStatus
import com.jarvis.assistant.ui.orb.JarvisOrb
import com.jarvis.assistant.ui.orb.OrbConfig
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LiquidDarkBase
import com.jarvis.assistant.ui.theme.LiquidGlassBackdrop
import com.jarvis.assistant.ui.theme.LocalGlassBackdrop
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.LocalLiquidGlass
import com.jarvis.assistant.ui.theme.clearLiquidGlass
import com.jarvis.assistant.ui.theme.liquidPressScale
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/**
 * Home Screen styled with crystal-clear Liquid Glass powered by Kyant's AndroidLiquidGlass (`Backdrop`):
 * - Almost fully transparent surfaces (no grey/white fill), very slight blur, real edge refraction (API 33+).
 * - Thin bright white rim, soft top highlight, rainbow edge (pink left -> white -> sky blue right), soft shadow.
 * - Very dark base with 4 slowly moving color blobs (red, orange, blue, crimson by default) per personality.
 * - Preserves the exact original layout, text, fonts, center JarvisOrb animation, and all features/test tags.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    uiState: JarvisUiState,
    orbConfig: OrbConfig,
    routines: List<JarvisRoutine>,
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
    onTapAnswerSource: (String) -> Unit,
    onTapAnswerSuggestion: (String) -> Unit,
    onDismissAnswer: () -> Unit,
    onPickImage: () -> Unit = {},
    onTakePhoto: () -> Unit = {},
    onToggleScreenVision: () -> Unit = {},
    onDismissVisionResult: () -> Unit = {}
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val haptics = LocalJarvisHaptics.current
    val settingsCd = stringResource(R.string.cd_settings_link)
    val bgColor = if (uiState.darkTheme) {
        if (glass.enabled) LiquidDarkBase else orbConfig.resolvedBackground()
    } else {
        palette.background
    }
    val accentColor = if (uiState.personaAccentsEnabled) {
        Color(PersonalityConfig.specFor(uiState.activePersona).primaryColorHex)
    } else {
        Color.Unspecified
    }
    val isSessionActive = uiState.orbState != OrbState.STANDBY
    var commandText by remember { mutableStateOf("") }
    var commandExpanded by remember { mutableStateOf(false) }

    val wakeInteraction = remember { MutableInteractionSource() }
    val settingsInteraction = remember { MutableInteractionSource() }
    val toggleCmdInteraction = remember { MutableInteractionSource() }
    val sendCmdInteraction = remember { MutableInteractionSource() }
    val talkInteraction = remember { MutableInteractionSource() }

    // Recorded strictly on the sibling LiquidGlassBackdrop below — never on a parent of glass elements.
    val backdrop = rememberLayerBackdrop {
        drawRect(bgColor)
        drawContent()
    }

    LaunchedEffect(uiState.transientError) {
        if (!uiState.transientError.isNullOrBlank()) haptics.error()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 0. Sibling moving 4-blob dark backdrop recorded for real Kyant Backdrop refraction.
        LiquidGlassBackdrop(
            baseBackground = bgColor,
            accentColor = accentColor,
            persona = uiState.activePersona,
            layerBackdrop = if (glass.enabled) backdrop else null
        )

        CompositionLocalProvider(LocalGlassBackdrop provides if (glass.enabled) backdrop else null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Top header bar (same layout: wake status pill left, persona centered, settings pill right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val wakeLabel = when {
                        !uiState.wakeWordEnabled -> "off"
                        uiState.wakeServiceStatus == WakeServiceStatus.RUNNING -> "listening"
                        uiState.wakeServiceStatus == WakeServiceStatus.STARTING -> "starting"
                        uiState.wakeServiceStatus == WakeServiceStatus.PAUSED -> "paused"
                        uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> "error"
                        else -> "ready"
                    }
                    val dotAlpha = when {
                        !uiState.wakeWordEnabled -> 0.25f
                        uiState.wakeServiceStatus == WakeServiceStatus.RUNNING -> 1f
                        uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> 0.9f
                        else -> 0.55f
                    }
                    val dotColor = when {
                        uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.RUNNING ->
                            Color(0xFF34D399)
                        uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.ERROR ->
                            Color(0xFFF87171)
                        else -> palette.foreground.copy(alpha = dotAlpha)
                    }

                    Row(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .liquidPressScale(wakeInteraction)
                            .testTag("wake_status_pill")
                            .clearLiquidGlass(
                                shape = CircleShape,
                                backdrop = backdrop,
                                emphasized = uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.RUNNING,
                                shadowRadius = 16.dp
                            )
                            .clickable(
                                interactionSource = wakeInteraction,
                                indication = null
                            ) {
                                haptics.toggle(!uiState.wakeWordEnabled)
                                onToggleWakeWord(!uiState.wakeWordEnabled)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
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
                        fontSize = 10.sp,
                        letterSpacing = 2.2.sp,
                        color = palette.foreground.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    )

                    Box(
                        modifier = Modifier
                            .heightIn(min = 40.dp)
                            .liquidPressScale(settingsInteraction)
                            .testTag("settings_link")
                            .semantics { contentDescription = settingsCd }
                            .clearLiquidGlass(
                                shape = CircleShape,
                                backdrop = backdrop,
                                shadowRadius = 16.dp
                            )
                            .clickable(
                                interactionSource = settingsInteraction,
                                indication = null
                            ) {
                                haptics.tap()
                                onOpenSettings()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.settings_link),
                            style = JarvisStatusStyle,
                            maxLines = 1,
                            color = palette.foreground
                        )
                    }
                }

                // 2. Flexible centered orb stage (same center animation + status + unified message/reply box)
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val orbSize = min(maxWidth * 0.72f, (maxHeight - 110.dp).coerceAtLeast(110.dp))
                        .coerceIn(110.dp, 320.dp)
                    val showTranscript = maxHeight > 220.dp

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        JarvisOrb(
                            state = uiState.orbState,
                            audioLevel = uiState.audioLevel,
                            dotColor = palette.foreground,
                            persona = uiState.activePersona,
                            personaDisplayName = uiState.activePersonaDisplayName,
                            switchTriggerToken = uiState.personalitySwitchToken,
                            accentModeEnabled = uiState.personaAccentsEnabled,
                            pulseEnabled = uiState.pulseEnabled,
                            orbConfig = orbConfig,
                            contentDescriptionText = stringResource(R.string.cd_jarvis_orb),
                            onClick = {
                                haptics.confirm()
                                onOrbClick()
                            },
                            modifier = Modifier.size(orbSize)
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        if (orbConfig.showStatusText || uiState.transientError != null || !uiState.hasApiKey) {
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 38.dp)
                                    .testTag("status_line")
                                    .clearLiquidGlass(
                                        shape = CircleShape,
                                        backdrop = backdrop,
                                        emphasized = uiState.transientError != null || !uiState.hasApiKey,
                                        shadowRadius = 14.dp
                                    )
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = {
                                            haptics.longPress()
                                            onToggleDebug()
                                        }
                                    )
                                    .padding(horizontal = 16.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = uiState.statusText,
                                    style = JarvisStatusStyle,
                                    color = if (uiState.transientError != null || !uiState.hasApiKey) {
                                        palette.foreground
                                    } else {
                                        palette.foreground.copy(alpha = 0.82f)
                                    },
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 38.dp)
                                    .testTag("status_line")
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = onToggleDebug
                                    )
                            )
                        }

                        // Unified clear glass box containing BOTH the user's message (Hindi/Marathi/English) and Jarvis's reply.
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
                                    .padding(top = 12.dp)
                                    .fillMaxWidth()
                                    .widthIn(max = 440.dp)
                                    .testTag("transcript_glass_box")
                                    .clearLiquidGlass(
                                        shape = RoundedCornerShape(26.dp),
                                        backdrop = backdrop,
                                        emphasized = true,
                                        shadowRadius = 22.dp
                                    )
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                uiState.lastUserTranscript?.let { line ->
                                    Text(
                                        text = "“$line”",
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Light,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        color = palette.foreground.copy(alpha = 0.72f),
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                uiState.lastAssistantTranscript?.let { reply ->
                                    Text(
                                        text = reply,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                        color = palette.foreground,
                                        textAlign = TextAlign.Center,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Bottom dock (every card, chip, input bar, and "talk" button uses clear rainbow glass)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                modifier = Modifier.heightIn(max = 260.dp)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = uiState.debugVisible,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clearLiquidGlass(
                                    shape = RoundedCornerShape(24.dp),
                                    backdrop = backdrop,
                                    shadowRadius = 18.dp
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OrbState.entries.forEach { state ->
                                    val selected = uiState.orbState == state
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 40.dp)
                                            .testTag("debug_state_${state.name.lowercase()}")
                                            .clickable { onSelectDebugState(state) }
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = state.statusLabel,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            letterSpacing = 1.6.sp,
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("debug_audio_slider")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .testTag("debug_pulse_toggle")
                                        .clickable(onClick = onTogglePulse)
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (uiState.pulseEnabled) "pulse:on" else "pulse:off",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        letterSpacing = 1.6.sp,
                                        color = palette.foreground
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .testTag("debug_persona_cycle")
                                        .clickable(onClick = onCyclePersona)
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "persona:${uiState.activePersona.label}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        letterSpacing = 1.6.sp,
                                        color = palette.foreground
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .testTag("debug_voice_lock_score")
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "lock:${"%.2f".format(uiState.voiceLockScore)}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        letterSpacing = 1.4.sp,
                                        color = palette.secondary
                                    )
                                }
                            }
                        }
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
                                        .heightIn(max = 220.dp)
                                        .testTag("vision_result_card")
                                        .clearLiquidGlass(
                                            shape = RoundedCornerShape(26.dp),
                                            backdrop = backdrop,
                                            emphasized = true,
                                            shadowRadius = 22.dp
                                        )
                                        .padding(horizontal = 18.dp, vertical = 14.dp),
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
                                            color = palette.foreground.copy(alpha = 0.72f),
                                            modifier = Modifier
                                                .clickable {
                                                    haptics.tap()
                                                    onDismissVisionResult()
                                                }
                                                .padding(horizontal = 6.dp, vertical = 4.dp)
                                        )
                                    }
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(max = 150.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Text(
                                            text = vr.answerText,
                                            fontFamily = FontFamily.SansSerif,
                                            fontWeight = FontWeight.Light,
                                            fontSize = 13.sp,
                                            lineHeight = 19.sp,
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

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HomeChip(
                                label = "camera",
                                emphasized = false,
                                testTag = "home_vision_camera",
                                onClick = onTakePhoto
                            )
                            HomeChip(
                                label = "gallery",
                                emphasized = false,
                                testTag = "home_vision_gallery",
                                onClick = onPickImage
                            )
                            HomeChip(
                                label = if (uiState.screenVisionActive) "stop looking" else "screen",
                                emphasized = uiState.screenVisionActive,
                                testTag = "home_vision_screen",
                                onClick = onToggleScreenVision
                            )
                            routines.forEach { routine ->
                                HomeChip(
                                    label = routine.name.lowercase(),
                                    emphasized = false,
                                    testTag = "home_routine_${routine.id}",
                                    onClick = { onRunRoutine(routine) }
                                )
                            }
                        }
                    }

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
                                    .heightIn(min = 52.dp)
                                    .clearLiquidGlass(
                                        shape = RoundedCornerShape(26.dp),
                                        backdrop = backdrop,
                                        emphasized = true,
                                        shadowRadius = 20.dp
                                    )
                                    .padding(start = 18.dp, end = 7.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.weight(1f)) {
                                    if (commandText.isEmpty()) {
                                        Text(
                                            text = if (taskRunning) {
                                                "correct task or type 'stop' / 'थांब'..."
                                            } else {
                                                "ask, research, or give a goal..."
                                            },
                                            fontFamily = FontFamily.SansSerif,
                                            fontWeight = FontWeight.Light,
                                            fontSize = 13.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = palette.foreground.copy(alpha = 0.65f)
                                        )
                                    }
                                    BasicTextField(
                                        value = commandText,
                                        onValueChange = { commandText = it },
                                        singleLine = true,
                                        textStyle = TextStyle(
                                            fontFamily = FontFamily.SansSerif,
                                            fontWeight = FontWeight.Normal,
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
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("quick_command_input")
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .liquidPressScale(sendCmdInteraction)
                                        .clearLiquidGlass(
                                            shape = CircleShape,
                                            backdrop = backdrop,
                                            emphasized = true,
                                            shadowRadius = 12.dp
                                        )
                                        .clickable(
                                            interactionSource = sendCmdInteraction,
                                            indication = null
                                        ) {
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
                                        letterSpacing = 1.6.sp,
                                        color = palette.foreground
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .liquidPressScale(toggleCmdInteraction)
                                    .testTag("toggle_command_input")
                                    .clearLiquidGlass(
                                        shape = RoundedCornerShape(26.dp),
                                        backdrop = backdrop,
                                        shadowRadius = 18.dp
                                    )
                                    .clickable(
                                        interactionSource = toggleCmdInteraction,
                                        indication = null
                                    ) {
                                        haptics.tap()
                                        commandExpanded = !commandExpanded
                                    }
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = if (commandExpanded) "hide input" else "ask or command...",
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = palette.foreground.copy(alpha = 0.85f)
                                )
                            }

                            // "talk" / "stop" button — crystal clear liquid glass with rainbow edge & real refraction.
                            Box(
                                modifier = Modifier
                                    .width(124.dp)
                                    .heightIn(min = 52.dp)
                                    .liquidPressScale(talkInteraction, pressedScale = 0.93f)
                                    .testTag("talk_button")
                                    .clearLiquidGlass(
                                        shape = RoundedCornerShape(26.dp),
                                        backdrop = backdrop,
                                        emphasized = true,
                                        borderWidth = if (isSessionActive) 1.4.dp else 1.2.dp,
                                        shadowRadius = 24.dp
                                    )
                                    .clickable(
                                        interactionSource = talkInteraction,
                                        indication = null
                                    ) {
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
        }
    }
}

@Composable
private fun HomeChip(
    label: String,
    emphasized: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .liquidPressScale(interaction, pressedScale = 0.94f)
            .testTag(testTag)
            .clearLiquidGlass(
                shape = CircleShape,
                emphasized = emphasized,
                shadowRadius = 14.dp
            )
            .clickable(
                interactionSource = interaction,
                indication = null
            ) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 15.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
            maxLines = 1,
            color = palette.foreground
        )
    }
}
