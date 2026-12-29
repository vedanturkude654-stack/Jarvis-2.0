package com.jarvis.assistant.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.service.JarvisUiState
import com.jarvis.assistant.ui.theme.CrystalGlassBackdrop
import com.jarvis.assistant.ui.theme.CrystalGlassInsetSection
import com.jarvis.assistant.ui.theme.CrystalHairline
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.crystalAuraColorsFor
import com.jarvis.assistant.ui.theme.jellyPress

/**
 * Full Transparent Crystal Glass Settings Screen — ALL 29+ options organized into the 5 finalized
 * inset glass card sections with 0.5.dp hairline dividers strictly inside each card, `bottom = 48.dp`
 * gesture-bar clearance, and strict zero-overlap row layout (long model names like
 * `gemini-3.5-flash-lite` display cleanly on a full-width second subtitle line without truncation).
 */
@Composable
fun SettingsScreen(
    uiState: JarvisUiState,
    onBack: () -> Unit,
    onOpenSetupGuide: () -> Unit,
    onOpenAiProvider: () -> Unit = {},
    onOpenApiKey: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onOpenPersonalities: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenRoutines: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenTaskHistory: () -> Unit,
    onOpenServiceLogs: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleCrowdMode: (Boolean) -> Unit,
    onToggleWakeLanguage: () -> Unit,
    onOpenVoiceLock: () -> Unit,
    onOpenOrbStudio: () -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onToggleLiquidGlass: (Boolean) -> Unit = {},
    onChangeGlassIntensity: (Float) -> Unit = {},
    onChangeGlassClarityBlur: (Float) -> Unit = {},
    onToggleElasticBounce: (Boolean) -> Unit = {},
    onToggleSfxMute: (Boolean) -> Unit = {},
    onToggleHapticFeedback: (Boolean) -> Unit = {},
    onTogglePersonaAccents: (Boolean) -> Unit,
    onToggleGamingMode: (Boolean) -> Unit,
    onToggleVisionMode: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit = {},
    onRequestScreenVision: () -> Unit,
    onStopScreenVision: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onToggleNotificationReader: (Boolean) -> Unit,
    onToggleOpenSearchInChrome: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onTogglePersonaHandoffs: (Boolean) -> Unit,
    onOpenBatterySettings: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val aura = crystalAuraColorsFor(uiState.activePersona)

    Box(modifier = Modifier.fillMaxSize()) {
        CrystalGlassBackdrop(persona = uiState.activePersona, auraCenterYFraction = 0.22f)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                SettingsHeader(title = "Settings", onBack = onBack)

                // (1) AI & VOICE
                CrystalGlassInsetSection(header = "1 · AI & Voice") {
                    GlassNavRow(
                        label = "AI Provider",
                        subtitle = uiState.activeAiModel.takeIf { it.isNotBlank() },
                        value = uiState.activeAiProvider.displayName,
                        testTag = "settings_ai_provider_row",
                        onClick = onOpenAiProvider
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "API Key",
                        subtitle = "Gemini Live WebSocket & fallback",
                        value = uiState.maskedApiKey,
                        testTag = "settings_api_key_row",
                        onClick = onOpenApiKey
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Voice",
                        value = uiState.selectedVoice.displayName,
                        testTag = "settings_voice_row",
                        onClick = onOpenVoicePicker
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Personalities",
                        value = uiState.activePersonaDisplayName,
                        testTag = "settings_personalities_row",
                        onClick = onOpenPersonalities
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Wake Word",
                        description = "Offline trigger detection",
                        checked = uiState.wakeWordEnabled,
                        onCheckedChange = onToggleWakeWord,
                        testTag = "settings_wake_word_switch"
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Wake Pack",
                        value = uiState.wakeLanguageMode.label,
                        testTag = "settings_wake_language_row",
                        onClick = onToggleWakeLanguage
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Voice Lock",
                        value = when {
                            uiState.voiceLockEnabled && uiState.voiceLockEnrolled -> "on"
                            uiState.voiceLockEnrolled -> "enrolled"
                            else -> "off"
                        },
                        testTag = "settings_voice_lock_row",
                        onClick = onOpenVoiceLock
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Crowd Noise Filter",
                        description = "Cuts wind, traffic & crowd chatter",
                        checked = uiState.crowdModeEnabled,
                        onCheckedChange = onToggleCrowdMode,
                        testTag = "settings_crowd_mode_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Persona Handoffs",
                        description = "Voice switch: \"Maya mode\" or \"switch to Friday\"",
                        checked = uiState.personaHandoffsEnabled,
                        onCheckedChange = onTogglePersonaHandoffs,
                        testTag = "settings_persona_handoffs_switch"
                    )
                }

                // (2) APPEARANCE & FEEL
                CrystalGlassInsetSection(header = "2 · Appearance & Feel") {
                    GlassNavRow(
                        label = "Orb Studio",
                        value = "customize",
                        testTag = "settings_orb_studio_row",
                        onClick = onOpenOrbStudio
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Theme",
                        description = if (uiState.darkTheme) "Obsidian dark (#05060A)" else "Light",
                        checked = !uiState.darkTheme,
                        onCheckedChange = { isLight -> onToggleTheme(!isLight) },
                        testTag = "settings_theme_switch"
                    )
                    CrystalHairline()
                    GlassSliderRow(
                        label = "Clear Glass Clarity",
                        valueLabel = if (uiState.glassClarityBlurDp < 0.5f) "0dp" else "${uiState.glassClarityBlurDp.toInt()}dp",
                        value = uiState.glassClarityBlurDp,
                        onValueChange = onChangeGlassClarityBlur,
                        valueRange = 0f..22f,
                        accent = aura.badgeAccent,
                        testTag = "settings_glass_clarity_slider"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Elastic Squash & Stretch",
                        description = "Spring bounce physics on taps & switches",
                        checked = uiState.elasticBounceEnabled,
                        onCheckedChange = onToggleElasticBounce,
                        testTag = "settings_elastic_bounce_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Persona Accents",
                        description = if (uiState.personaAccentsEnabled) "Dual-tone aura + arrivals" else "Neutral monochrome",
                        checked = uiState.personaAccentsEnabled,
                        onCheckedChange = onTogglePersonaAccents,
                        testTag = "settings_persona_accents_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Personality Audio SFX",
                        description = if (uiState.sfxMuted) "Muted (synced with Home top bar)" else "Unique synthesized arrival audio",
                        checked = !uiState.sfxMuted,
                        onCheckedChange = { enabled -> onToggleSfxMute(!enabled) },
                        testTag = "settings_sfx_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Haptic Feedback",
                        description = "Tactile taps, toggles & alerts",
                        checked = uiState.hapticFeedbackEnabled,
                        onCheckedChange = onToggleHapticFeedback,
                        testTag = "settings_haptic_feedback_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Liquid Glass UI",
                        description = if (uiState.liquidGlassEnabled) "Transparent optical glass" else "Classic flat",
                        checked = uiState.liquidGlassEnabled,
                        onCheckedChange = onToggleLiquidGlass,
                        testTag = "settings_liquid_glass_switch"
                    )
                    AnimatedVisibility(visible = uiState.liquidGlassEnabled) {
                        Column {
                            CrystalHairline()
                            GlassSliderRow(
                                label = "Glass Intensity",
                                valueLabel = "${(uiState.liquidGlassIntensity * 100).toInt()}%",
                                value = uiState.liquidGlassIntensity,
                                onValueChange = onChangeGlassIntensity,
                                valueRange = 0.25f..1.0f,
                                accent = aura.badgeAccent,
                                testTag = "settings_glass_intensity_slider"
                            )
                        }
                    }
                }

                // (3) AUTOMATION & MEMORY
                CrystalGlassInsetSection(header = "3 · Automation & Memory") {
                    GlassNavRow(
                        label = "Memory & Preferences",
                        value = if (!uiState.memoryLearningEnabled) "paused" else "${uiState.memoryCount} saved",
                        testTag = "settings_memory_row",
                        onClick = onOpenMemory
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Routines",
                        value = "${uiState.routineCount} workflows",
                        testTag = "settings_routines_row",
                        onClick = onOpenRoutines
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Notes",
                        value = "${uiState.notesCount} saved",
                        testTag = "settings_notes_row",
                        onClick = onOpenNotes
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Task History",
                        value = "${uiState.taskHistoryCount} runs",
                        testTag = "settings_task_history_row",
                        onClick = onOpenTaskHistory
                    )
                }

                // (4) VISION & DEVICE CONTROL
                CrystalGlassInsetSection(header = "4 · Vision & Device Control") {
                    GlassSwitchRow(
                        label = "Camera Vision",
                        description = "Send frames only during live calls",
                        checked = uiState.visionModeEnabled,
                        onCheckedChange = onToggleVisionMode,
                        testTag = "settings_vision_switch"
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Screen Vision",
                        value = if (uiState.screenVisionActive) "active" else "on demand",
                        testTag = "settings_screen_vision_row",
                        onClick = {
                            if (uiState.screenVisionActive) onStopScreenVision() else onRequestScreenVision()
                        }
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Screen Reading",
                        subtitle = "Accessibility service for phone tasks",
                        value = if (uiState.accessibilityEnabled) "on" else "turn on",
                        testTag = "settings_accessibility_row",
                        onClick = onOpenAccessibilitySettings
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Floating Jarvis Button",
                        value = if (uiState.overlayGranted) "allowed" else "allow",
                        testTag = "settings_overlay_row",
                        onClick = onRequestOverlayPermission
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Notification Access",
                        value = if (uiState.notificationListenerEnabled) "on" else "off",
                        testTag = "settings_notification_access_row",
                        onClick = onOpenNotificationSettings
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Notification Reader",
                        description = "Read on request only",
                        checked = uiState.notificationReaderEnabled,
                        onCheckedChange = onToggleNotificationReader,
                        testTag = "settings_notification_reader_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Open Search in Chrome",
                        description = if (uiState.openSearchInChrome) "Opens Google Search in Chrome" else "Keeps answers inside Jarvis",
                        checked = uiState.openSearchInChrome,
                        onCheckedChange = onToggleOpenSearchInChrome,
                        testTag = "settings_open_search_chrome_switch"
                    )
                }

                // (5) SYSTEM
                CrystalGlassInsetSection(header = "5 · System") {
                    GlassNavRow(
                        label = "Setup & Guide",
                        value = "checklist",
                        testTag = "settings_setup_guide_row",
                        onClick = onOpenSetupGuide
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "Gaming Mode",
                        description = "Ultra-short replies, lighter UI",
                        checked = uiState.gamingModeEnabled,
                        onCheckedChange = onToggleGamingMode,
                        testTag = "settings_gaming_mode_switch"
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Keep-Alive Service",
                        subtitle = "Battery optimization exemption",
                        value = if (uiState.batteryUnrestricted) "on" else "battery",
                        testTag = "settings_battery_row",
                        onClick = onOpenBatterySettings
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "Service & Logs",
                        value = if (uiState.batteryUnrestricted) "unrestricted" else "diagnostics",
                        testTag = "settings_service_logs_row",
                        onClick = onOpenServiceLogs
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "JARVIS 2.0 · CRYSTAL GLASS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    letterSpacing = 1.6.sp,
                    color = palette.foreground.copy(alpha = 0.28f),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }
        }
    }
}

@Composable
private fun GlassNavRow(
    label: String,
    value: String,
    testTag: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .testTag(testTag)
            .jellyPress {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = label,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 15.sp,
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 0.3.sp,
                    color = palette.secondary
                )
            }
        }
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 0.8.sp,
            color = palette.secondary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.wrapContentWidth()
        )
    }
}

@Composable
private fun GlassSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = label,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 15.sp,
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = palette.secondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        MonochromeSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            testTag = testTag,
            contentDescriptionText = label,
            modifier = Modifier.wrapContentWidth()
        )
    }
}

@Composable
private fun GlassSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    testTag: String
) {
    val palette = LocalJarvisPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 15.sp,
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            )
            Text(
                text = valueLabel,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                color = accent,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.wrapContentWidth()
            )
        }
        Spacer(modifier = Modifier.width(1.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = palette.foreground,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}
