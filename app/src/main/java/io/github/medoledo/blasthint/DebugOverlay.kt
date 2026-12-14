package io.github.medoledo.blasthint

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import io.github.medoledo.blasthint.solver.Board
import kotlin.math.roundToInt

class DebugOverlay(
    private val service: AccessibilityService,
    private val windowManager: WindowManager
) {

    private var view: PreviewView? = null

    fun show() {
        if (view != null) return
        val preview = PreviewView(service)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        try {
            windowManager.addView(preview, params)
            view = preview
            Log.d(TAG, "Debug preview shown")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show debug preview", e)
        }
    }

    fun update(state: ScreenReader.ScreenState, calibration: Calibration) {
        view?.let {
            it.state = state
            it.calibration = calibration
            it.invalidate()
        }
    }

    fun setVisible(visible: Boolean) {
        view?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    fun hide() {
        val preview = view ?: return
        view = null
        try {
            windowManager.removeView(preview)
            Log.d(TAG, "Debug preview hidden")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Debug preview already detached", e)
        }
    }

    private inner class PreviewView(context: Context) : View(context) {

        var state: ScreenReader.ScreenState? = null
        var calibration: Calibration? = null

        private val gridPaint = Paint().apply {
            color = Color.parseColor("#FFEB3B")
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val filledPaint = Paint().apply {
            color = Color.parseColor("#66FFC107")
            style = Paint.Style.FILL
        }
        private val piecePaint = Paint().apply {
            color = Color.parseColor("#8034D399")
            style = Paint.Style.FILL
        }
        private val pieceStroke = Paint().apply {
            color = Color.parseColor("#34D399")
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
        }
        private val errorPaint = Paint().apply {
            color = Color.parseColor("#EF5350")
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }
        private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 16, 20, 32)
            style = Paint.Style.FILL
        }
        private val panelStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 92, 107, 192)
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(11).toFloat()
            typeface = android.graphics.Typeface.MONOSPACE
        }
        private val textAccent = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#9FA8DA")
            textSize = dp(11).toFloat()
            typeface = android.graphics.Typeface.MONOSPACE
        }
        private val textError = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EF9A9A")
            textSize = dp(11).toFloat()
            typeface = android.graphics.Typeface.MONOSPACE
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cal = calibration ?: return
            val current = state
            val cell = cal.cell
            val cellH = cal.cellH

            val location = IntArray(2)
            getLocationOnScreen(location)
            canvas.save()
            canvas.translate(-location[0].toFloat(), -location[1].toFloat())

            for (i in 0..8) {
                val x = cal.gridLeft + i * cell
                canvas.drawLine(x, cal.gridTop, x, cal.gridTop + 8 * cellH, gridPaint)
                val y = cal.gridTop + i * cellH
                canvas.drawLine(cal.gridLeft, y, cal.gridLeft + 8 * cell, y, gridPaint)
            }

            if (current == null) {
                canvas.restore()
                return
            }

            for (row in 0 until 8) {
                for (col in 0 until 8) {
                    if (!Board.isSet(current.board, row, col)) continue
                    val left = cal.gridLeft + col * cell
                    val top = cal.gridTop + row * cellH
                    canvas.drawRect(
                        left + 1,
                        top + 1,
                        left + cell - 1,
                        top + cellH - 1,
                        filledPaint
                    )
                }
            }

            val block = cell * 0.38f
            for (i in 0..2) {
                val slot = cal.slots[i]
                val piece = current.pieces.getOrNull(i) ?: continue
                val originX = slot.x - piece.cols * block / 2f
                val originY = slot.y - piece.rows * block / 2f
                for (c in piece.cells) {
                    val left = originX + c.col * block
                    val top = originY + c.row * block
                    canvas.drawRect(left, top, left + block, top + block, piecePaint)
                    canvas.drawRect(left, top, left + block, top + block, pieceStroke)
                }
            }

            drawStatus(canvas, current)

            if (current.readablePieces == 0) {
                canvas.drawRect(1f, 1f, width - 1f, height - 1f, errorPaint)
            }
            canvas.restore()
        }

        private fun drawStatus(
            canvas: Canvas,
            current: ScreenReader.ScreenState
        ) {
            val lines = mutableListOf<String>()
            lines.add(
                "V=${"%.2f".format(ScreenReader.Thresholds.vMin)} " +
                    "S=${"%.2f".format(ScreenReader.Thresholds.sMin)} " +
                    "BG=${ScreenReader.Thresholds.backgroundDistance} " +
                    "BR=${"%.2f".format(ScreenReader.Thresholds.brightFraction)}"
            )
            val bg = current.debug.background
            lines.add(
                "filled=${current.debug.filled}/64 " +
                    "pitch=${"%.1f".format(current.debug.pitch)} " +
                    "bg=#%06X".format(bg)
            )
            val slots = (0..2).joinToString("  ") { index ->
                val piece = current.pieces.getOrNull(index)
                val issue = current.issues.getOrNull(index)
                val label = when {
                    piece != null -> "${piece.rows}x${piece.cols}(${piece.size})"
                    issue != null -> "ERR"
                    else -> "empty"
                }
                "${index + 1}:$label"
            }
            lines.add(slots)

            val padding = dp(8).toFloat()
            val lineHeight = dp(18).toFloat()
            val panelLeft = dp(10).toFloat()
            val panelTop = dp(150).toFloat()
            val panelWidth = dp(300).toFloat()
            val panelHeight = padding * 2 + lineHeight * lines.size
            val rect = RectF(
                panelLeft,
                panelTop,
                panelLeft + panelWidth,
                panelTop + panelHeight
            )
            canvas.drawRoundRect(rect, dp(8).toFloat(), dp(8).toFloat(), panelPaint)
            canvas.drawRoundRect(rect, dp(8).toFloat(), dp(8).toFloat(), panelStroke)

            var y = panelTop + padding + dp(12)
            for ((index, line) in lines.withIndex()) {
                val paint = when {
                    line.contains("ERR") -> textError
                    index == 0 -> textAccent
                    else -> textPaint
                }
                canvas.drawText(line, panelLeft + padding, y, paint)
                y += lineHeight
            }
        }
    }

    private fun dp(value: Int): Int =
        (value * service.resources.displayMetrics.density).roundToInt()

    companion object {
        private const val TAG = "BlastHint"
    }
}
