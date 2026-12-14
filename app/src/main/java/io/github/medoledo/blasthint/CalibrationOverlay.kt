package io.github.medoledo.blasthint

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class CalibrationOverlay(
    private val service: AccessibilityService,
    private val onCompleted: (Calibration) -> Unit,
    private val onCancelled: () -> Unit
) {

    private val windowManager =
        service.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var root: FrameLayout? = null
    private lateinit var instructionView: TextView
    private var guideView: GuideView? = null

    private val taps = mutableListOf<PointF>()
    private var step = 0

    fun show() {
        if (root != null) return

        val frame = FrameLayout(service).apply {
            setBackgroundColor(Color.parseColor("#99000000"))
            setOnTouchListener { _, event -> handleTouch(event) }
        }

        instructionView = TextView(service).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = roundedBackground(
                Color.parseColor("#E61E2433"),
                Color.parseColor("#5C6BC0")
            )
            gravity = Gravity.CENTER
        }
        val instructionParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply {
            topMargin = dp(80)
            leftMargin = dp(16)
            rightMargin = dp(16)
        }
        frame.addView(instructionView, instructionParams)

        val cancel = TextView(service).apply {
            text = service.getString(R.string.calibration_cancel)
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = roundedBackground(
                Color.parseColor("#E6B71C1C"),
                Color.parseColor("#EF5350")
            )
            setOnClickListener {
                Log.d(TAG, "Calibration cancelled by user")
                dismiss()
                onCancelled()
            }
        }
        val cancelParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(56) }
        frame.addView(cancel, cancelParams)

        root = frame
        updateInstruction()
        try {
            windowManager.addView(frame, windowParams())
            Log.d(TAG, "Calibration overlay shown")
        } catch (e: Exception) {
            Log.e(TAG, "Could not show calibration overlay", e)
            root = null
        }
    }

    fun dismiss() {
        val view = root ?: return
        root = null
        guideView = null
        try {
            windowManager.removeView(view)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Calibration overlay already detached", e)
        }
    }

    private fun windowParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

    private fun handleTouch(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP) return true
        if (step >= STEP_COUNT) return true

        val tap = PointF(event.rawX, event.rawY)
        taps.add(tap)
        addMarker(event)
        Log.d(TAG, "Calibration tap ${step + 1}/$STEP_COUNT at (${tap.x}, ${tap.y})")

        step++
        updateInstruction()
        if (step == 2) showGuide()
        if (step == STEP_COUNT) finish()
        return true
    }

    private fun addMarker(event: MotionEvent) {
        val frame = root ?: return
        val location = IntArray(2)
        frame.getLocationOnScreen(location)
        val size = dp(20)
        val marker = View(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FFEB3B"))
                setStroke(dp(2), Color.BLACK)
            }
        }
        val params = FrameLayout.LayoutParams(size, size).apply {
            leftMargin = (event.rawX - location[0] - size / 2f).roundToInt()
            topMargin = (event.rawY - location[1] - size / 2f).roundToInt()
        }
        frame.addView(marker, params)
    }

    private fun updateInstruction() {
        if (step < STEP_COUNT) {
            instructionView.text = service.getString(STEP_TEXTS[step])
        }
    }

    private fun showGuide() {
        if (guideView != null) return
        if (taps.size < 2) return
        val frame = root ?: return

        val left = min(taps[0].x, taps[1].x)
        val top = min(taps[0].y, taps[1].y)
        val right = max(taps[0].x, taps[1].x)
        val bottom = max(taps[0].y, taps[1].y)
        val cellW = (right - left) / 8f
        val cellH = (bottom - top) / 8f
        if (cellW <= 0f || cellH <= 0f) return

        val location = IntArray(2)
        frame.getLocationOnScreen(location)

        val guide = GuideView(service)
        guide.gridLeft = left - location[0]
        guide.gridTop = top - location[1]
        guide.cellW = cellW
        guide.cellH = cellH
        guide.trayTop = bottom + 0.9f * cellH - location[1]
        guide.trayHeight = 2.7f * cellH
        guideView = guide
        frame.addView(
            guide,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        Log.d(TAG, "Preview guide shown: grid=($left,$top)-($right,$bottom)")
    }

    private fun finish() {
        val left = min(taps[0].x, taps[1].x)
        val top = min(taps[0].y, taps[1].y)
        val right = max(taps[0].x, taps[1].x)
        val bottom = max(taps[0].y, taps[1].y)
        val boardWidth = right - left
        val boardHeight = bottom - top
        val cell = boardWidth / 8f

        val valid = boardWidth >= MIN_BOARD_PX &&
            boardHeight >= MIN_BOARD_PX &&
            cell >= MIN_CELL_PX

        if (!valid) {
            Log.w(
                TAG,
                "Invalid board taps: ($left,$top)-($right,$bottom) cell=$cell"
            )
            Toast.makeText(service, R.string.calibration_invalid, Toast.LENGTH_LONG).show()
            reset()
            return
        }

        if (abs(boardWidth - boardHeight) > boardWidth * 0.25f) {
            Log.w(TAG, "Board aspect looks off: ${boardWidth}x$boardHeight")
        }

        val tappedTrayY = taps[2].y
        val trayMin = bottom + 0.8f * cell
        val trayMax = bottom + 3.5f * cell
        val trayY = if (tappedTrayY in trayMin..trayMax) {
            tappedTrayY
        } else {
            val fallback = bottom + 2.1f * cell
            Log.d(TAG, "Tray tap $tappedTrayY out of range; using derived $fallback")
            fallback
        }

        val slots = listOf(
            SlotPoint(left + boardWidth / 6f, trayY),
            SlotPoint(left + boardWidth / 2f, trayY),
            SlotPoint(left + boardWidth * 5f / 6f, trayY)
        )
        val calibration = Calibration(
            gridLeft = left,
            gridTop = top,
            gridRight = right,
            gridBottom = bottom,
            slots = slots,
            miniCell = cell * MINI_CELL_RATIO
        )
        CalibrationStore.save(service, calibration)
        Log.d(
            TAG,
            "Calibration complete: cell=$cell miniCell=${calibration.miniCell} " +
                "slots=$slots"
        )
        Toast.makeText(service, R.string.calibration_saved, Toast.LENGTH_SHORT).show()
        dismiss()
        onCompleted(calibration)
    }

    private fun reset() {
        taps.clear()
        step = 0
        guideView = null
        val frame = root ?: return
        while (frame.childCount > 2) {
            frame.removeViewAt(2)
        }
        updateInstruction()
    }

    private fun roundedBackground(fill: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).roundToInt()

    private inner class GuideView(context: Context) : View(context) {

        var gridLeft = 0f
        var gridTop = 0f
        var cellW = 0f
        var cellH = 0f
        var trayTop = 0f
        var trayHeight = 0f

        private val gridPaint = Paint().apply {
            color = Color.parseColor("#FFEB3B")
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val trayPaint = Paint().apply {
            color = Color.parseColor("#FFEB3B")
            style = Paint.Style.STROKE
            strokeWidth = dp(3).toFloat()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            for (i in 0..8) {
                val x = gridLeft + i * cellW
                canvas.drawLine(x, gridTop, x, gridTop + 8 * cellH, gridPaint)
                val y = gridTop + i * cellH
                canvas.drawLine(gridLeft, y, gridLeft + 8 * cellW, y, gridPaint)
            }
            canvas.drawRoundRect(
                RectF(gridLeft, trayTop, gridLeft + 8 * cellW, trayTop + trayHeight),
                dp(12).toFloat(),
                dp(12).toFloat(),
                trayPaint
            )
        }
    }

    companion object {
        private const val TAG = "BlastHint"
        private const val STEP_COUNT = 3
        private const val MIN_BOARD_PX = 100f
        private const val MIN_CELL_PX = 8f
        private const val MINI_CELL_RATIO = 0.42f
        private val STEP_TEXTS = intArrayOf(
            R.string.calibration_step_1,
            R.string.calibration_step_2,
            R.string.calibration_step_3
        )
    }
}
