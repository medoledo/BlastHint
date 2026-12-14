package io.github.medoledo.blasthint.solver

/**
 * The standard Block Blast piece catalog, used to validate parsed tray pieces
 * and to estimate future combo opportunities. The game's exact table is not
 * published; this is the common 37-shape set plus the diagonal shapes seen in
 * the app.
 *
 * All shapes are normalized (min row/col = 0). No rotations are performed:
 * every orientation is its own entry, matching the game's fixed orientations.
 */
object PieceLibrary {

    data class Entry(val piece: Piece, val family: String, val weight: Float)

    private fun shape(vararg rows: String): Piece {
        val cells = mutableListOf<Piece.Cell>()
        rows.forEachIndexed { row, line ->
            line.forEachIndexed { col, ch ->
                if (ch == 'X') cells.add(Piece.Cell(row, col))
            }
        }
        val height = rows.size
        val width = rows.maxOf { it.length }
        return Piece(height, width, cells)
    }

    private fun entry(family: String, weight: Float, vararg rows: String): Entry =
        Entry(shape(*rows), family, weight)

    val entries: List<Entry> = buildList {
        add(entry("single", 0.40f, "X"))

        add(entry("line2", 0.90f, "XX"))
        add(entry("line2", 0.90f, "X", "X"))
        add(entry("line3", 1.00f, "XXX"))
        add(entry("line3", 1.00f, "X", "X", "X"))
        add(entry("line4", 0.70f, "XXXX"))
        add(entry("line4", 0.70f, "X", "X", "X", "X"))
        add(entry("line5", 0.45f, "XXXXX"))
        add(entry("line5", 0.45f, "X", "X", "X", "X", "X"))

        add(entry("square2", 1.00f, "XX", "XX"))
        add(entry("square3", 0.25f, "XXX", "XXX", "XXX"))
        add(entry("rect23", 0.45f, "XXX", "XXX"))
        add(entry("rect32", 0.45f, "XX", "XX", "XX"))

        add(entry("corner3", 1.00f, "XX", "X."))
        add(entry("corner3", 1.00f, "XX", ".X"))
        add(entry("corner3", 1.00f, "X.", "XX"))
        add(entry("corner3", 1.00f, ".X", "XX"))

        add(entry("l4", 0.75f, "X.", "X.", "XX"))
        add(entry("l4", 0.75f, ".X", ".X", "XX"))
        add(entry("l4", 0.75f, "XX", "X.", "X."))
        add(entry("l4", 0.75f, "XX", ".X", ".X"))
        add(entry("l4", 0.75f, "XXX", "X.."))
        add(entry("l4", 0.75f, "XXX", "..X"))
        add(entry("l4", 0.75f, "X..", "XXX"))
        add(entry("l4", 0.75f, "..X", "XXX"))

        add(entry("t4", 0.70f, "XXX", ".X."))
        add(entry("t4", 0.70f, ".X.", "XXX"))
        add(entry("t4", 0.70f, ".X", "XX", ".X"))
        add(entry("t4", 0.70f, "X.", "XX", "X."))

        add(entry("sz4", 0.70f, ".XX", "XX."))
        add(entry("sz4", 0.70f, "XX.", ".XX"))
        add(entry("sz4", 0.70f, "X.", "XX", ".X"))
        add(entry("sz4", 0.70f, ".X", "XX", "X."))

        add(entry("bigCorner", 0.35f, "XXX", "X..", "X.."))
        add(entry("bigCorner", 0.35f, "XXX", "..X", "..X"))
        add(entry("bigCorner", 0.35f, "X..", "X..", "XXX"))
        add(entry("bigCorner", 0.35f, "..X", "..X", "XXX"))

        add(entry("diag2", 0.50f, "X.", ".X"))
        add(entry("diag2", 0.50f, ".X", "X."))
        add(entry("diag3", 0.30f, "X..", ".X.", "..X"))
        add(entry("diag3", 0.30f, "..X", ".X.", "X.."))
    }

    val shapes: List<Piece> = entries.map { it.piece }

    private val bySignature: Map<String, Piece> =
        entries.associate { signature(it.piece) to it.piece }

    private val weightBySignature: Map<String, Float> =
        entries.associate { signature(it.piece) to it.weight }

    fun signature(piece: Piece): String = signature(piece.rows, piece.cols, piece.cells)

    private fun signature(rows: Int, cols: Int, cells: List<Piece.Cell>): String {
        val sorted = cells.sortedWith(compareBy({ it.row }, { it.col }))
        return "$rows x $cols:" + sorted.joinToString(";") { "${it.row},${it.col}" }
    }

    fun normalize(cells: List<Piece.Cell>): Piece? {
        if (cells.isEmpty()) return null
        val minRow = cells.minOf { it.row }
        val minCol = cells.minOf { it.col }
        val normalized = cells
            .map { Piece.Cell(it.row - minRow, it.col - minCol) }
            .distinctBy { it.row to it.col }
        val rows = normalized.maxOf { it.row } + 1
        val cols = normalized.maxOf { it.col } + 1
        if (rows > 5 || cols > 5 || normalized.size > 9) return null
        return Piece(rows, cols, normalized.sortedWith(compareBy({ it.row }, { it.col })))
    }

    fun find(cells: List<Piece.Cell>): Piece? {
        val normalized = normalize(cells) ?: return null
        return bySignature[signature(normalized)]
    }

    fun isValid(piece: Piece): Boolean = find(piece.cells) != null

    fun weightOf(piece: Piece): Float {
        val normalized = normalize(piece.cells) ?: return 0f
        return weightBySignature[signature(normalized)] ?: 0f
    }

    data class FutureStats(
        val pSingleClear: Float,
        val pDoubleClear: Float,
        val pTripleClear: Float,
        val fits3x3: Boolean,
        val fits1x5: Boolean,
        val fits2x3: Boolean,
        val totalOptions: Int,
        val placeableShapes: Int = 0
    ) {
        fun clearWithin(window: Int): Float {
            if (window <= 0 || pSingleClear <= 0f) return 0f
            return 1f - Math.pow((1f - pSingleClear).toDouble(), window.toDouble()).toFloat()
        }

        fun doubleWithin(window: Int): Float {
            if (window <= 0 || pDoubleClear <= 0f) return 0f
            return 1f - Math.pow((1f - pDoubleClear).toDouble(), window.toDouble()).toFloat()
        }
    }

    /**
     * Probability that a randomly dealt next piece can clear one / two / three
     * lines in one placement on [board], weighted by the catalog. Cheap enough
     * to run on a few dozen candidate boards per hint.
     */
    fun evaluateFuture(board: Long): FutureStats {
        var totalWeight = 0f
        var clearWeight = 0f
        var doubleWeight = 0f
        var tripleWeight = 0f
        var totalOptions = 0
        var placeableShapes = 0
        var fits3x3 = false
        var fits1x5 = false
        var fits2x3 = false

        for (entry in entries) {
            totalWeight += entry.weight
            val placements = entry.piece.legalPlacements(board)
            totalOptions += placements.size
            if (placements.isNotEmpty()) {
                placeableShapes++
                when (entry.family) {
                    "square3" -> fits3x3 = true
                    "line5" -> fits1x5 = true
                    "rect23", "rect32" -> fits2x3 = true
                }
            }
            var hasClear = false
            var hasDouble = false
            var hasTriple = false
            for (placement in placements) {
                val lines = Board.place(board, placement.mask).linesCleared
                if (lines >= 1) hasClear = true
                if (lines >= 2) hasDouble = true
                if (lines >= 3) {
                    hasTriple = true
                    break
                }
            }
            if (hasClear) clearWeight += entry.weight
            if (hasDouble) doubleWeight += entry.weight
            if (hasTriple) tripleWeight += entry.weight
        }

        if (totalWeight <= 0f) {
            return FutureStats(
                0f, 0f, 0f, fits3x3, fits1x5, fits2x3, totalOptions, placeableShapes
            )
        }
        return FutureStats(
            pSingleClear = clearWeight / totalWeight,
            pDoubleClear = doubleWeight / totalWeight,
            pTripleClear = tripleWeight / totalWeight,
            fits3x3 = fits3x3,
            fits1x5 = fits1x5,
            fits2x3 = fits2x3,
            totalOptions = totalOptions,
            placeableShapes = placeableShapes
        )
    }
}
