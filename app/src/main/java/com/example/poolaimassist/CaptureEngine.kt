package com.example.poolaimassist

import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager

class CaptureEngine(
    private val context: Context,
    private val mediaProjection: MediaProjection,
    private val intervalMs: Long = 100L,
    private val onFrame: (Bitmap) -> Unit
) {
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val thread =
        HandlerThread("PoolAimCapture").apply { start() }

    private val handler = Handler(thread.looper)
    private var running = false

    private val width: Int
    private val height: Int
    private val density: Int

    init {
        val wm =
            context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val metrics = DisplayMetrics()

        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)

        width = maxOf(metrics.widthPixels, metrics.heightPixels)
        height = minOf(metrics.widthPixels, metrics.heightPixels)
        density = metrics.densityDpi
    }

    fun start() {
        if (running) return
        running = true

        imageReader = ImageReader.newInstance(
            width,
            height,
            android.graphics.PixelFormat.RGBA_8888,
            3
        )

        virtualDisplay = mediaProjection.createVirtualDisplay(
            "PoolAimAssistCapture",
            width,
            height,
            density,
            android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface,
            null,
            handler
        )

        scheduleNext()
    }

    private fun scheduleNext() {
        if (!running) return

        handler.postDelayed({
            if (running) {
                grabFrame()
                scheduleNext()
            }
        }, intervalMs)
    }

    private fun grabFrame() {
        val reader = imageReader ?: return

        val image = try {
            reader.acquireLatestImage()
        } catch (_: Exception) {
            null
        } ?: return

        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width

            val padded = Bitmap.createBitmap(
                width + rowPadding / pixelStride,
                height,
                Bitmap.Config.ARGB_8888
            )

            padded.copyPixelsFromBuffer(buffer)

            val cropped = Bitmap.createBitmap(
                padded, 0, 0, width, height
            )

            // Android can return the original bitmap when no crop is needed.
            // Do not recycle it before the processing callback owns it.
            if (cropped !== padded && !padded.isRecycled) {
                padded.recycle()
            }

            onFrame(cropped)

        } catch (_: Exception) {
            // The next capture retries transient errors.
        } finally {
            image.close()
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        thread.quitSafely()
    }
}
