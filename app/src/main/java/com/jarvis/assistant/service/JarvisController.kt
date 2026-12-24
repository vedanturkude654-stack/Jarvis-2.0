package com.jarvis.assistant.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.VoiceOption
import com.jarvis.assistant.data.WakeLanguageMode
import com.jarvis.assistant.data.WakePhrases
import com.jarvis.assistant.gaming.GamingModeManager
import com.jarvis.assistant.live.LiveVoiceSession
import com.jarvis.assistant.live.VoicePreviewPlayer
import com.jarvis.assistant.notifications.JarvisNotificationListenerService
import com.jarvis.assistant.persona.Persona
import com.jarvis.assistant.persona.PersonaRouter
import com.jarvis.assistant.persona.PersonalityProfile
import com.jarvis.assistant.persona.PersonalityStore
import com.jarvis.assistant.search.GroundedAnswer
import com.jarvis.assistant.search.PlaceholderGroundedSearchRepository
import com.jarvis.assistant.search.SafeUrlValidator
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbPresetStore
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.vision.CameraVisionStreamer
import com.jarvis.assistant.vision.ScreenShareBridge
import com.jarvis.assistant.voiceauth.SpeakerVoiceLock
import com.jarvis.assistant.wake.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class JarvisUiState(
    val orbState: OrbState = OrbState.STANDBY,
    val audioLevel: Float = 0f,
    val statusText: String = OrbState.STANDBY.statusLabel,
    val transientError: String? = null,
    val hasApiKey: Boolean = false,
    val maskedApiKey: String = JarvisPreferences.NOT_SET_LABEL,
    val selectedVoice: VoiceOption = VoiceOption.DEFAULT,
    val wakeWordEnabled: Boolean = true,
    val wakeLanguageMode: WakeLanguageMode = WakeLanguageMode.EN_US,
    val darkTheme: Boolean = true,
    val accessibilityEnabled: Boolean = false,
    val personaHandoffsEnabled: Boolean = true,
    val personaAccentsEnabled: Boolean = true,
    val activePersona: Persona = Persona.JARVIS,
    val defaultPersona: Persona = Persona.JARVIS,
    val activePersonaDisplayName: String = "Jarvis",
    val voiceLockEnrolled: Boolean = false,
    val voiceLockEnabled: Boolean = false,
    val voiceLockStrict: Boolean = false,
    val voiceLockThreshold: Float = JarvisPreferences.DEFAULT_VOICE_LOCK_THRESHOLD,
    val voiceLockScore: Float = 0f,
    val voiceLockVerified: Boolean = false,
    val gamingModeEnabled: Boolean = false,
    val visionModeEnabled: Boolean = false,
    val notificationListenerEnabled: Boolean = false,
    val notificationReaderEnabled: Boolean = false,
    val openSearchInChrome: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val pulseEnabled: Boolean = true,
    val debugVisible: Boolean = false,
    val personalitySwitchToken: Int = 0,
    val memoryCount: Int = 0,
    val memoryLearningEnabled: Boolean = true,
    val latestAnswer: GroundedAnswer? = null
)

/** Singleton arbiter owning wake word supervision, mic handoffs, personality profiles, and grounded search state. */
class JarvisController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val micMutex = Mutex()
    private var errorClearJob: Job? = null
    @Volatile private var wakeSupervisor: ((reason: String, shouldRetry: Boolean) -> Unit)? = null

    val preferences = JarvisPreferences(appContext)
    val personalityStore = PersonalityStore(appContext)
    val memoryStore = com.jarvis.assistant.memory.MemoryStore(
        context = appContext,
        onNameLearned = { name -> preferences.setUserName(name) }
    )
    val orbPresetStore = OrbPresetStore(appContext)
    val voicePreviewPlayer = VoicePreviewPlayer(preferences)
    val speakerVoiceLock = SpeakerVoiceLock(preferences)
    val gamingModeManager = GamingModeManager(preferences.gamingModeEnabled.value)
    private val searchRepository = PlaceholderGroundedSearchRepository()

    private val audioRouter = AudioSessionRouter(appContext)
    private val personaRouter = PersonaRouter()
    private val toolDispatcher = ToolDispatcher(
        context = appContext,
        preferences = preferences,
        searchRepository = searchRepository,
        memoryStore = memoryStore,
        onGroundedAnswer = { answer -> _uiState.update { it.copy(latestAnswer = answer) } },
        onVoiceUpdated = { voice -> _uiState.update { it.copy(selectedVoice = voice) } }
    )

    val screenShareBridge = ScreenShareBridge(appContext) { jpeg ->
        activeSession?.sendVisionFrame(jpeg)
    }

    private val cameraStreamer = CameraVisionStreamer(
        context = appContext,
        onJpegFrame = { jpeg -> activeSession?.sendVisionFrame(jpeg) },
        onError = { msg -> showTransientError(msg) }
    )

    private val wakeWordEngine = WakeWordEngine(
        context = appContext,
        languageModeProvider = { preferences.wakeLanguageMode.value },
        voiceLock = speakerVoiceLock,
        onStopped = { reason, shouldRetry ->
            wakeSupervisor?.invoke(reason, shouldRetry)
        }
    ) { phrase, voiceVerified ->
        scope.launch {
            var confirmLine: String? = null
            val targetPersona = WakePhrases.targetPersonaFor(phrase)
            if (targetPersona != null && preferences.personaHandoffsEnabled.value) {
                if (voiceVerified) {
                    val profile = applyPersonaAtomically(targetPersona)
                    confirmLine = profile.confirmationLine()
                    ServiceLogBuffer.log(
                        "persona",
                        "verified wake switch -> ${profile.displayName} (${profile.voice.voiceName})"
                    )
                } else {
                    ServiceLogBuffer.log(
                        "persona",
                        "refused wake switch to ${targetPersona.id}: voice not verified"
                    )
                    showTransientError("voice verification required to switch modes")
                }
            }
            _uiState.update {
                it.copy(
                    voiceLockScore = speakerVoiceLock.lastScore.value,
                    voiceLockVerified = voiceVerified
                )
            }
            startLiveSession(initialConfirmLine = confirmLine)
        }
    }

    @Volatile private var activeSession: LiveVoiceSession? = null

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    init {
        // Restore remembered personality profile colors/orb/voice on startup.
        val remembered = preferences.activePersona.value
        val profile = personalityStore.profileFor(remembered)
        applyOrbAndVoiceFor(profile)
    }

    private fun buildInitialState(): JarvisUiState {
        val active = preferences.activePersona.value
        val profile = personalityStore.profileFor(active)
        return JarvisUiState(
            hasApiKey = preferences.hasStoredApiKey(),
            maskedApiKey = preferences.maskedApiKey.value,
            selectedVoice = profile.voice,
            wakeWordEnabled = preferences.wakeWordEnabled.value,
            wakeLanguageMode = preferences.wakeLanguageMode.value,
            darkTheme = preferences.darkTheme.value,
            accessibilityEnabled = JarvisAccessibilityService.isEnabled(appContext),
            personaHandoffsEnabled = preferences.personaHandoffsEnabled.value,
            personaAccentsEnabled = preferences.personaAccentsEnabled.value,
            activePersona = active,
            defaultPersona = personalityStore.defaultPersona.value,
            activePersonaDisplayName = profile.displayName,
            voiceLockEnrolled = preferences.hasVoiceprint(),
            voiceLockEnabled = preferences.voiceLockEnabled.value,
            voiceLockStrict = preferences.voiceLockStrict.value,
            voiceLockThreshold = preferences.voiceLockThreshold.value,
            voiceLockScore = speakerVoiceLock.lastScore.value,
            voiceLockVerified = speakerVoiceLock.isLastVoiceVerified(),
            gamingModeEnabled = preferences.gamingModeEnabled.value,
            visionModeEnabled = preferences.visionModeEnabled.value,
            notificationListenerEnabled = JarvisNotificationListenerService.isEnabled(appContext),
            notificationReaderEnabled = preferences.notificationReaderEnabled.value,
            openSearchInChrome = preferences.openSearchInChrome.value,
            batteryUnrestricted = isBatteryOptimizationIgnored(),
            memoryCount = memoryStore.memories.value.size,
            memoryLearningEnabled = memoryStore.learningEnabled.value,
            statusText = computeStatusText(OrbState.STANDBY, preferences.hasStoredApiKey(), null)
        )
    }

    fun attachWakeServiceSupervisor(callback: (reason: String, shouldRetry: Boolean) -> Unit) {
        wakeSupervisor = callback
    }

    fun refreshSystemState() {
        val acc = JarvisAccessibilityService.isEnabled(appContext)
        val notif = JarvisNotificationListenerService.isEnabled(appContext)
        val hasKey = preferences.hasStoredApiKey()
        val active = preferences.activePersona.value
        val profile = personalityStore.profileFor(active)
        _uiState.update { cur ->
            cur.copy(
                accessibilityEnabled = acc,
                notificationListenerEnabled = notif,
                hasApiKey = hasKey,
                maskedApiKey = preferences.maskedApiKey.value,
                selectedVoice = preferences.selectedVoice.value,
                wakeWordEnabled = preferences.wakeWordEnabled.value,
                wakeLanguageMode = preferences.wakeLanguageMode.value,
                darkTheme = preferences.darkTheme.value,
                personaHandoffsEnabled = preferences.personaHandoffsEnabled.value,
                personaAccentsEnabled = preferences.personaAccentsEnabled.value,
                activePersona = active,
                defaultPersona = personalityStore.defaultPersona.value,
                activePersonaDisplayName = profile.displayName,
                voiceLockEnrolled = preferences.hasVoiceprint(),
                voiceLockEnabled = preferences.voiceLockEnabled.value,
                voiceLockStrict = preferences.voiceLockStrict.value,
                voiceLockThreshold = preferences.voiceLockThreshold.value,
                voiceLockScore = speakerVoiceLock.lastScore.value,
                voiceLockVerified = speakerVoiceLock.isLastVoiceVerified(),
                gamingModeEnabled = preferences.gamingModeEnabled.value,
                visionModeEnabled = preferences.visionModeEnabled.value,
                notificationReaderEnabled = preferences.notificationReaderEnabled.value,
                openSearchInChrome = preferences.openSearchInChrome.value,
                batteryUnrestricted = isBatteryOptimizationIgnored(),
                memoryCount = memoryStore.memories.value.size,
                memoryLearningEnabled = memoryStore.learningEnabled.value,
                statusText = computeStatusText(cur.orbState, hasKey, cur.transientError)
            )
        }
    }

    /** Atomically switches active personality, orb style, colors, and voice together. */
    fun applyPersonaAtomically(persona: Persona): PersonalityProfile {
        val profile = personalityStore.profileFor(persona)
        preferences.setActivePersona(persona)
        applyOrbAndVoiceFor(profile)
        _uiState.update {
            it.copy(
                activePersona = persona,
                activePersonaDisplayName = profile.displayName,
                selectedVoice = profile.voice,
                personalitySwitchToken = it.personalitySwitchToken + 1
            )
        }
        return profile
    }

    /** One-tap switch from Personality Settings (owner holding device), with optional spoken confirmation. */
    fun switchPersonaFromSettings(persona: Persona, confirmOutLoud: Boolean = true) {
        val profile = applyPersonaAtomically(persona)
        ServiceLogBuffer.log("persona", "switched from settings -> ${profile.displayName}")
        if (confirmOutLoud && preferences.hasStoredApiKey()) {
            voicePreviewPlayer.previewProfile(profile)
        }
    }

    fun savePersonalityProfile(profile: PersonalityProfile) {
        personalityStore.saveProfile(profile)
        if (profile.persona == preferences.activePersona.value) {
            applyOrbAndVoiceFor(profile)
            _uiState.update {
                it.copy(
                    activePersonaDisplayName = profile.displayName,
                    selectedVoice = profile.voice
                )
            }
        }
    }

    fun resetPersonalityProfile(persona: Persona): PersonalityProfile {
        val def = personalityStore.resetProfile(persona)
        if (persona == preferences.activePersona.value) {
            applyOrbAndVoiceFor(def)
            _uiState.update {
                it.copy(
                    activePersonaDisplayName = def.displayName,
                    selectedVoice = def.voice
                )
            }
        }
        return def
    }

    fun setDefaultPersona(persona: Persona) {
        personalityStore.setDefaultPersona(persona)
        _uiState.update { it.copy(defaultPersona = persona) }
    }

    private fun applyOrbAndVoiceFor(profile: PersonalityProfile) {
        preferences.setVoice(profile.voice)
        val curOrb = orbPresetStore.config.value
        orbPresetStore.updateConfig(
            curOrb.copy(
                modeStyles = profile.modeStylesMap(),
                useStyleDefaultColors = false,
                primaryColorHex = profile.primaryColorHex,
                glowColorHex = profile.glowColorHex
            )
        )
    }

    fun setOpenSearchInChrome(enabled: Boolean) {
        preferences.setOpenSearchInChrome(enabled)
        _uiState.update { it.copy(openSearchInChrome = enabled) }
    }

    fun setMemoryLearningEnabled(enabled: Boolean) {
        memoryStore.setLearningEnabled(enabled)
        _uiState.update { it.copy(memoryLearningEnabled = enabled) }
    }

    fun runInAppSearch(query: String) {
        scope.launch {
            val result = searchRepository.search(query, preferences.getLanguage())
            _uiState.update { it.copy(latestAnswer = result) }
        }
    }

    fun dismissLatestAnswer() {
        _uiState.update { it.copy(latestAnswer = null) }
    }

    /** Opens a validated http/https URL strictly after the user taps a link inside Jarvis. */
    fun openUserTappedLink(url: String) {
        if (!SafeUrlValidator.isAllowedWebUrl(url)) {
            showTransientError("blocked unsafe link")
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
            .onFailure { showTransientError("no browser available") }
    }

    fun onOrbTapped() {
        scope.launch {
            if (activeSession?.isActive() == true) stopActiveSession() else startLiveSession()
        }
    }

    fun startLiveSession(initialConfirmLine: String? = null) {
        scope.launch {
            micMutex.withLock {
                if (activeSession?.isActive() == true) return@withLock
                if (!hasMicPermission()) {
                    showTransientError("mic permission required")
                    ServiceLogBuffer.log("session", "blocked: mic permission missing")
                    return@withLock
                }
                if (!preferences.hasStoredApiKey()) {
                    _uiState.update {
                        it.copy(
                            hasApiKey = false,
                            orbState = OrbState.STANDBY,
                            statusText = computeStatusText(OrbState.STANDBY, false, null)
                        )
                    }
                    ServiceLogBuffer.log("session", "blocked: API key missing")
                    return@withLock
                }
                if (audioRouter.isExternalCallOrAudioBusy()) {
                    showTransientError("audio busy")
                    ServiceLogBuffer.log("session", "blocked: external call/audio busy")
                    return@withLock
                }

                voicePreviewPlayer.stop()
                wakeWordEngine.stopAndRelease()
                ServiceLogBuffer.log("session", "starting LiveVoiceSession")

                val session = LiveVoiceSession(
                    preferences = preferences,
                    personalityStore = personalityStore,
                    memoryStore = memoryStore,
                    audioRouter = audioRouter,
                    toolDispatcher = toolDispatcher,
                    personaRouter = personaRouter,
                    gamingModeManager = gamingModeManager,
                    isVoiceVerifiedForSwitch = { speakerVoiceLock.isLastVoiceVerified() },
                    onStateChange = { next ->
                        _uiState.update { cur ->
                            cur.copy(
                                orbState = next,
                                statusText = computeStatusText(next, cur.hasApiKey, cur.transientError)
                            )
                        }
                        JarvisForegroundService.updateStatus(appContext, next.statusLabel, showStop = true)
                    },
                    onAudioLevel = { level -> _uiState.update { it.copy(audioLevel = level) } },
                    onPersonaChanged = { persona -> applyPersonaAtomically(persona) },
                    onTransientError = { msg -> showTransientError(msg) },
                    onSessionEnded = {
                        activeSession = null
                        cameraStreamer.stop()
                        ServiceLogBuffer.log("session", "ended; resuming wake listener")
                        _uiState.update { cur ->
                            cur.copy(
                                orbState = OrbState.STANDBY,
                                audioLevel = 0f,
                                statusText = computeStatusText(OrbState.STANDBY, cur.hasApiKey, cur.transientError)
                            )
                        }
                        JarvisForegroundService.updateStatus(appContext, "listening for hey jarvis", showStop = true)
                        ensureWakeWordRunning()
                    }
                )
                activeSession = session
                val started = session.start(initialConfirmLine)
                if (!started) {
                    activeSession = null
                    ensureWakeWordRunningLocked()
                } else if (preferences.visionModeEnabled.value && hasCameraPermission()) {
                    cameraStreamer.start()
                }
            }
        }
    }

    fun stopActiveSession() {
        cameraStreamer.stop()
        screenShareBridge.stop()
        val session = activeSession
        activeSession = null
        session?.stop(playChime = false)
    }

    fun startScreenShare(resultCode: Int, data: Intent): Boolean =
        screenShareBridge.start(resultCode, data)

    fun ensureWakeWordRunning() {
        scope.launch { micMutex.withLock { ensureWakeWordRunningLocked() } }
    }

    fun pauseWakeWord() {
        wakeWordEngine.stopAndRelease()
    }

    private fun ensureWakeWordRunningLocked() {
        if (activeSession?.isActive() == true) return
        if (!preferences.wakeWordEnabled.value) {
            wakeWordEngine.stopAndRelease()
            ServiceLogBuffer.setStatus(WakeServiceStatus.PAUSED, "wake word disabled in settings")
            return
        }
        if (!hasMicPermission()) {
            ServiceLogBuffer.setStatus(WakeServiceStatus.ERROR, "RECORD_AUDIO permission missing")
            return
        }
        if (audioRouter.isExternalCallOrAudioBusy()) {
            ServiceLogBuffer.log("wake", "audio busy, waiting before starting AudioRecord")
            return
        }
        if (!wakeWordEngine.isRunning()) {
            val ok = wakeWordEngine.start()
            if (ok) ServiceLogBuffer.setStatus(WakeServiceStatus.RUNNING)
        }
    }

    fun setWakeWordEnabled(enabled: Boolean) {
        preferences.setWakeWordEnabled(enabled)
        _uiState.update { it.copy(wakeWordEnabled = enabled) }
        if (enabled && hasMicPermission()) {
            JarvisForegroundService.start(appContext)
            ensureWakeWordRunning()
        } else {
            pauseWakeWord()
            JarvisForegroundService.stop(appContext)
        }
    }

    fun toggleWakeLanguageMode() {
        val next = if (preferences.wakeLanguageMode.value == WakeLanguageMode.EN_US) {
            WakeLanguageMode.HINGLISH_MARATHI
        } else {
            WakeLanguageMode.EN_US
        }
        preferences.setWakeLanguageMode(next)
        _uiState.update { it.copy(wakeLanguageMode = next) }
        scope.launch {
            micMutex.withLock {
                wakeWordEngine.stopAndRelease()
                ensureWakeWordRunningLocked()
            }
        }
    }

    fun setDarkTheme(dark: Boolean) {
        preferences.setDarkTheme(dark)
        _uiState.update { it.copy(darkTheme = dark) }
    }

    fun setVoice(voice: VoiceOption) {
        preferences.setVoice(voice)
        _uiState.update { it.copy(selectedVoice = voice) }
    }

    fun saveApiKey(rawKey: String) {
        preferences.saveApiKey(rawKey)
        refreshSystemState()
    }

    fun clearApiKey() {
        preferences.clearApiKey()
        refreshSystemState()
    }

    fun setPersonaHandoffsEnabled(enabled: Boolean) {
        preferences.setPersonaHandoffsEnabled(enabled)
        _uiState.update { it.copy(personaHandoffsEnabled = enabled) }
        if (!enabled) applyPersonaAtomically(personalityStore.defaultPersona.value)
    }

    fun setPersonaAccentsEnabled(enabled: Boolean) {
        preferences.setPersonaAccentsEnabled(enabled)
        _uiState.update { it.copy(personaAccentsEnabled = enabled) }
    }

    fun setGamingModeEnabled(enabled: Boolean) {
        preferences.setGamingModeEnabled(enabled)
        gamingModeManager.setEnabled(enabled)
        _uiState.update { it.copy(gamingModeEnabled = enabled) }
    }

    fun setVisionModeEnabled(enabled: Boolean) {
        preferences.setVisionModeEnabled(enabled)
        if (!enabled) {
            cameraStreamer.stop()
            screenShareBridge.stop()
        } else if (activeSession?.isActive() == true && hasCameraPermission()) {
            cameraStreamer.start()
        }
        _uiState.update { it.copy(visionModeEnabled = enabled) }
    }

    fun setNotificationReaderEnabled(enabled: Boolean) {
        preferences.setNotificationReaderEnabled(enabled)
        _uiState.update { it.copy(notificationReaderEnabled = enabled) }
    }

    fun setVoiceLockEnabled(enabled: Boolean) {
        preferences.setVoiceLockEnabled(enabled)
        _uiState.update { it.copy(voiceLockEnabled = enabled) }
    }

    fun setVoiceLockStrict(strict: Boolean) {
        preferences.setVoiceLockStrict(strict)
        _uiState.update { it.copy(voiceLockStrict = strict) }
    }

    fun setVoiceLockThreshold(threshold: Float) {
        preferences.setVoiceLockThreshold(threshold)
        _uiState.update { it.copy(voiceLockThreshold = preferences.voiceLockThreshold.value) }
    }

    fun toggleDebugVisible() {
        _uiState.update { it.copy(debugVisible = !it.debugVisible) }
    }

    fun setDebugState(state: OrbState) {
        _uiState.update { cur ->
            cur.copy(
                orbState = state,
                statusText = computeStatusText(state, cur.hasApiKey, null),
                transientError = null
            )
        }
    }

    fun setDebugAudioLevel(level: Float) {
        _uiState.update { it.copy(audioLevel = level.coerceIn(0f, 1f)) }
    }

    fun togglePulseEnabled() {
        _uiState.update { it.copy(pulseEnabled = !it.pulseEnabled) }
    }

    fun cycleDebugPersona() {
        val values = Persona.entries
        val next = values[(values.indexOf(_uiState.value.activePersona) + 1) % values.size]
        applyPersonaAtomically(next)
    }

    fun isBatteryOptimizationIgnored(): Boolean {
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(appContext.packageName)
    }

    fun showTransientError(message: String) {
        errorClearJob?.cancel()
        val cleaned = message.trim().lowercase().take(56)
        _uiState.update { cur -> cur.copy(transientError = cleaned, statusText = cleaned) }
        errorClearJob = scope.launch {
            delay(ERROR_DISPLAY_MS)
            _uiState.update { cur ->
                cur.copy(
                    transientError = null,
                    statusText = computeStatusText(cur.orbState, cur.hasApiKey, null)
                )
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    private fun computeStatusText(state: OrbState, hasApiKey: Boolean, transientError: String?): String {
        if (!transientError.isNullOrBlank()) return transientError
        if (!hasApiKey && state == OrbState.STANDBY) return "add your api key in settings"
        return state.statusLabel
    }

    companion object {
        private const val ERROR_DISPLAY_MS = 4_500L
        @Volatile private var instance: JarvisController? = null

        fun get(context: Context): JarvisController =
            instance ?: synchronized(this) {
                instance ?: JarvisController(context).also { instance = it }
            }
    }
}
