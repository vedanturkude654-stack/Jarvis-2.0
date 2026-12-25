package com.jarvis.assistant.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono 16-bit PCM in 20 ms chunks with hardware AEC/NS,
 * disables AGC in crowded mode (so background voices aren't boosted),
 * and runs AdaptiveNoiseGate (high-pass rumble filter + adaptive soft noise gate).
 */
class MicRecorder(
    private val crowdModeProvider: () -> Boolean = { true },
    private val onPcmChunk: (chunk: ByteArray, level: Float) -> Unit,
    private val onError: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null
    @Volatile private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var gainControl: AutomaticGainControl? = null
    private val noiseGate = AdaptiveNoiseGate(SAMPLE_RATE)

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        noiseGate.reset()

        val crowdMode = crowdModeProvider()
        val recorder = createRecorderWithFallback(crowdMode)
        if (recorder == null) {
            running.set(false)
            onError("mic unavailable")
            return false
        }

        audioRecord = recorder
        attachEffects(recorder.audioSessionId, crowdMode)

        return try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                releaseInternal()
                running.set(false)
                onError("mic busy")
                return false
            }

            workerThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                val buffer = ByteArray(CHUNK_BYTES)
                val startedAtMs = System.currentTimeMillis()
                try {
                    while (running.get()) {
                        val read = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                        if (read > 0) {
                            val now = System.currentTimeMillis()
                            if (now - startedAtMs < STARTUP_MUTE_MS) continue
                            val chunk = if (read == buffer.size) buffer.copyOf() else buffer.copyOf(read)
                            val (filteredRms, gateOpen) = noiseGate.processPcm16Bytes(
                                pcm = chunk,
                                length = chunk.size,
                                nowMs = now,
                                crowdMode = crowdModeProvider()
                            )
                            val level = if (gateOpen) {
                                ((filteredRms / 32768.0) * 4.5).toFloat().coerceIn(0f, 1f)
                            } else {
                                ((filteredRms / 32768.0) * 1.2).toFloat().coerceIn(0f, 0.06f)
                            }
                            onPcmChunk(chunk, level)
                        } else if (read < 0) {
                            onError("mic read error")
                            break
                        }
                    }
                } finally {
                    releaseInternal()
                }
            }, "jarvis-mic-recorder").apply { start() }
            true
        } catch (_: SecurityException) {
            releaseInternal()
            running.set(false)
            onError("mic permission denied")
            false
        } catch (_: Exception) {
            releaseInternal()
            running.set(false)
            onError("mic failed")
            false
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) {
            releaseInternal()
            return
        }
        val thread = workerThread
        workerThread = null
        runCatching { audioRecord?.stop() }
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(350) }
        }
        releaseInternal()
    }

    @SuppressLint("MissingPermission")
    private fun createRecorderWithFallback(crowdMode: Boolean): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val bufSize = maxOf(minBuf * 2, CHUNK_BYTES * 8)

        val sources = if (crowdMode) {
            // VOICE_COMMUNICATION invokes strongest OEM hardware beamforming & dual-mic noise suppression.
            intArrayOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC
            )
        } else {
            intArrayOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC
            )
        }
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            candidate?.release()
        }
        return null
    }

    private fun attachEffects(sessionId: Int, crowdMode: Boolean) {
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        }
        if (AutomaticGainControl.isAvailable()) {
            // Disable AGC in crowded mode so Android doesn't amplify distant crowd voices between sentences.
            gainControl = runCatching {
                AutomaticGainControl.create(sessionId)?.apply { enabled = !crowdMode }
            }.getOrNull()
        }
    }

    private fun releaseInternal() {
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { gainControl?.release() }
        gainControl = null
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK_BYTES = 640 // 20 ms at 16 kHz mono 16-bit PCM
        const val STARTUP_MUTE_MS = 180L

        fun computeRmsLevel(pcm16: ByteArray): Float {
            if (pcm16.size < 2) return 0f
            var sum = 0.0
            val samples = pcm16.size / 2
            var i = 0
            while (i + 1 < pcm16.size) {
                val lo = pcm16[i].toInt() and 0xFF
                val hi = pcm16[i + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toDouble() / 32768.0
                sum += sample * sample
                i += 2
            }
            val rms = sqrt(sum / samples)
            return (rms * 4.5).toFloat().coerceIn(0f, 1f)
        }
    }
}
