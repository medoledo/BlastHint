package io.github.medoledo.blasthint.solver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceLibraryTest {

    @Test
    fun catalogContainsTheExpectedShapes() {
        val shapes = PieceLibrary.shapes
        fun has(vararg rows: String): Boolean {
            val cells = mutableListOf<Piece.Cell>()
            rows.forEachIndexed { r, line ->
                line.forEachIndexed { c, ch ->
                    if (ch == 'X') cells.add(Piece.Cell(r, c))
                }
            }
            return PieceLibrary.find(cells) != null
        }
        val required = mapOf(
            "line4" to arrayOf("X", "X", "X", "X"),
            "line5" to arrayOf("X", "X", "X", "X", "X"),
            "square3" to arrayOf("XXX", "XXX", "XXX"),
            "diag2" to arrayOf("X.", ".X"),
            "diag3" to arrayOf("X..", ".X.", "..X"),
            "sHorizontal" to arrayOf(".XX", "XX."),
            "zVertical" to arrayOf(".X", "XX", "X."),
            "bigCorner" to arrayOf("XXX", "X..", "X..")
        )
        for ((name, rows) in required) {
            assertTrue(name, has(*rows))
        }
        assertTrue("catalog size ${shapes.size}", shapes.size >= 37)
    }

    @Test
    fun rejectsImpossibleFourByFourShape() {
        val cells = mutableListOf<Piece.Cell>()
        for (r in 0 until 4) {
            for (c in 0 until 2) cells.add(Piece.Cell(r, c))
        }
        assertFalse(PieceLibrary.isValid(Piece(4, 4, cells)))
    }

    @Test
    fun weightsArePositive() {
        val weight = PieceLibrary.evaluateFuture(0L)
        assertTrue(weight.totalOptions > 0)
        assertTrue(weight.fits3x3)
        assertTrue(weight.fits1x5)
        assertTrue(weight.fits2x3)
        assertTrue(weight.pSingleClear <= 1f)
    }

    @Test
    fun recognizesDoubleLineSetup() {
        var board = 0L
        for (col in 0 until 8) {
            if (col != 3) board = Board.set(board, 0, col)
            if (col != 3) board = Board.set(board, 1, col)
        }
        // Row 0 and row 1 are full except col 3. Filling both cells with a
        // vertical domino clears two lines at once.
        val stats = PieceLibrary.evaluateFuture(board)
        assertNotNull(stats)
        assertTrue(stats.pDoubleClear > 0f)
    }
}
