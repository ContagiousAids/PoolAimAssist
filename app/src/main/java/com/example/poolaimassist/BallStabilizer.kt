package com.example.poolaimassist

import android.os.SystemClock
import kotlin.math.sqrt

class BallStabilizer(
    private val holdMs: Long = 650L
) {
    private data class Track(
        var ball: Ball,
        var lastSeen: Long
    )

    private val tracks = mutableListOf<Track>()

    @Synchronized
    fun update(
        detections: List<Ball>,
        now: Long = SystemClock.uptimeMillis()
    ): List<Ball> {
        tracks.removeAll { now - it.lastSeen > holdMs }

        for (detected in detections) {
            val maxDistance = maxOf(36f, detected.radiusPx * 2.8f)

            val match = tracks
                .filter { it.ball.isCueBall == detected.isCueBall }
                .map { track ->
                    val dx = track.ball.center.x - detected.center.x
                    val dy = track.ball.center.y - detected.center.y
                    track to sqrt(dx * dx + dy * dy)
                }
                .filter { it.second <= maxDistance }
                .minByOrNull { it.second }
                ?.first

            if (match == null) {
                tracks.add(Track(detected, now))
            } else {
                val old = match.ball
                match.ball = detected.copy(
                    center = Pt(
                        old.center.x * 0.55f + detected.center.x * 0.45f,
                        old.center.y * 0.55f + detected.center.y * 0.45f
                    ),
                    radiusPx = old.radiusPx * 0.55f + detected.radiusPx * 0.45f
                )
                match.lastSeen = now
            }
        }

        return tracks.map { it.ball }
    }

    @Synchronized
    fun clear() {
        tracks.clear()
    }
}
