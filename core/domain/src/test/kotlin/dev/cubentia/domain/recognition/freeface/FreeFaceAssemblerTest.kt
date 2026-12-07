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
    ): List<RgbColor> =
        List(FreeFaceTables.CELLS) {
            val sticker = SCRAMBLED[face * FreeFaceTables.CELLS + FreeFaceTables.ROT[turns][it]]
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
        assertEquals(FreeFaceTables.FACES, decode.sides.size)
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
        val RED = RgbColor(210.0, 50.0, 45.0)
        val ORANGE = RgbColor(250.0, 115.0, 20.0)

        /** 60% and 40% of the way from [RED] to [ORANGE]. */
        val REDDISH_ORANGE = RgbColor(234.0, 89.0, 30.0)
        val BETWEEN_RED_AND_ORANGE = RgbColor(226.0, 76.0, 35.0)
    }
}
