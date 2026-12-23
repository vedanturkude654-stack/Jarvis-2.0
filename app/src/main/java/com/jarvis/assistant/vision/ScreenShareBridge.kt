package com.jarvis.assistant.vision

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Bridges explicit user-authorized MediaProjection screen frames into JPEG bytes for Live vision queries. */
class ScreenShareBridge(
    private val context: Context,
    private val onJpegFrame: (ByteArray) -> Unit
) {
    private val projectionManager =
        context.applicationContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    private val running = AtomicBoolean(false)
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var thread: HandlerThread? = null
    @Volatile private var lastSentAtMs = 0L

    fun createConsentIntent(): Intent = projectionManager.createScreenCaptureIntent()

    fun start(resultCode: Int, data: Intent): Boolean {
        if (!running.compareAndSet(false, true)) return true
        val mp = runCatching { projectionManager.getMediaProjection(resultCode, data) }.getOrNull()
        if (mp == null) {
            running.set(false)
            return false
        }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stop()
            }
        }, null)

        val metrics = context.resources.displayMetrics
        val targetW = (metrics.widthPixels / 2).coerceIn(320, 720)
        val targetH = (metrics.heightPixels / 2).coerceIn(480, 1280)
        val reader = ImageReader.newInstance(targetW, targetH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        val bgThread = HandlerThread("jarvis-screen-share").apply { start() }
        thread = bgThread
        val handler = Handler(bgThread.looper)

        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastSentAtMs >= FRAME_INTERVAL_MS) {
                    val jpeg = imageToJpeg(img, targetW, targetH)
                    if (jpeg != null) {
                        lastSentAtMs = now
                        onJpegFrame(jpeg)
                    }
                }
            } finally {
                img.close()
            }
        }, handler)

        virtualDisplay = mp.createVirtualDisplay(
            "jarvis_screen_vision",
            targetW,
            targetH,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
        return true
    }

    fun stop() {
        running.set(false)
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { projection?.stop() }
        projection = null
        thread?.quitSafely()
        thread = null
    }

    fun isRunning(): Boolean = running.get()

    private fun imageToJpeg(img: android.media.Image, w: Int, h: Int): ByteArray? {
        val plane = img.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * w
        val bitmap = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(bitmap, 0, 0, w, h)
        bitmap.recycle()
        return ByteArrayOutputStream().use { out ->
            cropped.compress(Bitmap.CompressFormat.JPEG, 65, out)
            cropped.recycle()
            out.toByteArray()
        }
    }

    companion object {
        private const val FRAME_INTERVAL_MS = 1_500L
    }
}
