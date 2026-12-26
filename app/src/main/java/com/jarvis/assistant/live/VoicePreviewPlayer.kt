package com.jarvis.assistant.live

import com.google.gson.JsonObject
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.VoiceOption
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Saves a selected voice, requests a short Live preview line, plays audio, and closes cleanly. */
class VoicePreviewPlayer(
    private val preferences: JarvisPreferences,
    private val onPlaybackStarted: () -> Unit = {},
    private val onPlaybackEnded: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeClient: GeminiLiveClient? = null
    private var activePlayer: PcmPlayer? = null

    private val _playingVoice = MutableStateFlow<VoiceOption?>(null)
    val playingVoice: StateFlow<VoiceOption?> = _playingVoice.asStateFlow()

    private val _previewError = MutableStateFlow<String?>(null)
    val previewError: StateFlow<String?> = _previewError.asStateFlow()

    fun preview(voice: VoiceOption) {
        preferences.setVoice(voice)
        previewInternal(
            voice = voice,
            systemPrompt = "Follow the user's exact request immediately with no extra words.",
            line = "Say only: Hi, this is my new voice."
        )
    }

    fun previewProfile(profile: com.jarvis.assistant.persona.PersonalityProfile) {
        previewInternal(
            voice = profile.voice,
            systemPrompt = profile.buildStylePromptBlock() +
                "\nSay only the exact confirmation line requested, in character.",
            line = "Say only: ${profile.confirmationLine()}",
            speed = profile.speakingSpeed,
            pitch = profile.pitch
        )
    }

    private fun previewInternal(
        voice: VoiceOption,
        systemPrompt: String,
        line: String,
        speed: Float = 1.0f,
        pitch: Float = 1.0f
    ) {
        stop()
        val apiKey = preferences.getApiKey()
        if (apiKey.isNullOrBlank()) {
            _previewError.value = "add api key first"
            return
        }

        _previewError.value = null
        _playingVoice.value = voice
        onPlaybackStarted()

        scope.launch {
            val done = CompletableDeferred<Unit>()
            val turnCompleted = java.util.concurrent.atomic.AtomicBoolean(false)
            val player = PcmPlayer(
                onAudioLevel = {},
                onQueueDrained = {
                    if (turnCompleted.get() && !done.isCompleted) {
                        done.complete(Unit)
                    }
                }
            )
            activePlayer = player
            player.setVoiceParams(speed, pitch)
            player.start()

            val client = GeminiLiveClient()
            activeClient = client
            client.connect(
                apiKey = apiKey,
                voice = voice,
                systemInstruction = systemPrompt,
                includeTools = false,
                listener = object : GeminiLiveListener {
                    override fun onSetupComplete() {
                        client.sendClientText(line)
                    }

                    override fun onAudioPcm(pcm24k: ByteArray) {
                        player.enqueue(pcm24k)
                    }

                    override fun onInputTranscript(text: String) = Unit
                    override fun onInterrupted() = Unit

                    override fun onTurnComplete() {
                        turnCompleted.set(true)
                        if (!player.hasPendingAudio() && !done.isCompleted) {
                            done.complete(Unit)
                        }
                    }

                    override fun onToolCall(callId: String, name: String, args: JsonObject) = Unit
                    override fun onGoAway() = Unit

                    override fun onClosed(code: Int, reason: String) {
                        if (!done.isCompleted) done.complete(Unit)
                    }

                    override fun onError(message: String) {
                        _previewError.value = message
                        if (!done.isCompleted) done.complete(Unit)
                    }
                }
            )

            withTimeoutOrNull(PREVIEW_TIMEOUT_MS) { done.await() }
            stop()
        }
    }

    fun stop() {
        val hadActive = activeClient != null || activePlayer != null || _playingVoice.value != null
        activeClient?.close()
        activeClient = null
        activePlayer?.stop()
        activePlayer = null
        _playingVoice.value = null
        if (hadActive) onPlaybackEnded()
    }

    companion object {
        private const val PREVIEW_TIMEOUT_MS = 12_000L
    }
}
