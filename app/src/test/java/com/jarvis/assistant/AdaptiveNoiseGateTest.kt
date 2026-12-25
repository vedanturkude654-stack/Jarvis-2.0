package com.jarvis.assistant

import com.jarvis.assistant.audio.AdaptiveNoiseGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class AdaptiveNoiseGateTest {

    @Test
    fun highPassFilterAttenuatesLowFrequencyRumbleMoreThanSpeechBand() {
        val sampleRate = 16_000
        val count = 1_600

        // 50 Hz low rumble (traffic/wind/bus engine)
        val rumble = ShortArray(count) { i ->
            (10_000.0 * sin(2.0 * PI * 50.0 * i / sampleRate)).toInt().toShort()
        }
        // 1000 Hz voice-band tone
        val voice = ShortArray(count) { i ->
            (10_000.0 * sin(2.0 * PI * 1000.0 * i / sampleRate)).toInt().toShort()
        }

        val gateRumble = AdaptiveNoiseGate(sampleRate)
        val rumbleOut = gateRumble.processHighPassInPlace(rumble, count)

        val gateVoice = AdaptiveNoiseGate(sampleRate)
        val voiceOut = gateVoice.processHighPassInPlace(voice, count)

        assertTrue("Expected voice band ($voiceOut) much louder than 50Hz rumble ($rumbleOut)", voiceOut > rumbleOut * 2.0)
    }

    @Test
    fun adaptiveFloorRejectsSteadyCrowdButPassesLoudSpeech() {
        val gate = AdaptiveNoiseGate(16_000)
        // Simulate sustained loud crowd ambient RMS = 500
        repeat(150) { gate.updateNoiseFloor(500.0) }
        assertTrue(gate.noiseFloorRms > 300.0)

        // Ambient crowd level itself should NOT trigger wake
        assertFalse(gate.isSpeechAboveFloor(500.0, crowdMode = true))

        // Close-range user speech well above crowd floor SHOULD trigger wake
        assertTrue(gate.isSpeechAboveFloor(1200.0, crowdMode = true))
    }

    @Test
    fun crowdGateAttenuatesQuietNoiseFramesAndOpensForSpeech() {
        val gate = AdaptiveNoiseGate(16_000)
        val quiet = ByteArray(640) { i -> if (i % 2 == 0) 40 else 0 }
        val (_, quietOpen) = gate.processPcm16Bytes(quiet, quiet.size, nowMs = 1_000L, crowdMode = true)
        assertFalse(quietOpen)

        val loudSamples = ShortArray(320) { i ->
            (8_000.0 * sin(2.0 * PI * 900.0 * i / 16_000.0)).toInt().toShort()
        }
        val loudBytes = ByteArray(640)
        for (i in loudSamples.indices) {
            loudBytes[i * 2] = (loudSamples[i].toInt() and 0xFF).toByte()
            loudBytes[i * 2 + 1] = ((loudSamples[i].toInt() shr 8) and 0xFF).toByte()
        }
        val (_, loudOpen) = gate.processPcm16Bytes(loudBytes, loudBytes.size, nowMs = 1_100L, crowdMode = true)
        assertTrue(loudOpen)
        assertEquals(640, loudBytes.size)
    }
}
