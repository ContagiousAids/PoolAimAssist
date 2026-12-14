package com.example.poolaimassist

data class Pt(val x: Float, val y: Float) {
    operator fun minus(o: Pt) = Pt(x - o.x, y - o.y)
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    operator fun times(s: Float) = Pt(x * s, y * s)
    fun length(): Float = kotlin.math.sqrt(x * x + y * y)
    fun normalized(): Pt {
        val l = length()
        return if (l < 0.0001f) Pt(0f, 0f) else Pt(x / l, y / l)
    }
}

data class Ball(
    val center: Pt,
    val radiusPx: Float,
    val isCueBall: Boolean,
    val color: Int = -1
)

data class ShotGuide(
    val objectBall: Ball,
    val pocket: Pt,
    val ghostBallCenter: Pt,
    val cutAngleDeg: Float
)


/** Estimated path and resting position for one ball after the current aim. */
data class PredictedBallPath(
    val points: List<Pt>,
    val finalCenter: Pt,
    val pocketed: Boolean,
    val color: Int,
    val isCueBall: Boolean
)
