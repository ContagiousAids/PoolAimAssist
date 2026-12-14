package com.example.poolaimassist

import kotlin.math.abs
import kotlin.math.max

object BallMotionSimulator {
    private class State(val ball: Ball, var position: Pt, var velocity: Pt) {
        val trail = ArrayList<Pt>()
        var pocketed = false
    }

    fun simulate(cue: Ball, objectBalls: List<Ball>, pockets: List<Pt>, aim: Pt): List<PredictedBallPath> {
        if (pockets.size != 6 || aim.length() < 0.9f || objectBalls.isEmpty()) return emptyList()
        val left = pockets.minOf { it.x }
        val right = pockets.maxOf { it.x }
        val top = pockets.minOf { it.y }
        val bottom = pockets.maxOf { it.y }
        val radius = cue.radiusPx.coerceIn(5f, 40f)
        val states = (listOf(cue) + objectBalls).map { ball ->
            State(ball, ball.center, if (ball.isCueBall) aim.normalized() * (radius * 55f) else Pt(0f, 0f))
        }
        val dt = 0.014f
        val deceleration = radius * 13f
        val pocketRadius = radius * 1.65f

        for (step in 0 until 650) {
            var moving = false
            for (state in states) {
                if (state.pocketed) continue
                val speed = state.velocity.length()
                if (speed < radius * 0.55f) {
                    state.velocity = Pt(0f, 0f)
                    continue
                }
                moving = true
                state.position = state.position + state.velocity * dt
                val nextSpeed = max(0f, speed - deceleration * dt)
                state.velocity = state.velocity * (nextSpeed / speed)

                if (pockets.any { (it - state.position).length() < pocketRadius }) {
                    state.pocketed = true
                    state.velocity = Pt(0f, 0f)
                } else {
                    val minX = left + state.ball.radiusPx
                    val maxX = right - state.ball.radiusPx
                    val minY = top + state.ball.radiusPx
                    val maxY = bottom - state.ball.radiusPx
                    if (state.position.x < minX) {
                        state.position = Pt(minX, state.position.y)
                        state.velocity = Pt(abs(state.velocity.x) * 0.82f, state.velocity.y)
                    } else if (state.position.x > maxX) {
                        state.position = Pt(maxX, state.position.y)
                        state.velocity = Pt(-abs(state.velocity.x) * 0.82f, state.velocity.y)
                    }
                    if (state.position.y < minY) {
                        state.position = Pt(state.position.x, minY)
                        state.velocity = Pt(state.velocity.x, abs(state.velocity.y) * 0.82f)
                    } else if (state.position.y > maxY) {
                        state.position = Pt(state.position.x, maxY)
                        state.velocity = Pt(state.velocity.x, -abs(state.velocity.y) * 0.82f)
                    }
                }
                if (!state.pocketed && step % 4 == 0) state.trail.add(state.position)
            }

            // Equal-mass, near-elastic collision response with overlap correction.
            for (i in states.indices) {
                val a = states[i]
                if (a.pocketed) continue
                for (j in i + 1 until states.size) {
                    val b = states[j]
                    if (b.pocketed) continue
                    val delta = b.position - a.position
                    val distance = delta.length()
                    val minimum = a.ball.radiusPx + b.ball.radiusPx
                    if (distance <= 0.001f || distance >= minimum) continue
                    val normal = delta * (1f / distance)
                    val relative = a.velocity - b.velocity
                    val along = relative.x * normal.x + relative.y * normal.y
                    if (along > 0f) {
                        val impulse = normal * along
                        a.velocity = a.velocity - impulse
                        b.velocity = b.velocity + impulse
                    }
                    val correction = normal * ((minimum - distance) * 0.52f)
                    a.position = a.position - correction
                    b.position = b.position + correction
                }
            }
            if (!moving && step > 4) break
        }

        return states.map { state ->
            if (!state.pocketed && (state.trail.isEmpty() || (state.trail.last() - state.position).length() > 1f)) {
                state.trail.add(state.position)
            }
            PredictedBallPath(
                points = state.trail.toList(),
                finalCenter = state.position,
                pocketed = state.pocketed,
                color = state.ball.color,
                isCueBall = state.ball.isCueBall
            )
        }
    }
}
