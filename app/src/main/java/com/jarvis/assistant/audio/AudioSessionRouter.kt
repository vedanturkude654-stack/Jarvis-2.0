package com.jarvis.assistant.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build

/** Manages transient audio focus and voice communication routing (speakerphone when no headset). */
class AudioSessionRouter(context: Context) {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var focusRequest: AudioFocusRequest? = null
    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var active: Boolean = false

    fun acquireVoiceSession(onFocusLost: (() -> Unit)? = null): Boolean {
        if (active) return true
        previousMode = audioManager.mode

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    // Stop only on permanent focus loss (e.g., phone call).
                    // Opening another app sends AUDIOFOCUS_LOSS_TRANSIENT; keep AudioTrack alive
                    // so spoken tool confirmation plays immediately.
                    AudioManager.AUDIOFOCUS_LOSS -> onFocusLost?.invoke()
                    AudioManager.AUDIOFOCUS_GAIN,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT -> {
                        if (active) routeToPreferredOutput()
                    }
                }
            }
            .build()

        val granted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusRequest = request
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        routeToPreferredOutput()
        active = true
        return granted
    }

    /** Re-asserts transient audio focus right after a device/Accessibility tool launches another app. */
    fun reassertVoiceFocus(): Boolean {
        val req = focusRequest ?: return false
        val granted = runCatching {
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }.getOrDefault(false)
        if (active) {
            runCatching {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                routeToPreferredOutput()
            }
        }
        return granted
    }

    fun releaseVoiceSession() {
        if (!active) return
        active = false
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
        }
        runCatching { audioManager.mode = previousMode }
        focusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        focusRequest = null
    }

    fun isExternalCallOrAudioBusy(): Boolean {
        val mode = audioManager.mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE
    }

    private fun routeToPreferredOutput() {
        if (isHeadsetConnected()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val headset = findHeadsetDevice()
                if (headset != null) {
                    runCatching { audioManager.setCommunicationDevice(headset) }
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val speaker = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speaker != null) {
                    runCatching { audioManager.setCommunicationDevice(speaker) }
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
            }
        }
    }

    private fun isHeadsetConnected(): Boolean {
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return devices.any { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_BLE_HEADSET -> true
                else -> false
            }
        }
    }

    private fun findHeadsetDevice(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val preferred = setOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        )
        return audioManager.availableCommunicationDevices.firstOrNull { it.type in preferred }
    }
}
