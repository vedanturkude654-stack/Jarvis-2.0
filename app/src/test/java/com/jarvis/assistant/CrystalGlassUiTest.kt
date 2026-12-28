package com.jarvis.assistant

import com.jarvis.assistant.audio.PersonaSfxEngine
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.ui.theme.CrystalGlassConfig
import com.jarvis.assistant.ui.theme.crystalAuraColorsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CrystalGlassUiTest {

    @Test
    fun synthesizesFiveNonSilentUniquePersonaSfxWaveforms() {
        val waves = mapOf(
            Persona.JARVIS to PersonaSfxEngine.synthesizeJarvis(),
            Persona.MAYA to PersonaSfxEngine.synthesizeMaya(),
            Persona.FRIDAY to PersonaSfxEngine.synthesizeFriday(),
            Persona.ULTRON to PersonaSfxEngine.synthesizeUltron(),
            Persona.VENOM to PersonaSfxEngine.synthesizeVenom()
        )
        assertEquals(5, waves.size)
        waves.forEach { (persona, pcm) ->
            assertTrue("$persona waveform should be non-empty", pcm.size > PersonaSfxEngine.SAMPLE_RATE / 4)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("$persona waveform should be audible (peak=$peak)", peak > 1500)
        }
        // All 5 personas must produce distinct waveform durations/signatures.
        assertEquals(5, waves.values.map { it.size }.toSet().size)
    }

    @Test
    fun providesDistinctDualToneAurasForAllFivePersonas() {
        val auras = Persona.entries.map { crystalAuraColorsFor(it) }
        assertEquals(5, auras.size)
        assertEquals(5, auras.map { it.primary to it.secondary }.toSet().size)
    }

    @Test
    fun crystalGlassDefaultsToPureClearZeroFrostAndElasticBounceOn() {
        val defaults = CrystalGlassConfig()
        assertTrue(defaults.enabled)
        assertEquals(0f, defaults.clarityBlurDp, 1e-4f)
        assertTrue(defaults.elasticBounceEnabled)
        assertFalse(defaults.sfxMuted)
    }
}
