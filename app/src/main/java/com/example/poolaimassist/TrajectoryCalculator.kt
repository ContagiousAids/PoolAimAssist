package com.example.poolaimassist

import kotlin.math.acos
import kotlin.math.PI
import kotlin.math.sqrt

/**
 * Ghost-ball shot planner.
 *
 * Clear lanes rank first, but obstructed lanes are penalised rather than
 * discarded. That way the guide overlay still has a useful aiming candidate
 * when every direct route is partly blocked by another ball.
 */
object TrajectoryCalculator {
    private const val MAX_CUT_ANGLE_DEG = 155f
    private const val SAFETY_MARGIN = 2f
    private const val BLOCKED_PATH_PENALTY = 78f
    private const val MAX_GUIDES = 18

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

        val candidates = ArrayList<Pair<Float, ShotGuide>>()

        for (obj in objectBalls) {
            if (obj.center.x < left - obj.radiusPx * 2f ||
                obj.center.x > right + obj.radiusPx * 2f ||
                obj.center.y < top - obj.radiusPx * 2f ||
                obj.center.y > bottom + obj.radiusPx * 2f
            ) continue

            for (pocket in pockets) {
                val objectToPocket = pocket - obj.center
                val objectDistance = objectToPocket.length()
                if (objectDistance < 1f) continue

                val objectDirection = objectToPocket.normalized()
                val contactDistance = cueBall.radiusPx + obj.radiusPx
                val ghost = obj.center - objectDirection * contactDistance
                val cueToGhost = ghost - cueBall.center
                val cueDistance = cueToGhost.length()
                if (cueDistance < 1f) continue

                val cutAngle = angleBetweenDeg(cueToGhost.normalized(), objectDirection)
                if (cutAngle > MAX_CUT_ANGLE_DEG) continue

                val otherObjects = objectBalls.filter { it != obj }
                val cueBlockers = countBlocked(
                    cueBall.center, ghost, otherObjects, cueBall.radiusPx
                )
                val objectBlockers = countBlocked(
                    obj.center, pocket, otherObjects + cueBall, obj.radiusPx
                )

                val score =
                    cutAngle * 1.25f +
                    (cueDistance / tableDiagonal) * 10f +
                    (objectDistance / tableDiagonal) * 3f +
                    (cueBlockers + objectBlockers) * BLOCKED_PATH_PENALTY

                candidates.add(score to ShotGuide(obj, pocket, ghost, cutAngle))
            }
        }

        return candidates
            .sortedBy { it.first }
            .distinctBy { candidate ->
                val guide = candidate.second
                "${(guide.objectBall.center.x / 12f).toInt()}:" +
                    "${(guide.objectBall.center.y / 12f).toInt()}:" +
                    "${(guide.pocket.x / 12f).toInt()}:" +
                    "${(guide.pocket.y / 12f).toInt()}"
            }
            .take(MAX_GUIDES)
            .map { it.second }
    }

    private fun countBlocked(
        start: Pt,
        end: Pt,
        blockers: List<Ball>,
        movingRadius: Float
    ): Int {
        val dx = end.x - start.x
        val dy = end.y - start.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared < 1f) return 0

        var count = 0
        for (ball in blockers) {
            val bx = ball.center.x - start.x
            val by = ball.center.y - start.y
            val t = ((bx * dx + by * dy) / lengthSquared).coerceIn(0f, 1f)
            if (t < 0.045f || t > 0.965f) continue

            val ox = ball.center.x - (start.x + dx * t)
            val oy = ball.center.y - (start.y + dy * t)
            val clearance = movingRadius + ball.radiusPx + SAFETY_MARGIN
            if (ox * ox + oy * oy < clearance * clearance) count++
        }
        return count
    }

    private fun angleBetweenDeg(a: Pt, b: Pt): Float {
        val dot = (a.x * b.x + a.y * b.y).toDouble()
        return (acos(dot.coerceIn(-1.0, 1.0)) * 180.0 / PI).toFloat()
    }
}
