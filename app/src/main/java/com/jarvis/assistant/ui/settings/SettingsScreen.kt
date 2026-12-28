package com.jarvis.assistant.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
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
 * Full Transparent Crystal Glass Settings Screen:
 * All existing options + new Crystal Glass controls organized into 5 inset rounded glass card
 * sections with uppercase headers, hairline dividers inside cards, and strict zero-overlap rows.
 * Long values (e.g. model IDs like "gemini-3.5-flash-lite") render cleanly on a second line.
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
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                SettingsHeader(title = "settings", onBack = onBack)

                // (1) AI & VOICE
                CrystalGlassInsetSection(header = "1 · ai & voice") {
                    GlassNavRow(
                        label = "ai provider",
                        subtitle = uiState.activeAiModel.takeIf { it.isNotBlank() },
                        value = uiState.activeAiProvider.displayName,
                        testTag = "settings_ai_provider_row",
                        onClick = onOpenAiProvider
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "api key (gemini live)",
                        value = uiState.maskedApiKey,
                        testTag = "settings_api_key_row",
                        onClick = onOpenApiKey
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "voice",
                        value = uiState.selectedVoice.displayName,
                        testTag = "settings_voice_row",
                        onClick = onOpenVoicePicker
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "personalities",
                        value = uiState.activePersonaDisplayName,
                        testTag = "settings_personalities_row",
                        onClick = onOpenPersonalities
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "voice lock",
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
                        label = "wake word",
                        description = "offline trigger detection",
                        checked = uiState.wakeWordEnabled,
                        onCheckedChange = onToggleWakeWord,
                        testTag = "settings_wake_word_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "crowd noise filter",
                        description = "cuts wind, traffic & crowd chatter",
                        checked = uiState.crowdModeEnabled,
                        onCheckedChange = onToggleCrowdMode,
                        testTag = "settings_crowd_mode_switch"
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "wake pack",
                        value = uiState.wakeLanguageMode.label,
                        testTag = "settings_wake_language_row",
                        onClick = onToggleWakeLanguage
                    )
                }

                // (2) APPEARANCE & FEEL
                CrystalGlassInsetSection(header = "2 · appearance & feel") {
                    GlassSwitchRow(
                        label = "theme",
                        description = if (uiState.darkTheme) "obsidian dark" else "light",
                        checked = !uiState.darkTheme,
                        onCheckedChange = { isLight -> onToggleTheme(!isLight) },
                        testTag = "settings_theme_switch"
                    )
                    CrystalHairline()
                    GlassSliderRow(
                        label = "clear glass clarity",
                        valueLabel = if (uiState.glassClarityBlurDp < 0.5f) "0 dp · pure" else "${uiState.glassClarityBlurDp.toInt()} dp blur",
                        value = uiState.glassClarityBlurDp,
                        onValueChange = onChangeGlassClarityBlur,
                        valueRange = 0f..22f,
                        accent = aura.badgeAccent,
                        testTag = "settings_glass_clarity_slider"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "elastic squash & stretch",
                        description = "spring bounce physics on taps & switches",
                        checked = uiState.elasticBounceEnabled,
                        onCheckedChange = onToggleElasticBounce,
                        testTag = "settings_elastic_bounce_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "persona switch sfx",
                        description = if (uiState.sfxMuted) "muted (synced with top bar)" else "unique synthesized arrival sound",
                        checked = !uiState.sfxMuted,
                        onCheckedChange = { enabled -> onToggleSfxMute(!enabled) },
                        testTag = "settings_sfx_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "liquid glass ui",
                        description = if (uiState.liquidGlassEnabled) "transparent glass & dual-tone aura" else "classic flat monochrome",
                        checked = uiState.liquidGlassEnabled,
                        onCheckedChange = onToggleLiquidGlass,
                        testTag = "settings_liquid_glass_switch"
                    )
                    AnimatedVisibility(visible = uiState.liquidGlassEnabled) {
                        Column {
                            CrystalHairline()
                            val tierLabel = when {
                                uiState.liquidGlassIntensity < 0.45f -> "subtle"
                                uiState.liquidGlassIntensity < 0.80f -> "balanced"
                                else -> "vivid"
                            }
                            GlassSliderRow(
                                label = "glass intensity",
                                valueLabel = "$tierLabel · ${(uiState.liquidGlassIntensity * 100).toInt()}%",
                                value = uiState.liquidGlassIntensity,
                                onValueChange = onChangeGlassIntensity,
                                valueRange = 0.25f..1.0f,
                                accent = aura.badgeAccent,
                                testTag = "settings_glass_intensity_slider"
                            )
                        }
                    }
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "haptic feedback",
                        description = "tactile taps, toggles & alerts",
                        checked = uiState.hapticFeedbackEnabled,
                        onCheckedChange = onToggleHapticFeedback,
                        testTag = "settings_haptic_feedback_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "persona accents",
                        description = if (uiState.personaAccentsEnabled) "dual-tone aura + arrivals" else "strict monochrome",
                        checked = uiState.personaAccentsEnabled,
                        onCheckedChange = onTogglePersonaAccents,
                        testTag = "settings_persona_accents_switch"
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "orb studio",
                        value = "customize",
                        testTag = "settings_orb_studio_row",
                        onClick = onOpenOrbStudio
                    )
                }

                // (3) AUTOMATION & MEMORY
                CrystalGlassInsetSection(header = "3 · automation & memory") {
                    GlassNavRow(
                        label = "memory & preferences",
                        value = if (!uiState.memoryLearningEnabled) "paused" else "${uiState.memoryCount} saved",
                        testTag = "settings_memory_row",
                        onClick = onOpenMemory
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "routines",
                        value = "${uiState.routineCount} workflows",
                        testTag = "settings_routines_row",
                        onClick = onOpenRoutines
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "notes",
                        value = "${uiState.notesCount} saved",
                        testTag = "settings_notes_row",
                        onClick = onOpenNotes
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "task history",
                        value = "${uiState.taskHistoryCount} runs",
                        testTag = "settings_task_history_row",
                        onClick = onOpenTaskHistory
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "persona handoffs",
                        description = "voice switch: \"Maya mode\" or \"switch to Friday\"",
                        checked = uiState.personaHandoffsEnabled,
                        onCheckedChange = onTogglePersonaHandoffs,
                        testTag = "settings_persona_handoffs_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "open search in chrome",
                        description = if (uiState.openSearchInChrome) "opens Google Search in Chrome" else "keeps answers inside Jarvis",
                        checked = uiState.openSearchInChrome,
                        onCheckedChange = onToggleOpenSearchInChrome,
                        testTag = "settings_open_search_chrome_switch"
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "gaming mode",
                        description = "ultra-short replies, lighter ui",
                        checked = uiState.gamingModeEnabled,
                        onCheckedChange = onToggleGamingMode,
                        testTag = "settings_gaming_mode_switch"
                    )
                }

                // (4) VISION & DEVICE CONTROL
                CrystalGlassInsetSection(header = "4 · vision & device control") {
                    GlassSwitchRow(
                        label = "camera vision",
                        description = "send frames only during live calls",
                        checked = uiState.visionModeEnabled,
                        onCheckedChange = onToggleVisionMode,
                        testTag = "settings_vision_switch"
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "screen reading & control",
                        subtitle = "accessibility service for phone tasks",
                        value = if (uiState.accessibilityEnabled) "on" else "turn on",
                        testTag = "settings_accessibility_row",
                        onClick = onOpenAccessibilitySettings
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "screen vision",
                        value = if (uiState.screenVisionActive) "active" else "on demand",
                        testTag = "settings_screen_vision_row",
                        onClick = {
                            if (uiState.screenVisionActive) onStopScreenVision() else onRequestScreenVision()
                        }
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "floating jarvis button",
                        value = if (uiState.overlayGranted) "allowed" else "allow",
                        testTag = "settings_overlay_row",
                        onClick = onRequestOverlayPermission
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "notification access",
                        value = if (uiState.notificationListenerEnabled) "on" else "off",
                        testTag = "settings_notification_access_row",
                        onClick = onOpenNotificationSettings
                    )
                    CrystalHairline()
                    GlassSwitchRow(
                        label = "notification reader",
                        description = "read on request only",
                        checked = uiState.notificationReaderEnabled,
                        onCheckedChange = onToggleNotificationReader,
                        testTag = "settings_notification_reader_switch"
                    )
                }

                // (5) SYSTEM
                CrystalGlassInsetSection(header = "5 · system") {
                    GlassNavRow(
                        label = "setup & guide",
                        value = "checklist",
                        testTag = "settings_setup_guide_row",
                        onClick = onOpenSetupGuide
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "service & logs",
                        value = if (uiState.batteryUnrestricted) "unrestricted" else "diagnostics",
                        testTag = "settings_service_logs_row",
                        onClick = onOpenServiceLogs
                    )
                    CrystalHairline()
                    GlassNavRow(
                        label = "keep-alive",
                        subtitle = "battery optimization exemption",
                        value = if (uiState.batteryUnrestricted) "on" else "battery",
                        testTag = "settings_battery_row",
                        onClick = onOpenBatterySettings
                    )
                }

                Spacer(modifier = Modifier.height(34.dp))
                Text(
                    text = "JARVIS 2.0 · CRYSTAL GLASS",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    letterSpacing = 1.6.sp,
                    color = palette.foreground.copy(alpha = 0.28f),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                Spacer(modifier = Modifier.height(24.dp))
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
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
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
                    letterSpacing = 0.4.sp,
                    color = palette.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            letterSpacing = 1.0.sp,
            color = palette.secondary,
            maxLines = 1,
            softWrap = false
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
            .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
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
        Spacer(modifier = Modifier.width(10.dp))
        MonochromeSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            testTag = testTag,
            contentDescriptionText = label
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
            .padding(horizontal = 18.dp, vertical = 10.dp)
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
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = valueLabel,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
                color = accent,
                maxLines = 1,
                softWrap = false
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = palette.foreground,
                activeTrackColor = accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            ),
            modifier = Modifier.fillMaxWidth().testTag(testTag)
        )
    }
}
