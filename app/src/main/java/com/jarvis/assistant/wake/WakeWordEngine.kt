package com.jarvis.assistant.wake

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import com.google.gson.JsonParser
import com.jarvis.assistant.audio.AdaptiveNoiseGate
import com.jarvis.assistant.data.WakeLanguageMode
import com.jarvis.assistant.data.WakePhrases
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.service.ServiceLogBuffer
import com.jarvis.assistant.voiceauth.SpeakerVoiceLock
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline Vosk wake-word engine tuned for both quiet and crowded/noisy environments:
 * - Dynamic wake word following the active personality ("Hey Jarvis", "Hey Maya", "Hey Friday", etc.)
 * - Hot-reloads Recognizer grammar immediately on personality switch without restarting the app
 * - Hardware NoiseSuppressor + AcousticEchoCanceler (disables AGC in crowd mode)
 * - Software high-pass filter (~180 Hz) cutting wind, traffic, bus & bass rumble
 * - Adaptive ambient noise-floor SNR check instead of brittle fixed RMS threshold
 * - Releases AudioRecord completely BEFORE invoking onWakeDetected to prevent mic contention
 */
class WakeWordEngine(
    private val context: Context,
    private val languageModeProvider: () -> WakeLanguageMode,
    private val activePersonaProvider: () -> Persona = { Persona.JARVIS },
    private val crowdModeProvider: () -> Boolean = { true },
    private val voiceLock: SpeakerVoiceLock,
    private val onStopped: (reason: String, shouldRetry: Boolean) -> Unit = { _, _ -> },
    private val onWakeDetected: (phrase: String, voiceVerified: Boolean) -> Unit
) {
    private val running = AtomicBoolean(false)
    @Volatile private var model: Model? = null
    @Volatile private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var gainControl: AutomaticGainControl? = null
    @Volatile private var lastTriggerAtMs: Long = 0L
    @Volatile private var manualStop = false
    @Volatile private var pendingGrammarReload = false
    private var workerThread: Thread? = null

    /** Hot-reloads the Vosk grammar immediately for the newly active personality (no app restart). */
    fun reloadForActivePersona() {
        pendingGrammarReload = true
        val persona = activePersonaProvider()
        ServiceLogBuffer.log("wake", "queued hot-reload -> ${WakePhrases.primaryPhraseFor(persona)}")
    }

    @Synchronized
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        manualStop = false
        pendingGrammarReload = false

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

        val crowdMode = crowdModeProvider()
        val recorderResult = createRecorderWithFallback(crowdMode)
        val recorder = recorderResult.first
        if (recorder == null) {
            running.set(false)
            ServiceLogBuffer.log("audio", "AudioRecord unavailable (${recorderResult.second})")
            onStopped(recorderResult.second, true)
            return false
        }
        audioRecord = recorder
        attachEffects(recorder.audioSessionId, crowdMode)
        val initialMode = languageModeProvider()
        val initialPersona = activePersonaProvider()
        ServiceLogBuffer.log(
            "audio",
            "AudioRecord ready (${recorderResult.second}, pack=${initialMode.label}, crowd=$crowdMode)"
        )

        val thread = Thread({
            var recognizer: Recognizer? = null
            var currentPersona = initialPersona
            var currentMode = initialMode
            var stopReason = "stopped"
            var shouldRetry = false
            var wakePhraseToEmit: String? = null
            var wakeVerifiedToEmit = false

            val noiseGate = AdaptiveNoiseGate(SAMPLE_RATE)
            val ringBuffer = ShortArray(RING_SAMPLES)
            var ringPos = 0
            var silentChunks = 0
            var silentWarningLogged = false
            var lastPartialCandidate: String? = null
            var partialStreak = 0
            val rmsWindow = DoubleArray(RMS_WINDOW_SIZE)
            var rmsIdx = 0
            var rmsFilled = 0

            try {
                recognizer = Recognizer(
                    loadedModel,
                    SAMPLE_RATE.toFloat(),
                    WakePhrases.grammarFor(currentMode, currentPersona)
                )
                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    stopReason = "mic failed to start recording"
                    shouldRetry = true
                    ServiceLogBuffer.log("audio", stopReason)
                    return@Thread
                }
                ServiceLogBuffer.log(
                    "wake",
                    "listening for ${WakePhrases.primaryPhraseFor(currentPersona)} (crowdFilter=$crowdMode)"
                )

                val buffer = ShortArray(CHUNK_SAMPLES)
                while (running.get()) {
                    // Hot-swap Recognizer grammar in-place when active personality or language pack changes.
                    if (pendingGrammarReload ||
                        activePersonaProvider() != currentPersona ||
                        languageModeProvider() != currentMode
                    ) {
                        pendingGrammarReload = false
                        currentPersona = activePersonaProvider()
                        currentMode = languageModeProvider()
                        lastPartialCandidate = null
                        partialStreak = 0
                        runCatching { recognizer?.close() }
                        recognizer = Recognizer(
                            loadedModel,
                            SAMPLE_RATE.toFloat(),
                            WakePhrases.grammarFor(currentMode, currentPersona)
                        )
                        ServiceLogBuffer.log(
                            "wake",
                            "hot-reloaded wake word -> ${WakePhrases.primaryPhraseFor(currentPersona)}"
                        )
                    }

                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        val isCrowd = crowdModeProvider()
                        // Remove low-frequency wind/traffic/engine rumble before Vosk & voice lock.
                        val rms = noiseGate.processHighPassInPlace(buffer, read)
                        noiseGate.updateNoiseFloor(rms)

                        rmsWindow[rmsIdx] = rms
                        rmsIdx = (rmsIdx + 1) % RMS_WINDOW_SIZE
                        if (rmsFilled < RMS_WINDOW_SIZE) rmsFilled++
                        var rmsSum = 0.0
                        for (i in 0 until rmsFilled) rmsSum += rmsWindow[i]
                        val avgRms = rmsSum / rmsFilled.coerceAtLeast(1)

                        if (rms < 1.0) {
                            silentChunks++
                            if (silentChunks >= SILENT_WARN_CHUNKS && !silentWarningLogged) {
                                silentWarningLogged = true
                                ServiceLogBuffer.log("audio", "mic stream is silent (another app may hold mic)")
                            }
                        } else {
                            silentChunks = 0
                            silentWarningLogged = false
                        }

                        for (i in 0 until read) {
                            ringBuffer[ringPos] = buffer[i]
                            ringPos = (ringPos + 1) % RING_SAMPLES
                        }

                        val now = System.currentTimeMillis()
                        val speechBeatsNoise = noiseGate.isSpeechAboveFloor(avgRms, isCrowd)
                        val requiredStreak = if (isCrowd) CROWD_PARTIAL_STREAK else NORMAL_PARTIAL_STREAK

                        val activeRecognizer = recognizer ?: continue
                        val isFinal = activeRecognizer.acceptWaveForm(buffer, read)
                        val detectedPhrase: String? = if (isFinal) {
                            val finalText = parseField(activeRecognizer.result, "text")
                            lastPartialCandidate = null
                            partialStreak = 0
                            if (WakePhrases.isExactWakePhrase(finalText, currentMode, currentPersona) &&
                                (!isCrowd || speechBeatsNoise)
                            ) {
                                finalText
                            } else {
                                null
                            }
                        } else {
                            val partialText = parseField(activeRecognizer.partialResult, "partial")
                            val partialMatch = WakePhrases.matchWakePhraseInPartial(partialText, currentMode, currentPersona)
                            if (partialMatch != null && speechBeatsNoise) {
                                if (lastPartialCandidate == partialMatch) {
                                    partialStreak++
                                } else {
                                    lastPartialCandidate = partialMatch
                                    partialStreak = 1
                                }
                                if (partialStreak >= requiredStreak) {
                                    lastPartialCandidate = null
                                    partialStreak = 0
                                    partialMatch
                                } else {
                                    null
                                }
                            } else {
                                lastPartialCandidate = null
                                partialStreak = 0
                                null
                            }
                        }

                        if (detectedPhrase != null && now - lastTriggerAtMs >= COOLDOWN_MS) {
                            val ordered = unwrapRing(ringBuffer, ringPos)
                            val allowed = voiceLock.verify(ordered)
                            val verified = voiceLock.isLastVoiceVerified()
                            val sourceTag = if (isFinal) "final" else "partial"
                            ServiceLogBuffer.log(
                                "wake",
                                "[$sourceTag] heard=\"$detectedPhrase\" rms=${"%.0f".format(avgRms)} floor=${"%.0f".format(noiseGate.noiseFloorRms)} allowed=$allowed verified=$verified score=${"%.2f".format(voiceLock.lastScore.value)}"
                            )
                            if (allowed) {
                                lastTriggerAtMs = now
                                stopReason = "wake_triggered"
                                wakePhraseToEmit = detectedPhrase
                                wakeVerifiedToEmit = verified
                                running.set(false)
                                break
                            } else {
                                ServiceLogBuffer.log("voicelock", "wake blocked by strict voice lock")
                                activeRecognizer.reset()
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
                val emitted = wakePhraseToEmit
                if (emitted != null && !manualStop) {
                    onWakeDetected(emitted, wakeVerifiedToEmit)
                } else if (!manualStop && stopReason != "wake_triggered") {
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
            gainControl = runCatching {
                AutomaticGainControl.create(sessionId)?.apply { enabled = !crowdMode }
            }.getOrNull()
        }
    }

    private fun unwrapRing(ring: ShortArray, writePos: Int): ShortArray {
        val out = ShortArray(ring.size)
        val tail = ring.size - writePos
        System.arraycopy(ring, writePos, out, 0, tail)
        System.arraycopy(ring, 0, out, tail, writePos)
        return out
    }

    private fun releaseRecorderOnly() {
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

    private fun parseField(json: String?, field: String): String {
        if (json.isNullOrBlank()) return ""
        return runCatching {
            JsonParser.parseString(json).asJsonObject.get(field)?.asString.orEmpty()
        }.getOrDefault("")
    }

    @SuppressLint("MissingPermission")
    private fun createRecorderWithFallback(crowdMode: Boolean): Pair<AudioRecord?, String> {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null to "invalid minBufferSize=$minBuf"
        val bufSize = maxOf(minBuf * 2, CHUNK_SAMPLES * 4)
        val sources = if (crowdMode) {
            listOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION",
                MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
                MediaRecorder.AudioSource.MIC to "MIC"
            )
        } else {
            listOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
                MediaRecorder.AudioSource.MIC to "MIC"
            )
        }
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
        private const val RMS_WINDOW_SIZE = 5 // 500 ms rolling speech window
        private const val NORMAL_PARTIAL_STREAK = 2
        private const val CROWD_PARTIAL_STREAK = 3
        private const val SILENT_WARN_CHUNKS = 80 // ~8 seconds of dead silence
    }
}
