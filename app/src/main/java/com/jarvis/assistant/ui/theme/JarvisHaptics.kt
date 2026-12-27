package com.jarvis.assistant.ui.theme

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Tactile haptic feedback controller respecting the user's Settings toggle.
 * Uses Android 12+ predefined VibrationEffects with safe View HapticFeedbackConstants fallback.
 */
@Immutable
class JarvisHaptics(
    val enabled: Boolean,
    private val view: View? = null,
    private val vibrator: Vibrator? = null
) {
    fun tap() {
        if (!enabled) return
        if (!vibratePredefined(VibrationEffect.EFFECT_CLICK)) {
            view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    fun toggle(checked: Boolean) {
        if (!enabled) return
        val effect = if (checked) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK
        if (!vibratePredefined(effect)) {
            view?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    fun confirm() {
        if (!enabled) return
        if (!vibratePredefined(VibrationEffect.EFFECT_HEAVY_CLICK)) {
            view?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        }
    }

    fun success() {
        if (!enabled) return
        runCatching {
            val v = vibrator ?: return@runCatching
            if (v.hasVibrator()) {
                val timings = longArrayOf(0, 18, 45, 24)
                val amps = intArrayOf(0, 110, 0, 170)
                v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
                return
            }
        }
        view?.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    fun error() {
        if (!enabled) return
        if (!vibratePredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)) {
            view?.performHapticFeedback(HapticFeedbackConstants.REJECT)
        }
    }

    fun longPress() {
        if (!enabled) return
        if (!vibratePredefined(VibrationEffect.EFFECT_HEAVY_CLICK)) {
            view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    private fun vibratePredefined(effectId: Int): Boolean {
        return runCatching {
            val v = vibrator ?: return false
            if (!v.hasVibrator()) return false
            v.vibrate(VibrationEffect.createPredefined(effectId))
            true
        }.getOrDefault(false)
    }

    companion object {
        fun from(context: Context, view: View, enabled: Boolean): JarvisHaptics {
            val vibrator = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                    vm?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                }
            }.getOrNull()
            return JarvisHaptics(enabled = enabled, view = view, vibrator = vibrator)
        }
    }
}

val LocalJarvisHaptics = staticCompositionLocalOf { JarvisHaptics(enabled = false) }
