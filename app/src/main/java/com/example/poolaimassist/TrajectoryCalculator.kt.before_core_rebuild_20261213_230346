package com.example.poolaimassist

import kotlin.math.acos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.sqrt

object TrajectoryCalculator {
    private const val MAX_CUT_ANGLE_DEG = 82f
    private const val SAFETY_MARGIN = 2f

    fun computeShotGuides(
        cueBall: Ball,
        objectBalls: List<Ball>,
        pockets: List<Pt>
    ): List<ShotGuide> {
        if (pockets.size != 6 || objectBalls.isEmpty()) return emptyList()

        val left = pockets.minOf { it.x }
        val right = pockets.maxOf { it.x }
        val top = pockets.minOf { it.y }
        val bottom = pockets.maxOf { it.y }

        val tableDiagonal = sqrt(
            (right - left) * (right - left) +
            (bottom - top) * (bottom - top)
        ).coerceAtLeast(1f)

        val guides = mutableListOf<Pair<Float, ShotGuide>>()

        for (obj in objectBalls) {
            for (pocket in pockets) {
                val travel = pocket - obj.center
                val travelLength = travel.length()
                if (travelLength < 1f) continue

                val direction = travel.normalized()
                val contactDistance = cueBall.radiusPx + obj.radiusPx
                val ghost = obj.center - direction * contactDistance
                val cueVector = ghost - cueBall.center
                val cueDistance = cueVector.length()
                if (cueDistance < 1f) continue

                val cueDirection = cueVector.normalized()
                val angle = angleBetweenDeg(cueDirection, direction)
                if (angle > MAX_CUT_ANGLE_DEG) continue

                val cueBlockers = objectBalls.filter { it != obj }
                if (!clearPath(cueBall.center, ghost, cueBlockers, cueBall.radiusPx)) {
                    continue
                }

                val objectBlockers = objectBalls.filter { it != obj } + cueBall
                if (!clearPath(obj.center, pocket, objectBlockers, obj.radiusPx)) {
                    continue
                }

                val score = angle +
                    (cueDistance / tableDiagonal) * 10f +
                    (travelLength / tableDiagonal) * 3f

                guides.add(score to ShotGuide(obj, pocket, ghost, angle))
            }
        }

        return guides.sortedBy { it.first }.map { it.second }
    }

    private fun clearPath(
        start: Pt,
        end: Pt,
        blockers: List<Ball>,
        movingRadius: Float
    ): Boolean {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared < 1f) return true

        for (ball in blockers) {
            val bx = ball.center.x - start.x
            val by = ball.center.y - start.y
            val t = ((bx * dx + by * dy) / lengthSquared).coerceIn(0f, 1f)
            if (t < 0.045f || t > 0.965f) continue

            val ox = ball.center.x - (start.x + dx * t)
            val oy = ball.center.y - (start.y + dy * t)
            val clearance = movingRadius + ball.radiusPx + SAFETY_MARGIN

            if (ox * ox + oy * oy < clearance * clearance) return false
        }
        return true
    }

    private fun angleBetweenDeg(a: Pt, b: Pt): Float {
        val dot = (a.x * b.x + a.y * b.y).toDouble()
        return (acos(dot.coerceIn(-1.0, 1.0)) * 180.0 / PI).toFloat()
    }
}
