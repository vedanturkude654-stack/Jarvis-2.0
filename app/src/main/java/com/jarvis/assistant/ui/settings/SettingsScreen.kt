package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.service.JarvisUiState
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Full-screen monochrome settings list with 1px hairlines for all 8 Jarvis feature groups. */
@Composable
fun SettingsScreen(
    uiState: JarvisUiState,
    onBack: () -> Unit,
    onOpenApiKey: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleWakeLanguage: () -> Unit,
    onOpenVoiceLock: () -> Unit,
    onOpenOrbStudio: () -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onTogglePersonaAccents: (Boolean) -> Unit,
    onToggleGamingMode: (Boolean) -> Unit,
    onToggleVisionMode: (Boolean) -> Unit,
    onRequestScreenShare: () -> Unit,
    onToggleNotificationReader: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenPhoneControl: () -> Unit,
    onTogglePersonaHandoffs: (Boolean) -> Unit,
    onOpenBatterySettings: () -> Unit
) {
    val palette = LocalJarvisPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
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
            HairlineDivider()

            // 1. API Key
            SettingsNavRow("api key", uiState.maskedApiKey, "settings_api_key_row", onOpenApiKey)
            HairlineDivider()

            // 2. Voice
            SettingsNavRow("voice", uiState.selectedVoice.displayName, "settings_voice_row", onOpenVoicePicker)
            HairlineDivider()

            // 3. Wake Word + language pack
            SettingsSwitchRow(
                label = "wake word",
                description = "offline trigger detection",
                checked = uiState.wakeWordEnabled,
                onCheckedChange = onToggleWakeWord,
                testTag = "settings_wake_word_switch"
            )
            SettingsNavRow(
                label = "wake pack",
                value = uiState.wakeLanguageMode.label,
                testTag = "settings_wake_language_row",
                onClick = onToggleWakeLanguage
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

            // 6. Vision & Notifications
            SettingsSwitchRow(
                label = "camera vision",
                description = "send frames only during live calls",
                checked = uiState.visionModeEnabled,
                onCheckedChange = onToggleVisionMode,
                testTag = "settings_vision_switch"
            )
            SettingsNavRow(
                label = "screen share",
                value = "capture",
                testTag = "settings_screen_share_row",
                onClick = onRequestScreenShare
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

            // 7. Phone Control
            SettingsNavRow(
                label = "phone control",
                value = if (uiState.accessibilityEnabled) "on" else "off",
                testTag = "settings_phone_control_row",
                onClick = onOpenPhoneControl
            )
            HairlineDivider()

            // 8. Persona Handoffs
            SettingsSwitchRow(
                label = "persona handoffs",
                description = "jarvis, maya, friday, ultron, venom (1500ms cooldown)",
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

@Composable
private fun SettingsNavRow(
    label: String,
    value: String,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(start = 24.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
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
