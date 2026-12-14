package io.github.medoledo.blasthint

import android.accessibilityservice.AccessibilityService
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import io.github.medoledo.blasthint.solver.Board
import io.github.medoledo.blasthint.solver.Piece
import io.github.medoledo.blasthint.solver.Solver

/**
 * Draws the three-move plan as ghost pieces with numbered order.
 *
 * Deliberately never paints where [ScreenReader] samples:
 *  - cell ghosts are rings that leave the middle of each cell untouched,
 *  - order numbers sit in the anchor cell corner, far from the sampled center,
 *  - tray outlines are thin dashed segments around the piece bounding box,
 *  - tray numbers, issue marks and the combo chip sit outside the board/tray
 *    sampling areas.
 * This lets the overlay stay visible during screenshots (no flicker).
 */
class HintOverlay(
    private val service: AccessibilityService,
    private val windowManager: WindowManager
) : View(service) {

    private var result: Solver.Result? = null
    private var state: ScreenReader.ScreenState? = null
    private var calibration: Calibration? = null
    private var combo: Solver.ComboState = Solver.ComboState()
    private var danger = false

    private val accents = intArrayOf(
        Color.rgb(74, 222, 128),
        Color.rgb(56, 189, 248),
        Color.rgb(251, 191, 36)
    )

    private val ghost = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    private val clearRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(230, 255, 255, 255)
        strokeWidth = 3f
    }
    private val trayOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(9f, 12f), 0f)
    }
    private val digitHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        color = Color.argb(210, 0, 0, 0)
        typeface = Typeface.DEFAULT_BOLD
    }
    private val digit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
    }
    private val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val banner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(220, 150, 36, 36)
    }
    private val bannerText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textSize = 40f
    }
    private val chipSubText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textSize = 20f
    }
    private val issue = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(244, 67, 54)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    fun update(
        result: Solver.Result?,
        state: ScreenReader.ScreenState?,
        calibration: Calibration?,
        combo: Solver.ComboState = Solver.ComboState(),
        danger: Boolean = false
    ) {
        this.result = result
        this.state = state
        this.calibration = calibration
        this.combo = combo
        this.danger = danger
        invalidate()
    }

    fun setVisible(visible: Boolean) {
        visibility = if (visible) VISIBLE else INVISIBLE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val plan = result
        val screen = state
        val cal = calibration ?: return

        val location = IntArray(2)
        getLocationOnScreen(location)
        canvas.save()
        canvas.translate(-location[0].toFloat(), -location[1].toFloat())

        if (screen == null) {
            canvas.restore()
            return
        }

        drawIssueMarks(canvas, cal, screen)

        if (plan == null || plan.moves.isEmpty()) {
            val text = when {
                screen.readablePieces == 0 -> "READING\u2026"
                hasAnyPlacement(screen) -> "RE-PLANNING\u2026"
                else -> "NO MOVES"
            }
            drawBanner(canvas, cal, text)
            drawComboChip(canvas, cal)
            canvas.restore()
            return
        }

        val cellW = cal.cell
        val cellH = cal.cellH

        // Draw every move that is legal on the board produced by the earlier
        // moves of the same plan. Later pieces that only fit after a clear keep
        // their tray mark, so no piece of the plan is missing from the hint.
        var simulated = screen.board
        var drawnMoves = 0
        for ((order, move) in plan.moves.withIndex()) {
            val piece = screen.pieces.getOrNull(move.slotIndex) ?: break
            if (!placeableNow(simulated, move, piece)) break
            val clears = plan.linesByMove.getOrNull(order) ?: 0
            drawBoardGhost(canvas, cal, cellW, cellH, move, piece, order, clears)
            simulated = Board.place(simulated, piece.maskAt(move.row, move.col)).board
            drawnMoves++
        }
        if (drawnMoves == 0) {
            val text = if (hasAnyPlacement(screen)) "RE-PLANNING\u2026" else "NO MOVES"
            drawBanner(canvas, cal, text)
        }
        for ((order, move) in plan.moves.withIndex()) {
            drawTrayMark(canvas, cal, screen, move, order)
        }

        drawComboChip(canvas, cal)
        canvas.restore()
    }

    private fun hasAnyPlacement(screen: ScreenReader.ScreenState): Boolean {
        for (piece in screen.pieces) {
            if (piece != null && piece.legalPlacements(screen.board).isNotEmpty()) {
                return true
            }
        }
        return false
    }

    private fun placeableNow(board: Long, move: Solver.Move, piece: Piece): Boolean {
        for (cell in piece.cells) {
            val row = move.row + cell.row
            val col = move.col + cell.col
            if (row !in 0 until Board.SIZE || col !in 0 until Board.SIZE) return false
            if (Board.isSet(board, row, col)) return false
        }
        return true
    }

    private fun drawComboChip(canvas: Canvas, cal: Calibration) {
        val active = combo.level > 1
        val multiplier = minOf(combo.level, 8)
        val title = if (active) "COMBO \u00D7$multiplier" else "NO COMBO"
        val remaining = (3 - combo.nonClearStreak).coerceIn(1, 3)
        val base = when {
            active && combo.nonClearStreak >= 2 -> "CLEAR NOW!"
            active -> "CLEAR IN $remaining"
            else -> "CLEAR TO START"
        }
        val planLines = result?.linesCleared ?: 0
        var subtitle = if (planLines > 0) "$base \u00B7 PLAN ${planLines}L" else base
        if (danger) subtitle += " \u00B7 TIGHT"

        bannerText.textSize = 30f
        bannerText.textAlign = Paint.Align.LEFT
        chipSubText.textAlign = Paint.Align.LEFT
        val titleWidth = bannerText.measureText(title)
        val subWidth = chipSubText.measureText(subtitle)
        val width = maxOf(titleWidth, subWidth) + 40f
        val left = cal.gridLeft + 4f
        val top = cal.gridTop - 108f
        val bottom = cal.gridTop - 16f
        val right = left + width
        val chip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = when {
                active && combo.nonClearStreak >= 2 -> Color.argb(235, 170, 36, 36)
                active && danger -> Color.argb(225, 150, 104, 24)
                active -> Color.argb(225, 34, 120, 72)
                danger -> Color.argb(215, 92, 64, 24)
                else -> Color.argb(210, 30, 34, 52)
            }
        }
        canvas.drawRoundRect(RectF(left, top, right, bottom), 18f, 18f, chip)
        canvas.drawText(title, left + 20f, top + 38f, bannerText)
        canvas.drawText(subtitle, left + 20f, bottom - 16f, chipSubText)
    }

    private fun drawBoardGhost(
        canvas: Canvas,
        cal: Calibration,
        cellW: Float,
        cellH: Float,
        move: Solver.Move,
        piece: Piece,
        order: Int,
        clears: Int
    ) {
        val primary = order == 0
        val alpha = when {
            clears > 0 -> 245
            primary -> 235
            else -> 140
        }
        val minCell = minOf(cellW, cellH)
        val ringWidth = minCell * if (primary || clears > 0) 0.26f else 0.18f
        ghost.strokeWidth = ringWidth
        ghost.color = withAlpha(accents[order % accents.size], alpha)

        for (cell in piece.cells) {
            val row = move.row + cell.row
            val col = move.col + cell.col
            val left = cal.gridLeft + col * cellW
            val top = cal.gridTop + row * cellH
            val inset = ringWidth / 2f + 3f
            val rect = RectF(
                left + inset,
                top + inset,
                left + cellW - inset,
                top + cellH - inset
            )
            canvas.drawRoundRect(rect, 12f, 12f, ghost)
        }

        edge.strokeWidth = if (primary || clears > 0) 3f else 2f
        edge.color = withAlpha(accents[order % accents.size], (alpha * 0.7f).toInt())
        for (cell in piece.cells) {
            val row = move.row + cell.row
            val col = move.col + cell.col
            val left = cal.gridLeft + col * cellW
            val top = cal.gridTop + row * cellH
            canvas.drawRoundRect(
                RectF(left + 2f, top + 2f, left + cellW - 2f, top + cellH - 2f),
                10f,
                10f,
                edge
            )
        }

        if (clears > 0) {
            clearRing.strokeWidth = 3f
            for (cell in piece.cells) {
                val row = move.row + cell.row
                val col = move.col + cell.col
                val left = cal.gridLeft + col * cellW
                val top = cal.gridTop + row * cellH
                canvas.drawRoundRect(
                    RectF(left + 1f, top + 1f, left + cellW - 1f, top + cellH - 1f),
                    12f,
                    12f,
                    clearRing
                )
            }
        }

        val anchorLeft = cal.gridLeft + move.col * cellW
        val anchorTop = cal.gridTop + move.row * cellH
        val badgeRadius = minOf(minCell * 0.26f, 18f)
        badge.color = withAlpha(accents[order % accents.size], if (primary || clears > 0) 250 else 200)
        canvas.drawCircle(anchorLeft, anchorTop, badgeRadius, badge)
        digit.textSize = badgeRadius * 1.4f
        digit.textAlign = Paint.Align.LEFT
        val text = (order + 1).toString()
        val textWidth = digit.measureText(text)
        canvas.drawText(
            text,
            anchorLeft - textWidth / 2f,
            anchorTop + digit.textSize * 0.36f,
            digit
        )

    }

    private fun drawTrayMark(
        canvas: Canvas,
        cal: Calibration,
        screen: ScreenReader.ScreenState,
        move: Solver.Move,
        order: Int
    ) {
        val view = screen.views.getOrNull(move.slotIndex)
        val slot = cal.slots.getOrNull(move.slotIndex) ?: return
        val color = withAlpha(accents[order % accents.size], if (order == 0) 240 else 160)
        trayOutline.color = color
        trayOutline.strokeWidth = if (order == 0) 4f else 2.5f

        if (view != null && view.cells.isNotEmpty()) {
            val half = (cal.cell * 0.42f * 0.62f).coerceAtLeast(10f)
            val left = view.cells.minOf { it.x } - half - 9f
            val right = view.cells.maxOf { it.x } + half + 9f
            val top = view.cells.minOf { it.y } - half - 9f
            val bottom = view.cells.maxOf { it.y } + half + 9f
            val gap = 10f
            canvas.drawLine(left + gap, top, right - gap, top, trayOutline)
            canvas.drawLine(left + gap, bottom, right - gap, bottom, trayOutline)
            canvas.drawLine(left, top + gap, left, bottom - gap, trayOutline)
            canvas.drawLine(right, top + gap, right, bottom - gap, trayOutline)
        }

        val trayCenterY = cal.slots.map { it.y }.average().toFloat()
        val bandBottom = trayCenterY + 1.8f * maxOf(cal.cell, cal.cellH)
        digit.textSize = 38f
        digitHalo.textSize = 38f
        digit.textAlign = Paint.Align.LEFT
        digitHalo.textAlign = Paint.Align.LEFT
        val x = slot.x - 14f
        val y = bandBottom + 48f
        val text = (order + 1).toString()
        canvas.drawText(text, x, y, digitHalo)
        canvas.drawText(text, x, y, digit)
    }

    private fun drawIssueMarks(
        canvas: Canvas,
        cal: Calibration,
        screen: ScreenReader.ScreenState
    ) {
        val trayCenterY = cal.slots.map { it.y }.average().toFloat()
        val bandBottom = trayCenterY + 1.8f * maxOf(cal.cell, cal.cellH)
        issue.textSize = 30f
        for (i in 0..2) {
            if (screen.issues.getOrNull(i) == null) continue
            val slot = cal.slots.getOrNull(i) ?: continue
            canvas.drawText("?", slot.x + 24f, bandBottom + 46f, issue)
        }
    }

    private fun drawBanner(canvas: Canvas, cal: Calibration, text: String) {
        bannerText.textSize = 40f
        bannerText.textAlign = Paint.Align.LEFT
        val textWidth = bannerText.measureText(text)
        val left = cal.gridLeft + (cal.cell * 4f) - textWidth / 2f - 24f
        val right = left + textWidth + 48f
        // Above the combo chip so the two never overlap.
        val top = cal.gridTop - 168f
        val bottom = cal.gridTop - 112f
        canvas.drawRoundRect(RectF(left, top, right, bottom), 16f, 16f, banner)
        val baseline = bottom - (bottom - top - bannerText.textSize) / 2f - 6f
        canvas.drawText(text, left + 24f, baseline, bannerText)
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        val clamped = alpha.coerceIn(0, 255)
        return Color.argb(clamped, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun attach() {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        try {
            windowManager.addView(this, params)
            Log.d(TAG, "Hint overlay attached")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach hint overlay", e)
        }
    }

    fun detach() {
        try {
            windowManager.removeView(this)
            Log.d(TAG, "Hint overlay detached")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Hint overlay already detached", e)
        }
    }

    companion object {
        private const val TAG = "BlastHint"
    }
}
