package com.jarvis.assistant.gaming

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tracks gaming mode to keep voice responses brisk and reduce unnecessary visual overhead. */
class GamingModeManager(initialEnabled: Boolean = false) {
    private val _enabled = MutableStateFlow(initialEnabled)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(active: Boolean) {
        _enabled.value = active
    }

    /** Short prompt addendum when Gaming Mode is active. */
    fun promptAddendum(): String? = if (_enabled.value) {
        "GAMING MODE: User is playing a game. Keep answers ultra-short (max one sentence) and avoid interrupting unnecessarily."
    } else {
        null
    }

    /** Lower target FPS / animation intensity indicator when gaming mode is toggled on. */
    fun shouldSimplifyAnimations(): Boolean = _enabled.value
}
