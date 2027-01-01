package com.jarvis.assistant.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.jarvis.assistant.ai.AiProviderPreset
import com.jarvis.assistant.ai.AiProviderStore
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.data.AppPreferencesStore
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.data.NoteStore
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
import com.jarvis.assistant.planner.AgentTaskRunner
import com.jarvis.assistant.planner.TaskHistoryStore
import com.jarvis.assistant.planner.TaskPlanner
import com.jarvis.assistant.planner.TaskProgress
import com.jarvis.assistant.routines.JarvisRoutine
import com.jarvis.assistant.routines.RoutineStore
import com.jarvis.assistant.search.GeminiGroundedSearchRepository
import com.jarvis.assistant.search.GroundedAnswer
import com.jarvis.assistant.search.SafeUrlValidator
import com.jarvis.assistant.tools.MusicToolExecutor
import com.jarvis.assistant.tools.QuickCommandParser
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbPresetStore
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.vision.CameraVisionStreamer
import com.jarvis.assistant.vision.ImageVisionAnalyzer
import com.jarvis.assistant.vision.ScreenShareBridge
import com.jarvis.assistant.vision.ScreenVisionService
import com.jarvis.assistant.vision.VisionAnalysisResult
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
    val activeAiProvider: AiProviderPreset = AiProviderPreset.GEMINI,
    val activeAiModel: String = AiProviderPreset.GEMINI.defaultModel,
    val selectedVoice: VoiceOption = VoiceOption.DEFAULT,
    val wakeWordEnabled: Boolean = true,
    val wakeLanguageMode: WakeLanguageMode = WakeLanguageMode.EN_US,
    val wakeWordSensitivity: Float = JarvisPreferences.DEFAULT_WAKE_SENSITIVITY,
    val darkTheme: Boolean = true,
    val accessibilityEnabled: Boolean = false,
    val screenVisionActive: Boolean = false,
    val overlayGranted: Boolean = false,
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
    val crowdModeEnabled: Boolean = true,
    val liquidGlassEnabled: Boolean = true,
    val liquidGlassIntensity: Float = JarvisPreferences.DEFAULT_GLASS_INTENSITY,
    val glassClarityBlurDp: Float = JarvisPreferences.DEFAULT_GLASS_CLARITY_BLUR_DP,
    val elasticBounceEnabled: Boolean = true,
    val sfxMuted: Boolean = false,
    val hapticFeedbackEnabled: Boolean = true,
    val batteryUnrestricted: Boolean = false,
    val pulseEnabled: Boolean = true,
    val debugVisible: Boolean = false,
    val personalitySwitchToken: Int = 0,
    val memoryCount: Int = 0,
    val memoryLearningEnabled: Boolean = true,
    val preferredMusicApp: String? = null,
    val notesCount: Int = 0,
    val taskHistoryCount: Int = 0,
    val activeVisionResult: VisionAnalysisResult? = null,
    val latestAnswer: GroundedAnswer? = null,
    val lastUserTranscript: String? = null,
    val lastAssistantTranscript: String? = null,
    val taskProgress: TaskProgress? = null,
    val routineCount: Int = 0,
    val wakeServiceStatus: WakeServiceStatus = WakeServiceStatus.STOPPED
)

/** Singleton arbiter owning wake word supervision, mic handoffs, Agent Mode, smart tasks, and on-demand Vision. */
class JarvisController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val micMutex = Mutex()
    private var errorClearJob: Job? = null
    private var transcriptClearJob: Job? = null
    private var progressClearJob: Job? = null
    @Volatile private var wakeSupervisor: ((reason: String, shouldRetry: Boolean) -> Unit)? = null
    @Volatile private var screenVisionRequester: (() -> Boolean)? = null
    @Volatile private var pendingPausedGoal: String? = null
    @Volatile private var pendingPauseReason: String? = null

    val preferences = JarvisPreferences(appContext)
    val aiProviderStore = AiProviderStore(appContext, preferences)
    val personalityStore = PersonalityStore(appContext)
    val routineStore = RoutineStore(appContext)
    val noteStore = NoteStore(appContext)
    val appPreferencesStore = AppPreferencesStore(appContext)
    val taskHistoryStore = TaskHistoryStore(appContext)
    val musicToolExecutor = MusicToolExecutor(appContext, appPreferencesStore)
    val imageVisionAnalyzer = ImageVisionAnalyzer(preferences)
    val taskPlanner = TaskPlanner()
    val memoryStore = com.jarvis.assistant.memory.MemoryStore(
        context = appContext,
        onNameLearned = { name -> preferences.setUserName(name) }
    )
    val orbPresetStore = OrbPresetStore(appContext)
    val glassDockConfigStore = com.jarvis.assistant.ui.theme.GlassDockConfigStore(appContext)
    val voicePreviewPlayer = VoicePreviewPlayer(
        preferences = preferences,
        onPlaybackStarted = { pauseWakeWord() },
        onPlaybackEnded = {
            if (activeSession?.isActive() != true) ensureWakeWordRunning()
        }
    )
    val speakerVoiceLock = SpeakerVoiceLock(preferences)
    val gamingModeManager = GamingModeManager(preferences.gamingModeEnabled.value)
    private val searchRepository = GeminiGroundedSearchRepository(preferences, aiProviderStore)

    private val audioRouter = AudioSessionRouter(appContext)
    private val failureSpeaker = com.jarvis.assistant.audio.FailureSpeaker(
        context = appContext,
        onSpeakStart = { pauseWakeWord() },
        onSpeakDone = {
            if (activeSession?.isActive() != true) ensureWakeWordRunning()
        }
    )
    val personaSfxEngine = com.jarvis.assistant.audio.PersonaSfxEngine()
    private val personaRouter = PersonaRouter()
    private val toolDispatcher = ToolDispatcher(
        context = appContext,
        preferences = preferences,
        planner = taskPlanner,
        routineStore = routineStore,
        searchRepository = searchRepository,
        memoryStore = memoryStore,
        noteStore = noteStore,
        appPrefsStore = appPreferencesStore,
        musicExecutor = musicToolExecutor,
        taskHistoryStore = taskHistoryStore,
        onStartScreenVision = { requestScreenVisionFromUiOrVoice() },
        onStopScreenVision = { stopScreenVision() },
        onAnalyzeScreen = { question -> analyzeCurrentScreenSync(question) },
        onGroundedAnswer = { answer -> _uiState.update { it.copy(latestAnswer = answer) } },
        onVoiceUpdated = { voice -> _uiState.update { it.copy(selectedVoice = voice) } }
    )

    val agentTaskRunner = AgentTaskRunner(
        preferences = preferences,
        planner = taskPlanner,
        executeTool = { name, args -> toolDispatcher.execute(name, args) },
        taskHistoryStore = taskHistoryStore,
        routineStore = routineStore,
        aiProviderStore = aiProviderStore,
        onStatusHint = { hint ->
            val clean = hint.take(72)
            val curPhase = JarvisRuntimeState.state.value.phase
            if (curPhase == AssistantPhase.THINKING || curPhase == AssistantPhase.STANDBY || curPhase == AssistantPhase.LISTENING) {
                JarvisRuntimeState.setThinking(clean)
            }
            _uiState.update { it.copy(statusText = clean.take(56)) }
        },
        onProgressSpeak = { line ->
            val session = activeSession
            if (session != null && session.isActive() && !session.isReconnecting()) {
                session.speakShortUpdate(line)
            }
        }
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
        activePersonaProvider = { preferences.activePersona.value },
        crowdModeProvider = { preferences.crowdModeEnabled.value },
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

    private val voiceProgressThrottler = com.jarvis.assistant.scoped.VoiceProgressThrottler()

    init {
        toolDispatcher.setGoalRunner { goal, confirmed ->
            agentTaskRunner.runGoal(goal, userConfirmed = confirmed)
        }
        // Single shared state drives voice announcements alongside Compose UI and floating bubble.
        JarvisRuntimeState.setVoiceListener { _, spokenLine ->
            val session = activeSession
            if (session != null && session.isActive() && !session.isReconnecting()) {
                session.speakShortUpdate(spokenLine)
            }
        }
        com.jarvis.assistant.scoped.ScopedProgressPipeline.setEventListener { event ->
            val session = activeSession
            val liveActive = session != null && session.isActive() && !session.isReconnecting()
            val isSpeaking = JarvisRuntimeState.state.value.phase == AssistantPhase.SPEAKING
            if (liveActive && voiceProgressThrottler.shouldSpeak(event, isAudioPlaying = isSpeaking)) {
                val line = voiceProgressThrottler.formatMilestone(
                    event = event,
                    language = preferences.getLanguage(),
                    isFemale = preferences.selectedVoice.value.isFemale
                )
                session?.speakShortUpdate(line)
            }
        }
        val remembered = preferences.activePersona.value
        val profile = personalityStore.profileFor(remembered)
        applyOrbAndVoiceFor(profile)

        scope.launch {
            taskPlanner.progress.collect { progress ->
                _uiState.update { it.copy(taskProgress = progress) }
                if (progress != null && !progress.isRunning) {
                    progressClearJob?.cancel()
                    progressClearJob = scope.launch {
                        delay(PROGRESS_AUTO_CLEAR_MS)
                        if (taskPlanner.progress.value?.isRunning == false) {
                            taskPlanner.clearProgress()
                        }
                    }
                }
            }
        }
        scope.launch {
            routineStore.routines.collect { list ->
                _uiState.update { it.copy(routineCount = list.size) }
            }
        }
        scope.launch {
            noteStore.notes.collect { list ->
                _uiState.update { it.copy(notesCount = list.size) }
            }
        }
        scope.launch {
            taskHistoryStore.entries.collect { list ->
                _uiState.update { it.copy(taskHistoryCount = list.size) }
            }
        }
        scope.launch {
            appPreferencesStore.musicAppLabel.collect { lbl ->
                _uiState.update { it.copy(preferredMusicApp = lbl) }
            }
        }
        scope.launch {
            ScreenVisionService.isRunning.collect { running ->
                _uiState.update { it.copy(screenVisionActive = running) }
            }
        }
        scope.launch {
            ServiceLogBuffer.status.collect { st ->
                _uiState.update { it.copy(wakeServiceStatus = st) }
            }
        }
    }

    private fun buildInitialState(): JarvisUiState {
        val active = preferences.activePersona.value
        val profile = personalityStore.profileFor(active)
        val hasUsableKey = aiProviderStore.hasUsableActiveConfig()
        return JarvisUiState(
            hasApiKey = hasUsableKey,
            maskedApiKey = preferences.maskedApiKey.value,
            activeAiProvider = aiProviderStore.activePreset.value,
            activeAiModel = aiProviderStore.activeModel.value,
            selectedVoice = profile.voice,
            wakeWordEnabled = preferences.wakeWordEnabled.value,
            wakeLanguageMode = preferences.wakeLanguageMode.value,
            darkTheme = preferences.darkTheme.value,
            accessibilityEnabled = JarvisAccessibilityService.isEnabled(appContext),
            screenVisionActive = ScreenVisionService.isRunning.value,
            overlayGranted = Settings.canDrawOverlays(appContext),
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
            crowdModeEnabled = preferences.crowdModeEnabled.value,
            liquidGlassEnabled = preferences.liquidGlassEnabled.value,
            liquidGlassIntensity = preferences.liquidGlassIntensity.value,
            hapticFeedbackEnabled = preferences.hapticFeedbackEnabled.value,
            batteryUnrestricted = isBatteryOptimizationIgnored(),
            memoryCount = memoryStore.memories.value.size,
            memoryLearningEnabled = memoryStore.learningEnabled.value,
            preferredMusicApp = appPreferencesStore.musicAppLabel.value,
            notesCount = noteStore.notes.value.size,
            taskHistoryCount = taskHistoryStore.entries.value.size,
            routineCount = routineStore.routines.value.size,
            wakeServiceStatus = ServiceLogBuffer.status.value,
            statusText = computeStatusText(OrbState.STANDBY, hasUsableKey, null)
        )
    }

    fun attachWakeServiceSupervisor(callback: (reason: String, shouldRetry: Boolean) -> Unit) {
        wakeSupervisor = callback
    }

    fun attachScreenVisionRequester(callback: () -> Boolean) {
        screenVisionRequester = callback
    }

    fun isExternalAudioBusy(): Boolean = audioRouter.isExternalCallOrAudioBusy()

    fun shouldResumeWakeListener(): Boolean =
        preferences.wakeWordEnabled.value &&
            hasMicPermission() &&
            activeSession?.isActive() != true &&
            !audioRouter.isExternalCallOrAudioBusy() &&
            !wakeWordEngine.isRunning() &&
            ServiceLogBuffer.status.value != WakeServiceStatus.ERROR

    fun refreshSystemState() {
        val notif = JarvisNotificationListenerService.isEnabled(appContext)
        val hasKey = aiProviderStore.hasUsableActiveConfig()
        val active = preferences.activePersona.value
        val profile = personalityStore.profileFor(active)
        _uiState.update { cur ->
            cur.copy(
                accessibilityEnabled = JarvisAccessibilityService.isEnabled(appContext),
                screenVisionActive = ScreenVisionService.isRunning.value,
                overlayGranted = Settings.canDrawOverlays(appContext),
                notificationListenerEnabled = notif,
                hasApiKey = hasKey,
                maskedApiKey = preferences.maskedApiKey.value,
                activeAiProvider = aiProviderStore.activePreset.value,
                activeAiModel = aiProviderStore.activeModel.value,
                selectedVoice = preferences.selectedVoice.value,
                wakeWordEnabled = preferences.wakeWordEnabled.value,
                wakeLanguageMode = preferences.wakeLanguageMode.value,
                wakeWordSensitivity = preferences.wakeWordSensitivity.value,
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
                crowdModeEnabled = preferences.crowdModeEnabled.value,
                liquidGlassEnabled = preferences.liquidGlassEnabled.value,
                liquidGlassIntensity = preferences.liquidGlassIntensity.value,
                glassClarityBlurDp = preferences.glassClarityBlurDp.value,
                elasticBounceEnabled = preferences.elasticBounceEnabled.value,
                sfxMuted = preferences.sfxMuted.value,
                hapticFeedbackEnabled = preferences.hapticFeedbackEnabled.value,
                batteryUnrestricted = isBatteryOptimizationIgnored(),
                memoryCount = memoryStore.memories.value.size,
                memoryLearningEnabled = memoryStore.learningEnabled.value,
                preferredMusicApp = appPreferencesStore.musicAppLabel.value,
                notesCount = noteStore.notes.value.size,
                taskHistoryCount = taskHistoryStore.entries.value.size,
                routineCount = routineStore.routines.value.size,
                wakeServiceStatus = ServiceLogBuffer.status.value,
                statusText = computeStatusText(cur.orbState, hasKey, cur.transientError)
            )
        }
    }

    /** Runs a multi-step routine immediately from a Home pill, Routines screen, or quick command. */
    fun runRoutine(routine: JarvisRoutine) {
        scope.launch {
            progressClearJob?.cancel()
            updateUserTranscript(routine.name.lowercase())
            _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "running ${routine.name.lowercase()}") }
            val outcome = toolDispatcher.runRoutine(routine)
            val summary = outcome.response.get("summary")?.asString ?: "${routine.name} done"
            updateAssistantTranscript(summary)
            _uiState.update { cur ->
                val restored = if (activeSession?.isActive() == true) cur.orbState else OrbState.STANDBY
                cur.copy(
                    orbState = restored,
                    statusText = summary.lowercase().take(56)
                )
            }
            if (activeSession?.isActive() != true) {
                delay(2_800)
                _uiState.update { cur ->
                    if (cur.orbState == OrbState.STANDBY && cur.transientError == null) {
                        cur.copy(statusText = computeStatusText(OrbState.STANDBY, cur.hasApiKey, null))
                    } else cur
                }
            }
        }
    }

    /**
     * Executes a silent/typed command from HomeScreen:
     * 0. Stop phrases ("stop", "थांब") or mid-run steering while Agent Mode is active
     * 1. Matches a built-in/custom multi-step routine first (zero latency)
     * 2. Matches common direct device/math/music/vision/navigation commands (zero latency)
     * 3. Forwards to active Gemini Live session, live grounded search, or Agent Mode
     */
    fun submitCommand(rawText: String) {
        val text = rawText.trim()
        if (text.isBlank()) return
        if (QuickCommandParser.isStopPhrase(text)) {
            cancelCurrentTask()
            return
        }
        if (agentTaskRunner.isRunning()) {
            updateUserTranscript(text)
            agentTaskRunner.steer(text)
            return
        }
        val pausedGoal = pendingPausedGoal
        if (pausedGoal != null) {
            val pausedReason = pendingPauseReason ?: "user_step"
            val isResume = QuickCommandParser.isResumePhrase(text)
            if (isResume || pausedReason == "missing_details") {
                pendingPausedGoal = null
                pendingPauseReason = null
                updateUserTranscript(text)
                val resumeCtx = if (pausedReason == "missing_details" && !isResume) {
                    "User answered your missing-detail question with: \"$text\". Continue the original goal using this detail."
                } else {
                    "User completed the $pausedReason step and asked to resume. Inspect the current screen first and continue the goal."
                }
                scope.launch {
                    JarvisRuntimeState.setThinking("resuming...")
                    _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "resuming...") }
                    val resumed = agentTaskRunner.runGoal(pausedGoal, resumeContext = resumeCtx)
                    if (resumed.needsUserAction) {
                        pendingPausedGoal = pausedGoal
                        pendingPauseReason = resumed.pauseReason ?: "user_step"
                    }
                    val reply = resumed.pausePrompt ?: resumed.summary
                    updateAssistantTranscript(reply)
                    val liveActive = activeSession?.isActive() == true
                    if (!liveActive) {
                        if (resumed.ok && !resumed.needsUserAction) {
                            JarvisRuntimeState.setDone(reply.lowercase().take(56))
                        } else if (!resumed.ok) {
                            JarvisRuntimeState.setError(reply)
                        } else {
                            JarvisRuntimeState.setStandby(reply.lowercase().take(56))
                        }
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            orbState = if (liveActive) cur.orbState else OrbState.STANDBY,
                            statusText = reply.lowercase().take(56)
                        )
                    }
                    if ((!resumed.ok || resumed.needsUserAction) && !isLiveOrReconnecting()) {
                        failureSpeaker.speak(reply)
                    }
                }
                return
            }
        }
        val customPersonaNames = personalityStore.profiles.value.mapValues { it.value.displayName }
        val requestedPersona = personaRouter.detectRequestedPersona(text, customPersonaNames)
        if (requestedPersona != null && preferences.personaHandoffsEnabled.value) {
            updateUserTranscript(text)
            val profile = applyPersonaAtomically(requestedPersona)
            val confirm = profile.confirmationLine()
            updateAssistantTranscript(confirm)
            _uiState.update { it.copy(statusText = "switched to ${profile.displayName.lowercase()}") }
            // applyPersonaAtomically already calls restartWithPersona(confirmOutLoud = true) if live is active.
            if (!isLiveOrReconnecting() && preferences.hasStoredApiKey()) {
                voicePreviewPlayer.previewProfile(profile)
            }
            return
        }
        scope.launch {
            val routine = QuickCommandParser.matchRoutine(text, routineStore)
            if (routine != null) {
                runRoutine(routine)
                return@launch
            }
            val parsed = QuickCommandParser.parseDirectCommand(text)
            if (parsed != null) {
                updateUserTranscript(text)
                _uiState.update { it.copy(statusText = parsed.label) }
                val outcome = toolDispatcher.execute(parsed.tool, parsed.args)
                val ok = outcome.response.get("ok")?.asBoolean == true
                val reply = when {
                    parsed.tool == "calculate" && ok ->
                        "${parsed.args.get("expression")?.asString} = ${outcome.response.get("result")?.asString}"
                    parsed.tool == "get_device_status" && ok -> {
                        val b = outcome.response.get("battery_percent")?.asInt ?: -1
                        val chg = if (outcome.response.get("charging")?.asBoolean == true) " (charging)" else ""
                        val net = outcome.response.get("network")?.asString ?: "unknown"
                        val mv = outcome.response.get("media_volume_percent")?.asInt ?: 0
                        "battery $b%$chg · $net · media $mv%"
                    }
                    parsed.tool == "read_screen" && ok -> {
                        val screenText = outcome.response.get("screen_text")?.asString.orEmpty()
                        val src = outcome.response.get("source")?.asString ?: "screen"
                        _uiState.update {
                            it.copy(
                                activeVisionResult = VisionAnalysisResult(
                                    ok = true,
                                    question = text,
                                    answerText = screenText
                                )
                            )
                        }
                        "read screen via $src"
                    }
                    parsed.tool == "read_screen" && !ok -> {
                        val msg = outcome.response.get("message")?.asString
                            ?: "This screen is protected or unreadable."
                        _uiState.update {
                            it.copy(
                                activeVisionResult = VisionAnalysisResult(
                                    ok = false,
                                    question = text,
                                    answerText = msg,
                                    isProtectedOrUnreadable = outcome.response.get("protected_or_unreadable")?.asBoolean == true,
                                    error = outcome.response.get("error")?.asString
                                )
                            )
                        }
                        msg
                    }
                    parsed.tool == "play_music" && !ok && outcome.response.get("error")?.asString == "music_app_not_set" -> {
                        val apps = outcome.response.getAsJsonArray("installed_music_apps")
                            ?.mapNotNull { it.asString }?.joinToString(", ").orEmpty()
                        if (apps.isNotBlank()) "Which music app should I use? Say 'use <app> from now': $apps"
                        else "No music app found on this phone."
                    }
                    parsed.tool == "play_music" && ok && outcome.response.get("auto_started")?.asBoolean == false ->
                        outcome.response.get("message")?.asString ?: "Opened search results — tap a song to play."
                    ok -> outcome.response.get("message")?.asString ?: parsed.label
                    else -> outcome.response.get("message")?.asString ?: outcome.response.get("error")?.asString ?: "could not run command"
                }
                updateAssistantTranscript(reply)
                _uiState.update { it.copy(statusText = reply.lowercase().take(56)) }
                return@launch
            }
            val live = activeSession
            if (live != null && live.isActive() && live.sendUserText(text)) {
                return@launch
            }
            updateUserTranscript(text)
            if (aiProviderStore.hasUsableActiveConfig()) {
                if (!com.jarvis.assistant.audio.FailureSpeaker.isNetworkAvailable(appContext)) {
                    showTransientError("No internet connection. Check Wi-Fi or mobile data.")
                    return@launch
                }
                val isActionGoal = Regex(
                    "\\b(in chrome|on chrome|open chrome|open website|go to |visit |click |tap |scroll |swipe |fill |log ?in|sign ?in|on youtube|on amazon|on flipkart|on instagram|on whatsapp)\\b",
                    RegexOption.IGNORE_CASE
                ).containsMatchIn(text)
                val isQuestion = !isActionGoal && (text.contains('?') ||
                    Regex("^(what|who|where|when|why|how|which|tell me|explain|research|search|look up|find|latest|news|weather|price|score|compare)\\b", RegexOption.IGNORE_CASE)
                        .containsMatchIn(text))
                if (isQuestion) {
                    JarvisRuntimeState.setThinking("researching...")
                    _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "researching...") }
                    val result = runCatching {
                        searchRepository.search(text, preferences.getLanguage())
                    }.getOrElse { err ->
                        com.jarvis.assistant.search.GroundedAnswer(
                            query = text,
                            answerText = "Research error: ${err.message?.take(140) ?: err::class.java.simpleName}",
                            sources = emptyList(),
                            suggestions = emptyList(),
                            isPlaceholder = false,
                            ok = false,
                            errorKind = err::class.java.simpleName,
                            providerUsed = "error",
                            grounded = false
                        )
                    }
                    val safeAnswer = com.jarvis.assistant.search.GeminiGroundedSearchRepository.sanitizeAnswerText(result.answerText)
                        ?: "Research failed (${result.errorKind ?: "empty_response"}). Please try again."
                    val sanitized = result.copy(answerText = safeAnswer)
                    val liveActive = activeSession?.isActive() == true
                    if (!liveActive) {
                        if (!sanitized.ok || sanitized.isPlaceholder) {
                            JarvisRuntimeState.setError(safeAnswer)
                        } else {
                            JarvisRuntimeState.setDone(safeAnswer.take(120))
                        }
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            latestAnswer = sanitized,
                            orbState = if (liveActive) cur.orbState else OrbState.STANDBY,
                            statusText = if (!sanitized.ok) safeAnswer.lowercase().take(56)
                            else computeStatusText(OrbState.STANDBY, cur.hasApiKey, null)
                        )
                    }
                    updateAssistantTranscript(safeAnswer)
                    val liveSession = activeSession
                    if (liveSession != null && liveSession.isActive() && !liveSession.isReconnecting()) {
                        liveSession.speakShortUpdate(safeAnswer.take(260))
                    } else if (!isLiveOrReconnecting() && (!sanitized.ok || sanitized.isPlaceholder)) {
                        failureSpeaker.speak(safeAnswer)
                    }
                } else {
                    JarvisRuntimeState.setThinking("planning...")
                    _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "planning...") }
                    val goalResult = agentTaskRunner.runGoal(text)
                    if (goalResult.needsUserAction) {
                        pendingPausedGoal = text
                        pendingPauseReason = goalResult.pauseReason ?: "user_step"
                    } else {
                        pendingPausedGoal = null
                        pendingPauseReason = null
                    }
                    val displaySummary = goalResult.pausePrompt ?: goalResult.summary
                    updateAssistantTranscript(displaySummary)
                    val liveActive = activeSession?.isActive() == true
                    if (!liveActive) {
                        if (goalResult.ok && !goalResult.needsUserAction) {
                            JarvisRuntimeState.setDone(displaySummary.lowercase().take(56))
                        } else if (!goalResult.ok) {
                            JarvisRuntimeState.setError(displaySummary)
                        } else {
                            JarvisRuntimeState.setStandby(displaySummary.lowercase().take(56))
                        }
                    }
                    _uiState.update { cur ->
                        cur.copy(
                            orbState = if (liveActive) cur.orbState else OrbState.STANDBY,
                            statusText = displaySummary.lowercase().take(56)
                        )
                    }
                    if ((!goalResult.ok || goalResult.needsUserAction) && !isLiveOrReconnecting()) {
                        failureSpeaker.speak(displaySummary)
                    }
                }
            } else {
                showTransientError("Add your API key in Settings -> AI Provider first.")
                runInAppSearch(text)
            }
        }
    }

    fun cancelCurrentTask() {
        pendingPausedGoal = null
        pendingPauseReason = null
        toolDispatcher.cancelCurrentTask()
        agentTaskRunner.cancelActiveRequest()
        failureSpeaker.stop()
        if (activeSession?.isActive() == true) {
            stopActiveSession()
        }
        showTransientError("Stopped.", speak = false)
    }

    fun dismissTaskProgress() {
        taskPlanner.clearProgress()
    }

    fun cancelScopedTask(taskId: String) {
        toolDispatcher.scopedEngine.cancelScopedTask(taskId)
    }

    fun confirmOpenScopedDownload(artifact: com.jarvis.assistant.scoped.VerifiedDownloadArtifact) {
        val opened = toolDispatcher.scopedEngine.openConfirmedArtifact(artifact)
        if (opened) {
            ServiceLogBuffer.log("scoped", "user confirmed open/install: ${artifact.fileName} (${artifact.host})")
            com.jarvis.assistant.scoped.ScopedProgressPipeline.clear(artifact.taskId)
        } else {
            showTransientError("No app available to open ${artifact.fileName}.")
        }
    }

    fun dismissScopedProgress(taskId: String) {
        com.jarvis.assistant.scoped.ScopedProgressPipeline.clear(taskId)
    }

    fun deleteCustomRoutine(idOrName: String): Boolean =
        routineStore.deleteCustomRoutine(idOrName)

    fun saveNote(title: String, content: String) {
        noteStore.createOrUpdate(title, content)
    }

    fun deleteNote(id: String) {
        noteStore.delete(id)
    }

    fun deleteTaskHistoryEntry(id: String) {
        taskHistoryStore.delete(id)
    }

    fun clearTaskHistory() {
        taskHistoryStore.clearAll()
    }

    fun setPreferredMusicApp(nameOrPkg: String): Boolean {
        val res = musicToolExecutor.setPreferredMusicApp(nameOrPkg)
        return res.get("ok")?.asBoolean == true
    }

    fun clearPreferredMusicApp() {
        appPreferencesStore.clearMusicApp()
    }

    fun requestScreenVisionFromUiOrVoice(): Boolean {
        if (ScreenVisionService.isRunning.value) return true
        return screenVisionRequester?.invoke() ?: false
    }

    fun startScreenVisionService(resultCode: Int, data: Intent) {
        ScreenVisionService.start(appContext, resultCode, data)
    }

    fun stopScreenVision() {
        ScreenVisionService.stop(appContext)
    }

    suspend fun analyzeCurrentScreenSync(question: String): VisionAnalysisResult? {
        val frame = ScreenVisionService.captureCurrentFrame() ?: return null
        return try {
            val result = imageVisionAnalyzer.analyzeBitmap(frame, question, isScreenCapture = true)
            _uiState.update { it.copy(activeVisionResult = result) }
            result
        } finally {
            frame.recycle()
        }
    }

    fun analyzeCurrentScreenAsync(question: String = ImageVisionAnalyzer.DEFAULT_PROMPT) {
        scope.launch {
            _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "reading screen...") }
            val result = analyzeCurrentScreenSync(question)
                ?: VisionAnalysisResult(
                    ok = false,
                    question = question,
                    answerText = "Screen Vision is not active yet. Tap Screen Vision or say 'look at my screen' first.",
                    error = "screen_vision_inactive"
                )
            _uiState.update { cur ->
                cur.copy(
                    activeVisionResult = result,
                    orbState = if (activeSession?.isActive() == true) cur.orbState else OrbState.STANDBY,
                    statusText = computeStatusText(OrbState.STANDBY, cur.hasApiKey, null)
                )
            }
            updateAssistantTranscript(result.answerText)
        }
    }

    fun analyzeImageUri(uri: Uri, question: String = ImageVisionAnalyzer.DEFAULT_PROMPT) {
        scope.launch {
            _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "reading image...") }
            val result = imageVisionAnalyzer.analyzeUri(appContext, uri, question)
            _uiState.update { cur ->
                cur.copy(
                    activeVisionResult = result,
                    orbState = if (activeSession?.isActive() == true) cur.orbState else OrbState.STANDBY,
                    statusText = computeStatusText(OrbState.STANDBY, cur.hasApiKey, null)
                )
            }
            updateAssistantTranscript(result.answerText)
        }
    }

    fun analyzeCameraBitmap(bitmap: Bitmap, question: String = ImageVisionAnalyzer.DEFAULT_PROMPT) {
        scope.launch {
            _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "reading photo...") }
            val result = try {
                imageVisionAnalyzer.analyzeBitmap(bitmap, question, isScreenCapture = false)
            } finally {
                runCatching { bitmap.recycle() }
            }
            _uiState.update { cur ->
                cur.copy(
                    activeVisionResult = result,
                    orbState = if (activeSession?.isActive() == true) cur.orbState else OrbState.STANDBY,
                    statusText = computeStatusText(OrbState.STANDBY, cur.hasApiKey, null)
                )
            }
            updateAssistantTranscript(result.answerText)
        }
    }

    fun dismissVisionResult() {
        _uiState.update { it.copy(activeVisionResult = null) }
    }

    /** Atomically switches active personality, orb style, colors, encrypted voice lock, and live WS session together. */
    fun applyPersonaAtomically(persona: Persona): PersonalityProfile {
        val profile = personalityStore.profileFor(persona)
        preferences.setActivePersona(persona)
        preferences.setVoice(profile.voice)
        applyOrbAndVoiceFor(profile)
        // Hot-reload offline wake word grammar immediately without restarting the app.
        wakeWordEngine.reloadForActivePersona()
        personaSfxEngine.playForPersona(persona, muted = preferences.sfxMuted.value)
        // If a Live WebSocket session is active, cleanly close and restart it with the new locked voiceName.
        val live = activeSession
        if (live != null && live.isActive()) {
            live.restartWithPersona(persona, confirmOutLoud = true)
        } else {
            JarvisForegroundService.updateStatus(
                appContext,
                "listening for ${WakePhrases.primaryPhraseFor(persona)}",
                showStop = true
            )
        }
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
            val cleanQuery = query.trim().ifEmpty { return@launch }
            JarvisRuntimeState.setThinking("researching...")
            _uiState.update { it.copy(orbState = OrbState.THINKING, statusText = "researching...") }
            val result = runCatching {
                searchRepository.search(cleanQuery, preferences.getLanguage())
            }.getOrElse { err ->
                GroundedAnswer(
                    query = cleanQuery,
                    answerText = "Research error: ${err.message?.take(140) ?: err::class.java.simpleName}",
                    sources = emptyList(),
                    suggestions = emptyList(),
                    isPlaceholder = false,
                    ok = false,
                    errorKind = err::class.java.simpleName,
                    providerUsed = "error",
                    grounded = false
                )
            }
            val safeAnswer = GeminiGroundedSearchRepository.sanitizeAnswerText(result.answerText)
                ?: "Research failed (${result.errorKind ?: "empty_response"}). Please try again."
            val sanitized = result.copy(answerText = safeAnswer)
            val liveSession = activeSession
            val liveActive = liveSession?.isActive() == true
            if (!liveActive) {
                if (!sanitized.ok || sanitized.isPlaceholder) {
                    JarvisRuntimeState.setError(safeAnswer)
                } else {
                    JarvisRuntimeState.setDone(safeAnswer.take(120))
                }
            }
            _uiState.update { cur ->
                cur.copy(
                    latestAnswer = sanitized,
                    orbState = if (liveActive) cur.orbState else OrbState.STANDBY,
                    statusText = if (!sanitized.ok) safeAnswer.lowercase().take(56)
                    else computeStatusText(OrbState.STANDBY, cur.hasApiKey, null)
                )
            }
            updateAssistantTranscript(safeAnswer)
            if (liveSession != null && liveSession.isActive() && !liveSession.isReconnecting()) {
                liveSession.speakShortUpdate(safeAnswer.take(260))
            } else if (!isLiveOrReconnecting() && (!sanitized.ok || sanitized.isPlaceholder)) {
                failureSpeaker.speak(safeAnswer)
            }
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

    fun startLiveSession(initialConfirmLine: String? = null, initialUserText: String? = null) {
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
                    failureSpeaker.speak("Add your Gemini API key in Settings for live voice.")
                    ServiceLogBuffer.log("session", "blocked: API key missing")
                    return@withLock
                }
                if (!com.jarvis.assistant.audio.FailureSpeaker.isNetworkAvailable(appContext)) {
                    showTransientError("No internet connection. Check Wi-Fi or mobile data.")
                    ServiceLogBuffer.log("session", "blocked: offline")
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
                    isVoiceVerifiedForSwitch = {
                        !preferences.voiceLockEnabled.value || speakerVoiceLock.isLastVoiceVerified()
                    },
                    isTaskRunning = { agentTaskRunner.isRunning() },
                    onSteerRunningTask = { correction -> agentTaskRunner.steer(correction) },
                    onStateChange = { next ->
                        _uiState.update { cur ->
                            cur.copy(
                                orbState = next,
                                statusText = computeStatusText(next, cur.hasApiKey, cur.transientError)
                            )
                        }
                        JarvisForegroundService.updateStatus(appContext, next.statusLabel, showStop = true)
                    },
                    onAudioLevel = { level ->
                        JarvisRuntimeState.setAudioLevel(level)
                        _uiState.update { it.copy(audioLevel = level) }
                    },
                    onPersonaChanged = { persona -> applyPersonaAtomically(persona) },
                    onUserTranscript = { text -> updateUserTranscript(text) },
                    onAssistantTranscript = { text -> updateAssistantTranscript(text) },
                    onTransientError = { msg -> showTransientError(msg) },
                    onSessionEnded = {
                        activeSession = null
                        cameraStreamer.stop()
                        ServiceLogBuffer.log("session", "ended; resuming wake listener")
                        if (JarvisRuntimeState.state.value.phase != AssistantPhase.ERROR) {
                            JarvisRuntimeState.setStandby("standby")
                        }
                        _uiState.update { cur ->
                            cur.copy(
                                orbState = OrbState.STANDBY,
                                audioLevel = 0f,
                                statusText = computeStatusText(OrbState.STANDBY, cur.hasApiKey, cur.transientError)
                            )
                        }
                        val activeWake = WakePhrases.primaryPhraseFor(preferences.activePersona.value)
                        JarvisForegroundService.updateStatus(appContext, "listening for $activeWake", showStop = true)
                        ensureWakeWordRunning()
                    }
                )
                activeSession = session
                val started = session.start(initialConfirmLine, initialUserText)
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

    fun setCrowdModeEnabled(enabled: Boolean) {
        preferences.setCrowdModeEnabled(enabled)
        _uiState.update { it.copy(crowdModeEnabled = enabled) }
        ServiceLogBuffer.log("audio", "crowd noise filter=${if (enabled) "on" else "off"}")
        scope.launch {
            micMutex.withLock {
                if (activeSession?.isActive() != true && preferences.wakeWordEnabled.value) {
                    wakeWordEngine.stopAndRelease()
                    ensureWakeWordRunningLocked()
                }
            }
        }
    }

    fun setDarkTheme(dark: Boolean) {
        preferences.setDarkTheme(dark)
        _uiState.update { it.copy(darkTheme = dark) }
    }

    fun setLiquidGlassEnabled(enabled: Boolean) {
        preferences.setLiquidGlassEnabled(enabled)
        _uiState.update { it.copy(liquidGlassEnabled = enabled) }
    }

    fun setLiquidGlassIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0.25f, 1.0f)
        preferences.setLiquidGlassIntensity(clamped)
        _uiState.update { it.copy(liquidGlassIntensity = clamped) }
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        preferences.setHapticFeedbackEnabled(enabled)
        _uiState.update { it.copy(hapticFeedbackEnabled = enabled) }
    }

    fun setGlassClarityBlurDp(blurDp: Float) {
        val clamped = blurDp.coerceIn(0f, 22f)
        preferences.setGlassClarityBlurDp(clamped)
        _uiState.update { it.copy(glassClarityBlurDp = clamped) }
    }

    fun setElasticBounceEnabled(enabled: Boolean) {
        preferences.setElasticBounceEnabled(enabled)
        _uiState.update { it.copy(elasticBounceEnabled = enabled) }
    }

    fun setSfxMuted(muted: Boolean) {
        preferences.setSfxMuted(muted)
        _uiState.update { it.copy(sfxMuted = muted) }
    }

    fun playPersonaSfxPreview(persona: Persona) {
        personaSfxEngine.playForPersona(persona, muted = false)
    }

    fun setVoice(voice: VoiceOption) {
        preferences.setVoice(voice)
        _uiState.update { it.copy(selectedVoice = voice) }
    }

    fun saveApiKey(rawKey: String) {
        preferences.saveApiKey(rawKey)
        aiProviderStore.saveConfig(
            preset = AiProviderPreset.GEMINI,
            rawBaseUrl = aiProviderStore.getBaseUrlFor(AiProviderPreset.GEMINI),
            rawApiKey = rawKey,
            rawModel = aiProviderStore.getModelFor(AiProviderPreset.GEMINI)
        )
        refreshSystemState()
    }

    fun clearApiKey() {
        preferences.clearApiKey()
        aiProviderStore.clearApiKey(AiProviderPreset.GEMINI)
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

    fun setWakeWordSensitivity(sensitivity: Float) {
        preferences.setWakeWordSensitivity(sensitivity)
        _uiState.update { it.copy(wakeWordSensitivity = preferences.wakeWordSensitivity.value) }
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

    private fun isLiveOrReconnecting(): Boolean =
        activeSession?.isActive() == true || activeSession?.isReconnecting() == true

    fun showTransientError(message: String, speak: Boolean = true) {
        errorClearJob?.cancel()
        val safeMsg = com.jarvis.assistant.security.SensitiveTextRedactor.redact(message.trim())
        val statusPreview = safeMsg.lowercase().take(56)
        val isStopNotice = safeMsg.equals("Stopped.", ignoreCase = true)
        if (isStopNotice) {
            JarvisRuntimeState.setStandby("standby")
        } else if (safeMsg.isNotBlank()) {
            JarvisRuntimeState.setError(safeMsg)
        }
        _uiState.update { cur ->
            cur.copy(
                transientError = statusPreview,
                statusText = statusPreview,
                lastAssistantTranscript = if (speak && safeMsg.isNotBlank()) safeMsg.take(180) else cur.lastAssistantTranscript
            )
        }
        if (speak && safeMsg.isNotBlank()) {
            val session = activeSession
            if (session != null && session.isActive()) {
                // Never fall back to mismatched Android TTS while a Live session is active or reconnecting.
                if (!session.isReconnecting()) {
                    session.speakShortUpdate(safeMsg)
                }
            } else if (!isLiveOrReconnecting()) {
                failureSpeaker.speak(safeMsg)
            }
        }
        errorClearJob = scope.launch {
            delay(ERROR_DISPLAY_MS)
            _uiState.update { cur ->
                val nextStatus = computeStatusText(cur.orbState, cur.hasApiKey, null)
                if (JarvisRuntimeState.state.value.phase == AssistantPhase.ERROR) {
                    JarvisRuntimeState.fromOrbState(cur.orbState, nextStatus)
                }
                cur.copy(
                    transientError = null,
                    statusText = nextStatus
                )
            }
        }
    }

    private fun updateUserTranscript(text: String) {
        val cleaned = text.trim().take(120)
        if (cleaned.isEmpty()) return
        _uiState.update { it.copy(lastUserTranscript = cleaned, lastAssistantTranscript = null) }
        scheduleTranscriptClear()
    }

    private fun updateAssistantTranscript(text: String) {
        val cleaned = text.trim().take(160)
        if (cleaned.isEmpty()) return
        _uiState.update { it.copy(lastAssistantTranscript = cleaned) }
        scheduleTranscriptClear()
    }

    private fun scheduleTranscriptClear() {
        transcriptClearJob?.cancel()
        transcriptClearJob = scope.launch {
            delay(TRANSCRIPT_AUTO_CLEAR_MS)
            if (activeSession?.isActive() != true && taskPlanner.progress.value?.isRunning != true) {
                _uiState.update { it.copy(lastUserTranscript = null, lastAssistantTranscript = null) }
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
        private const val TRANSCRIPT_AUTO_CLEAR_MS = 9_000L
        private const val PROGRESS_AUTO_CLEAR_MS = 6_000L
        @Volatile private var instance: JarvisController? = null

        fun get(context: Context): JarvisController =
            instance ?: synchronized(this) {
                instance ?: JarvisController(context).also { instance = it }
            }
    }
}
