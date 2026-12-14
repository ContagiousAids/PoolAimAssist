package com.example.poolaimassist

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.core.app.NotificationCompat

class OverlayService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val CHANNEL_ID = "pool_aim_assist_channel"
        private const val NOTIFICATION_ID = 1
    }

    private var mediaProjection: MediaProjection? = null
    private var captureEngine: CaptureEngine? = null
    private var overlayView: OverlayView? = null
    private var controlPanel: ControlPanelView? = null
    private var calibrationOverlay: CalibrationOverlay? = null
    private var windowManager: WindowManager? = null
    private var detector: OnnxBallDetector? = null
    private val ballStabilizer = BallStabilizer(650L)
    private var stableAutoPockets: List<Pt> = emptyList()

    // Preserve the last valid shot through temporary detection dropouts.
    private var lastGoodCue: Ball? = null
    private var lastGoodGuides: List<ShotGuide> = emptyList()
    private var lastGoodGuideTime = 0L
    private var lastSelectedGuide: ShotGuide? = null
    private var lastSelectedGuideTime = 0L

    private var calibrating = false
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (started) return START_NOT_STICKY

        try {
            createNotificationChannel()

            val notification = buildNotification(
                "Starting screen capture and overlay..."
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, -1) ?: -1

            val resultData: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent?.getParcelableExtra(EXTRA_RESULT_DATA)
            }

            if (resultCode != android.app.Activity.RESULT_OK || resultData == null) {
                throw IllegalStateException(
                    "Screen capture permission data was missing. Stop and start the app again."
                )
            }

            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE)
                as MediaProjectionManager

            mediaProjection = manager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("Android did not provide a screen capture session.")

            mediaProjection?.registerCallback(
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        updateNotification("Screen capture stopped. Start Aim Assist again.")
                        stopSelf()
                    }
                },
                Handler(Looper.getMainLooper())
            )

            windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            detector = OnnxBallDetector(this)

            addOverlayWindow()
            addControlPanel()

            // Start with automatic table/pocket detection; manual calibration is optional.

            val projection = mediaProjection
                ?: throw IllegalStateException("Screen capture session disappeared.")

            captureEngine = CaptureEngine(this, projection, intervalMs = 55L) { bitmap ->
                try {
                    processFrame(bitmap)
                } catch (_: Exception) {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }

            captureEngine?.start()
                ?: throw IllegalStateException("Screen capture engine failed to start.")

            started = true
            updateNotification("Overlay active. Open 8 Ball Pool.")
            return START_NOT_STICKY

        } catch (e: Exception) {
            val reason = e.message ?: e.javaClass.simpleName
            updateNotification("STARTUP FAILED: $reason")
            cleanup()
            return START_NOT_STICKY
        }
    }

    private fun processFrame(bitmap: android.graphics.Bitmap) {
        try {
            if (calibrating) return

            val savedPockets = CalibrationStore.loadPockets(
                this, bitmap.width, bitmap.height
            )

            val pockets = if (savedPockets.size == 6) {
                stableAutoPockets = savedPockets
                savedPockets
            } else {
                val detected = AutoPocketDetector.detect(bitmap)

                if (detected.size == 6) {
                    if (stableAutoPockets.size != 6) {
                        stableAutoPockets = detected
                    } else {
                        val old = stableAutoPockets
                        val shift = detected.indices.map { i ->
                            (detected[i] - old[i]).length()
                        }.average().toFloat()

                        if (shift < maxOf(bitmap.width, bitmap.height) * 0.06f) {
                            stableAutoPockets = detected.indices.map { i ->
                                Pt(
                                    old[i].x * 0.80f + detected[i].x * 0.20f,
                                    old[i].y * 0.80f + detected[i].y * 0.20f
                                )
                            }
                        }
                    }
                    stableAutoPockets
                } else if (stableAutoPockets.size == 6) {
                    stableAutoPockets
                } else {
                    AutoPocketDetector.fallback(bitmap)
                }
            }

            val rawBalls = detector?.detectBalls(bitmap, pockets).orEmpty()
            val balls = ballStabilizer.update(rawBalls)
            val detectedCue = balls.firstOrNull { it.isCueBall }
            val objectBalls = balls.filterNot { it.isCueBall }

            val now = android.os.SystemClock.uptimeMillis()

            val calculatedGuides =
                if (detectedCue != null && pockets.size == 6) {
                    TrajectoryCalculator.computeShotGuides(
                        detectedCue, objectBalls, pockets
                    )
                } else {
                    emptyList()
                }

            val orderedGuides = stabilizeGuideSelection(calculatedGuides, now)

            // Save only complete, valid aiming solutions.
            if (detectedCue != null) {
                lastGoodCue = detectedCue
            }

            if (orderedGuides.isNotEmpty()) {
                lastGoodGuides = orderedGuides
                lastGoodGuideTime = now
            }

            // Bridge short detection dropouts instead of clearing the overlay.
            val keepPrevious =
                lastGoodGuides.isNotEmpty() &&
                now - lastGoodGuideTime <= 700L

            val displayCue =
                detectedCue ?: if (keepPrevious) lastGoodCue else null

            val displayGuides = when {
                orderedGuides.isNotEmpty() -> orderedGuides
                keepPrevious -> lastGoodGuides
                else -> emptyList()
            }

            val aimDirection = if (detectedCue != null) {
                CueAimDetector.detect(bitmap, detectedCue, balls)
            } else null
            val predictions = if (detectedCue != null && aimDirection != null) {
                BallMotionSimulator.simulate(detectedCue, objectBalls, pockets, aimDirection)
            } else emptyList()

            overlayView?.setPockets(pockets)
            overlayView?.update(
                displayCue,
                displayGuides,
                balls.size,
                bitmap.width,
                bitmap.height,
                aimDirection,
                predictions
            )
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun stabilizeGuideSelection(
        guides: List<ShotGuide>,
        now: Long
    ): List<ShotGuide> {
        if (guides.isEmpty()) {
            if (now - lastSelectedGuideTime > 900L) lastSelectedGuide = null
            return emptyList()
        }

        val previous = lastSelectedGuide
        val previousIndex = if (previous == null || now - lastSelectedGuideTime > 900L) {
            -1
        } else {
            guides.indexOfFirst { isSameShot(previous, it) }
        }

        val selectedIndex =
            if (previousIndex in 0 until minOf(3, guides.size)) previousIndex else 0

        val selected = guides[selectedIndex]
        lastSelectedGuide = selected
        lastSelectedGuideTime = now

        return buildList {
            add(selected)
            guides.forEachIndexed { index, guide ->
                if (index != selectedIndex) add(guide)
            }
        }
    }

    private fun isSameShot(a: ShotGuide, b: ShotGuide): Boolean {
        val ballDistance = (a.objectBall.center - b.objectBall.center).length()
        val pocketDistance = (a.pocket - b.pocket).length()
        val radius = maxOf(a.objectBall.radiusPx, b.objectBall.radiusPx)
        return ballDistance <= maxOf(28f, radius * 2.5f) &&
            pocketDistance <= maxOf(36f, radius * 3f)
    }

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun addOverlayWindow() {
        val wm = windowManager
            ?: throw IllegalStateException("Window manager unavailable.")

        val view = OverlayView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.START
        wm.addView(view, params)
        overlayView = view
    }

    private fun addControlPanel() {
        val wm = windowManager
            ?: throw IllegalStateException("Window manager unavailable.")

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.START
        params.x = 24
        params.y = 120

        val panel = ControlPanelView(
            this,
            wm,
            params,
            onCalibrate = { startCalibration() },
            onStop = { stopSelf() },
            onToggleAlternatives = {
                overlayView?.setShowAlternatives(it)
            },
            onTogglePockets = {
                overlayView?.setShowPockets(it)
            }
        )

        wm.addView(panel, params)
        controlPanel = panel
    }

    private fun startCalibration() {
        if (calibrating) return

        val wm = windowManager
            ?: throw IllegalStateException("Cannot calibrate: window manager unavailable.")

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.START

        val calib = CalibrationOverlay(this) { pockets ->
            CalibrationStore.savePockets(this, pockets)
            stopCalibration()
        }

        wm.addView(calib, params)
        calibrationOverlay = calib
        calibrating = true
    }

    private fun stopCalibration() {
        ballStabilizer.clear()
        stableAutoPockets = emptyList()
        lastGoodCue = null
        lastGoodGuides = emptyList()
        lastGoodGuideTime = 0L
        calibrating = false
        calibrationOverlay?.let {
            runCatching { windowManager?.removeView(it) }
        }
        calibrationOverlay = null
        overlayView?.setPockets(emptyList())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Pool Aim Assist",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Pool Aim Assist")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        runCatching {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(message))
        }
    }

    private fun cleanup() {
        runCatching { captureEngine?.stop() }
        captureEngine = null

        runCatching { detector?.close() }
        detector = null

        calibrationOverlay?.let {
            runCatching { windowManager?.removeView(it) }
        }
        calibrationOverlay = null

        controlPanel?.let {
            runCatching { windowManager?.removeView(it) }
        }
        controlPanel = null

        overlayView?.let {
            runCatching { windowManager?.removeView(it) }
        }
        overlayView = null

        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        ballStabilizer.clear()
        stableAutoPockets = emptyList()
        lastGoodCue = null
        lastGoodGuides = emptyList()
        lastGoodGuideTime = 0L
        calibrating = false
        started = false
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }
}
