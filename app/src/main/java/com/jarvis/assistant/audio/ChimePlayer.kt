package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** Plays minimal synthesized confirmation chimes without bundled audio files. */
object ChimePlayer {
    private const val SAMPLE_RATE = 24_000

    fun playWakeChime() {
        Thread { playToneSequence(doubleArrayOf(587.33, 880.0), 75, 0.14) }.start()
    }

    fun playCloseChime() {
        Thread { playToneSequence(doubleArrayOf(659.25, 440.0), 65, 0.10) }.start()
    }

    private fun playToneSequence(freqs: DoubleArray, toneMs: Int, gain: Double) {
        val samplesPerTone = (SAMPLE_RATE * toneMs) / 1000
        val totalSamples = samplesPerTone * freqs.size
        val pcm = ShortArray(totalSamples)
        freqs.forEachIndexed { idx, freq ->
            val offset = idx * samplesPerTone
            for (i in 0 until samplesPerTone) {
                val env = sin(PI * i / samplesPerTone)
                val wave = sin(2.0 * PI * freq * i / SAMPLE_RATE)
                pcm[offset + i] = (wave * env * gain * Short.MAX_VALUE).toInt().toShort()
            }
        }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull() ?: return
        runCatching {
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep((toneMs * freqs.size + 40).toLong())
            track.stop()
            track.release()
        }
    }
}
