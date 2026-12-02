package com.example.poolaimassist

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class BallDetector(
    private val gridStep: Int = 3,
    private val colorThreshold: Double = 48.0
) {
    fun detectBalls(bitmap: Bitmap, pockets: List<Pt>): List<Ball> {
        if (pockets.size != 6) return emptyList()

        val width = bitmap.width
        val height = bitmap.height

        val left = pockets.minOf { it.x }.toInt().coerceIn(0, width - 1)
        val right = pockets.maxOf { it.x }.toInt().coerceIn(left + 1, width)
        val top = pockets.minOf { it.y }.toInt().coerceIn(0, height - 1)
        val bottom = pockets.maxOf { it.y }.toInt().coerceIn(top + 1, height)

        val cols = ((right - left) / gridStep) + 1
        val rows = ((bottom - top) / gridStep) + 1
        if (cols < 10 || rows < 10) return emptyList()

        val grid = IntArray(cols * rows)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val x = (left + c * gridStep).coerceAtMost(width - 1)
                val y = (top + r * gridStep).coerceAtMost(height - 1)
                grid[r * cols + c] = bitmap.getPixel(x, y)
            }
        }

        // Estimate felt colour from the central table area, not the phone screen.
        val feltSamples = ArrayList<Int>()
        for (r in rows / 5 until rows * 4 / 5) {
            for (c in cols / 5 until cols * 4 / 5) {
                feltSamples.add(grid[r * cols + c])
            }
        }

        val felt = dominantColor(feltSamples)
        val expectedDiameter = (right - left) / 16f
        val minDiameter = expectedDiameter * 0.45f
        val maxDiameter = expectedDiameter * 1.8f

        val foreground = BooleanArray(grid.size)
        for (i in grid.indices) {
            foreground[i] = colorDistance(grid[i], felt) > colorThreshold
        }

        val visited = BooleanArray(grid.size)
        val results = ArrayList<Ball>()

        for (start in grid.indices) {
            if (!foreground[start] || visited[start]) continue

            val queue = ArrayDeque<Int>()
            queue.addLast(start)
            visited[start] = true

            var minC = cols
            var maxC = 0
            var minR = rows
            var maxR = 0
            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var count = 0

            while (queue.isNotEmpty()) {
                val index = queue.removeLast()
                val r = index / cols
                val c = index % cols
                val color = grid[index]

                minC = min(minC, c)
                maxC = max(maxC, c)
                minR = min(minR, r)
                maxR = max(maxR, r)

                sumR += Color.red(color)
                sumG += Color.green(color)
                sumB += Color.blue(color)
                count++

                // Eight-connected flood fill, without wrapping across rows.
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nc = c + dx
                        val nr = r + dy
                        if (nc !in 0 until cols || nr !in 0 until rows) continue

                        val next = nr * cols + nc
                        if (!visited[next] && foreground[next]) {
                            visited[next] = true
                            queue.addLast(next)
                        }
                    }
                }
            }

            val blobW = (maxC - minC + 1) * gridStep.toFloat()
            val blobH = (maxR - minR + 1) * gridStep.toFloat()
            val diameter = max(blobW, blobH)
            val aspect = blobW / max(1f, blobH)

            // Reject rails, UI remnants, long marks and tiny noise.
            val roundEnough = aspect in 0.58f..1.72f
            val correctSize = diameter in minDiameter..maxDiameter
            val enoughPixels = count >= 5

            if (roundEnough && correctSize && enoughPixels) {
                val r = (sumR / count).toInt()
                val g = (sumG / count).toInt()
                val b = (sumB / count).toInt()

                val centerX = left + (minC + maxC) / 2f * gridStep
                val centerY = top + (minR + maxR) / 2f * gridStep
                val isCue = r > 185 && g > 185 && b > 185

                results.add(
                    Ball(
                        Pt(centerX, centerY),
                        diameter / 2f,
                        isCue,
                        Color.rgb(r, g, b)
                    )
                )
            }
        }

        // Avoid reporting multiple detections at almost the same position.
        return results.sortedBy { it.center.y }.distinctBy { ball ->
            results.indexOfFirst {
                abs(it.center.x - ball.center.x) < expectedDiameter * 0.45f &&
                abs(it.center.y - ball.center.y) < expectedDiameter * 0.45f
            }
        }
    }

    private fun colorDistance(a: Int, b: Int): Double {
        val dr = Color.red(a) - Color.red(b)
        val dg = Color.green(a) - Color.green(b)
        val db = Color.blue(a) - Color.blue(b)
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun dominantColor(samples: List<Int>): Int {
        val buckets = HashMap<Int, Int>()
        for (color in samples) {
            val r = Color.red(color) / 16 * 16
            val g = Color.green(color) / 16 * 16
            val b = Color.blue(color) / 16 * 16
            val key = Color.rgb(r, g, b)
            buckets[key] = (buckets[key] ?: 0) + 1
        }
        return buckets.maxByOrNull { it.value }?.key ?: Color.rgb(30, 120, 70)
    }
}
