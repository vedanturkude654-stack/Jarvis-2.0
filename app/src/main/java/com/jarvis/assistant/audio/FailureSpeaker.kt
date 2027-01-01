package com.jarvis.assistant.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight offline Android TextToSpeech helper used to speak clear failure messages
 * whenever no Gemini Live voice session is active (e.g. offline, invalid key, rate limit, timeout).
 * Pauses microphone/wake-word listening before speaking and resumes on the Main thread inside
 * [UtteranceProgressListener.onDone] / [onError] so Jarvis never hears itself.
 * Safe to instantiate in Robolectric/headless tests — silently no-ops if TTS is unavailable.
 */
class FailureSpeaker(
    context: Context,
    private val onSpeakStart: () -> Unit = {},
    private val onSpeakDone: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val mainHandler by lazy { runCatching { Handler(Looper.getMainLooper()) }.getOrNull() }
    @Volatile private var tts: TextToSpeech? = null
    private val initializing = AtomicBoolean(false)
    private val speaking = AtomicBoolean(false)
    @Volatile private var ready = false
    @Volatile private var pendingLine: String? = null

    fun speak(message: String) {
        val clean = message.trim().take(180)
        if (clean.isEmpty()) return
        val engine = tts
        if (engine != null && ready) {
            speakWithEngine(engine, clean, "jarvis_err_${System.currentTimeMillis()}")
            return
        }
        pendingLine = clean
        if (initializing.compareAndSet(false, true)) {
            runCatching {
                tts = TextToSpeech(appContext) { status ->
                    ready = (status == TextToSpeech.SUCCESS)
                    if (ready) {
                        val instance = tts
                        runCatching { instance?.language = Locale.getDefault() }
                        attachProgressListener(instance)
                        val queued = pendingLine
                        pendingLine = null
                        if (instance != null && !queued.isNullOrBlank()) {
                            speakWithEngine(instance, queued, "jarvis_err_init")
                        }
                    } else {
                        pendingLine = null
                        notifySpeakDoneOnMain()
                    }
                    initializing.set(false)
                }
            }.onFailure {
                initializing.set(false)
                pendingLine = null
                notifySpeakDoneOnMain()
            }
        }
    }

    private fun attachProgressListener(engine: TextToSpeech?) {
        runCatching {
            engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    speaking.set(true)
                    runCatching { onSpeakStart() }
                }

                override fun onDone(utteranceId: String?) {
                    notifySpeakDoneOnMain()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    notifySpeakDoneOnMain()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    notifySpeakDoneOnMain()
                }
            })
        }
    }

    private fun speakWithEngine(engine: TextToSpeech, text: String, utteranceId: String) {
        // Cancel/mute wake-word/mic BEFORE starting TTS so Jarvis does not trigger on its own voice.
        speaking.set(true)
        runCatching { onSpeakStart() }
        val result = runCatching {
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        }.getOrDefault(TextToSpeech.ERROR)
        if (result == TextToSpeech.ERROR) {
            notifySpeakDoneOnMain()
        }
    }

    private fun notifySpeakDoneOnMain() {
        if (!speaking.compareAndSet(true, false)) return
        val handler = mainHandler
        if (handler != null) {
            runCatching { handler.post { runCatching { onSpeakDone() } } }
                .onFailure { runCatching { onSpeakDone() } }
        } else {
            runCatching { onSpeakDone() }
        }
    }

    fun stop() {
        pendingLine = null
        runCatching { tts?.stop() }
        notifySpeakDoneOnMain()
    }

    fun shutdown() {
        pendingLine = null
        ready = false
        runCatching { tts?.shutdown() }
        tts = null
        notifySpeakDoneOnMain()
    }

    companion object {
        /** Fast offline check so Jarvis fails immediately instead of waiting on DNS/socket timeouts. */
        fun isNetworkAvailable(context: Context): Boolean = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }
}
