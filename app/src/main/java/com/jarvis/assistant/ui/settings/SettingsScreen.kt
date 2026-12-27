package com.jarvis.assistant.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.persona.PersonalityConfig
import com.jarvis.assistant.service.JarvisUiState
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LiquidGlassBackdrop
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.LocalLiquidGlass
import com.jarvis.assistant.ui.theme.liquidGlassSurface

/** Full-screen Liquid Glass / monochrome settings list for all Jarvis feature groups. */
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
    val glass = LocalLiquidGlass.current
    val accent = if (uiState.personaAccentsEnabled) {
        Color(PersonalityConfig.specFor(uiState.activePersona).primaryColorHex)
    } else {
        Color.Unspecified
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassBackdrop(
            baseBackground = palette.background,
            accentColor = accent
        )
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
                    .padding(horizontal = if (glass.enabled) 12.dp else 0.dp)
            ) {
                SettingsHeader(title = "settings", onBack = onBack)
                HairlineDivider()

                // 0. New-user setup & complete guide
                SettingsNavRow(
                    label = "setup & guide",
                    value = "checklist",
                    testTag = "settings_setup_guide_row",
                    onClick = onOpenSetupGuide
                )
                HairlineDivider()

                // 1. Multi-Provider AI & Gemini Live API Key
                val providerSummary = buildString {
                    append(uiState.activeAiProvider.displayName)
                    if (uiState.activeAiModel.isNotBlank()) {
                        append(" · ")
                        append(uiState.activeAiModel.take(20))
                    }
                }
                SettingsNavRow("ai provider", providerSummary, "settings_ai_provider_row", onOpenAiProvider)
                SettingsNavRow("api key (gemini live)", uiState.maskedApiKey, "settings_api_key_row", onOpenApiKey)
                HairlineDivider()

                // 2. Voice & Personalities
                SettingsNavRow("voice", uiState.selectedVoice.displayName, "settings_voice_row", onOpenVoicePicker)
            SettingsNavRow(
                label = "personalities",
                value = uiState.activePersonaDisplayName,
                testTag = "settings_personalities_row",
                onClick = onOpenPersonalities
            )
            SettingsNavRow(
                label = "memory & preferences",
                value = if (!uiState.memoryLearningEnabled) "paused" else "${uiState.memoryCount} saved",
                testTag = "settings_memory_row",
                onClick = onOpenMemory
            )
            SettingsNavRow(
                label = "routines",
                value = "${uiState.routineCount} workflows",
                testTag = "settings_routines_row",
                onClick = onOpenRoutines
            )
            SettingsNavRow(
                label = "notes",
                value = "${uiState.notesCount} saved",
                testTag = "settings_notes_row",
                onClick = onOpenNotes
            )
            SettingsNavRow(
                label = "task history",
                value = "${uiState.taskHistoryCount} runs",
                testTag = "settings_task_history_row",
                onClick = onOpenTaskHistory
            )
            HairlineDivider()

            // 3. Wake Word + Crowd Noise Filter + language pack
            SettingsSwitchRow(
                label = "wake word",
                description = "offline trigger detection",
                checked = uiState.wakeWordEnabled,
                onCheckedChange = onToggleWakeWord,
                testTag = "settings_wake_word_switch"
            )
            SettingsSwitchRow(
                label = "crowd noise filter",
                description = "cuts wind, traffic & crowd chatter",
                checked = uiState.crowdModeEnabled,
                onCheckedChange = onToggleCrowdMode,
                testTag = "settings_crowd_mode_switch"
            )
            SettingsNavRow(
                label = "wake pack",
                value = uiState.wakeLanguageMode.label,
                testTag = "settings_wake_language_row",
                onClick = onToggleWakeLanguage
            )
            SettingsNavRow(
                label = "service & logs",
                value = if (uiState.batteryUnrestricted) "unrestricted" else "diagnostics",
                testTag = "settings_service_logs_row",
                onClick = onOpenServiceLogs
            )
            HairlineDivider()

            // 4. Voice Lock
            SettingsNavRow(
                label = "voice lock",
                value = if (uiState.voiceLockEnabled && uiState.voiceLockEnrolled) "on" else if (uiState.voiceLockEnrolled) "enrolled" else "off",
                testTag = "settings_voice_lock_row",
                onClick = onOpenVoiceLock
            )
            HairlineDivider()

            // 5. Theme & Accents + Orb Studio + Gaming Mode
            SettingsNavRow(
                label = "orb studio",
                value = "customize",
                testTag = "settings_orb_studio_row",
                onClick = onOpenOrbStudio
            )
            SettingsSwitchRow(
                label = "theme",
                description = if (uiState.darkTheme) "black" else "white",
                checked = !uiState.darkTheme,
                onCheckedChange = { isLight -> onToggleTheme(!isLight) },
                testTag = "settings_theme_switch"
            )
            SettingsSwitchRow(
                label = "liquid glass ui",
                description = if (uiState.liquidGlassEnabled) "frosted glass surfaces & glow" else "classic flat monochrome",
                checked = uiState.liquidGlassEnabled,
                onCheckedChange = onToggleLiquidGlass,
                testTag = "settings_liquid_glass_switch"
            )
            AnimatedVisibility(visible = uiState.liquidGlassEnabled) {
                val tierLabel = when {
                    uiState.liquidGlassIntensity < 0.45f -> "subtle"
                    uiState.liquidGlassIntensity < 0.80f -> "balanced"
                    else -> "vivid"
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "glass intensity",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 14.sp,
                            color = palette.secondary
                        )
                        Text(
                            text = "$tierLabel · ${(uiState.liquidGlassIntensity * 100).toInt()}%",
                            style = JarvisStatusStyle,
                            color = palette.foreground
                        )
                    }
                    Slider(
                        value = uiState.liquidGlassIntensity,
                        onValueChange = onChangeGlassIntensity,
                        valueRange = 0.25f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.foreground,
                            activeTrackColor = palette.foreground,
                            inactiveTrackColor = palette.hairline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_glass_intensity_slider")
                    )
                }
            }
            SettingsSwitchRow(
                label = "haptic feedback",
                description = "tactile taps, toggles & alerts",
                checked = uiState.hapticFeedbackEnabled,
                onCheckedChange = onToggleHapticFeedback,
                testTag = "settings_haptic_feedback_switch"
            )
            SettingsSwitchRow(
                label = "persona accents",
                description = if (uiState.personaAccentsEnabled) "orb colours + arrivals" else "strict monochrome",
                checked = uiState.personaAccentsEnabled,
                onCheckedChange = onTogglePersonaAccents,
                testTag = "settings_persona_accents_switch"
            )
            SettingsSwitchRow(
                label = "gaming mode",
                description = "ultra-short replies, lighter ui",
                checked = uiState.gamingModeEnabled,
                onCheckedChange = onToggleGamingMode,
                testTag = "settings_gaming_mode_switch"
            )
            HairlineDivider()

            // 6. Screen & Image Vision (on demand only) + Notifications
            SettingsSwitchRow(
                label = "camera vision",
                description = "send frames only during live calls",
                checked = uiState.visionModeEnabled,
                onCheckedChange = onToggleVisionMode,
                testTag = "settings_vision_switch"
            )
            SettingsNavRow(
                label = "screen reading & phone control",
                value = if (uiState.accessibilityEnabled) "on" else "turn on",
                testTag = "settings_accessibility_row",
                onClick = onOpenAccessibilitySettings
            )
            SettingsNavRow(
                label = "screen vision",
                value = if (uiState.screenVisionActive) "active (tap to stop)" else "on demand",
                testTag = "settings_screen_vision_row",
                onClick = {
                    if (uiState.screenVisionActive) onStopScreenVision() else onRequestScreenVision()
                }
            )
            SettingsNavRow(
                label = "floating jarvis button",
                value = if (uiState.overlayGranted) "allowed" else "allow overlay",
                testTag = "settings_overlay_row",
                onClick = onRequestOverlayPermission
            )
            SettingsNavRow(
                label = "notification access",
                value = if (uiState.notificationListenerEnabled) "on" else "off",
                testTag = "settings_notification_access_row",
                onClick = onOpenNotificationSettings
            )
            SettingsSwitchRow(
                label = "notification reader",
                description = "read on request only",
                checked = uiState.notificationReaderEnabled,
                onCheckedChange = onToggleNotificationReader,
                testTag = "settings_notification_reader_switch"
            )
            HairlineDivider()

            // 7. Search preference
            SettingsSwitchRow(
                label = "open search in chrome",
                description = if (uiState.openSearchInChrome) "opens Google Search results in Chrome" else "keeps answers inside Jarvis only",
                checked = uiState.openSearchInChrome,
                onCheckedChange = onToggleOpenSearchInChrome,
                testTag = "settings_open_search_chrome_switch"
            )
            HairlineDivider()

            // 8. Persona Handoffs
            SettingsSwitchRow(
                label = "persona handoffs",
                description = "voice switch: say \"send <name>\" or \"activate <name>\"",
                checked = uiState.personaHandoffsEnabled,
                onCheckedChange = onTogglePersonaHandoffs,
                testTag = "settings_persona_handoffs_switch"
            )
            HairlineDivider()

            SettingsNavRow("keep-alive", "battery", "settings_battery_row", onOpenBatterySettings)
            HairlineDivider()
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
    }
}

@Composable
private fun SettingsNavRow(
    label: String,
    value: String,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    val haptics = LocalJarvisHaptics.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (glass.enabled) 4.dp else 0.dp)
            .heightIn(min = 60.dp)
            .testTag(testTag)
            .then(
                if (glass.enabled) {
                    Modifier.liquidGlassSurface(shape = RoundedCornerShape(16.dp))
                } else {
                    Modifier
                }
            )
            .clickable {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Light,
            fontSize = 17.sp,
            color = palette.foreground
        )
        Text(
            text = value,
            style = JarvisStatusStyle,
            color = palette.secondary
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val palette = LocalJarvisPalette.current
    val glass = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (glass.enabled) 4.dp else 0.dp)
            .heightIn(min = 66.dp)
            .then(
                if (glass.enabled) {
                    Modifier.liquidGlassSurface(shape = RoundedCornerShape(16.dp))
                } else {
                    Modifier
                }
            )
            .padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 17.sp,
                color = palette.foreground
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 13.sp,
                color = palette.secondary
            )
        }
        MonochromeSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            testTag = testTag,
            contentDescriptionText = label
        )
    }
}
