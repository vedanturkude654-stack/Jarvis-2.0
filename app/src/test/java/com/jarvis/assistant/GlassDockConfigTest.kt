package com.jarvis.assistant

import com.jarvis.assistant.ui.theme.GlassCustomizerTab
import com.jarvis.assistant.ui.theme.GlassDockConfig
import com.jarvis.assistant.ui.theme.GlassEngine
import com.jarvis.assistant.ui.theme.GlassPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassDockConfigTest {

    @Test
    fun defaultsMatchSpec() {
        val cfg = GlassDockConfig()
        assertEquals(1.0f, cfg.barWidthFraction, 0.0001f)
        assertEquals(1.15f, cfg.barHeightFraction, 0.0001f)
        assertEquals(24f, cfg.bottomOffsetDp, 0.0001f)
        assertEquals(1.0f, cfg.cornerRoundnessFraction, 0.0001f)
        assertEquals(GlassPreset.CRYSTAL, cfg.preset)
        assertEquals(GlassCustomizerTab.SHAPE, cfg.activeTab)
    }

    @Test
    fun effectiveEngineRespectsApi33Boundary() {
        val lensCfg = GlassDockConfig(engine = GlassEngine.LENS)
        assertEquals(GlassEngine.LENS, lensCfg.effectiveEngine(sdkInt = 33))
        assertEquals(GlassEngine.LENS, lensCfg.effectiveEngine(sdkInt = 35))
        assertEquals(GlassEngine.CLASSIC, lensCfg.effectiveEngine(sdkInt = 32))
        assertEquals(GlassEngine.CLASSIC, lensCfg.effectiveEngine(sdkInt = 31))
        assertEquals(GlassEngine.CLASSIC, lensCfg.effectiveEngine(sdkInt = 26))

        val classicCfg = GlassDockConfig(engine = GlassEngine.CLASSIC)
        assertEquals(GlassEngine.CLASSIC, classicCfg.effectiveEngine(sdkInt = 35))
    }

    @Test
    fun cornerRadiiClampProperlyForCardsVsDock() {
        val sharp = GlassDockConfig(cornerRoundnessFraction = 0.0f)
        assertEquals(6f + (24f - 6f) * GlassDockConfig.MIN_CORNER_ROUNDNESS, sharp.cardCornerRadiusDp(), 0.001f)
        assertEquals(12f + (32f - 12f) * GlassDockConfig.MIN_CORNER_ROUNDNESS, sharp.dockCornerRadiusDp(), 0.001f)

        val round = GlassDockConfig(cornerRoundnessFraction = 1.0f)
        assertEquals(24f, round.cardCornerRadiusDp(), 0.001f)
        assertEquals(32f, round.dockCornerRadiusDp(), 0.001f)
        assertTrue(round.dockCornerRadiusDp() > round.cardCornerRadiusDp())
    }

    @Test
    fun presetSelectionUpdatesStyleAndPreservesDockGeometry() {
        val base = GlassDockConfig(
            barWidthFraction = 0.86f,
            barHeightFraction = 1.25f,
            bottomOffsetDp = 18f,
            cornerRoundnessFraction = 0.7f
        )
        for (preset in GlassPreset.entries) {
            val updated = base.withPreset(preset)
            assertEquals(preset, updated.preset)
            assertEquals(preset.blurRadiusDp, updated.blurRadiusDp, 0.0001f)
            assertEquals(preset.tintAlpha, updated.tintAlpha, 0.0001f)
            assertEquals(preset.borderSheenAlpha, updated.borderSheenAlpha, 0.0001f)
            assertEquals(preset.refractionStrength, updated.refractionStrength, 0.0001f)
            assertEquals(preset.dispersionStrength, updated.dispersionStrength, 0.0001f)
            assertEquals(preset.springDamping, updated.springDamping, 0.0001f)
            // Dock geometry stays untouched when switching presets.
            assertEquals(0.86f, updated.barWidthFraction, 0.0001f)
            assertEquals(1.25f, updated.barHeightFraction, 0.0001f)
            assertEquals(18f, updated.bottomOffsetDp, 0.0001f)
            assertEquals(0.7f, updated.cornerRoundnessFraction, 0.0001f)
        }
    }

    @Test
    fun enumParsingFallsBackSafely() {
        assertEquals(GlassPreset.CRYSTAL, GlassPreset.fromId("unknown"))
        assertEquals(GlassPreset.FROSTED, GlassPreset.fromId("frosted"))
        assertEquals(GlassCustomizerTab.SHAPE, GlassCustomizerTab.fromId(null))
        assertEquals(GlassCustomizerTab.LENS, GlassCustomizerTab.fromId("LENS"))
        assertEquals(GlassEngine.CLASSIC, GlassEngine.fromId("classic"))
    }
}
