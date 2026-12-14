package com.example.poolaimassist

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

object CueAimDetector {
    fun detect(bitmap: Bitmap, cue: Ball, balls: List<Ball>): Pt? {
        val radius = cue.radiusPx.coerceIn(5f, 40f)
        val hsv = FloatArray(3)
        var bestScore = 0f
        var bestBackX = 0f
        var bestBackY = 0f
        val step = max(2f, radius * 0.28f)
        val maxDistance = radius * 32f

        // 2-degree angular steps keep this light enough for continuous screen capture.
        for (degree in 0 until 360 step 2) {
            val angle = degree * PI.toFloat() / 180f
            val ux = cos(angle)
            val uy = sin(angle)
            var score = 0f
            var hits = 0
            var samples = 0
            var gap = 0
            var longestGap = 0
            var distance = radius * 1.45f

            while (distance <= maxDistance) {
                val cx = cue.center.x + ux * distance
                val cy = cue.center.y + uy * distance
                var local = 0f
                var valid = 0
                for (side in -2..2) {
                    val x = (cx - uy * side * radius * 0.13f).toInt()
                    val y = (cy + ux * side * radius * 0.13f).toInt()
                    if (x < 1 || y < 1 || x >= bitmap.width - 1 || y >= bitmap.height - 1) continue
                    val point = Pt(x.toFloat(), y.toFloat())
                    if (balls.any { !it.isCueBall && (point - it.center).length() < it.radiusPx * 1.15f }) continue
                    Color.colorToHSV(bitmap.getPixel(x, y), hsv)
                    valid++
                    val felt = hsv[0] in 165f..245f && hsv[1] > 0.18f
                    if (!felt && hsv[2] > 0.16f) {
                        local += when {
                            hsv[0] in 8f..58f && hsv[1] > 0.16f -> 1.0f
                            hsv[0] in 60f..160f && hsv[1] > 0.16f -> 0.78f
                            hsv[1] < 0.22f && hsv[2] > 0.48f -> 0.48f
                            else -> 0.12f
                        }
                    }
                }
                if (valid > 0) {
                    samples++
                    if (local >= 0.85f) {
                        score += local / 5f
                        hits++
                        gap = 0
                    } else {
                        gap++
                        longestGap = max(longestGap, gap)
                    }
                }
                distance += step
            }
            if (samples < 12 || hits < 9) continue
            val coverage = hits.toFloat() / samples.toFloat()
            val candidate = score * coverage - longestGap * 0.045f
            if (candidate > bestScore) {
                bestScore = candidate
                bestBackX = ux
                bestBackY = uy
            }
        }
        // Refuse weak table-texture matches instead of inventing a cue direction.
        if (bestScore < 1.05f) return null
        return Pt(-bestBackX, -bestBackY).normalized()
    }
}
