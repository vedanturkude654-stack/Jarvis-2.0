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
 * automatic recovery with respectful exponential backoff, audio-busy resume watcher, and
 * Talk/Stop notification controls.
 */
class JarvisForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeLockRenewJob: Job? = null
    private var retryJob: Job? = null
    private var audioResumeWatchJob: Job? = null

    @Volatile private var retryCount = 0
    @Volatile private var isForegrounded = false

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
                audioResumeWatchJob?.cancel()
                retryJob?.cancel()
                ServiceLogBuffer.setStatus(WakeServiceStatus.STOPPED)
                JarvisRuntimeState.setStandby("standby")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_STATUS -> {
                val text = intent.getStringExtra(EXTRA_STATUS_TEXT)
                    ?: dynamicWakeListeningText()
                if (isForegrounded) {
                    notifyStatus(text)
                    return START_STICKY
                }
            }
            ACTION_RESTART -> {
                retryCount = 0
                retryJob?.cancel()
                ServiceLogBuffer.log("service", "manual restart requested")
                JarvisController.get(this).pauseWakeWord()
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ServiceLogBuffer.setStatus(WakeServiceStatus.ERROR, "RECORD_AUDIO permission missing")
            JarvisRuntimeState.setError("microphone permission missing")
            stopSelf()
            return START_NOT_STICKY
        }

        ServiceLogBuffer.setStatus(WakeServiceStatus.STARTING)
        val initialText = dynamicWakeListeningText()
        JarvisRuntimeState.setStandby(initialText)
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
            isForegrounded = true
        } catch (e: Exception) {
            ServiceLogBuffer.setStatus(
                WakeServiceStatus.ERROR,
                "startForeground failed: ${e.javaClass.simpleName}"
            )
            JarvisRuntimeState.setError("service failed to start")
            stopSelf()
            return START_NOT_STICKY
        }

        acquireAndRenewWakeLock()
        startAudioResumeWatcher()
        JarvisController.get(this).attachWakeServiceSupervisor { reason, shouldRetry ->
            handleWakeLoopStopped(reason, shouldRetry)
        }
        JarvisController.get(this).ensureWakeWordRunning()
        return START_STICKY
    }

    private fun dynamicWakeListeningText(): String {
        val persona = JarvisController.get(this).preferences.activePersona.value
        return "listening for ${com.jarvis.assistant.data.WakePhrases.primaryPhraseFor(persona)}"
    }

    private fun handleWakeLoopStopped(reason: String, shouldRetry: Boolean) {
        if (!shouldRetry) {
            retryCount = 0
            retryJob?.cancel()
            ServiceLogBuffer.setStatus(WakeServiceStatus.ERROR, reason)
            notifyStatus("paused: $reason")
            return
        }
        val attempt = ++retryCount
        // Exponential backoff capped at 30 seconds so wake detection recovers without thrashing AudioRecord.
        val delayMs = (RETRY_BASE_DELAY_MS * (1L shl (attempt - 1).coerceAtMost(4)))
            .coerceAtMost(MAX_RETRY_DELAY_MS)
        if (attempt > MAX_FAST_RETRIES) {
            ServiceLogBuffer.setStatus(
                WakeServiceStatus.PAUSED,
                "$reason (retrying in ${delayMs / 1000}s)"
            )
            notifyStatus("retrying wake listener...")
        } else {
            ServiceLogBuffer.log("retry", "attempt $attempt in ${delayMs}ms after: $reason")
        }
        retryJob?.cancel()
        retryJob = serviceScope.launch {
            delay(delayMs)
            val controller = JarvisController.get(this@JarvisForegroundService)
            if (controller.preferences.wakeWordEnabled.value && !controller.isExternalAudioBusy()) {
                controller.ensureWakeWordRunning()
            } else if (!controller.preferences.wakeWordEnabled.value) {
                ServiceLogBuffer.setStatus(WakeServiceStatus.PAUSED, "wake word turned off")
            }
        }
    }

    /**
     * Watches for end of phone calls and resumes wake listening afterward.
     * Deliberately respects active exponential-backoff retries so it never thrashes AudioRecord.
     */
    private fun startAudioResumeWatcher() {
        audioResumeWatchJob?.cancel()
        audioResumeWatchJob = serviceScope.launch {
            var wasAudioBusy = false
            while (isActive) {
                delay(AUDIO_WATCH_INTERVAL_MS)
                val controller = JarvisController.get(this@JarvisForegroundService)
                if (!controller.preferences.wakeWordEnabled.value) {
                    releaseWakeLockIfHeld()
                    continue
                }
                val busy = controller.isExternalAudioBusy()
                if (busy) {
                    if (!wasAudioBusy) {
                        wasAudioBusy = true
                        retryJob?.cancel()
                        releaseWakeLockIfHeld()
                        ServiceLogBuffer.setStatus(WakeServiceStatus.PAUSED, "waiting for call/audio to end")
                        notifyStatus("paused during call")
                    }
                    continue
                }
                if (wasAudioBusy) {
                    wasAudioBusy = false
                    retryCount = 0
                    retryJob?.cancel()
                    renewWakeLockOnce()
                    ServiceLogBuffer.log("audio", "call/audio finished; resuming wake listener")
                    notifyStatus(dynamicWakeListeningText())
                    controller.ensureWakeWordRunning()
                } else if (retryJob?.isActive != true && controller.shouldResumeWakeListener()) {
                    // Only resume when no backoff retry is currently waiting.
                    controller.ensureWakeWordRunning()
                }
            }
        }
    }

    private fun acquireAndRenewWakeLock() {
        renewWakeLockOnce()
        wakeLockRenewJob?.cancel()
        wakeLockRenewJob = serviceScope.launch {
            while (isActive) {
                delay(WAKE_LOCK_RENEW_MS)
                val controller = JarvisController.get(this@JarvisForegroundService)
                if (controller.preferences.wakeWordEnabled.value && !controller.isExternalAudioBusy()) {
                    renewWakeLockOnce()
                } else {
                    releaseWakeLockIfHeld()
                }
            }
        }
    }

    private fun releaseWakeLockIfHeld() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                ServiceLogBuffer.log("power", "partial wake lock released (idle/paused)")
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
        isForegrounded = false
        wakeLockRenewJob?.cancel()
        retryJob?.cancel()
        audioResumeWatchJob?.cancel()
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

        // Use an Activity PendingIntent so Android 12+ always grants clean foreground mic access.
        val talkIntent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_START_LISTENING
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val talkPending = PendingIntent.getActivity(
            this,
            2,
            talkIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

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
            .addAction(0, getString(R.string.notification_action_talk), talkPending)
            .addAction(0, getString(R.string.notification_action_stop), stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_voice_service"
        private const val NOTIFICATION_ID = 4102
        private const val WAKE_LOCK_TIMEOUT_MS = 15 * 60 * 1000L
        private const val WAKE_LOCK_RENEW_MS = 12 * 60 * 1000L
        private const val RETRY_BASE_DELAY_MS = 2_500L
        private const val MAX_RETRY_DELAY_MS = 30_000L
        private const val MAX_FAST_RETRIES = 4
        private const val AUDIO_WATCH_INTERVAL_MS = 4_000L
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
            if (running.isForegrounded) {
                running.notifyStatus(text)
            }
        }
    }
}
