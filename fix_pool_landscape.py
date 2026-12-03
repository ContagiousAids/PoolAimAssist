from pathlib import Path

root = Path.home() / "PoolAimAssist"
base = root / "app/src/main/java/com/example/poolaimassist"
if not base.exists():
    raise SystemExit(f"Repository not found: {root}. Run this from your Termux clone or change ROOT.")

# 8 Ball Pool is rendered in landscape. Some Android builds report the natural
# portrait dimensions from DisplayMetrics even while the game is landscape.
p = base / "CaptureEngine.kt"
s = p.read_text(encoding="utf-8")
old = '''        width = metrics.widthPixels
        height = metrics.heightPixels
        density = metrics.densityDpi
'''
new = '''        // Pool gameplay is landscape. A few devices/Android builds report the
        // natural portrait dimensions here even while the display is rotated.
        // Always create the projection surface in landscape so captured pixels
        // use the same orientation as the game and pocket coordinates.
        width = maxOf(metrics.widthPixels, metrics.heightPixels)
        height = minOf(metrics.widthPixels, metrics.heightPixels)
        density = metrics.densityDpi
'''
if old not in s:
    raise SystemExit("CaptureEngine dimensions block did not match; no files changed.")
s = s.replace(old, new, 1)
p.write_text(s, encoding="utf-8")

# Store tap positions relative to the actual calibration view, not DisplayMetrics
# (which can be portrait while the view/game are landscape).
p = base / "CalibrationOverlay.kt"
s = p.read_text(encoding="utf-8")
# Replace imports and metrics field with a minimal view-relative implementation.
s = s.replace("import android.util.DisplayMetrics\n", "")
s = s.replace("import android.view.WindowManager\n", "")
start = s.find("    private val metrics = DisplayMetrics().also {")
if start == -1:
    raise SystemExit("CalibrationOverlay metrics block not found; no further changes made.")
end = s.find("    private val dimPaint", start)
if end == -1:
    raise SystemExit("CalibrationOverlay paint block not found; no further changes made.")
s = s[:start] + s[end:]
old_draw = '''        val loc = IntArray(2)
        getLocationOnScreen(loc)
        tapped.forEach { p ->
            val x = p.x * metrics.widthPixels - loc[0]
            val y = p.y * metrics.heightPixels - loc[1]
            canvas.drawCircle(x, y, 17f, markerPaint)
        }
'''
new_draw = '''        tapped.forEach { p ->
            canvas.drawCircle(p.x * width, p.y * height, 17f, markerPaint)
        }
'''
if old_draw not in s:
    raise SystemExit("CalibrationOverlay marker drawing block did not match; no further changes made.")
s = s.replace(old_draw, new_draw, 1)
old_touch = '''            val nx = (event.rawX / metrics.widthPixels.toFloat()).coerceIn(0f, 1f)
            val ny = (event.rawY / metrics.heightPixels.toFloat()).coerceIn(0f, 1f)
'''
new_touch = '''            if (width <= 0 || height <= 0) return true
            // event.x/y and this view's dimensions share the same orientation.
            // CalibrationStore later scales these normalized points to captured pixels.
            val nx = (event.x / width.toFloat()).coerceIn(0f, 1f)
            val ny = (event.y / height.toFloat()).coerceIn(0f, 1f)
'''
if old_touch not in s:
    raise SystemExit("CalibrationOverlay touch coordinate block did not match; no further changes made.")
s = s.replace(old_touch, new_touch, 1)
p.write_text(s, encoding="utf-8")

# Ensure old calibration points from the portrait/landscape-mismatched mapping
# cannot silently remain active. Change preference namespace to force one recalibration.
p = base / "CalibrationStore.kt"
s = p.read_text(encoding="utf-8")
s = s.replace('pool_aim_assist_calibration_v3', 'pool_aim_assist_calibration_v4')
s = s.replace('screen_normalized_pockets', 'landscape_normalized_pockets')
p.write_text(s, encoding="utf-8")

print("Applied landscape capture + view-relative pocket calibration.")
print("Next: git diff --check, commit, push, then rebuild from GitHub Actions.")
