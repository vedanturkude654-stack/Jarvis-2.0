package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.jarvis.assistant.persona.Persona
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Zero-asset synthesized persona arrival SFX engine using Android [AudioTrack] on [Dispatchers.IO].
 * Each persona has its own distinct synthesized waveform and respects the global mute toggle.
 */
class PersonaSfxEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun playForPersona(persona: Persona, muted: Boolean = false) {
        if (muted) return
        when (persona) {
            Persona.JARVIS -> playJarvisSfx()
            Persona.MAYA -> playMayaSfx()
            Persona.FRIDAY -> playFridaySfx()
            Persona.ULTRON -> playUltronSfx()
            Persona.VENOM -> playVenomSfx()
        }
    }

    /** Crisp dual-tone cyan lock-on chime (880 Hz -> 1320 Hz). */
    fun playJarvisSfx() = playAsync { synthesizeJarvis() }
    fun playJarvisSFX() = playJarvisSfx()

    /** Warm double heartbeat low pulse + soft rising shimmer chord. */
    fun playMayaSfx() = playAsync { synthesizeMaya() }
    fun playMayaSFX() = playMayaSfx()

    /** Clean sonar ping (1100 Hz sine with exponential decay). */
    fun playFridaySfx() = playAsync { synthesizeFriday() }
    fun playFridaySFX() = playFridaySfx()

    /** Gritty low-end sawtooth glitch hit with brief pitch drop. */
    fun playUltronSfx() = playAsync { synthesizeUltron() }
    fun playUltronSFX() = playUltronSfx()

    /** Deep sub-bass liquid sweep (110 Hz -> 48 Hz -> 85 Hz). */
    fun playVenomSfx() = playAsync { synthesizeVenom() }
    fun playVenomSFX() = playVenomSfx()

    private fun playAsync(builder: () -> ShortArray) {
        scope.launch {
            runCatching {
                val samples = builder()
                playPcm(samples)
            }
        }
    }

    private fun playPcm(samples: ShortArray) {
        if (samples.isEmpty()) return
        val byteSize = samples.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(byteSize)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(samples, 0, samples.size)
            track.play()
            val durationMs = (samples.size * 1000L) / SAMPLE_RATE
            Thread.sleep(durationMs + 80L)
        } finally {
            runCatching {
                track.stop()
                track.release()
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        private const val TWO_PI = 2.0 * PI

        internal fun synthesizeJarvis(): ShortArray {
            val total = (SAMPLE_RATE * 0.42).toInt()
            val out = ShortArray(total)
            val split = (SAMPLE_RATE * 0.14).toInt()
            for (i in 0 until total) {
                val t = i.toDouble() / SAMPLE_RATE
                val sample = if (i < split) {
                    val env = attackDecay(t, 0.008, 12.0)
                    (sin(TWO_PI * 880.0 * t) * 0.72 + sin(TWO_PI * 1760.0 * t) * 0.18) * env
                } else {
                    val t2 = (i - split).toDouble() / SAMPLE_RATE
                    val env = attackDecay(t2, 0.006, 9.5)
                    (sin(TWO_PI * 1320.0 * t2) * 0.78 + sin(TWO_PI * 1980.0 * t2) * 0.22) * env
                }
                out[i] = toPcm16(sample * 0.48)
            }
            return out
        }

        internal fun synthesizeMaya(): ShortArray {
            val total = (SAMPLE_RATE * 0.62).toInt()
            val out = ShortArray(total)
            for (i in 0 until total) {
                val t = i.toDouble() / SAMPLE_RATE
                // Warm double heartbeat (lub-dub)
                val beat1 = sin(TWO_PI * (92.0 - 24.0 * t) * t) * exp(-18.0 * t)
                val beat2 = if (t >= 0.16) {
                    val dt = t - 0.16
                    sin(TWO_PI * (86.0 - 22.0 * dt) * dt) * exp(-20.0 * dt) * 0.85
                } else 0.0
                // Soft rising shimmer chord
                val shimmer = if (t >= 0.14) {
                    val st = t - 0.14
                    val sEnv = attackDecay(st, 0.06, 5.2)
                    (sin(TWO_PI * 523.25 * st) * 0.28 +
                        sin(TWO_PI * 659.25 * st) * 0.24 +
                        sin(TWO_PI * 783.99 * st) * 0.18) * sEnv
                } else 0.0
                out[i] = toPcm16((beat1 * 0.62 + beat2 * 0.55 + shimmer * 0.58) * 0.55)
            }
            return out
        }

        internal fun synthesizeFriday(): ShortArray {
            val total = (SAMPLE_RATE * 0.52).toInt()
            val out = ShortArray(total)
            for (i in 0 until total) {
                val t = i.toDouble() / SAMPLE_RATE
                val env = attackDecay(t, 0.004, 6.8)
                val ping = sin(TWO_PI * 1100.0 * t) * 0.85 + sin(TWO_PI * 2200.0 * t) * 0.12
                // Faint echo ping at 210 ms
                val echo = if (t >= 0.21) {
                    val et = t - 0.21
                    sin(TWO_PI * 1100.0 * et) * attackDecay(et, 0.004, 8.5) * 0.24
                } else 0.0
                out[i] = toPcm16((ping * env + echo) * 0.48)
            }
            return out
        }

        internal fun synthesizeUltron(): ShortArray {
            val total = (SAMPLE_RATE * 0.40).toInt()
            val out = ShortArray(total)
            var phase = 0.0
            for (i in 0 until total) {
                val t = i.toDouble() / SAMPLE_RATE
                val freq = 148.0 - (72.0 * (t / 0.40)).coerceAtMost(72.0)
                phase += freq / SAMPLE_RATE
                // Gritty sawtooth + slight hard-clip + crisp glitch gate chop
                val saw = 2.0 * (phase - kotlin.math.floor(phase + 0.5))
                val glitchGate = if ((t in 0.07..0.095) || (t in 0.14..0.16)) 0.25 else 1.0
                val env = attackDecay(t, 0.003, 7.2) * glitchGate
                val sub = sin(TWO_PI * (freq * 0.5) * t) * 0.45
                val gritty = ((saw * 0.65 + sub).coerceIn(-0.92, 0.92)) * env
                out[i] = toPcm16(gritty * 0.52)
            }
            return out
        }

        internal fun synthesizeVenom(): ShortArray {
            val total = (SAMPLE_RATE * 0.58).toInt()
            val out = ShortArray(total)
            var phase = 0.0
            for (i in 0 until total) {
                val t = i.toDouble() / SAMPLE_RATE
                val p = (t / 0.58).coerceIn(0.0, 1.0)
                // Liquid sub-bass sweep: 110 Hz -> 48 Hz -> 85 Hz
                val freq = if (p < 0.55) {
                    110.0 - (62.0 * (p / 0.55))
                } else {
                    48.0 + (37.0 * ((p - 0.55) / 0.45))
                }
                phase += freq / SAMPLE_RATE
                val wobble = 1.0 + 0.12 * sin(TWO_PI * 14.0 * t)
                val env = attackDecay(t, 0.025, 3.8)
                val body = sin(TWO_PI * phase) * 0.78 + sin(TWO_PI * phase * 2.0) * 0.22 * wobble
                out[i] = toPcm16(body * env * 0.58)
            }
            return out
        }

        private fun attackDecay(t: Double, attackSec: Double, decayRate: Double): Double {
            val atk = if (t < attackSec) (t / attackSec).coerceIn(0.0, 1.0) else 1.0
            return atk * exp(-decayRate * t)
        }

        private fun toPcm16(normalized: Double): Short =
            (normalized.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
    }
}
