package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.recognition.freeface.FreeFaceTables.CELLS
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.FACES
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.ROT
import dev.cubentia.domain.recognition.freeface.FreeFaceTables.TURNS

/**
 * The sides of a scan as a screen can show them: steady from one decode to the next, which [FreeFaceDecode.sides] are
 * not.
 *
 * Each decode's sides are laid over the tiles already shown. A side goes to the tile it resembles most, in the rotation
 * that resembles it most (when at least five of nine cells agree), so a tile keeps its place and does not spin. A side that no tile is left for is added at the
 * end. A tile that no side of this decode goes to keeps what it showed. So the number of tiles never goes down: it is
 * the most sides any decode has had so far, at most six.
 */
internal class FreeFaceTiles {
    private val tiles = ArrayList<FreeFaceSide>()

    val sides: List<FreeFaceSide> get() = tiles.toList()

    fun update(current: List<FreeFaceSide>) {
        val matches =
            current.indices
                .flatMap { side -> tiles.indices.map { tile -> match(current[side], side, tile) } }
                .sortedByDescending { it.score }
        val placed = BooleanArray(current.size)
        val taken = BooleanArray(tiles.size)
        for (match in matches) {
            if (placed[match.side] || taken[match.tile]) continue
            placed[match.side] = true
            taken[match.tile] = true
            tiles[match.tile] = FreeFaceSide(List(CELLS) { current[match.side].colors[ROT[match.turns][it]] })
        }
        for (side in current.indices) if (!placed[side] && tiles.size < FACES) tiles.add(current[side])
    }

    fun reset() {
        tiles.clear()
    }

    private companion object {
        /** Cells of nine that must agree for a side to be turned to its tile. */
        const val SAME_SIDE = 5
    }

    private class Match(
        val side: Int,
        val tile: Int,
        val turns: Int,
        val score: Int,
    )

    /** The rotation of [side] with the most cells equal to tile [tile]; the first of equals. */
    private fun match(
        side: FreeFaceSide,
        sideIndex: Int,
        tile: Int,
    ): Match {
        val shown = tiles[tile].colors
        val scores = IntArray(TURNS) { turns -> (0 until CELLS).count { side.colors[ROT[turns][it]] == shown[it] } }
        val best = scores.indices.maxBy { scores[it] }
        // Too unlike the tile to be the same side: nothing says how it should be turned, so it stays as read.
        return Match(sideIndex, tile, if (scores[best] < SAME_SIDE) 0 else best, scores[best])
    }
}
