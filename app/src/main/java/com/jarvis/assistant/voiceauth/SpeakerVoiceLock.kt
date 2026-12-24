package com.jarvis.assistant.voiceauth

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.google.gson.Gson
import com.jarvis.assistant.data.JarvisPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/** Manages 3-phrase local speaker enrollment and verification stored in EncryptedSharedPreferences. */
class SpeakerVoiceLock(
    private val preferences: JarvisPreferences
) {
    private val gson = Gson()
    private val enrolledSamples = mutableListOf<FloatArray>()

    private val _lastScore = MutableStateFlow(0f)
    val lastScore: StateFlow<Float> = _lastScore.asStateFlow()

    // True only when a voiceprint is enrolled and the latest utterance met or exceeded threshold.
    private val _lastVerifiedPassed = MutableStateFlow(false)
    val lastVerifiedPassed: StateFlow<Boolean> = _lastVerifiedPassed.asStateFlow()

    private val _enrolledCount = MutableStateFlow(0)
    val enrolledCount: StateFlow<Int> = _enrolledCount.asStateFlow()

    private val _isEnrolled = MutableStateFlow(preferences.hasVoiceprint())
    val isEnrolled: StateFlow<Boolean> = _isEnrolled.asStateFlow()

    private val _liveLevel = MutableStateFlow(0f)
    val liveLevel: StateFlow<Float> = _liveLevel.asStateFlow()

    @Volatile private var cachedTemplate: FloatArray? = loadTemplate()

    /** Records one short ~2.2s normal-volume phrase sample and updates enrollment progress. */
    @SuppressLint("MissingPermission")
    suspend fun recordEnrollmentSample(): Boolean = withContext(Dispatchers.IO) {
        val sampleRate = 16_000
        val totalSamples = (sampleRate * 2.2).toInt()
        val captured = ShortArray(totalSamples)
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return@withContext false

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 6400)
            )
        }.getOrNull() ?: return@withContext false

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext false
        }

        try {
            recorder.startRecording()
            var offset = 0
            val chunk = ShortArray(640)
            while (offset < totalSamples) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, totalSamples - offset))
                if (read > 0) {
                    System.arraycopy(chunk, 0, captured, offset, read)
                    offset += read
                    _liveLevel.value = computeLevel(chunk, read)
                } else {
                    break
                }
            }
        } catch (_: Exception) {
            return@withContext false
        } finally {
            _liveLevel.value = 0f
            runCatching {
                recorder.stop()
                recorder.release()
            }
        }

        val embedding = VoiceprintEngine.extractEmbedding(captured) ?: return@withContext false
        synchronized(enrolledSamples) {
            if (enrolledSamples.size >= ENROLLMENT_PHRASES.size) enrolledSamples.clear()
            enrolledSamples.add(embedding)
            _enrolledCount.value = enrolledSamples.size
            if (enrolledSamples.size >= ENROLLMENT_PHRASES.size) {
                val merged = VoiceprintEngine.averageTemplates(enrolledSamples) ?: return@withContext false
                cachedTemplate = merged
                preferences.saveVoiceprintJson(gson.toJson(merged))
                preferences.setVoiceLockEnabled(true)
                _isEnrolled.value = true
                enrolledSamples.clear()
            }
        }
        true
    }

    /** Verifies recent wake-word PCM against stored voiceprint. Always sets lastVerifiedPassed strictly. */
    fun verify(recentPcm: ShortArray): Boolean {
        val enabled = preferences.voiceLockEnabled.value
        val template = cachedTemplate
        if (template == null) {
            _lastScore.value = 0f
            _lastVerifiedPassed.value = false
            return true // Allow wake when no voiceprint enrolled; personality switch still requires verification.
        }
        val probe = VoiceprintEngine.extractEmbedding(recentPcm)
        if (probe == null) {
            _lastScore.value = 0f
            _lastVerifiedPassed.value = false
            com.jarvis.assistant.service.ServiceLogBuffer.log("voicelock", "no speech embedding extracted")
            return !(enabled && preferences.voiceLockStrict.value)
        }
        val score = VoiceprintEngine.similarity(template, probe)
        _lastScore.value = score
        val threshold = preferences.voiceLockThreshold.value
        val verified = score >= threshold
        _lastVerifiedPassed.value = verified
        com.jarvis.assistant.service.ServiceLogBuffer.log(
            "voicelock",
            "score=${"%.2f".format(score)} threshold=${"%.2f".format(threshold)} pass=$verified"
        )
        return if (enabled && preferences.voiceLockStrict.value) verified else true
    }

    fun isLastVoiceVerified(): Boolean = cachedTemplate != null && _lastVerifiedPassed.value

    fun clearEnrollment() {
        synchronized(enrolledSamples) { enrolledSamples.clear() }
        cachedTemplate = null
        preferences.clearVoiceprint()
        _enrolledCount.value = 0
        _isEnrolled.value = false
        _lastScore.value = 0f
        _lastVerifiedPassed.value = false
    }

    private fun loadTemplate(): FloatArray? {
        val raw = preferences.getVoiceprintJson() ?: return null
        return runCatching { gson.fromJson(raw, FloatArray::class.java) }.getOrNull()
    }

    private fun computeLevel(chunk: ShortArray, count: Int): Float {
        var sum = 0.0
        for (i in 0 until count) {
            val s = chunk[i] / 32768.0
            sum += s * s
        }
        return (sqrt(sum / count.coerceAtLeast(1)) * 4.5).toFloat().coerceIn(0f, 1f)
    }

    companion object {
        val ENROLLMENT_PHRASES = listOf(
            "Hello, how are you",
            "Hey Jarvis, start",
            "Aaj ka mausam accha hai"
        )
    }
}
