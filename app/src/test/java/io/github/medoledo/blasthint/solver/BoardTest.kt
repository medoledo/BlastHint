package io.github.medoledo.blasthint.solver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class BoardTest {

    @Test
    fun clearsFullRow() {
        var board = 0L
        for (col in 1 until 8) board = Board.set(board, 0, col)

        val result = Board.place(board, Board.bit(0, 0))

        assertEquals(1, result.linesCleared)
        for (col in 0 until 8) {
            assertFalse(Board.isSet(result.board, 0, col))
        }
    }

    @Test
    fun clearsFullColumn() {
        var board = 0L
        for (row in 1 until 8) board = Board.set(board, row, 2)

        val result = Board.place(board, Board.bit(0, 2))

        assertEquals(1, result.linesCleared)
        for (row in 0 until 8) {
            assertFalse(Board.isSet(result.board, row, 2))
        }
    }

    @Test
    fun clearsRowAndColumnTogether() {
        var board = 0L
        for (i in 1 until 8) {
            board = Board.set(board, 0, i)
            board = Board.set(board, i, 0)
        }

        val result = Board.place(board, Board.bit(0, 0))

        assertEquals(2, result.linesCleared)
        for (i in 0 until 8) {
            assertFalse(Board.isSet(result.board, 0, i))
            assertFalse(Board.isSet(result.board, i, 0))
        }
        assertEquals(0L, result.board)
    }

    @Test
    fun findsPlacementAnchorWithoutClears() {
        val piece = Piece(
            2,
            2,
            listOf(
                Piece.Cell(0, 0),
                Piece.Cell(0, 1),
                Piece.Cell(1, 0),
                Piece.Cell(1, 1)
            )
        )
        var pre = 0L
        pre = Board.set(pre, 0, 7)
        val mask = piece.maskAt(3, 4)
        val post = pre or mask

        assertEquals(3 to 4, Board.findPlacementAnchor(pre, post, piece))
    }

    @Test
    fun findsPlacementAnchorWhenTheMoveClearsALine() {
        val piece = Piece(1, 1, listOf(Piece.Cell(0, 0)))
        var pre = 0L
        for (col in 1 until 8) pre = Board.set(pre, 0, col)

        val post = Board.place(pre, piece.maskAt(0, 0)).board

        assertEquals(0 to 0, Board.findPlacementAnchor(pre, post, piece))
    }

    @Test
    fun returnsNullWhenNoPlacementExplainsTheBoard() {
        val piece = Piece(1, 1, listOf(Piece.Cell(0, 0)))
        val pre = 0L
        val post = Board.set(Board.set(0L, 1, 1), 5, 5)

        assertNull(Board.findPlacementAnchor(pre, post, piece))
    }
}
