package io.github.medoledo.blasthint.solver

object Board {
    const val SIZE = 8
    const val CELL_COUNT = SIZE * SIZE
    const val EMPTY: Long = 0L
    const val FULL_ROW: Long = 0xFFL

    fun bit(row: Int, col: Int): Long = 1L shl (row * SIZE + col)

    fun isSet(board: Long, row: Int, col: Int): Boolean =
        (board and bit(row, col)) != 0L

    fun set(board: Long, row: Int, col: Int): Long =
        board or bit(row, col)

    data class PlaceResult(val board: Long, val linesCleared: Int)

    fun place(board: Long, mask: Long): PlaceResult {
        val merged = board or mask
        var clearMask = 0L
        var lines = 0

        for (row in 0 until SIZE) {
            val rowBits = (merged ushr (row * SIZE)) and FULL_ROW
            if (rowBits == FULL_ROW) {
                clearMask = clearMask or (FULL_ROW shl (row * SIZE))
                lines++
            }
        }
        for (col in 0 until SIZE) {
            var full = true
            for (row in 0 until SIZE) {
                if (!isSet(merged, row, col)) {
                    full = false
                    break
                }
            }
            if (full) {
                for (row in 0 until SIZE) {
                    clearMask = clearMask or bit(row, col)
                }
                lines++
            }
        }

        return PlaceResult(merged and clearMask.inv(), lines)
    }

    fun emptyCells(board: Long): Int =
        CELL_COUNT - java.lang.Long.bitCount(board)

    /**
     * Finds the anchor where [piece] was placed to turn [pre] into [post],
     * allowing for line clears. Returns null when the observed board does not
     * match any single placement of the piece.
     */
    fun findPlacementAnchor(pre: Long, post: Long, piece: Piece): Pair<Int, Int>? {
        var found: Pair<Int, Int>? = null
        var matches = 0
        for (row in 0..SIZE - piece.rows) {
            for (col in 0..SIZE - piece.cols) {
                val mask = piece.maskAt(row, col)
                if (mask and pre != 0L) continue
                if (place(pre, mask).board == post) {
                    matches++
                    if (matches > 1) return null
                    found = row to col
                }
            }
        }
        return found
    }
}
