package io.github.medoledo.blasthint

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import io.github.medoledo.blasthint.solver.Board
import io.github.medoledo.blasthint.solver.Piece
import io.github.medoledo.blasthint.solver.PieceLibrary
import io.github.medoledo.blasthint.solver.Solver
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

class HintService : AccessibilityService() {

    private var windowManager: WindowManager? = null

    private var buttonView: TextView? = null
    private var menuView: LinearLayout? = null
    private var calibrationOverlay: CalibrationOverlay? = null
    private var debugOverlay: DebugOverlay? = null
    private var debugJob: Job? = null
    private var debugViewEnabled = false
    private var hintOverlay: HintOverlay? = null
    private var hintJob: Job? = null
    private var hintEnabled = false
    private var tuningOverlay: TuningOverlay? = null
    private var lastCaptureAt = 0L

    private var comboState = Solver.ComboState()
    private var lastHintIssue: String? = null
    private var confirmedHintSignature: String? = null
    private var stableHintReads = 0
    private var lastConfirmedBoard: Long? = null
    private var lastConfirmedPieces: List<Piece?>? = null
    private val settleDecider = HintSettleDecider()

    private var foregroundPackage: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val buttonParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.END
        x = 0
        y = 240
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        ScreenReader.Thresholds.load(this)
        addButton()
        Log.d(TAG, "Service connected, floating button added")
        val resumeHint = prefs().getBoolean(KEY_HINT_ENABLED, false)
        if (resumeHint && CalibrationStore.load(this) != null) {
            Log.d(TAG, "Resuming hint mode")
            startHintMode()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (pkg != foregroundPackage) {
            foregroundPackage = pkg
            // The combo is kept across app switches: the game itself keeps it
            // when you return, and resetting here lost real streaks.
            if (hintEnabled) {
                hintOverlay?.setVisible(pkg == GAME_PACKAGE)
            }
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "Service interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.d(TAG, "Service unbound")
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        Log.d(TAG, "Service destroyed")
        cleanup()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun prefs() = getSharedPreferences("blasthint_prefs", MODE_PRIVATE)

    private fun addButton() {
        if (buttonView != null) return
        val wm = windowManager ?: return
        buttonParams.x = prefs().getInt("button_x", buttonParams.x)
        buttonParams.y = prefs().getInt("button_y", buttonParams.y)
        val button = TextView(this).apply {
            text = LABEL_IDLE
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = roundedBackground(FILL, STROKE)
            setOnTouchListener(ButtonTouchListener())
        }
        buttonView = button
        try {
            wm.addView(button, buttonParams)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add floating button", e)
            buttonView = null
        }
    }

    private fun setStatus(label: String) {
        buttonView?.text = label
    }

    // ----- Hint mode -----

    private fun toggleHintFromButton() {
        if (hintEnabled) {
            stopHintMode()
            return
        }
        if (CalibrationStore.load(this) == null) {
            Log.d(TAG, "Hint requested without calibration; starting setup")
            setStatus(LABEL_CALIBRATING)
            onCalibrate()
            return
        }
        startHintMode()
    }

    private fun startHintMode() {
        if (hintEnabled) return
        val calibration = CalibrationStore.load(this)
        if (calibration == null) {
            setStatus(LABEL_CALIBRATING)
            return
        }
        hintEnabled = true
        prefs().edit().putBoolean(KEY_HINT_ENABLED, true).apply()
        if (hintOverlay == null) {
            val wm = windowManager ?: return
            hintOverlay = HintOverlay(this, wm).also { it.attach() }
        }
        hintOverlay?.setVisible(true)
        setStatus(LABEL_HINT)
        confirmedHintSignature = null
        settleDecider.reset()
        lastHintIssue = null
        stableHintReads = 0
        lastConfirmedBoard = null
        lastConfirmedPieces = null
        comboState = loadCombo()
        Log.d(TAG, "Hint mode started (combo=${comboState.level}/${comboState.nonClearStreak})")
        hintJob = serviceScope.launch {
            try {
                runHintLoop(calibration)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Hint loop crashed", e)
                hintJob = null
            }
        }
    }

    private fun stopHintMode() {
        if (!hintEnabled) return
        hintEnabled = false
        prefs().edit().putBoolean(KEY_HINT_ENABLED, false).apply()
        hintJob?.cancel()
        hintJob = null
        hintOverlay?.detach()
        hintOverlay = null
        setStatus(LABEL_IDLE)
        Log.d(TAG, "Hint mode stopped")
    }

    private suspend fun runHintLoop(calibration: Calibration) {
        while (currentCoroutineContext().isActive) {
            val state = readScreen(calibration)
            if (state == null || !isUsable(state)) {
                logHintIssue(state)
                delay(HINT_RETRY_MS)
                continue
            }
            lastHintIssue = null
            val signature = hintSignatureOf(state)
            when (
                settleDecider.decide(
                    state.board,
                    signature,
                    confirmedHintSignature,
                    lastConfirmedBoard
                )
            ) {
                HintSettleDecider.Action.KEEP -> stableHintReads++
                HintSettleDecider.Action.APPLY -> {
                    applyHintPlan(state, calibration, signature)
                    stableHintReads = 0
                }
                HintSettleDecider.Action.WATCH -> stableHintReads = 0
            }
            delay(if (stableHintReads >= 4) SLOW_HINT_REFRESH_MS else HINT_REFRESH_MS)
        }
    }

    private fun isUsable(state: ScreenReader.ScreenState?): Boolean =
        state != null && state.readablePieces > 0

    private suspend fun readScreen(calibration: Calibration): ScreenReader.ScreenState? {
        try {
            val frame = captureScreenshot() ?: return null
            return try {
                withContext(Dispatchers.Default) {
                    ScreenReader.read(frame, calibration)
                }
            } finally {
                frame.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Hint parse failed", e)
            return null
        }
    }

    private fun logHintIssue(state: ScreenReader.ScreenState?) {
        val description = "issues=${state?.issues} error=${state?.error}"
        if (description != lastHintIssue) {
            lastHintIssue = description
            Log.w(TAG, "Hint parse unusable: $description")
        }
    }

    private suspend fun applyHintPlan(
        state: ScreenReader.ScreenState,
        calibration: Calibration,
        signature: String
    ) {
        val previousBoard = lastConfirmedBoard
        if (state.board == 0L) {
            if (previousBoard != 0L) {
                comboState = Solver.ComboState()
            }
        } else if (previousBoard != null && previousBoard != state.board) {
            var lines = observedLinesForHint(
                previousBoard,
                lastConfirmedPieces,
                state.board
            )
            // If the exact-piece deduction is ambiguous but the board suddenly
            // lost a full line worth of blocks, treat it as a clear so a real
            // combo is not silently dropped.
            if (lines == 0) {
                val dropped = java.lang.Long.bitCount(previousBoard) -
                    java.lang.Long.bitCount(state.board)
                if (dropped >= CLEAR_MASS_DROP) {
                    lines = 1
                    Log.d(TAG, "Assuming a clear from filled-cell drop=$dropped")
                }
            }
            comboState = comboState.afterClearedLines(lines)
            Log.d(
                TAG,
                "Hint observed move: lines=$lines " +
                    "combo=${comboState.level}/${comboState.nonClearStreak}"
            )
        }
        lastConfirmedBoard = state.board
        lastConfirmedPieces = state.pieces.toList()
        saveCombo()

        val analysis = withContext(Dispatchers.Default) {
            val stats = PieceLibrary.evaluateFuture(state.board)
            val danger = !stats.fits3x3 || stats.totalOptions < DANGER_OPTIONS
            val budget = if (danger) DANGER_SOLVE_MS else HINT_SOLVE_MS
            Triple(
                Solver.solve(state.board, state.pieces, comboState, budget),
                danger,
                stats
            )
        }
        val result = analysis.first
        val danger = analysis.second
        hintOverlay?.update(result, state, calibration, comboState, danger)
        confirmedHintSignature = signature
        Log.d(
            TAG,
            "Hint plan updated: ${result?.moves} " +
                "combo=${comboState.level}/${comboState.nonClearStreak} " +
                "filled=${state.debug.filled} pitch=${state.debug.pitch} " +
                "danger=$danger placeable=${analysis.third.placeableShapes}/" +
                "${analysis.third.totalOptions}"
        )
        Log.d(
            TAG,
            "Hint board:\n" + boardAsRows(state.board) +
                " pieces=${state.pieces.map { it?.let { p -> "${p.rows}x${p.cols}${p.cells}" } }}" +
                " issues=${state.issues}"
        )
        if (result != null) {
            var simulated = state.board
            for (move in result.moves) {
                val planned = state.pieces.getOrNull(move.slotIndex)
                if (planned == null) {
                    Log.e(TAG, "Plan uses empty slot ${move.slotIndex}")
                    break
                }
                val mask = planned.maskAt(move.row, move.col)
                if ((mask and simulated) != 0L) {
                    Log.e(
                        TAG,
                        "ILLEGAL planned move $move on\n" + boardAsRows(simulated)
                    )
                    break
                }
                simulated = Board.place(simulated, mask).board
            }
        }
    }

    private fun loadCombo(): Solver.ComboState {
        val prefs = prefs()
        return Solver.ComboState(
            level = prefs.getInt(KEY_COMBO_LEVEL, 1).coerceAtLeast(1),
            nonClearStreak = prefs.getInt(KEY_COMBO_STREAK, 0).coerceIn(0, 2)
        )
    }

    private fun saveCombo() {
        prefs().edit()
            .putInt(KEY_COMBO_LEVEL, comboState.level)
            .putInt(KEY_COMBO_STREAK, comboState.nonClearStreak)
            .apply()
    }

    /**
     * Derives the line clears of a user move from the observed board change:
     * the placed piece is one of the previous tray pieces and its anchor is
     * the one that reproduces the new board exactly.
     */
    private fun observedLinesForHint(
        preBoard: Long,
        prePieces: List<Piece?>?,
        postBoard: Long
    ): Int = MoveObserver.observedLines(
        preBoard,
        postBoard,
        prePieces?.filterNotNull() ?: emptyList()
    )

    private fun traySignatureOf(pieces: List<Piece?>): String =
        pieces.joinToString("|") { piece ->
            piece?.let { "${it.rows}x${it.cols}:${it.cells}" } ?: "-"
        }

    private fun hintSignatureOf(state: ScreenReader.ScreenState): String =
        "${state.board}|" + traySignatureOf(state.pieces)

    private fun boardAsRows(board: Long): String {
        val builder = StringBuilder()
        for (row in 0 until Board.SIZE) {
            for (col in 0 until Board.SIZE) {
                builder.append(if (Board.isSet(board, row, col)) 'X' else '.')
            }
            builder.append('\n')
        }
        return builder.toString()
    }

    private fun dumpDiagnostics(
        source: String,
        state: ScreenReader.ScreenState,
        calibration: Calibration,
        result: Solver.Result?
    ) {
        runCatching {
            val dir = getExternalFilesDir(null) ?: filesDir
            val file = File(dir, "blasthint_last_parse.txt")
            val text = buildString {
                appendLine("source=$source time=${System.currentTimeMillis()}")
                appendLine("calibration=$calibration")
                appendLine(
                    "filled=${state.debug.filled} pitch=${state.debug.pitch} " +
                        "bg=#%06X".format(state.debug.background)
                )
                appendLine("board:")
                append(boardAsRows(state.board))
                appendLine(
                    "pieces=" + state.pieces.map { p ->
                        p?.let { "${it.rows}x${it.cols}:${it.cells}" } ?: "-"
                    }
                )
                appendLine("issues=${state.issues}")
                appendLine("combo=$comboState")
                appendLine("plan=${result?.moves}")
                appendLine("linesByMove=${result?.linesByMove}")
            }
            file.writeText(text)
        }.onFailure { Log.w(TAG, "Diagnostics dump failed", it) }
    }

    // ----- Floating menu -----

    private fun toggleMenu() {
        if (menuView != null) {
            hideMenu()
            return
        }
        val wm = windowManager ?: return
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBackground(FILL, STROKE)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val items: List<Pair<String, () -> Unit>> = listOf(
            "Calibrate" to { onCalibrate() },
            "Threshold tuning" to { onTune() },
            "Toggle debug view" to { onToggleDebugView() },
            "Close" to { hideMenu() }
        )
        for ((label, action) in items) {
            val item = TextView(this).apply {
                text = label
                textSize = 15f
                setTextColor(Color.WHITE)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                setOnClickListener { action() }
            }
            menu.addView(item)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = buttonParams.x
            y = buttonParams.y + dp(64)
        }
        menuView = menu
        try {
            wm.addView(menu, params)
            Log.d(TAG, "Menu shown")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show menu", e)
            menuView = null
        }
    }

    private fun hideMenu() {
        val menu = menuView ?: return
        menuView = null
        try {
            windowManager?.removeView(menu)
            Log.d(TAG, "Menu hidden")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Menu was already detached", e)
        }
    }

    private fun onCalibrate() {
        hideMenu()
        if (tuningOverlay != null) {
            tuningOverlay?.dismiss()
            tuningOverlay = null
        }
        stopHintMode()
        if (calibrationOverlay != null) return
        Log.d(TAG, "Starting calibration")
        setStatus(LABEL_CALIBRATING)
        val overlay = CalibrationOverlay(
            service = this,
            onCompleted = { calibration ->
                calibrationOverlay = null
                setStatus(LABEL_IDLE)
                Log.d(TAG, "Calibration completed: $calibration")
            },
            onCancelled = {
                calibrationOverlay = null
                setStatus(LABEL_IDLE)
                Log.d(TAG, "Calibration cancelled")
            }
        )
        calibrationOverlay = overlay
        overlay.show()
    }

    private fun onTune() {
        hideMenu()
        val existing = tuningOverlay
        if (existing != null) {
            existing.dismiss()
            tuningOverlay = null
            setStatus(LABEL_IDLE)
            return
        }
        stopHintMode()
        setStatus(LABEL_TUNING)
        val wm = windowManager ?: return
        if (!debugViewEnabled) {
            debugViewEnabled = true
            if (debugOverlay == null) debugOverlay = DebugOverlay(this, wm)
            debugOverlay?.show()
            startDebugLoop()
        }
        tuningOverlay = TuningOverlay(this, wm) {
            tuningOverlay = null
            setStatus(LABEL_IDLE)
        }.also { it.show() }
    }

    private fun onToggleDebugView() {
        hideMenu()
        if (!debugViewEnabled && CalibrationStore.load(this) == null) {
            Log.d(TAG, "Debug view refused: not calibrated")
            return
        }
        debugViewEnabled = !debugViewEnabled
        if (debugViewEnabled) {
            val wm = windowManager ?: return
            if (debugOverlay == null) debugOverlay = DebugOverlay(this, wm)
            debugOverlay?.show()
            Log.d(TAG, "Debug view enabled")
            startDebugLoop()
        } else {
            Log.d(TAG, "Debug view disabled")
            stopDebugLoop()
            debugOverlay?.hide()
            debugOverlay = null
        }
    }

    private fun startDebugLoop() {
        debugJob?.cancel()
        debugJob = serviceScope.launch {
            while (isActive) {
                val bitmap = captureScreenshot()
                if (bitmap != null) {
                    try {
                        val calibration = CalibrationStore.load(this@HintService)
                        if (calibration != null) {
                            val state = withContext(Dispatchers.Default) {
                                ScreenReader.read(bitmap, calibration)
                            }
                            debugOverlay?.update(state, calibration)
                            dumpDiagnostics("debug", state, calibration, null)
                            Log.d(
                                TAG,
                                "Debug parse: board=${state.board} pieces=${state.pieces} " +
                                    "issues=${state.issues} pitch=${state.debug.pitch}"
                            )
                        }
                    } finally {
                        bitmap.recycle()
                    }
                }
                delay(DEBUG_REFRESH_MS)
            }
        }
    }

    private fun stopDebugLoop() {
        debugJob?.cancel()
        debugJob = null
    }

    private suspend fun captureScreenshot(): Bitmap? {
        val sinceLast = SystemClock.elapsedRealtime() - lastCaptureAt
        if (sinceLast < MIN_CAPTURE_INTERVAL_MS) {
            delay(MIN_CAPTURE_INTERVAL_MS - sinceLast)
        }
        val hidden = hideForCapture()
        try {
            if (hidden) delay(CAPTURE_HIDE_MS)
            val result = withTimeoutOrNull(CAPTURE_TIMEOUT_MS) {
                suspendCancellableCoroutine<Bitmap?> { continuation ->
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(result: ScreenshotResult) {
                                lastCaptureAt = SystemClock.elapsedRealtime()
                                val bitmap = try {
                                    val hardware = Bitmap.wrapHardwareBuffer(
                                        result.hardwareBuffer,
                                        result.colorSpace
                                    )
                                    hardware?.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    result.hardwareBuffer.close()
                                }
                                if (continuation.isActive) continuation.resume(bitmap)
                            }

                            override fun onFailure(errorCode: Int) {
                                lastCaptureAt = SystemClock.elapsedRealtime()
                                Log.w(TAG, "Screenshot failed with code $errorCode")
                                if (continuation.isActive) continuation.resume(null)
                            }
                        }
                    )
                }
            }
            if (result == null) Log.w(TAG, "Screenshot timed out")
            return result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Screenshot error", e)
            return null
        } finally {
            restoreAfterCapture(hidden)
        }
    }

    private fun hideForCapture(): Boolean {
        var hidden = false
        if (menuView?.visibility == View.VISIBLE) {
            menuView?.visibility = View.INVISIBLE
            hidden = true
        }
        if (debugViewEnabled) {
            debugOverlay?.setVisible(false)
            hidden = true
        }
        if (tuningOverlay != null) {
            tuningOverlay?.setVisible(false)
            hidden = true
        }
        return hidden
    }

    private fun restoreAfterCapture(hidden: Boolean) {
        if (!hidden) return
        menuView?.visibility = View.VISIBLE
        if (debugViewEnabled) debugOverlay?.setVisible(true)
        tuningOverlay?.setVisible(true)
    }

    private fun cleanup() {
        stopDebugLoop()
        debugViewEnabled = false
        debugOverlay?.hide()
        debugOverlay = null
        hintJob?.cancel()
        hintJob = null
        hintEnabled = false
        hintOverlay?.detach()
        hintOverlay = null
        calibrationOverlay?.dismiss()
        calibrationOverlay = null
        tuningOverlay?.dismiss()
        tuningOverlay = null
        hideMenu()
        val button = buttonView ?: return
        buttonView = null
        try {
            windowManager?.removeView(button)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Button was already detached", e)
        }
        handler.removeCallbacksAndMessages(null)
    }

    private inner class ButtonTouchListener : View.OnTouchListener {
        private val touchSlop = ViewConfiguration.get(this@HintService).scaledTouchSlop
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false
        private var longPressed = false
        private val longPress = Runnable {
            if (!dragging && !longPressed) {
                longPressed = true
                Log.d(TAG, "Long press")
                toggleMenu()
            }
        }

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = buttonParams.x
                    startY = buttonParams.y
                    dragging = false
                    longPressed = false
                    handler.postDelayed(longPress, LONG_PRESS_MS)
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        handler.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        buttonParams.x = startX - dx.roundToInt()
                        buttonParams.y = startY + dy.roundToInt()
                        windowManager?.updateViewLayout(v, buttonParams)
                    }
                }

                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) {
                        prefs().edit()
                            .putInt("button_x", buttonParams.x)
                            .putInt("button_y", buttonParams.y)
                            .apply()
                    }
                    if (!dragging && !longPressed) {
                        toggleHintFromButton()
                    }
                }

                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
            }
            return true
        }
    }

    private fun roundedBackground(fill: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val TAG = "BlastHint"
        private const val GAME_PACKAGE = "com.block.juggle"
        private const val KEY_HINT_ENABLED = "hint_enabled"
        private const val KEY_COMBO_LEVEL = "combo_level"
        private const val KEY_COMBO_STREAK = "combo_streak"

        private const val LABEL_IDLE = "HINT OFF"
        private const val LABEL_HINT = "HINT ON"
        private const val LABEL_CALIBRATING = "CALIBRATE"
        private const val LABEL_TUNING = "TUNING"

        private const val LONG_PRESS_MS = 550L
        private const val MIN_CAPTURE_INTERVAL_MS = 250L
        private const val CAPTURE_HIDE_MS = 60L
        private const val CAPTURE_TIMEOUT_MS = 3000L
        private const val DEBUG_REFRESH_MS = 700L
        private const val HINT_REFRESH_MS = 300L
        private const val SLOW_HINT_REFRESH_MS = 650L
        private const val CLEAR_MASS_DROP = 8
        private const val HINT_RETRY_MS = 500L
        private const val HINT_SOLVE_MS = 300L
        private const val DANGER_SOLVE_MS = 600L
        private const val DANGER_OPTIONS = 25

        private val FILL = Color.parseColor("#1E2433")
        private val STROKE = Color.parseColor("#5C6BC0")
    }
}