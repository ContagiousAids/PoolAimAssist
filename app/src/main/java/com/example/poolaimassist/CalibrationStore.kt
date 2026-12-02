package com.example.poolaimassist

import android.content.Context

/** Stores pocket positions normalized to the calibration window, not physical pixels. */
object CalibrationStore {
    // New preference namespace intentionally discards old raw-screen-pixel calibration.
    private const val PREFS = "pool_aim_assist_calibration_v4"
    private const val KEY_POCKETS = "landscape_normalized_pockets"

    fun savePockets(context: Context, pockets: List<Pt>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val serialized = pockets.joinToString(";") { "${it.x},${it.y}" }
        prefs.edit().putString(KEY_POCKETS, serialized).apply()
    }

    fun loadPockets(context: Context, frameWidth: Int, frameHeight: Int): List<Pt> {
        if (frameWidth <= 0 || frameHeight <= 0) return emptyList()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_POCKETS, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        val normalized = raw.split(";").mapNotNull { entry ->
            val parts = entry.split(",")
            if (parts.size != 2) return@mapNotNull null
            val x = parts[0].toFloatOrNull() ?: return@mapNotNull null
            val y = parts[1].toFloatOrNull() ?: return@mapNotNull null
            if (x !in 0f..1f || y !in 0f..1f) return@mapNotNull null
            Pt(x, y)
        }
        if (normalized.size != 6) return emptyList()
        return normalized.map { Pt(it.x * frameWidth, it.y * frameHeight) }
    }

    fun hasCalibration(context: Context): Boolean {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_POCKETS, null) ?: return false
        val entries = raw.split(";")
        if (entries.size != 6) return false
        return entries.all { entry ->
            val parts = entry.split(",")
            parts.size == 2 &&
                (parts[0].toFloatOrNull() ?: -1f) in 0f..1f &&
                (parts[1].toFloatOrNull() ?: -1f) in 0f..1f
        }
    }
}
