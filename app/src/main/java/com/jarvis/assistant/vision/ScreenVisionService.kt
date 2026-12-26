package com.jarvis.assistant.vision

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R
import com.jarvis.assistant.service.JarvisController
import com.jarvis.assistant.service.ServiceLogBuffer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service of type mediaProjection that holds user-authorized screen access
 * strictly for ON-DEMAND single-frame analysis (never streams continuously, never saves screenshots).
 * Displays a persistent notification with a Stop button and hosts the optional floating Jarvis button.
 */
class ScreenVisionService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var overlay: FloatingJarvisOverlay? = null
    private val active = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        instance = this
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                ServiceLogBuffer.log("vision", "stop requested (stop looking)")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SHOW_OVERLAY -> {
                if (active.get()) maybeAttachOverlay()
                return START_NOT_STICKY
            }
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        if (resultCode != Activity.RESULT_OK || data == null) {
            ServiceLogBuffer.log("vision", "missing MediaProjection consent data")
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("ready — tap floating J or ask about screen")
        try {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } catch (e: Exception) {
            ServiceLogBuffer.log("vision", "startForeground(mediaProjection) failed: ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = runCatching { mgr.getMediaProjection(resultCode, data) }.getOrNull()
        if (mp == null) {
            ServiceLogBuffer.log("vision", "getMediaProjection returned null")
            stopSelf()
            return START_NOT_STICKY
        }

        projection = mp
        val thread = HandlerThread("jarvis-screen-vision").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        // Android 14+ requires registering a callback before createVirtualDisplay.
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                ServiceLogBuffer.log("vision", "MediaProjection revoked by system")
                stopSelf()
            }
        }, handler)

        val metrics = resources.displayMetrics
        val w = (metrics.widthPixels / 2).coerceIn(360, 1080)
        val h = (metrics.heightPixels / 2).coerceIn(640, 1920)
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = mp.createVirtualDisplay(
            "jarvis_on_demand_vision",
            w,
            h,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )

        active.set(true)
        _isRunning.value = true
        maybeAttachOverlay()
        ServiceLogBuffer.log("vision", "ScreenVisionService active (on-demand single-frame only)")
        return START_NOT_STICKY
    }

    /** Captures a single in-memory Bitmap frame on demand when the user asks about the screen. */
    fun captureSingleFrame(): Bitmap? {
        if (!active.get()) return null
        val reader = imageReader ?: return null
        val img = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val plane = img.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * img.width
            val full = Bitmap.createBitmap(
                img.width + rowPadding / pixelStride,
                img.height,
                Bitmap.Config.ARGB_8888
            )
            full.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(full, 0, 0, img.width, img.height)
            full.recycle()
            cropped
        } catch (_: Exception) {
            null
        } finally {
            img.close()
        }
    }

    private fun maybeAttachOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        if (overlay != null) return
        val controller = JarvisController.get(this)
        overlay = FloatingJarvisOverlay(
            context = this,
            analyzer = controller.imageVisionAnalyzer,
            onCaptureFrame = { captureSingleFrame() },
            onStopLooking = { stopSelf() }
        ).also { it.show() }
    }

    override fun onDestroy() {
        active.set(false)
        _isRunning.value = false
        if (instance === this) instance = null
        runCatching { overlay?.hide() }
        overlay = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { projection?.stop() }
        projection = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        ServiceLogBuffer.log("vision", "ScreenVisionService stopped")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Jarvis Screen Vision", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPi = PendingIntent.getActivity(
            this, 4401, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, ScreenVisionService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            this, 4402, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Jarvis Screen Vision")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPi)
            .addAction(0, "Stop", stopPi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_screen_vision"
        private const val NOTIFICATION_ID = 4400
        const val ACTION_START = "com.jarvis.assistant.VISION_START"
        const val ACTION_STOP = "com.jarvis.assistant.VISION_STOP"
        const val ACTION_SHOW_OVERLAY = "com.jarvis.assistant.VISION_SHOW_OVERLAY"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        @Volatile private var instance: ScreenVisionService? = null

        fun captureCurrentFrame(): Bitmap? = instance?.captureSingleFrame()

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenVisionService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ScreenVisionService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
                .onFailure { context.stopService(Intent(context, ScreenVisionService::class.java)) }
        }
    }
}
