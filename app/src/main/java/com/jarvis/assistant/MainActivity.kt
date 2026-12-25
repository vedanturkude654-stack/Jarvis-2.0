package com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import com.jarvis.assistant.service.JarvisController
import com.jarvis.assistant.service.JarvisForegroundService
import com.jarvis.assistant.ui.home.HomeScreen
import com.jarvis.assistant.ui.orb.OrbConfig
import com.jarvis.assistant.ui.orb.OrbPreset
import com.jarvis.assistant.ui.settings.AccessibilityExplainerView
import com.jarvis.assistant.ui.settings.ApiKeyEditorScreen
import com.jarvis.assistant.ui.settings.OrbCustomizationScreen
import com.jarvis.assistant.ui.settings.SettingsScreen
import com.jarvis.assistant.ui.settings.VoiceLockScreen
import com.jarvis.assistant.ui.settings.VoicePickerScreen
import com.jarvis.assistant.ui.theme.JarvisTheme

private enum class JarvisScreen {
    HOME,
    SETTINGS,
    API_KEY,
    VOICE_PICKER,
    PERSONALITIES,
    MEMORY,
    ROUTINES,
    SETUP_GUIDE,
    VOICE_LOCK,
    ORB_STUDIO,
    SERVICE_LOGS,
    ACCESSIBILITY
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

    private val screenShareLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val started = controller.startScreenShare(result.resultCode, result.data!!)
            if (!started) controller.showTransientError("screen share failed")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        controller = JarvisController.get(this)
        requestStartupPermissions()
        maybePromptBatteryOptimizationOnce()
        handleLaunchIntent(intent)

        setContent {
            val uiState by controller.uiState.collectAsState()
            val orbConfig by controller.orbPresetStore.config.collectAsState()
            val orbPresets by controller.orbPresetStore.presets.collectAsState()
            val profiles by controller.personalityStore.profiles.collectAsState()
            val memories by controller.memoryStore.memories.collectAsState()
            val recentTurns by controller.memoryStore.recentTurns.collectAsState()
            val routines by controller.routineStore.routines.collectAsState()
            val playingVoice by controller.voicePreviewPlayer.playingVoice.collectAsState()
            val previewError by controller.voicePreviewPlayer.previewError.collectAsState()
            val serviceStatus by com.jarvis.assistant.service.ServiceLogBuffer.status.collectAsState()
            val serviceError by com.jarvis.assistant.service.ServiceLogBuffer.lastError.collectAsState()
            val serviceLogs by com.jarvis.assistant.service.ServiceLogBuffer.entries.collectAsState()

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

            JarvisTheme(darkTheme = uiState.darkTheme) {
                JarvisAppContent(
                    controller = controller,
                    uiState = uiState,
                    orbConfig = orbConfig,
                    orbPresets = orbPresets,
                    profiles = profiles,
                    memories = memories,
                    recentTurns = recentTurns,
                    routines = routines,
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
                    onRequestScreenShare = {
                        runCatching {
                            screenShareLauncher.launch(controller.screenShareBridge.createConsentIntent())
                        }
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
        if (intent?.action == ACTION_START_LISTENING) {
            intent.action = null
            if (hasMicPermission()) {
                controller.startLiveSession()
            } else {
                requestStartupPermissions()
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
    playingVoice: com.jarvis.assistant.data.VoiceOption?,
    previewError: String?,
    serviceStatus: com.jarvis.assistant.service.WakeServiceStatus,
    serviceError: String?,
    serviceLogs: List<com.jarvis.assistant.service.ServiceLogEntry>,
    micGranted: Boolean,
    notifGranted: Boolean,
    onRequestMicAndNotif: () -> Unit,
    onToggleVisionMode: (Boolean) -> Unit,
    onRequestScreenShare: () -> Unit,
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
            JarvisScreen.VOICE_LOCK,
            JarvisScreen.ACCESSIBILITY -> guideSubReturn
            JarvisScreen.VOICE_PICKER,
            JarvisScreen.PERSONALITIES,
            JarvisScreen.MEMORY,
            JarvisScreen.ROUTINES,
            JarvisScreen.ORB_STUDIO,
            JarvisScreen.SERVICE_LOGS -> JarvisScreen.SETTINGS
            JarvisScreen.SETTINGS -> JarvisScreen.HOME
            JarvisScreen.HOME -> JarvisScreen.HOME
        }
    }

    AnimatedContent(
        targetState = screen,
        transitionSpec = {
            fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(180))
        },
        label = "jarvis_screen_fade"
    ) { current ->
        when (current) {
            JarvisScreen.HOME -> HomeScreen(
                uiState = uiState,
                orbConfig = orbConfig,
                routines = routines,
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
                onTapAnswerSource = { url -> controller.openUserTappedLink(url) },
                onTapAnswerSuggestion = { suggestion -> controller.runInAppSearch(suggestion) },
                onDismissAnswer = { controller.dismissLatestAnswer() }
            )

            JarvisScreen.SETTINGS -> SettingsScreen(
                uiState = uiState,
                onBack = { screen = JarvisScreen.HOME },
                onOpenSetupGuide = {
                    isFirstRunGuide = false
                    screen = JarvisScreen.SETUP_GUIDE
                },
                onOpenApiKey = {
                    guideSubReturn = JarvisScreen.SETTINGS
                    screen = JarvisScreen.API_KEY
                },
                onOpenVoicePicker = { screen = JarvisScreen.VOICE_PICKER },
                onOpenPersonalities = { screen = JarvisScreen.PERSONALITIES },
                onOpenMemory = { screen = JarvisScreen.MEMORY },
                onOpenRoutines = { screen = JarvisScreen.ROUTINES },
                onOpenServiceLogs = { screen = JarvisScreen.SERVICE_LOGS },
                onToggleWakeWord = { controller.setWakeWordEnabled(it) },
                onToggleCrowdMode = { controller.setCrowdModeEnabled(it) },
                onToggleWakeLanguage = { controller.toggleWakeLanguageMode() },
                onOpenVoiceLock = {
                    guideSubReturn = JarvisScreen.SETTINGS
                    screen = JarvisScreen.VOICE_LOCK
                },
                onOpenOrbStudio = { screen = JarvisScreen.ORB_STUDIO },
                onToggleTheme = { controller.setDarkTheme(it) },
                onTogglePersonaAccents = { controller.setPersonaAccentsEnabled(it) },
                onToggleGamingMode = { controller.setGamingModeEnabled(it) },
                onToggleVisionMode = onToggleVisionMode,
                onRequestScreenShare = onRequestScreenShare,
                onToggleNotificationReader = { controller.setNotificationReaderEnabled(it) },
                onToggleOpenSearchInChrome = { controller.setOpenSearchInChrome(it) },
                onOpenNotificationSettings = onOpenNotificationSettings,
                onOpenPhoneControl = {
                    guideSubReturn = JarvisScreen.SETTINGS
                    screen = JarvisScreen.ACCESSIBILITY
                },
                onTogglePersonaHandoffs = { controller.setPersonaHandoffsEnabled(it) },
                onOpenBatterySettings = onOpenBatterySettings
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
                onOpenPhoneControl = {
                    guideSubReturn = JarvisScreen.SETUP_GUIDE
                    screen = JarvisScreen.ACCESSIBILITY
                },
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
                onBack = {
                    controller.voicePreviewPlayer.stop()
                    screen = JarvisScreen.SETTINGS
                }
            )

            JarvisScreen.MEMORY -> com.jarvis.assistant.ui.settings.MemorySettingsScreen(
                memories = memories,
                recentTurns = recentTurns,
                learningEnabled = uiState.memoryLearningEnabled,
                onToggleLearning = { controller.setMemoryLearningEnabled(it) },
                onAddMemory = { cat, key, value ->
                    val ok = controller.memoryStore.remember(cat, key, value, source = "manual")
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

            JarvisScreen.ROUTINES -> com.jarvis.assistant.ui.settings.RoutinesScreen(
                routines = routines,
                onRunRoutine = { routine ->
                    controller.runRoutine(routine)
                    screen = JarvisScreen.HOME
                },
                onDeleteRoutine = { id -> controller.deleteCustomRoutine(id) },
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

            JarvisScreen.ACCESSIBILITY -> AccessibilityExplainerView(
                accessibilityEnabled = uiState.accessibilityEnabled,
                onBack = { screen = guideSubReturn }
            )
        }
    }
}
