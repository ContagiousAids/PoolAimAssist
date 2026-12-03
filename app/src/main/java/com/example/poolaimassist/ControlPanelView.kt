package com.example.poolaimassist

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class ControlPanelView(
    context: Context,
    private val windowManager: WindowManager,
    private val layoutParams: WindowManager.LayoutParams,
    private val onCalibrate: () -> Unit,
    private val onStop: () -> Unit,
    private val onToggleAlternatives: (Boolean) -> Unit,
    private val onTogglePockets: (Boolean) -> Unit
) : LinearLayout(context) {

    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var expanded = true

    private var alternatives = false
    private var pockets = true

    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    private val content = LinearLayout(context).apply {
        orientation = VERTICAL
    }

    init {
        orientation = VERTICAL
        minimumWidth = dp(218)
        setPadding(dp(10), dp(9), dp(10), dp(10))
        background = rounded(Color.rgb(17, 25, 38), 18, Color.rgb(49, 75, 101))

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(context).apply {
            text = "POOL AIM  •  LIVE"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(12), dp(8), dp(12))
            setTypeface(null, android.graphics.Typeface.BOLD)
        }

        header.addView(
            title,
            LayoutParams(0, dp(42), 1f)
        )

        val collapse = TextView(context).apply {
            text = "−"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(Color.rgb(38, 53, 73), 10)
            setOnClickListener {
                expanded = !expanded
                content.visibility =
                    if (expanded) View.VISIBLE else View.GONE
                text = if (expanded) "−" else "+"
            }
        }

        header.addView(
            collapse,
            LayoutParams(dp(40), dp(38))
        )

        title.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = layoutParams.x
                    startY = layoutParams.y
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY

                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) {
                        dragging = true
                        layoutParams.x = startX + dx.toInt()
                        layoutParams.y = startY + dy.toInt()
                        runCatching {
                            windowManager.updateViewLayout(this, layoutParams)
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> true

                else -> true
            }
        }

        addView(header)
        addView(content)

        val calibrate = chip("RECALIBRATE", true) {
            onCalibrate()
        }

        content.addView(
            calibrate,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(43)
            ).apply { topMargin = dp(5) }
        )

        val toggleRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
        }

        val altChip = makeToggle("ALT SHOTS", alternatives) {
            alternatives = it
            onToggleAlternatives(it)
        }

        val pocketChip = makeToggle("POCKETS", pockets) {
            pockets = it
            onTogglePockets(it)
        }

        toggleRow.addView(
            altChip,
            LayoutParams(0, dp(42), 1f).apply {
                rightMargin = dp(4)
                topMargin = dp(6)
            }
        )

        toggleRow.addView(
            pocketChip,
            LayoutParams(0, dp(42), 1f).apply {
                leftMargin = dp(4)
                topMargin = dp(6)
            }
        )

        content.addView(toggleRow)

        val stop = chip("STOP ASSIST", false) {
            onStop()
        }

        content.addView(
            stop,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(43)
            ).apply { topMargin = dp(6) }
        )
    }

    private fun makeToggle(
        label: String,
        initial: Boolean,
        callback: (Boolean) -> Unit
    ): TextView {
        var enabled = initial
        val view = TextView(context)

        fun refresh() {
            view.text = "$label  ${if (enabled) "ON" else "OFF"}"
            view.setTextColor(
                if (enabled) Color.rgb(85, 235, 255)
                else Color.rgb(175, 190, 205)
            )
            view.background = rounded(
                if (enabled) Color.rgb(27, 70, 87)
                else Color.rgb(35, 45, 59),
                10
            )
        }

        view.textSize = 11f
        view.gravity = Gravity.CENTER
        view.setTypeface(null, android.graphics.Typeface.BOLD)
        refresh()

        view.setOnClickListener {
            enabled = !enabled
            refresh()
            callback(enabled)
        }

        return view
    }

    private fun chip(
        label: String,
        primary: Boolean,
        action: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 12f
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(Color.WHITE)

            background = rounded(
                if (primary) Color.rgb(0, 135, 166)
                else Color.rgb(125, 49, 62),
                11
            )

            setOnClickListener { action() }
        }
    }

    private fun rounded(
        color: Int,
        radius: Int,
        stroke: Int = Color.TRANSPARENT
    ) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != Color.TRANSPARENT) {
            setStroke(dp(1), stroke)
        }
    }
}
