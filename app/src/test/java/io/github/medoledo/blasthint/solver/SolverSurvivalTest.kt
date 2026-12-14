package io.github.medoledo.blasthint.solver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SolverSurvivalTest {

    private fun allFilledExceptSparse(): Long {
        var board = 0L
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                // Keep a sparse checkerboard interior so only 1x1 fits.
                if ((row + col) % 2 == 0) board = Board.set(board, row, col)
            }
        }
        return board
    }

    @Test
    fun openBoardScoresFarAboveCrampedBoard() {
        val open = Solver.survivalScore(0L)
        val cramped = Solver.survivalScore(allFilledExceptSparse())
        assertTrue(
            "open=$open cramped=$cramped",
            open > cramped + 300.0
        )
    }

    @Test
    fun hardPenaltiesApplyWhenKeyShapesDoNotFit() {
        val stats = PieceLibrary.evaluateFuture(allFilledExceptSparse())
        assertTrue(!stats.fits3x3)
        assertTrue(!stats.fits1x5)
        assertTrue(!stats.fits2x3)
        assertTrue(stats.placeableShapes < 10)
    }

    @Test
    fun emptyBoardFitsTheWholeCatalog() {
        val stats = PieceLibrary.evaluateFuture(0L)
        assertEquals(PieceLibrary.entries.size, stats.placeableShapes)
        assertTrue(stats.fits3x3 && stats.fits1x5 && stats.fits2x3)
    }

    @Test
    fun clearStillWinsAtHighCombo() {
        // One near-complete row plus a single that finishes it. Even with the
        // survival terms active, the clearing plan must come first.
        var board = 0L
        for (col in 1 until 8) board = Board.set(board, 0, col)
        val single = Piece(1, 1, listOf(Piece.Cell(0, 0)))
        val square = Piece(
            2, 2,
            listOf(
                Piece.Cell(0, 0), Piece.Cell(0, 1),
                Piece.Cell(1, 0), Piece.Cell(1, 1)
            )
        )
        val result = Solver.solve(
            board,
            listOf(single, square, square),
            Solver.ComboState(level = 8),
            timeLimitMs = 400L
        )
        assertNotNull(result)
        assertEquals(1, result!!.linesByMove.firstOrNull())
    }
}
