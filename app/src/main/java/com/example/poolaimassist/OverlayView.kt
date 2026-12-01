package com.example.poolaimassist

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.max
import kotlin.math.min

class OverlayView(context: Context) : View(context) {

    @Volatile
    var cueBall: Ball? = null

    @Volatile
    var guides: List<ShotGuide> = emptyList()

    @Volatile
    var pocketPoints: List<Pt> = emptyList()

    @Volatile
    private var detectedBallCount = 0
    private var frameWidth = 0
    private var frameHeight = 0

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val pocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(170, 0, 220, 255)
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }

    private val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 27f
        setShadowLayer(5f, 1f, 1f, Color.BLACK)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        // Capture pixels and overlay-window pixels are not guaranteed to match.
        // Draw all game-coordinate objects using the captured frame dimensions.
        if (frameWidth > 0 && frameHeight > 0) {
            canvas.scale(
                width.toFloat() / frameWidth,
                height.toFloat() / frameHeight
            )
        }

        val pockets = pocketPoints

        for (p in pockets) {
            canvas.drawCircle(p.x, p.y, 22f, pocketPaint)
        }

        // Diagnostic counter: helps distinguish detection problems from drawing problems.
        canvas.drawText(
            "BALLS: $detectedBallCount  SHOTS: ${guides.size}",
            24f,
            42f,
            statusPaint
        )

        val cue = cueBall ?: return

        // Cyan ring confirms where the detector believes the cue ball is.
        ghostPaint.color = Color.CYAN
        canvas.drawCircle(
            cue.center.x,
            cue.center.y,
            max(12f, cue.radiusPx * 1.5f),
            ghostPaint
        )

        if (guides.isEmpty()) return

        // Draw all possible shots using the colour of their target object ball.
        for (guide in guides.drop(1)) {
            val colour = visibleBallColour(guide.objectBall.color)

            linePaint.color = colour
            linePaint.alpha = 145
            linePaint.strokeWidth = 3.5f

            drawExtendedRay(
                canvas,
                cue.center,
                guide.ghostBallCenter,
                linePaint,
                pockets
            )

            drawExtendedRay(
                canvas,
                guide.objectBall.center,
                guide.pocket,
                linePaint,
                pockets
            )
        }

        // Highlight the easiest shot.
        val best = guides.first()
        val bestColour = visibleBallColour(best.objectBall.color)

        linePaint.color = bestColour
        linePaint.alpha = 255
        linePaint.strokeWidth = 7f

        drawExtendedRay(
            canvas,
            cue.center,
            best.ghostBallCenter,
            linePaint,
            pockets
        )

        drawExtendedRay(
            canvas,
            best.objectBall.center,
            best.pocket,
            linePaint,
            pockets
        )

        ghostPaint.color = bestColour
        canvas.drawCircle(
            best.ghostBallCenter.x,
            best.ghostBallCenter.y,
            best.objectBall.radiusPx,
            ghostPaint
        )
    }

    /**
     * Extends a line from start, through the supplied point, to the
     * approximate calibrated table boundary.
     */
    private fun drawExtendedRay(
        canvas: Canvas,
        start: Pt,
        through: Pt,
        paint: Paint,
        pockets: List<Pt>
    ) {
        val direction = (through - start).normalized()
        if (direction.length() < 0.001f) return

        val left = max(0f, (pockets.minOfOrNull { it.x } ?: 0f) - 35f)
        val right = min(
            canvas.width.toFloat(),
            (pockets.maxOfOrNull { it.x } ?: canvas.width.toFloat()) + 35f
        )
        val top = max(0f, (pockets.minOfOrNull { it.y } ?: 0f) - 35f)
        val bottom = min(
            canvas.height.toFloat(),
            (pockets.maxOfOrNull { it.y } ?: canvas.height.toFloat()) + 35f
        )

        var distance = Float.POSITIVE_INFINITY

        if (direction.x > 0.0001f) {
            distance = min(distance, (right - start.x) / direction.x)
        } else if (direction.x < -0.0001f) {
            distance = min(distance, (left - start.x) / direction.x)
        }

        if (direction.y > 0.0001f) {
            distance = min(distance, (bottom - start.y) / direction.y)
        } else if (direction.y < -0.0001f) {
            distance = min(distance, (top - start.y) / direction.y)
        }

        if (!distance.isFinite() || distance <= 0f) return

        val end = start + direction * distance

        canvas.drawLine(
            start.x,
            start.y,
            end.x,
            end.y,
            paint
        )
    }

    /**
     * Converts the sampled ball colour into a bright, visible line colour.
     * Pale/white balls get cyan; very dark balls get purple.
     */
    private fun visibleBallColour(sampledColour: Int): Int {
        if (sampledColour == -1) return Color.CYAN

        val hsv = FloatArray(3)
        Color.colorToHSV(sampledColour, hsv)

        if (hsv[2] < 0.22f) {
            hsv[0] = 275f
            hsv[1] = 0.9f
            hsv[2] = 1f
        } else if (hsv[1] < 0.25f) {
            hsv[0] = 190f
            hsv[1] = 0.9f
            hsv[2] = max(hsv[2], 0.9f)
        } else {
            hsv[1] = max(hsv[1], 0.75f)
            hsv[2] = max(hsv[2], 0.9f)
        }

        return Color.HSVToColor(255, hsv)
    }

    fun update(
        cue: Ball?,
        newGuides: List<ShotGuide>,
        ballCount: Int = 0,
        sourceWidth: Int = 0,
        sourceHeight: Int = 0
    ) {
        cueBall = cue
        guides = newGuides
        detectedBallCount = ballCount
        if (sourceWidth > 0 && sourceHeight > 0) {
            frameWidth = sourceWidth
            frameHeight = sourceHeight
        }
        postInvalidate()
    }

    fun setPockets(newPockets: List<Pt>) {
        pocketPoints = newPockets
        postInvalidate()
    }
}
