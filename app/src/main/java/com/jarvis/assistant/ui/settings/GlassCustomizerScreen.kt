package com.jarvis.assistant.ui.settings

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.ui.theme.CrystalGlassBackdrop
import com.jarvis.assistant.ui.theme.CrystalHairline
import com.jarvis.assistant.ui.theme.GlassCustomizerTab
import com.jarvis.assistant.ui.theme.GlassDockConfig
import com.jarvis.assistant.ui.theme.GlassDockConfigStore
import com.jarvis.assistant.ui.theme.GlassEngine
import com.jarvis.assistant.ui.theme.GlassEngineSegmentedSelector
import com.jarvis.assistant.ui.theme.GlassPreset
import com.jarvis.assistant.ui.theme.JarvisGlassSurface
import com.jarvis.assistant.ui.theme.LiquidSphereSlider
import com.jarvis.assistant.ui.theme.LocalJarvisGlassTheme
import com.jarvis.assistant.ui.theme.LocalJarvisHaptics
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import com.jarvis.assistant.ui.theme.crystalAuraColorsFor
import com.jarvis.assistant.ui.theme.jellyPress

/**
 * Unified Glassmorphic Customizer applying live to BOTH the floating bottom dock AND
 * the entire Settings section (cards, modals, dialogs, toggles, sliders).
 */
@Composable
fun GlassCustomizerScreen(
    activePersona: Persona,
    store: GlassDockConfigStore,
    onBack: () -> Unit
) {
    val glass = LocalJarvisGlassTheme.current
    val palette = LocalJarvisPalette.current
    val haptics = LocalJarvisHaptics.current
    val aura = crystalAuraColorsFor(activePersona)
    val accent = aura.badgeAccent

    val barWidthPct by remember(glass.barWidthFraction) {
        derivedStateOf { (glass.barWidthFraction * 100f).toInt() }
    }
    val barHeightPct by remember(glass.barHeightFraction) {
        derivedStateOf { (glass.barHeightFraction * 100f).toInt() }
    }
    val roundPct by remember(glass.cornerRoundnessFraction) {
        derivedStateOf { (glass.cornerRoundnessFraction * 100f).toInt() }
    }
    val tintPct by remember(glass.tintAlpha) {
        derivedStateOf { (glass.tintAlpha * 100f).toInt() }
    }
    val sheenPct by remember(glass.borderSheenAlpha) {
        derivedStateOf { (glass.borderSheenAlpha * 100f).toInt() }
    }
    val refractionPct by remember(glass.refractionStrength) {
        derivedStateOf { (glass.refractionStrength * 100f).toInt() }
    }
    val dispersionPct by remember(glass.dispersionStrength) {
        derivedStateOf { (glass.dispersionStrength * 100f).toInt() }
    }
    val dampingLabel by remember(glass.springDamping) {
        derivedStateOf { "%.2f".format(glass.springDamping) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        CrystalGlassBackdrop(persona = activePersona, auraCenterYFraction = 0.28f)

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
                SettingsHeader(title = "Glass Customizer", onBack = onBack)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Live preview card (Settings surface + miniature floating dock).
                    JarvisGlassSurface(
                        isBottomDock = false,
                        emphasized = true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "LIVE PREVIEW · ${glass.effectiveEngine().label.uppercase()}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    letterSpacing = 1.4.sp,
                                    color = accent
                                )
                                Text(
                                    text = glass.preset.label.uppercase(),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    letterSpacing = 1.2.sp,
                                    color = palette.secondary
                                )
                            }

                            // Sample Settings row reacting live to global style controls.
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Settings Card Surface",
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 14.sp,
                                        color = palette.foreground
                                    )
                                    Text(
                                        text = "Applies globally to cards, sheets & dialogs",
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = FontWeight.Light,
                                        fontSize = 11.5.sp,
                                        color = palette.secondary
                                    )
                                }
                                GlassBouncyPreviewToggle(accent = accent)
                            }

                            // Miniature floating bottom dock reflecting dock-only shape + pill controls.
                            val previewHeight = (46f * glass.barHeightFraction).coerceIn(36f, 64f).dp
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                JarvisGlassSurface(
                                    isBottomDock = true,
                                    modifier = Modifier
                                        .fillMaxWidth(glass.barWidthFraction.coerceIn(0.72f, 1.0f))
                                        .height(previewHeight)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = glass.pillPaddingDp.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(glass.pillSpacingDp.dp)
                                    ) {
                                        Text(
                                            text = "ask or command...",
                                            fontFamily = FontFamily.SansSerif,
                                            fontSize = 12.sp,
                                            color = palette.foreground.copy(alpha = 0.56f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(listOf(accent, Color(0xFF1D4ED8)))
                                                )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 1. Engine Segmented Selector (Lens Android 13+ / Classic Android 8+)
                    GlassEngineSegmentedSelector(
                        selected = glass.engine,
                        onSelect = { store.setEngine(it) }
                    )
                    if (glass.engine == GlassEngine.LENS && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        Text(
                            text = "This device runs Android < 13; Classic alpha-blur fallback is active automatically.",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = palette.secondary,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }

                    // 2. Horizontal Preset Pills (Original, Soft, Crystal, Frosted)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(glass.pillSpacingDp.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GlassPreset.entries.forEach { preset ->
                            val selected = glass.preset == preset
                            JarvisGlassSurface(
                                isBottomDock = true,
                                emphasized = selected,
                                tintColor = if (selected) accent else Color.Unspecified,
                                maxCornerDp = 22f,
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("glass_preset_${preset.id}")
                                    .jellyPress {
                                        haptics.confirm()
                                        store.selectPreset(preset)
                                    }
                            ) {
                                Text(
                                    text = preset.label,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    fontSize = 12.5.sp,
                                    color = if (selected) palette.foreground else palette.secondary,
                                    modifier = Modifier.padding(
                                        horizontal = glass.pillPaddingDp.dp,
                                        vertical = 10.dp
                                    )
                                )
                            }
                        }
                    }

                    // 3. Sub-tab Bar (Shape, Material, Lens, Pill)
                    JarvisGlassSurface(
                        isBottomDock = true,
                        maxCornerDp = 22f,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            GlassCustomizerTab.entries.forEach { tab ->
                                val active = glass.activeTab == tab
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 38.dp)
                                        .testTag("glass_tab_${tab.id}")
                                        .jellyPress {
                                            haptics.tap()
                                            store.setActiveTab(tab)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (active) {
                                        JarvisGlassSurface(
                                            isBottomDock = true,
                                            emphasized = true,
                                            tintColor = accent,
                                            maxCornerDp = 18f,
                                            modifier = Modifier.matchParentSize()
                                        ) {}
                                    }
                                    Text(
                                        text = tab.label,
                                        fontFamily = FontFamily.SansSerif,
                                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                                        fontSize = 12.sp,
                                        color = if (active) palette.foreground else palette.secondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // 4. Tab Controls inside unified JarvisGlassSurface card
                    JarvisGlassSurface(
                        isBottomDock = false,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AnimatedContent(
                            targetState = glass.activeTab,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "glass_customizer_tab_content"
                        ) { tab ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                when (tab) {
                                    GlassCustomizerTab.SHAPE -> {
                                        Text(
                                            text = "FLOATING DOCK ONLY",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
                                            letterSpacing = 1.4.sp,
                                            color = accent
                                        )
                                        LiquidSphereSlider(
                                            label = "Bar Width",
                                            value = glass.barWidthFraction,
                                            onValueChange = store::setBarWidthFraction,
                                            valueRange = GlassDockConfig.MIN_BAR_WIDTH_FRACTION..GlassDockConfig.MAX_BAR_WIDTH_FRACTION,
                                            valueLabel = "${barWidthPct}%",
                                            accent = accent,
                                            testTag = "glass_bar_width_slider"
                                        )
                                        LiquidSphereSlider(
                                            label = "Bar Height",
                                            value = glass.barHeightFraction,
                                            onValueChange = store::setBarHeightFraction,
                                            valueRange = GlassDockConfig.MIN_BAR_HEIGHT_FRACTION..GlassDockConfig.MAX_BAR_HEIGHT_FRACTION,
                                            valueLabel = "${barHeightPct}%",
                                            accent = accent,
                                            testTag = "glass_bar_height_slider"
                                        )
                                        LiquidSphereSlider(
                                            label = "Bottom Offset",
                                            value = glass.bottomOffsetDp,
                                            onValueChange = store::setBottomOffsetDp,
                                            valueRange = GlassDockConfig.MIN_BOTTOM_OFFSET_DP..GlassDockConfig.MAX_BOTTOM_OFFSET_DP,
                                            valueLabel = "${glass.bottomOffsetDp.toInt()}dp",
                                            accent = accent,
                                            testTag = "glass_bottom_offset_slider"
                                        )
                                        CrystalHairline(modifier = Modifier.padding(vertical = 4.dp))
                                        Text(
                                            text = "GLOBAL (DOCK + SETTINGS)",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp,
                                            letterSpacing = 1.4.sp,
                                            color = palette.secondary
                                        )
                                        LiquidSphereSlider(
                                            label = "Corner Roundness",
                                            value = glass.cornerRoundnessFraction,
                                            onValueChange = store::setCornerRoundnessFraction,
                                            valueRange = GlassDockConfig.MIN_CORNER_ROUNDNESS..1f,
                                            valueLabel = "${roundPct}%",
                                            accent = accent,
                                            testTag = "glass_corner_roundness_slider"
                                        )
                                    }

                                    GlassCustomizerTab.MATERIAL -> {
                                        LiquidSphereSlider(
                                            label = "Blur Radius",
                                            value = glass.blurRadiusDp,
                                            onValueChange = store::setBlurRadiusDp,
                                            valueRange = 0f..GlassDockConfig.MAX_BLUR_RADIUS_DP,
                                            valueLabel = "${glass.blurRadiusDp.toInt()}dp",
                                            accent = accent,
                                            testTag = "glass_blur_slider"
                                        )
                                        LiquidSphereSlider(
                                            label = "Tint Alpha",
                                            value = glass.tintAlpha,
                                            onValueChange = store::setTintAlpha,
                                            valueRange = GlassDockConfig.MIN_TINT_ALPHA..GlassDockConfig.MAX_TINT_ALPHA,
                                            valueLabel = "${tintPct}%",
                                            accent = accent,
                                            testTag = "glass_tint_slider"
                                        )
                                        LiquidSphereSlider(
                                            label = "Border Sheen",
                                            value = glass.borderSheenAlpha,
                                            onValueChange = store::setBorderSheenAlpha,
                                            valueRange = GlassDockConfig.MIN_BORDER_SHEEN..GlassDockConfig.MAX_BORDER_SHEEN,
                                            valueLabel = "${sheenPct}%",
                                            accent = accent,
                                            testTag = "glass_sheen_slider"
                                        )
                                    }

                                    GlassCustomizerTab.LENS -> {
                                        LiquidSphereSlider(
                                            label = "Refraction",
                                            value = glass.refractionStrength,
                                            onValueChange = store::setRefractionStrength,
                                            valueRange = 0f..1f,
                                            valueLabel = "${refractionPct}%",
                                            accent = accent,
                                            testTag = "glass_refraction_slider"
                                        )
                                        LiquidSphereSlider(
                                            label = "Dispersion",
                                            value = glass.dispersionStrength,
                                            onValueChange = store::setDispersionStrength,
                                            valueRange = 0f..1f,
                                            valueLabel = "${dispersionPct}%",
                                            accent = accent,
                                            testTag = "glass_dispersion_slider"
                                        )
                                        LiquidSphereSlider(
                                            label = "Spring Damping",
                                            value = glass.springDamping,
                                            onValueChange = store::setSpringDamping,
                                            valueRange = GlassDockConfig.MIN_SPRING_DAMPING..GlassDockConfig.MAX_SPRING_DAMPING,
                                            valueLabel = dampingLabel,
                                            accent = accent,
                                            testTag = "glass_spring_damping_slider"
                                        )
                                    }

                                    GlassCustomizerTab.PILL -> {
                                        LiquidSphereSlider(
                                            label = "Pill Spacing",
                                            value = glass.pillSpacingDp,
                                            onValueChange = store::setPillSpacingDp,
                                            valueRange = GlassDockConfig.MIN_PILL_SPACING_DP..GlassDockConfig.MAX_PILL_SPACING_DP,
                                            valueLabel = "${glass.pillSpacingDp.toInt()}dp",
                                            accent = accent,
                                            testTag = "glass_pill_spacing_slider"
                                        )
                                        LiquidSphereSlider(
                                            label = "Pill Padding",
                                            value = glass.pillPaddingDp,
                                            onValueChange = store::setPillPaddingDp,
                                            valueRange = GlassDockConfig.MIN_PILL_PADDING_DP..GlassDockConfig.MAX_PILL_PADDING_DP,
                                            valueLabel = "${glass.pillPaddingDp.toInt()}dp",
                                            accent = accent,
                                            testTag = "glass_pill_padding_slider"
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 5. Reset button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        PlainTextAction(
                            label = "reset defaults",
                            testTag = "glass_reset_defaults_button",
                            onClick = {
                                haptics.confirm()
                                store.resetDefaults()
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun GlassBouncyPreviewToggle(accent: Color) {
    val checked = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
    com.jarvis.assistant.ui.theme.GlassBouncyToggle(
        checked = checked.value,
        onCheckedChange = { checked.value = it },
        testTag = "glass_preview_toggle",
        contentDescriptionText = "Preview toggle",
        accent = accent
    )
}
