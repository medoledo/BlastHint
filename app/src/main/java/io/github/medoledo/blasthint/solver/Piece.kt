package io.github.medoledo.blasthint.solver

data class Piece(
    val rows: Int,
    val cols: Int,
    val cells: List<Cell>
) {
    data class Cell(val row: Int, val col: Int)

    data class Placement(val row: Int, val col: Int, val mask: Long)

    val size: Int get() = cells.size

    fun allPlacements(): List<Placement> = cachedPlacements

    fun legalPlacements(board: Long): List<Placement> =
        cachedPlacements.filter { (it.mask and board) == 0L }

    fun maskAt(top: Int, left: Int): Long {
        var mask = 0L
        for (cell in cells) {
            mask = mask or Board.bit(top + cell.row, left + cell.col)
        }
        return mask
    }

    private val cachedPlacements: List<Placement> by lazy { buildPlacements() }

    companion object {
        /**
         * True when [cells] (normalized into a rows x cols grid) form one
         * shape using 8-neighbor adjacency, so diagonal pieces like a
         * staircase count as connected.
         */
        fun isConnectedShape(rows: Int, cols: Int, cells: List<Cell>): Boolean {
            if (cells.isEmpty()) return false
            val filled = cells.map { it.row * cols + it.col }.toHashSet()
            val visited = HashSet<Int>()
            val queue = ArrayDeque<Int>()
            val start = cells.first().row * cols + cells.first().col
            queue.add(start)
            visited.add(start)
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                val row = index / cols
                val col = index % cols
                for (dr in -1..1) {
                    for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val r = row + dr
                        val c = col + dc
                        if (r !in 0 until rows || c !in 0 until cols) continue
                        val next = r * cols + c
                        if (next in filled && visited.add(next)) queue.add(next)
                    }
                }
            }
            return visited.size == filled.size
        }
    }

    private fun buildPlacements(): List<Placement> {
        val result = mutableListOf<Placement>()
        for (top in 0..Board.SIZE - rows) {
            for (left in 0..Board.SIZE - cols) {
                var mask = 0L
                for (cell in cells) {
                    mask = mask or Board.bit(top + cell.row, left + cell.col)
                }
                result.add(Placement(top, left, mask))
            }
        }
        return result
    }
}
