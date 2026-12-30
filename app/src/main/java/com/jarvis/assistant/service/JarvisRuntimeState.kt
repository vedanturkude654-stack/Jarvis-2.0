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
    SPEAKING("speaking"),
    DONE("done"),
    ERROR("error")
}

/** Immutable snapshot observed live by Compose UI and the floating overlay on Dispatchers.Main. */
@Immutable
data class RuntimeSnapshot(
    val phase: AssistantPhase = AssistantPhase.STANDBY,
    val statusText: String = AssistantPhase.STANDBY.label,
    val orbState: OrbState = OrbState.STANDBY,
    val audioLevel: Float = 0f,
    val activeTool: String? = null,
    val lastError: String? = null,
    val updatedAtMs: Long = 0L
)

/**
 * Single source of truth singleton MutableStateFlow / StateFlow for every Jarvis service,
 * voice session, and tool state transition (Standby, Listening, Executing, Done, Error).
 */
object JarvisRuntimeState {
    private val _state = MutableStateFlow(RuntimeSnapshot())
    val state: StateFlow<RuntimeSnapshot> = _state.asStateFlow()

    fun setStandby(statusText: String = AssistantPhase.STANDBY.label) {
        _state.update {
            RuntimeSnapshot(
                phase = AssistantPhase.STANDBY,
                statusText = statusText,
                orbState = OrbState.STANDBY,
                audioLevel = 0f,
                activeTool = null,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun setListening(
        statusText: String = AssistantPhase.LISTENING.label,
        orbState: OrbState = OrbState.LISTENING
    ) {
        _state.update {
            it.copy(
                phase = AssistantPhase.LISTENING,
                statusText = statusText,
                orbState = orbState,
                activeTool = null,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun setThinking(
        statusText: String = AssistantPhase.THINKING.label,
        orbState: OrbState = OrbState.THINKING
    ) {
        _state.update {
            it.copy(
                phase = AssistantPhase.THINKING,
                statusText = statusText,
                orbState = orbState,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun setExecuting(toolName: String, label: String = "executing $toolName") {
        _state.update {
            it.copy(
                phase = AssistantPhase.EXECUTING,
                statusText = label.lowercase(),
                orbState = OrbState.THINKING,
                activeTool = toolName,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun setSpeaking(statusText: String = AssistantPhase.SPEAKING.label) {
        _state.update {
            it.copy(
                phase = AssistantPhase.SPEAKING,
                statusText = statusText,
                orbState = OrbState.SPEAKING,
                activeTool = null,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun setDone(statusText: String = AssistantPhase.DONE.label, keepOrbState: OrbState = OrbState.STANDBY) {
        _state.update {
            it.copy(
                phase = AssistantPhase.DONE,
                statusText = statusText,
                orbState = keepOrbState,
                activeTool = null,
                lastError = null,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    }

    fun setError(message: String, keepOrbState: OrbState = OrbState.STANDBY) {
        _state.update {
            it.copy(
                phase = AssistantPhase.ERROR,
                statusText = message.take(80),
                orbState = keepOrbState,
                audioLevel = 0f,
                activeTool = null,
                lastError = message,
                updatedAtMs = System.currentTimeMillis()
            )
        }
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
        _state.value = RuntimeSnapshot()
    }
}
