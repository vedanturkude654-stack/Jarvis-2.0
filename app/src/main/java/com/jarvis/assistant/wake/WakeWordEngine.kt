package com.jarvis.assistant.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.google.gson.JsonParser
import com.jarvis.assistant.data.WakeLanguageMode
import com.jarvis.assistant.data.WakePhrases
import com.jarvis.assistant.voiceauth.SpeakerVoiceLock
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

/** Offline Vosk wake-word engine with English + Hinglish/Marathi packs, cooldown guard, and optional voice lock. */
class WakeWordEngine(
    private val context: Context,
    private val languageModeProvider: () -> WakeLanguageMode,
    private val voiceLock: SpeakerVoiceLock,
    private val onWakeDetected: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    @Volatile private var model: Model? = null
    @Volatile private var audioRecord: AudioRecord? = null
    @Volatile private var lastTriggerAtMs: Long = 0L
    private var workerThread: Thread? = null

    @Synchronized
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true

        val loadedModel = model ?: VoskModelLoader.loadModel(context).also { model = it }
        if (loadedModel == null) {
            running.set(false)
            return false
        }

        val recorder = createRecorderWithFallback()
        if (recorder == null) {
            running.set(false)
            return false
        }
        audioRecord = recorder
        val mode = languageModeProvider()

        val thread = Thread({
            var recognizer: Recognizer? = null
            // Circular 2-second PCM buffer for optional local speaker verification.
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
                    return@Thread
                }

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
                                if (voiceLock.verify(ordered)) {
                                    lastTriggerAtMs = now
                                    running.set(false)
                                    onWakeDetected(text)
                                    break
                                }
                            }
                        }
                        // Ignore partialResult to prevent false wake triggers.
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (_: SecurityException) {
                // Mic permission revoked; exit cleanly.
            } catch (_: Exception) {
                // Audio or Vosk native issue; exit cleanly.
            } finally {
                runCatching { recognizer?.close() }
                releaseRecorderOnly()
                running.set(false)
            }
        }, "jarvis-wake-word")

        workerThread = thread
        thread.start()
        return true
    }

    /** Synchronously stops and releases AudioRecord before another mic owner takes over. */
    @Synchronized
    fun stopAndRelease() {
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
    private fun createRecorderWithFallback(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val bufSize = maxOf(minBuf * 2, CHUNK_SAMPLES * 4)
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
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

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHUNK_SAMPLES = 1_600 // 100 ms
        private const val RING_SAMPLES = SAMPLE_RATE * 2
        private const val COOLDOWN_MS = 2_500L
    }
}
