package com.jarvis.assistant.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R
import com.jarvis.assistant.data.JarvisPreferences

/**
 * Restarts background wake-word listening after device boot or app update.
 * On Android 12–16, if the OS blocks starting a microphone foreground service from the background,
 * posts a silent one-tap notification so the user can resume Jarvis immediately.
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
                    "boot start deferred (${err.javaClass.simpleName}); tap notification to resume"
                )
                postResumeNotification(context)
            }
    }

    private fun postResumeNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "jarvis_boot_resume"
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Jarvis Resume", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            4301,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Jarvis ready")
            .setContentText("Tap once to resume background voice listening")
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
        nm.notify(4301, notification)
    }
}
