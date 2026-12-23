package com.jarvis.assistant.voiceauth

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/** Computes compact gain-normalized spectral/MFCC-style voiceprint embeddings purely on-device. */
object VoiceprintEngine {
    private const val FRAME_SIZE = 256
    private const val HOP_SIZE = 128
    private const val BANDS = 16
    private const val MIN_ACTIVE_RMS = 0.008 // Low floor so normal/soft speech is accepted.
    const val EMBEDDING_DIM = BANDS + 2 // 16 log-spectral bands + ZCR + spectral centroid

    /** Extracts a normalized 18-D embedding from 16 kHz mono 16-bit PCM samples. */
    fun extractEmbedding(samples: ShortArray): FloatArray? {
        if (samples.size < FRAME_SIZE * 2) return null

        // Convert to float and apply automatic RMS gain normalization.
        val normalized = FloatArray(samples.size)
        var sumSq = 0.0
        for (i in samples.indices) {
            val v = samples[i] / 32768.0
            sumSq += v * v
        }
        val rms = sqrt(sumSq / samples.size)
        if (rms < MIN_ACTIVE_RMS) return null

        val gain = (0.18 / rms).coerceIn(0.25, 16.0).toFloat()
        for (i in samples.indices) {
            normalized[i] = ((samples[i] / 32768f) * gain).coerceIn(-1f, 1f)
        }

        val accum = DoubleArray(EMBEDDING_DIM)
        var frameCount = 0
        val hann = FloatArray(FRAME_SIZE) { i ->
            (0.5 - 0.5 * cos(2.0 * PI * i / (FRAME_SIZE - 1))).toFloat()
        }
        val windowed = FloatArray(FRAME_SIZE)

        var start = 0
        while (start + FRAME_SIZE <= normalized.size && frameCount < 48) {
            var frameEnergy = 0.0
            var zcr = 0
            for (i in 0 until FRAME_SIZE) {
                val sample = normalized[start + i]
                frameEnergy += sample * sample
                if (i > 0 && ((sample >= 0f) != (normalized[start + i - 1] >= 0f))) {
                    zcr++
                }
                windowed[i] = sample * hann[i]
            }
            if (sqrt(frameEnergy / FRAME_SIZE) >= 0.025) {
                val mag = computeBandEnergies(windowed, BANDS)
                var weightedSum = 0.0
                var totalMag = 1e-6
                for (b in 0 until BANDS) {
                    val m = mag[b]
                    accum[b] += ln(1.0 + m * 12.0)
                    weightedSum += m * b
                    totalMag += m
                }
                accum[BANDS] += zcr.toDouble() / FRAME_SIZE
                accum[BANDS + 1] += (weightedSum / totalMag) / BANDS
                frameCount++
            }
            start += HOP_SIZE
        }

        if (frameCount < 2) return null
        val vec = FloatArray(EMBEDDING_DIM) { i -> (accum[i] / frameCount).toFloat() }
        return l2Normalize(vec)
    }

    /** Averages multiple enrollment embeddings into a single unit-length template. */
    fun averageTemplates(templates: List<FloatArray>): FloatArray? {
        if (templates.isEmpty()) return null
        val dim = templates.first().size
        val sum = FloatArray(dim)
        templates.forEach { t ->
            if (t.size == dim) {
                for (i in 0 until dim) sum[i] += t[i]
            }
        }
        for (i in 0 until dim) sum[i] /= templates.size
        return l2Normalize(sum)
    }

    /** Returns cosine similarity clamped to 0..1. */
    fun similarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA * normB)
        if (denom < 1e-6) return 0f
        return (dot / denom).toFloat().coerceIn(0f, 1f)
    }

    private fun computeBandEnergies(frame: FloatArray, bands: Int): DoubleArray {
        val bins = FRAME_SIZE / 2
        val halfStep = bins / bands
        val result = DoubleArray(bands)
        for (b in 0 until bands) {
            // Sample two representative frequency bins per band for fast mobile execution.
            val k1 = b * halfStep + 1
            val k2 = (k1 + halfStep / 2).coerceAtMost(bins - 1)
            result[b] = (dftMag(frame, k1) + dftMag(frame, k2)) * 0.5
        }
        return result
    }

    private fun dftMag(frame: FloatArray, k: Int): Double {
        var re = 0.0
        var im = 0.0
        val factor = -2.0 * PI * k / frame.size
        var i = 0
        while (i < frame.size) {
            val angle = factor * i
            re += frame[i] * cos(angle)
            im += frame[i] * sin(angle)
            i += 2
        }
        return sqrt(re * re + im * im) / (frame.size * 0.5)
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq).toFloat()
        if (norm < 1e-6f) return vec
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }
}
