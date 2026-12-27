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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
import com.jarvis.assistant.ui.theme.LocalLiquidGlass
import com.jarvis.assistant.ui.theme.liquidGlassSurface
import com.jarvis.assistant.ui.theme.liquidPressScale

/**
 * iOS-style Liquid Glass Home Screen (first screen redesigned for approval):
 * 1. Single hardware-blurred + AGSL-refracted (API 33+) personality-driven ambient backdrop
 *    that automatically pauses when the app is not visible.
 * 2. Translucent frosted floating top bar with spring-animated wake pill, persona & provider badge,
 *    and settings capsule.
 * 3. Flexible centered orb stage with frosted status pill & high-contrast transcript bubble.
 * 4. Floating frosted bottom dock (rounded 28dp) holding vision/routine chips, command bar,
 *    and prominent spring-animated Talk/Stop pill — keeping all existing features and test tags intact.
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

    val wakeInteraction = remember { MutableInteractionSource() }
    val settingsInteraction = remember { MutableInteractionSource() }
    val toggleCmdInteraction = remember { MutableInteractionSource() }
    val sendCmdInteraction = remember { MutableInteractionSource() }
    val talkInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(uiState.transientError) {
        if (!uiState.transientError.isNullOrBlank()) haptics.error()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Single hardware-blurred (API 31+) & AGSL-refracted (API 33+) personality gradient backdrop.
        LiquidGlassBackdrop(
            baseBackground = bgColor,
            accentColor = accentColor,
            persona = uiState.activePersona
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Floating frosted top capsule bar
            val wakeLabel = when {
                !uiState.wakeWordEnabled -> "off"
                uiState.wakeServiceStatus == WakeServiceStatus.RUNNING -> "listening"
                uiState.wakeServiceStatus == WakeServiceStatus.STARTING -> "starting"
                uiState.wakeServiceStatus == WakeServiceStatus.PAUSED -> "paused"
                uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> "error"
                else -> "ready"
            }
            val dotColor = when {
                !uiState.wakeWordEnabled -> palette.secondary.copy(alpha = 0.45f)
                uiState.wakeServiceStatus == WakeServiceStatus.RUNNING -> Color(0xFF34D399)
                uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> Color(0xFFF87171)
                else -> palette.foreground.copy(alpha = 0.72f)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .liquidGlassSurface(
                        shape = RoundedCornerShape(26.dp),
                        accent = accentColor,
                        borderWidth = 0.9.dp
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .liquidPressScale(wakeInteraction)
                        .testTag("wake_status_pill")
                        .liquidGlassSurface(
                            shape = RoundedCornerShape(20.dp),
                            accent = accentColor,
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
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = wakeLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 1.3.sp,
                        maxLines = 1,
                        color = if (uiState.wakeWordEnabled) palette.foreground else palette.secondary
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = uiState.activePersonaDisplayName.lowercase(),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        fontSize = 11.sp,
                        letterSpacing = 2.2.sp,
                        color = palette.foreground,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = uiState.activeAiProvider.displayName.lowercase(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        letterSpacing = 1.2.sp,
                        color = palette.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .liquidPressScale(settingsInteraction)
                        .testTag("settings_link")
                        .semantics { contentDescription = settingsCd }
                        .liquidGlassSurface(shape = RoundedCornerShape(20.dp), accent = accentColor)
                        .clickable(
                            interactionSource = settingsInteraction,
                            indication = null
                        ) {
                            haptics.tap()
                            onOpenSettings()
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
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

            // 2. Flexible centered orb stage
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                val orbSize = min(maxWidth * 0.72f, (maxHeight - 108.dp).coerceAtLeast(110.dp))
                    .coerceIn(110.dp, 316.dp)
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

                    Spacer(modifier = Modifier.height(14.dp))

                    if (orbConfig.showStatusText || uiState.transientError != null || !uiState.hasApiKey) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .testTag("status_line")
                                .then(
                                    if (glass.enabled) {
                                        Modifier.liquidGlassSurface(
                                            shape = RoundedCornerShape(18.dp),
                                            accent = accentColor,
                                            emphasized = uiState.transientError != null || !uiState.hasApiKey
                                        )
                                    } else {
                                        Modifier
                                    }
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
                                    palette.foreground.copy(alpha = 0.80f)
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
                                .heightIn(min = 36.dp)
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
                        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
                        exit = fadeOut()
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .fillMaxWidth()
                                .widthIn(max = 420.dp)
                                .then(
                                    if (glass.enabled) {
                                        Modifier.liquidGlassSurface(
                                            shape = RoundedCornerShape(22.dp),
                                            accent = accentColor
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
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

            // 3. Floating frosted Bottom Dock (strictly below orb stage — zero overlap)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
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
                            .liquidGlassSurface(shape = RoundedCornerShape(22.dp), accent = accentColor)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                        .heightIn(min = 38.dp)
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
                                    .heightIn(min = 38.dp)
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
                                    .heightIn(min = 38.dp)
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
                                    .heightIn(min = 38.dp)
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
                                        shape = RoundedCornerShape(24.dp),
                                        accent = accentColor,
                                        emphasized = true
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
                }

                // Translucent frosted bottom control dock
                if (!uiState.debugVisible) {
                    val taskRunning = uiState.taskProgress?.isRunning == true
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (glass.enabled) {
                                    Modifier.liquidGlassSurface(
                                        shape = RoundedCornerShape(28.dp),
                                        accent = accentColor,
                                        borderWidth = 0.9.dp
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .padding(horizontal = if (glass.enabled) 12.dp else 0.dp, vertical = if (glass.enabled) 12.dp else 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (uiState.latestAnswer == null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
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

                        AnimatedVisibility(
                            visible = commandExpanded || taskRunning,
                            enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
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
                                            color = palette.secondary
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
                                        .heightIn(min = 36.dp)
                                        .liquidPressScale(sendCmdInteraction)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(palette.foreground)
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
                                        .padding(horizontal = 15.dp, vertical = 8.dp),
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
                                    .heightIn(min = 52.dp)
                                    .liquidPressScale(toggleCmdInteraction)
                                    .testTag("toggle_command_input")
                                    .liquidGlassSurface(
                                        shape = RoundedCornerShape(26.dp),
                                        accent = accentColor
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
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = palette.foreground.copy(alpha = 0.84f)
                                )
                            }

                            val talkBrush = if (isSessionActive) {
                                null
                            } else if (glass.enabled && accentColor != Color.Unspecified && accentColor != Color.White) {
                                val blendRatio = if (palette.isDark) 0.55f else 0.28f
                                Brush.linearGradient(
                                    colors = listOf(
                                        palette.foreground,
                                        androidx.compose.ui.graphics.lerp(palette.foreground, accentColor, blendRatio)
                                    )
                                )
                            } else {
                                null
                            }

                            Box(
                                modifier = Modifier
                                    .width(124.dp)
                                    .heightIn(min = 52.dp)
                                    .liquidPressScale(talkInteraction, pressedScale = 0.93f)
                                    .testTag("talk_button")
                                    .then(
                                        if (isSessionActive) {
                                            Modifier.liquidGlassSurface(
                                                shape = RoundedCornerShape(26.dp),
                                                accent = accentColor,
                                                emphasized = true,
                                                borderWidth = 1.2.dp
                                            )
                                        } else if (talkBrush != null) {
                                            Modifier
                                                .clip(RoundedCornerShape(26.dp))
                                                .background(talkBrush, RoundedCornerShape(26.dp))
                                                .border(
                                                    1.dp,
                                                    Color.White.copy(alpha = 0.55f),
                                                    RoundedCornerShape(26.dp)
                                                )
                                        } else {
                                            Modifier
                                                .clip(RoundedCornerShape(26.dp))
                                                .background(palette.foreground)
                                                .border(onePx, palette.foreground, RoundedCornerShape(26.dp))
                                        }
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
                                    color = if (isSessionActive) palette.foreground else palette.background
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
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .liquidPressScale(interaction, pressedScale = 0.94f)
            .testTag(testTag)
            .liquidGlassSurface(
                shape = RoundedCornerShape(19.dp),
                accent = accentColor,
                emphasized = emphasized
            )
            .clickable(
                interactionSource = interaction,
                indication = null
            ) {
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
            letterSpacing = 1.3.sp,
            maxLines = 1,
            color = palette.foreground
        )
    }
}
