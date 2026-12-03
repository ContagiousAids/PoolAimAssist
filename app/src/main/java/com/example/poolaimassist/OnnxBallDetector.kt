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
        val scale = min(size.toFloat() / bitmap.width, size.toFloat() / bitmap.height)
        val rw = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val rh = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val px = (size - rw) / 2
        val py = (size - rh) / 2

        val resized = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(resized)
            canvas.drawColor(Color.rgb(114, 114, 114))
            canvas.drawBitmap(
                bitmap, null, Rect(px, py, px + rw, py + rh),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )

            val pixels = IntArray(size * size)
            resized.getPixels(pixels, 0, size, 0, 0, size, size)
            val plane = size * size
            val input = FloatArray(plane * 3)
            for (i in pixels.indices) {
                input[i] = Color.red(pixels[i]) / 255f
                input[plane + i] = Color.green(pixels[i]) / 255f
                input[plane * 2 + i] = Color.blue(pixels[i]) / 255f
            }

            val tensor = OnnxTensor.createTensor(
                env, FloatBuffer.wrap(input),
                longArrayOf(1, 3, size.toLong(), size.toLong())
            )
            try {
                session.run(mapOf(inputName to tensor)).use { result ->
                    val output = result[0] as OnnxTensor
                    val values = output.value as Array<Array<FloatArray>>
                    val ch = values[0]
                    // Actual exp02 model: Black, Cue, Solid, Striped.
                    // Four classes + four box coordinates = eight channels.
                    if (ch.size < 8) return emptyList()

                    val left: Float
                    val right: Float
                    val top: Float
                    val bottom: Float

                    if (pockets.size == 6) {
                        left = pockets.minOf { it.x }
                        right = pockets.maxOf { it.x }
                        top = pockets.minOf { it.y }
                        bottom = pockets.maxOf { it.y }
                    } else {
                        left = bitmap.width * 0.12f
                        right = bitmap.width * 0.88f
                        top = bitmap.height * 0.10f
                        bottom = bitmap.height * 0.99f
                    }

                    val mx = (right - left) * 0.08f
                    val my = (bottom - top) * 0.08f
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
                        // Class 2 is SOLID, not a rail dot.
                        if (conf < 0.12f || cls < 0) continue

                        val cx = ch[0][i]
                        val cy = ch[1][i]
                        val w = ch[2][i]
                        val h = ch[3][i]
                        if (w <= 0f || h <= 0f) continue

                        val x1 = ((cx - w / 2f - px) / scale)
                            .coerceIn(0f, bitmap.width.toFloat())
                        val y1 = ((cy - h / 2f - py) / scale)
                            .coerceIn(0f, bitmap.height.toFloat())
                        val x2 = ((cx + w / 2f - px) / scale)
                            .coerceIn(0f, bitmap.width.toFloat())
                        val y2 = ((cy + h / 2f - py) / scale)
                            .coerceIn(0f, bitmap.height.toFloat())

                        val bx = (x1 + x2) / 2f
                        val by = (y1 + y2) / 2f
                        if (bx < left - mx || bx > right + mx ||
                            by < top - my || by > bottom + my) continue
                        if (x2 - x1 < 5f || y2 - y1 < 5f) continue

                        boxes.add(Box(x1, y1, x2, y2, conf, cls))
                    }

                    val chosen = ArrayList<Box>()
                    for (b in boxes.sortedByDescending { it.confidence }) {
                        val duplicate = chosen.any { a ->
                            val ix = max(0f, min(a.x2,b.x2) - max(a.x1,b.x1))
                            val iy = max(0f, min(a.y2,b.y2) - max(a.y1,b.y1))
                            val inter = ix * iy
                            val aa = (a.x2-a.x1)*(a.y2-a.y1)
                            val ba = (b.x2-b.x1)*(b.y2-b.y1)
                            inter / (aa + ba - inter).coerceAtLeast(1f) > 0.45f
                        }
                        if (!duplicate) chosen.add(b)
                        if (chosen.size >= 16) break
                    }

                    return chosen.map { b ->
                        val x = ((b.x1+b.x2)/2f).toInt()
                            .coerceIn(0, bitmap.width-1)
                        val y = ((b.y1+b.y2)/2f).toInt()
                            .coerceIn(0, bitmap.height-1)
                        Ball(
                            Pt(x.toFloat(), y.toFloat()),
                            ((b.x2-b.x1)+(b.y2-b.y1))/4f,
                            b.classId == 1,
                            bitmap.getPixel(x,y)
                        )
                    }
                }
            } finally {
                tensor.close()
            }
        } finally {
            resized.recycle()
        }
    }

    override fun close() {
        session.close()
    }
}
