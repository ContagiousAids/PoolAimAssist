package com.example.poolaimassist

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

class OnnxBallDetector(context: Context) : AutoCloseable {
    private val size = 640
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val inputName: String

    private data class Box(
        val x1: Float, val y1: Float, val x2: Float, val y2: Float,
        val confidence: Float, val classId: Int
    )

    private data class WhiteScore(
        val score: Float,
        val brightNeutralFraction: Float
    )

    init {
        val model = File(context.cacheDir, "poolballs.onnx")
        context.assets.open("poolballs.onnx").use { input ->
            FileOutputStream(model).use { input.copyTo(it) }
        }
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(2)
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        session = env.createSession(model.absolutePath, options)
        options.close()
        inputName = session.inputNames.iterator().next()
    }

    fun detectBalls(bitmap: Bitmap, pockets: List<Pt>): List<Ball> {
        if (bitmap.width < 200 || bitmap.height < 200 || pockets.size != 6) return emptyList()

        val scale = min(size.toFloat() / bitmap.width, size.toFloat() / bitmap.height)
        val rw = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val rh = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val px = (size - rw) / 2
        val py = (size - rh) / 2

        val resized = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(resized)
            canvas.drawColor(Color.rgb(114, 114, 114))
            canvas.drawBitmap(bitmap, null, Rect(px, py, px + rw, py + rh), Paint(Paint.FILTER_BITMAP_FLAG))

            val pixels = IntArray(size * size)
            resized.getPixels(pixels, 0, size, 0, 0, size, size)
            val plane = size * size
            val input = FloatArray(plane * 3)
            for (i in pixels.indices) {
                input[i] = Color.red(pixels[i]) / 255f
                input[plane + i] = Color.green(pixels[i]) / 255f
                input[plane * 2 + i] = Color.blue(pixels[i]) / 255f
            }

            val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, size.toLong(), size.toLong()))
            try {
                session.run(mapOf(inputName to tensor)).use { result ->
                    val output = result[0] as OnnxTensor
                    val values = output.value as Array<Array<FloatArray>>
                    val ch = values[0]
                    // Four-class model: 0=Black, 1=Cue, 2=Solid, 3=Striped.
                    if (ch.size < 8) return emptyList()

                    // Pocket centres define the actual table boundary. The old
                    // 8% expansion admitted scoreboard icons and the ball rack.
                    val pLeft = pockets.minOf { it.x }
                    val pRight = pockets.maxOf { it.x }
                    val pTop = pockets.minOf { it.y }
                    val pBottom = pockets.maxOf { it.y }
                    val tableW = pRight - pLeft
                    val tableH = pBottom - pTop
                    if (tableW <= 0f || tableH <= 0f) return emptyList()

                    val expectedDiameter = (tableW / 31f + tableH / 15.5f) * 0.5f
                    val margin = expectedDiameter * 0.42f
                    val left = pLeft + margin
                    val right = pRight - margin
                    val top = pTop + margin
                    val bottom = pBottom - margin

                    val boxes = ArrayList<Box>()
                    for (i in ch[0].indices) {
                        var cls = -1
                        var conf = 0f
                        for (c in 4..7) {
                            if (ch[c][i] > conf) {
                                conf = ch[c][i]
                                cls = c - 4
                            }
                        }
                        if (conf < 0.20f || cls !in 0..3) continue

                        val cx = ch[0][i]
                        val cy = ch[1][i]
                        val bw = ch[2][i]
                        val bh = ch[3][i]
                        if (bw <= 0f || bh <= 0f) continue

                        val x1 = (cx - bw / 2f - px) / scale
                        val y1 = (cy - bh / 2f - py) / scale
                        val x2 = (cx + bw / 2f - px) / scale
                        val y2 = (cy + bh / 2f - py) / scale
                        val boxW = x2 - x1
                        val boxH = y2 - y1
                        val bx = (x1 + x2) * 0.5f
                        val by = (y1 + y2) * 0.5f

                        // Hard ROI: reject all detections outside the felt/table.
                        if (bx !in left..right || by !in top..bottom) continue
                        if (boxW !in (expectedDiameter * 0.52f)..(expectedDiameter * 1.65f)) continue
                        if (boxH !in (expectedDiameter * 0.52f)..(expectedDiameter * 1.65f)) continue
                        if (boxW / boxH.coerceAtLeast(1f) !in 0.68f..1.46f) continue

                        boxes.add(Box(
                            x1.coerceIn(0f, bitmap.width.toFloat()),
                            y1.coerceIn(0f, bitmap.height.toFloat()),
                            x2.coerceIn(0f, bitmap.width.toFloat()),
                            y2.coerceIn(0f, bitmap.height.toFloat()),
                            conf, cls
                        ))
                    }

                    // Class-aware NMS: suppress duplicate boxes for one ball.
                    val chosen = ArrayList<Box>()
                    for (b in boxes.sortedByDescending { it.confidence }) {
                        val duplicate = chosen.any { a ->
                            val iw = max(0f, min(a.x2, b.x2) - max(a.x1, b.x1))
                            val ih = max(0f, min(a.y2, b.y2) - max(a.y1, b.y1))
                            val inter = iw * ih
                            val aa = (a.x2 - a.x1) * (a.y2 - a.y1)
                            val ba = (b.x2 - b.x1) * (b.y2 - b.y1)
                            a.classId == b.classId && inter / (aa + ba - inter).coerceAtLeast(1f) > 0.42f
                        }
                        if (!duplicate) chosen.add(b)
                        if (chosen.size >= 16) break
                    }

                    val candidates = chosen.map { b ->
                        val x = ((b.x1 + b.x2) * 0.5f).toInt().coerceIn(0, bitmap.width - 1)
                        val y = ((b.y1 + b.y2) * 0.5f).toInt().coerceIn(0, bitmap.height - 1)
                        val white = scoreWhiteBall(bitmap, x, y, expectedDiameter * 0.34f)
                        Triple(
                            Ball(Pt(x.toFloat(), y.toFloat()), ((b.x2-b.x1)+(b.y2-b.y1))*0.25f, b.classId == 1, bitmap.getPixel(x,y)),
                            b.confidence,
                            white
                        )
                    }

                    // Recover a missed cue-class prediction only if one ball is
                    // strongly white/neutral across most of its centre patch.
                    val hasCueClass = candidates.any { it.first.isCueBall }
                    val whiteFallback = if (hasCueClass) null else candidates
                        .filter { it.third.brightNeutralFraction >= 0.68f && it.third.score >= 0.72f }
                        .maxByOrNull { it.third.score }

                    return candidates.map { candidate ->
                        candidate.first.copy(isCueBall = candidate.first.isCueBall || candidate === whiteFallback)
                    }
                }
            } finally {
                tensor.close()
            }
        } finally {
            resized.recycle()
        }
    }

    private fun scoreWhiteBall(bitmap: Bitmap, cx: Int, cy: Int, sampleRadius: Float): WhiteScore {
        val hsv = FloatArray(3)
        var samples = 0
        var brightNeutral = 0
        var scoreTotal = 0f
        val step = (sampleRadius * 0.55f).toInt().coerceAtLeast(2)
        val r2 = sampleRadius * sampleRadius
        for (dy in -step..step) {
            for (dx in -step..step) {
                if (dx * dx + dy * dy > r2) continue
                val x = (cx + dx).coerceIn(0, bitmap.width - 1)
                val y = (cy + dy).coerceIn(0, bitmap.height - 1)
                Color.colorToHSV(bitmap.getPixel(x, y), hsv)
                samples++
                if (hsv[2] > 0.66f && hsv[1] < 0.24f) brightNeutral++
                scoreTotal += (hsv[2] * (1f - hsv[1])).coerceIn(0f, 1f)
            }
        }
        if (samples == 0) return WhiteScore(0f, 0f)
        return WhiteScore(scoreTotal / samples, brightNeutral.toFloat() / samples)
    }

    override fun close() {
        session.close()
    }
}
