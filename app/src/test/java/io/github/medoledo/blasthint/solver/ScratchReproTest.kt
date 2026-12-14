package io.github.medoledo.blasthint.solver

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ScratchReproTest {

    private fun scenarioBoard(): Long {
        val rows = listOf(
            "....XXX.",
            "XX...XX.",
            ".XX.X.X.",
            ".XX.X.XX",
            "XXX.X.X.",
            "XX..XX.X",
            "XX..XXX.",
            "XX..XX.."
        )
        var board = 0L
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                if (rows[row][col] == 'X') board = Board.set(board, row, col)
            }
        }
        return board
    }

    private fun pieces() = listOf(
        Piece(1, 5, (0 until 5).map { Piece.Cell(0, it) }),
        Piece(2, 1, listOf(Piece.Cell(0, 0), Piece.Cell(1, 0))),
        Piece(
            2, 2,
            listOf(Piece.Cell(0, 0), Piece.Cell(0, 1), Piece.Cell(1, 0), Piece.Cell(1, 1))
        )
    )

    private fun rowsOf(board: Long): String {
        val builder = StringBuilder()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                builder.append(if (Board.isSet(board, row, col)) 'X' else '.')
            }
            builder.append('\n')
        }
        return builder.toString()
    }

    private fun assertLegal(board: Long, pieces: List<Piece>, result: Solver.Result?) {
        if (result == null) return
        var sim = board
        for (move in result.moves) {
            val piece = pieces[move.slotIndex]
            val mask = piece.maskAt(move.row, move.col)
            assertTrue("illegal move $move on\n${rowsOf(sim)}", (mask and sim) == 0L)
            sim = Board.place(sim, mask).board
        }
    }

    @Test
    fun comboStatesStayLegal() {
        val board = scenarioBoard()
        val pieces = pieces()
        for (level in 1..8) {
            for (streak in 0..2) {
                val combo = Solver.ComboState(level, streak)
                val result = Solver.solve(board, pieces, combo)
                println("combo=$level/$streak moves=${result?.moves}")
                assertLegal(board, pieces, result)
            }
        }
    }

    @Test
    fun randomBoardsStayLegal() {
        val random = Random(1234)
        val shapes = listOf(
            Piece(1, 5, (0 until 5).map { Piece.Cell(0, it) }),
            Piece(5, 1, (0 until 5).map { Piece.Cell(it, 0) }),
            Piece(2, 2, listOf(Piece.Cell(0, 0), Piece.Cell(0, 1), Piece.Cell(1, 0), Piece.Cell(1, 1))),
            Piece(3, 3, listOf(Piece.Cell(0, 0), Piece.Cell(1, 0), Piece.Cell(2, 0), Piece.Cell(2, 1), Piece.Cell(2, 2))),
            Piece(2, 3, listOf(Piece.Cell(0, 1), Piece.Cell(1, 0), Piece.Cell(1, 1), Piece.Cell(1, 2))),
            Piece(1, 3, (0 until 3).map { Piece.Cell(0, it) })
        )
        repeat(300) {
            var board = 0L
            for (row in 0 until 8) {
                for (col in 0 until 8) {
                    if (random.nextInt(100) < 45) board = Board.set(board, row, col)
                }
            }
            val shuffled = shapes.shuffled(random).take(3)
            val combo = Solver.ComboState(random.nextInt(1, 9), random.nextInt(0, 3))
            val result = Solver.solve(board, shuffled, combo)
            assertLegal(board, shuffled, result)
        }
    }
}
