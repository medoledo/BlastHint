package io.github.medoledo.blasthint

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Compact on-screen controls for the perception thresholds. Values apply
 * immediately (the debug view refreshes live) and survive service restarts.
 * Kept at the top of the screen, outside the calibrated board/tray regions.
 */
class TuningOverlay(
    private val service: AccessibilityService,
    private val windowManager: WindowManager,
    private val onClosed: () -> Unit
) {

    private var root: LinearLayout? = null

    fun show() {
        if (root != null) return

        val panel = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground()
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

        panel.addView(text("Screen tuning — live", 13f, Color.WHITE, bold = true))

        val row1 = row()
        row1.addView(
            control(
                "V",
                read = { ScreenReader.Thresholds.vMin },
                format = { "%.2f".format(it) },
                step = 0.05f,
                range = 0.20f..0.95f,
                write = { ScreenReader.Thresholds.vMin = it; persist() }
            )
        )
        row1.addView(
            control(
                "S",
                read = { ScreenReader.Thresholds.sMin },
                format = { "%.2f".format(it) },
                step = 0.05f,
                range = 0f..1f,
                write = { ScreenReader.Thresholds.sMin = it; persist() }
            )
        )
        panel.addView(row1)

        val row2 = row()
        row2.addView(
            control(
                "BG",
                read = { ScreenReader.Thresholds.backgroundDistance.toFloat() },
                format = { it.roundToInt().toString() },
                step = 10f,
                range = 20f..200f,
                write = {
                    ScreenReader.Thresholds.backgroundDistance = it.roundToInt()
                    persist()
                }
            )
        )
        row2.addView(
            control(
                "BR",
                read = { ScreenReader.Thresholds.brightFraction },
                format = { "%.2f".format(it) },
                step = 0.05f,
                range = 0.20f..0.90f,
                write = { ScreenReader.Thresholds.brightFraction = it; persist() }
            )
        )
        panel.addView(row2)

        val row3 = row()
        row3.addView(
            button("Reset") {
                ScreenReader.Thresholds.reset()
                persist()
                dismiss()
                show()
            }
        )
        row3.addView(
            button("Close") {
                dismiss()
                onClosed()
            }
        )
        panel.addView(row3)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(8)
        }

        root = panel
        try {
            windowManager.addView(panel, params)
            Log.d(TAG, "Tuning overlay shown")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show tuning overlay", e)
            root = null
        }
    }

    fun setVisible(visible: Boolean) {
        root?.visibility = if (visible) LinearLayout.VISIBLE else LinearLayout.INVISIBLE
    }

    fun dismiss() {
        val panel = root ?: return
        root = null
        try {
            windowManager.removeView(panel)
            Log.d(TAG, "Tuning overlay hidden")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Tuning overlay already detached", e)
        }
    }

    private fun persist() {
        ScreenReader.Thresholds.save(service)
        Log.d(
            TAG,
            "Thresholds: v=${ScreenReader.Thresholds.vMin} " +
                "s=${ScreenReader.Thresholds.sMin} " +
                "bg=${ScreenReader.Thresholds.backgroundDistance} " +
                "fraction=${ScreenReader.Thresholds.brightFraction}"
        )
    }

    private fun control(
        label: String,
        read: () -> Float,
        format: (Float) -> String,
        step: Float,
        range: ClosedFloatingPointRange<Float>,
        write: (Float) -> Unit
    ): LinearLayout {
        val container = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), dp(8), dp(2))
        }
        container.addView(text(label, 12f, Color.parseColor("#B9C2E8"), bold = true))

        val value = text("", 12f, Color.WHITE)
        value.minWidth = dp(42)
        value.gravity = Gravity.CENTER

        fun refresh() {
            value.text = format(read())
        }

        fun adjust(delta: Float) {
            write((read() + delta).coerceIn(range.start, range.endInclusive))
            refresh()
        }

        container.addView(smallButton("\u2212") { adjust(-step) })
        container.addView(value)
        container.addView(smallButton("+") { adjust(step) })
        refresh()
        return container
    }

    private fun row(): LinearLayout = LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun text(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ): TextView = TextView(service).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(4), dp(2), dp(4), dp(2))
    }

    private fun smallButton(label: String, action: () -> Unit): TextView =
        text(label, 15f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(30)
            background = roundedBackground(Color.parseColor("#3A4460"))
            setOnClickListener { action() }
        }

    private fun button(label: String, action: () -> Unit): TextView =
        text(label, 13f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = roundedBackground(Color.parseColor("#3A4460"))
            setOnClickListener { action() }
        }

    private fun roundedBackground(
        color: Int = Color.parseColor("#E61E2433")
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(10).toFloat()
        setColor(color)
        setStroke(dp(1), Color.parseColor("#5C6BC0"))
    }

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).roundToInt()

    companion object {
        private const val TAG = "BlastHint"
    }
}
