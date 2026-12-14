package io.github.medoledo.blasthint.solver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SolverTest {

    private fun piece(vararg cells: Pair<Int, Int>): Piece {
        val rows = cells.maxOf { it.first } + 1
        val cols = cells.maxOf { it.second } + 1
        return Piece(
            rows,
            cols,
            cells.map { Piece.Cell(it.first, it.second) }
        )
    }

    @Test
    fun generatesOnlyLegalPlacements() {
        val single = piece(0 to 0)
        assertEquals(64, single.allPlacements().size)
        assertTrue(single.legalPlacements(0L).all { it.row in 0..7 && it.col in 0..7 })

        val square3 = Piece(
            3,
            3,
            (0..2).flatMap { row ->
                (0..2).map { col -> Piece.Cell(row, col) }
            }
        )
        assertEquals(36, square3.allPlacements().size)
    }

    @Test
    fun solverNeverReturnsOverlappingMove() {
        val pieces = listOf(
            piece(0 to 0, 0 to 1, 1 to 0),
            piece(0 to 0, 1 to 0, 2 to 0, 3 to 0),
            Piece(
                2,
                2,
                listOf(
                    Piece.Cell(0, 0),
                    Piece.Cell(0, 1),
                    Piece.Cell(1, 0),
                    Piece.Cell(1, 1)
                )
            )
        )

        val result = Solver.solve(0L, pieces)
        assertNotNull(result)
        assertEquals(3, result!!.placedPieces)

        var board = 0L
        for (move in result.moves) {
            val shape = pieces[move.slotIndex]
            val placement = shape.allPlacements()
                .first { it.row == move.row && it.col == move.col }
            assertEquals(0L, placement.mask and board)
            board = Board.place(board, placement.mask).board
        }
    }

    @Test
    fun solverPrefersClearingALine() {
        var board = 0L
        for (col in 1 until 8) board = Board.set(board, 0, col)

        val single = piece(0 to 0)
        val result = Solver.solve(board, listOf(single, single, single))

        assertNotNull(result)
        assertEquals(1, result!!.linesCleared)
        assertTrue(result.moves.any { it.row == 0 && it.col == 0 })
    }

    @Test
    fun solverReturnsMoveWhenTimeBudgetExpiresImmediately() {
        val single = piece(0 to 0)
        val result = Solver.solve(
            0L,
            listOf(single),
            Solver.ComboState(),
            timeLimitMs = 0L
        )
        assertNotNull(result)
        assertTrue(result!!.moves.isNotEmpty())
    }

    @Test
    fun clearsBeforeTheThirdMissBreaksTheCombo() {
        var board = 0L
        for (col in 1 until 8) board = Board.set(board, 0, col)

        val single = piece(0 to 0)
        val twoH = piece(0 to 0, 0 to 1)
        val twoV = piece(0 to 0, 1 to 0)
        val result = Solver.solve(
            board,
            listOf(single, twoH, twoV),
            Solver.ComboState(level = 5, nonClearStreak = 2)
        )

        assertNotNull(result)
        assertTrue(result!!.linesCleared >= 1)
        assertTrue(result.linesByMove.any { it > 0 })
    }

    @Test
    fun linesByMoveAlignWithMoves() {
        var board = 0L
        for (col in 1 until 8) board = Board.set(board, 1, col)

        val single = piece(0 to 0)
        val result = Solver.solve(board, listOf(single, single, single))

        assertNotNull(result)
        assertEquals(result!!.moves.size, result.linesByMove.size)
    }

    @Test
    fun comboStateAdvancesOnClearsAndBreaksAfterThreeNonClears() {
        val initial = Solver.ComboState()
        val afterFirst = initial.afterClearedLines(1)
        assertEquals(2, afterFirst.level)
        assertEquals(0, afterFirst.nonClearStreak)

        val afterSecond = afterFirst.afterClearedLines(2)
        assertEquals(3, afterSecond.level)

        val skipped = afterSecond.afterClearedLines(0)
        assertEquals(3, skipped.level)
        assertEquals(1, skipped.nonClearStreak)

        val twoSkips = skipped.afterClearedLines(0)
        assertEquals(3, twoSkips.level)
        assertEquals(2, twoSkips.nonClearStreak)

        val broken = twoSkips.afterClearedLines(0)
        assertEquals(1, broken.level)
        assertEquals(0, broken.nonClearStreak)
    }

    @Test
    fun comboLevelHasNoCap() {
        var state = Solver.ComboState()
        repeat(250) { state = state.afterClearedLines(1) }
        assertEquals(251, state.level)
    }

    @Test
    fun solverKeepsComboAliveWhenChoosingOrder() {
        // Row 0 needs one cell at (0,0) to clear; row 7 needs one cell at (7,7).
        // With a combo level of 3, clearing must happen back-to-back: the two
        // singles must both clear, and the third piece (if it cannot clear)
        // must be placed after, never between, the clears.
        var board = 0L
        for (col in 1 until 8) board = Board.set(board, 0, col)
        for (col in 0 until 7) board = Board.set(board, 7, col)

        val single = piece(0 to 0)
        val result = Solver.solve(
            board,
            listOf(single, single, single),
            Solver.ComboState(level = 5)
        )
        assertNotNull(result)
        assertEquals(2, result!!.linesCleared)
    }

    @Test
    fun neverReturnsEmptyPlanWhenMovesExist() {
        val single = piece(0 to 0)
        val result = Solver.solve(
            0L,
            listOf(single, single, single),
            Solver.ComboState(),
            timeLimitMs = 200L
        )
        assertNotNull(result)
        assertTrue(result!!.moves.isNotEmpty())
        assertEquals(result.moves.size, result.linesByMove.size)
    }

    @Test
    fun firstMoveClearsWhenTheTrayCanClear() {
        var board = 0L
        for (col in 1 until 8) board = Board.set(board, 0, col)
        val single = piece(0 to 0)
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
            Solver.ComboState(),
            timeLimitMs = 400L
        )
        assertNotNull(result)
        assertEquals(1, result!!.linesByMove.firstOrNull())
    }

    @Test
    fun plansAreAlwaysPlayableInOrder() {
        var board = 0L
        for (col in 0 until 6) board = Board.set(board, 7, col)
        for (col in 2 until 8) board = Board.set(board, 6, col)
        val pieces = listOf(
            piece(0 to 0),
            piece(0 to 0, 0 to 1),
            piece(0 to 0, 0 to 1, 0 to 2)
        )
        val result = Solver.solve(
            board,
            pieces,
            Solver.ComboState(level = 5, nonClearStreak = 1),
            timeLimitMs = 400L
        )
        assertNotNull(result)
        var simulated = board
        for (move in result!!.moves) {
            val piece = pieces[move.slotIndex]
            val mask = piece.maskAt(move.row, move.col)
            assertEquals(0L, mask and simulated)
            simulated = Board.place(simulated, mask).board
        }
    }
}
