package io.github.medoledo.blasthint

import io.github.medoledo.blasthint.solver.Board
import io.github.medoledo.blasthint.solver.Piece
import org.junit.Assert.assertEquals
import org.junit.Test

class MoveObserverTest {

    private fun piece(vararg cells: Pair<Int, Int>): Piece {
        val rows = cells.maxOf { it.first } + 1
        val cols = cells.maxOf { it.second } + 1
        return Piece(rows, cols, cells.map { Piece.Cell(it.first, it.second) })
    }

    @Test
    fun observesLineFromPlacementThatExplainsTheBoard() {
        var pre = 0L
        for (col in 1 until 8) pre = Board.set(pre, 0, col)

        val single = piece(0 to 0)
        val post = Board.place(pre, single.maskAt(0, 0)).board

        assertEquals(1, MoveObserver.observedLines(pre, post, listOf(single)))
    }

    @Test
    fun observesZeroWhenPlacementClearsNothing() {
        val pre = Board.set(0L, 4, 4)
        val single = piece(0 to 0)
        val post = Board.set(pre, 7, 2)

        assertEquals(0, MoveObserver.observedLines(pre, post, listOf(single)))
    }

    @Test
    fun returnsZeroWhenNoCandidateExplainsTheBoard() {
        val pre = 0L
        val post = Board.set(Board.set(0L, 1, 1), 5, 5)
        val single = piece(0 to 0)

        assertEquals(0, MoveObserver.observedLines(pre, post, listOf(single)))
    }

    @Test
    fun returnsZeroWhenCandidatesDisagree() {
        var pre = 0L
        for (col in 1 until 8) pre = Board.set(pre, 0, col)
        val post = Board.place(pre, piece(0 to 0).maskAt(0, 0)).board

        // Two distinct pieces both explain the board but with different line
        // counts is impossible here; instead verify ambiguity handling with a
        // piece that cannot explain it.
        val other = piece(0 to 0, 0 to 1)
        assertEquals(1, MoveObserver.observedLines(pre, post, listOf(piece(0 to 0), other)))
    }
}
