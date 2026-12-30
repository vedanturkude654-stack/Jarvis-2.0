package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.os.Process
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Streams 24 kHz mono 16-bit PCM with per-personality speed/pitch and instant interruption flush. */
class PcmPlayer(
    private val onAudioLevel: (Float) -> Unit,
    private val onQueueDrained: () -> Unit
) {
    private data class Chunk(val gen: Long, val bytes: ByteArray)

    private val queue = LinkedBlockingQueue<Chunk>()
    private val running = AtomicBoolean(false)
    private val generation = AtomicLong(0L)
    private var workerThread: Thread? = null
    @Volatile private var audioTrack: AudioTrack? = null
    @Volatile private var isPlayingAudio = false
    @Volatile private var targetSpeed: Float = 1.0f
    @Volatile private var targetPitch: Float = 1.0f
    private val trackLock = Any()

    /** Updates playback speed & pitch immediately for the active personality (safe no-op if unsupported). */
    fun setVoiceParams(speed: Float, pitch: Float) {
        val safeSpeed = speed.coerceIn(0.7f, 1.4f)
        val safePitch = pitch.coerceIn(0.75f, 1.35f)
        targetSpeed = safeSpeed
        targetPitch = safePitch
        synchronized(trackLock) {
            audioTrack?.let { applyPlaybackParams(it, safeSpeed, safePitch) }
        }
    }

    private fun applyPlaybackParams(track: AudioTrack, speed: Float, pitch: Float) {
        if (kotlin.math.abs(speed - 1.0f) < 0.01f && kotlin.math.abs(pitch - 1.0f) < 0.01f) {
            return
        }
        runCatching {
            val params = PlaybackParams()
                .setSpeed(speed)
                .setPitch(pitch)
            track.playbackParams = params
        }
    }

    /** Ensures AudioTrack remains active and playing (e.g., right after launching another app). */
    fun ensureActive() {
        if (!running.get()) return
        synchronized(trackLock) {
            val track = audioTrack ?: createTrack().also { audioTrack = it }
            if (track != null && track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                runCatching { track.play() }
            }
        }
    }

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val track = createTrack()
        audioTrack = track
        if (track != null) {
            applyPlaybackParams(track, targetSpeed, targetPitch)
            runCatching { track.play() }
        }

        workerThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var idleSinceMs = 0L
            while (running.get()) {
                val chunk = queue.poll(40, TimeUnit.MILLISECONDS)
                if (chunk == null) {
                    if (isPlayingAudio) {
                        val now = System.currentTimeMillis()
                        if (idleSinceMs == 0L) {
                            idleSinceMs = now
                        } else if (now - idleSinceMs >= DRAIN_NOTIFY_DELAY_MS) {
                            isPlayingAudio = false
                            onAudioLevel(0f)
                            onQueueDrained()
                        }
                    }
                    continue
                }
                idleSinceMs = 0L
                if (chunk.gen != generation.get()) continue

                isPlayingAudio = true
                onAudioLevel(MicRecorder.computeRmsLevel(chunk.bytes))
                synchronized(trackLock) {
                    val activeTrack = audioTrack
                    if (activeTrack != null && chunk.gen == generation.get()) {
                        if (activeTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                            runCatching { activeTrack.play() }
                        }
                        activeTrack.write(chunk.bytes, 0, chunk.bytes.size, AudioTrack.WRITE_BLOCKING)
                    }
                }
            }
        }, "jarvis-pcm-player").apply { start() }
    }

    fun enqueue(pcmBytes: ByteArray) {
        if (!running.get() || pcmBytes.isEmpty()) return
        queue.offer(Chunk(generation.get(), pcmBytes))
    }

    /** Strictly calls pause() + flush() on interrupted: true so chunks never overlap or pitch-shift. */
    fun interrupt() {
        generation.incrementAndGet()
        queue.clear()
        isPlayingAudio = false
        onAudioLevel(0f)
        synchronized(trackLock) {
            audioTrack?.let { track ->
                runCatching {
                    track.pause()
                    track.flush()
                }
            }
        }
    }

    fun hasPendingAudio(): Boolean = isPlayingAudio || queue.isNotEmpty()

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        generation.incrementAndGet()
        queue.clear()
        isPlayingAudio = false
        val thread = workerThread
        workerThread = null
        synchronized(trackLock) {
            audioTrack?.let { track ->
                runCatching {
                    track.pause()
                    track.flush()
                    track.stop()
                    track.release()
                }
            }
            audioTrack = null
        }
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(350) }
        }
        onAudioLevel(0f)
    }

    private fun createTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(maxOf(minBuf * 2, 4800))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
        }.getOrNull()
    }

    companion object {
        const val SAMPLE_RATE = 24_000
        private const val DRAIN_NOTIFY_DELAY_MS = 220L
    }
}
