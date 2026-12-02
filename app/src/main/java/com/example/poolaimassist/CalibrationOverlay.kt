package com.example.poolaimassist

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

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
        tapped.forEach { p ->
            canvas.drawCircle(p.x * width, p.y * height, 17f, markerPaint)
        }
        val label = if (tapped.size < labels.size) labels[tapped.size] else "Saved"
        canvas.drawRect(12f, 12f, width.coerceAtMost(850).toFloat(), 86f, textBgPaint)
        canvas.drawText(label, 28f, 62f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN && tapped.size < labels.size) {
            if (width <= 0 || height <= 0) return true
            // event.x/y and this view's dimensions share the same orientation.
            // CalibrationStore later scales these normalized points to captured pixels.
            val nx = (event.x / width.toFloat()).coerceIn(0f, 1f)
            val ny = (event.y / height.toFloat()).coerceIn(0f, 1f)
            tapped.add(Pt(nx, ny))
            invalidate()
            if (tapped.size == labels.size) postDelayed({ onComplete(tapped.toList()) }, 250)
        }
        return true
    }
}
