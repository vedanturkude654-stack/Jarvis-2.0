package com.jarvis.assistant.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.JarvisPreferences

/**
 * Restarts background wake-word listening after device boot or app update
 * when the user has wake word enabled and mic permission granted.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val prefs = JarvisPreferences(context)
        if (!prefs.wakeWordEnabled.value) {
            ServiceLogBuffer.log("boot", "skipped restart: wake word disabled")
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            ServiceLogBuffer.log("boot", "skipped restart: RECORD_AUDIO not granted")
            return
        }
        ServiceLogBuffer.log("boot", "starting JarvisForegroundService after $action")
        runCatching { JarvisForegroundService.start(context) }
            .onFailure { err ->
                ServiceLogBuffer.setStatus(
                    WakeServiceStatus.PAUSED,
                    "boot start deferred (${err.javaClass.simpleName}); open Jarvis once to resume"
                )
            }
    }
}
