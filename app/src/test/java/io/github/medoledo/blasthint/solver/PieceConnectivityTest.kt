package io.github.medoledo.blasthint.solver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceConnectivityTest {

    private fun cells(vararg pairs: Pair<Int, Int>): List<Piece.Cell> =
        pairs.map { Piece.Cell(it.first, it.second) }

    @Test
    fun diagonalStaircaseIsConnected() {
        assertTrue(
            Piece.isConnectedShape(
                3,
                3,
                cells(0 to 0, 1 to 1, 2 to 2)
            )
        )
    }

    @Test
    fun sShapeIsConnected() {
        assertTrue(
            Piece.isConnectedShape(
                2,
                3,
                cells(0 to 1, 0 to 2, 1 to 0, 1 to 1)
            )
        )
    }

    @Test
    fun lineIsConnected() {
        assertTrue(
            Piece.isConnectedShape(
                1,
                5,
                cells(0 to 0, 0 to 1, 0 to 2, 0 to 3, 0 to 4)
            )
        )
    }

    @Test
    fun separatedCellsAreNotConnected() {
        assertFalse(
            Piece.isConnectedShape(
                3,
                3,
                cells(0 to 0, 2 to 2)
            )
        )
    }

    @Test
    fun singleCellIsConnected() {
        assertTrue(Piece.isConnectedShape(1, 1, cells(0 to 0)))
    }
}
