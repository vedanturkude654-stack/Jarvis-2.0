package com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.service.JarvisController
import com.jarvis.assistant.service.JarvisForegroundService
import com.jarvis.assistant.ui.home.HomeScreen
import com.jarvis.assistant.ui.orb.OrbConfig
import com.jarvis.assistant.ui.orb.OrbPreset
import com.jarvis.assistant.ui.settings.AiProviderSettingsScreen
import com.jarvis.assistant.ui.settings.ApiKeyEditorScreen
import com.jarvis.assistant.ui.settings.GlassCustomizerScreen
import com.jarvis.assistant.ui.settings.NotesScreen
import com.jarvis.assistant.ui.settings.OrbCustomizationScreen
import com.jarvis.assistant.ui.settings.SettingsScreen
import com.jarvis.assistant.ui.settings.TaskHistoryScreen
import com.jarvis.assistant.ui.settings.VoiceLockScreen
import com.jarvis.assistant.ui.settings.VoicePickerScreen
import com.jarvis.assistant.ui.theme.JarvisTheme

private enum class JarvisScreen {
    HOME,
    SETTINGS,
    GLASS_CUSTOMIZER,
    AI_PROVIDER,
    API_KEY,
    VOICE_PICKER,
    PERSONALITIES,
    MEMORY,
    ROUTINES,
    NOTES,
    TASK_HISTORY,
    SETUP_GUIDE,
    VOICE_LOCK,
    ORB_STUDIO,
    SERVICE_LOGS
}

class MainActivity : ComponentActivity() {

    private lateinit var controller: JarvisController

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        controller.refreshSystemState()
        if (micGranted && controller.preferences.wakeWordEnabled.value) {
            JarvisForegroundService.start(this)
            controller.ensureWakeWordRunning()
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        controller.setVisionModeEnabled(granted)
        if (!granted) controller.showTransientError("camera permission denied")
    }

    private val cameraSnapshotPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runCatching { takePicturePreviewLauncher.launch(null) }
        } else {
            controller.showTransientError("camera permission denied")
        }
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            controller.analyzeImageUri(uri)
        }
    }

    private val takePicturePreviewLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            controller.analyzeCameraBitmap(bitmap)
        }
    }

    private val screenVisionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            controller.startScreenVisionService(result.resultCode, result.data!!)
            controller.refreshSystemState()
            if (!Settings.canDrawOverlays(this)) {
                controller.showTransientError("allow floating button in settings for overlay")
            }
        } else {
            controller.showTransientError("screen vision cancelled")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = JarvisController.get(this)
        controller.attachScreenVisionRequester {
            launchScreenVisionConsent()
        }
        requestStartupPermissions()
        maybePromptBatteryOptimizationOnce()
        handleLaunchIntent(intent)

        setContent {
            val runtimeSnapshot by com.jarvis.assistant.service.JarvisRuntimeState.state
                .collectAsStateWithLifecycle()
            val uiState by controller.uiState.collectAsStateWithLifecycle()
            val orbConfig by controller.orbPresetStore.config.collectAsStateWithLifecycle()
            val orbPresets by controller.orbPresetStore.presets.collectAsStateWithLifecycle()
            val glassDockConfig by controller.glassDockConfigStore.config.collectAsStateWithLifecycle()
            val profiles by controller.personalityStore.profiles.collectAsStateWithLifecycle()
            val memories by controller.memoryStore.memories.collectAsStateWithLifecycle()
            val recentTurns by controller.memoryStore.recentTurns.collectAsStateWithLifecycle()
            val routines by controller.routineStore.routines.collectAsStateWithLifecycle()
            val notes by controller.noteStore.notes.collectAsStateWithLifecycle()
            val taskHistory by controller.taskHistoryStore.entries.collectAsStateWithLifecycle()
            val playingVoice by controller.voicePreviewPlayer.playingVoice.collectAsStateWithLifecycle()
            val previewError by controller.voicePreviewPlayer.previewError.collectAsStateWithLifecycle()
            val serviceStatus by com.jarvis.assistant.service.ServiceLogBuffer.status.collectAsStateWithLifecycle()
            val serviceError by com.jarvis.assistant.service.ServiceLogBuffer.lastError.collectAsStateWithLifecycle()
            val serviceLogs by com.jarvis.assistant.service.ServiceLogBuffer.entries.collectAsStateWithLifecycle()
            // Bind live singleton phase/status so Compose UI updates immediately without reopening.
            val mergedUiState = androidx.compose.runtime.remember(uiState, runtimeSnapshot) {
                uiState.copy(
                    orbState = if (runtimeSnapshot.updatedAtMs > 0L) runtimeSnapshot.orbState else uiState.orbState,
                    statusText = if (runtimeSnapshot.updatedAtMs > 0L && uiState.transientError == null) {
                        runtimeSnapshot.statusText
                    } else uiState.statusText,
                    audioLevel = if (runtimeSnapshot.audioLevel > 0f) runtimeSnapshot.audioLevel else uiState.audioLevel
                )
            }

            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        controller.refreshSystemState()
                        if (hasMicPermission() && controller.preferences.wakeWordEnabled.value) {
                            JarvisForegroundService.start(this@MainActivity)
                        }
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            JarvisTheme(
                darkTheme = uiState.darkTheme,
                liquidGlassEnabled = uiState.liquidGlassEnabled,
                liquidGlassIntensity = uiState.liquidGlassIntensity,
                hapticFeedbackEnabled = uiState.hapticFeedbackEnabled,
                glassClarityBlurDp = uiState.glassClarityBlurDp,
                elasticBounceEnabled = uiState.elasticBounceEnabled,
                sfxMuted = uiState.sfxMuted,
                personaAccentsEnabled = uiState.personaAccentsEnabled,
                glassDockConfig = glassDockConfig
            ) {
                JarvisAppContent(
                    controller = controller,
                    uiState = mergedUiState,
                    orbConfig = orbConfig,
                    orbPresets = orbPresets,
                    profiles = profiles,
                    memories = memories,
                    recentTurns = recentTurns,
                    routines = routines,
                    notes = notes,
                    taskHistory = taskHistory,
                    playingVoice = playingVoice,
                    previewError = previewError,
                    serviceStatus = serviceStatus,
                    serviceError = serviceError,
                    serviceLogs = serviceLogs,
                    micGranted = hasMicPermission(),
                    notifGranted = hasNotifPermission(),
                    onRequestMicAndNotif = { requestStartupPermissions() },
                    onToggleVisionMode = { enabled ->
                        if (!enabled) {
                            controller.setVisionModeEnabled(false)
                        } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            controller.setVisionModeEnabled(true)
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onPickImage = {
                        runCatching {
                            pickImageLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    },
                    onTakePhoto = {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            runCatching { takePicturePreviewLauncher.launch(null) }
                        } else {
                            cameraSnapshotPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onRequestScreenVision = { launchScreenVisionConsent() },
                    onStopScreenVision = { controller.stopScreenVision() },
                    onRequestOverlayPermission = { openOverlayPermissionSettings() },
                    onOpenAccessibilitySettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    },
                    onOpenNotificationSettings = {
                        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                    },
                    onOpenBatterySettings = { openBatteryOptimizationSettings() },
                    onAllowUnrestrictedBattery = { requestUnrestrictedBattery() },
                    onRestartService = { JarvisForegroundService.restart(this) },
                    onStopService = { JarvisForegroundService.stop(this) }
                )
            }
        }
    }

    private fun launchScreenVisionConsent(): Boolean = runCatching {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenVisionLauncher.launch(mgr.createScreenCaptureIntent())
        true
    }.getOrDefault(false)

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        runCatching { startActivity(intent) }
    }

    private fun requestStartupPermissions() {
        val needed = mutableListOf<String>()
        if (!hasMicPermission()) needed.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else if (controller.preferences.wakeWordEnabled.value) {
            JarvisForegroundService.start(this)
        }
    }

    @SuppressLint("BatteryLife")
    private fun maybePromptBatteryOptimizationOnce() {
        if (controller.preferences.wasBatteryPromptShown()) return
        if (controller.isBatteryOptimizationIgnored()) {
            controller.preferences.markBatteryPromptShown()
            return
        }
        controller.preferences.markBatteryPromptShown()
        requestUnrestrictedBattery()
    }

    @SuppressLint("BatteryLife")
    private fun requestUnrestrictedBattery() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(direct) }
            .onFailure { openBatteryOptimizationSettings() }
    }

    private fun openBatteryOptimizationSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == ACTION_START_LISTENING) {
            intent.action = null
            if (hasMicPermission()) {
                controller.startLiveSession()
            } else {
                requestStartupPermissions()
            }
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            @Suppress("DEPRECATION")
            val uri: Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM)
            if (uri != null) {
                intent.action = null
                controller.analyzeImageUri(uri)
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun hasNotifPermission(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    companion object {
        const val ACTION_START_LISTENING = "com.jarvis.assistant.ACTION_START_LISTENING"
    }
}

@Composable
private fun JarvisAppContent(
    controller: JarvisController,
    uiState: com.jarvis.assistant.service.JarvisUiState,
    orbConfig: OrbConfig,
    orbPresets: List<OrbPreset>,
    profiles: Map<com.jarvis.assistant.persona.Persona, com.jarvis.assistant.persona.PersonalityProfile>,
    memories: List<com.jarvis.assistant.memory.MemoryItem>,
    recentTurns: List<com.jarvis.assistant.memory.ConversationTurn>,
    routines: List<com.jarvis.assistant.routines.JarvisRoutine>,
    notes: List<com.jarvis.assistant.data.JarvisNote>,
    taskHistory: List<com.jarvis.assistant.planner.TaskHistoryEntry>,
    playingVoice: com.jarvis.assistant.data.VoiceOption?,
    previewError: String?,
    serviceStatus: com.jarvis.assistant.service.WakeServiceStatus,
    serviceError: String?,
    serviceLogs: List<com.jarvis.assistant.service.ServiceLogEntry>,
    micGranted: Boolean,
    notifGranted: Boolean,
    onRequestMicAndNotif: () -> Unit,
    onToggleVisionMode: (Boolean) -> Unit,
    onPickImage: () -> Unit,
    onTakePhoto: () -> Unit,
    onRequestScreenVision: () -> Unit,
    onStopScreenVision: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onAllowUnrestrictedBattery: () -> Unit,
    onRestartService: () -> Unit,
    onStopService: () -> Unit
) {
    val firstRunPending = remember { !controller.preferences.isSetupGuideCompleted() }
    var isFirstRunGuide by remember { mutableStateOf(firstRunPending) }
    var screen by remember {
        mutableStateOf(if (firstRunPending) JarvisScreen.SETUP_GUIDE else JarvisScreen.HOME)
    }
    var guideSubReturn by remember { mutableStateOf(JarvisScreen.SETTINGS) }

    BackHandler(enabled = screen != JarvisScreen.HOME) {
        controller.voicePreviewPlayer.stop()
        screen = when (screen) {
            JarvisScreen.SETUP_GUIDE -> {
                if (isFirstRunGuide) {
                    controller.preferences.markSetupGuideCompleted()
                    isFirstRunGuide = false
                    JarvisScreen.HOME
                } else {
                    JarvisScreen.SETTINGS
                }
            }
            JarvisScreen.API_KEY,
            JarvisScreen.VOICE_LOCK -> guideSubReturn
            JarvisScreen.GLASS_CUSTOMIZER,
            JarvisScreen.AI_PROVIDER,
            JarvisScreen.VOICE_PICKER,
            JarvisScreen.PERSONALITIES,
            JarvisScreen.MEMORY,
            JarvisScreen.ROUTINES,
            JarvisScreen.NOTES,
            JarvisScreen.TASK_HISTORY,
            JarvisScreen.ORB_STUDIO,
            JarvisScreen.SERVICE_LOGS -> JarvisScreen.SETTINGS
            JarvisScreen.SETTINGS -> JarvisScreen.HOME
            JarvisScreen.HOME -> JarvisScreen.HOME
        }
    }

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            if (uiState.elasticBounceEnabled) {
                val springFloat = spring<Float>(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
                val springIntOffset = spring<androidx.compose.ui.unit.IntOffset>(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
                val goingHome = targetState == JarvisScreen.HOME
                if (goingHome) {
                    (fadeIn(tween(200)) + slideInVertically(animationSpec = springIntOffset) { -it / 10 } + scaleIn(initialScale = 0.96f, animationSpec = springFloat)) togetherWith
                        (fadeOut(tween(170)) + slideOutVertically { it / 8 })
                } else {
                    (fadeIn(tween(220)) + slideInVertically(animationSpec = springIntOffset) { it / 7 } + scaleIn(initialScale = 0.96f, animationSpec = springFloat)) togetherWith
                        (fadeOut(tween(160)) + scaleOut(targetScale = 0.97f, animationSpec = springFloat))
                }
            } else {
                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
            }
        },
        label = "jarvis_screen_spring"
    ) { current ->
        when (current) {
            JarvisScreen.HOME -> {
                val scopedProgress by com.jarvis.assistant.scoped.ScopedProgressPipeline.progress
                    .collectAsStateWithLifecycle()
                HomeScreen(
                    uiState = uiState,
                    orbConfig = orbConfig,
                    routines = routines,
                    recentTurns = recentTurns,
                    onOrbClick = { controller.onOrbTapped() },
                    onOpenSettings = {
                        guideSubReturn = JarvisScreen.SETTINGS
                        screen = JarvisScreen.SETTINGS
                    },
                    onToggleWakeWord = { controller.setWakeWordEnabled(it) },
                    onRunRoutine = { routine -> controller.runRoutine(routine) },
                    onSubmitCommand = { cmd -> controller.submitCommand(cmd) },
                    onCancelTask = { controller.cancelCurrentTask() },
                    onDismissTaskProgress = { controller.dismissTaskProgress() },
                    onToggleDebug = { controller.toggleDebugVisible() },
                    onSelectDebugState = { controller.setDebugState(it) },
                    onChangeDebugAudio = { controller.setDebugAudioLevel(it) },
                    onTogglePulse = { controller.togglePulseEnabled() },
                    onCyclePersona = { controller.cycleDebugPersona() },
                    onSwitchPersona = { persona -> controller.applyPersonaAtomically(persona) },
                    onToggleSfxMute = { muted -> controller.setSfxMuted(muted) },
                    onTapAnswerSource = { url -> controller.openUserTappedLink(url) },
                    onTapAnswerSuggestion = { suggestion -> controller.runInAppSearch(suggestion) },
                    onDismissAnswer = { controller.dismissLatestAnswer() },
                    onPickImage = onPickImage,
                    onTakePhoto = onTakePhoto,
                    onToggleScreenVision = {
                        if (uiState.screenVisionActive) {
                            onStopScreenVision()
                        } else {
                            onRequestScreenVision()
                        }
                    },
                    onDismissVisionResult = { controller.dismissVisionResult() },
                    scopedProgress = scopedProgress,
                    onCancelScopedTask = { taskId -> controller.cancelScopedTask(taskId) },
                    onConfirmScopedDownload = { artifact -> controller.confirmOpenScopedDownload(artifact) },
                    onDismissScopedProgress = { taskId -> controller.dismissScopedProgress(taskId) }
                )
            }

            JarvisScreen.SETTINGS -> SettingsScreen(
                uiState = uiState,
                onBack = { screen = JarvisScreen.HOME },
                onOpenSetupGuide = {
                    isFirstRunGuide = false
                    screen = JarvisScreen.SETUP_GUIDE
                },
                onOpenAiProvider = {
                    guideSubReturn = JarvisScreen.SETTINGS
                    screen = JarvisScreen.AI_PROVIDER
                },
                onOpenApiKey = {
                    guideSubReturn = JarvisScreen.SETTINGS
                    screen = JarvisScreen.API_KEY
                },
                onOpenVoicePicker = { screen = JarvisScreen.VOICE_PICKER },
                onOpenPersonalities = { screen = JarvisScreen.PERSONALITIES },
                onOpenMemory = { screen = JarvisScreen.MEMORY },
                onOpenRoutines = { screen = JarvisScreen.ROUTINES },
                onOpenNotes = { screen = JarvisScreen.NOTES },
                onOpenTaskHistory = { screen = JarvisScreen.TASK_HISTORY },
                onOpenServiceLogs = { screen = JarvisScreen.SERVICE_LOGS },
                onToggleWakeWord = { controller.setWakeWordEnabled(it) },
                onChangeWakeSensitivity = { controller.setWakeWordSensitivity(it) },
                onToggleCrowdMode = { controller.setCrowdModeEnabled(it) },
                onToggleWakeLanguage = { controller.toggleWakeLanguageMode() },
                onOpenVoiceLock = {
                    guideSubReturn = JarvisScreen.SETTINGS
                    screen = JarvisScreen.VOICE_LOCK
                },
                onOpenOrbStudio = { screen = JarvisScreen.ORB_STUDIO },
                onOpenGlassCustomizer = { screen = JarvisScreen.GLASS_CUSTOMIZER },
                onToggleTheme = { controller.setDarkTheme(it) },
                onToggleLiquidGlass = { controller.setLiquidGlassEnabled(it) },
                onChangeGlassIntensity = { controller.setLiquidGlassIntensity(it) },
                onChangeGlassClarityBlur = { controller.setGlassClarityBlurDp(it) },
                onToggleElasticBounce = { controller.setElasticBounceEnabled(it) },
                onToggleSfxMute = { controller.setSfxMuted(it) },
                onToggleHapticFeedback = { controller.setHapticFeedbackEnabled(it) },
                onTogglePersonaAccents = { controller.setPersonaAccentsEnabled(it) },
                onToggleGamingMode = { controller.setGamingModeEnabled(it) },
                onToggleVisionMode = onToggleVisionMode,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onRequestScreenVision = onRequestScreenVision,
                onStopScreenVision = onStopScreenVision,
                onRequestOverlayPermission = onRequestOverlayPermission,
                onToggleNotificationReader = { controller.setNotificationReaderEnabled(it) },
                onToggleOpenSearchInChrome = { controller.setOpenSearchInChrome(it) },
                onOpenNotificationSettings = onOpenNotificationSettings,
                onTogglePersonaHandoffs = { controller.setPersonaHandoffsEnabled(it) },
                onOpenBatterySettings = onOpenBatterySettings
            )

            JarvisScreen.GLASS_CUSTOMIZER -> GlassCustomizerScreen(
                activePersona = uiState.activePersona,
                store = controller.glassDockConfigStore,
                onBack = { screen = JarvisScreen.SETTINGS }
            )

            JarvisScreen.AI_PROVIDER -> AiProviderSettingsScreen(
                store = controller.aiProviderStore,
                onSaved = { controller.refreshSystemState() },
                onBack = { screen = JarvisScreen.SETTINGS }
            )

            JarvisScreen.SETUP_GUIDE -> com.jarvis.assistant.ui.settings.SetupGuideScreen(
                uiState = uiState,
                micGranted = micGranted,
                notifGranted = notifGranted,
                isFirstRun = isFirstRunGuide,
                onOpenApiKey = {
                    guideSubReturn = JarvisScreen.SETUP_GUIDE
                    screen = JarvisScreen.API_KEY
                },
                onRequestMicAndNotif = onRequestMicAndNotif,
                onAllowUnrestrictedBattery = onAllowUnrestrictedBattery,
                onOpenScreenVision = onRequestOverlayPermission,
                onOpenVoiceLock = {
                    guideSubReturn = JarvisScreen.SETUP_GUIDE
                    screen = JarvisScreen.VOICE_LOCK
                },
                onOpenNotificationSettings = onOpenNotificationSettings,
                onToggleCrowdMode = { controller.setCrowdModeEnabled(it) },
                onTryCommand = { cmd ->
                    controller.preferences.markSetupGuideCompleted()
                    isFirstRunGuide = false
                    screen = JarvisScreen.HOME
                    controller.submitCommand(cmd)
                },
                onComplete = {
                    controller.preferences.markSetupGuideCompleted()
                    isFirstRunGuide = false
                    screen = JarvisScreen.HOME
                },
                onBack = { screen = JarvisScreen.SETTINGS }
            )

            JarvisScreen.API_KEY -> ApiKeyEditorScreen(
                maskedCurrentKey = uiState.maskedApiKey,
                selectedVoice = uiState.selectedVoice,
                onReadStoredKey = { controller.preferences.getApiKey() },
                onSave = { controller.saveApiKey(it) },
                onClear = { controller.clearApiKey() },
                onBack = { screen = guideSubReturn }
            )

            JarvisScreen.VOICE_PICKER -> VoicePickerScreen(
                selectedVoice = uiState.selectedVoice,
                playingVoice = playingVoice,
                previewError = previewError,
                onSelectVoice = { controller.setVoice(it) },
                onPreviewVoice = { voice ->
                    controller.setVoice(voice)
                    controller.voicePreviewPlayer.preview(voice)
                },
                onBack = {
                    controller.voicePreviewPlayer.stop()
                    screen = JarvisScreen.SETTINGS
                }
            )

            JarvisScreen.PERSONALITIES -> com.jarvis.assistant.ui.settings.PersonalitySettingsScreen(
                profiles = profiles,
                activePersona = uiState.activePersona,
                defaultPersona = uiState.defaultPersona,
                playingVoice = playingVoice,
                previewError = previewError,
                onSwitchNow = { persona -> controller.switchPersonaFromSettings(persona, confirmOutLoud = true) },
                onSetDefault = { persona -> controller.setDefaultPersona(persona) },
                onSaveProfile = { profile -> controller.savePersonalityProfile(profile) },
                onResetProfile = { persona -> controller.resetPersonalityProfile(persona) },
                onTestVoice = { profile -> controller.voicePreviewPlayer.previewProfile(profile) },
                onPlaySfx = { persona -> controller.playPersonaSfxPreview(persona) },
                onBack = {
                    controller.voicePreviewPlayer.stop()
                    screen = JarvisScreen.SETTINGS
                }
            )

            JarvisScreen.MEMORY -> {
                val installedMusicApps = remember {
                    controller.musicToolExecutor.listInstalledMusicApps().map { it.label }
                }
                com.jarvis.assistant.ui.settings.MemorySettingsScreen(
                    memories = memories,
                    recentTurns = recentTurns,
                    learningEnabled = uiState.memoryLearningEnabled,
                    preferredMusicApp = uiState.preferredMusicApp,
                    installedMusicApps = installedMusicApps,
                    onSelectMusicApp = { label ->
                        controller.setPreferredMusicApp(label)
                        controller.refreshSystemState()
                    },
                    onClearMusicApp = {
                        controller.clearPreferredMusicApp()
                        controller.refreshSystemState()
                    },
                    onToggleLearning = { controller.setMemoryLearningEnabled(it) },
                    onAddMemory = { cat, key, value ->
                        val ok = controller.memoryStore.remember(cat, key, value, source = "manual")
                        if (ok) controller.refreshSystemState()
                        ok
                    },
                    onEditMemory = { id, cat, key, value ->
                        val ok = controller.memoryStore.updateMemory(id, cat, key, value)
                        if (ok) controller.refreshSystemState()
                        ok
                    },
                    onDeleteMemory = { id ->
                        controller.memoryStore.deleteMemory(id)
                        controller.refreshSystemState()
                    },
                    onClearMemories = {
                        controller.memoryStore.clearMemories()
                        controller.refreshSystemState()
                    },
                    onClearHistory = {
                        controller.memoryStore.clearHistory()
                        controller.refreshSystemState()
                    },
                    onBack = { screen = JarvisScreen.SETTINGS }
                )
            }

            JarvisScreen.ROUTINES -> com.jarvis.assistant.ui.settings.RoutinesScreen(
                routines = routines,
                onRunRoutine = { routine ->
                    controller.runRoutine(routine)
                    screen = JarvisScreen.HOME
                },
                onDeleteRoutine = { id -> controller.deleteCustomRoutine(id) },
                onBack = { screen = JarvisScreen.SETTINGS }
            )

            JarvisScreen.NOTES -> NotesScreen(
                notes = notes,
                onSaveNote = { title, content -> controller.saveNote(title, content) },
                onDeleteNote = { id -> controller.deleteNote(id) },
                onBack = { screen = JarvisScreen.SETTINGS }
            )

            JarvisScreen.TASK_HISTORY -> TaskHistoryScreen(
                entries = taskHistory,
                onDeleteEntry = { id -> controller.deleteTaskHistoryEntry(id) },
                onClearAll = { controller.clearTaskHistory() },
                onBack = { screen = JarvisScreen.SETTINGS }
            )

            JarvisScreen.VOICE_LOCK -> VoiceLockScreen(
                voiceLock = controller.speakerVoiceLock,
                voiceLockEnabled = uiState.voiceLockEnabled,
                voiceLockStrict = uiState.voiceLockStrict,
                voiceLockThreshold = uiState.voiceLockThreshold,
                onToggleEnabled = { controller.setVoiceLockEnabled(it) },
                onToggleStrict = { controller.setVoiceLockStrict(it) },
                onThresholdChange = { controller.setVoiceLockThreshold(it) },
                onRefreshState = { controller.refreshSystemState() },
                onBack = { screen = guideSubReturn }
            )

            JarvisScreen.ORB_STUDIO -> OrbCustomizationScreen(
                config = orbConfig,
                presets = orbPresets,
                activePersona = uiState.activePersona,
                accentModeEnabled = uiState.personaAccentsEnabled,
                onUpdateConfig = { controller.orbPresetStore.updateConfig(it) },
                onSavePreset = { controller.orbPresetStore.savePreset(it) },
                onLoadPreset = { controller.orbPresetStore.loadPreset(it) },
                onDeletePreset = { controller.orbPresetStore.deletePreset(it) },
                onResetDefault = { controller.orbPresetStore.resetToDefault() },
                onBack = { screen = JarvisScreen.SETTINGS }
            )

            JarvisScreen.SERVICE_LOGS -> com.jarvis.assistant.ui.settings.ServiceLogsScreen(
                status = serviceStatus,
                lastError = serviceError,
                logs = serviceLogs,
                batteryUnrestricted = uiState.batteryUnrestricted,
                micGranted = micGranted,
                onAllowUnrestrictedBattery = onAllowUnrestrictedBattery,
                onRestartService = onRestartService,
                onStopService = onStopService,
                onClearLogs = { com.jarvis.assistant.service.ServiceLogBuffer.clear() },
                onBack = { screen = JarvisScreen.SETTINGS }
            )
        }
    }
}
