package com.jarvis.assistant.service

import androidx.compose.runtime.Immutable
import com.jarvis.assistant.ui.orb.OrbState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Canonical lifecycle phases routed through the single [JarvisRuntimeState] StateFlow. */
enum class AssistantPhase(val label: String) {
    STANDBY("standby"),
    LISTENING("listening"),
    THINKING("thinking"),
    EXECUTING("executing"),
    VERIFYING("verifying"),
    SPEAKING("speaking"),
    WAITING_CONFIRM("confirm"),
    PAUSED("paused"),
    DONE("done"),
    ERROR("error"),
    CANCELLED("cancelled");

    val isUrgentVoicePhase: Boolean
        get() = this == WAITING_CONFIRM || this == PAUSED || this == DONE ||
            this == ERROR || this == CANCELLED
}

/** Immutable snapshot observed live by Compose UI, floating bubble, and voice on Dispatchers.Main. */
@Immutable
data class RuntimeSnapshot(
    val phase: AssistantPhase = AssistantPhase.STANDBY,
    val statusText: String = AssistantPhase.STANDBY.label,
    val orbState: OrbState = OrbState.STANDBY,
    val audioLevel: Float = 0f,
    val activeTool: String? = null,
    val lastError: String? = null,
    val voiceAnnouncement: String? = null,
    val updatedAtMs: Long = 0L
)

/**
 * Single source of truth singleton MutableStateFlow / StateFlow shared by:
 * 1. Main Compose UI ([com.jarvis.assistant.MainActivity] / `HomeScreen`)
 * 2. Floating bubble ([com.jarvis.assistant.vision.FloatingJarvisOverlay])
 * 3. Spoken voice updates (optional throttled listener attached by `JarvisController`)
 */
object JarvisRuntimeState {
    private const val VOICE_MIN_GAP_MS = 2_000L

    private val _state = MutableStateFlow(RuntimeSnapshot())
    val state: StateFlow<RuntimeSnapshot> = _state.asStateFlow()

    @Volatile private var voiceListener: ((RuntimeSnapshot, String) -> Unit)? = null
    @Volatile private var lastVoiceAtMs: Long = 0L
    @Volatile private var lastVoiceKey: String = ""

    fun setVoiceListener(listener: ((RuntimeSnapshot, String) -> Unit)?) {
        voiceListener = listener
    }

    private fun publish(snapshot: RuntimeSnapshot, speakText: String? = null) {
        _state.value = snapshot
        val line = speakText?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val listener = voiceListener ?: return
        val now = snapshot.updatedAtMs
        val key = "${snapshot.phase.name}:$line"
        if (snapshot.phase.isUrgentVoicePhase) {
            if (key != lastVoiceKey || now - lastVoiceAtMs >= VOICE_MIN_GAP_MS) {
                lastVoiceKey = key
                lastVoiceAtMs = now
                listener(snapshot, line)
            }
            return
        }
        if (key != lastVoiceKey && now - lastVoiceAtMs >= VOICE_MIN_GAP_MS) {
            lastVoiceKey = key
            lastVoiceAtMs = now
            listener(snapshot, line)
        }
    }

    fun setStandby(statusText: String = AssistantPhase.STANDBY.label) {
        publish(
            RuntimeSnapshot(
                phase = AssistantPhase.STANDBY,
                statusText = statusText,
                orbState = OrbState.STANDBY,
                audioLevel = 0f,
                activeTool = null,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun setListening(
        statusText: String = AssistantPhase.LISTENING.label,
        orbState: OrbState = OrbState.LISTENING
    ) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.LISTENING,
                statusText = statusText,
                orbState = orbState,
                activeTool = null,
                lastError = null,
                voiceAnnouncement = null,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun setThinking(
        statusText: String = AssistantPhase.THINKING.label,
        orbState: OrbState = OrbState.THINKING,
        speakText: String? = null
    ) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.THINKING,
                statusText = statusText,
                orbState = orbState,
                lastError = null,
                voiceAnnouncement = speakText,
                updatedAtMs = System.currentTimeMillis()
            ),
            speakText = speakText
        )
    }

    fun setExecuting(
        toolName: String,
        label: String = "executing $toolName",
        speakText: String? = null
    ) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.EXECUTING,
                statusText = label.lowercase().take(72),
                orbState = OrbState.THINKING,
                activeTool = toolName,
                lastError = null,
                voiceAnnouncement = speakText,
                updatedAtMs = System.currentTimeMillis()
            ),
            speakText = speakText
        )
    }

    fun setVerifying(
        statusText: String = "verifying screen...",
        activeTool: String? = null
    ) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.VERIFYING,
                statusText = statusText.lowercase().take(72),
                orbState = OrbState.THINKING,
                activeTool = activeTool,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun setSpeaking(statusText: String = AssistantPhase.SPEAKING.label) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.SPEAKING,
                statusText = statusText,
                orbState = OrbState.SPEAKING,
                activeTool = null,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    fun setWaitingConfirm(prompt: String) {
        val clean = prompt.trim().take(120)
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.WAITING_CONFIRM,
                statusText = "confirm: ${clean.take(56)}".lowercase(),
                orbState = OrbState.STANDBY,
                audioLevel = 0f,
                activeTool = null,
                lastError = null,
                voiceAnnouncement = clean,
                updatedAtMs = System.currentTimeMillis()
            ),
            speakText = clean
        )
    }

    fun setPaused(reason: String, prompt: String) {
        val clean = prompt.trim().take(120)
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.PAUSED,
                statusText = "paused ($reason)".lowercase().take(72),
                orbState = OrbState.STANDBY,
                audioLevel = 0f,
                activeTool = null,
                lastError = null,
                voiceAnnouncement = clean,
                updatedAtMs = System.currentTimeMillis()
            ),
            speakText = clean
        )
    }

    fun setDone(
        statusText: String = AssistantPhase.DONE.label,
        keepOrbState: OrbState = OrbState.STANDBY,
        speakText: String? = null
    ) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.DONE,
                statusText = statusText.take(72),
                orbState = keepOrbState,
                activeTool = null,
                lastError = null,
                voiceAnnouncement = speakText,
                updatedAtMs = System.currentTimeMillis()
            ),
            speakText = speakText
        )
    }

    fun setError(
        message: String,
        keepOrbState: OrbState = OrbState.STANDBY,
        speakText: String? = null
    ) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.ERROR,
                statusText = message.take(80),
                orbState = keepOrbState,
                audioLevel = 0f,
                activeTool = null,
                lastError = message,
                voiceAnnouncement = speakText,
                updatedAtMs = System.currentTimeMillis()
            ),
            speakText = speakText
        )
    }

    fun setCancelled(
        statusText: String = "stopped",
        speakText: String? = null
    ) {
        val cur = _state.value
        publish(
            cur.copy(
                phase = AssistantPhase.CANCELLED,
                statusText = statusText,
                orbState = OrbState.STANDBY,
                audioLevel = 0f,
                activeTool = null,
                lastError = null,
                voiceAnnouncement = speakText,
                updatedAtMs = System.currentTimeMillis()
            ),
            speakText = speakText
        )
    }

    fun setAudioLevel(level: Float) {
        _state.update { it.copy(audioLevel = level.coerceIn(0f, 1f)) }
    }

    fun fromOrbState(next: OrbState, statusText: String = next.statusLabel.lowercase()) {
        when (next) {
            OrbState.STANDBY -> setStandby(statusText)
            OrbState.LISTENING, OrbState.HEARING_YOU -> setListening(statusText, next)
            OrbState.WAITING_FOR_REPLY, OrbState.THINKING -> setThinking(statusText, next)
            OrbState.SPEAKING -> setSpeaking(statusText)
        }
    }

    fun resetForTest() {
        voiceListener = null
        lastVoiceAtMs = 0L
        lastVoiceKey = ""
        _state.value = RuntimeSnapshot()
    }
}
