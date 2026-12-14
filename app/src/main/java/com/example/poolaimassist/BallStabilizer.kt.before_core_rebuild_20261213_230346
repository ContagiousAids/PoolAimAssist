package com.example.poolaimassist

import android.os.SystemClock
import kotlin.math.sqrt

class BallStabilizer(
    private val holdMs: Long = 500L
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

        // Each existing track can match only ONE detection per frame.
        val matched = HashSet<Int>()

        for (detected in detections) {
            val maxDistance = maxOf(36f, detected.radiusPx * 2.8f)

            val matchIndex = tracks.indices
                .filter { index ->
                    index !in matched &&
                    tracks[index].ball.isCueBall == detected.isCueBall
                }
                .map { index ->
                    val old = tracks[index].ball
                    val dx = old.center.x - detected.center.x
                    val dy = old.center.y - detected.center.y
                    index to sqrt(dx * dx + dy * dy)
                }
                .filter { it.second <= maxDistance }
                .minByOrNull { it.second }
                ?.first

            if (matchIndex == null) {
                tracks.add(Track(detected, now))
                matched.add(tracks.lastIndex)
            } else {
                matched.add(matchIndex)

                val track = tracks[matchIndex]
                val old = track.ball

                track.ball = detected.copy(
                    center = Pt(
                        old.center.x * 0.55f + detected.center.x * 0.45f,
                        old.center.y * 0.55f + detected.center.y * 0.45f
                    ),
                    radiusPx =
                        old.radiusPx * 0.55f + detected.radiusPx * 0.45f
                )
                track.lastSeen = now
            }
        }

        return tracks.map { it.ball }
    }

    @Synchronized
    fun clear() {
        tracks.clear()
    }
}
