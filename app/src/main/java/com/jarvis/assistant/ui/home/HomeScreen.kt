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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pixel-matched Full Transparent Crystal Glass Home Screen based on the shared Gemini preview:
 * - Upper-left crimson & lower-right sapphire ambient glow over #05060A with fine square micro-grid.
 * - Top bar: translucent `standby` pill (cyan dot), uppercase tracked `J A R V I S`, outline Speaker + Gear icons.
 * - Pure silver/white 3D Fibonacci dot sphere with 3 faint concentric rings + tracked `S T A N D B Y` label below.
 * - Persona selector pills (Jarvis cyan glow active border, Maya pink, Friday cyan, Ultron red, Venom purple).
 * - 5 equal-width outline-icon dock tiles: Camera, Gallery, Screen, Morning, Focus.
 * - Unified bottom glass prompt capsule with History icon, direct text input, live 5-bar waveform, and blue gradient Mic/Send/Stop button.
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
    onDismissVisionResult: () -> Unit = {},
    scopedProgress: com.jarvis.assistant.scoped.ProgressEvent? = null,
    onCancelScopedTask: (String) -> Unit = {},
    onConfirmScopedDownload: (com.jarvis.assistant.scoped.VerifiedDownloadArtifact) -> Unit = {},
    onDismissScopedProgress: (String) -> Unit = {}
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val settingsCd = stringResource(R.string.cd_settings_link)
    val aura = remember(uiState.activePersona, uiState.personaAccentsEnabled) {
        if (uiState.personaAccentsEnabled) {
            crystalAuraColorsFor(uiState.activePersona)
        } else {
            com.jarvis.assistant.ui.theme.PersonaAuraColors(
                primary = Color.White.copy(alpha = 0.42f),
                secondary = Color(0xFF94A3B8).copy(alpha = 0.30f),
                badgeAccent = Color.White
            )
        }
    }
    val isSessionActive = uiState.orbState != OrbState.STANDBY
    val isListeningOrSpeaking = uiState.orbState == OrbState.LISTENING ||
        uiState.orbState == OrbState.HEARING_YOU ||
        uiState.orbState == OrbState.SPEAKING

    var commandText by remember { mutableStateOf("") }
    var historyOpen by remember { mutableStateOf(false) }
    var auraFlash by remember { mutableFloatStateOf(0f) }
    var jitterX by remember { mutableFloatStateOf(0f) }
    var jitterY by remember { mutableFloatStateOf(0f) }

    val wakeInteraction = remember { MutableInteractionSource() }

    LaunchedEffect(uiState.transientError) {
        if (!uiState.transientError.isNullOrBlank()) haptics.error()
    }

    val morningRoutine = remember(routines) {
        routines.firstOrNull { it.id.contains("morning", ignoreCase = true) || it.name.contains("morning", ignoreCase = true) }
            ?: routines.getOrNull(0)
    }
    val focusRoutine = remember(routines) {
        routines.firstOrNull { it.id.contains("focus", ignoreCase = true) || it.name.contains("focus", ignoreCase = true) }
            ?: routines.getOrNull(1)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 0. Upper-left crimson + lower-right sapphire ambient glow + fine micro-grid over #05060A.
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
            // 1. Minimal top bar: `standby` pill (left), `J A R V I S` (center), Speaker + Gear icons (right).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val wakeLabel = when {
                    !uiState.wakeWordEnabled -> "off"
                    uiState.orbState != OrbState.STANDBY -> uiState.orbState.statusLabel.lowercase()
                    uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> "error"
                    uiState.wakeServiceStatus == WakeServiceStatus.STARTING -> "starting"
                    else -> "standby"
                }
                val dotColor = when {
                    uiState.wakeWordEnabled && uiState.wakeServiceStatus == WakeServiceStatus.ERROR -> Color(0xFFF87171)
                    !uiState.wakeWordEnabled -> palette.foreground.copy(alpha = 0.28f)
                    uiState.orbState == OrbState.SPEAKING -> Color(0xFF34D399)
                    else -> Color(0xFF38BDF8)
                }

                Row(
                    modifier = Modifier
                        .heightIn(min = 34.dp)
                        .jellyPressScale(wakeInteraction)
                        .testTag("wake_status_pill")
                        .crystalGlassCard(shape = CircleShape, emphasized = false)
                        .clickable(
                            interactionSource = wakeInteraction,
                            indication = null
                        ) {
                            haptics.toggle(!uiState.wakeWordEnabled)
                            onToggleWakeWord(!uiState.wakeWordEnabled)
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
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
                        fontWeight = FontWeight.Normal,
                        fontSize = 11.sp,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        color = if (uiState.wakeWordEnabled) Color.White.copy(alpha = 0.88f) else palette.secondary
                    )
                }

                Text(
                    text = uiState.activePersonaDisplayName.uppercase(),
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    letterSpacing = 4.6.sp,
                    color = Color.White,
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
                    // Mute / Unmute SFX icon button
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("mute_sfx_button")
                            .semantics { contentDescription = if (uiState.sfxMuted) "Unmute SFX" else "Mute SFX" }
                            .jellyPress {
                                haptics.toggle(!uiState.sfxMuted)
                                onToggleSfxMute(!uiState.sfxMuted)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .crystalGlassCard(
                                    cornerRadius = 999.dp,
                                    blurDp = uiState.glassClarityBlurDp.dp,
                                    topHighlightAlpha = if (uiState.sfxMuted) 0.40f else 0.22f
                                )
                                .then(
                                    if (uiState.sfxMuted) Modifier.border(0.75.dp, Color(0xFFF87171).copy(alpha = 0.65f), CircleShape)
                                    else Modifier
                                )
                        )
                        SpeakerIcon(
                            muted = uiState.sfxMuted,
                            color = if (uiState.sfxMuted) Color(0xFFF87171) else Color.White.copy(alpha = 0.86f),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Settings gear/cog icon button
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("settings_link")
                            .semantics { contentDescription = settingsCd }
                            .jellyPress {
                                haptics.tap()
                                onOpenSettings()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .crystalGlassCard(
                                    cornerRadius = 999.dp,
                                    blurDp = uiState.glassClarityBlurDp.dp
                                )
                        )
                        GearIcon(
                            color = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 2. Centered Fibonacci dot sphere + 3 faint concentric rings + live runtime status label below.
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                val orbSize = min(maxWidth * 0.78f, (maxHeight - 86.dp).coerceAtLeast(130.dp))
                    .coerceIn(130.dp, 310.dp)
                val showTranscript = maxHeight > 220.dp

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

                    Spacer(modifier = Modifier.height(14.dp))

                    val isAlert = uiState.transientError != null || !uiState.hasApiKey
                    val liveLabel = if (isAlert) {
                        uiState.statusText
                    } else {
                        uiState.statusText.takeIf { it.isNotBlank() }?.lowercase()
                            ?: uiState.orbState.statusLabel.lowercase()
                    }
                    Box(
                        modifier = Modifier
                            .testTag("status_line")
                            .then(
                                if (isAlert) {
                                    Modifier
                                        .crystalGlassCard(
                                            shape = CircleShape,
                                            emphasized = true,
                                            tintColor = if (uiState.transientError != null) Color(0xFFF87171) else Color(0xFF38BDF8)
                                        )
                                        .padding(horizontal = 14.dp, vertical = 6.dp)
                                } else {
                                    Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                }
                            )
                            .combinedClickable(
                                onClick = {},
                                onLongClick = {
                                    haptics.longPress()
                                    onToggleDebug()
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = liveLabel,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Normal,
                            fontSize = if (isAlert) 10.5.sp else 11.sp,
                            letterSpacing = if (isAlert) 0.8.sp else 2.2.sp,
                            color = if (isAlert) Color.White else Color.White.copy(alpha = 0.78f),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Unified crystal-glass message + reply box (shown only when transcripts exist).
                    AnimatedVisibility(
                        visible = showTranscript && (
                            !uiState.lastUserTranscript.isNullOrBlank() ||
                                !uiState.lastAssistantTranscript.isNullOrBlank()
                            ),
                        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
                        exit = fadeOut()
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .fillMaxWidth()
                                .widthIn(max = 440.dp)
                                .testTag("transcript_glass_box")
                        ) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .crystalGlassCard(
                                        cornerRadius = 20.dp,
                                        blurDp = uiState.glassClarityBlurDp.dp,
                                        topHighlightAlpha = 0.30f
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                uiState.lastUserTranscript?.let { line ->
                                    Text(
                                        text = "“$line”",
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Light,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        color = Color.White.copy(alpha = 0.65f),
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
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = Color.White,
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Bottom dock matching screenshot: Persona pill row + 5 equal-width icon tiles + single unified prompt capsule.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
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
                            modifier = Modifier.heightIn(max = 220.dp)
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

                if (!uiState.debugVisible) {
                    ScopedProgressDock(
                        event = scopedProgress,
                        onCancel = onCancelScopedTask,
                        onConfirmArtifact = onConfirmScopedDownload,
                        onOpenVerifiedLink = onTapAnswerSource,
                        onDismiss = onDismissScopedProgress
                    )
                }

                if (!uiState.debugVisible && uiState.latestAnswer == null) {
                    AnimatedVisibility(
                        visible = uiState.activeVisionResult != null,
                        enter = fadeIn() + slideInVertically { it / 2 },
                        exit = fadeOut() + slideOutVertically { it / 2 }
                    ) {
                        uiState.activeVisionResult?.let { vr ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 190.dp)
                                    .testTag("vision_result_card")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .crystalGlassCard(
                                            cornerRadius = 20.dp,
                                            blurDp = uiState.glassClarityBlurDp.dp,
                                            topHighlightAlpha = 0.30f
                                        )
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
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
                                            color = Color.White
                                        )
                                        Text(
                                            text = "close",
                                            style = JarvisStatusStyle,
                                            color = Color.White.copy(alpha = 0.72f),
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
                                            .heightIn(max = 130.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Text(
                                            text = vr.answerText,
                                            fontFamily = FontFamily.SansSerif,
                                            fontWeight = FontWeight.Light,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp,
                                            color = Color.White
                                        )
                                    }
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

                    // Quick voice-trigger strip: 5 persona pills + compact History pill (pure transparent crystal glass).
                    val glassBlur = uiState.glassClarityBlurDp.dp
                    val stripGlass = com.jarvis.assistant.ui.theme.LocalJarvisGlassTheme.current
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(stripGlass.pillSpacingDp.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Persona.entries.forEach { persona ->
                            val selected = uiState.activePersona == persona
                            val pDot = personaDotColor(persona)
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 34.dp)
                                    .testTag("persona_pill_${persona.id}")
                                    .jellyPress {
                                        haptics.confirm()
                                        onSwitchPersona(persona)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .crystalGlassCard(
                                            cornerRadius = 999.dp,
                                            blurDp = glassBlur,
                                            topHighlightAlpha = if (selected) 0.42f else 0.22f
                                        )
                                        .then(
                                            if (selected) Modifier.border(1.dp, pDot.copy(alpha = 0.85f), CircleShape)
                                            else Modifier
                                        )
                                )
                                Row(
                                    modifier = Modifier.padding(horizontal = stripGlass.pillPaddingDp.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(pDot)
                                    )
                                    Text(
                                        text = persona.label.replaceFirstChar { it.uppercase() },
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        color = if (selected) Color.White else Color.White.copy(alpha = 0.72f)
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .heightIn(min = 34.dp)
                                .testTag("persona_strip_history_pill")
                                .jellyPress {
                                    haptics.tap()
                                    historyOpen = !historyOpen
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .matchParentSize()
                                    .crystalGlassCard(
                                        cornerRadius = 999.dp,
                                        blurDp = glassBlur,
                                        topHighlightAlpha = if (historyOpen) 0.42f else 0.22f
                                    )
                                    .then(
                                        if (historyOpen) Modifier.border(1.dp, aura.badgeAccent.copy(alpha = 0.85f), CircleShape)
                                        else Modifier
                                    )
                            )
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HistoryIcon(
                                    color = if (historyOpen) aura.badgeAccent else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "History",
                                    fontFamily = FontFamily.SansSerif,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    color = if (historyOpen) Color.White else Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                    }

                    // 5 equal-width outline-icon dock tiles: Camera, Gallery, Screen, Morning, Focus.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PreviewDockTile(
                            label = "Camera",
                            emphasized = false,
                            blurDp = glassBlur,
                            testTag = "home_vision_camera",
                            onClick = onTakePhoto,
                            modifier = Modifier.weight(1f)
                        ) { tint -> CameraOutlineIcon(tint, Modifier.size(18.dp)) }

                        PreviewDockTile(
                            label = "Gallery",
                            emphasized = false,
                            blurDp = glassBlur,
                            testTag = "home_vision_gallery",
                            onClick = onPickImage,
                            modifier = Modifier.weight(1f)
                        ) { tint -> GalleryOutlineIcon(tint, Modifier.size(18.dp)) }

                        PreviewDockTile(
                            label = if (uiState.screenVisionActive) "Stop" else "Screen",
                            emphasized = uiState.screenVisionActive,
                            blurDp = glassBlur,
                            testTag = "home_vision_screen",
                            onClick = onToggleScreenVision,
                            modifier = Modifier.weight(1f)
                        ) { tint -> MonitorOutlineIcon(tint, Modifier.size(18.dp)) }

                        PreviewDockTile(
                            label = "Morning",
                            emphasized = false,
                            blurDp = glassBlur,
                            testTag = "home_routine_${morningRoutine?.id ?: "morning"}",
                            onClick = {
                                if (morningRoutine != null) onRunRoutine(morningRoutine)
                                else onSubmitCommand("good morning")
                            },
                            modifier = Modifier.weight(1f)
                        ) { tint -> SunOutlineIcon(tint, Modifier.size(18.dp)) }

                        PreviewDockTile(
                            label = "Focus",
                            emphasized = false,
                            blurDp = glassBlur,
                            testTag = "home_routine_${focusRoutine?.id ?: "focus"}",
                            onClick = {
                                if (focusRoutine != null) onRunRoutine(focusRoutine)
                                else onSubmitCommand("focus mode")
                            },
                            modifier = Modifier.weight(1f)
                        ) { tint -> TargetOutlineIcon(tint, Modifier.size(18.dp)) }
                    }
                }

                // Single unified floating bottom dock capsule using LocalJarvisGlassTheme + dock-only shape controls.
                if (!uiState.debugVisible) {
                    val glassTheme = com.jarvis.assistant.ui.theme.LocalJarvisGlassTheme.current
                    val taskRunning = uiState.taskProgress?.isRunning == true
                    val hasDraftText = commandText.isNotBlank()
                    val placeholder = when {
                        taskRunning -> "correct task or type 'bas'..."
                        else -> "ask or command... (try 'switch to venom')"
                    }
                    val dockHeightDp = (48f * glassTheme.barHeightFraction).coerceIn(42f, 72f).dp
                    val dockBottomOffsetDp = glassTheme.bottomOffsetDp.coerceIn(0f, 48f).dp
                    val dockWidthFraction = glassTheme.barWidthFraction.coerceIn(0.72f, 1.0f)

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = dockBottomOffsetDp),
                        contentAlignment = Alignment.Center
                    ) {
                        com.jarvis.assistant.ui.theme.JarvisGlassSurface(
                            isBottomDock = true,
                            modifier = Modifier
                                .fillMaxWidth(dockWidthFraction)
                                .heightIn(min = dockHeightDp)
                                .testTag("toggle_command_input")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = dockHeightDp)
                                    .padding(
                                        start = glassTheme.pillPaddingDp.coerceIn(8f, 22f).dp,
                                        end = 6.dp,
                                        top = 6.dp,
                                        bottom = 6.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (commandText.isEmpty()) {
                                Text(
                                    text = placeholder,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = Color.White.copy(alpha = 0.44f)
                                )
                            }
                            BasicTextField(
                                value = commandText,
                                onValueChange = { commandText = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontFamily = FontFamily.SansSerif,
                                    fontSize = 13.5.sp,
                                    color = Color.White
                                ),
                                cursorBrush = SolidColor(Color(0xFF38BDF8)),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        val q = commandText.trim()
                                        if (q.isNotEmpty()) {
                                            haptics.confirm()
                                            commandText = ""
                                            onSubmitCommand(q)
                                        }
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("quick_command_input")
                            )
                        }

                        if (isListeningOrSpeaking) {
                            Spacer(modifier = Modifier.width(8.dp))
                            LiveWaveformBars(
                                active = true,
                                audioLevel = uiState.audioLevel,
                                color = aura.badgeAccent,
                                modifier = Modifier.size(width = 30.dp, height = 18.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // Right-aligned circular blue-gradient Mic / Send / Stop button matching screenshot.
                        val btnBrush = if (isSessionActive && !hasDraftText) {
                            Brush.linearGradient(listOf(Color(0xFFEF4444), Color(0xFF991B1B)))
                        } else {
                            Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF1D4ED8)))
                        }
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("talk_button")
                                .semantics {
                                    contentDescription = when {
                                        hasDraftText -> "Send command"
                                        isSessionActive -> "Stop listening"
                                        else -> "Start talking"
                                    }
                                }
                                .clip(CircleShape)
                                .background(btnBrush)
                                .border(0.75.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                                .jellyPress {
                                    val q = commandText.trim()
                                    if (q.isNotEmpty()) {
                                        haptics.confirm()
                                        commandText = ""
                                        onSubmitCommand(q)
                                    } else {
                                        haptics.confirm()
                                        onOrbClick()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                hasDraftText -> SendArrowIcon(Color.White, Modifier.size(18.dp))
                                isSessionActive -> StopSquareIcon(Color.White, Modifier.size(13.dp))
                                else -> MicOutlineIcon(Color.White, Modifier.size(18.dp))
                            }
                        }
                            }
                        }
                    }
                }
            }
        }

        // Slide-up translucent History drawer with spring-based vertical stretch/slide-in (drawerStretchUp).
        AnimatedVisibility(
            visible = historyOpen,
            enter = if (uiState.elasticBounceEnabled) {
                fadeIn() + slideInVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    initialOffsetY = { it }
                ) + androidx.compose.animation.scaleIn(
                    initialScale = 0.94f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            } else {
                fadeIn() + slideInVertically(initialOffsetY = { it })
            },
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { historyOpen = false },
                contentAlignment = Alignment.BottomCenter
            ) {
                com.jarvis.assistant.ui.theme.JarvisGlassSurface(
                    isBottomDock = false,
                    emphasized = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .heightIn(max = 420.dp)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("history_bottom_sheet")
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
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
                                color = Color.White.copy(alpha = 0.72f)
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
                        val displayTurns = remember(recentTurns, uiState.lastUserTranscript, uiState.lastAssistantTranscript) {
                            if (recentTurns.isNotEmpty()) {
                                recentTurns.takeLast(12).reversed().map { it.role to it.text }
                            } else {
                                buildList {
                                    uiState.lastAssistantTranscript?.takeIf { it.isNotBlank() }?.let { add("assistant" to it) }
                                    uiState.lastUserTranscript?.takeIf { it.isNotBlank() }?.let { add("user" to it) }
                                }
                            }
                        }
                        if (displayTurns.isEmpty()) {
                            Text(
                                text = "No recent commands yet. Tap the mic or type a command below.",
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
                                displayTurns.forEach { (role, text) ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        Box(
                                            modifier = Modifier
                                                .matchParentSize()
                                                .crystalGlassCard(cornerRadius = 16.dp, blurDp = sheetBlur)
                                        )
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = role.uppercase(),
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.sp,
                                                letterSpacing = 1.3.sp,
                                                color = if (role.equals("user", true)) Color.White.copy(0.58f) else aura.badgeAccent
                                            )
                                            Text(
                                                text = text,
                                                fontFamily = FontFamily.SansSerif,
                                                fontWeight = FontWeight.Light,
                                                fontSize = 13.sp,
                                                lineHeight = 18.sp,
                                                color = Color.White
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
    }
}

private fun personaDotColor(persona: Persona): Color = when (persona) {
    Persona.JARVIS -> Color(0xFF38BDF8)
    Persona.MAYA -> Color(0xFFF472B6)
    Persona.FRIDAY -> Color(0xFF22D3EE)
    Persona.ULTRON -> Color(0xFFEF4444)
    Persona.VENOM -> Color(0xFFA855F7)
}

@Composable
private fun PreviewDockTile(
    label: String,
    emphasized: Boolean,
    blurDp: androidx.compose.ui.unit.Dp = 0.dp,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit
) {
    val haptics = LocalJarvisHaptics.current
    val tint = if (emphasized) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.86f)
    Box(
        modifier = modifier
            .heightIn(min = 58.dp)
            .testTag(testTag)
            .jellyPress {
                haptics.tap()
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .crystalGlassCard(
                    cornerRadius = 16.dp,
                    blurDp = blurDp,
                    topHighlightAlpha = if (emphasized) 0.42f else 0.22f
                )
                .then(
                    if (emphasized) Modifier.border(0.9.dp, Color(0xFF38BDF8).copy(alpha = 0.82f), RoundedCornerShape(16.dp))
                    else Modifier
                )
        )
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            icon(tint)
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = label,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 10.sp,
                maxLines = 1,
                color = if (emphasized) Color.White else Color.White.copy(alpha = 0.68f)
            )
        }
    }
}

/** Crisp outline icons drawn directly on Canvas to match the preview screenshot with zero vector bloat. */
@Composable
private fun CameraOutlineIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.4.dp.toPx()
        drawRoundRect(color, Offset(w * 0.10f, h * 0.28f), Size(w * 0.80f, h * 0.56f), CornerRadius(3.dp.toPx()), Stroke(sw))
        val top = Path().apply {
            moveTo(w * 0.34f, h * 0.28f); lineTo(w * 0.40f, h * 0.16f)
            lineTo(w * 0.60f, h * 0.16f); lineTo(w * 0.66f, h * 0.28f)
        }
        drawPath(top, color, style = Stroke(sw, join = StrokeJoin.Round))
        drawCircle(color, w * 0.16f, Offset(w * 0.50f, h * 0.56f), style = Stroke(sw))
    }
}

@Composable
private fun GalleryOutlineIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.4.dp.toPx()
        drawRoundRect(color, Offset(w * 0.12f, h * 0.14f), Size(w * 0.76f, h * 0.72f), CornerRadius(3.dp.toPx()), Stroke(sw))
        drawCircle(color, w * 0.08f, Offset(w * 0.34f, h * 0.36f), style = Stroke(sw * 0.9f))
        val mtn = Path().apply {
            moveTo(w * 0.18f, h * 0.76f); lineTo(w * 0.44f, h * 0.50f)
            lineTo(w * 0.60f, h * 0.66f); lineTo(w * 0.74f, h * 0.52f); lineTo(w * 0.84f, h * 0.76f)
        }
        drawPath(mtn, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun MonitorOutlineIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.4.dp.toPx()
        drawRoundRect(color, Offset(w * 0.10f, h * 0.16f), Size(w * 0.80f, h * 0.54f), CornerRadius(2.5.dp.toPx()), Stroke(sw))
        drawLine(color, Offset(w * 0.50f, h * 0.70f), Offset(w * 0.50f, h * 0.86f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.32f, h * 0.86f), Offset(w * 0.68f, h * 0.86f), sw, StrokeCap.Round)
    }
}

@Composable
private fun SunOutlineIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.4.dp.toPx()
        val c = Offset(w * 0.5f, h * 0.5f)
        drawCircle(color, w * 0.20f, c, style = Stroke(sw))
        for (i in 0 until 8) {
            val a = i * (PI / 4.0).toFloat()
            drawLine(
                color,
                Offset(c.x + cos(a) * w * 0.31f, c.y + sin(a) * h * 0.31f),
                Offset(c.x + cos(a) * w * 0.43f, c.y + sin(a) * h * 0.43f),
                sw,
                StrokeCap.Round
            )
        }
    }
}

@Composable
private fun TargetOutlineIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.4.dp.toPx()
        val c = Offset(w * 0.5f, h * 0.5f)
        drawCircle(color, w * 0.38f, c, style = Stroke(sw))
        drawCircle(color, w * 0.21f, c, style = Stroke(sw))
        drawCircle(color, w * 0.06f, c)
    }
}

@Composable
private fun MicOutlineIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.6.dp.toPx()
        drawRoundRect(color, Offset(w * 0.34f, h * 0.12f), Size(w * 0.32f, h * 0.46f), CornerRadius(w * 0.16f), Stroke(sw))
        drawArc(color, 0f, 180f, false, Offset(w * 0.22f, h * 0.30f), Size(w * 0.56f, h * 0.40f), style = Stroke(sw, cap = StrokeCap.Round))
        drawLine(color, Offset(w * 0.50f, h * 0.70f), Offset(w * 0.50f, h * 0.88f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.34f, h * 0.88f), Offset(w * 0.66f, h * 0.88f), sw, StrokeCap.Round)
    }
}

@Composable
private fun SendArrowIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.8.dp.toPx()
        drawLine(color, Offset(w * 0.22f, h * 0.50f), Offset(w * 0.78f, h * 0.50f), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.56f, h * 0.26f); lineTo(w * 0.80f, h * 0.50f); lineTo(w * 0.56f, h * 0.74f)
        }
        drawPath(head, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun StopSquareIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRoundRect(color, Offset.Zero, size, CornerRadius(2.5.dp.toPx()))
    }
}

@Composable
private fun HistoryIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.4.dp.toPx()
        drawCircle(color, w * 0.36f, Offset(w * 0.5f, h * 0.5f), style = Stroke(sw))
        drawLine(color, Offset(w * 0.50f, h * 0.30f), Offset(w * 0.50f, h * 0.52f), sw, StrokeCap.Round)
        drawLine(color, Offset(w * 0.50f, h * 0.52f), Offset(w * 0.66f, h * 0.60f), sw, StrokeCap.Round)
    }
}

@Composable
private fun SpeakerIcon(muted: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height
        val speaker = Path().apply {
            moveTo(w * 0.14f, h * 0.36f); lineTo(w * 0.34f, h * 0.36f)
            lineTo(w * 0.58f, h * 0.18f); lineTo(w * 0.58f, h * 0.82f)
            lineTo(w * 0.34f, h * 0.64f); lineTo(w * 0.14f, h * 0.64f); close()
        }
        drawPath(speaker, color = color, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (muted) {
            drawLine(color, Offset(w * 0.70f, h * 0.32f), Offset(w * 0.92f, h * 0.68f), 1.5.dp.toPx(), StrokeCap.Round)
            drawLine(color, Offset(w * 0.92f, h * 0.32f), Offset(w * 0.70f, h * 0.68f), 1.5.dp.toPx(), StrokeCap.Round)
        } else {
            drawArc(color, -45f, 90f, false, Offset(w * 0.56f, h * 0.28f), Size(w * 0.26f, h * 0.44f), style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun GearIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width; val h = size.height; val sw = 1.4.dp.toPx()
        val c = Offset(w * 0.5f, h * 0.5f)
        drawCircle(color, w * 0.16f, c, style = Stroke(sw))
        drawCircle(color, w * 0.30f, c, style = Stroke(sw))
        for (i in 0 until 8) {
            val a = i * (PI / 4.0).toFloat()
            drawLine(
                color,
                Offset(c.x + cos(a) * w * 0.32f, c.y + sin(a) * h * 0.32f),
                Offset(c.x + cos(a) * w * 0.44f, c.y + sin(a) * h * 0.44f),
                sw * 1.45f,
                StrokeCap.Round
            )
        }
    }
}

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
        val barW = size.width / (bars * 2.1f)
        val gap = (size.width - bars * barW) / (bars - 1)
        val cy = size.height / 2f
        for (i in 0 until bars) {
            val wave = ((sin(t + i * 0.9f) + 1f) * 0.5f)
            val hFrac = (0.24f + wave * (0.48f + audioLevel.coerceIn(0f, 1f) * 0.28f)).coerceIn(0.20f, 0.96f)
            val barH = size.height * hFrac
            val x = i * (barW + gap)
            drawRoundRect(
                color = color.copy(alpha = 0.95f),
                topLeft = Offset(x, cy - barH / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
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
