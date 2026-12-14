package io.github.medoledo.blasthint

import io.github.medoledo.blasthint.solver.Board
import io.github.medoledo.blasthint.solver.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenReaderTest {

    private val width = 720
    private val height = 1100

    private val boardLeft = 160f
    private val boardTop = 220f
    private val boardRight = 560f
    private val boardBottom = 620f
    private val cell = 50f

    private val trayY = 760f
    private val miniPitch = 21f

    private val boardBg = 0xFF1A2340.toInt()
    private val trayBg = 0xFF141C30.toInt()

    private fun calibration() = Calibration(
        gridLeft = boardLeft,
        gridTop = boardTop,
        gridRight = boardRight,
        gridBottom = boardBottom,
        slots = listOf(
            SlotPoint(200f, trayY),
            SlotPoint(360f, trayY),
            SlotPoint(520f, trayY)
        ),
        miniCell = miniPitch
    )

    private fun frame(trayBackground: Int = trayBg): IntArray {
        val pixels = IntArray(width * height) { boardBg }
        val top = (trayY - 1.8f * cell).toInt()
        val bottom = (trayY + 1.8f * cell).toInt()
        for (y in top..bottom) {
            for (x in 0 until width) {
                pixels[y * width + x] = trayBackground
            }
        }
        return pixels
    }

    private fun setPixel(pixels: IntArray, x: Int, y: Int, color: Int) {
        if (x in 0 until width && y in 0 until height) {
            pixels[y * width + x] = color
        }
    }

    private fun fillRect(
        pixels: IntArray,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: Int
    ) {
        for (y in top.toInt() until bottom.toInt()) {
            for (x in left.toInt() until right.toInt()) {
                setPixel(pixels, x, y, color)
            }
        }
    }

    private fun fillBoardCell(pixels: IntArray, row: Int, col: Int, color: Int) {
        val left = boardLeft + col * cell + 6f
        val top = boardTop + row * cell + 6f
        fillRect(pixels, left, top, left + cell - 12f, top + cell - 12f, color)
    }

    private fun fillTrayBlock(
        pixels: IntArray,
        centerX: Float,
        centerY: Float,
        color: Int
    ) {
        val half = miniPitch / 2f - 2f
        fillRect(
            pixels,
            centerX - half,
            centerY - half,
            centerX + half,
            centerY + half,
            color
        )
    }

    private fun placeTrayPiece(
        pixels: IntArray,
        slot: Int,
        shape: List<Pair<Int, Int>>,
        color: Int,
        gap: Boolean = true
    ) {
        val rows = shape.maxOf { it.first } + 1
        val cols = shape.maxOf { it.second } + 1
        val originX = calibration().slots[slot].x - cols * miniPitch / 2f
        val originY = trayY - rows * miniPitch / 2f
        if (!gap) {
            fillRect(
                pixels,
                originX + 2f,
                originY + 2f,
                originX + cols * miniPitch - 2f,
                originY + rows * miniPitch - 2f,
                color
            )
            return
        }
        for ((r, c) in shape) {
            fillTrayBlock(
                pixels,
                originX + (c + 0.5f) * miniPitch,
                originY + (r + 0.5f) * miniPitch,
                color
            )
        }
    }

    @Test
    fun readsEmptyBoardAndEmptyTray() {
        val state = ScreenReader.readPixels(frame(), width, height, calibration())
        assertEquals(0L, state.board)
        assertEquals(3, state.pieces.size)
        assertTrue(state.pieces.all { it == null })
        assertTrue(state.issues.all { it == null })
    }

    @Test
    fun readsFilledBoardCells() {
        val pixels = frame()
        fillBoardCell(pixels, 0, 0, 0xFFE53935.toInt())
        fillBoardCell(pixels, 3, 7, 0xFF1E88E5.toInt())
        fillBoardCell(pixels, 7, 7, 0xFFFFB300.toInt())

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        assertTrue(Board.isSet(state.board, 0, 0))
        assertTrue(Board.isSet(state.board, 3, 7))
        assertTrue(Board.isSet(state.board, 7, 7))
        assertEquals(3, state.debug.filled)
    }

    @Test
    fun ignoresSparseSparklesInEmptyCells() {
        val pixels = frame()
        val centerX = (boardLeft + 2.5f * cell).toInt()
        val centerY = (boardTop + 2.5f * cell).toInt()
        for (i in 0 until 5) {
            setPixel(pixels, centerX + i, centerY, 0xFFFFFFFF.toInt())
        }

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        assertTrue(!Board.isSet(state.board, 2, 2))
    }

    @Test
    fun readsDarkSaturatedBlockByBackgroundDistance() {
        val pixels = frame()
        fillBoardCell(pixels, 4, 4, 0xFF304080.toInt())

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        assertTrue(Board.isSet(state.board, 4, 4))
    }

    @Test
    fun readsSeparatedTrayPiecesAndEmptySlot() {
        val pixels = frame()
        placeTrayPiece(
            pixels, 0,
            listOf(0 to 0, 0 to 1, 0 to 2),
            0xFF1E88E5.toInt()
        )
        placeTrayPiece(
            pixels, 1,
            listOf(0 to 0, 1 to 0, 1 to 1),
            0xFFFDD835.toInt()
        )

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        val first = state.pieces[0]
        assertNotNull(first)
        assertEquals(1, first!!.rows)
        assertEquals(3, first.cols)
        assertEquals(3, first.size)

        val second = state.pieces[1]
        assertNotNull(second)
        assertEquals(2, second!!.rows)
        assertEquals(2, second.cols)
        assertEquals(
            setOf(Piece.Cell(0, 0), Piece.Cell(1, 0), Piece.Cell(1, 1)),
            second.cells.toSet()
        )

        assertNull(state.pieces[2])
        assertTrue(state.issues.all { it == null })
    }

    @Test
    fun readsMergedSquareAsTwoByTwo() {
        val pixels = frame()
        placeTrayPiece(
            pixels, 0,
            listOf(0 to 0, 0 to 1, 1 to 0, 1 to 1),
            0xFFE53935.toInt(),
            gap = false
        )

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        val piece = state.pieces[0]
        assertNotNull(piece)
        assertEquals(2, piece!!.rows)
        assertEquals(2, piece.cols)
        assertEquals(4, piece.size)
    }

    @Test
    fun readsSingleTrayBlock() {
        val pixels = frame()
        placeTrayPiece(pixels, 2, listOf(0 to 0), 0xFFFFB300.toInt())

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        val piece = state.pieces[2]
        assertNotNull(piece)
        assertEquals(1, piece!!.rows)
        assertEquals(1, piece.cols)
        assertEquals(1, piece.size)
    }

    @Test
    fun readsDiagonalAndSShapes() {
        val pixels = frame()
        placeTrayPiece(
            pixels, 0,
            listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0),
            0xFFA855F7.toInt()
        )
        placeTrayPiece(
            pixels, 1,
            listOf(0 to 1, 1 to 0, 1 to 1, 2 to 0),
            0xFF3B82F6.toInt()
        )
        placeTrayPiece(
            pixels, 2,
            listOf(0 to 0, 1 to 1),
            0xFFE53935.toInt()
        )

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        val bar = state.pieces[0]
        assertNotNull(bar)
        assertEquals(4, bar!!.rows)
        assertEquals(1, bar.cols)

        val s = state.pieces[1]
        assertNotNull(s)
        assertEquals(
            setOf(
                Piece.Cell(0, 1),
                Piece.Cell(1, 0),
                Piece.Cell(1, 1),
                Piece.Cell(2, 0)
            ),
            s!!.cells.toSet()
        )

        val diagonal = state.pieces[2]
        assertNotNull(diagonal)
        assertEquals(
            setOf(Piece.Cell(0, 0), Piece.Cell(1, 1)),
            diagonal!!.cells.toSet()
        )
    }

    @Test
    fun readsPiecesOnABrightBlueBackground() {
        val pixels = frame(0xFF3F5190.toInt())
        placeTrayPiece(
            pixels, 0,
            listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0),
            0xFFA855F7.toInt()
        )
        placeTrayPiece(
            pixels, 1,
            listOf(0 to 1, 1 to 0, 1 to 1, 2 to 0),
            0xFF3B82F6.toInt()
        )
        placeTrayPiece(
            pixels, 2,
            listOf(0 to 0, 1 to 1),
            0xFFE53935.toInt()
        )

        val state = ScreenReader.readPixels(pixels, width, height, calibration())

        assertNotNull(state.pieces[0])
        assertNotNull(state.pieces[1])
        assertNotNull(state.pieces[2])
        assertTrue(state.issues.all { it == null })
    }
}
