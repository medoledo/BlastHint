package io.github.medoledo.blasthint

import io.github.medoledo.blasthint.solver.Board
import io.github.medoledo.blasthint.solver.Piece

object MoveObserver {

    /**
     * Line clears of the single placement that explains [preBoard] -> [postBoard],
     * using [candidates] as the pieces that may have been placed. Returns 0 when
     * no candidate (or more than one with different results) explains the change.
     */
    fun observedLines(preBoard: Long, postBoard: Long, candidates: List<Piece>): Int {
        val distinct = candidates.distinctBy { "${it.rows}x${it.cols}:${it.cells}" }
        val results = mutableSetOf<Int>()
        for (piece in distinct) {
            val anchor = Board.findPlacementAnchor(preBoard, postBoard, piece) ?: continue
            val placed = Board.place(preBoard, piece.maskAt(anchor.first, anchor.second))
            if (placed.board == postBoard) results.add(placed.linesCleared)
        }
        return if (results.size == 1) results.first() else 0
    }
}
