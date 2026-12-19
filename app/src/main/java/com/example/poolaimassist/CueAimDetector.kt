package com.example.poolaimassist

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max

/**
 * Cue-stick axis detector using a narrow line/edge vote instead of the old
 * broad HSV-colour scan. Patterned cue skins and felt graphics were producing
 * false directions. Returns the direction from the cue ball into the shot.
 */
object CueAimDetector {
    fun detect(bitmap: Bitmap, cue: Ball, balls: List<Ball>): Pt? {
        val radius = cue.radiusPx.coerceIn(5f, 42f)
        val hsv = FloatArray(3)
        val minD = radius * 1.25f
        val maxD = radius * 28f
        val step = max(2f, radius * 0.22f)
        val halfWidth = max(2f, radius * 0.22f)
        var bestScore = 0f
        var bestX = 0f
        var bestY = 0f

        // Candidate axis points from the cue ball towards the cue butt.
        for (degree in 0 until 360) {
            val a = Math.toRadians(degree.toDouble())
            val ux = kotlin.math.cos(a).toFloat()
            val uy = kotlin.math.sin(a).toFloat()
            val nx = -uy
            val ny = ux
            var score = 0f
            var hits = 0
            var samples = 0
            var gap = 0
            var longestGap = 0
            var run = 0
            var longestRun = 0
            var d = minD

            while (d <= maxD) {
                val cx = cue.center.x + ux * d
                val cy = cue.center.y + uy * d
                var shaftVotes = 0
                var edgeVotes = 0
                var valid = 0

                for (side in -3..3) {
                    val x = (cx + nx * side * halfWidth / 3f).toInt()
                    val y = (cy + ny * side * halfWidth / 3f).toInt()
                    if (x !in 2 until bitmap.width - 2 || y !in 2 until bitmap.height - 2) continue
                    val point = Pt(x.toFloat(), y.toFloat())
                    if (balls.any { !it.isCueBall && (point - it.center).length() < it.radiusPx * 1.12f }) continue
                    Color.colorToHSV(bitmap.getPixel(x, y), hsv)
                    valid++
                    val felt = hsv[0] in 165f..245f && hsv[1] > 0.16f
                    if (!felt && hsv[2] > 0.16f &&
                        (hsv[0] in 5f..65f || hsv[0] in 65f..165f || hsv[1] < 0.25f || hsv[2] > 0.78f)) {
                        shaftVotes++
                    }
                    if (abs(side) == 2 || abs(side) == 3) {
                        val inX = (x - nx * halfWidth * 0.55f).toInt().coerceIn(0, bitmap.width - 1)
                        val inY = (y - ny * halfWidth * 0.55f).toInt().coerceIn(0, bitmap.height - 1)
                        val outX = (x + nx * halfWidth * 0.55f).toInt().coerceIn(0, bitmap.width - 1)
                        val outY = (y + ny * halfWidth * 0.55f).toInt().coerceIn(0, bitmap.height - 1)
                        if (abs(luma(bitmap.getPixel(inX, inY)) - luma(bitmap.getPixel(outX, outY))) > 24f) edgeVotes++
                    }
                }

                samples++
                val hit = valid >= 4 && (shaftVotes >= 2 || edgeVotes >= 1)
                if (hit) {
                    hits++
                    run++
                    gap = 0
                    score += (shaftVotes / 7f) * 0.65f + (edgeVotes / 4f) * 0.35f + 0.25f
                    longestRun = max(longestRun, run)
                } else {
                    run = 0
                    gap++
                    longestGap = max(longestGap, gap)
                }
                d += step
            }

            val coverage = if (samples == 0) 0f else hits.toFloat() / samples
            if (longestRun * step < radius * 5.5f || coverage < 0.22f) continue
            val candidate = score * coverage - longestGap * 0.035f
            if (candidate > bestScore) {
                bestScore = candidate
                bestX = ux
                bestY = uy
            }
        }

        if (bestScore < 1.35f) return null
        return Pt(-bestX, -bestY).normalized()
    }

    private fun luma(c: Int): Float = Color.red(c) * 0.299f + Color.green(c) * 0.587f + Color.blue(c) * 0.114f
}
