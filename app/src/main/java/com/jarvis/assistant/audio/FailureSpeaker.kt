package com.jarvis.assistant.audio

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight offline Android TextToSpeech helper used to speak clear failure messages
 * whenever no Gemini Live voice session is active (e.g. offline, invalid key, rate limit, timeout).
 * Safe to instantiate in Robolectric/headless tests — silently no-ops if TTS is unavailable.
 */
class FailureSpeaker(context: Context) {
    private val appContext = context.applicationContext
    @Volatile private var tts: TextToSpeech? = null
    private val initializing = AtomicBoolean(false)
    @Volatile private var ready = false
    @Volatile private var pendingLine: String? = null

    fun speak(message: String) {
        val clean = message.trim().take(180)
        if (clean.isEmpty()) return
        val engine = tts
        if (engine != null && ready) {
            runCatching { engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "jarvis_err_${System.currentTimeMillis()}") }
            return
        }
        pendingLine = clean
        if (initializing.compareAndSet(false, true)) {
            runCatching {
                tts = TextToSpeech(appContext) { status ->
                    ready = (status == TextToSpeech.SUCCESS)
                    if (ready) {
                        runCatching { tts?.language = Locale.getDefault() }
                        val queued = pendingLine
                        pendingLine = null
                        if (!queued.isNullOrBlank()) {
                            runCatching {
                                tts?.speak(queued, TextToSpeech.QUEUE_FLUSH, null, "jarvis_err_init")
                            }
                        }
                    } else {
                        pendingLine = null
                    }
                    initializing.set(false)
                }
            }.onFailure {
                initializing.set(false)
                pendingLine = null
            }
        }
    }

    fun stop() {
        pendingLine = null
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        pendingLine = null
        ready = false
        runCatching { tts?.shutdown() }
        tts = null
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
