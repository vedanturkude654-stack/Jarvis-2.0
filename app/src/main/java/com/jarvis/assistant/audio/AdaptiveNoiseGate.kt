package com.jarvis.assistant.audio

import kotlin.math.PI
import kotlin.math.sqrt

/**
 * Lightweight pure-Kotlin audio DSP for crowded and noisy environments (traffic, markets, trains, wind):
 * - 1-pole IIR high-pass filter (~180 Hz at 16 kHz) cutting low-frequency rumble & wind
 * - Adaptive ambient noise-floor estimator (fast drop, slow rise so speech spikes stay above the floor)
 * - Soft noise gate with hang-time so syllables and word endings never get clipped
 * - SNR wake-energy check replacing brittle fixed RMS thresholds
 */
class AdaptiveNoiseGate(
    sampleRate: Int = 16_000,
    cutoffHz: Double = 180.0
) {
    // 1-pole RC high-pass coefficient: alpha = RC / (RC + dt)
    private val hpAlpha: Double = run {
        val rc = 1.0 / (2.0 * PI * cutoffHz)
        val dt = 1.0 / sampleRate.toDouble()
        rc / (rc + dt)
    }
    private var prevInput = 0.0
    private var prevOutput = 0.0

    var noiseFloorRms: Double = INITIAL_NOISE_FLOOR
        private set
    private var lastSpeechOpenAtMs: Long = 0L

    fun reset() {
        prevInput = 0.0
        prevOutput = 0.0
        noiseFloorRms = INITIAL_NOISE_FLOOR
        lastSpeechOpenAtMs = 0L
    }

    /** Applies the high-pass filter in-place on 16-bit PCM samples and returns post-filter RMS. */
    fun processHighPassInPlace(samples: ShortArray, count: Int): Double {
        if (count <= 0) return 0.0
        var sumSq = 0.0
        for (i in 0 until count) {
            val x = samples[i].toDouble()
            val y = hpAlpha * (prevOutput + x - prevInput)
            prevInput = x
            prevOutput = y
            val clamped = y.coerceIn(-32768.0, 32767.0).toInt().toShort()
            samples[i] = clamped
            val d = clamped.toDouble()
            sumSq += d * d
        }
        return sqrt(sumSq / count)
    }

    /**
     * Filters little-endian 16-bit PCM bytes in-place, updates ambient noise floor,
     * and applies a gentle noise gate (attenuating background crowd chatter when below SNR threshold).
     * Returns pair of (filteredRms, gateOpen).
     */
    fun processPcm16Bytes(
        pcm: ByteArray,
        length: Int,
        nowMs: Long,
        crowdMode: Boolean
    ): Pair<Double, Boolean> {
        val sampleCount = length / 2
        if (sampleCount <= 0) return 0.0 to false

        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val x = ((hi shl 8) or lo).toShort().toDouble()
            val y = hpAlpha * (prevOutput + x - prevInput)
            prevInput = x
            prevOutput = y
            val filtered = y.coerceIn(-32768.0, 32767.0).toInt()
            pcm[i] = (filtered and 0xFF).toByte()
            pcm[i + 1] = ((filtered shr 8) and 0xFF).toByte()
            val d = filtered.toDouble()
            sumSq += d * d
            i += 2
        }
        val rms = sqrt(sumSq / sampleCount)
        updateNoiseFloor(rms)

        val minSpeechRms = if (crowdMode) CROWD_MIN_SPEECH_RMS else NORMAL_MIN_SPEECH_RMS
        val snrRatio = if (crowdMode) CROWD_SNR_RATIO else NORMAL_SNR_RATIO
        val threshold = maxOf(minSpeechRms, noiseFloorRms * snrRatio)
        val isAbove = rms >= threshold
        if (isAbove) {
            lastSpeechOpenAtMs = nowMs
        }
        val gateOpen = isAbove || (nowMs - lastSpeechOpenAtMs) <= HANG_TIME_MS

        if (!gateOpen && crowdMode) {
            // Softly attenuate non-speech background chunks (keep gentle comfort floor instead of hard clicks).
            var j = 0
            while (j + 1 < length) {
                val lo = pcm[j].toInt() and 0xFF
                val hi = pcm[j + 1].toInt()
                val s = ((hi shl 8) or lo).toShort().toDouble()
                val quiet = (s * ATTENUATION_FACTOR).toInt().coerceIn(-32768, 32767)
                pcm[j] = (quiet and 0xFF).toByte()
                pcm[j + 1] = ((quiet shr 8) and 0xFF).toByte()
                j += 2
            }
        }
        return rms to gateOpen
    }

    /** Updates the rolling ambient noise floor using asymmetric smoothing. */
    fun updateNoiseFloor(rms: Double) {
        if (rms <= 1.0) return
        noiseFloorRms = if (rms < noiseFloorRms) {
            // Adapt down quickly when moving from loud street to quiet room.
            noiseFloorRms * 0.85 + rms * 0.15
        } else {
            // Rise very slowly so loud user speech doesn't corrupt the ambient noise floor.
            val capDelta = minOf(rms, noiseFloorRms * 2.5)
            noiseFloorRms * 0.985 + capDelta * 0.015
        }.coerceIn(MIN_NOISE_FLOOR, MAX_NOISE_FLOOR)
    }

    /** Checks whether speech energy convincingly beats the ambient noise floor for wake triggering. */
    fun isSpeechAboveFloor(avgRms: Double, crowdMode: Boolean): Boolean {
        val minRms = if (crowdMode) CROWD_WAKE_MIN_RMS else NORMAL_WAKE_MIN_RMS
        val snr = if (crowdMode) CROWD_WAKE_SNR else NORMAL_WAKE_SNR
        return avgRms >= maxOf(minRms, noiseFloorRms * snr)
    }

    companion object {
        private const val INITIAL_NOISE_FLOOR = 60.0
        private const val MIN_NOISE_FLOOR = 20.0
        private const val MAX_NOISE_FLOOR = 2_400.0
        private const val HANG_TIME_MS = 420L
        private const val ATTENUATION_FACTOR = 0.08

        private const val NORMAL_MIN_SPEECH_RMS = 90.0
        private const val CROWD_MIN_SPEECH_RMS = 210.0
        private const val NORMAL_SNR_RATIO = 1.45
        private const val CROWD_SNR_RATIO = 1.95

        private const val NORMAL_WAKE_MIN_RMS = 55.0
        private const val CROWD_WAKE_MIN_RMS = 160.0
        private const val NORMAL_WAKE_SNR = 1.3
        private const val CROWD_WAKE_SNR = 1.65
    }
}
