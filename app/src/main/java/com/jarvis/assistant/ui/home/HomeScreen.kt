package com.jarvis.assistant.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalDensity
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
import com.jarvis.assistant.ui.theme.LiquidGlassBackdrop
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.liquidGlassSurface

/**
 * Non-overlapping vertical Home layout with Liquid Glass surfaces and tactile haptic feedback:
 * 1. Top bar: compact frosted wake status pill, active persona name, settings pill
 * 2. Flexible orb stage: orb scales dynamically with available height (never overlaps dock or keyboard)
 * 3. Bottom dock: TaskProgressCard / GroundedAnswerPanel / Debug strip + routine chips + command bar + Talk/Stop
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
    val haptics = LocalJarvisHaptics.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    val settingsCd = stringResource(R.string.cd_settings_link)
    val bgColor = if (uiState.darkTheme) orbConfig.resolvedBackground() else palette.background
    val accentColor = if (uiState.personaAccentsEnabled) {
        Color(PersonalityConfig.specFor(uiState.activePersona).primaryColorHex)
    } else {
        Color.Unspecified
    }
    val isSessionActive = uiState.orbState != OrbState.STANDBY
    var commandText by remember { mutableStateOf("") }
    var commandExpanded by remember { mutableStateOf(false) }

    // Tactile error buzz when a transient network/API error appears.
    LaunchedEffect(uiState.transientError) {
        if (!uiState.transientError.isNullOrBlank()) haptics.error()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassBackdrop(
            baseBackground = bgColor,
            accentColor = accentColor
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Top header bar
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

                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .testTag("wake_status_pill")
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(20.dp),
                            accent = accentColor,
                            emphasized = uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.RUNNING
                        )
                        .clickable {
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
                            .background(palette.foreground.copy(alpha = dotAlpha))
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
                    color = palette.secondary,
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
                        .testTag("settings_link")
                        .semantics { contentDescription = settingsCd }
                        .liquidGlassSurface(shape = RoundedCornerShape(20.dp), accent = accentColor)
                        .clickable {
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

            // 2. Flexible centered orb stage (auto-scales smoothly for small screens & keyboard)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                val orbSize = min(maxWidth * 0.72f, (maxHeight - 96.dp).coerceAtLeast(110.dp))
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
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        haptics.longPress()
                                        onToggleDebug()
                                    }
                                )
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = uiState.statusText,
                            style = JarvisStatusStyle,
                            color = if (uiState.transientError != null || !uiState.hasApiKey) {
                                palette.foreground
                            } else {
                                palette.secondary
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

                AnimatedVisibility(
                    visible = showTranscript && (
                        !uiState.lastUserTranscript.isNullOrBlank() ||
                            !uiState.lastAssistantTranscript.isNullOrBlank()
                        ),
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, start = 8.dp, end = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        uiState.lastUserTranscript?.let { line ->
                            Text(
                                text = "“$line”",
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Light,
                                fontSize = 13.sp,
                                color = palette.secondary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        uiState.lastAssistantTranscript?.let { reply ->
                            Text(
                                text = reply,
                                fontFamily = FontFamily.SansSerif,
                                fontWeight = FontWeight.Light,
                                fontSize = 14.sp,
                                color = palette.foreground.copy(alpha = 0.9f),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 3. Bottom dock (strictly below orb stage — zero overlap)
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
                enter = fadeIn(),
                exit = fadeOut()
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
                        .background(palette.background)
                        .padding(vertical = 4.dp),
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
                                .liquidGlassSurface(
                                    shape = RoundedCornerShape(18.dp),
                                    accent = accentColor,
                                    emphasized = true
                                )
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
                                    color = palette.secondary,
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
                    // Compact on-demand vision chips
                    HomeChip(
                        label = "camera",
                        emphasized = false,
                        accentColor = accentColor,
                        testTag = "home_vision_camera",
                        onClick = onTakePhoto
                    )
                    HomeChip(
                        label = "gallery",
                        emphasized = false,
                        accentColor = accentColor,
                        testTag = "home_vision_gallery",
                        onClick = onPickImage
                    )
                    HomeChip(
                        label = if (uiState.screenVisionActive) "stop looking" else "screen",
                        emphasized = uiState.screenVisionActive,
                        accentColor = accentColor,
                        testTag = "home_vision_screen",
                        onClick = onToggleScreenVision
                    )
                    routines.forEach { routine ->
                        HomeChip(
                            label = routine.name.lowercase(),
                            emphasized = false,
                            accentColor = accentColor,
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
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(25.dp),
                                accent = accentColor,
                                emphasized = true
                            )
                            .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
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
                                    color = palette.secondary
                                )
                            }
                            BasicTextField(
                                value = commandText,
                                onValueChange = { commandText = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Light,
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
                                .heightIn(min = 36.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(palette.foreground)
                                .clickable {
                                    val q = commandText.trim()
                                    if (q.isNotEmpty()) {
                                        haptics.confirm()
                                        commandText = ""
                                        if (!taskRunning) commandExpanded = false
                                        onSubmitCommand(q)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (taskRunning) "send" else "run",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                letterSpacing = 1.6.sp,
                                color = palette.background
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
                            .heightIn(min = 50.dp)
                            .testTag("toggle_command_input")
                            .liquidGlassSurface(
                                shape = RoundedCornerShape(25.dp),
                                accent = accentColor
                            )
                            .clickable {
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
                            color = palette.foreground.copy(alpha = 0.78f)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .heightIn(min = 50.dp)
                            .testTag("talk_button")
                            .then(
                                if (isSessionActive) {
                                    Modifier.liquidGlassSurface(
                                        shape = RoundedCornerShape(25.dp),
                                        accent = accentColor,
                                        emphasized = true,
                                        borderWidth = 1.2.dp
                                    )
                                } else {
                                    Modifier
                                        .clip(RoundedCornerShape(25.dp))
                                        .background(palette.foreground)
                                        .border(onePx, palette.foreground, RoundedCornerShape(25.dp))
                                }
                            )
                            .clickable {
                                haptics.confirm()
                                onOrbClick()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isSessionActive) "stop" else "talk",
                            style = JarvisStatusStyle,
                            color = if (isSessionActive) palette.foreground else palette.background
                        )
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
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .testTag(testTag)
            .liquidGlassSurface(
                shape = RoundedCornerShape(19.dp),
                accent = accentColor,
                emphasized = emphasized
            )
            .clickable {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 8.dp),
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
