package com.jarvis.assistant.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.google.gson.JsonParser
import com.jarvis.assistant.data.WakeLanguageMode
import com.jarvis.assistant.data.WakePhrases
import com.jarvis.assistant.service.ServiceLogBuffer
import com.jarvis.assistant.voiceauth.SpeakerVoiceLock
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

/** Offline Vosk wake-word engine with AudioRecord diagnostics, cooldown guard, and voice verification. */
class WakeWordEngine(
    private val context: Context,
    private val languageModeProvider: () -> WakeLanguageMode,
    private val voiceLock: SpeakerVoiceLock,
    private val onStopped: (reason: String, shouldRetry: Boolean) -> Unit = { _, _ -> },
    private val onWakeDetected: (phrase: String, voiceVerified: Boolean) -> Unit
) {
    private val running = AtomicBoolean(false)
    @Volatile private var model: Model? = null
    @Volatile private var audioRecord: AudioRecord? = null
    @Volatile private var lastTriggerAtMs: Long = 0L
    @Volatile private var manualStop = false
    private var workerThread: Thread? = null

    @Synchronized
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        manualStop = false

        val loadedModel = model ?: run {
            ServiceLogBuffer.log("vosk", "loading offline wake model...")
            VoskModelLoader.loadModel(context).also { loaded ->
                model = loaded
                if (loaded != null) {
                    ServiceLogBuffer.log("vosk", "offline wake model ready")
                } else {
                    ServiceLogBuffer.log("vosk", "failed to load offline model")
                }
            }
        }
        if (loadedModel == null) {
            running.set(false)
            onStopped("model load failed", false)
            return false
        }

        val recorderResult = createRecorderWithFallback()
        val recorder = recorderResult.first
        if (recorder == null) {
            running.set(false)
            ServiceLogBuffer.log("audio", "AudioRecord unavailable (${recorderResult.second})")
            onStopped(recorderResult.second, true)
            return false
        }
        audioRecord = recorder
        val mode = languageModeProvider()
        ServiceLogBuffer.log("audio", "AudioRecord initialized (${recorderResult.second}, pack=${mode.label})")

        val thread = Thread({
            var recognizer: Recognizer? = null
            var stopReason = "stopped"
            var shouldRetry = false
            val ringBuffer = ShortArray(RING_SAMPLES)
            var ringPos = 0
            try {
                recognizer = Recognizer(
                    loadedModel,
                    SAMPLE_RATE.toFloat(),
                    WakePhrases.grammarFor(mode)
                )
                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    stopReason = "mic failed to start recording"
                    shouldRetry = true
                    ServiceLogBuffer.log("audio", stopReason)
                    return@Thread
                }
                ServiceLogBuffer.log("wake", "listening for Hey Jarvis (bg thread active)")

                val buffer = ShortArray(CHUNK_SAMPLES)
                while (running.get()) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        for (i in 0 until read) {
                            ringBuffer[ringPos] = buffer[i]
                            ringPos = (ringPos + 1) % RING_SAMPLES
                        }
                        val isFinal = recognizer.acceptWaveForm(buffer, read)
                        if (isFinal) {
                            val text = parseFinalText(recognizer.result)
                            val now = System.currentTimeMillis()
                            if (WakePhrases.isExactWakePhrase(text, mode) &&
                                now - lastTriggerAtMs >= COOLDOWN_MS
                            ) {
                                val ordered = unwrapRing(ringBuffer, ringPos)
                                val allowed = voiceLock.verify(ordered)
                                val verified = voiceLock.isLastVoiceVerified()
                                ServiceLogBuffer.log(
                                    "wake",
                                    "heard=\"$text\" allowed=$allowed verified=$verified score=${"%.2f".format(voiceLock.lastScore.value)}"
                                )
                                if (allowed) {
                                    lastTriggerAtMs = now
                                    stopReason = "wake_triggered"
                                    running.set(false)
                                    onWakeDetected(text, verified)
                                    break
                                } else {
                                    ServiceLogBuffer.log("voicelock", "wake blocked by strict voice lock")
                                }
                            }
                        }
                    } else if (read < 0) {
                        stopReason = "AudioRecord read error code=$read"
                        shouldRetry = true
                        ServiceLogBuffer.log("audio", stopReason)
                        break
                    }
                }
            } catch (se: SecurityException) {
                stopReason = "mic permission revoked"
                shouldRetry = false
                ServiceLogBuffer.log("error", "SecurityException: ${se.message ?: "RECORD_AUDIO revoked"}")
            } catch (e: Exception) {
                stopReason = "wake loop error: ${e.javaClass.simpleName}"
                shouldRetry = true
                ServiceLogBuffer.log("error", "$stopReason (${e.message.orEmpty()})")
            } finally {
                runCatching { recognizer?.close() }
                releaseRecorderOnly()
                running.set(false)
                if (!manualStop && stopReason != "wake_triggered") {
                    onStopped(stopReason, shouldRetry)
                }
            }
        }, "jarvis-wake-word")

        workerThread = thread
        thread.start()
        return true
    }

    /** Synchronously stops and releases AudioRecord before another mic owner takes over. */
    @Synchronized
    fun stopAndRelease() {
        manualStop = true
        running.set(false)
        runCatching { audioRecord?.stop() }
        val thread = workerThread
        workerThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(600) }
        }
        releaseRecorderOnly()
    }

    @Synchronized
    fun destroy() {
        stopAndRelease()
        runCatching { model?.close() }
        model = null
    }

    fun isRunning(): Boolean = running.get()

    private fun unwrapRing(ring: ShortArray, writePos: Int): ShortArray {
        val out = ShortArray(ring.size)
        val tail = ring.size - writePos
        System.arraycopy(ring, writePos, out, 0, tail)
        System.arraycopy(ring, 0, out, tail, writePos)
        return out
    }

    private fun releaseRecorderOnly() {
        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null
    }

    private fun parseFinalText(json: String?): String {
        if (json.isNullOrBlank()) return ""
        return runCatching {
            JsonParser.parseString(json).asJsonObject.get("text")?.asString.orEmpty()
        }.getOrDefault("")
    }

    @SuppressLint("MissingPermission")
    private fun createRecorderWithFallback(): Pair<AudioRecord?, String> {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null to "invalid minBufferSize=$minBuf"
        val bufSize = maxOf(minBuf * 2, CHUNK_SAMPLES * 4)
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
            MediaRecorder.AudioSource.MIC to "MIC"
        )
        for ((source, label) in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
            }.onFailure { err ->
                ServiceLogBuffer.log("audio", "$label init threw ${err.javaClass.simpleName}")
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate to label
            }
            candidate?.release()
        }
        return null to "no AudioRecord source initialized"
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 1_600 // 100 ms
        private const val RING_SAMPLES = SAMPLE_RATE * 2
        private const val COOLDOWN_MS = 2_500L
    }
}
