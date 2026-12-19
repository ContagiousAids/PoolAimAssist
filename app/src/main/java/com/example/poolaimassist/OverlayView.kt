package com.example.poolaimassist

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.View
import kotlin.math.max
import kotlin.math.min

class OverlayView(context: Context) : View(context) {
    @Volatile private var targetCue: Ball? = null
    @Volatile private var targetGuides: List<ShotGuide> = emptyList()
    @Volatile private var targetPockets: List<Pt> = emptyList()
    @Volatile private var targetAimDirection: Pt? = null
    @Volatile private var targetPredictions: List<PredictedBallPath> = emptyList()
    @Volatile private var detectedBallCount = 0
    @Volatile private var frameWidth = 0
    @Volatile private var frameHeight = 0

    private var drawnCue: Ball? = null
    private var drawnGuides: List<ShotGuide> = emptyList()
    private var drawnPockets: List<Pt> = emptyList()

    @Volatile var showAlternatives = false
        private set
    @Volatile var showPockets = true
        private set

    private val mainLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(65, 235, 255)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f
        setShadowLayer(5f, 0f, 0f, Color.BLACK)
    }
    private val objectLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4f
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    private val altLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(155, 105, 190, 220)
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(13f, 10f), 0f)
    }
    private val ghostPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        setShadowLayer(5f, 0f, 0f, Color.BLACK)
    }
    private val pocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(210, 55, 225, 255)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val selectedPocketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(120, 255, 150)
        style = Paint.Style.STROKE
        strokeWidth = 5f
        setShadowLayer(6f, 0f, 0f, Color.BLACK)
    }
    private val aimRayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(70, 255, 245)
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
        strokeCap = Paint.Cap.ROUND
        setShadowLayer(6f, 0f, 0f, Color.BLACK)
    }
    private val predictedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    private val finalPositionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.8f
        color = Color.WHITE
    }
    private val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 24f
        setShadowLayer(5f, 1f, 1f, Color.BLACK)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sw = frameWidth.takeIf { it > 0 } ?: width
        val sh = frameHeight.takeIf { it > 0 } ?: height
        if (sw <= 0 || sh <= 0 || width <= 0 || height <= 0) return

        val cueTarget = targetCue
        val guideTarget = targetGuides
        val pocketTarget = targetPockets
        val aimDirection = targetAimDirection
        val predictions = targetPredictions
        val cue = blendBall(drawnCue, cueTarget, 0.30f)
        val guides = blendGuides(drawnGuides, guideTarget, 0.30f)
        val pockets = blendPoints(drawnPockets, pocketTarget, 0.30f)

        // Snap every rendered shot to the same six pocket markers drawn above.
        // Recompute the ghost-ball contact point from that exact pocket so the
        // cue path and object path cannot use different pocket coordinates.
        val alignedGuides = if (cue != null && pockets.size == 6) {
            guides.map { guide ->
                val pocket = pockets.minByOrNull { (it - guide.pocket).length() }
                    ?: guide.pocket
                val direction = (pocket - guide.objectBall.center).normalized()
                val contactDistance = cue.radiusPx + guide.objectBall.radiusPx
                guide.copy(
                    pocket = pocket,
                    ghostBallCenter = guide.objectBall.center - direction * contactDistance
                )
            }
        } else {
            guides
        }

        drawnCue = cue
        drawnGuides = guides
        drawnPockets = pockets

        val moving = needsAnimation(cue, cueTarget) ||
            needsGuideAnimation(guides, guideTarget) ||
            needsPointAnimation(pockets, pocketTarget)

        val scale = min(width.toFloat() / sw, height.toFloat() / sh)
        val ox = (width - sw * scale) / 2f
        val oy = (height - sh * scale) / 2f

        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(scale, scale)

        if (showPockets) {
            pockets.forEach { canvas.drawCircle(it.x, it.y, 17f, pocketPaint) }
        }

        canvas.drawText(
            "BALLS $detectedBallCount  |  ${if (cueTarget != null) "CUE OK" else "FINDING CUE"}  |  SHOTS ${guideTarget.size}",
            24f, 38f, statusPaint
        )

        if (cue != null && aimDirection != null) {
            drawAimRay(canvas, cue, aimDirection, pockets, sw, sh)
        }

        // Each detected ball gets its own projected trail and resting-position ring.
        predictions.forEach { prediction ->
            if (prediction.points.size < 2) return@forEach
            predictedPaint.color = if (prediction.isCueBall) Color.WHITE else visibleBallColour(prediction.color)
            for (index in 0 until prediction.points.lastIndex) {
                val from = prediction.points[index]
                val to = prediction.points[index + 1]
                canvas.drawLine(from.x, from.y, to.x, to.y, predictedPaint)
            }
            if (!prediction.pocketed) {
                finalPositionPaint.color = predictedPaint.color
                canvas.drawCircle(
                    prediction.finalCenter.x, prediction.finalCenter.y,
                    max(7f, (cue?.radiusPx ?: 10f) * 0.65f), finalPositionPaint
                )
            }
        }

        // Keep calculator-selected routes optional, rather than letting them replace the real cue aim.
        if (showAlternatives && cue != null && guides.isNotEmpty()) {
            guides.take(4).forEach { guide ->
                canvas.drawLine(cue.center.x, cue.center.y, guide.ghostBallCenter.x, guide.ghostBallCenter.y, altLine)
                canvas.drawLine(guide.objectBall.center.x, guide.objectBall.center.y, guide.pocket.x, guide.pocket.y, altLine)
            }
        }

        canvas.restore()
        if (moving) postInvalidateOnAnimation()
    }

    /**
     * Draw from the cue-ball's front edge to the ghost cue-ball's near edge.
     * ghostCenter is the desired cue-ball CENTRE at impact.
     */
    private fun drawCuePath(
        canvas: Canvas,
        cue: Ball,
        ghostCenter: Pt,
        paint: Paint
    ) {
        val delta = ghostCenter - cue.center
        val distance = delta.length()
        if (distance <= 1f) return

        val direction = delta * (1f / distance)
        val radius = cue.radiusPx.coerceAtLeast(0f)
        if (distance <= radius * 2f) return

        val start = cue.center + direction * radius
        val end = ghostCenter - direction * radius
        canvas.drawLine(start.x, start.y, end.x, end.y, paint)
    }

    /**
     * Draw from the object-ball edge and stop at the pocket mouth.
     */
    private fun drawObjectPath(
        canvas: Canvas,
        ball: Ball,
        pocket: Pt,
        paint: Paint
    ) {
        val delta = pocket - ball.center
        val distance = delta.length()
        if (distance <= 1f) return

        val direction = delta * (1f / distance)
        val ballInset = ball.radiusPx.coerceAtLeast(0f)
        val pocketInset = min(ball.radiusPx * 1.25f, distance * 0.35f)
        if (distance <= ballInset + pocketInset) return

        val start = ball.center + direction * ballInset
        val end = pocket - direction * pocketInset
        canvas.drawLine(start.x, start.y, end.x, end.y, paint)
    }

    private fun drawAimRay(canvas: Canvas, cue: Ball, input: Pt, pockets: List<Pt>, sourceWidth: Int, sourceHeight: Int) {
        val direction = input.normalized()
        val left = if (pockets.size == 6) pockets.minOf { it.x } else 0f
        val right = if (pockets.size == 6) pockets.maxOf { it.x } else sourceWidth.toFloat()
        val top = if (pockets.size == 6) pockets.minOf { it.y } else 0f
        val bottom = if (pockets.size == 6) pockets.maxOf { it.y } else sourceHeight.toFloat()
        var distance = Float.POSITIVE_INFINITY
        if (direction.x > 0.0001f) distance = min(distance, (right - cue.center.x) / direction.x)
        if (direction.x < -0.0001f) distance = min(distance, (left - cue.center.x) / direction.x)
        if (direction.y > 0.0001f) distance = min(distance, (bottom - cue.center.y) / direction.y)
        if (direction.y < -0.0001f) distance = min(distance, (top - cue.center.y) / direction.y)
        if (!distance.isFinite() || distance <= cue.radiusPx) return
        val from = cue.center + direction * cue.radiusPx
        val to = cue.center + direction * distance
        canvas.drawLine(from.x, from.y, to.x, to.y, aimRayPaint)
    }

    private fun blendBall(old: Ball?, target: Ball?, a: Float): Ball? {
        if (target == null) return null
        if (old == null || old.isCueBall != target.isCueBall) return target
        return target.copy(
            center = blendPoint(old.center, target.center, a),
            radiusPx = lerp(old.radiusPx, target.radiusPx, a)
        )
    }

    private fun blendGuides(
        old: List<ShotGuide>,
        target: List<ShotGuide>,
        a: Float
    ): List<ShotGuide> {
        if (target.isEmpty()) return emptyList()
        return target.map { current ->
            val previous = findMatchingGuide(old, current)
                ?: return@map current

            current.copy(
                objectBall = blendBall(
                    previous.objectBall, current.objectBall, a
                ) ?: current.objectBall,
                pocket = blendPoint(previous.pocket, current.pocket, a),
                ghostBallCenter = blendPoint(
                    previous.ghostBallCenter, current.ghostBallCenter, a
                ),
                cutAngleDeg = lerp(
                    previous.cutAngleDeg, current.cutAngleDeg, a
                )
            )
        }
    }

    private fun findMatchingGuide(
        old: List<ShotGuide>,
        current: ShotGuide
    ): ShotGuide? {
        val radius = current.objectBall.radiusPx
        val ballLimit = maxOf(36f, radius * 3f)
        val pocketLimit = maxOf(42f, radius * 3.5f)

        return old.map { previous ->
            val ballDistance =
                (previous.objectBall.center - current.objectBall.center).length()
            val pocketDistance = (previous.pocket - current.pocket).length()
            Triple(previous, ballDistance, pocketDistance)
        }.filter { (_, ballDistance, pocketDistance) ->
            ballDistance <= ballLimit && pocketDistance <= pocketLimit
        }.minByOrNull { (_, ballDistance, pocketDistance) ->
            ballDistance + pocketDistance * 0.7f
        }?.first
    }

    private fun blendPoints(old: List<Pt>, target: List<Pt>, a: Float): List<Pt> {
        if (target.isEmpty()) return emptyList()
        if (old.size != target.size) return target
        return target.indices.map { blendPoint(old[it], target[it], a) }
    }

    private fun blendPoint(a: Pt, b: Pt, t: Float) =
        Pt(lerp(a.x, b.x, t), lerp(a.y, b.y, t))

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun needsAnimation(a: Ball?, b: Ball?): Boolean {
        if (a == null || b == null) return a != b
        return (a.center - b.center).length() > 0.8f
    }

    private fun needsGuideAnimation(a: List<ShotGuide>, b: List<ShotGuide>): Boolean {
        if (a.size != b.size) return true
        return a.indices.any {
            (a[it].ghostBallCenter - b[it].ghostBallCenter).length() > 0.8f ||
                (a[it].objectBall.center - b[it].objectBall.center).length() > 0.8f
        }
    }

    private fun needsPointAnimation(a: List<Pt>, b: List<Pt>): Boolean {
        if (a.size != b.size) return true
        return a.indices.any { (a[it] - b[it]).length() > 0.8f }
    }

    private fun visibleBallColour(colour: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(colour, hsv)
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

    fun setShowAlternatives(show: Boolean) {
        showAlternatives = show
        postInvalidateOnAnimation()
    }

    fun setShowPockets(show: Boolean) {
        showPockets = show
        postInvalidateOnAnimation()
    }

    fun update(
        cue: Ball?,
        newGuides: List<ShotGuide>,
        ballCount: Int = 0,
        sourceWidth: Int = 0,
        sourceHeight: Int = 0,
        aimDirection: Pt? = null,
        predictions: List<PredictedBallPath> = emptyList()
    ) {
        targetCue = cue
        targetGuides = newGuides
        targetAimDirection = aimDirection
        targetPredictions = predictions
        detectedBallCount = ballCount
        if (sourceWidth > 0 && sourceHeight > 0) {
            frameWidth = sourceWidth
            frameHeight = sourceHeight
        }
        postInvalidateOnAnimation()
    }

    fun setPockets(newPockets: List<Pt>) {
        targetPockets = newPockets
        postInvalidateOnAnimation()
    }
}
