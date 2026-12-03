from pathlib import Path

ROOT = Path.home() / "PoolAimAssist"
BASE = ROOT / "app/src/main/java/com/example/poolaimassist"
if not BASE.exists():
    raise SystemExit(f"Can't find {BASE}. Clone/open ~/PoolAimAssist first.")

# Manual calibration records taps in physical display coordinates, then normalizes
# against the same real display dimensions used by MediaProjection.
(BASE / "CalibrationOverlay.kt").write_text(r'''package com.example.poolaimassist

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.DisplayMetrics
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

class CalibrationOverlay(
    context: Context,
    private val onComplete: (List<Pt>) -> Unit
) : View(context) {
    private val labels = listOf(
        "1/6: Tap TOP-LEFT pocket", "2/6: Tap TOP-MIDDLE pocket",
        "3/6: Tap TOP-RIGHT pocket", "4/6: Tap BOTTOM-RIGHT pocket",
        "5/6: Tap BOTTOM-MIDDLE pocket", "6/6: Tap BOTTOM-LEFT pocket"
    )
    private val tapped = mutableListOf<Pt>()
    private val metrics = DisplayMetrics().also {
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(it)
    }
    private val dimPaint = Paint().apply { color = Color.argb(90, 0, 0, 0) }
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN; style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 38f
    }
    private val textBgPaint = Paint().apply { color = Color.argb(230, 0, 0, 0) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        tapped.forEach { p ->
            val x = p.x * metrics.widthPixels - loc[0]
            val y = p.y * metrics.heightPixels - loc[1]
            canvas.drawCircle(x, y, 17f, markerPaint)
        }
        val label = if (tapped.size < labels.size) labels[tapped.size] else "Saved"
        canvas.drawRect(12f, 12f, width.coerceAtMost(850).toFloat(), 86f, textBgPaint)
        canvas.drawText(label, 28f, 62f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN && tapped.size < labels.size) {
            val nx = (event.rawX / metrics.widthPixels.toFloat()).coerceIn(0f, 1f)
            val ny = (event.rawY / metrics.heightPixels.toFloat()).coerceIn(0f, 1f)
            tapped.add(Pt(nx, ny))
            invalidate()
            if (tapped.size == labels.size) postDelayed({ onComplete(tapped.toList()) }, 250)
        }
        return true
    }
}
''', encoding="utf-8")

# Invalidate old v2 coordinates because they were saved in the wrong coordinate space.
store = BASE / "CalibrationStore.kt"
store_text = store.read_text(encoding="utf-8")
store_text = store_text.replace('private const val PREFS = "pool_aim_assist_calibration_v2"', 'private const val PREFS = "pool_aim_assist_calibration_v3"')
store_text = store_text.replace('private const val KEY_POCKETS = "normalized_pockets"', 'private const val KEY_POCKETS = "screen_normalized_pockets"')
store.write_text(store_text, encoding="utf-8")

# Estimate the table rectangle from the blue/teal felt every frame. The six pocket
# centres are extrapolated just outside the detected felt rectangle.
(BASE / "AutoPocketDetector.kt").write_text(r'''package com.example.poolaimassist

import android.graphics.Bitmap
import android.graphics.Color

object AutoPocketDetector {
    fun detect(bitmap: Bitmap): List<Pt> {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 200 || h < 200) return emptyList()
        val rowCounts = IntArray(h)
        val colCounts = IntArray(w)
        val hsv = FloatArray(3)
        val step = (minOf(w, h) / 360).coerceAtLeast(2)
        val xStart = (w * 0.12f).toInt()
        val xEnd = (w * 0.88f).toInt()
        val yStart = (h * 0.20f).toInt()
        val yEnd = (h * 0.99f).toInt()

        var y = yStart
        while (y < yEnd) {
            var x = xStart
            while (x < xEnd) {
                Color.colorToHSV(bitmap.getPixel(x, y), hsv)
                // Blue/teal pool felt; excludes red/brown rails and most surrounding UI.
                if (hsv[0] in 175f..225f && hsv[1] > 0.24f && hsv[2] > 0.22f) {
                    rowCounts[y]++
                    colCounts[x]++
                }
                x += step
            }
            y += step
        }

        val maxRow = rowCounts.maxOrNull() ?: 0
        val maxCol = colCounts.maxOrNull() ?: 0
        if (maxRow < 10 || maxCol < 10) return emptyList()
        val rowLimit = (maxRow * 0.42f).toInt().coerceAtLeast(5)
        val colLimit = (maxCol * 0.42f).toInt().coerceAtLeast(5)
        val goodRows = rowCounts.indices.filter { rowCounts[it] >= rowLimit && it in yStart until yEnd }
        val goodCols = colCounts.indices.filter { colCounts[it] >= colLimit && it in xStart until xEnd }
        if (goodRows.isEmpty() || goodCols.isEmpty()) return emptyList()

        val top = goodRows.first().toFloat()
        val bottom = goodRows.last().toFloat()
        val left = goodCols.first().toFloat()
        val right = goodCols.last().toFloat()
        val tableW = right - left
        val tableH = bottom - top
        // Reject narrow UI panels / partial detections rather than saving bad geometry.
        if (tableW < w * 0.38f || tableH < h * 0.38f) return emptyList()

        val pocketLeft = (left - tableW * 0.015f).coerceAtLeast(0f)
        val pocketRight = (right + tableW * 0.015f).coerceAtMost((w - 1).toFloat())
        val pocketTop = (top - tableH * 0.022f).coerceAtLeast(0f)
        val pocketBottom = (bottom + tableH * 0.055f).coerceAtMost((h - 1).toFloat())
        val middleX = (pocketLeft + pocketRight) / 2f
        return listOf(
            Pt(pocketLeft, pocketTop), Pt(middleX, pocketTop), Pt(pocketRight, pocketTop),
            Pt(pocketRight, pocketBottom), Pt(middleX, pocketBottom), Pt(pocketLeft, pocketBottom)
        )
    }
}
''', encoding="utf-8")

service = BASE / "OverlayService.kt"
s = service.read_text(encoding="utf-8")
old = '''            if (!CalibrationStore.hasCalibration(this)) {
                startCalibration()
            }
'''
if old in s:
    s = s.replace(old, '''            // Start with automatic table/pocket detection; manual calibration is optional.
''')
old = '''            val pockets = CalibrationStore.loadPockets(this, bitmap.width, bitmap.height)
            val rawBalls = detector?.detectBalls(bitmap, pockets).orEmpty()
'''
new = '''            val savedPockets = CalibrationStore.loadPockets(this, bitmap.width, bitmap.height)
            val pockets = if (savedPockets.size == 6) savedPockets else AutoPocketDetector.detect(bitmap)
            val rawBalls = detector?.detectBalls(bitmap, pockets).orEmpty()
'''
if old not in s:
    raise SystemExit("OverlayService processFrame section didn't match; no further files changed.")
s = s.replace(old, new)
old = '''            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.START

        val calib = CalibrationOverlay(this) { pockets ->
'''
new = '''            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.START

        val calib = CalibrationOverlay(this) { pockets ->
'''
if old not in s:
    raise SystemExit("Calibration window section didn't match; inspect OverlayService.kt.")
s = s.replace(old, new)
service.write_text(s, encoding="utf-8")

print("Pocket calibration update applied:")
print(" - automatic blue-felt table/pocket estimate runs continuously when no manual calibration is saved")
print(" - manual taps use physical screen coordinates matching MediaProjection")
print(" - calibration no longer blocks app startup")
