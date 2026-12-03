from pathlib import Path

def replace(path, old, new):
    p = Path(path)
    s = p.read_text()
    if old not in s:
        raise RuntimeError(f"Expected code not found in {path}")
    p.write_text(s.replace(old, new, 1))
    print("PATCHED:", path)

base = "app/src/main/java/com/example/poolaimassist/"

# ==================================================
# 1. RESTORE THE CORRECT FOUR-CLASS YOLO DECODER
# ==================================================

p = Path(base + "OnnxBallDetector.kt")
s = p.read_text()

s = s.replace(
    "        if (pockets.size != 6) return emptyList()\n\n",
    "",
    1
)

s = s.replace(
    "// Five model classes: Black, Cue, Dot, Solid, Striped.\n                    if (ch.size < 9) return emptyList()",
    "// Actual exp02 model: Black, Cue, Solid, Striped.\n                    // Four classes + four box coordinates = eight channels.\n                    if (ch.size < 8) return emptyList()",
    1
)

s = s.replace("for (c in 4..8)", "for (c in 4..7)", 1)

s = s.replace(
    "// Ignore decorative rail dots (class 2).\n                        if (conf < 0.12f || cls < 0 || cls == 2) continue",
    "// Class 2 is SOLID, not a rail dot.\n                        if (conf < 0.12f || cls < 0) continue",
    1
)

old = """                    val left = pockets.minOf { it.x }
                    val right = pockets.maxOf { it.x }
                    val top = pockets.minOf { it.y }
                    val bottom = pockets.maxOf { it.y }
                    val mx = (right - left) * 0.08f
                    val my = (bottom - top) * 0.08f"""

new = """                    val left: Float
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
                    val my = (bottom - top) * 0.08f"""

assert old in s, "YOLO table bounds block missing"
s = s.replace(old, new, 1)
p.write_text(s)
print("PATCHED: four-class YOLO detector")

# ==================================================
# 2. FIX MULTIPLE BALLS SHARING ONE TRACK
# ==================================================

Path(base + "BallStabilizer.kt").write_text("""package com.example.poolaimassist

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
""")
print("PATCHED: one-to-one ball tracking")

# ==================================================
# 3. IMPROVE AUTOMATIC TABLE DETECTION
# ==================================================

replace(
    base + "AutoPocketDetector.kt",
    "val yStart = (h * 0.20f).toInt()",
    "val yStart = (h * 0.10f).toInt()"
)

p = Path(base + "AutoPocketDetector.kt")
s = p.read_text()

old = """        return listOf(
            Pt(pocketLeft, pocketTop), Pt(middleX, pocketTop), Pt(pocketRight, pocketTop),
            Pt(pocketRight, pocketBottom), Pt(middleX, pocketBottom), Pt(pocketLeft, pocketBottom)
        )
    }
}"""

new = """        return listOf(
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
}"""

assert old in s, "Pocket detector ending not found"
p.write_text(s.replace(old, new, 1))
print("PATCHED: automatic pocket fallback")

# ==================================================
# 4. STABILISE POCKETS AND KEEP DETECTION RUNNING
# ==================================================

p = Path(base + "OverlayService.kt")
s = p.read_text()

old = """    private val ballStabilizer = BallStabilizer()
    private var calibrating = false"""

new = """    private val ballStabilizer = BallStabilizer(500L)
    private var stableAutoPockets: List<Pt> = emptyList()
    private var calibrating = false"""

assert old in s
s = s.replace(old, new, 1)

old = """            val savedPockets = CalibrationStore.loadPockets(this, bitmap.width, bitmap.height)
            val pockets = if (savedPockets.size == 6) savedPockets else AutoPocketDetector.detect(bitmap)
            val rawBalls = detector?.detectBalls(bitmap, pockets).orEmpty()"""

new = """            val savedPockets = CalibrationStore.loadPockets(
                this, bitmap.width, bitmap.height
            )

            val pockets = if (savedPockets.size == 6) {
                stableAutoPockets = savedPockets
                savedPockets
            } else {
                val detected = AutoPocketDetector.detect(bitmap)

                if (detected.size == 6) {
                    if (stableAutoPockets.size != 6) {
                        stableAutoPockets = detected
                    } else {
                        val old = stableAutoPockets
                        val shift = detected.indices.map { i ->
                            (detected[i] - old[i]).length()
                        }.average().toFloat()

                        if (shift < maxOf(bitmap.width, bitmap.height) * 0.06f) {
                            stableAutoPockets = detected.indices.map { i ->
                                Pt(
                                    old[i].x * 0.80f + detected[i].x * 0.20f,
                                    old[i].y * 0.80f + detected[i].y * 0.20f
                                )
                            }
                        }
                    }
                    stableAutoPockets
                } else if (stableAutoPockets.size == 6) {
                    stableAutoPockets
                } else {
                    AutoPocketDetector.fallback(bitmap)
                }
            }

            val rawBalls = detector?.detectBalls(bitmap, pockets).orEmpty()"""

assert old in s, "Service detection block missing"
s = s.replace(old, new, 1)

s = s.replace(
    """        ballStabilizer.clear()
        calibrating = false""",
    """        ballStabilizer.clear()
        stableAutoPockets = emptyList()
        calibrating = false""",
    1
)

p.write_text(s)
print("PATCHED: overlay processing")

# ==================================================
# 5. FIX CAPTURE BITMAP MEMORY LEAK
# ==================================================

p = Path(base + "CaptureEngine.kt")
s = p.read_text()

old = """            val bitmap = Bitmap.createBitmap(
                width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)
            onFrame(cropped)"""

new = """            val padded = Bitmap.createBitmap(
                width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888
            )

            try {
                padded.copyPixelsFromBuffer(buffer)
                val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
                onFrame(cropped)
            } finally {
                // The cropped frame is owned by onFrame.
                // Always release the larger temporary bitmap.
                if (!padded.isRecycled) padded.recycle()
            }"""

assert old in s, "Capture bitmap block missing"
p.write_text(s.replace(old, new, 1))
print("PATCHED: capture memory handling")

# ==================================================
# 6. ONE CORRECT BUILD WORKFLOW WITH THE MODEL
# ==================================================

workflow = r"""name: Build PoolAimAssist APK

on:
  push:
    branches: [main]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  build:
    runs-on: ubuntu-latest

    steps:
      - name: Checkout repository
        uses: actions/checkout@v4

      - name: Set up Java
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'

      - name: Set up Python
        uses: actions/setup-python@v5
        with:
          python-version: '3.11'

      - name: Export the correct four-class pool model
        run: |
          python -m venv /tmp/yolo-env
          /tmp/yolo-env/bin/pip install --upgrade pip
          /tmp/yolo-env/bin/pip install torch==2.5.1 torchvision==0.20.1 --index-url https://download.pytorch.org/whl/cpu
          /tmp/yolo-env/bin/pip install ultralytics==8.3.40 onnx==1.17.0
          curl -L --fail --retry 3 -o /tmp/poolballs.pt https://raw.githubusercontent.com/sarataboas/8_BallPool_ComputerVision/main/detection_and_retrieval/ball_detection/experiments/exp02_yolo11n_without_dots/weights/best.pt
          /tmp/yolo-env/bin/python -c 'from ultralytics import YOLO; YOLO("/tmp/poolballs.pt").export(format="onnx", imgsz=640, opset=12, simplify=False, dynamic=False, nms=False, device="cpu")'
          mkdir -p app/src/main/assets
          cp /tmp/poolballs.onnx app/src/main/assets/poolballs.onnx
          test -s app/src/main/assets/poolballs.onnx

      - name: Set up Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Build APK
        run: |
          echo "sdk.dir=$ANDROID_HOME" > local.properties
          chmod +x gradlew
          ./gradlew --no-daemon assembleDebug
          unzip -l app/build/outputs/apk/debug/app-debug.apk | grep "assets/poolballs.onnx"

      - name: Upload APK
        uses: actions/upload-artifact@v4
        with:
          name: PoolAimAssist-APK
          path: app/build/outputs/apk/debug/app-debug.apk
          if-no-files-found: error
"""

Path(".github/workflows/android.yml").write_text(workflow)

# Remove the second competing build workflow.
duplicate = Path(".github/workflows/build.yml")
if duplicate.exists():
    duplicate.unlink()
    print("REMOVED: duplicate build workflow")

print("\\nALL SOURCE PATCHES APPLIED")
