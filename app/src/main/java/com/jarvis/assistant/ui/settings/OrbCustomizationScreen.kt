package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.ui.orb.JarvisOrb
import com.jarvis.assistant.ui.orb.OrbConfig
import com.jarvis.assistant.ui.orb.OrbPreset
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.orb.OrbStyle
import com.jarvis.assistant.ui.orb.ParticleShape
import com.jarvis.assistant.ui.theme.JarvisStatusStyle
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Full orb studio: live preview, per-mode style picker, colours, motion, particles, presets, battery saver. */
@Composable
fun OrbCustomizationScreen(
    config: OrbConfig,
    presets: List<OrbPreset>,
    activePersona: Persona,
    accentModeEnabled: Boolean,
    onUpdateConfig: (OrbConfig) -> Unit,
    onSavePreset: (String) -> Unit,
    onLoadPreset: (OrbPreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onResetDefault: () -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val onePx = with(LocalDensity.current) { 1.toDp() }
    var previewState by remember { mutableStateOf(OrbState.STANDBY) }
    var presetName by remember { mutableStateOf("") }
    var simulatedLevel by remember { mutableFloatStateOf(0f) }

    // Drive lively preview audio envelope when testing listening, hearing, or speaking.
    LaunchedEffect(previewState, config.batterySaver) {
        if (previewState == OrbState.STANDBY || previewState == OrbState.WAITING_FOR_REPLY || previewState == OrbState.THINKING) {
            simulatedLevel = if (previewState == OrbState.THINKING) 0.18f else 0f
            return@LaunchedEffect
        }
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val t = (now - start) / 1_000_000_000f
            val wave = when (previewState) {
                OrbState.LISTENING -> 0.28f + 0.22f * abs(sin(t * 2.1f))
                OrbState.HEARING_YOU -> 0.50f + 0.35f * abs(sin(t * 3.8f))
                OrbState.SPEAKING -> 0.42f + 0.52f * abs(sin(t * 5.2f) * sin(t * 1.9f))
                else -> 0f
            }
            simulatedLevel = wave.coerceIn(0f, 1f)
        }
    }

    val currentModeStyle = config.styleFor(previewState)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp)
        ) {
            SettingsHeader(title = "orb studio", onBack = onBack)
            HairlineDivider()

            // Pinned live preview canvas showing exact background, style, glow, and morph burst.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(236.dp)
                    .background(config.resolvedBackground()),
                contentAlignment = Alignment.Center
            ) {
                JarvisOrb(
                    state = previewState,
                    audioLevel = simulatedLevel,
                    dotColor = palette.foreground,
                    persona = activePersona,
                    accentModeEnabled = accentModeEnabled,
                    pulseEnabled = true,
                    orbConfig = config,
                    contentDescriptionText = "Live orb preview",
                    onClick = {
                        val next = OrbState.entries[(OrbState.entries.indexOf(previewState) + 1) % OrbState.entries.size]
                        previewState = next
                    },
                    modifier = Modifier.size(196.dp)
                )
                if (config.showStatusText) {
                    Text(
                        text = previewState.statusLabel,
                        style = JarvisStatusStyle,
                        color = palette.secondary,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                    )
                }
            }
            HairlineDivider()
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // State preview buttons
            SectionLabel("preview state")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OrbState.entries.forEach { state ->
                    ChipButton(
                        label = state.statusLabel,
                        selected = previewState == state,
                        testTag = "orb_preview_${state.name.lowercase()}",
                        onClick = { previewState = state }
                    )
                }
            }

            // Style assignment for selected mode (or apply to all)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionLabel("style for ${previewState.statusLabel}")
                PlainTextAction(
                    label = "apply all",
                    testTag = "orb_apply_style_all",
                    emphasized = true,
                    onClick = { onUpdateConfig(config.withStyleForAllModes(currentModeStyle)) }
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OrbStyle.entries.forEach { style ->
                    ChipButton(
                        label = style.label,
                        selected = currentModeStyle == style,
                        testTag = "orb_style_${style.name.lowercase()}",
                        onClick = { onUpdateConfig(config.withStyleForMode(previewState, style)) }
                    )
                }
            }

            HairlineDivider()
            SectionLabel("colours")
            ColorSwatchRow(
                label = "primary",
                swatches = OrbConfig.PRIMARY_SWATCHES,
                selectedHex = config.primaryColorHex,
                showAutoChip = true,
                autoSelected = config.useStyleDefaultColors,
                onSelectAuto = { onUpdateConfig(config.copy(useStyleDefaultColors = true)) },
                onSelect = { hex ->
                    onUpdateConfig(config.copy(useStyleDefaultColors = false, primaryColorHex = hex))
                },
                testTagPrefix = "orb_primary"
            )
            ColorSwatchRow(
                label = "glow",
                swatches = OrbConfig.GLOW_SWATCHES,
                selectedHex = config.glowColorHex,
                showAutoChip = true,
                autoSelected = config.useStyleDefaultColors,
                onSelectAuto = { onUpdateConfig(config.copy(useStyleDefaultColors = true)) },
                onSelect = { hex ->
                    onUpdateConfig(config.copy(useStyleDefaultColors = false, glowColorHex = hex))
                },
                testTagPrefix = "orb_glow"
            )
            ColorSwatchRow(
                label = "background",
                swatches = OrbConfig.BACKGROUND_SWATCHES,
                selectedHex = config.backgroundColorHex,
                onSelect = { hex -> onUpdateConfig(config.copy(backgroundColorHex = hex)) },
                testTagPrefix = "orb_bg"
            )

            HairlineDivider()
            SectionLabel("geometry & motion")
            LabeledSlider(
                label = "size",
                valueText = "${(config.sizeScale * 100).roundToInt()}%",
                value = config.sizeScale,
                range = 0.60f..1.25f,
                onValueChange = { onUpdateConfig(config.copy(sizeScale = it)) },
                testTag = "orb_slider_size"
            )
            LabeledSlider(
                label = "glow strength",
                valueText = "${(config.glowStrength * 100).roundToInt()}%",
                value = config.glowStrength,
                range = 0f..1f,
                onValueChange = { onUpdateConfig(config.copy(glowStrength = it)) },
                testTag = "orb_slider_glow"
            )
            LabeledSlider(
                label = "animation speed",
                valueText = "${"%.1f".format(config.animationSpeed)}x",
                value = config.animationSpeed,
                range = 0.4f..2.2f,
                onValueChange = { onUpdateConfig(config.copy(animationSpeed = it)) },
                testTag = "orb_slider_speed"
            )
            LabeledSlider(
                label = "mic reaction",
                valueText = "${"%.1f".format(config.micReactionStrength)}x",
                value = config.micReactionStrength,
                range = 0.2f..2.0f,
                onValueChange = { onUpdateConfig(config.copy(micReactionStrength = it)) },
                testTag = "orb_slider_mic_reaction"
            )
            LabeledSlider(
                label = "ring count",
                valueText = config.ringCount.toString(),
                value = config.ringCount.toFloat(),
                range = 0f..6f,
                steps = 5,
                onValueChange = { onUpdateConfig(config.copy(ringCount = it.roundToInt())) },
                testTag = "orb_slider_rings"
            )
            LabeledSlider(
                label = "particle amount",
                valueText = "${(config.particleAmount * 100).roundToInt()}%",
                value = config.particleAmount,
                range = 0.2f..1.5f,
                onValueChange = { onUpdateConfig(config.copy(particleAmount = it)) },
                testTag = "orb_slider_particles"
            )

            Text(
                text = "particle shape",
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 15.sp,
                color = palette.foreground
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ParticleShape.entries.forEach { shape ->
                    ChipButton(
                        label = shape.label,
                        selected = config.particleShape == shape,
                        testTag = "orb_shape_${shape.name.lowercase()}",
                        onClick = { onUpdateConfig(config.copy(particleShape = shape)) }
                    )
                }
            }

            ToggleRow(
                label = "rotation direction",
                description = if (config.rotateClockwise) "clockwise" else "counter-clockwise",
                checked = config.rotateClockwise,
                onCheckedChange = { onUpdateConfig(config.copy(rotateClockwise = it)) },
                testTag = "orb_toggle_direction"
            )

            HairlineDivider()
            SectionLabel("visibility & power")
            ToggleRow(
                label = "show rings",
                description = "orbital rings, ticks, and arcs",
                checked = config.showRings,
                onCheckedChange = { onUpdateConfig(config.copy(showRings = it)) },
                testTag = "orb_toggle_rings"
            )
            ToggleRow(
                label = "show particles",
                description = "dots, hearts, stars, and sparks",
                checked = config.showParticles,
                onCheckedChange = { onUpdateConfig(config.copy(showParticles = it)) },
                testTag = "orb_toggle_particles"
            )
            ToggleRow(
                label = "show status text",
                description = "display state label under orb",
                checked = config.showStatusText,
                onCheckedChange = { onUpdateConfig(config.copy(showStatusText = it)) },
                testTag = "orb_toggle_status_text"
            )
            ToggleRow(
                label = "battery saver",
                description = "lowers particles (~45%) and caps ~28 fps",
                checked = config.batterySaver,
                onCheckedChange = { onUpdateConfig(config.copy(batterySaver = it)) },
                testTag = "orb_toggle_battery_saver"
            )

            HairlineDivider()
            SectionLabel("presets")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .border(onePx, palette.hairline)
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                ) {
                    if (presetName.isEmpty()) {
                        Text(
                            text = "preset name",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Light,
                            fontSize = 14.sp,
                            color = palette.secondary
                        )
                    }
                    BasicTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        singleLine = true,
                        cursorBrush = SolidColor(palette.foreground),
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = palette.foreground
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("orb_preset_name_input")
                    )
                }
                PlainTextAction(
                    label = "save",
                    testTag = "orb_preset_save_button",
                    emphasized = true,
                    onClick = {
                        onSavePreset(presetName)
                        presetName = ""
                    }
                )
            }

            presets.forEach { preset ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlainTextAction(
                        label = preset.name,
                        testTag = "orb_preset_load_${preset.id}",
                        emphasized = true,
                        onClick = { onLoadPreset(preset) }
                    )
                    PlainTextAction(
                        label = "delete",
                        testTag = "orb_preset_delete_${preset.id}",
                        onClick = { onDeletePreset(preset.id) }
                    )
                }
            }

            HairlineDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                PlainTextAction(
                    label = "reset to default",
                    testTag = "orb_reset_default_button",
                    emphasized = true,
                    onClick = onResetDefault
                )
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}
