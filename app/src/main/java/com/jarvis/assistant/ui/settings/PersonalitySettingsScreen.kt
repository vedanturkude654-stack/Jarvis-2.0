package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.persona.PersonalityProfile
import com.jarvis.assistant.persona.ReplyLength
import com.jarvis.assistant.ui.orb.OrbConfig
import com.jarvis.assistant.ui.orb.OrbStyle
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

/** Full customization screen for all 5 personalities, default selector, one-tap switch, and voice test. */
@Composable
fun PersonalitySettingsScreen(
    profiles: Map<Persona, PersonalityProfile>,
    activePersona: Persona,
    defaultPersona: Persona,
    playingVoice: VoiceOption?,
    previewError: String?,
    onSwitchNow: (Persona) -> Unit,
    onSetDefault: (Persona) -> Unit,
    onSaveProfile: (PersonalityProfile) -> Unit,
    onResetProfile: (Persona) -> PersonalityProfile,
    onTestVoice: (PersonalityProfile) -> Unit,
    onPlaySfx: (Persona) -> Unit = {},
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    var editingPersona by remember { mutableStateOf(activePersona) }
    var draft by remember(editingPersona) {
        mutableStateOf(profiles[editingPersona] ?: PersonalityProfile.defaultFor(editingPersona))
    }
    var savedNotice by remember { mutableStateOf<String?>(null) }
    var previewToken by remember { mutableStateOf(0) }

    LaunchedEffect(editingPersona, profiles) {
        draft = profiles[editingPersona] ?: PersonalityProfile.defaultFor(editingPersona)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        com.jarvis.assistant.ui.theme.CrystalGlassBackdrop(
            persona = editingPersona,
            auraCenterYFraction = 0.25f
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
            ) {
                SettingsHeader(title = "personalities", onBack = onBack)

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Segmented row with colored persona dots + animated mini-orb preview + Play SFX audition.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.015f), RoundedCornerShape(22.dp))
                            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Persona.entries.forEach { persona ->
                                val pAura = com.jarvis.assistant.ui.theme.crystalAuraColorsFor(persona)
                                val pName = profiles[persona]?.displayName ?: persona.label
                                val isSelected = editingPersona == persona
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 42.dp)
                                        .testTag("personality_tab_${persona.id}")
                                        .border(
                                            0.75.dp,
                                            if (isSelected) pAura.badgeAccent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.14f),
                                            CircleShape
                                        )
                                        .background(
                                            if (isSelected) pAura.badgeAccent.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.015f),
                                            CircleShape
                                        )
                                        .clickable {
                                            editingPersona = persona
                                            previewToken++
                                            savedNotice = null
                                        }
                                        .padding(horizontal = 13.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .background(pAura.badgeAccent, CircleShape)
                                    )
                                    Text(
                                        text = if (persona == activePersona) "$pName *" else pName,
                                        style = JarvisStatusStyle,
                                        color = if (isSelected) palette.foreground else palette.secondary
                                    )
                                }
                            }
                        }

                        // Live animated mini-orb preview of the selected persona.
                        Box(
                            modifier = Modifier.size(132.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            com.jarvis.assistant.ui.components.PersonaOrbCanvas(
                                persona = editingPersona,
                                pulseEnabled = true,
                                modifier = Modifier.fillMaxSize()
                            )
                            com.jarvis.assistant.ui.components.PersonaArrivalOverlay(
                                persona = editingPersona,
                                triggerToken = previewToken,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Individual Play SFX audition buttons for all 5 personas.
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Persona.entries.forEach { persona ->
                                val pAura = com.jarvis.assistant.ui.theme.crystalAuraColorsFor(persona)
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 38.dp)
                                        .testTag("play_sfx_${persona.id}")
                                        .border(0.75.dp, pAura.badgeAccent.copy(alpha = 0.45f), CircleShape)
                                        .background(Color.White.copy(alpha = 0.02f), CircleShape)
                                        .clickable {
                                            editingPersona = persona
                                            previewToken++
                                            onPlaySfx(persona)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "♪ Play SFX · ${persona.label.replaceFirstChar { it.uppercase() }}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        letterSpacing = 0.8.sp,
                                        color = pAura.badgeAccent
                                    )
                                }
                            }
                        }

                        // One-tap switch and default personality controls.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .testTag("switch_personality_button")
                                    .border(onePx, palette.foreground, RoundedCornerShape(22.dp))
                                    .clickable {
                                        previewToken++
                                        onSwitchNow(editingPersona)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (activePersona == editingPersona) "active now" else "switch now",
                                    style = JarvisStatusStyle,
                                    color = palette.foreground
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .testTag("set_default_personality_button")
                                    .border(onePx, palette.hairline, RoundedCornerShape(22.dp))
                                    .clickable { onSetDefault(editingPersona) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (defaultPersona == editingPersona) "default mode" else "set as default",
                                    style = JarvisStatusStyle,
                                    color = if (defaultPersona == editingPersona) palette.foreground else palette.secondary
                                )
                            }
                        }
                    }

                    Text(
                        text = "Switch in one command (English, Hindi, or Marathi): e.g. \"Maya mode\", \"switch to Friday\", \"माया मोड\", \"फ्रायडे सुरू कर\". Wake word follows the active personality automatically.",
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.Light,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = palette.secondary
                    )

                    HairlineDivider()

                val fieldColors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.foreground,
                    unfocusedBorderColor = palette.hairline,
                    focusedTextColor = palette.foreground,
                    unfocusedTextColor = palette.foreground,
                    focusedLabelColor = palette.foreground,
                    unfocusedLabelColor = palette.secondary,
                    cursorColor = palette.foreground
                )

                OutlinedTextField(
                    value = draft.displayName,
                    onValueChange = { draft = draft.copy(displayName = it.take(24)) },
                    label = { Text("name") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personality_name_input")
                )

                OutlinedTextField(
                    value = draft.styleDescription,
                    onValueChange = { draft = draft.copy(styleDescription = it.take(280)) },
                    label = { Text("style description") },
                    minLines = 2,
                    maxLines = 4,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("personality_style_input")
                )

                Text("voice", style = JarvisStatusStyle, color = palette.secondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VoiceOption.entries.forEach { v ->
                        val selected = draft.voice == v
                        ChipItem(
                            label = v.displayName,
                            selected = selected,
                            testTag = "personality_voice_${v.voiceName.lowercase()}",
                            onClick = { draft = draft.copy(voice = v) }
                        )
                    }
                }

                Text(
                    text = "speaking speed: ${"%.2f".format(draft.speakingSpeed)}x",
                    style = JarvisStatusStyle,
                    color = palette.secondary
                )
                Slider(
                    value = draft.speakingSpeed,
                    onValueChange = { draft = draft.copy(speakingSpeed = it) },
                    valueRange = 0.6f..1.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.foreground,
                        activeTrackColor = palette.foreground,
                        inactiveTrackColor = palette.hairline
                    ),
                    modifier = Modifier.testTag("personality_speed_slider")
                )

                Text(
                    text = "pitch: ${"%.2f".format(draft.pitch)}x",
                    style = JarvisStatusStyle,
                    color = palette.secondary
                )
                Slider(
                    value = draft.pitch,
                    onValueChange = { draft = draft.copy(pitch = it) },
                    valueRange = 0.7f..1.4f,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.foreground,
                        activeTrackColor = palette.foreground,
                        inactiveTrackColor = palette.hairline
                    ),
                    modifier = Modifier.testTag("personality_pitch_slider")
                )

                Text("language", style = JarvisStatusStyle, color = palette.secondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PersonalityProfile.SUPPORTED_LANGUAGES.forEach { lang ->
                        ChipItem(
                            label = lang,
                            selected = draft.language.equals(lang, ignoreCase = true),
                            testTag = "personality_lang_$lang",
                            onClick = { draft = draft.copy(language = lang) }
                        )
                    }
                }

                Text("reply length", style = JarvisStatusStyle, color = palette.secondary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReplyLength.entries.forEach { len ->
                        ChipItem(
                            label = len.label,
                            selected = draft.replyLength == len,
                            testTag = "personality_length_${len.id}",
                            onClick = { draft = draft.copy(replyLength = len) }
                        )
                    }
                }

                Text("standby orb", style = JarvisStatusStyle, color = palette.secondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrbStyle.entries.forEach { style ->
                        ChipItem(
                            label = style.label,
                            selected = draft.orbStyle == style,
                            testTag = "personality_orb_${style.name.lowercase()}",
                            onClick = { draft = draft.copy(orbStyle = style) }
                        )
                    }
                }

                Text("listening orb", style = JarvisStatusStyle, color = palette.secondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrbStyle.entries.forEach { style ->
                        ChipItem(
                            label = style.label,
                            selected = draft.listeningStyle == style,
                            testTag = "personality_listening_orb_${style.name.lowercase()}",
                            onClick = { draft = draft.copy(listeningStyle = style) }
                        )
                    }
                }

                Text("thinking orb", style = JarvisStatusStyle, color = palette.secondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrbStyle.entries.forEach { style ->
                        ChipItem(
                            label = style.label,
                            selected = draft.thinkingStyle == style,
                            testTag = "personality_thinking_orb_${style.name.lowercase()}",
                            onClick = { draft = draft.copy(thinkingStyle = style) }
                        )
                    }
                }

                Text("speaking orb", style = JarvisStatusStyle, color = palette.secondary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OrbStyle.entries.forEach { style ->
                        ChipItem(
                            label = style.label,
                            selected = draft.speakingStyle == style,
                            testTag = "personality_speaking_orb_${style.name.lowercase()}",
                            onClick = { draft = draft.copy(speakingStyle = style) }
                        )
                    }
                }

                Text("primary colour", style = JarvisStatusStyle, color = palette.secondary)
                SwatchRow(
                    colors = OrbConfig.PRIMARY_SWATCHES,
                    selected = draft.primaryColorHex,
                    prefix = "personality_primary",
                    onSelect = { draft = draft.copy(primaryColorHex = it) }
                )

                Text("glow colour", style = JarvisStatusStyle, color = palette.secondary)
                SwatchRow(
                    colors = OrbConfig.GLOW_SWATCHES,
                    selected = draft.glowColorHex,
                    prefix = "personality_glow",
                    onSelect = { draft = draft.copy(glowColorHex = it) }
                )

                if (!previewError.isNullOrBlank()) {
                    Text(
                        text = previewError,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.foreground
                    )
                }
                if (!savedNotice.isNullOrBlank()) {
                    Text(
                        text = savedNotice!!,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = palette.foreground
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    PlainTextAction(
                        label = if (playingVoice == draft.voice) "playing..." else "test voice",
                        onClick = { onTestVoice(draft) },
                        testTag = "personality_test_voice_button",
                        emphasized = true
                    )
                    PlainTextAction(
                        label = "save",
                        onClick = {
                            onSaveProfile(draft)
                            savedNotice = "saved ${draft.displayName}"
                        },
                        testTag = "personality_save_button",
                        emphasized = true
                    )
                    PlainTextAction(
                        label = "reset default",
                        onClick = {
                            draft = onResetProfile(editingPersona)
                            savedNotice = "reset to default"
                        },
                        testTag = "personality_reset_button"
                    )
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
        }
    }
}

@Composable
private fun ChipItem(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .border(
                onePx,
                if (selected) palette.foreground else palette.hairline,
                RoundedCornerShape(24.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = JarvisStatusStyle,
            color = if (selected) palette.foreground else palette.secondary
        )
    }
}

@Composable
private fun SwatchRow(
    colors: List<Long>,
    selected: Long,
    prefix: String,
    onSelect: (Long) -> Unit
) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        colors.forEachIndexed { idx, hex ->
            val isSelected = selected == hex
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .testTag("${prefix}_$idx")
                    .semantics { contentDescription = "Select colour swatch $idx" }
                    .clickable { onSelect(hex) },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(if (isSelected) 32.dp else 26.dp)
                        .background(Color(hex), CircleShape)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) palette.foreground else palette.hairline,
                            shape = CircleShape
                        )
                )
            }
        }
    }
}
