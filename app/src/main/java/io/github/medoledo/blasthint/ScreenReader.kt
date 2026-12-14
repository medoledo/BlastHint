package io.github.medoledo.blasthint

import android.content.Context
import android.graphics.Bitmap
import io.github.medoledo.blasthint.solver.Board
import io.github.medoledo.blasthint.solver.Piece
import io.github.medoledo.blasthint.solver.PieceLibrary
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ScreenReader {

    object Thresholds {
        @Volatile var vMin: Float = 0.55f
        @Volatile var sMin: Float = 0.15f
        @Volatile var backgroundDistance: Int = 85
        @Volatile var brightFraction: Float = 0.5f

        private const val PREFS = "blasthint_prefs"
        private const val KEY_V = "tune_v_min"
        private const val KEY_S = "tune_s_min"
        private const val KEY_BG = "tune_bg_distance"
        private const val KEY_FRAC = "tune_bright_fraction"

        fun load(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            vMin = prefs.getFloat(KEY_V, vMin)
            sMin = prefs.getFloat(KEY_S, sMin)
            backgroundDistance = prefs.getInt(KEY_BG, backgroundDistance)
            brightFraction = prefs.getFloat(KEY_FRAC, brightFraction)
        }

        fun save(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putFloat(KEY_V, vMin)
                .putFloat(KEY_S, sMin)
                .putInt(KEY_BG, backgroundDistance)
                .putFloat(KEY_FRAC, brightFraction)
                .apply()
        }

        fun reset() {
            vMin = 0.55f
            sMin = 0.15f
            backgroundDistance = 85
            brightFraction = 0.5f
        }

        fun relaxedBackgroundDistance(): Int =
            (backgroundDistance - 30).coerceAtLeast(40)
    }

    private const val RELAXED_V_MIN = 0.40f
    private const val RELAXED_S_MIN = 0.40f
    private const val TRAY_PITCH_FALLBACK = 0.42f
    private const val MIN_TRAY_PITCH_RATIO = 0.28f
    private const val MAX_TRAY_PITCH_RATIO = 0.58f
    private const val TRAY_BAND_CELLS = 1.8f
    private const val TRAY_WINDOW_RADIUS = 2.8f
    private const val MASK_STEP = 2
    private const val MIN_COMPONENT_AREA = 25
    private const val TRAY_GRID_RADIUS = 2
    private const val TRAY_PARITY_OFFSETS = 3
    private const val SIZE_SCORE = 1000

    data class PieceView(
        val piece: Piece,
        val cells: List<CellPixel>,
        val centerX: Float,
        val centerY: Float
    ) {
        data class CellPixel(val row: Int, val col: Int, val x: Float, val y: Float)
    }

    data class DebugInfo(
        val background: Int = 0,
        val pitch: Float = 0f,
        val filled: Int = 0
    )

    data class ScreenState(
        val board: Long,
        val pieces: List<Piece?>,
        val views: List<PieceView?> = listOf(null, null, null),
        val issues: List<String?> = listOf(null, null, null),
        val error: String? = null,
        val debug: DebugInfo = DebugInfo()
    ) {
        val readablePieces: Int get() = pieces.count { it != null }
    }

    private sealed class PieceRead {
        class Ok(val piece: Piece, val view: PieceView) : PieceRead()
        object Empty : PieceRead()
        class Unreadable(val reason: String) : PieceRead()
    }

    private data class TrayGeometry(
        val background: IntArray,
        val pitch: Float
    )

    private data class TrayScan(
        val reads: List<PieceRead>,
        val pitch: Float,
        val background: IntArray
    )

    private data class FaceBox(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val relaxed: Boolean
    )

    private data class GridSample(
        val row: Int,
        val col: Int,
        val x: Float,
        val y: Float,
        val distance: Int
    )

    private data class GridCandidate(
        val piece: Piece,
        val view: PieceView,
        val score: Int
    )

    fun read(bitmap: Bitmap, calibration: Calibration): ScreenState {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        return readPixels(pixels, width, height, calibration)
    }

    /** Pure pixel entry point, testable on the JVM with synthetic frames. */
    fun readPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        calibration: Calibration
    ): ScreenState {
        val boardBackground =
            estimateBoardBackground(pixels, width, height, calibration)
        val board = readBoard(pixels, width, height, calibration, boardBackground)
        val tray = scanTray(pixels, width, height, calibration)

        val pieces = mutableListOf<Piece?>()
        val views = mutableListOf<PieceView?>()
        val issues = mutableListOf<String?>()
        var error: String? = null

        for (read in tray.reads) {
            when (read) {
                is PieceRead.Ok -> {
                    pieces.add(read.piece)
                    views.add(read.view)
                    issues.add(null)
                }
                PieceRead.Empty -> {
                    pieces.add(null)
                    views.add(null)
                    issues.add(null)
                }
                is PieceRead.Unreadable -> {
                    pieces.add(null)
                    views.add(null)
                    issues.add(read.reason)
                    if (error == null) error = read.reason
                }
            }
        }

        return ScreenState(
            board = board,
            pieces = pieces,
            views = views,
            issues = issues,
            error = error,
            debug = DebugInfo(
                background = packRgb(tray.background),
                pitch = tray.pitch,
                filled = java.lang.Long.bitCount(board)
            )
        )
    }

    private fun readBoard(
        pixels: IntArray,
        width: Int,
        height: Int,
        calibration: Calibration,
        background: IntArray
    ): Long {
        var board = Board.EMPTY
        for (row in 0 until Board.SIZE) {
            for (col in 0 until Board.SIZE) {
                val x = calibration.gridLeft + (col + 0.5f) * calibration.cell
                val y = calibration.gridTop + (row + 0.5f) * calibration.cellH
                if (patchFilled(pixels, width, height, x, y, background)) {
                    board = Board.set(board, row, col)
                }
            }
        }
        return board
    }

    /**
     * Board background is the darkest cluster of sampled cell centers and grid
     * intersections. On a dense board most intersections are covered by block
     * corners, so a plain intersection median becomes a block color and empty
     * navy cells turn into false positives. The darkest quartile is the empty
     * cell color on every theme seen so far.
     */
    private fun estimateBoardBackground(
        pixels: IntArray,
        width: Int,
        height: Int,
        calibration: Calibration
    ): IntArray {
        val samples = mutableListOf<IntArray>()

        for (row in 1 until Board.SIZE) {
            for (col in 1 until Board.SIZE) {
                val x = (calibration.gridLeft + col * calibration.cell).roundToInt()
                val y = (calibration.gridTop + row * calibration.cellH).roundToInt()
                if (x in 0 until width && y in 0 until height) {
                    samples.add(averageColor(pixels, width, height, x, y))
                }
            }
        }
        for (row in 0 until Board.SIZE) {
            for (col in 0 until Board.SIZE) {
                val x = (calibration.gridLeft + (col + 0.5f) * calibration.cell).roundToInt()
                val y = (calibration.gridTop + (row + 0.5f) * calibration.cellH).roundToInt()
                if (x in 0 until width && y in 0 until height) {
                    samples.add(averageColor(pixels, width, height, x, y))
                }
            }
        }

        val darkest = samples.sortedBy { luma(it) }
            .take(maxOf(8, samples.size / 4))
        return medianColor(darkest)
    }

    private fun scanTray(
        pixels: IntArray,
        width: Int,
        height: Int,
        calibration: Calibration
    ): TrayScan {
        val geometry = trayGeometry(pixels, width, height, calibration)
        val reads = calibration.slots.map { slot ->
            readSlot(
                pixels, width, height,
                slot.x, slot.y,
                geometry.pitch, geometry.background
            )
        }
        return TrayScan(reads, geometry.pitch, geometry.background)
    }

    private fun trayGeometry(
        pixels: IntArray,
        width: Int,
        height: Int,
        calibration: Calibration
    ): TrayGeometry {
        val trayCenterY = calibration.slots.map { it.y }.average().toFloat()
        val bandHalf = TRAY_BAND_CELLS * max(calibration.cell, calibration.cellH)

        val left = (calibration.gridLeft - 0.5f * calibration.cell)
            .roundToInt()
            .coerceIn(0, width - 1)
        val right = (calibration.gridRight + 0.5f * calibration.cell)
            .roundToInt()
            .coerceIn(0, width - 1)
        val top = (trayCenterY - bandHalf).roundToInt().coerceIn(0, height - 1)
        val bottom = (trayCenterY + bandHalf).roundToInt().coerceIn(0, height - 1)

        val background =
            estimateBackground(pixels, width, height, left, right, top, bottom)
        return TrayGeometry(background, trayPitch(calibration))
    }

    private fun trayPitch(calibration: Calibration): Float {
        val cell = calibration.cell
        val minPitch = cell * MIN_TRAY_PITCH_RATIO
        val maxPitch = cell * MAX_TRAY_PITCH_RATIO
        val calibrated = calibration.miniCell
        return when {
            calibrated in minPitch..maxPitch -> calibrated
            else -> cell * TRAY_PITCH_FALLBACK
        }
    }

    /**
     * Reconstructs one tray slot.
     *
     * Primary method: find the bounding box of the piece's face pixels and use
     * its extent / calibrated pitch to count the block grid. This is what
     * prevents a 1x4 bar being read as a 1x5 line: the extra grid point would
     * land on the bar's seam/glow, not on a block center.
     *
     * Fallback: the older parity-grid sampling, used only when the bounding
     * box does not produce a known shape.
     */
    private fun readSlot(
        pixels: IntArray,
        width: Int,
        height: Int,
        centerX: Float,
        centerY: Float,
        pitch: Float,
        background: IntArray
    ): PieceRead {
        val relaxedBox = faceBox(
            pixels, width, height, centerX, centerY, pitch, background, true
        )
        val strictBox = faceBox(
            pixels, width, height, centerX, centerY, pitch, background, false
        )

        val boxes = listOfNotNull(relaxedBox, strictBox)
        if (boxes.isEmpty()) return PieceRead.Empty

        for (box in boxes) {
            val read = buildPieceFromBox(
                box, pixels, width, height, pitch, background
            )
            if (read != null) return read
        }

        // Last resort: the parity grid.
        val strict = readSlotParityGrid(
            pixels, width, height,
            centerX, centerY, pitch, background,
            Thresholds.vMin, Thresholds.sMin, Thresholds.backgroundDistance
        )
        if (strict is PieceRead.Ok) return strict

        val relaxed = readSlotParityGrid(
            pixels, width, height,
            centerX, centerY, pitch, background,
            RELAXED_V_MIN, RELAXED_S_MIN,
            Thresholds.relaxedBackgroundDistance()
        )
        if (relaxed is PieceRead.Ok) return relaxed

        val largest = boxes.maxOf { max(it.right - it.left, it.bottom - it.top) }
        return if (largest < pitch * 0.55f) {
            PieceRead.Empty
        } else {
            PieceRead.Unreadable("unknown shape")
        }
    }

    private fun faceBox(
        pixels: IntArray,
        width: Int,
        height: Int,
        centerX: Float,
        centerY: Float,
        pitch: Float,
        background: IntArray,
        relaxed: Boolean
    ): FaceBox? {
        val radius = (pitch * TRAY_WINDOW_RADIUS).roundToInt()
        val left = max(0, (centerX - radius).roundToInt())
        val right = min(width - 1, (centerX + radius).roundToInt())
        val top = max(0, (centerY - radius).roundToInt())
        val bottom = min(height - 1, (centerY + radius).roundToInt())
        if (right <= left || bottom <= top) return null

        val cols = (right - left) / MASK_STEP + 1
        val rows = (bottom - top) / MASK_STEP + 1
        val mask = BooleanArray(cols * rows)

        val vLimit = if (relaxed) RELAXED_V_MIN - 0.08f else Thresholds.vMin - 0.08f
        val sLimit = if (relaxed) RELAXED_S_MIN - 0.05f else Thresholds.sMin - 0.05f
        val bgLimit = if (relaxed) {
            Thresholds.relaxedBackgroundDistance()
        } else {
            Thresholds.backgroundDistance
        }

        for (r in 0 until rows) {
            val y = top + r * MASK_STEP
            for (c in 0 until cols) {
                val x = left + c * MASK_STEP
                val color = pixels[y * width + x]
                val red = (color shr 16) and 0xFF
                val green = (color shr 8) and 0xFF
                val blue = color and 0xFF
                val maxChannel = maxOf(red, green, blue)
                val minChannel = minOf(red, green, blue)
                val value = maxChannel / 255f
                val saturation =
                    if (maxChannel == 0) 0f else (maxChannel - minChannel) / maxChannel.toFloat()
                val distance = abs(red - background[0]) +
                    abs(green - background[1]) +
                    abs(blue - background[2])
                mask[r * cols + c] =
                    value > vLimit && saturation > sLimit && distance >= bgLimit
            }
        }

        val visited = BooleanArray(mask.size)
        val queue = ArrayDeque<Int>()
        var found = false
        var unionLeft = Int.MAX_VALUE
        var unionTop = Int.MAX_VALUE
        var unionRight = Int.MIN_VALUE
        var unionBottom = Int.MIN_VALUE

        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var area = 0
            var minC = Int.MAX_VALUE
            var maxC = Int.MIN_VALUE
            var minR = Int.MAX_VALUE
            var maxR = Int.MIN_VALUE
            queue.clear()
            queue.add(start)
            visited[start] = true
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val r = index / cols
                val c = index % cols
                area++
                if (c < minC) minC = c
                if (c > maxC) maxC = c
                if (r < minR) minR = r
                if (r > maxR) maxR = r
                if (r > 0) {
                    val n = (r - 1) * cols + c
                    if (mask[n] && !visited[n]) {
                        visited[n] = true
                        queue.add(n)
                    }
                }
                if (r < rows - 1) {
                    val n = (r + 1) * cols + c
                    if (mask[n] && !visited[n]) {
                        visited[n] = true
                        queue.add(n)
                    }
                }
                if (c > 0) {
                    val n = r * cols + c - 1
                    if (mask[n] && !visited[n]) {
                        visited[n] = true
                        queue.add(n)
                    }
                }
                if (c < cols - 1) {
                    val n = r * cols + c + 1
                    if (mask[n] && !visited[n]) {
                        visited[n] = true
                        queue.add(n)
                    }
                }
            }
            if (area < MIN_COMPONENT_AREA) continue
            found = true
            if (minC < unionLeft) unionLeft = minC
            if (maxC > unionRight) unionRight = maxC
            if (minR < unionTop) unionTop = minR
            if (maxR > unionBottom) unionBottom = maxR
        }

        if (!found) return null
        return FaceBox(
            left = left + unionLeft * MASK_STEP.toFloat(),
            top = top + unionTop * MASK_STEP.toFloat(),
            right = left + unionRight * MASK_STEP.toFloat(),
            bottom = top + unionBottom * MASK_STEP.toFloat(),
            relaxed = relaxed
        )
    }

    private fun buildPieceFromBox(
        box: FaceBox,
        pixels: IntArray,
        width: Int,
        height: Int,
        pitch: Float,
        background: IntArray
    ): PieceRead.Ok? {
        val boxWidth = box.right - box.left
        val boxHeight = box.bottom - box.top
        if (boxWidth <= 0f || boxHeight <= 0f) return null

        // Face extent is (cells-1)*pitch + faceSize, with a little glow. On
        // this game that rounds cleanly with plain extent/pitch: a 1x4 bar
        // (250-252 px) is 4, a 1x5 (about 300 px) is 5.
        val estimatedCols = (boxWidth / pitch).roundToInt().coerceIn(1, 5)
        val estimatedRows = (boxHeight / pitch).roundToInt().coerceIn(1, 5)
        val centerX = (box.left + box.right) / 2f
        val centerY = (box.top + box.bottom) / 2f

        val vMin = if (box.relaxed) RELAXED_V_MIN else Thresholds.vMin
        val sMin = if (box.relaxed) RELAXED_S_MIN else Thresholds.sMin
        val bgLimit = if (box.relaxed) {
            Thresholds.relaxedBackgroundDistance()
        } else {
            Thresholds.backgroundDistance
        }

        val candidates = mutableListOf(estimatedRows to estimatedCols)
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val r = (estimatedRows + dr).coerceIn(1, 5)
                val c = (estimatedCols + dc).coerceIn(1, 5)
                val candidate = r to c
                if (!candidates.contains(candidate)) candidates.add(candidate)
            }
        }

        for ((rows, cols) in candidates) {
            val startX = centerX - (cols - 1) * pitch / 2f
            val startY = centerY - (rows - 1) * pitch / 2f
            val cells = mutableListOf<Piece.Cell>()
            val samples = mutableListOf<GridSample>()

            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    val x = startX + col * pitch
                    val y = startY + row * pitch
                    if (x < 0f || y < 0f || x >= width || y >= height) continue
                    val distance = distanceFromBackground(
                        pixels, width, height, x, y, background
                    )
                    if (distance < bgLimit) continue
                    if (!patchBright(pixels, width, height, x, y, vMin, sMin)) continue
                    cells.add(Piece.Cell(row, col))
                    samples.add(GridSample(row, col, x, y, distance))
                }
            }
            if (cells.isEmpty()) continue

            val minRow = cells.minOf { it.row }
            val minCol = cells.minOf { it.col }
            val normalized = cells.map {
                Piece.Cell(it.row - minRow, it.col - minCol)
            }.distinctBy { it.row to it.col }

            val piece = PieceLibrary.find(normalized) ?: continue
            val cellPixels = samples.map {
                PieceView.CellPixel(
                    it.row - minRow,
                    it.col - minCol,
                    it.x,
                    it.y
                )
            }.distinctBy { it.row to it.col }
            val view = PieceView(
                piece,
                cellPixels,
                cellPixels.map { it.x }.average().toFloat(),
                cellPixels.map { it.y }.average().toFloat()
            )
            return PieceRead.Ok(piece, view)
        }
        return null
    }

    private fun readSlotParityGrid(
        pixels: IntArray,
        width: Int,
        height: Int,
        centerX: Float,
        centerY: Float,
        pitch: Float,
        background: IntArray,
        vMin: Float,
        sMin: Float,
        backgroundDistance: Int
    ): PieceRead {
        var best: GridCandidate? = null
        var maxFilled = 0
        var sawFace = false

        for (offsetY in 0 until TRAY_PARITY_OFFSETS) {
            val oy = (offsetY - 1) * 0.5f
            for (offsetX in 0 until TRAY_PARITY_OFFSETS) {
                val ox = (offsetX - 1) * 0.5f
                val samples = mutableListOf<GridSample>()
                for (row in -TRAY_GRID_RADIUS..TRAY_GRID_RADIUS) {
                    for (col in -TRAY_GRID_RADIUS..TRAY_GRID_RADIUS) {
                        val x = centerX + (col + ox) * pitch
                        val y = centerY + (row + oy) * pitch
                        if (x < 0f || y < 0f || x >= width || y >= height) continue
                        val distance = distanceFromBackground(
                            pixels, width, height, x, y, background
                        )
                        if (distance < backgroundDistance) continue
                        if (!patchBright(pixels, width, height, x, y, vMin, sMin)) continue
                        sawFace = true
                        samples.add(GridSample(row, col, x, y, distance))
                    }
                }
                if (samples.isEmpty()) continue
                maxFilled = max(maxFilled, samples.size)

                val minRow = samples.minOf { it.row }
                val minCol = samples.minOf { it.col }
                val cells = samples.map {
                    Piece.Cell(it.row - minRow, it.col - minCol)
                }.distinctBy { it.row to it.col }

                val piece = PieceLibrary.find(cells) ?: continue
                val confidence = samples.sumOf { it.distance }
                val score = piece.size * SIZE_SCORE + confidence
                if (best == null || score > best.score) {
                    val cellPixels = samples.map {
                        PieceView.CellPixel(
                            it.row - minRow,
                            it.col - minCol,
                            it.x,
                            it.y
                        )
                    }.distinctBy { it.row to it.col }
                    val view = PieceView(
                        piece,
                        cellPixels,
                        cellPixels.map { it.x }.average().toFloat(),
                        cellPixels.map { it.y }.average().toFloat()
                    )
                    best = GridCandidate(piece, view, score)
                }
            }
        }

        val chosen = best
        return when {
            chosen != null -> PieceRead.Ok(chosen.piece, chosen.view)
            !sawFace -> PieceRead.Empty
            maxFilled >= 2 -> PieceRead.Unreadable("unknown shape")
            else -> PieceRead.Empty
        }
    }

    /** Median RGB of eight patches around the band, away from the pieces. */
    private fun estimateBackground(
        pixels: IntArray,
        width: Int,
        height: Int,
        left: Int,
        right: Int,
        top: Int,
        bottom: Int
    ): IntArray {
        val inset = 6
        val midX = (left + right) / 2
        val midY = (top + bottom) / 2
        val points = listOf(
            left + inset to top + inset,
            right - inset to top + inset,
            left + inset to bottom - inset,
            right - inset to bottom - inset,
            midX to top + inset,
            midX to bottom - inset,
            left + inset to midY,
            right - inset to midY
        )
        val samples = points.map { (x, y) ->
            averageColor(pixels, width, height, x, y)
        }
        return medianColor(samples)
    }

    private fun averageColor(
        pixels: IntArray,
        width: Int,
        height: Int,
        x: Int,
        y: Int
    ): IntArray {
        var red = 0
        var green = 0
        var blue = 0
        var count = 0
        for (dy in -2..2) {
            val py = y + dy
            if (py < 0 || py >= height) continue
            val rowOffset = py * width
            for (dx in -2..2) {
                val px = x + dx
                if (px < 0 || px >= width) continue
                val color = pixels[rowOffset + px]
                red += (color shr 16) and 0xFF
                green += (color shr 8) and 0xFF
                blue += color and 0xFF
                count++
            }
        }
        if (count == 0) return intArrayOf(0, 0, 0)
        return intArrayOf(red / count, green / count, blue / count)
    }

    private fun medianColor(samples: List<IntArray>): IntArray {
        if (samples.isEmpty()) return intArrayOf(0, 0, 0)
        fun median(channel: Int): Int {
            val values = samples.map { it[channel] }.sorted()
            return values[values.size / 2]
        }
        return intArrayOf(median(0), median(1), median(2))
    }

    private fun luma(rgb: IntArray): Int =
        (299 * rgb[0] + 587 * rgb[1] + 114 * rgb[2]) / 1000

    private fun packRgb(rgb: IntArray): Int =
        (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]

    private fun colorDistance(color: IntArray, background: IntArray): Int =
        abs(color[0] - background[0]) +
            abs(color[1] - background[1]) +
            abs(color[2] - background[2])

    private fun distanceFromBackground(
        pixels: IntArray,
        width: Int,
        height: Int,
        x: Float,
        y: Float,
        background: IntArray
    ): Int {
        val color = averageColor(pixels, width, height, x.roundToInt(), y.roundToInt())
        return colorDistance(color, background)
    }

    private fun patchFilled(
        pixels: IntArray,
        width: Int,
        height: Int,
        x: Float,
        y: Float,
        background: IntArray
    ): Boolean {
        val centerX = x.roundToInt()
        val centerY = y.roundToInt()
        if (centerX < 0 || centerY < 0 || centerX >= width || centerY >= height) {
            return false
        }

        var bright = 0
        var far = 0
        var count = 0
        for (dy in -2..2) {
            val py = centerY + dy
            if (py < 0 || py >= height) continue
            val rowOffset = py * width
            for (dx in -2..2) {
                val px = centerX + dx
                if (px < 0 || px >= width) continue
                val color = pixels[rowOffset + px]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                val maxChannel = maxOf(r, g, b)
                val minChannel = minOf(r, g, b)
                val value = maxChannel / 255f
                val saturation =
                    if (maxChannel == 0) 0f else (maxChannel - minChannel) / maxChannel.toFloat()
                count++
                if (value > Thresholds.vMin - 0.08f && saturation > Thresholds.sMin - 0.05f) {
                    bright++
                }
                val distance = abs(r - background[0]) +
                    abs(g - background[1]) +
                    abs(b - background[2])
                // Only bright far pixels indicate a block face; dark textured
                // areas must not turn empty cells into false blocks.
                if (distance >= Thresholds.backgroundDistance && value > 0.30f) far++
            }
        }
        if (count == 0) return false
        val fraction = Thresholds.brightFraction
        return bright.toFloat() / count >= fraction ||
            far.toFloat() / count >= fraction
    }

    private fun patchBright(
        pixels: IntArray,
        width: Int,
        height: Int,
        x: Float,
        y: Float,
        vMin: Float,
        sMin: Float
    ): Boolean {
        val centerX = x.roundToInt()
        val centerY = y.roundToInt()
        if (centerX < 0 || centerY < 0 || centerX >= width || centerY >= height) {
            return false
        }

        var bright = 0
        var count = 0
        for (dy in -2..2) {
            val py = centerY + dy
            if (py < 0 || py >= height) continue
            val rowOffset = py * width
            for (dx in -2..2) {
                val px = centerX + dx
                if (px < 0 || px >= width) continue
                val color = pixels[rowOffset + px]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                val maxChannel = maxOf(r, g, b)
                val minChannel = minOf(r, g, b)
                val value = maxChannel / 255f
                val saturation =
                    if (maxChannel == 0) 0f else (maxChannel - minChannel) / maxChannel.toFloat()
                count++
                if (value > vMin - 0.08f && saturation > sMin - 0.05f) bright++
            }
        }
        if (count == 0) return false
        return bright.toFloat() / count >= Thresholds.brightFraction
    }
}
