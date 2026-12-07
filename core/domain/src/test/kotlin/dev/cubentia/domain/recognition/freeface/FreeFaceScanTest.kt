package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.RgbColor
import dev.cubentia.domain.text.Text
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
            // A white sticker read nearer to yellow than to white.
            'w' to RgbColor(225.0, 238.0, 60.0),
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
    ): List<FreeFaceStep> = scanWithProgress(net, rounds, scan, quality).map { it.first }

    /** [scan] with the scan's progress right after each decode; [firstFrame] continues an earlier call. */
    private fun scanWithProgress(
        net: String,
        rounds: Int,
        scan: FreeFaceScan,
        quality: Double = 1.0,
        firstFrame: Int = 0,
    ): List<Pair<FreeFaceStep, FreeFaceProgress>> {
        var frame = firstFrame
        return (0 until rounds * FreeFaceTables.FACES).mapNotNull {
            val face = it % FreeFaceTables.FACES
            scan
                .onFrame(frame, frame++ * FRAME_MS, listOf(read(net, face, (it + face) % FreeFaceTables.TURNS, quality)))
                ?.let { step -> step to scan.progress }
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
        assertEquals(FreeFaceDecode.NotEnoughFaces(), scan.onFrame(1, 5_100, listOf(read(SCRAMBLED, 0, 0)))?.decode)
        assertNull(scan.onFrame(2, 5_200, listOf(read(SCRAMBLED, 1, 0))))
        assertNull(scan.onFrame(3, 6_050, emptyList()))
        assertNotNull(scan.onFrame(4, 6_100, listOf(read(SCRAMBLED, 2, 0))))
        val twoRounds = scan(SCRAMBLED, rounds = 2)
        assertTrue(twoRounds.all { it.decode is FreeFaceDecode.NotEnoughFaces && it.accepted == null })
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
        val last = scan(SWAPPED, rounds = 6).last()
        assertTrue(last.decode is FreeFaceDecode.NoLegalCube)
        assertNull(last.accepted)
    }

    /** Face [face] of [net] as a side, in the rotation [scan] first shows it in. */
    private fun sideAsFirstShown(
        net: String,
        face: Int,
        turns: Int = (2 * face) % FreeFaceTables.TURNS,
    ) = FreeFaceSide(
        List(FreeFaceTables.CELLS) {
            val sticker = net[face * FreeFaceTables.CELLS + FreeFaceTables.ROT[turns][it]]
            Color.home(Face.entries[FreeFaceTables.COLOR_CHARS.indexOf(sticker.uppercaseChar())])
        },
    )

    @Test
    fun `a new scan has seen no side and asks to show every side`() {
        val progress = FreeFaceScan().progress
        assertEquals(emptyList<FreeFaceSide>(), progress.sides)
        assertEquals(FreeFaceCue.TurnToShowEverySide(0), progress.cue)
        assertEquals(Text("msg.quick-scan.free.turn-all-sides", mapOf("count" to 0)), progress.cue.toText())
    }

    @Test
    fun `four faces read three times are four sides as read, first seen first`() {
        val scan = FreeFaceScan()
        val order = listOf(3, 1, 0, 2)
        var frame = 0
        repeat(3 * order.size) {
            val face = order[it % order.size]
            // Later reads of a face are turned; a side keeps the rotation of its first read.
            val turns = if (it < order.size) 0 else (it + face) % FreeFaceTables.TURNS
            scan.onFrame(frame, frame++ * FRAME_MS, listOf(read(SCRAMBLED, face, turns)))
        }
        // A face read twice is not a side yet.
        repeat(2) { scan.onFrame(frame, frame++ * FRAME_MS, listOf(read(SCRAMBLED, 4, it))) }
        // The face seen last gets the most reads: the order is by first sight, not by number of reads.
        repeat(2) { scan.onFrame(frame, frame++ * FRAME_MS, listOf(read(SCRAMBLED, order.last(), it))) }
        val step = checkNotNull(scan.onFrame(frame, frame * FRAME_MS + LATER_MS, listOf(read(SCRAMBLED, order.last(), 0))))
        val expected = order.map { sideAsFirstShown(SCRAMBLED, it, turns = 0) }
        assertEquals(FreeFaceDecode.NotEnoughFaces(expected), step.decode)
        assertNull(step.accepted)
        assertEquals(FreeFaceProgress(expected, FreeFaceCue.TurnToShowEverySide(4)), scan.progress)
        assertEquals(Text("msg.quick-scan.free.turn-all-sides", mapOf("count" to 4)), scan.progress.cue.toText())
    }

    @Test
    fun `an accepted scan shows six sides as read and the all verified cue`() {
        val scan = FreeFaceScan()
        assertNotNull(scan(SCRAMBLED, rounds = 6, scan = scan).last().accepted)
        // The face seen last gets the most reads: the order is by first sight, not by number of reads.
        val lastFace = FreeFaceTables.FACES - 1
        val more =
            (6 * FreeFaceTables.FACES until 8 * FreeFaceTables.FACES).mapNotNull {
                scan.onFrame(it, it * FRAME_MS, listOf(read(SCRAMBLED, lastFace, it % FreeFaceTables.TURNS)))
            }
        val last = more.last()
        assertNotNull(last.accepted)
        val expected = List(FreeFaceTables.FACES) { sideAsFirstShown(SCRAMBLED, it) }
        assertEquals(expected, last.decode.sides)
        assertEquals(FreeFaceProgress(expected, FreeFaceCue.AllVerified), scan.progress)
        assertEquals(Text("msg.quick-scan.free.all-verified"), scan.progress.cue.toText())
    }

    @Test
    fun `six sides that fit several cubes or none ask for two sides at once`() {
        for (net in listOf(ONE_TURN, SWAPPED)) {
            val scan = FreeFaceScan()
            val last = scan(net, rounds = 6, scan = scan).last()
            assertNull(last.accepted)
            assertEquals(List(FreeFaceTables.FACES) { sideAsFirstShown(net, it) }, scan.progress.sides)
            assertEquals(FreeFaceCue.ShowTwoSides, scan.progress.cue)
            assertEquals(Text("msg.quick-scan.free.show-two-sides"), scan.progress.cue.toText())
        }
    }

    @Test
    fun `a two-color pattern with a sticker nearer another color is held back until it is read four times in a row`() {
        val scan = FreeFaceScan()
        val steps = scanWithProgress(OFF_WHITE_SOLVED, rounds = 9, scan = scan)
        val held = steps.filter { (step, _) -> step.decode is FreeFaceDecode.Legal && step.accepted == null }
        assertEquals(3, held.size)
        // The sides show the named colors: the off-white sticker counts as white.
        val sides = List(FreeFaceTables.FACES) { sideAsFirstShown(SOLVED, it) }
        for ((step, progress) in held) {
            val decode = step.decode as FreeFaceDecode.Legal
            assertEquals(SOLVED, decode.net)
            assertEquals(1, decode.alternatives)
            assertTrue(decode.colorMargin < 0)
            assertEquals(FreeFaceProgress(sides, FreeFaceCue.ShowTwoSides), progress)
        }
        assertEquals(CubeState.SOLVED, steps.last().first.accepted)
        assertEquals(FreeFaceProgress(sides, FreeFaceCue.AllVerified), steps.last().second)
    }

    private fun legal(
        net: String,
        alternatives: Int = 1,
        uniqueByVotes: Boolean = alternatives == 1,
        colorMargin: Double = 20.0,
    ) = FreeFaceDecode.Legal(
        net,
        alternatives,
        uniqueByVotes,
        fixedFaces = 2,
        support = List(6) { 9 },
        colorMargin = colorMargin,
        sides = emptyList(),
    )

    @Test
    fun `a two-color pattern that is unique only by votes and has a sticker nearer another color waits for the fourth decode`() {
        // Both rules hold: the three in a row of the votes, and the four in a row of the two-color pattern.
        val acceptance = FreeFaceAcceptance()
        val held = List(4) { acceptance.accept(legal(CHECKERBOARD, uniqueByVotes = true, colorMargin = -1.0)) != null }
        assertEquals(listOf(false, false, false, true), held)
        // With every sticker nearest to its own color only the votes' rule holds it.
        acceptance.reset()
        assertEquals(listOf(false, false, true), List(3) { acceptance.accept(legal(CHECKERBOARD, uniqueByVotes = true)) != null })
    }

    @Test
    fun `a cube that is unique only by votes is accepted on the third decode in a row with the same cube`() {
        val acceptance = FreeFaceAcceptance()
        assertEquals(listOf(false, false, true, true), List(4) { acceptance.accept(legal(ONE_TURN)) != null })
        // Another cube starts the count again.
        acceptance.reset()
        val cubes = listOf(ONE_TURN, ONE_TURN, SCRAMBLED, SCRAMBLED, SCRAMBLED)
        assertEquals(listOf(false, false, false, false, true), cubes.map { acceptance.accept(legal(it, uniqueByVotes = true)) != null })
        // So does a decode with several cubes, with no legal cube or with too few faces.
        val breaks =
            listOf(
                legal(ONE_TURN, alternatives = 2),
                FreeFaceDecode.NoLegalCube(2, List(6) { 9 }, 20.0, emptyList()),
                FreeFaceDecode.NotEnoughFaces(),
            )
        for (other in breaks) {
            acceptance.reset()
            val decodes = listOf(legal(ONE_TURN), legal(ONE_TURN), other, legal(ONE_TURN), legal(ONE_TURN), legal(ONE_TURN))
            assertEquals(listOf(false, false, false, false, false, true), decodes.map { acceptance.accept(it) != null }, other.toString())
        }
        // The number of decodes is the rule's parameter.
        val two = FreeFaceAcceptance(voteStableDecodes = 2)
        assertEquals(listOf(false, true), List(2) { two.accept(legal(ONE_TURN)) != null })
        assertEquals(3, FreeFaceAcceptance.VOTE_STABLE_DECODES)
    }

    @Test
    fun `a cube that is unique without votes is accepted at once, as before`() {
        val acceptance = FreeFaceAcceptance()
        assertEquals(CubeState.SOLVED, acceptance.accept(legal(SOLVED, uniqueByVotes = false)))
        acceptance.reset()
        assertNotNull(acceptance.accept(legal(SCRAMBLED, uniqueByVotes = false)))
        // Decodes that did not need votes count toward the three in a row of one that does.
        acceptance.reset()
        val decodes = listOf(legal(ONE_TURN, alternatives = 2), legal(SCRAMBLED, uniqueByVotes = false), legal(SCRAMBLED), legal(SCRAMBLED))
        assertEquals(listOf(false, true, false, true), decodes.map { acceptance.accept(it) != null })
    }

    @Test
    fun `a cube one turn from solved shown with two sides at once is accepted on the third decode that settles it`() {
        val scan = FreeFaceScan()
        val right = Quad2D(listOf(Point2D(90.0, 0.0), Point2D(180.0, 0.0), Point2D(180.0, 90.0), Point2D(90.0, 90.0)))
        var frame = 0
        val steps =
            (0 until 9 * FreeFaceTables.FACES).mapNotNull {
                val face = it % FreeFaceTables.FACES
                val reads = mutableListOf(read(ONE_TURN, face, (it + face) % FreeFaceTables.TURNS))
                // With the white face, the red face on its right, its top edge against it.
                if (face == 0) reads += read(ONE_TURN, 1, RED_TOP_TO_THE_LEFT).copy(quad = right)
                scan.onFrame(frame, frame++ * FRAME_MS, reads)?.let { step -> step to scan.progress.cue }
            }
        val settled = steps.filter { (step, _) -> (step.decode as? FreeFaceDecode.Legal)?.uniqueByVotes == true }
        assertTrue(settled.size >= 3, steps.map { it.first.decode }.toString())
        for ((step, _) in settled) assertEquals(ONE_TURN, (step.decode as FreeFaceDecode.Legal).net)
        // The first two are held back with the cue for two sides; the third is accepted.
        assertEquals(listOf(true, true, false), settled.take(3).map { it.first.accepted == null })
        assertEquals((settled[2].first.decode as FreeFaceDecode.Legal).facelets, checkNotNull(settled[2].first.accepted).toFacelets())
        assertEquals(
            listOf(FreeFaceCue.ShowTwoSides, FreeFaceCue.ShowTwoSides, FreeFaceCue.AllVerified),
            settled.take(3).map { it.second },
        )
        assertTrue(steps.takeWhile { it !in settled }.all { it.first.accepted == null })
    }

    @Test
    fun `reset forgets the reads, the decode clock and the streak`() {
        val scan = FreeFaceScan()
        // Three decodes of the held-back pattern: one more would accept it.
        val before = scan(OFF_WHITE_SOLVED, rounds = 8, scan = scan)
        assertEquals(3, before.count { it.decode is FreeFaceDecode.Legal })
        assertNull(before.last().accepted)
        // Reads have arrived since the last decode; a reset drops that pending decode too.
        scan.reset()
        assertNull(scan.onFrame(0, 0, emptyList()))
        assertEquals(FreeFaceProgress(emptyList(), FreeFaceCue.TurnToShowEverySide(0)), scan.progress)
        // The first frame after a reset decodes at once, whatever its timestamp, and knows only its own read.
        val after = scan(OFF_WHITE_SOLVED, rounds = 8, scan = scan)
        assertEquals(FreeFaceDecode.NotEnoughFaces(), after.first().decode)
        assertEquals(before.map { it.decode }, after.map { it.decode })
        assertTrue(after.all { it.accepted == null })
        // One more decode of the same cube is the fourth in a row.
        val more = scanWithProgress(OFF_WHITE_SOLVED, rounds = 2, scan = scan, firstFrame = 8 * FreeFaceTables.FACES)
        assertEquals(CubeState.SOLVED, more.last().first.accepted)
    }

    private companion object {
        const val FRAME_MS = 100L
        const val LATER_MS = 3_000L

        /** `U2 D2 R2 L2 F2 B2` from solved: every face shows its own and the opposite color. */
        const val CHECKERBOARD = "WYWYWYWYWRORORORORGBGBGBGBGYWYWYWYWYOROROROROBGBGBGBGB"
        const val RED_TOP_TO_THE_LEFT = 3
        const val SOLVED = "WWWWWWWWWRRRRRRRRRGGGGGGGGGYYYYYYYYYOOOOOOOOOBBBBBBBBB"

        /** `R F L U R F` from solved. */
        const val SCRAMBLED = "BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR"

        /** [SCRAMBLED] with two stickers of the first face swapped: no cube. */
        val SWAPPED =
            StringBuilder(SCRAMBLED)
                .also {
                    it[1] = SCRAMBLED[3]
                    it[3] = SCRAMBLED[1]
                }.toString()

        /** [SOLVED] with one white sticker read off-white (`w`). */
        const val OFF_WHITE_SOLVED = "wWWWWWWWWRRRRRRRRRGGGGGGGGGYYYYYYYYYOOOOOOOOOBBBBBBBBB"

        /** `U` from solved. */
        const val ONE_TURN = "WWWWWWWWWBBBRRRRRRRRRGGGGGGYYYYYYYYYGGGOOOOOOOOOBBBBBB"
    }
}
