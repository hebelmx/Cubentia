package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.FaceletTables

/**
 * Cube tables of the free-order face scan (`tools/quick-scan-freeface-spike/cube.py`): URFDLB net, color index = home
 * face index (`W R G Y O B`), 3×3 grid turns, face neighbours and the legality test of a net whose centers are home.
 */
internal object FreeFaceTables {
    const val FACES = 6
    const val CELLS = 9
    const val CENTER = 4
    const val TURNS = 4
    const val RING_SIZE = 8
    const val STICKERS = FACES * CELLS

    /** Sticker characters by color index, as in recorded session nets. */
    const val COLOR_CHARS = "WRGYOB"

    /** `ROT[k][p]`: the cell of a grid that is at cell `p` after `k` clockwise quarter turns. */
    val ROT: Array<IntArray> =
        arrayOf(
            intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8),
            intArrayOf(6, 3, 0, 7, 4, 1, 8, 5, 2),
            intArrayOf(8, 7, 6, 5, 4, 3, 2, 1, 0),
            intArrayOf(2, 5, 8, 1, 4, 7, 0, 3, 6),
        )

    /** The 8 outer cells clockwise from the top-left one; turning the grid by `k` moves the ring by `2k`. */
    val RING: IntArray = intArrayOf(0, 1, 2, 5, 8, 7, 6, 3)

    /** `NEIGHBOUR[f][side]`: the face across side top, right, bottom, left of face `f` in the net. */
    val NEIGHBOUR: Array<IntArray> =
        arrayOf(
            intArrayOf(5, 1, 2, 4),
            intArrayOf(0, 5, 3, 2),
            intArrayOf(0, 1, 3, 4),
            intArrayOf(2, 1, 5, 4),
            intArrayOf(0, 2, 3, 5),
            intArrayOf(0, 4, 3, 1),
        )

    private val OPPOSITE: IntArray = intArrayOf(3, 4, 5, 0, 1, 2)
    private const val CORNERS = 8
    private const val EDGES = 12
    private const val CORNER_FACETS = 3
    private const val EDGE_FACETS = 2
    private val cornerCells: Array<IntArray> = FaceletTables.CORNER_FACELETS.map { it.toIntArray() }.toTypedArray()
    private val edgeCells: Array<IntArray> = FaceletTables.EDGE_FACELETS.map { it.toIntArray() }.toTypedArray()

    /** Colors of a corner (read in slot facet order) to `piece * 3 + twist`, or -1 when no corner shows them. */
    private val cornerLut = IntArray(FACES * FACES * FACES) { -1 }

    /** Colors of an edge to `piece * 2 + flip`, or -1. */
    private val edgeLut = IntArray(FACES * FACES) { -1 }

    init {
        for (piece in 0 until CORNERS) {
            for (twist in 0 until CORNER_FACETS) {
                val c = IntArray(CORNER_FACETS) { cornerCells[piece][(it + twist) % CORNER_FACETS] / CELLS }
                cornerLut[(c[0] * FACES + c[1]) * FACES + c[2]] = piece * CORNER_FACETS + twist
            }
        }
        for (piece in 0 until EDGES) {
            for (flip in 0 until EDGE_FACETS) {
                val c = IntArray(EDGE_FACETS) { edgeCells[piece][(it + flip) % EDGE_FACETS] / CELLS }
                edgeLut[c[0] * FACES + c[1]] = piece * EDGE_FACETS + flip
            }
        }
    }

    /** Where side [side] of a grid is after [turns] clockwise quarter turns. */
    fun sideAfter(
        turns: Int,
        side: Int,
    ): Int = (side + turns) % TURNS

    /** True when [net] (54 color indices, centers home) is a cube that can be reached by turning a solved one. */
    fun isLegal(net: IntArray): Boolean {
        val corners = IntArray(CORNERS)
        var seen = 0
        var twist = 0
        for (slot in 0 until CORNERS) {
            val cells = cornerCells[slot]
            val found = cornerLut[(net[cells[0]] * FACES + net[cells[1]]) * FACES + net[cells[2]]]
            if (found < 0) return false
            val piece = found / CORNER_FACETS
            if (seen and (1 shl piece) != 0) return false
            seen = seen or (1 shl piece)
            twist += found % CORNER_FACETS
            corners[slot] = piece
        }
        if (twist % CORNER_FACETS != 0) return false
        val edges = IntArray(EDGES)
        seen = 0
        var flip = 0
        for (slot in 0 until EDGES) {
            val cells = edgeCells[slot]
            val found = edgeLut[net[cells[0]] * FACES + net[cells[1]]]
            if (found < 0) return false
            val piece = found / EDGE_FACETS
            if (seen and (1 shl piece) != 0) return false
            seen = seen or (1 shl piece)
            flip += found % EDGE_FACETS
            edges[slot] = piece
        }
        return flip % EDGE_FACETS == 0 && parity(corners) == parity(edges)
    }

    /**
     * Every face of [net] shows only its own color and the opposite one (solved, checkerboards, half-turn patterns). On
     * these a misread sticker pair can give another legal cube, so legality alone is weak evidence.
     */
    fun isTwoColorPattern(net: IntArray): Boolean = (0 until STICKERS).all { net[it] == it / CELLS || net[it] == OPPOSITE[it / CELLS] }

    private fun parity(permutation: IntArray): Int {
        val visited = BooleanArray(permutation.size)
        var odd = 0
        for (start in permutation.indices) {
            var length = 0
            var at = start
            while (!visited[at]) {
                visited[at] = true
                at = permutation[at]
                length++
            }
            if (length > 0) odd = odd xor ((length - 1) and 1)
        }
        return odd
    }
}
