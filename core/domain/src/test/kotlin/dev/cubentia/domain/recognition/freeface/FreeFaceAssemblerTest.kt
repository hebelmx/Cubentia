package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.RgbColor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** [FreeFaceAssembler] on built reads: the cases the recordings and [FreeFaceScanTest] do not pin down. */
class FreeFaceAssemblerTest {
    private val rgb =
        mapOf(
            'W' to RgbColor(225.0, 230.0, 225.0),
            'R' to RED,
            'G' to RgbColor(60.0, 210.0, 60.0),
            'Y' to RgbColor(225.0, 240.0, 10.0),
            'O' to ORANGE,
            'B' to RgbColor(40.0, 115.0, 205.0),
        )
    private val left = square(0.0)
    private val right = square(SIDE)

    private fun square(x: Double) = Quad2D(listOf(Point2D(x, 0.0), Point2D(x + SIDE, 0.0), Point2D(x + SIDE, SIDE), Point2D(x, SIDE)))

    private fun cells(
        face: Int,
        turns: Int,
        orange: RgbColor = ORANGE,
        center: RgbColor? = null,
        net: String = SCRAMBLED,
    ): List<RgbColor> =
        List(FreeFaceTables.CELLS) {
            val sticker = net[face * FreeFaceTables.CELLS + FreeFaceTables.ROT[turns][it]]
            when {
                it == FreeFaceTables.CENTER && center != null -> center
                sticker == 'O' -> orange
                else -> rgb.getValue(sticker)
            }
        }

    /**
     * A scan whose second grouping loses a face. The white face is read 30 times with its two orange stickers in a
     * reddish orange, so the first palette's orange is reddish; the other faces are read 3 times. One read of the
     * orange face has a center between red and that reddish orange: orange for the first palette, red for the named
     * colors (whose orange is the median of the nine orange stickers, the plain one). Grouped again with the named
     * colors, the orange face keeps only 2 reads and the first grouping is kept.
     */
    private fun scanWhoseSecondGroupingFails(): FreeFaceAssembler {
        val assembler = FreeFaceAssembler()
        var frame = 0
        // Three frames show the white face with the red face on its right, the red face's top edge against it.
        repeat(TWO_FACE_FRAMES) {
            assembler.add(frame, left, cells(WHITE_FACE, 0, orange = REDDISH_ORANGE), colorOk = true)
            assembler.add(frame++, right, cells(RED_FACE, RED_TOP_TO_THE_LEFT), colorOk = true)
        }
        repeat(
            WHITE_READS - TWO_FACE_FRAMES,
        ) { assembler.add(frame++, left, cells(WHITE_FACE, 0, orange = REDDISH_ORANGE), colorOk = true) }
        for (face in listOf(GREEN_FACE, YELLOW_FACE, ORANGE_FACE, BLUE_FACE)) {
            repeat(FEW_READS) {
                val center = BETWEEN_RED_AND_ORANGE.takeIf { _ -> face == ORANGE_FACE && it == FEW_READS - 1 }
                assembler.add(frame++, left, cells(face, it, center = center), colorOk = true)
            }
        }
        return assembler
    }

    @Test
    fun `when the second grouping loses a face, the first grouping's certain reads still vote on how faces touch`() {
        val decode = scanWhoseSecondGroupingFails().decode() as FreeFaceDecode.Legal
        assertEquals(SCRAMBLED, decode.net)
        // The white and the red face were fixed by the three frames that show both.
        assertEquals(2, decode.fixedFaces)
        assertEquals(1, decode.alternatives)
        // A scrambled cube is the only legal one without any vote.
        assertEquals(false, decode.uniqueByVotes)
        assertEquals(FreeFaceTables.FACES, decode.sides.size)
    }

    /**
     * The cube one move from solved (`R`), every face read three times on its own: two legal cubes fit, the cube and its
     * mirror (`L'`). Then [TWO_FACE_FRAMES] frames show a uniform face, in [uniform], with the white face on its right:
     * the white face's left edge, the side away from its odd column, against it. On the real cube that face is the
     * orange one. The uniform reads are weak, as an oblique face is, so they take no part in the colors.
     */
    private fun oneMoveFromSolved(uniform: RgbColor?): FreeFaceDecode.Legal {
        val assembler = FreeFaceAssembler()
        var frame = 0
        for (face in 0 until FreeFaceTables.FACES) {
            repeat(FEW_READS) { assembler.add(frame++, left, cells(face, it, net = ONE_MOVE), colorOk = true) }
        }
        if (uniform != null) {
            repeat(TWO_FACE_FRAMES) {
                assembler.add(frame, left, List(FreeFaceTables.CELLS) { uniform }, colorOk = false)
                assembler.add(frame++, right, cells(WHITE_FACE, 0, net = ONE_MOVE), colorOk = true)
            }
        }
        return assembler.decode() as FreeFaceDecode.Legal
    }

    @Test
    fun `a cube one move from solved fits two cubes until two-face frames settle it, and the decode says the votes did`() {
        val alone = oneMoveFromSolved(uniform = null)
        assertEquals(listOf(2, 0, false), listOf(alone.alternatives, alone.fixedFaces, alone.uniqueByVotes))
        assertEquals(MIRROR, alone.net)
        val settled = oneMoveFromSolved(uniform = ORANGE)
        assertEquals(ONE_MOVE, settled.net)
        assertEquals(listOf(1, 2, true), listOf(settled.alternatives, settled.fixedFaces, settled.uniqueByVotes))
    }

    @Test
    fun `a two-face frame with a read between two colors casts no vote`() {
        // The orange face read dark, between red and orange (the Lenovo recording of Story 10.41): the frames vote on
        // nothing, and both cubes still fit. Before the fix they voted for the red face and settled on the mirror.
        val weak = oneMoveFromSolved(uniform = BETWEEN_RED_AND_ORANGE)
        assertEquals(listOf(2, 0, false), listOf(weak.alternatives, weak.fixedFaces, weak.uniqueByVotes))
        // Not covered by that rule: the same frames read clearly as red settle on the mirror cube. The decode says it is
        // unique only by votes, so the scan waits for the same cube three decodes in a row (FreeFaceScanTest).
        val wrong = oneMoveFromSolved(uniform = RED)
        assertEquals(MIRROR, wrong.net)
        assertEquals(listOf(1, 2, true), listOf(wrong.alternatives, wrong.fixedFaces, wrong.uniqueByVotes))
    }

    @Test
    fun `reset forgets every read`() {
        val assembler = scanWhoseSecondGroupingFails()
        assertTrue(assembler.decode() is FreeFaceDecode.SixFaces)
        assembler.reset()
        assertEquals(FreeFaceDecode.NotEnoughFaces(), assembler.decode())
        assembler.add(0, left, cells(WHITE_FACE, 0), colorOk = false)
        assertEquals(FreeFaceDecode.NotEnoughFaces(), assembler.decode())
    }

    private companion object {
        const val SIDE = 90.0
        const val WHITE_FACE = 0
        const val RED_FACE = 1
        const val GREEN_FACE = 2
        const val YELLOW_FACE = 3
        const val ORANGE_FACE = 4
        const val BLUE_FACE = 5
        const val RED_TOP_TO_THE_LEFT = 3
        const val TWO_FACE_FRAMES = 3
        const val WHITE_READS = 30
        const val FEW_READS = 3

        /** `R F L U R F` from solved. */
        const val SCRAMBLED = "BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR"

        /** `R` from solved, and its mirror `L'`: the same six faces, the striped ones turned half a turn. */
        const val ONE_MOVE = "WWGWWGWWGRRRRRRRRRGGYGGYGGYYYBYYBYYBOOOOOOOOOWBBWBBWBB"
        const val MIRROR = "GWWGWWGWWRRRRRRRRRYGGYGGYGGBYYBYYBYYOOOOOOOOOBBWBBWBBW"
        val RED = RgbColor(210.0, 50.0, 45.0)
        val ORANGE = RgbColor(250.0, 115.0, 20.0)

        /** 60% and 40% of the way from [RED] to [ORANGE]. */
        val REDDISH_ORANGE = RgbColor(234.0, 89.0, 30.0)
        val BETWEEN_RED_AND_ORANGE = RgbColor(226.0, 76.0, 35.0)
    }
}
