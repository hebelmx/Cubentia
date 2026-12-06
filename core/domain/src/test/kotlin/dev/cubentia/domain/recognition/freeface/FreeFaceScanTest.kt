package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.RgbColor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** [FreeFaceScan] on clean single-face reads; recorded sessions are covered by [FreeFaceParityTest]. */
class FreeFaceScanTest {
    private val rgb =
        mapOf(
            'W' to RgbColor(225.0, 230.0, 225.0),
            'R' to RgbColor(210.0, 50.0, 45.0),
            'G' to RgbColor(60.0, 210.0, 60.0),
            'Y' to RgbColor(225.0, 240.0, 10.0),
            'O' to RgbColor(250.0, 115.0, 20.0),
            'B' to RgbColor(40.0, 115.0, 205.0),
        )
    private val quad = Quad2D(listOf(Point2D(0.0, 0.0), Point2D(90.0, 0.0), Point2D(90.0, 90.0), Point2D(0.0, 90.0)))

    /** One read of face [face] of [net], turned by [turns] quarter turns. */
    private fun read(
        net: String,
        face: Int,
        turns: Int,
        quality: Double = 1.0,
        glare: Boolean = false,
    ) = QuadObservation(
        quad = quad,
        cellRgbs = List(QuadObservation.CELLS) { rgb.getValue(net[face * QuadObservation.CELLS + FreeFaceTables.ROT[turns][it]]) },
        cellQualities = List(QuadObservation.CELLS) { quality },
        sharpness = 1.0,
        hasGlare = glare,
    )

    /** Shows every face [rounds] times, one read per frame, 10 frames a second; returns every decode. */
    private fun scan(
        net: String,
        rounds: Int,
        scan: FreeFaceScan = FreeFaceScan(),
        quality: Double = 1.0,
    ): List<FreeFaceStep> {
        var frame = 0
        return (0 until rounds * FreeFaceTables.FACES).mapNotNull {
            val face = it % FreeFaceTables.FACES
            scan.onFrame(frame, frame++ * FRAME_MS, listOf(read(net, face, (it + face) % FreeFaceTables.TURNS, quality)))
        }
    }

    @Test
    fun `a scrambled cube read face by face in any rotation is accepted as that cube`() {
        val steps = scan(SCRAMBLED, rounds = 6)
        val last = steps.last()
        val decode = last.decode as FreeFaceDecode.Legal
        assertEquals(SCRAMBLED, decode.net)
        assertEquals(1, decode.alternatives)
        assertEquals(0, decode.fixedFaces)
        assertTrue(decode.colorMargin > 0)
        assertTrue(decode.support.all { it in 3..6 })
        assertEquals(decode.facelets, checkNotNull(last.accepted).toFacelets())
    }

    @Test
    fun `no decode before a second has passed, and no faces before each was read three times`() {
        val scan = FreeFaceScan()
        assertNull(scan.onFrame(0, 5_000, emptyList()))
        assertEquals(FreeFaceDecode.NotEnoughFaces, scan.onFrame(1, 5_100, listOf(read(SCRAMBLED, 0, 0)))?.decode)
        assertNull(scan.onFrame(2, 5_200, listOf(read(SCRAMBLED, 1, 0))))
        assertNull(scan.onFrame(3, 6_050, emptyList()))
        assertNotNull(scan.onFrame(4, 6_100, listOf(read(SCRAMBLED, 2, 0))))
        val twoRounds = scan(SCRAMBLED, rounds = 2)
        assertTrue(twoRounds.all { it.decode == FreeFaceDecode.NotEnoughFaces && it.accepted == null })
    }

    @Test
    fun `weak reads never count as faces`() {
        assertTrue(scan(SCRAMBLED, rounds = 6, quality = 0.2).isEmpty())
        val scan = FreeFaceScan()
        assertNull(scan.onFrame(0, 0, listOf(read(SCRAMBLED, 0, 0, glare = true), read(SCRAMBLED, 1, 0, quality = 0.0))))
    }

    @Test
    fun `a cube one turn from solved fits several cubes and is not accepted`() {
        val last = scan(ONE_TURN, rounds = 6).last()
        val decode = last.decode as FreeFaceDecode.Legal
        assertTrue(decode.alternatives > 1)
        assertNull(last.accepted)
    }

    @Test
    fun `the solved cube is accepted, and an impossible cube is not`() {
        val solved = scan(SOLVED, rounds = 6).last()
        assertEquals(CubeState.SOLVED, solved.accepted)
        val swapped =
            StringBuilder(SCRAMBLED)
                .also {
                    it[1] = SCRAMBLED[3]
                    it[3] = SCRAMBLED[1]
                }.toString()
        val last = scan(swapped, rounds = 6).last()
        assertTrue(last.decode is FreeFaceDecode.NoLegalCube)
        assertNull(last.accepted)
    }

    private companion object {
        const val FRAME_MS = 100L
        const val SOLVED = "WWWWWWWWWRRRRRRRRRGGGGGGGGGYYYYYYYYYOOOOOOOOOBBBBBBBBB"

        /** `R F L U R F` from solved. */
        const val SCRAMBLED = "BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR"

        /** `U` from solved. */
        const val ONE_TURN = "WWWWWWWWWBBBRRRRRRRRRGGGGGGYYYYYYYYYGGGOOOOOOOOOBBBBBB"
    }
}
