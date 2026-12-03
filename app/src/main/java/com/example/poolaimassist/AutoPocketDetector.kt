package com.example.poolaimassist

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
        val yStart = (h * 0.10f).toInt()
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

    // Fallback proportions for the landscape 8 Ball Pool screen.
    // These are used only when automatic felt detection fails.
    fun fallback(bitmap: Bitmap): List<Pt> {
        val left = bitmap.width * 0.178f
        val middle = bitmap.width * 0.5f
        val right = bitmap.width * 0.822f
        val top = bitmap.height * 0.205f
        val bottom = bitmap.height * 0.952f

        return listOf(
            Pt(left, top), Pt(middle, top), Pt(right, top),
            Pt(right, bottom), Pt(middle, bottom), Pt(left, bottom)
        )
    }
}
