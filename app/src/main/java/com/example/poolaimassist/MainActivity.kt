package com.example.poolaimassist

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val intent = Intent(this, OverlayService::class.java).apply {
                putExtra(OverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(OverlayService.EXTRA_RESULT_DATA, result.data)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }

            statusText.text =
                "AIM ASSIST ACTIVE\nSwitch to 8 Ball Pool. Your floating controls will appear."
            statusText.setTextColor(Color.rgb(90, 235, 190))
        } else {
            statusText.text = "Screen capture permission was not granted."
            statusText.setTextColor(Color.rgb(255, 150, 150))
        }
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(9, 15, 25))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(38), dp(22), dp(30))
        }

        val brand = TextView(this).apply {
            text = "POOL"
            textSize = 36f
            setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        val subBrand = TextView(this).apply {
            text = "AIM ASSIST"
            textSize = 15f
            letterSpacing = 0.22f
            setTextColor(Color.rgb(60, 220, 245))
        }

        root.addView(brand)
        root.addView(subBrand)

        val intro = TextView(this).apply {
            text = "Precision aiming overlay"
            textSize = 15f
            setTextColor(Color.rgb(175, 190, 210))
            setPadding(0, dp(8), 0, dp(22))
        }
        root.addView(intro)

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = cardBackground()
        }

        val statusLabel = TextView(this).apply {
            text = "SYSTEM STATUS"
            textSize = 11f
            setTextColor(Color.rgb(95, 190, 220))
        }

        statusText = TextView(this).apply {
            text = "READY\nGrant overlay permission, then start aim assist."
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, 0)
        }

        statusCard.addView(statusLabel)
        statusCard.addView(statusText)

        root.addView(
            statusCard,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(20) }
        )

        addAction(
            root,
            "1   GRANT OVERLAY PERMISSION",
            Color.rgb(37, 65, 91)
        ) {
            requestOverlayPermission()
        }

        addAction(
            root,
            "2   START AIM ASSIST",
            Color.rgb(0, 133, 166)
        ) {
            startFlow()
        }

        addAction(
            root,
            "STOP AIM ASSIST",
            Color.rgb(115, 47, 61)
        ) {
            stopService(Intent(this, OverlayService::class.java))
            statusText.text = "Aim assist stopped."
            statusText.setTextColor(Color.WHITE)
        }

        val info = TextView(this).apply {
            text = """
                FEATURES

                • ONNX ball detection
                • Ghost-ball aiming geometry
                • Obstruction-aware shot selection
                • Smooth animated guides
                • Alternative shot display
                • Manual pocket calibration
                • Draggable floating settings

                Detection and drawing run independently.
            """.trimIndent()
            textSize = 13f
            setTextColor(Color.rgb(165, 182, 201))
            setPadding(dp(5), dp(24), dp(5), 0)
            setLineSpacing(dp(5).toFloat(), 1f)
        }

        root.addView(info)
        scroll.addView(root)
        setContentView(scroll)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun addAction(
        root: LinearLayout,
        label: String,
        colour: Int,
        action: () -> Unit
    ) {
        val button = Button(this).apply {
            text = label
            textSize = 13f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(colour)
                cornerRadius = dp(13).toFloat()
            }
            setOnClickListener { action() }
        }

        root.addView(
            button,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(57)
            ).apply {
                bottomMargin = dp(10)
            }
        )
    }

    private fun cardBackground() = GradientDrawable().apply {
        setColor(Color.rgb(20, 31, 46))
        cornerRadius = dp(16).toFloat()
        setStroke(dp(1), Color.rgb(42, 63, 83))
    }

    private fun requestOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } else {
            statusText.text = "Overlay permission already granted."
        }
    }

    private fun startFlow() {
        if (!Settings.canDrawOverlays(this)) {
            statusText.text = "Grant overlay permission first."
            return
        }

        val manager =
            getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        projectionLauncher.launch(manager.createScreenCaptureIntent())
    }
}
