package com.jarvis.assistant.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground microphone service owning background wake-word detection, wake lock renewal,
 * live status notification with Stop button, and automatic recovery logs.
 */
class JarvisForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeLockRenewJob: Job? = null
    private var retryJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannel()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:wake_lock").apply {
            setReferenceCounted(false)
        }
        ServiceLogBuffer.log("service", "onCreate complete")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                ServiceLogBuffer.log("service", "Stop requested from notification/UI")
                JarvisController.get(this).stopActiveSession()
                JarvisController.get(this).pauseWakeWord()
                ServiceLogBuffer.setStatus(WakeServiceStatus.STOPPED)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                retryCount = 0
                ServiceLogBuffer.log("service", "manual restart requested")
                JarvisController.get(this).pauseWakeWord()
            }
            ACTION_UPDATE_STATUS -> {
                val text = intent.getStringExtra(EXTRA_STATUS_TEXT)
                    ?: getString(R.string.notification_listening_text)
                notifyStatus(text)
                return START_STICKY
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ServiceLogBuffer.setStatus(WakeServiceStatus.ERROR, "RECORD_AUDIO permission missing")
            stopSelf()
            return START_NOT_STICKY
        }

        ServiceLogBuffer.setStatus(WakeServiceStatus.STARTING)
        val initialText = getString(R.string.notification_listening_text)
        val notification = buildNotification(initialText)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            ServiceLogBuffer.setStatus(
                WakeServiceStatus.ERROR,
                "startForeground failed: ${e.javaClass.simpleName}"
            )
            stopSelf()
            return START_NOT_STICKY
        }

        acquireAndRenewWakeLock()
        JarvisController.get(this).attachWakeServiceSupervisor { reason, shouldRetry ->
            handleWakeLoopStopped(reason, shouldRetry)
        }
        JarvisController.get(this).ensureWakeWordRunning()
        ServiceLogBuffer.setStatus(WakeServiceStatus.RUNNING)
        return START_STICKY
    }

    private var retryCount = 0

    private fun handleWakeLoopStopped(reason: String, shouldRetry: Boolean) {
        if (!shouldRetry) {
            retryCount = 0
            ServiceLogBuffer.setStatus(WakeServiceStatus.ERROR, reason)
            notifyStatus("paused: $reason")
            return
        }
        if (retryCount >= MAX_RETRIES) {
            ServiceLogBuffer.setStatus(WakeServiceStatus.ERROR, "$reason (stopped after $MAX_RETRIES retries)")
            notifyStatus("paused: $reason")
            return
        }
        val attempt = ++retryCount
        val delayMs = RETRY_DELAY_MS * attempt
        ServiceLogBuffer.log("retry", "attempt $attempt/$MAX_RETRIES in ${delayMs}ms after: $reason")
        retryJob?.cancel()
        retryJob = serviceScope.launch {
            delay(delayMs)
            val controller = JarvisController.get(this@JarvisForegroundService)
            if (controller.preferences.wakeWordEnabled.value) {
                controller.ensureWakeWordRunning()
            } else {
                ServiceLogBuffer.setStatus(WakeServiceStatus.PAUSED, "wake word turned off")
            }
        }
    }

    private fun acquireAndRenewWakeLock() {
        renewWakeLockOnce()
        wakeLockRenewJob?.cancel()
        wakeLockRenewJob = serviceScope.launch {
            while (isActive) {
                delay(WAKE_LOCK_RENEW_MS)
                renewWakeLockOnce()
            }
        }
    }

    private fun renewWakeLockOnce() {
        runCatching {
            val wl = wakeLock ?: return
            if (wl.isHeld) wl.release()
            wl.acquire(WAKE_LOCK_TIMEOUT_MS)
            ServiceLogBuffer.log("power", "partial wake lock acquired (renewed)")
        }.onFailure { err ->
            ServiceLogBuffer.log("power", "wake lock failed: ${err.javaClass.simpleName}")
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        wakeLockRenewJob?.cancel()
        retryJob?.cancel()
        JarvisController.get(this).pauseWakeWord()
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
        serviceScope.cancel()
        if (ServiceLogBuffer.status.value != WakeServiceStatus.ERROR) {
            ServiceLogBuffer.setStatus(WakeServiceStatus.STOPPED)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun notifyStatus(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Always include Stop on the persistent notification.
        val stopIntent = Intent(this, JarvisForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.notification_action_stop), stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_voice_service"
        private const val NOTIFICATION_ID = 4102
        private const val WAKE_LOCK_TIMEOUT_MS = 15 * 60 * 1000L
        private const val WAKE_LOCK_RENEW_MS = 12 * 60 * 1000L
        private const val RETRY_DELAY_MS = 2_500L
        private const val MAX_RETRIES = 5
        const val ACTION_START = "com.jarvis.assistant.ACTION_START"
        const val ACTION_RESTART = "com.jarvis.assistant.ACTION_RESTART"
        const val ACTION_STOP = "com.jarvis.assistant.ACTION_STOP"
        const val ACTION_UPDATE_STATUS = "com.jarvis.assistant.ACTION_UPDATE_STATUS"
        private const val EXTRA_STATUS_TEXT = "status_text"
        @Volatile private var instance: JarvisForegroundService? = null

        fun isRunning(): Boolean = instance != null

        fun start(context: Context) {
            val intent = Intent(context, JarvisForegroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching { context.startForegroundService(intent) }
                .onFailure { err ->
                    ServiceLogBuffer.setStatus(
                        WakeServiceStatus.ERROR,
                        "startForegroundService failed: ${err.javaClass.simpleName}"
                    )
                }
        }

        fun restart(context: Context) {
            val intent = Intent(context, JarvisForegroundService::class.java).apply {
                action = ACTION_RESTART
            }
            runCatching { context.startForegroundService(intent) }
                .onFailure { err ->
                    ServiceLogBuffer.setStatus(
                        WakeServiceStatus.ERROR,
                        "restart failed: ${err.javaClass.simpleName}"
                    )
                }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, JarvisForegroundService::class.java))
        }

        fun updateStatus(context: Context, text: String, showStop: Boolean = true) {
            val running = instance ?: return
            running.notifyStatus(text)
        }
    }
}
