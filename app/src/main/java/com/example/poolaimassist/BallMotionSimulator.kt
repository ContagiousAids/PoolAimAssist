package com.example.poolaimassist

import kotlin.math.max

/**
 * Conservative centre-ball predictor based on the actual detected cue direction.
 * It predicts the first ball reached by the ray, its centre-line departure,
 * the cue ball's tangent deflection, and cushion reflections.
 */
object BallMotionSimulator {
    private data class RayResult(val points: List<Pt>, val end: Pt, val pocketed: Boolean)

    fun simulate(cue: Ball, objectBalls: List<Ball>, pockets: List<Pt>, aim: Pt): List<PredictedBallPath> {
        if (pockets.size != 6 || aim.length() < 0.9f) return emptyList()
        val left = pockets.minOf { it.x }
        val right = pockets.maxOf { it.x }
        val top = pockets.minOf { it.y }
        val bottom = pockets.maxOf { it.y }
        val direction = aim.normalized()
        val hit = firstBallHit(cue, objectBalls, direction)
        if (hit == null) {
            val path = trace(cue.center, direction, cue.radiusPx, left, right, top, bottom, pockets)
            return listOf(path.asPrediction(cue))
        }

        val (target, distance) = hit
        val contact = cue.center + direction * distance
        val normal = (target.center - contact).normalized()
        if (normal.length() < 0.9f) return emptyList()

        val normalSpeed = direction.x * normal.x + direction.y * normal.y
        val tangent = Pt(
            direction.x - normal.x * normalSpeed,
            direction.y - normal.y * normalSpeed
        ).normalized()

        val objectPath = trace(target.center, normal, target.radiusPx, left, right, top, bottom, pockets)
        val cuePath = if (tangent.length() > 0.12f) {
            trace(contact, tangent, cue.radiusPx, left, right, top, bottom, pockets)
        } else RayResult(listOf(contact), contact, false)

        return listOf(cuePath.asPrediction(cue), objectPath.asPrediction(target))
    }

    private fun firstBallHit(cue: Ball, balls: List<Ball>, d: Pt): Pair<Ball, Float>? {
        var best = Float.POSITIVE_INFINITY
        var selected: Ball? = null
        for (ball in balls) {
            val rel = ball.center - cue.center
            val along = rel.x * d.x + rel.y * d.y
            if (along <= 0f) continue
            val perp2 = rel.x * rel.x + rel.y * rel.y - along * along
            val combined = cue.radiusPx + ball.radiusPx
            if (perp2 > combined * combined) continue
            val distance = along - kotlin.math.sqrt(max(0f, combined * combined - perp2))
            if (distance > 0f && distance < best) {
                best = distance
                selected = ball
            }
        }
        return selected?.let { it to best }
    }

    private fun trace(
        start: Pt, input: Pt, radius: Float,
        left: Float, right: Float, top: Float, bottom: Float, pockets: List<Pt>
    ): RayResult {
        var pos = start
        var dir = input.normalized()
        val points = mutableListOf(start)
        val inset = radius.coerceAtLeast(1f)
        repeat(5) {
            if (dir.length() < 0.9f) return@repeat
            val minX = left + inset
            val maxX = right - inset
            val minY = top + inset
            val maxY = bottom - inset
            var distance = Float.POSITIVE_INFINITY
            var reflectX = false
            if (dir.x > 0.0001f) {
                val d = (maxX - pos.x) / dir.x
                if (d > 1f && d < distance) { distance = d; reflectX = true }
            } else if (dir.x < -0.0001f) {
                val d = (minX - pos.x) / dir.x
                if (d > 1f && d < distance) { distance = d; reflectX = true }
            }
            if (dir.y > 0.0001f) {
                val d = (maxY - pos.y) / dir.y
                if (d > 1f && d < distance) { distance = d; reflectX = false }
            } else if (dir.y < -0.0001f) {
                val d = (minY - pos.y) / dir.y
                if (d > 1f && d < distance) { distance = d; reflectX = false }
            }
            if (!distance.isFinite()) return RayResult(points, pos, false)
            val end = pos + dir * distance
            if (pockets.any { (it - end).length() <= radius * 2.3f }) {
                points.add(end)
                return RayResult(points, end, true)
            }
            points.add(end)
            pos = end
            dir = if (reflectX) Pt(-dir.x, dir.y) else Pt(dir.x, -dir.y)
        }
        return RayResult(points, pos, false)
    }

    private fun RayResult.asPrediction(ball: Ball) = PredictedBallPath(
        points = points,
        finalCenter = end,
        pocketed = pocketed,
        color = ball.color,
        isCueBall = ball.isCueBall
    )
}
