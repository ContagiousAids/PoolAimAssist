package com.example.poolaimassist

import android.os.SystemClock
import kotlin.math.sqrt

/**
 * Stable multi-object tracker. Detections are matched globally by nearest
 * distance rather than in detector output order. A track can only be assigned
 * once per frame, preventing balls from swapping identities or duplicating
 * when the detector changes its result order.
 */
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

        data class Match(val detection: Int, val track: Int, val distance: Float)

        val possible = ArrayList<Match>()
        detections.forEachIndexed { di, detected ->
            val maxDistance = maxOf(42f, detected.radiusPx * 3.2f)
            tracks.forEachIndexed trackLoop@{ ti, track ->
                if (track.ball.isCueBall != detected.isCueBall) return@trackLoop
                val dx = track.ball.center.x - detected.center.x
                val dy = track.ball.center.y - detected.center.y
                val distance = sqrt(dx * dx + dy * dy)
                if (distance <= maxDistance) possible.add(Match(di, ti, distance))
            }
        }

        val usedDetections = HashSet<Int>()
        val usedTracks = HashSet<Int>()

        possible.sortedBy { it.distance }.forEach { match ->
            if (match.detection in usedDetections || match.track in usedTracks) return@forEach
            usedDetections.add(match.detection)
            usedTracks.add(match.track)

            val detected = detections[match.detection]
            val track = tracks[match.track]
            val old = track.ball
            track.ball = detected.copy(
                center = Pt(
                    old.center.x * 0.42f + detected.center.x * 0.58f,
                    old.center.y * 0.42f + detected.center.y * 0.58f
                ),
                radiusPx = old.radiusPx * 0.60f + detected.radiusPx * 0.40f
            )
            track.lastSeen = now
        }

        detections.forEachIndexed { index, detected ->
            if (index !in usedDetections) tracks.add(Track(detected, now))
        }

        return tracks.map { it.ball }
    }

    @Synchronized
    fun clear() {
        tracks.clear()
    }
}
