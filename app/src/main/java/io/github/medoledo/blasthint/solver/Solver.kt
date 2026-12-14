package io.github.medoledo.blasthint.solver

object Solver {

    data class Move(val slotIndex: Int, val row: Int, val col: Int)

    data class Result(
        val moves: List<Move>,
        val score: Double,
        val linesCleared: Int,
        val placedPieces: Int,
        val linesByMove: List<Int> = emptyList()
    )

    data class Weights(
        val hole: Double = 10.0,
        val region: Double = 3.0,
        val transition: Double = 1.0,
        val fit3x3: Double = 12.0,
        val fit1x5: Double = 6.0,
        val fit5x1: Double = 6.0,
        val fit2x3: Double = 8.0,
        val largestRegion: Double = 1.2,
        val near1: Double = 1.0,
        val near2: Double = 5.0,
        val near3: Double = 3.0,
        val crowded: Double = 2.0,
        val empty: Double = 0.5,
        val comboCarry: Double = 25.0,
        val resetPenalty: Double = 60.0,
        val insurance: Double = 80.0,
        val doubleSetup: Double = 120.0,
        val danger: Double = 40.0,
        val earlyClear: Double = 40.0,
        val flexibility: Double = 3.0,
        val hardNo3x3: Double = 140.0,
        val hardNo5: Double = 70.0,
        val hardNo23: Double = 50.0
    )

    data class ComboState(
        val level: Int = 1,
        val nonClearStreak: Int = 0
    ) {
        fun afterClearedLines(lines: Int): ComboState = if (lines > 0) {
            ComboState(level + 1, 0)
        } else {
            val streak = nonClearStreak + 1
            if (streak >= 3) ComboState(1, 0) else copy(nonClearStreak = streak)
        }

        fun multiplierFor(lines: Int): Int = if (lines > 0) level else 0
    }

    @Volatile
    var weights: Weights = Weights()

    private const val TIME_LIMIT_MS = 800L
    private const val COMBO_SCORE_CAP = 8
    private const val MAX_CANDIDATES = 48
    private const val DFS_TIME_SHARE = 0.65

    fun solve(
        board: Long,
        pieces: List<Piece?>,
        combo: ComboState = ComboState(),
        timeLimitMs: Long = TIME_LIMIT_MS
    ): Result? {
        val available = pieces.mapIndexedNotNull { index, piece ->
            piece?.let { IndexedPiece(index, it) }
        }
        if (available.isEmpty()) return null

        val startedAt = System.nanoTime()
        val overallDeadline = startedAt + timeLimitMs * 1_000_000L
        val searchBudgetNs =
            (timeLimitMs.toDouble() * DFS_TIME_SHARE * 1_000_000.0).toLong()
        val searchDeadline = startedAt + searchBudgetNs
        val tracker = CandidateTracker(MAX_CANDIDATES)

        for (order in distinctOrders(available)) {
            if (System.nanoTime() > searchDeadline) break
            search(
                board,
                order,
                0,
                mutableListOf(),
                mutableListOf(),
                0,
                0.0,
                combo.level,
                combo.nonClearStreak,
                searchDeadline,
                tracker,
                available.size
            )
        }

        val complete = tracker.complete.filter { it.moves.isNotEmpty() }
        val partial = tracker.partial.filter { it.moves.isNotEmpty() }
        val pool = if (complete.isNotEmpty()) complete else partial
        if (pool.isEmpty()) return greedyFallback(board, available, combo)

        var best: SearchResult? = null
        var bestAdjusted = Double.NEGATIVE_INFINITY
        for (candidate in pool) {
            if (best != null && System.nanoTime() > overallDeadline) break
            if (!planIsLegal(board, available, candidate.moves)) continue
            // Prefer plans whose very first move already clears: that is what
            // keeps the streak alive right now instead of one move later.
            val early = (candidate.moveLines.firstOrNull() ?: 0) * weights.earlyClear
            val adjusted = candidate.score + futureValue(candidate, combo) + early
            if (adjusted > bestAdjusted) {
                bestAdjusted = adjusted
                best = candidate
            }
        }

        val chosen = best ?: return greedyFallback(board, available, combo)
        return Result(
            chosen.moves,
            bestAdjusted,
            chosen.linesCleared,
            chosen.placedPieces,
            chosen.moveLines
        )
    }

    /** True when every move of [plan] can be played in order from [board]. */
    private fun planIsLegal(
        board: Long,
        available: List<IndexedPiece>,
        moves: List<Move>
    ): Boolean {
        var simulated = board
        for (move in moves) {
            val indexed = available.firstOrNull { it.slotIndex == move.slotIndex } ?: return false
            val piece = indexed.piece
            for (cell in piece.cells) {
                val row = move.row + cell.row
                val col = move.col + cell.col
                if (row !in 0 until Board.SIZE || col !in 0 until Board.SIZE) return false
            }
            val mask = piece.maskAt(move.row, move.col)
            if (mask and simulated != 0L) return false
            simulated = Board.place(simulated, mask).board
        }
        return true
    }

    private fun distinctOrders(items: List<IndexedPiece>): List<List<IndexedPiece>> =
        permutations(items).distinctBy { order ->
            order.joinToString("/") {
                "${it.piece.rows}x${it.piece.cols}:${it.piece.cells}"
            }
        }

    private fun search(
        board: Long,
        order: List<IndexedPiece>,
        index: Int,
        moves: MutableList<Move>,
        moveLines: MutableList<Int>,
        linesTotal: Int,
        points: Double,
        comboLevel: Int,
        nonClearStreak: Int,
        deadline: Long,
        tracker: CandidateTracker,
        totalPieces: Int
    ) {
        if (System.nanoTime() > deadline) return

        if (index == order.size) {
            record(
                board, moves, moveLines, linesTotal, points,
                comboLevel, nonClearStreak, tracker, totalPieces
            )
            return
        }

        val current = order[index]
        val placements = current.piece.legalPlacements(board)
        if (placements.isEmpty()) {
            record(
                board, moves, moveLines, linesTotal, points,
                comboLevel, nonClearStreak, tracker, totalPieces
            )
            return
        }

        for (placement in placements) {
            val placed = Board.place(board, placement.mask)
            val gain = applyCombo(placed.linesCleared, comboLevel, nonClearStreak)
            var gained = current.piece.size + gain.linePoints
            if (placed.linesCleared > 0 && placed.board == 0L) gained += 300.0
            moves.add(Move(current.slotIndex, placement.row, placement.col))
            moveLines.add(placed.linesCleared)
            search(
                placed.board,
                order,
                index + 1,
                moves,
                moveLines,
                linesTotal + placed.linesCleared,
                points + gained,
                gain.level,
                gain.streak,
                deadline,
                tracker,
                totalPieces
            )
            moves.removeAt(moves.size - 1)
            moveLines.removeAt(moveLines.size - 1)
        }
    }

    private fun record(
        board: Long,
        moves: List<Move>,
        moveLines: List<Int>,
        linesTotal: Int,
        points: Double,
        finalLevel: Int,
        finalStreak: Int,
        tracker: CandidateTracker,
        totalPieces: Int
    ) {
        val carry = weights.comboCarry * (minOf(finalLevel, COMBO_SCORE_CAP) - 1)
        val score = points + carry + scoreBoard(board)
        tracker.consider(
            SearchResult(
                board = board,
                moves = moves.toList(),
                moveLines = moveLines.toList(),
                score = score,
                linesCleared = linesTotal,
                placedPieces = moves.size,
                finalLevel = finalLevel,
                finalStreak = finalStreak
            ),
            totalPieces
        )
    }

    private data class ComboGain(
        val linePoints: Double,
        val level: Int,
        val streak: Int
    )

    private fun applyCombo(
        gained: Int,
        comboLevel: Int,
        nonClearStreak: Int
    ): ComboGain {
        if (gained > 0) {
            // 10 x lines^2 x the combo multiplier (capped at x8).
            val base = 10.0 * gained * gained
            val multiplier = minOf(comboLevel, COMBO_SCORE_CAP)
            return ComboGain(base * multiplier, comboLevel + 1, 0)
        }
        val streak = nonClearStreak + 1
        return if (streak >= 3) {
            ComboGain(0.0, 1, 0)
        } else {
            ComboGain(0.0, comboLevel, streak)
        }
    }

    /**
     * Value of the board left for the *next* tray:
     *  - probability that a future piece can clear within the remaining
     *    combo window (combo insurance),
     *  - probability that a future piece can clear two lines at once,
     *  - survival (room for the hard 3x3 / 2x3 / 1x5 pieces).
     *
     * This is what makes the solver build double-line setups even when the
     * current three pieces cannot clear.
     */
    private fun futureValue(result: SearchResult, initial: ComboState): Double {
        val w = weights
        val stats = PieceLibrary.evaluateFuture(result.board)
        val window = (3 - result.finalStreak).coerceIn(1, 3)
        val level = minOf(result.finalLevel, COMBO_SCORE_CAP)
        val pClear = stats.clearWithin(window)
        val pDouble = stats.doubleWithin(window)
        val urgency = 1.0 + result.finalStreak * 0.5
        val levelScale = 1.0 + (level - 1) * 0.15

        var value = pClear * w.insurance * urgency * levelScale
        value += pDouble * w.doubleSetup * urgency * levelScale

        // Survival terms are secondary by design: they tune where non-clearing
        // pieces go and which clear setups are preferred, but a combo-carrying
        // clear above always outweighs them.
        value += survivalScore(result.board, stats)

        if (stats.totalOptions < 40) {
            value -= w.danger * (40 - stats.totalOptions) / 40.0
        }
        if (initial.level > 1 && result.finalLevel == 1) {
            value -= w.resetPenalty * (minOf(initial.level, COMBO_SCORE_CAP) - 1)
        }
        return value
    }

    /**
     * Board-shape survival terms: how many catalog shapes still fit and
     * whether the classic run-killers (3x3, 5-bar, 2x3) fit at all.
     */
    internal fun survivalScore(
        board: Long,
        stats: PieceLibrary.FutureStats = PieceLibrary.evaluateFuture(board)
    ): Double {
        val w = weights
        var value = w.flexibility * stats.placeableShapes
        if (!stats.fits3x3) value -= w.hardNo3x3
        if (!stats.fits1x5) value -= w.hardNo5
        if (!stats.fits2x3) value -= w.hardNo23
        return value
    }

    /**
     * Best single placement used when the DFS budget expires before a plan is
     * recorded. Keeps the hint overlay useful instead of flashing "NO MOVES".
     */
    private fun greedyFallback(
        board: Long,
        available: List<IndexedPiece>,
        combo: ComboState
    ): Result? {
        var bestMove: Move? = null
        var bestScore = Double.NEGATIVE_INFINITY
        var bestLines = 0

        for (indexed in available) {
            for (placement in indexed.piece.legalPlacements(board)) {
                val placed = Board.place(board, placement.mask)
                val gain = applyCombo(
                    placed.linesCleared,
                    combo.level,
                    combo.nonClearStreak
                )
                var points = indexed.piece.size + gain.linePoints
                if (placed.linesCleared > 0 && placed.board == 0L) points += 300.0
                points += weights.comboCarry * (minOf(gain.level, COMBO_SCORE_CAP) - 1)
                val score = points + scoreBoard(placed.board)
                if (score > bestScore) {
                    bestScore = score
                    bestLines = placed.linesCleared
                    bestMove = Move(indexed.slotIndex, placement.row, placement.col)
                }
            }
        }

        val move = bestMove ?: return null
        return Result(
            moves = listOf(move),
            score = bestScore,
            linesCleared = bestLines,
            placedPieces = 1,
            linesByMove = listOf(bestLines)
        )
    }

    private fun scoreBoard(board: Long): Double {
        val w = weights
        var score = 0.0

        val empty = BooleanArray(Board.CELL_COUNT)
        var emptyCount = 0
        for (row in 0 until Board.SIZE) {
            for (col in 0 until Board.SIZE) {
                val filled = Board.isSet(board, row, col)
                empty[row * Board.SIZE + col] = !filled
                if (!filled) emptyCount++
            }
        }

        var holes = 0
        for (row in 0 until Board.SIZE) {
            for (col in 0 until Board.SIZE) {
                if (!empty[row * Board.SIZE + col]) continue
                val up = row == 0 || !empty[(row - 1) * Board.SIZE + col]
                val down = row == Board.SIZE - 1 || !empty[(row + 1) * Board.SIZE + col]
                val left = col == 0 || !empty[row * Board.SIZE + col - 1]
                val right = col == Board.SIZE - 1 || !empty[row * Board.SIZE + col + 1]
                if (up && down && left && right) holes++
            }
        }

        var regions = 0
        var largestRegion = 0
        val visited = BooleanArray(Board.CELL_COUNT)
        val queue = ArrayDeque<Int>()
        for (start in 0 until Board.CELL_COUNT) {
            if (!empty[start] || visited[start]) continue
            regions++
            var regionSize = 0
            visited[start] = true
            queue.add(start)
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                regionSize++
                val row = index / Board.SIZE
                val col = index % Board.SIZE
                if (row > 0) enqueueEmpty(index - Board.SIZE, empty, visited, queue)
                if (row < Board.SIZE - 1) enqueueEmpty(index + Board.SIZE, empty, visited, queue)
                if (col > 0) enqueueEmpty(index - 1, empty, visited, queue)
                if (col < Board.SIZE - 1) enqueueEmpty(index + 1, empty, visited, queue)
            }
            if (regionSize > largestRegion) largestRegion = regionSize
        }

        var transitions = 0
        for (row in 0 until Board.SIZE) {
            var previous = true
            for (col in 0 until Board.SIZE) {
                val filled = !empty[row * Board.SIZE + col]
                if (filled != previous) transitions++
                previous = filled
            }
            if (!previous) transitions++
        }
        for (col in 0 until Board.SIZE) {
            var previous = true
            for (row in 0 until Board.SIZE) {
                val filled = !empty[row * Board.SIZE + col]
                if (filled != previous) transitions++
                previous = filled
            }
            if (!previous) transitions++
        }

        var nearLines = 0.0
        for (row in 0 until Board.SIZE) {
            val rowBits = (board ushr (row * Board.SIZE)) and Board.FULL_ROW
            nearLines += nearLineValue(8 - java.lang.Long.bitCount(rowBits))
        }
        for (col in 0 until Board.SIZE) {
            var filled = 0
            for (row in 0 until Board.SIZE) {
                if (Board.isSet(board, row, col)) filled++
            }
            nearLines += nearLineValue(8 - filled)
        }

        score += -w.hole * holes
        score += -w.region * regions
        score += -w.transition * transitions
        score += w.empty * emptyCount
        score += w.largestRegion * largestRegion
        score += w.crowded * maxOf(0, 16 - emptyCount)
        score += nearLines
        if (fitsSquare(board, 3)) score += w.fit3x3
        if (fitsHorizontal(board, 5)) score += w.fit1x5
        if (fitsVertical(board, 5)) score += w.fit5x1
        if (fitsRect(board, 2, 3) || fitsRect(board, 3, 2)) score += w.fit2x3
        return score
    }

    private fun nearLineValue(gaps: Int): Double = when (gaps) {
        1 -> weights.near1
        2 -> weights.near2
        3 -> weights.near3
        else -> 0.0
    }

    private fun enqueueEmpty(
        index: Int,
        empty: BooleanArray,
        visited: BooleanArray,
        queue: ArrayDeque<Int>
    ) {
        if (empty[index] && !visited[index]) {
            visited[index] = true
            queue.add(index)
        }
    }

    private fun fitsSquare(board: Long, size: Int): Boolean {
        for (row in 0..Board.SIZE - size) {
            for (col in 0..Board.SIZE - size) {
                if (areaFree(board, row, col, size, size)) return true
            }
        }
        return false
    }

    private fun fitsHorizontal(board: Long, length: Int): Boolean {
        for (row in 0 until Board.SIZE) {
            for (col in 0..Board.SIZE - length) {
                if (areaFree(board, row, col, 1, length)) return true
            }
        }
        return false
    }

    private fun fitsVertical(board: Long, length: Int): Boolean {
        for (row in 0..Board.SIZE - length) {
            for (col in 0 until Board.SIZE) {
                if (areaFree(board, row, col, length, 1)) return true
            }
        }
        return false
    }

    private fun fitsRect(board: Long, height: Int, width: Int): Boolean {
        for (row in 0..Board.SIZE - height) {
            for (col in 0..Board.SIZE - width) {
                if (areaFree(board, row, col, height, width)) return true
            }
        }
        return false
    }

    private fun areaFree(
        board: Long,
        row: Int,
        col: Int,
        height: Int,
        width: Int
    ): Boolean {
        for (r in row until row + height) {
            for (c in col until col + width) {
                if (Board.isSet(board, r, c)) return false
            }
        }
        return true
    }

    private fun permutations(items: List<IndexedPiece>): List<List<IndexedPiece>> {
        if (items.size <= 1) return listOf(items)
        val result = mutableListOf<List<IndexedPiece>>()
        for (i in items.indices) {
            val rest = items.toMutableList()
            val head = rest.removeAt(i)
            for (tail in permutations(rest)) {
                result.add(listOf(head) + tail)
            }
        }
        return result
    }

    private data class IndexedPiece(val slotIndex: Int, val piece: Piece)

    private data class SearchResult(
        val board: Long,
        val moves: List<Move>,
        val moveLines: List<Int>,
        val score: Double,
        val linesCleared: Int,
        val placedPieces: Int,
        val finalLevel: Int,
        val finalStreak: Int
    )

    private class CandidateTracker(private val maxSize: Int) {
        val complete = mutableListOf<SearchResult>()
        val partial = mutableListOf<SearchResult>()

        fun consider(result: SearchResult, totalPieces: Int) {
            val list = if (result.placedPieces == totalPieces) complete else partial
            val existing = list.indexOfFirst { it.board == result.board }
            if (existing >= 0) {
                if (result.score > list[existing].score) list[existing] = result
                return
            }
            if (list.size < maxSize) {
                list.add(result)
                list.sortByDescending { it.score }
            } else if (result.score > list.last().score) {
                list[list.size - 1] = result
                list.sortByDescending { it.score }
            }
        }
    }
}
