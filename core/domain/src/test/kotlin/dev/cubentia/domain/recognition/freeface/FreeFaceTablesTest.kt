package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.ValidationResult
import dev.cubentia.domain.method.RandomLegalStates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class FreeFaceTablesTest {
    private fun net(state: CubeState): IntArray =
        state
            .toFacelets()
            .colors
            .map { color -> Face.entries.first { Color.home(it) == color }.ordinal }
            .toIntArray()

    private fun valid(net: IntArray): Boolean =
        CubeValidator.validate(Facelets(net.map { Color.home(Face.entries[it]) })) is ValidationResult.Valid

    @Test
    fun `legality agrees with CubeValidator on legal cubes and on cubes with two stickers swapped`() {
        val random = Random(SEED)
        var illegal = 0
        repeat(STATES) {
            val net = net(RandomLegalStates.randomLegalState(random))
            assertTrue(FreeFaceTables.isLegal(net))
            repeat(SWAPS) {
                val a = outer(random)
                val b = outer(random)
                val swapped = net.copyOf().also { n -> n[a] = net[b].also { _ -> n[b] = net[a] } }
                assertEquals(valid(swapped), FreeFaceTables.isLegal(swapped))
                if (!FreeFaceTables.isLegal(swapped)) illegal++
            }
        }
        assertTrue(illegal > STATES)
    }

    @Test
    fun `a twisted corner, a flipped edge and a swapped pair of pieces are illegal`() {
        val solved = net(CubeState.SOLVED)
        val twisted =
            solved.copyOf().also {
                it[8] = solved[9]
                it[9] = solved[20]
                it[20] = solved[8]
            }
        val flipped =
            solved.copyOf().also {
                it[5] = solved[10]
                it[10] = solved[5]
            }
        val swapped =
            solved.copyOf().also {
                it[5] = solved[7]
                it[7] = solved[5]
                it[10] = solved[19]
                it[19] = solved[10]
            }
        for (net in listOf(twisted, flipped, swapped)) {
            assertFalse(valid(net))
            assertFalse(FreeFaceTables.isLegal(net))
        }
    }

    @Test
    fun `two-color patterns are the solved cube and half-turn patterns, not a scramble`() {
        assertTrue(FreeFaceTables.isTwoColorPattern(net(CubeState.SOLVED)))
        val checkerboard =
            "WYWYWYWYWRORORORORGBGBGBGBGYWYWYWYWYOROROROROBGBGBGBGB"
                .map {
                    FreeFaceTables.COLOR_CHARS.indexOf(
                        it,
                    )
                }.toIntArray()
        assertTrue(FreeFaceTables.isLegal(checkerboard))
        assertTrue(FreeFaceTables.isTwoColorPattern(checkerboard))
        assertFalse(FreeFaceTables.isTwoColorPattern(net(RandomLegalStates.deepScramble(Random(SEED)))))
    }

    @Test
    fun `turning a grid moves its sides and its ring together`() {
        val mid = intArrayOf(1, 5, 7, 3)
        for (k in 0 until FreeFaceTables.TURNS) {
            for (side in 0 until FreeFaceTables.TURNS) {
                assertEquals(mid[side], FreeFaceTables.ROT[k][mid[FreeFaceTables.sideAfter(k, side)]])
            }
            for (q in 0 until FreeFaceTables.RING_SIZE) {
                assertEquals(FreeFaceTables.RING[(q - 2 * k).mod(FreeFaceTables.RING_SIZE)], FreeFaceTables.ROT[k][FreeFaceTables.RING[q]])
            }
        }
        for (face in 0 until FreeFaceTables.FACES) {
            for (neighbour in FreeFaceTables.NEIGHBOUR[face]) assertTrue(face in FreeFaceTables.NEIGHBOUR[neighbour])
        }
    }

    private fun outer(random: Random): Int {
        while (true) {
            val index = random.nextInt(FreeFaceTables.STICKERS)
            if (index % FreeFaceTables.CELLS != FreeFaceTables.CENTER) return index
        }
    }

    private companion object {
        const val SEED = 20261206
        const val STATES = 200
        const val SWAPS = 20
    }
}
