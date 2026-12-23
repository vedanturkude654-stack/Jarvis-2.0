package com.jarvis.assistant.vision

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit user-triggered Camera2 JPEG streamer (throttled ~1 fps, never starts silently). */
class CameraVisionStreamer(
    context: Context,
    private val onJpegFrame: (ByteArray) -> Unit,
    private val onError: (String) -> Unit
) {
    private val cameraManager =
        context.applicationContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val running = AtomicBoolean(false)
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    @Volatile private var lastSentAtMs = 0L

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        val cameraId = chooseCameraId()
        if (cameraId == null) {
            running.set(false)
            onError("camera unavailable")
            return false
        }

        val bgThread = HandlerThread("jarvis-camera-vision").apply { start() }
        thread = bgThread
        handler = Handler(bgThread.looper)

        val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastSentAtMs >= FRAME_INTERVAL_MS) {
                    val buf = img.planes[0].buffer
                    val bytes = ByteArray(buf.remaining())
                    buf.get(bytes)
                    lastSentAtMs = now
                    onJpegFrame(bytes)
                }
            } finally {
                img.close()
            }
        }, handler)

        return try {
            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    createPreviewSession(camera, reader)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    stop()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    onError("camera error $error")
                    stop()
                }
            }, handler)
            true
        } catch (_: SecurityException) {
            stop()
            onError("camera permission denied")
            false
        } catch (_: Exception) {
            stop()
            onError("camera start failed")
            false
        }
    }

    fun stop() {
        running.set(false)
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        thread?.quitSafely()
        thread = null
        handler = null
    }

    fun isRunning(): Boolean = running.get()

    private fun createPreviewSession(camera: CameraDevice, reader: ImageReader) {
        val surface = reader.surface
        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            set(CaptureRequest.JPEG_QUALITY, 68.toByte())
        }
        @Suppress("DEPRECATION")
        camera.createCaptureSession(
            listOf(surface),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (!running.get()) {
                        session.close()
                        return
                    }
                    captureSession = session
                    runCatching { session.setRepeatingRequest(request.build(), null, handler) }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onError("camera session failed")
                    stop()
                }
            },
            handler
        )
    }

    private fun chooseCameraId(): String? {
        val ids = runCatching { cameraManager.cameraIdList }.getOrNull().orEmpty()
        return ids.firstOrNull { id ->
            runCatching {
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }.getOrDefault(false)
        } ?: ids.firstOrNull()
    }

    companion object {
        private const val FRAME_INTERVAL_MS = 1_200L
    }
}
