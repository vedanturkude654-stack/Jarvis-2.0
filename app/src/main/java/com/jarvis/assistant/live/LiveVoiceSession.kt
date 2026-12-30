package com.jarvis.assistant.live

import com.google.gson.JsonObject
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.ChimePlayer
import com.jarvis.assistant.audio.MicRecorder
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.gaming.GamingModeManager
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.persona.PersonaRouter
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Manages one active Gemini Live session with tools, live transcripts, vision frames, persona handoffs, and voice switching. */
class LiveVoiceSession(
    private val preferences: JarvisPreferences,
    private val personalityStore: com.jarvis.assistant.persona.PersonalityStore,
    private val memoryStore: com.jarvis.assistant.memory.MemoryStore,
    private val audioRouter: AudioSessionRouter,
    private val toolDispatcher: ToolDispatcher,
    private val personaRouter: PersonaRouter,
    private val gamingModeManager: GamingModeManager,
    private val isVoiceVerifiedForSwitch: () -> Boolean,
    private val isTaskRunning: () -> Boolean = { false },
    private val onSteerRunningTask: (String) -> Unit = {},
    private val onStateChange: (OrbState) -> Unit,
    private val onAudioLevel: (Float) -> Unit,
    private val onPersonaChanged: (Persona) -> Unit,
    private val onUserTranscript: (String) -> Unit = {},
    private val onAssistantTranscript: (String) -> Unit = {},
    private val onTransientError: (String) -> Unit,
    private val onSessionEnded: () -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val liveClient = GeminiLiveClient()
    private val active = AtomicBoolean(false)
    private val reconnecting = AtomicBoolean(false)
    private val reconnectCount = AtomicInteger(0)
    @Volatile private var setupReady = false
    @Volatile private var lockedVoice: VoiceOption = preferences.selectedVoice.value
    @Volatile private var lockedPersona: Persona = preferences.activePersona.value
    @Volatile private var pendingVoiceSwitch: VoiceOption? = null
    @Volatile private var pendingConfirmLine: String? = null
    @Volatile private var pendingInitialUserText: String? = null
    @Volatile private var currentState: OrbState = OrbState.LISTENING
    @Volatile private var lastActivityMs: Long = 0L
    @Volatile private var stopRequested = false
    private val userTranscriptBuf = StringBuilder()
    private val assistantTranscriptBuf = StringBuilder()

    private var silenceJob: Job? = null
    private var voiceSwitchJob: Job? = null

    private val pcmPlayer = PcmPlayer(
        onAudioLevel = { lvl ->
            if (active.get() && currentState == OrbState.SPEAKING) {
                com.jarvis.assistant.service.JarvisRuntimeState.setAudioLevel(lvl)
                onAudioLevel(lvl)
            }
        },
        onQueueDrained = {
            if (active.get() && pendingVoiceSwitch != null) {
                triggerQuietVoiceReconnect()
            } else if (active.get() && currentState == OrbState.SPEAKING) {
                lastActivityMs = System.currentTimeMillis()
                transition(OrbState.LISTENING)
            }
        }
    )

    private val micRecorder = MicRecorder(
        crowdModeProvider = { preferences.crowdModeEnabled.value },
        onPcmChunk = { chunk, level ->
            if (!active.get()) return@MicRecorder
            if (setupReady && currentState != OrbState.SPEAKING) {
                liveClient.sendAudioChunk(chunk)
                if (level > SPEECH_LEVEL_THRESHOLD) {
                    lastActivityMs = System.currentTimeMillis()
                    if (currentState == OrbState.LISTENING) transition(OrbState.HEARING_YOU)
                } else if (currentState == OrbState.HEARING_YOU) {
                    if (System.currentTimeMillis() - lastActivityMs > SPEECH_TAIL_MS) {
                        transition(OrbState.WAITING_FOR_REPLY)
                    }
                }
                if (currentState == OrbState.LISTENING || currentState == OrbState.HEARING_YOU) {
                    com.jarvis.assistant.service.JarvisRuntimeState.setAudioLevel(level)
                    onAudioLevel(level)
                }
            }
        },
        onError = { err ->
            if (active.get()) {
                com.jarvis.assistant.service.JarvisRuntimeState.setError(err)
                onTransientError(err)
                stop(playChime = false)
            }
        }
    )

    fun start(initialConfirmLine: String? = null, initialUserText: String? = null): Boolean {
        val apiKey = preferences.getApiKey()
        if (apiKey.isNullOrBlank()) {
            com.jarvis.assistant.service.JarvisRuntimeState.setError("add your api key in settings")
            onTransientError("add your api key in settings")
            return false
        }
        if (!active.compareAndSet(false, true)) return true

        stopRequested = false
        setupReady = false
        reconnecting.set(false)
        pendingVoiceSwitch = null
        pendingConfirmLine = initialConfirmLine
        pendingInitialUserText = initialUserText?.trim()?.takeIf { it.isNotEmpty() }
        synchronized(userTranscriptBuf) { userTranscriptBuf.setLength(0) }
        synchronized(assistantTranscriptBuf) { assistantTranscriptBuf.setLength(0) }
        reconnectCount.set(0)
        lastActivityMs = System.currentTimeMillis()
        toolDispatcher.resetTaskPlanner()

        audioRouter.acquireVoiceSession(onFocusLost = {
            if (active.get()) stop(playChime = false)
        })
        ChimePlayer.playWakeChime()
        val persona = preferences.activePersona.value
        val profile = personalityStore.profileFor(persona)
        // Lock the voice for the entire session (personality voice or encrypted user preference).
        lockedPersona = persona
        lockedVoice = if (persona == Persona.JARVIS) preferences.selectedVoice.value else profile.voice
        preferences.setVoice(lockedVoice)
        pcmPlayer.setVoiceParams(profile.speakingSpeed, profile.pitch)
        pcmPlayer.start()
        transition(OrbState.LISTENING)

        if (!micRecorder.start()) {
            stop(playChime = false)
            return false
        }

        openSocket(apiKey, lockedVoice, lockedPersona)
        startSilenceWatchdog()
        return true
    }

    fun sendVisionFrame(jpegBytes: ByteArray) {
        if (!active.get() || !setupReady) return
        lastActivityMs = System.currentTimeMillis()
        liveClient.sendVideoFrame(jpegBytes)
    }

    fun sendUserText(text: String): Boolean {
        if (!active.get() || !setupReady) return false
        lastActivityMs = System.currentTimeMillis()
        synchronized(userTranscriptBuf) {
            userTranscriptBuf.setLength(0)
            userTranscriptBuf.append(text.trim())
        }
        synchronized(assistantTranscriptBuf) { assistantTranscriptBuf.setLength(0) }
        onUserTranscript(text.trim())
        transition(OrbState.THINKING)
        return liveClient.sendClientText(text)
    }

    /** Speaks a concise progress update during Agent Mode without polluting user transcript history. */
    fun speakShortUpdate(text: String) {
        if (!active.get() || !setupReady) return
        val clean = text.trim()
        if (clean.isEmpty()) return
        lastActivityMs = System.currentTimeMillis()
        liveClient.sendClientText("Speak ONLY this short progress update naturally in 1 sentence (no extra words): $clean")
    }

    /**
     * Cleanly closes and restarts the Live WebSocket session with the target personality's locked
     * voiceName instead of mutating the prompt mid-session (prevents voice/gender drift).
     */
    fun restartWithPersona(persona: Persona, confirmOutLoud: Boolean = true) {
        if (!active.get() || stopRequested) return
        val profile = personalityStore.profileFor(persona)
        lockedPersona = persona
        lockedVoice = profile.voice
        preferences.setVoice(profile.voice)
        pcmPlayer.interrupt()
        pcmPlayer.setVoiceParams(profile.speakingSpeed, profile.pitch)
        pendingVoiceSwitch = profile.voice
        pendingConfirmLine = if (confirmOutLoud) profile.confirmationLine() else null
        com.jarvis.assistant.service.ServiceLogBuffer.log(
            "persona",
            "restarting live WS session -> ${profile.displayName} (voice=${profile.voice.voiceName})"
        )
        triggerQuietVoiceReconnect()
    }

    fun stop(playChime: Boolean = false) {
        if (!active.compareAndSet(true, false)) return
        stopRequested = true
        setupReady = false
        reconnecting.set(false)
        pendingVoiceSwitch = null
        pendingConfirmLine = null
        pendingInitialUserText = null
        silenceJob?.cancel()
        silenceJob = null
        voiceSwitchJob?.cancel()
        voiceSwitchJob = null

        micRecorder.stop()
        liveClient.close()
        pcmPlayer.stop()
        audioRouter.releaseVoiceSession()
        if (playChime) ChimePlayer.playCloseChime()
        if (com.jarvis.assistant.service.JarvisRuntimeState.state.value.phase !=
            com.jarvis.assistant.service.AssistantPhase.ERROR
        ) {
            com.jarvis.assistant.service.JarvisRuntimeState.setStandby("standby")
        }
        onAudioLevel(0f)
        onSessionEnded()
    }

    fun isActive(): Boolean = active.get()
    fun isReconnecting(): Boolean = reconnecting.get()

    private fun openSocket(apiKey: String, voice: VoiceOption, persona: Persona) {
        val profile = personalityStore.profileFor(persona)
        lockedPersona = persona
        lockedVoice = voice
        val instruction = PromptBuilder.build(
            userName = preferences.getUserName(),
            language = preferences.getLanguage(),
            persona = persona,
            personaHandoffsEnabled = preferences.personaHandoffsEnabled.value,
            gamingModeAddendum = gamingModeManager.promptAddendum(),
            profile = profile,
            memoryContext = memoryStore.buildPromptContext(),
            lockedVoice = voice
        )
        liveClient.connect(
            apiKey = apiKey,
            voice = voice,
            systemInstruction = instruction,
            includeTools = true,
            crowdMode = preferences.crowdModeEnabled.value,
            listener = object : GeminiLiveListener {
                override fun onSetupComplete() {
                    if (!active.get()) return
                    setupReady = true
                    reconnecting.set(false)
                    reconnectCount.set(0)
                    lastActivityMs = System.currentTimeMillis()
                    if (currentState != OrbState.SPEAKING) transition(OrbState.LISTENING)
                    val initialText = pendingInitialUserText
                    if (!initialText.isNullOrBlank()) {
                        pendingInitialUserText = null
                        sendUserText(initialText)
                        return
                    }
                    val confirm = pendingConfirmLine
                    if (!confirm.isNullOrBlank()) {
                        pendingConfirmLine = null
                        liveClient.sendClientText("Say only this short confirmation in character: $confirm")
                    }
                }

                override fun onAudioPcm(pcm24k: ByteArray) {
                    if (!active.get()) return
                    lastActivityMs = System.currentTimeMillis()
                    if (currentState != OrbState.SPEAKING) transition(OrbState.SPEAKING)
                    pcmPlayer.ensureActive()
                    pcmPlayer.enqueue(pcm24k)
                }

                override fun onInputTranscript(text: String) {
                    if (!active.get()) return
                    lastActivityMs = System.currentTimeMillis()
                    val fullUser = synchronized(userTranscriptBuf) {
                        if (assistantTranscriptBuf.isNotEmpty()) {
                            // New user turn started after assistant finished speaking.
                            userTranscriptBuf.setLength(0)
                            synchronized(assistantTranscriptBuf) { assistantTranscriptBuf.setLength(0) }
                        }
                        appendTranscriptChunk(userTranscriptBuf, text)
                    }
                    onUserTranscript(fullUser)
                    memoryStore.recordTurn("user", text)
                    memoryStore.extractAndLearnFromUserText(text)
                    if (preferences.personaHandoffsEnabled.value) {
                        val current = preferences.activePersona.value
                        val customNames = personalityStore.profiles.value.mapValues { it.value.displayName }
                        val next = personaRouter.maybeRoute(fullUser, current, true, customNames)
                        if (next != current) {
                            if (!isVoiceVerifiedForSwitch()) {
                                com.jarvis.assistant.service.ServiceLogBuffer.log(
                                    "persona",
                                    "blocked voice switch to ${next.id} (voice not verified)"
                                )
                                onTransientError("verify your voice first to switch modes")
                                liveClient.sendClientText(
                                    "Say briefly: Please verify your voice before I switch personalities."
                                )
                            } else {
                                val nextProfile = personalityStore.profileFor(next)
                                com.jarvis.assistant.service.ServiceLogBuffer.log(
                                    "persona",
                                    "verified voice switch -> ${nextProfile.displayName} (${nextProfile.voice.voiceName})"
                                )
                                // onPersonaChanged routes through applyPersonaAtomically -> restartWithPersona()
                                // so the WebSocket cleanly restarts exactly once with the locked voiceName.
                                onPersonaChanged(next)
                            }
                        }
                    }
                    val lowered = fullUser.lowercase().trim()
                    if (com.jarvis.assistant.tools.QuickCommandParser.isStopPhrase(lowered)) {
                        toolDispatcher.cancelCurrentTask()
                        pcmPlayer.interrupt()
                        stop(playChime = false)
                        return
                    } else if (isTaskRunning() && text.trim().length >= 3) {
                        onSteerRunningTask(text.trim())
                    }
                }

                override fun onOutputTranscript(text: String) {
                    if (!active.get()) return
                    lastActivityMs = System.currentTimeMillis()
                    val fullAssistant = synchronized(assistantTranscriptBuf) {
                        appendTranscriptChunk(assistantTranscriptBuf, text)
                    }
                    onAssistantTranscript(fullAssistant)
                    memoryStore.recordTurn("assistant", text)
                }

                override fun onInterrupted() {
                    if (!active.get()) return
                    pcmPlayer.interrupt()
                    lastActivityMs = System.currentTimeMillis()
                    transition(OrbState.LISTENING)
                }

                override fun onTurnComplete() {
                    if (!active.get()) return
                    lastActivityMs = System.currentTimeMillis()
                    if (pendingVoiceSwitch != null && !pcmPlayer.hasPendingAudio()) {
                        triggerQuietVoiceReconnect()
                    } else if (!pcmPlayer.hasPendingAudio()) {
                        transition(OrbState.LISTENING)
                    }
                }

                override fun onToolCall(callId: String, name: String, args: JsonObject) {
                    if (!active.get()) return
                    lastActivityMs = System.currentTimeMillis()
                    transition(OrbState.THINKING)
                    scope.launch {
                        val outcome = toolDispatcher.execute(name, args)
                        lastActivityMs = System.currentTimeMillis()
                        // Re-assert transient focus & keep AudioTrack active so spoken confirmation plays
                        // immediately even when the tool launched another app (YouTube, Chrome, Settings).
                        audioRouter.reassertVoiceFocus()
                        pcmPlayer.ensureActive()
                        if (outcome.switchVoiceTo != null) {
                            lockedVoice = outcome.switchVoiceTo
                            preferences.setVoice(outcome.switchVoiceTo)
                            pendingVoiceSwitch = outcome.switchVoiceTo
                            scheduleVoiceSwitchFallback()
                        }
                        if (active.get()) {
                            val sent = liveClient.sendToolResponse(callId, name, outcome.response)
                            if (!sent && !stopRequested) {
                                com.jarvis.assistant.service.ServiceLogBuffer.log("tool_ws", "sendToolResponse returned false; reconnecting")
                                attemptQuietReconnect()
                            } else {
                                lastActivityMs = System.currentTimeMillis()
                            }
                        }
                        if (outcome.shouldCloseSession) {
                            delay(250)
                            stop(playChime = false)
                        }
                    }
                }

                override fun onGoAway() {
                    if (!active.get() || stopRequested) return
                    attemptQuietReconnect()
                }

                override fun onClosed(code: Int, reason: String) {
                    if (!active.get() || stopRequested) return
                    if (pendingVoiceSwitch != null) {
                        triggerQuietVoiceReconnect()
                        return
                    }
                    if (code != 1000 && reconnectCount.get() < MAX_RECONNECTS) {
                        attemptQuietReconnect()
                    } else {
                        if (code != 1000) {
                            com.jarvis.assistant.service.JarvisRuntimeState.setError("closed ($code)")
                            onTransientError("closed ($code)")
                        }
                        stop(playChime = false)
                    }
                }

                override fun onError(message: String) {
                    if (!active.get() || stopRequested) return
                    val lower = message.lowercase()
                    val isPermanent = lower.contains("invalid") || lower.contains("quota") ||
                        lower.contains("model not found") || lower.contains("http 401") ||
                        lower.contains("http 403") || lower.contains("http 404") ||
                        lower.contains("http 429")
                    if (!isPermanent && reconnectCount.get() < MAX_RECONNECTS) {
                        attemptQuietReconnect()
                    } else {
                        com.jarvis.assistant.service.JarvisRuntimeState.setError(message)
                        onTransientError(message)
                        stop(playChime = false)
                    }
                }
            }
        )
    }

    private fun startSilenceWatchdog() {
        silenceJob?.cancel()
        silenceJob = scope.launch {
            while (active.get()) {
                delay(500)
                val idleMs = System.currentTimeMillis() - lastActivityMs
                if (!pcmPlayer.hasPendingAudio() &&
                    !reconnecting.get() &&
                    currentState != OrbState.THINKING &&
                    idleMs >= SILENCE_TIMEOUT_MS
                ) {
                    stop(playChime = false)
                    break
                }
            }
        }
    }

    private fun attemptQuietReconnect() {
        if (!active.get() || stopRequested) return
        val attempt = reconnectCount.incrementAndGet()
        if (attempt > MAX_RECONNECTS) {
            reconnecting.set(false)
            com.jarvis.assistant.service.JarvisRuntimeState.setError("connection dropped")
            onTransientError("connection dropped")
            stop(playChime = false)
            return
        }
        reconnecting.set(true)
        setupReady = false
        val apiKey = preferences.getApiKey() ?: run { stop(playChime = false); return }
        val voiceToLock = lockedVoice
        val personaToLock = lockedPersona
        scope.launch {
            delay(350L * attempt)
            if (active.get() && !stopRequested) {
                com.jarvis.assistant.service.ServiceLogBuffer.log(
                    "live",
                    "quiet reconnect attempt=$attempt lockedVoice=${voiceToLock.voiceName} persona=${personaToLock.id}"
                )
                openSocket(apiKey, voiceToLock, personaToLock)
            }
        }
    }

    private fun scheduleVoiceSwitchFallback() {
        voiceSwitchJob?.cancel()
        voiceSwitchJob = scope.launch {
            delay(4_500)
            if (active.get() && pendingVoiceSwitch != null) triggerQuietVoiceReconnect()
        }
    }

    private fun triggerQuietVoiceReconnect() {
        val nextVoice = pendingVoiceSwitch ?: return
        pendingVoiceSwitch = null
        voiceSwitchJob?.cancel()
        reconnecting.set(true)
        setupReady = false
        lockedVoice = nextVoice
        val personaToUse = lockedPersona
        val apiKey = preferences.getApiKey() ?: return
        scope.launch {
            liveClient.close()
            delay(180)
            if (active.get() && !stopRequested) {
                lastActivityMs = System.currentTimeMillis()
                openSocket(apiKey, nextVoice, personaToUse)
            }
        }
    }

    private fun transition(next: OrbState) {
        currentState = next
        com.jarvis.assistant.service.JarvisRuntimeState.fromOrbState(next)
        onStateChange(next)
    }

    private fun appendTranscriptChunk(buf: StringBuilder, chunk: String): String {
        val trimmed = chunk.trim()
        if (trimmed.isEmpty()) return buf.toString()
        if (buf.isNotEmpty() && !buf.endsWith(" ") && !chunk.startsWith(" ") &&
            trimmed.first() !in listOf('.', ',', '!', '?', ':', ';', '\'')
        ) {
            buf.append(' ')
        }
        buf.append(trimmed)
        if (buf.length > 260) {
            buf.delete(0, buf.length - 260)
        }
        return buf.toString()
    }

    companion object {
        private const val SILENCE_TIMEOUT_MS = 12_000L
        private const val SPEECH_LEVEL_THRESHOLD = 0.08f
        private const val SPEECH_TAIL_MS = 700L
        private const val MAX_RECONNECTS = 2
    }
}
