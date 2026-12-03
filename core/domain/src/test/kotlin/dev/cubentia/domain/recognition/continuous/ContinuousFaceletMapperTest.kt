package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.IcuArguments
import dev.cubentia.domain.content.IcuResult
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.ScanReview
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class ContinuousFaceletMapperTest {
    @Test
    fun `cube geometry tables and local physical invariants catch impossible edges, chirality, duplicates and counts`() {
        assertEquals(12, ContinuousCubeGeometry.EDGE_CUBIES.size)
        assertEquals(8, ContinuousCubeGeometry.CORNER_CUBIES.size)
        assertEquals(24, ContinuousCubeGeometry.FACE_ADJACENCY.size)
        assertEquals(24, ContinuousCubeGeometry.SO3_COUNT)

        val solved = SyntheticCubeStream.stateToNet(CubeState.SOLVED)
        assertTrue(ContinuousCubeGeometry.checkLocalInvariants(solved).isEmpty())
        assertTrue(ContinuousCubeGeometry.isFaceRotationallySymmetric(solved.getValue(Face.D)))

        val scr = SyntheticCubeStream.stateToNet(SyntheticCubeStream.scramble("R U R' F' L2 D B' U2"))
        assertTrue(ContinuousCubeGeometry.checkLocalInvariants(scr).isEmpty())
        assertFalse(ContinuousCubeGeometry.isFaceRotationallySymmetric(scr.getValue(Face.F)))

        // Opposite-color edge (WHITE+YELLOW on UF edge)
        val badEdge = solved.mapValues { it.value.toMutableList<Color?>() }
        badEdge.getValue(Face.F)[1] = Color.YELLOW
        val edgeKinds = ContinuousCubeGeometry.checkLocalInvariants(badEdge).map { it.kind }.toSet()
        assertTrue(LocalInvariantKind.IMPOSSIBLE_EDGE in edgeKinds)
        assertTrue(LocalInvariantKind.COLOR_COUNT_EXCEEDED in edgeKinds)

        // Mirrored corner chirality (swapping F[2] and R[0] on UFR corner)
        val badCorner = solved.mapValues { it.value.toMutableList<Color?>() }
        val tmp = badCorner.getValue(Face.F)[2]
        badCorner.getValue(Face.F)[2] = badCorner.getValue(Face.R)[0]
        badCorner.getValue(Face.R)[0] = tmp
        val cornerKinds = ContinuousCubeGeometry.checkLocalInvariants(badCorner).map { it.kind }.toSet()
        assertTrue(LocalInvariantKind.INVALID_CORNER_CHIRALITY in cornerKinds)

        // Duplicate edge cubie
        val dupEdge = solved.mapValues { it.value.toMutableList<Color?>() }
        dupEdge.getValue(Face.U)[5] = Color.WHITE
        dupEdge.getValue(Face.R)[1] = Color.GREEN // duplicates UF (WHITE, GREEN)
        val dupEdgeKinds = ContinuousCubeGeometry.checkLocalInvariants(dupEdge).map { it.kind }.toSet()
        assertTrue(LocalInvariantKind.DUPLICATE_EDGE in dupEdgeKinds)

        // Impossible corner pair (2 of 3 observed, opposite colors)
        val partialBadCorner = Face.entries.associateWith { MutableList<Color?>(9) { null } }
        partialBadCorner.getValue(Face.U)[8] = Color.WHITE
        partialBadCorner.getValue(Face.R)[0] = Color.YELLOW
        val pairKinds = ContinuousCubeGeometry.checkLocalInvariants(partialBadCorner).map { it.kind }.toSet()
        assertTrue(LocalInvariantKind.IMPOSSIBLE_CORNER_PAIR in pairKinds)

        // Duplicate corner cubie (duplicate UFR (WHITE, RED, GREEN) onto UFL with valid CW chirality)
        val dupCorner = solved.mapValues { it.value.toMutableList<Color?>() }
        dupCorner.getValue(Face.U)[6] = Color.WHITE
        dupCorner.getValue(Face.F)[0] = Color.RED
        dupCorner.getValue(Face.L)[2] = Color.GREEN
        val dupCornerViols =
            ContinuousCubeGeometry
                .checkLocalInvariants(
                    dupCorner,
                ).filter { it.kind == LocalInvariantKind.DUPLICATE_CORNER }
        assertTrue(dupCornerViols.isNotEmpty(), "Expected DUPLICATE_CORNER invariant violation")
        assertEquals(6, dupCornerViols.first().slots.size)
    }

    @Test
    fun `every ContinuousScanCue resolves in shipped en dot json with matching ICU args and calm copy`() {
        val loaded = ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded
        val strings = loaded.bundle.strings
        val cues =
            listOf(
                ContinuousScanCue.BringIntoView,
                ContinuousScanCue.TurnRemaining(3),
                ContinuousScanCue.TiltAdjacent,
                ContinuousScanCue.KeepTurningRealign,
                ContinuousScanCue.TiltAwayLight,
                ContinuousScanCue.TiltAwayLightRemaining(2),
                ContinuousScanCue.ResolveConflict(Face.R),
                ContinuousScanCue.LayerTwistDetected,
                ContinuousScanCue.AllVerified,
                ContinuousScanCue.TiltRemainingStickers(42),
            )
        for (cue in cues) {
            val text = cue.toText()
            val message = requireNotNull(strings[text.key]) { "Missing key ${text.key}" }
            assertFalse('!' in message, "Voice guide forbids '!': $message")
            assertFalse("rubik" in message.lowercase(), "Trademark guard forbids rubik: $message")
            assertEquals(IcuResult.Parsed(text.args.keys), IcuArguments.parse(message), text.key)
        }
    }

    @Test
    fun `empty frames clear tracking after regrip and reset clears all mapper state`() {
        val mapper = ContinuousFaceletMapper()
        val s0 = mapper.processFrame(0, emptyList())
        assertInstanceOf(ContinuousScanSnapshot.Scanning::class.java, s0)
        assertEquals(ContinuousScanCue.BringIntoView, s0.cue)
        assertEquals(0, s0.committedCount)

        // Feed a single clean square face across several frames, then verify reset()
        val quad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val obs =
            QuadObservation(
                quad = quad,
                cellRgbs = List(9) { RgbColor(40.0, 175.0, 75.0) },
                cellQualities = List(9) { 0.9 },
                sharpness = 0.9,
                hasGlare = false,
            )
        mapper.processFrame(1, listOf(obs))
        val s2 = mapper.processFrame(2, listOf(obs))
        assertTrue(s2.trackedQuads.isNotEmpty())
        val s3 = mapper.processFrame(3, listOf(obs))
        assertEquals(1, s3.mappedFacesCount)

        // Center-color continuity lock: a sudden jump from GREEN to RED at the same quad rejects tracking match
        val jumpedRed =
            obs.copy(
                cellRgbs = List(9) { RgbColor(210.0, 40.0, 45.0) },
            )
        val sJump = mapper.processFrame(4, listOf(jumpedRed))
        assertTrue(sJump.pendingFragmentFaces >= 1, "Sudden center jump must break master track into pending fragment")

        mapper.reset()
        val afterReset = mapper.processFrame(0, emptyList())
        assertEquals(0, afterReset.mappedFacesCount)
        assertEquals(0, afterReset.committedCount)
        assertEquals(0, afterReset.pendingFragmentFaces)
        assertFalse(afterReset.globalAnchored)
        assertFalse(afterReset.twistDetected)
    }

    @Test
    fun `one foreshortened neighbor attaches with the predicted rotation`() {
        val front = observedFace(Face.F, quadAt(200, 200, 320, 320))
        val rightQuad = quadAt(333, 200, 370, 320)
        val right = observedFace(Face.R, ContinuousColorModel.rollQuad(rightQuad, -1))

        val snapshot = ContinuousFaceletMapper().processFrame(0, listOf(front, right))

        assertEquals(mapOf(Face.F to front.quad, Face.R to rightQuad), snapshot.trackedQuads.associate { it.localFace to it.quad })
    }

    @Test
    fun `two tracked faces agree on the third face and its rotation`() {
        val front = observedFace(Face.F, quadAt(200, 200, 320, 320))
        val right =
            observedFace(
                Face.R,
                Quad2D(listOf(Point2D(320.0, 200.0), Point2D(380.0, 150.0), Point2D(380.0, 270.0), Point2D(320.0, 320.0))),
            )
        val upperQuad =
            Quad2D(listOf(Point2D(260.0, 150.0), Point2D(380.0, 150.0), Point2D(320.0, 200.0), Point2D(200.0, 200.0)))
        val upper = observedFace(Face.U, ContinuousColorModel.rollQuad(upperQuad, -1))
        val mapper = ContinuousFaceletMapper()
        mapper.processFrame(0, listOf(front, right))

        val snapshot = mapper.processFrame(1, listOf(front, right, upper))

        assertEquals(
            mapOf(Face.F to front.quad, Face.R to right.quad, Face.U to upperQuad),
            snapshot.trackedQuads.associate { it.localFace to it.quad },
        )
    }

    @Test
    fun `contradictory corner rotations prevent attachment in either tracked neighbor order`() {
        for (firstNeighbor in listOf(Face.F, Face.R)) {
            val mapper = ContinuousFaceletMapper()
            val front = observedFace(Face.F, quadAt(200, 200, 320, 320))
            // Move a misdetected right face until its top edge nearly coincides with the front face's top edge.
            // Both then predict U from the same raw edge of the new quad, which implies different U rotations.
            for (frame in 0..4) {
                val rightX = 320 - 30 * frame
                val right = observedFace(Face.R, quadAt(rightX, 197, rightX + 120, 317))
                val snapshot = mapper.processFrame(frame, listOf(front, right))
                assertEquals(setOf(Face.F, Face.R), snapshot.trackedQuads.map { it.localFace }.toSet())
            }
            // The tracking order follows displacement from the previous frame.
            val frontTop = if (firstNeighbor == Face.F) 200 else 201
            val newFront = front.copy(quad = quadAt(200, frontTop, 320, frontTop + 120))
            val rightTop = if (firstNeighbor == Face.R) 197 else 198
            val right = observedFace(Face.R, quadAt(200, rightTop, 320, rightTop + 120))
            val upper = observedFace(Face.U, quadAt(200, 80, 320, 200))

            val snapshot = mapper.processFrame(5, listOf(newFront, right, upper))

            assertEquals(listOf(firstNeighbor, if (firstNeighbor == Face.F) Face.R else Face.F), snapshot.trackedQuads.map { it.localFace })
        }
    }

    @Test
    fun `contradictory face predictions prevent attachment`() {
        val mapper = ContinuousFaceletMapper()
        val front = observedFace(Face.F, quadAt(200, 200, 320, 320))
        // Carry the right track across the front until its right edge borders the new quad's left edge.
        for (frame in 0..8) {
            val rightX = 320 - 30 * frame
            val rightY = 200 - 15 * frame
            val right = observedFace(Face.R, quadAt(rightX, rightY, rightX + 120, rightY + 120))
            val snapshot = mapper.processFrame(frame, listOf(front, right))
            assertEquals(setOf(Face.F, Face.R), snapshot.trackedQuads.map { it.localFace }.toSet())
        }
        val right = observedFace(Face.R, quadAt(80, 80, 200, 200))
        val upper = observedFace(Face.U, quadAt(200, 80, 320, 200))

        val snapshot = mapper.processFrame(9, listOf(front, right, upper))

        // The front predicts U and the right predicts B.
        assertEquals(setOf(Face.F, Face.R), snapshot.trackedQuads.map { it.localFace }.toSet())
    }

    @Test
    fun `an occupied face prediction still contradicts a free face prediction`() {
        val mapper = ContinuousFaceletMapper()
        val front = observedFace(Face.F, quadAt(200, 200, 320, 320))
        for (frame in 0..4) {
            val rightY = 200 - 30 * frame
            val right = observedFace(Face.R, quadAt(320, rightY, 440, rightY + 120))
            val snapshot = mapper.processFrame(frame, listOf(front, right))
            assertEquals(setOf(Face.F, Face.R), snapshot.trackedQuads.map { it.localFace }.toSet())
        }
        val right = observedFace(Face.R, quadAt(320, 80, 440, 200))
        val upper = observedFace(Face.U, quadAt(200, 80, 320, 200))

        val snapshot = mapper.processFrame(5, listOf(front, right, upper))

        // The front predicts U and the right predicts the occupied F.
        assertEquals(setOf(Face.F, Face.R), snapshot.trackedQuads.map { it.localFace }.toSet())
    }

    @Test
    fun `a single shared edge still honors duplicate and confirmed center guards`() {
        val mapper = ContinuousFaceletMapper()
        val front = observedFace(Face.F, quadAt(200, 200, 320, 320))
        val rightQuad = quadAt(320, 200, 440, 320)
        val duplicate = observedFace(Face.F, rightQuad)
        val right = observedFace(Face.R, rightQuad)
        val contradictory = observedFace(Face.U, rightQuad)

        val duplicateSnapshot = mapper.processFrame(0, listOf(front, duplicate))
        assertEquals(listOf(Face.F), duplicateSnapshot.trackedQuads.map { it.localFace })
        mapper.processFrame(1, listOf(front, right))
        val confirmedSnapshot = mapper.processFrame(2, listOf(front, right))
        assertEquals(setOf(Face.F, Face.R), confirmedSnapshot.trackedQuads.map { it.localFace }.toSet())
        mapper.processFrame(3, listOf(front))

        val contradictorySnapshot = mapper.processFrame(4, listOf(front, contradictory))

        assertEquals(listOf(Face.F), contradictorySnapshot.trackedQuads.map { it.localFace })
    }

    private fun quadAt(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): Quad2D =
        Quad2D(
            listOf(
                Point2D(left.toDouble(), top.toDouble()),
                Point2D(right.toDouble(), top.toDouble()),
                Point2D(right.toDouble(), bottom.toDouble()),
                Point2D(left.toDouble(), bottom.toDouble()),
            ),
        )

    private fun observedFace(
        face: Face,
        quad: Quad2D,
    ): QuadObservation {
        val rgb =
            when (face) {
                Face.F -> RgbColor(34.0, 168.0, 72.0)
                Face.R -> RgbColor(210.0, 40.0, 45.0)
                Face.U -> RgbColor(245.0, 245.0, 245.0)
                else -> error("No synthetic observation for $face")
            }
        return QuadObservation(quad, List(9) { rgb }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
    }

    @Test
    fun `glare washout on outer row does not falsely trigger mid-scan twist`() {
        val mapper = ContinuousFaceletMapper()
        val quad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val green = RgbColor(34.0, 168.0, 72.0)
        val clean =
            QuadObservation(
                quad = quad,
                cellRgbs = List(9) { green },
                cellQualities = List(9) { 0.9 },
                sharpness = 0.95,
                hasGlare = false,
            )
        for (f in 0 until 10) {
            mapper.processFrame(f, listOf(clean))
        }
        // Bright desaturated washout on top row (high brightness, low chroma) — must NOT trigger twist!
        val washedOut = RgbColor(235.0, 240.0, 236.0)
        val glareObs =
            clean.copy(
                cellRgbs = List(9) { i -> if (i in 0..2) washedOut else green },
                hasGlare = false,
            )
        var last: ContinuousScanSnapshot = mapper.processFrame(10, listOf(glareObs))
        for (f in 11 until 18) {
            last = mapper.processFrame(f, listOf(glareObs))
        }
        assertFalse(last.twistDetected, "Glare washout must not trigger false layer twist")
    }

    @Test
    fun `processFrame reopens weakest conflicting slot emits ResolveConflict cue and recovers on clean frames`() {
        // Build a synthetic 6-face stream preserving exact 8-per-color counts while swapping
        // F[1] (GREEN->YELLOW) and D[1] (YELLOW->GREEN) so UF edge is impossible WHITE+YELLOW.
        // Give F[1] strictly weaker quality than U[7] so the mapper reopens F[1] and emits ResolveConflict(Face.F),
        // then feed clean frames with high quality so the conflict resolves cleanly.
        val solved = CubeState.SOLVED
        val cfg = SyntheticCubeStream.ScenarioConfig(name = "conflict_test", state = solved, jitterPx = 0.0, nFrames = 120)
        val frames = SyntheticCubeStream.generateSequence(cfg)

        val yellowRgb = RgbColor(235.0, 212.0, 32.0)
        val greenRgb = RgbColor(34.0, 168.0, 72.0)
        val mapper = ContinuousFaceletMapper()
        var sawConflictSnap: ContinuousScanSnapshot? = null
        var conflictHandoff: ContinuousScanHandoff? = null
        var fSeen = 0
        var dSeen = 0

        for (fr in frames) {
            val mutatedDets =
                fr.detections.map { det ->
                    val match =
                        fr.visibleFaces.entries.minByOrNull { (_, canonQuad) ->
                            (0 until 4).minOf { s ->
                                val rolled = ContinuousColorModel.rollQuad(det.quad, s)
                                (0 until 4).sumOf { k -> ProjectiveGeometry.distance(rolled.corners[k], canonQuad.corners[k]) }
                            }
                        } ?: return@map det
                    val face = match.key
                    if (face != Face.F && face != Face.D) return@map det
                    val shift =
                        (0 until 4).minBy { s ->
                            val rolled = ContinuousColorModel.rollQuad(det.quad, s)
                            (0 until 4).sumOf { k -> ProjectiveGeometry.distance(rolled.corners[k], match.value.corners[k]) }
                        }
                    val alignedRgbs = ContinuousColorModel.rotateGridCcw(det.cellRgbs, shift).toMutableList()
                    val alignedQuals = ContinuousColorModel.rotateGridCcw(det.cellQualities, shift).toMutableList()
                    if (face == Face.F) {
                        fSeen++
                        alignedRgbs[1] = yellowRgb
                        alignedQuals[1] = if (fSeen <= 4) 0.16 else 0.01
                    } else {
                        dSeen++
                        alignedRgbs[1] = greenRgb
                        alignedQuals[1] = if (dSeen <= 4) 0.18 else 0.01
                    }
                    det.copy(
                        cellRgbs = ContinuousColorModel.rotateGridCw(alignedRgbs, shift),
                        cellQualities = ContinuousColorModel.rotateGridCw(alignedQuals, shift),
                    )
                }
            val snap = mapper.processFrame(fr.frameIndex, mutatedDets)
            if (FaceSlot(Face.F, 1) in snap.conflictedSlots && sawConflictSnap == null) {
                sawConflictSnap = snap
                conflictHandoff = mapper.exportHandoff()
            }
        }
        val conflictSnap = requireNotNull(sawConflictSnap) { "Expected processFrame to reopen weaker slot F[1]" }
        assertNull(conflictSnap.net.getValue(Face.F)[1], "Reopened slot must be null in snapshot net")
        val cue = assertInstanceOf(ContinuousScanCue.ResolveConflict::class.java, conflictSnap.cue)
        assertEquals(Face.F, cue.face)
        assertEquals("green", cue.toText().args["color"])

        // The export of that same frame carries every conflicted slot as a blank at the slot's own face and cell, which
        // is what a review opened mid-scan (Story 10.32, Review and Correct) relies on to check those stickers first.
        val handoff = requireNotNull(conflictHandoff)
        assertTrue(handoff.globalAnchored)
        conflictSnap.conflictedSlots.forEach { slot ->
            assertNull(handoff.faces.getValue(slot.face).colors[slot.cellIndex], "Conflicted slot $slot must be null in the export")
        }
        val reviewIndex = Face.F.ordinal * 9 + 1
        val review = ScanReview.from(handoff, setOf(reviewIndex))
        assertNull(review.stickers[reviewIndex])
        assertEquals(reviewIndex, review.selected)

        // Feed clean high-quality frames for F and D -> conflict resolves to Complete!
        var recovered: ContinuousScanSnapshot = conflictSnap
        for (k in frames.indices) {
            recovered = mapper.processFrame(frames.size + k, frames[k].detections)
            if (recovered is ContinuousScanSnapshot.Complete) break
        }
        assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, recovered)
        assertTrue(recovered.conflictedSlots.isEmpty())
    }

    @Test
    fun `global parity failure at 54 of 54 never emits Complete or AllVerified`() {
        // Construct a locally valid 54-sticker cube with a single twisted UFR corner (fails CubeValidator)
        val cfg = SyntheticCubeStream.ScenarioConfig(name = "parity_test", state = CubeState.SOLVED, jitterPx = 0.0, nFrames = 120)
        val frames = SyntheticCubeStream.generateSequence(cfg)
        val whiteRgb = RgbColor(236.0, 238.0, 240.0)
        val greenRgb = RgbColor(34.0, 168.0, 72.0)
        val redRgb = RgbColor(204.0, 38.0, 42.0)

        val mapper = ContinuousFaceletMapper()
        var lastSnap: ContinuousScanSnapshot? = null
        for (fr in frames) {
            val twistedDets =
                fr.detections.map { det ->
                    // Identify canonical face from visibleFaces by minimum corner distance across shifts
                    val match =
                        fr.visibleFaces.entries.minByOrNull { (_, canonQuad) ->
                            (0 until 4).minOf { s ->
                                val rolled = ContinuousColorModel.rollQuad(det.quad, s)
                                (0 until 4).sumOf { k -> ProjectiveGeometry.distance(rolled.corners[k], canonQuad.corners[k]) }
                            }
                        } ?: return@map det
                    val face = match.key
                    if (face != Face.U && face != Face.F && face != Face.R) return@map det
                    val shift =
                        (0 until 4).minBy { s ->
                            val rolled = ContinuousColorModel.rollQuad(det.quad, s)
                            (0 until 4).sumOf { k -> ProjectiveGeometry.distance(rolled.corners[k], match.value.corners[k]) }
                        }
                    val alignedRgbs = ContinuousColorModel.rotateGridCcw(det.cellRgbs, shift).toMutableList()
                    // Twist UFR corner CW: U[8] WHITE->GREEN, F[2] GREEN->RED, R[0] RED->WHITE
                    if (face == Face.U) {
                        alignedRgbs[8] = greenRgb
                    } else if (face == Face.F) {
                        alignedRgbs[2] = redRgb
                    } else {
                        alignedRgbs[0] = whiteRgb
                    }
                    det.copy(cellRgbs = ContinuousColorModel.rotateGridCw(alignedRgbs, shift))
                }
            lastSnap = mapper.processFrame(fr.frameIndex, twistedDets)
        }
        val finalSnap = requireNotNull(lastSnap)
        assertEquals(54, finalSnap.committedCount)
        assertInstanceOf(ContinuousScanSnapshot.Scanning::class.java, finalSnap)
        assertNotEquals(ContinuousScanCue.AllVerified, finalSnap.cue)
        assertInstanceOf(ContinuousScanCue.ResolveConflict::class.java, finalSnap.cue)
        assertInstanceOf(ContinuousScanExport.Partial::class.java, mapper.export())
    }

    @Test
    fun `non-finite and non-convex detections are ignored without poisoning logAwb and bounds checks fail fast`() {
        val mapper = ContinuousFaceletMapper()
        val goodQuad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val nanQuad = Quad2D(listOf(Point2D(Double.NaN, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val bowtieQuad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 270.0), Point2D(320.0, 150.0), Point2D(200.0, 270.0)))
        val green = RgbColor(34.0, 168.0, 72.0)

        assertEquals(0.0 to 0.0, ProjectiveGeometry.quadQuality(nanQuad))
        assertFalse(ProjectiveGeometry.isValidFaceQuad(goodQuad, Double.NaN))
        assertFalse(ProjectiveGeometry.isValidFaceQuad(goodQuad, -5.0))

        val nanQuadObs = QuadObservation(nanQuad, List(9) { green }, List(9) { 0.9 }, 0.9, hasGlare = false)
        val nanRgbObs = QuadObservation(goodQuad, List(9) { RgbColor(Double.NaN, 100.0, 50.0) }, List(9) { 0.9 }, 0.9, hasGlare = false)
        val bowtieObs = QuadObservation(bowtieQuad, List(9) { green }, List(9) { 0.9 }, 0.9, hasGlare = false)
        val cleanObs = QuadObservation(goodQuad, List(9) { green }, List(9) { 0.9 }, 0.9, hasGlare = false)

        val badSnap = mapper.processFrame(0, listOf(nanQuadObs, nanRgbObs, bowtieObs))
        assertTrue(badSnap.trackedQuads.isEmpty())
        mapper.processFrame(1, listOf(cleanObs))
        mapper.processFrame(2, listOf(cleanObs))
        mapper.processFrame(3, listOf(nanRgbObs, bowtieObs, cleanObs))
        assertTrue(mapper.masterLogAwb.all { it.isFinite() })

        // Bounds checks on ContinuousCubeGeometry
        assertThrows(IllegalArgumentException::class.java) { ContinuousCubeGeometry.rotateFace(Face.U, 24) }
        assertThrows(IllegalArgumentException::class.java) { ContinuousCubeGeometry.rotateSlot(Face.U, 9, 0) }
        assertThrows(IllegalArgumentException::class.java) { ContinuousCubeGeometry.rotateSlot(Face.U, 0, -1) }
    }

    @Test
    fun `FaceLatticeFitter output quads feed directly into ContinuousFaceletMapper`() {
        val cfg = SyntheticCubeStream.buildScenarios()[0]
        val frame = SyntheticCubeStream.generateSequence(cfg)[25]
        val unit = listOf(Point2D(0.0, 0.0), Point2D(1.0, 0.0), Point2D(1.0, 1.0), Point2D(0.0, 1.0))
        val gridUv = List(9) { idx -> Point2D((idx % 3) / 3.0 + 1.0 / 6.0, (idx / 3) / 3.0 + 1.0 / 6.0) }
        val centers = mutableListOf<Point2D>()
        for (q in frame.visibleFaces.values) {
            val h = requireNotNull(ProjectiveGeometry.findHomography(unit, q.corners))
            for (uv in gridUv) centers.add(requireNotNull(ProjectiveGeometry.perspectiveTransform(h, uv)))
        }
        val fitted = FaceLatticeFitter.fit(centers, maxFaces = 3, minInliers = 6)
        assertEquals(3, fitted.size)

        val mapper = ContinuousFaceletMapper()
        val obsList =
            fitted.mapIndexed { idx, f ->
                val rgb = listOf(RgbColor(236.0, 238.0, 240.0), RgbColor(34.0, 168.0, 72.0), RgbColor(204.0, 38.0, 42.0))[idx]
                QuadObservation(f.quad, List(9) { rgb }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false, score = f.score)
            }
        val snap = mapper.processFrame(0, obsList)
        assertEquals(3, snap.trackedQuads.size)
        val snap2 = mapper.processFrame(1, obsList)
        assertEquals(3, snap2.mappedFacesCount)
    }

    @Test
    fun `counter-clockwise convex quads are rejected and isolated clutter across empty frames never initializes master`() {
        val mapper = ContinuousFaceletMapper()
        val cwQuad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val ccwQuad = Quad2D(cwQuad.corners.reversed())
        val green = RgbColor(34.0, 168.0, 72.0)

        val ccwObs = QuadObservation(ccwQuad, List(9) { green }, List(9) { 0.9 }, sharpness = 0.9, hasGlare = false)
        assertTrue(mapper.processFrame(0, listOf(ccwObs)).trackedQuads.isEmpty())
        assertTrue(mapper.processFrame(1, listOf(ccwObs)).trackedQuads.isEmpty())

        // Single CW quad separated by an empty frame must reset hasPrevUnattached and not initialize master
        val cwObs = QuadObservation(cwQuad, List(9) { green }, List(9) { 0.9 }, sharpness = 0.9, hasGlare = false)
        assertTrue(mapper.processFrame(2, listOf(cwObs)).trackedQuads.isEmpty())
        assertTrue(mapper.processFrame(3, emptyList()).trackedQuads.isEmpty())
        assertTrue(mapper.processFrame(4, listOf(cwObs)).trackedQuads.isEmpty())
    }

    @Test
    fun `historical center-color lock catches color jump across a low-quality bridge frame`() {
        val mapper = ContinuousFaceletMapper()
        val quad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val green = RgbColor(34.0, 168.0, 72.0)
        val red = RgbColor(204.0, 38.0, 42.0)

        val greenObs = QuadObservation(quad, List(9) { green }, List(9) { 0.9 }, sharpness = 0.9, hasGlare = false)
        repeat(4) { i -> mapper.processFrame(i, listOf(greenObs)) }

        // Low center quality (0.10 <= 0.20) bypasses frame-to-frame check on the next frame
        val lowQBridge =
            QuadObservation(
                quad = quad,
                cellRgbs = List(9) { green },
                cellQualities = List(9) { idx -> if (idx == 4) 0.10 else 0.9 },
                sharpness = 0.9,
                hasGlare = false,
            )
        mapper.processFrame(4, listOf(lowQBridge))

        // High-quality RED on frame 5 must still be rejected by historical center lock (> 26.0)
        val redObs = QuadObservation(quad, List(9) { red }, List(9) { 0.9 }, sharpness = 0.9, hasGlare = false)
        val sJump = mapper.processFrame(5, listOf(redObs))
        assertTrue(sJump.pendingFragmentFaces >= 1, "Historical center lock must reject RED across low-quality bridge")
    }

    @Test
    fun `pending promotion replaces unanchored master and immediate tracking resumes after pending tracked clears`() {
        val mapper = ContinuousFaceletMapper()
        val quad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val blue = RgbColor(28.0, 86.0, 206.0)
        val oneFace = QuadObservation(quad, List(9) { blue }, List(9) { 0.9 }, sharpness = 0.9, hasGlare = false)

        // Seed unanchored 1-face master
        repeat(4) { i -> mapper.processFrame(i, listOf(oneFace)) }
        // Clear master.tracked with 3 empty frames
        repeat(3) { i -> mapper.processFrame(4 + i, emptyList()) }

        // Create a 1-face confirmed pending fragment, then clear pending.tracked via 3 empty frames
        val orange = RgbColor(238.0, 118.0, 28.0)
        val otherFace = QuadObservation(quad, List(9) { orange }, List(9) { 0.9 }, sharpness = 0.9, hasGlare = false)
        mapper.processFrame(7, listOf(otherFace))
        mapper.processFrame(8, listOf(otherFace))
        repeat(3) { i -> mapper.processFrame(9 + i, emptyList()) }

        // Very first frame after pending.tracked cleared must track immediately (no 2-frame BringIntoView blackout)
        val cfg = SyntheticCubeStream.buildScenarios()[0]
        val frames = SyntheticCubeStream.generateSequence(cfg)
        val resumeSnap = mapper.processFrame(12, frames[0].detections)
        assertTrue(resumeSnap.trackedQuads.isNotEmpty(), "Expected immediate tracking when pending.tracked was cleared")

        // Continuing the S1 stream must promote pending to master and finish as Complete
        var lastSnap: ContinuousScanSnapshot = resumeSnap
        for (k in 1 until frames.size) {
            lastSnap = mapper.processFrame(12 + k, frames[k].detections)
        }
        val complete = assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, lastSnap)
        assertEquals(6, complete.mappedFacesCount)
        assertEquals(ContinuousScanCue.AllVerified, complete.cue)

        // Empty frame after completion must still report Complete with AllVerified (never BringIntoView)
        val afterEmpty = mapper.processFrame(999, emptyList())
        val stillComplete = assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, afterEmpty)
        assertEquals(ContinuousScanCue.AllVerified, stillComplete.cue)
    }

    @Test
    fun `minimal-history layer twist freezes logAwb and observations across streak frames`() {
        val mapper = ContinuousFaceletMapper()
        val quad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val green = RgbColor(34.0, 168.0, 72.0)
        val red = RgbColor(204.0, 38.0, 42.0)
        val clean = QuadObservation(quad, List(9) { green }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)

        // Exactly 6 frames -> 5 observations after master init (meets h.count >= 5 threshold)
        repeat(7) { f -> mapper.processFrame(f, listOf(clean)) }
        val awbBeforeTwist = mapper.masterLogAwb.toList()

        // Twist top outer row to saturated RED with slightly warmer shift across all cells
        val warmGreen = RgbColor(40.0, 168.0, 62.0)
        val twisted =
            clean.copy(
                cellRgbs = List(9) { i -> if (i in 0..2) red else warmGreen },
            )
        var lastSnap: ContinuousScanSnapshot = mapper.processFrame(7, listOf(twisted))
        for (f in 8..11) {
            lastSnap = mapper.processFrame(f, listOf(twisted))
        }
        val twistSnap = assertInstanceOf(ContinuousScanSnapshot.TwistDetected::class.java, lastSnap)
        assertEquals(ContinuousScanCue.LayerTwistDetected, twistSnap.cue)
        assertEquals(awbBeforeTwist, mapper.masterLogAwb.toList(), "Twisted streak frames must not mutate masterLogAwb")
    }

    private val twistTestQuad =
        Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
    private val fingerSkin = RgbColor(196.0, 150.0, 128.0)

    @Test
    fun `finger over one edge row before anchoring latches no layer twist`() {
        // Issue #401: a uniformly coloured, high-quality finger is not a sticker colour, so it is no layer turn.
        val mapper = ContinuousFaceletMapper()
        // Yellow is about as bright as skin, so the glare-washout rule cannot be what rejects the finger here.
        val yellow = RgbColor(235.0, 212.0, 32.0)
        val clean = QuadObservation(twistTestQuad, List(9) { yellow }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
        repeat(7) { f -> mapper.processFrame(f, listOf(clean)) }
        val fingered = clean.copy(cellRgbs = List(9) { i -> if (i in 0..2) fingerSkin else yellow })
        var twisted = false
        for (f in 7 until 17) {
            val snap = mapper.processFrame(f, listOf(fingered))
            assertFalse(snap.globalAnchored)
            if (snap.twistDetected) twisted = true
        }
        assertFalse(twisted, "A finger over one edge row must not latch a layer twist")
    }

    @Test
    fun `finger lifting off one edge row before anchoring latches no layer twist`() {
        // Issue #401: history learned the finger, so the true sticker colour returning is no layer turn either.
        val mapper = ContinuousFaceletMapper()
        val green = RgbColor(34.0, 168.0, 72.0)
        val clean = QuadObservation(twistTestQuad, List(9) { green }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
        val fingered = clean.copy(cellRgbs = List(9) { i -> if (i in 0..2) fingerSkin else green })
        repeat(7) { f -> mapper.processFrame(f, listOf(fingered)) }
        var twisted = false
        for (f in 7 until 17) {
            val snap = mapper.processFrame(f, listOf(clean))
            assertFalse(snap.globalAnchored)
            if (snap.twistDetected) twisted = true
        }
        assertFalse(twisted, "A finger lifting off one edge row must not latch a layer twist")
    }

    @Test
    fun `finger over one edge row after global anchoring latches no layer twist`() {
        val frames = SyntheticCubeStream.generateSequence(SyntheticCubeStream.buildScenarios()[0])
        val mapper = ContinuousFaceletMapper()
        var anchoredIdx = -1
        for ((k, fr) in frames.withIndex()) {
            val snap = mapper.processFrame(fr.frameIndex, fr.detections)
            assertFalse(snap.twistDetected)
            if (snap.globalAnchored && fr.detections.isNotEmpty()) {
                anchoredIdx = k
                break
            }
        }
        assertTrue(anchoredIdx >= 0, "S1 must reach global anchoring")
        assertTrue(mapper.exportHandoff().globalAnchored)
        val still = frames[anchoredIdx].detections
        val largest = still.indices.maxBy { i -> ProjectiveGeometry.quadArea(still[i].quad) }
        val fingered =
            still.mapIndexed { i, det ->
                if (i != largest) det else det.copy(cellRgbs = List(9) { ci -> if (ci in 0..2) fingerSkin else det.cellRgbs[ci] })
            }
        var twisted = false
        var idx = frames[anchoredIdx].frameIndex + 1
        repeat(10) {
            val snap = mapper.processFrame(idx++, fingered)
            assertTrue(snap.globalAnchored)
            if (snap.twistDetected) twisted = true
        }
        assertFalse(twisted, "A finger over one edge row after anchoring must not latch a layer twist")
    }

    @Test
    fun `light skin near WHITE and brown skin near ORANGE with observed neighbour latch no twist while real turn does`() {
        // Issue #401: structural neighbour-edge guard rejects light/brown skin within dE 14 of WHITE/ORANGE when a
        // ring-neighbour is visible and unchanged, while accepting a real U turn where both F and R rotate.
        val quadF = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val quadR = Quad2D(listOf(Point2D(320.0, 150.0), Point2D(440.0, 150.0), Point2D(440.0, 270.0), Point2D(320.0, 270.0)))
        val yellow = RgbColor(235.0, 212.0, 32.0)
        val red = RgbColor(204.0, 38.0, 42.0)
        val blue = RgbColor(28.0, 86.0, 206.0)
        val green = RgbColor(34.0, 168.0, 72.0)
        // Both skin tones sit within dE 14 of WHITE/ORANGE AND below yellow's glare-washout brightness (159.7 + 18.0),
        // so isGlareWashout cannot reject them — only the structural guard can.
        val lightSkin = RgbColor(180.0, 162.0, 151.0) // dE 7.1 from WHITE, brightness 164.3
        val brownSkin = RgbColor(160.0, 92.0, 40.0) // dE 10.2 from ORANGE, brightness 97.3
        val yellowBright = (yellow.r + yellow.g + yellow.b) / 3.0
        assertTrue((lightSkin.r + lightSkin.g + lightSkin.b) / 3.0 <= yellowBright + 18.0)
        assertTrue((brownSkin.r + brownSkin.g + brownSkin.b) / 3.0 <= yellowBright + 18.0)

        val obsF = QuadObservation(quadF, List(9) { yellow }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
        // Neighbour R has a scrambled top row [RED, BLUE, GREEN] (neither all-WHITE nor all-ORANGE).
        val obsR =
            QuadObservation(
                quadR,
                listOf(red, blue, green, red, red, red, red, red, red),
                List(9) { 0.9 },
                sharpness = 0.95,
                hasGlare = false,
            )

        for ((label, skin) in listOf("light-skin" to lightSkin, "brown-skin" to brownSkin)) {
            val mapper = ContinuousFaceletMapper()
            repeat(7) { f -> mapper.processFrame(f, listOf(obsF, obsR)) }
            val fingeredF = obsF.copy(cellRgbs = List(9) { i -> if (i in 0..2) skin else yellow })
            var twisted = false
            for (f in 7 until 17) {
                if (mapper.processFrame(f, listOf(fingeredF, obsR)).twistDetected) twisted = true
            }
            assertFalse(twisted, "$label over F's top row must not latch a twist when R's top row is unchanged")
        }

        // Positive control: a real U turn moves R's top row onto F's top row AND rotates B's top row onto R's top row.
        val turnMapper = ContinuousFaceletMapper()
        repeat(7) { f -> turnMapper.processFrame(f, listOf(obsF, obsR)) }
        val turnedF = obsF.copy(cellRgbs = listOf(red, blue, green, yellow, yellow, yellow, yellow, yellow, yellow))
        val turnedR = obsR.copy(cellRgbs = listOf(blue, blue, blue, red, red, red, red, red, red))
        var latched = false
        for (f in 7 until 14) {
            if (turnMapper.processFrame(f, listOf(turnedF, turnedR)).twistDetected) latched = true
        }
        assertTrue(latched, "Real U turn rotating both F's and R's top rows must latch TwistDetected")
    }

    @Test
    fun `unchanged visible ring-neighbour refutes brown skin even when another observed neighbour has an orange edge`() {
        // Issue #401: even if L's top row is all ORANGE (within STRUCTURAL_MATCH_MAX_DE of brown skin), an unchanged
        // visible ring-neighbour R proves the U layer did not turn, so brown skin on F's top row must not latch.
        val quadL = Quad2D(listOf(Point2D(80.0, 150.0), Point2D(200.0, 150.0), Point2D(200.0, 270.0), Point2D(80.0, 270.0)))
        val quadF = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val quadR = Quad2D(listOf(Point2D(320.0, 150.0), Point2D(440.0, 150.0), Point2D(440.0, 270.0), Point2D(320.0, 270.0)))
        val orange = RgbColor(238.0, 118.0, 28.0)
        val green = RgbColor(34.0, 168.0, 72.0)
        val red = RgbColor(204.0, 38.0, 42.0)
        val brownSkin = RgbColor(160.0, 92.0, 40.0) // dE 10.2 from ORANGE (< 18.0)

        val obsL = QuadObservation(quadL, List(9) { orange }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
        val obsF = QuadObservation(quadF, List(9) { green }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
        val obsR = QuadObservation(quadR, List(9) { red }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)

        val mapper = ContinuousFaceletMapper()
        // Observe L, F, and R cleanly so L's all-ORANGE top row is in fragment history.
        repeat(7) { f -> mapper.processFrame(f, listOf(obsF, obsL, obsR)) }

        // Now only F and R are visible; brown skin covers F's top row while R's top row stays unchanged.
        val fingeredF = obsF.copy(cellRgbs = List(9) { i -> if (i in 0..2) brownSkin else green })
        var twisted = false
        for (f in 7 until 17) {
            if (mapper.processFrame(f, listOf(fingeredF, obsR)).twistDetected) twisted = true
        }
        assertFalse(twisted, "Unchanged visible neighbour R must refute brown skin even though observed L is all ORANGE")
    }

    @Test
    fun `finger covering one centre before anchoring does not disable twist guard on a stickered cube`() {
        // Issue #401: a finger resting on one centre before anchoring makes that centre read as skin (off-REF); it must
        // neither switch the colour guard off nor pollute stickerPrototypes with skin. Yellow on F keeps fingerSkin
        // below glare-washout brightness so twistStickerPrototypes is genuinely exercised.
        val quadF = Quad2D(listOf(Point2D(200.0, 200.0), Point2D(320.0, 200.0), Point2D(320.0, 320.0), Point2D(200.0, 320.0)))
        val quadU = Quad2D(listOf(Point2D(200.0, 80.0), Point2D(320.0, 80.0), Point2D(320.0, 200.0), Point2D(200.0, 200.0)))
        val yellow = RgbColor(235.0, 212.0, 32.0)
        val white = RgbColor(236.0, 238.0, 240.0)
        assertTrue((fingerSkin.r + fingerSkin.g + fingerSkin.b) / 3.0 <= (yellow.r + yellow.g + yellow.b) / 3.0 + 18.0)

        // U's centre is occluded by skin (off-REF) from frame 0, reaching qualitySum >= 0.40 before anchoring, while F
        // has a standard YELLOW centre. U is the turn face (not a ring-neighbour) for F's top row, so F's top row
        // exercises the colour-guard fallback directly.
        val obsF = QuadObservation(quadF, List(9) { yellow }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
        val obsUWithFingerOnCentre =
            QuadObservation(
                quadU,
                List(9) { i -> if (i == 4) fingerSkin else white },
                List(9) { 0.9 },
                sharpness = 0.95,
                hasGlare = false,
            )
        val mapper = ContinuousFaceletMapper()
        repeat(7) { f -> mapper.processFrame(f, listOf(obsF, obsUWithFingerOnCentre)) }

        val fingeredF = obsF.copy(cellRgbs = List(9) { i -> if (i in 0..2) fingerSkin else yellow })
        var twisted = false
        for (f in 7 until 17) {
            val snap = mapper.processFrame(f, listOf(fingeredF, obsUWithFingerOnCentre))
            assertFalse(snap.globalAnchored)
            if (snap.twistDetected) twisted = true
        }
        assertFalse(twisted, "A single finger-occluded centre must not disable or pollute the pre-anchor twist guard")
    }

    @Test
    fun `partly off-palette cube before anchoring detects real turn bringing unobserved off-REF colour from neighbour`() {
        // Issue #401: F and R have on-REF centres (unanchored), while R's top row holds an off-REF magenta sticker
        // whose centre has not been observed; a real U turn moving R's top row onto F (and changing R's top row) must
        // still be detected via the structural neighbour-edge guard.
        val quadF = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0)))
        val quadR = Quad2D(listOf(Point2D(320.0, 150.0), Point2D(440.0, 150.0), Point2D(440.0, 270.0), Point2D(320.0, 270.0)))
        val green = RgbColor(34.0, 168.0, 72.0)
        val red = RgbColor(204.0, 38.0, 42.0)
        val yellow = RgbColor(235.0, 212.0, 32.0)
        val offRefMagenta = RgbColor(196.0, 32.0, 168.0)

        val obsF = QuadObservation(quadF, List(9) { green }, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
        val obsR =
            QuadObservation(
                quadR,
                listOf(offRefMagenta, offRefMagenta, offRefMagenta, red, red, red, red, red, red),
                List(9) { 0.9 },
                sharpness = 0.95,
                hasGlare = false,
            )
        val mapper = ContinuousFaceletMapper()
        repeat(7) { f -> mapper.processFrame(f, listOf(obsF, obsR)) }

        val turnedF =
            obsF.copy(cellRgbs = listOf(offRefMagenta, offRefMagenta, offRefMagenta, green, green, green, green, green, green))
        val turnedR = obsR.copy(cellRgbs = listOf(yellow, yellow, yellow, red, red, red, red, red, red))
        var latched = false
        for (f in 7 until 14) {
            val snap = mapper.processFrame(f, listOf(turnedF, turnedR))
            assertFalse(snap.globalAnchored)
            if (snap.twistDetected) latched = true
        }
        assertTrue(latched, "Real U turn bringing unobserved off-REF colour from observed neighbour R must latch")
    }

    @Test
    fun `logo and warm-light centres off every reference colour keep the pre-anchor twist guard on`() {
        // GH #497 (I401): a standard cube with one centre read off-REF (a printed logo, a warm lamp) before anchoring.
        val quadU = Quad2D(listOf(Point2D(200.0, 80.0), Point2D(320.0, 80.0), Point2D(320.0, 200.0), Point2D(200.0, 200.0)))
        val quadF = Quad2D(listOf(Point2D(200.0, 200.0), Point2D(320.0, 200.0), Point2D(320.0, 320.0), Point2D(200.0, 320.0)))
        val yellow = RgbColor(235.0, 212.0, 32.0)
        val white = RgbColor(236.0, 238.0, 240.0)
        val probes = listOf("logo" to RgbColor(150.0, 165.0, 215.0), "warm-light" to RgbColor(240.0, 200.0, 150.0))
        val magentaCentre = List(9) { if (it == 4) offRefMagenta else yellow }

        fun fingerLatches(
            fCells: List<RgbColor>,
            uCentre: RgbColor,
        ): Boolean {
            val obsF = QuadObservation(quadF, fCells, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
            val uCells = List(9) { if (it == 4) uCentre else white }
            val obsU = QuadObservation(quadU, uCells, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)
            val mapper = ContinuousFaceletMapper()
            repeat(7) { f -> mapper.processFrame(f, listOf(obsF, obsU)) }
            val fingered = obsF.copy(cellRgbs = List(9) { i -> if (i in 0..2) fingerSkin else fCells[i] })
            var twisted = false
            for (f in 7 until 17) {
                val snap = mapper.processFrame(f, listOf(fingered, obsU))
                assertFalse(snap.globalAnchored)
                if (snap.twistDetected) twisted = true
            }
            return twisted
        }

        for ((label, centre) in probes) {
            val lab = ContinuousColorModel.shadingInvariantLab(centre)
            assertTrue(
                ContinuousColorModel.REF_CENTER_LAB.values.all { ContinuousColorModel.labDistance(lab, it) >= 14.0 },
                "$label centre must read off every reference colour",
            )
            assertFalse(fingerLatches(List(9) { yellow }, centre), "$label centre must leave the twist guard on")
            // Positive control: with most observed centres off-REF the guard is off and the same finger latches.
            assertTrue(fingerLatches(magentaCentre, centre), "$label control: the finger frames must latch with the guard off")
        }
    }

    /**
     * GH #497 (I401): three standard centres (F green, R red, U white) anchor the cube; magenta, the off-REF sticker colour
     * of the face never seen, shows on F and R stickers only. Returns the mapper and F's still observation.
     */
    private fun partiallyAnchoredOneOffRef(
        restingOnF: Map<Int, RgbColor> = emptyMap(),
        restingOnR: Map<Int, RgbColor> = emptyMap(),
        magenta: Boolean = true,
    ): Pair<ContinuousFaceletMapper, QuadObservation> {
        val quadU = Quad2D(listOf(Point2D(200.0, 80.0), Point2D(320.0, 80.0), Point2D(320.0, 200.0), Point2D(200.0, 200.0)))
        val quadF = Quad2D(listOf(Point2D(200.0, 200.0), Point2D(320.0, 200.0), Point2D(320.0, 320.0), Point2D(200.0, 320.0)))
        val quadR = Quad2D(listOf(Point2D(320.0, 200.0), Point2D(440.0, 200.0), Point2D(440.0, 320.0), Point2D(320.0, 320.0)))
        val green = RgbColor(34.0, 168.0, 72.0)
        val red = RgbColor(204.0, 38.0, 42.0)
        val white = RgbColor(236.0, 238.0, 240.0)

        fun obs(
            quad: Quad2D,
            cells: List<RgbColor>,
        ) = QuadObservation(quad, cells, List(9) { 0.9 }, sharpness = 0.95, hasGlare = false)

        fun cells(
            centre: RgbColor,
            resting: Map<Int, RgbColor>,
        ) = List(9) { resting[it] ?: if (magenta && it >= 6) offRefMagenta else centre }

        val obsF = obs(quadF, cells(green, restingOnF))
        val obsR = obs(quadR, cells(red, restingOnR))
        val obsU = obs(quadU, List(9) { white })
        val mapper = ContinuousFaceletMapper()
        var snap: ContinuousScanSnapshot = mapper.processFrame(0, listOf(obsF, obsR, obsU))
        for (f in 1..7) snap = mapper.processFrame(f, listOf(obsF, obsR, obsU))
        assertTrue(snap.globalAnchored, "Three standard centres must anchor")
        assertEquals(3, snap.mappedFacesCount, "The anchor must be partial")
        assertFalse(snap.twistDetected)
        return mapper to obsF
    }

    private val offRefMagenta = RgbColor(196.0, 32.0, 168.0)

    @Test
    fun `partly anchored cube detects a turn bringing an off-REF sticker colour from an unobserved face`() {
        val (mapper, obsF) = partiallyAnchoredOneOffRef()
        // Only F stays in view: its top row now carries magenta from a ring-neighbour that was never seen, so neither the
        // structural check nor a centre prototype knows the colour.
        val turnedF = obsF.copy(cellRgbs = List(9) { if (it <= 2) offRefMagenta else obsF.cellRgbs[it] })
        var latched = false
        for (f in 8 until 15) {
            if (mapper.processFrame(f, listOf(turnedF)).twistDetected) latched = true
        }
        assertTrue(latched, "A real turn bringing an off-REF sticker colour must latch after a partial anchor")
    }

    @Test
    fun `partly anchored cube with an off-REF sticker colour still rejects a finger over an edge row`() {
        val lightSkin = RgbColor(235.0, 212.0, 198.0)
        val rosySkin = RgbColor(204.0, 120.0, 130.0)
        // Only the shaded skin gets past the glare rule over F's green, so it is the one the prototypes have to reject.
        val skins = listOf("finger" to fingerSkin, "rosy" to rosySkin, "light" to lightSkin, "shaded" to shadedSkin)
        for ((label, skin) in skins) {
            val (mapper, obsF) = partiallyAnchoredOneOffRef()
            val fingeredF = obsF.copy(cellRgbs = List(9) { if (it <= 2) skin else obsF.cellRgbs[it] })
            var twisted = false
            for (f in 8 until 18) {
                if (mapper.processFrame(f, listOf(fingeredF)).twistDetected) twisted = true
            }
            assertFalse(twisted, "$label skin over F's top row must not latch a twist on a partly anchored cube")
        }
    }

    /** Skin in shade: no brighter than F's green plus the glare margin, so the glare rule does not already discard it. */
    private val shadedSkin = RgbColor(135.0, 95.0, 78.0)

    /** Skin rests on [restingOnF] and [restingOnR] while the cube anchors, then covers F's top row: true if a twist latched. */
    private fun skinRestingThenOverTopRow(
        restingOnF: Set<Int>,
        restingOnR: Set<Int>,
    ): Boolean {
        val (mapper, obsF) =
            partiallyAnchoredOneOffRef(
                restingOnF = restingOnF.associateWith { shadedSkin },
                restingOnR = restingOnR.associateWith { shadedSkin },
                magenta = false,
            )
        val fingeredF = obsF.copy(cellRgbs = List(9) { if (it <= 2) shadedSkin else obsF.cellRgbs[it] })
        var twisted = false
        for (f in 8 until 18) {
            if (mapper.processFrame(f, listOf(fingeredF)).twistDetected) twisted = true
        }
        return twisted
    }

    @Test
    fun `skin resting on one sticker of each of two faces does not become a sticker colour`() {
        assertFalse(skinRestingThenOverTopRow(restingOnF = setOf(7), restingOnR = setOf(7)), "Two fingertips latched a twist")
    }

    @Test
    fun `skin resting on several stickers of one face does not become a sticker colour`() {
        assertFalse(skinRestingThenOverTopRow(restingOnF = setOf(5, 6, 7, 8), restingOnR = emptySet()), "One face latched a twist")
    }

    @Test
    fun `regrip merge under AWB drift keeps masterLogAwb bounded zero-mean and exports consistent calibration`() {
        val cfg =
            SyntheticCubeStream.ScenarioConfig(
                name = "awb_plus_regrip",
                state = SyntheticCubeStream.scramble("R U R' F' L2 D B' U2 R' F L D'"),
                awbDrift = true,
                regripRange = 52..65,
                jitterPx = 0.0,
                nFrames = 140,
            )
        val frames = SyntheticCubeStream.generateSequence(cfg)
        val mapper = ContinuousFaceletMapper()
        var lastSnap: ContinuousScanSnapshot? = null
        for (fr in frames) {
            lastSnap = mapper.processFrame(fr.frameIndex, fr.detections)
        }
        assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, lastSnap)
        assertTrue(mapper.reappearanceMergeCount >= 1)
        val awb = mapper.masterLogAwb
        assertTrue(awb.all { it in -0.36..0.36 })
        assertTrue(abs(awb.average()) < 1e-6)
        val exported = assertInstanceOf(ContinuousScanExport.Complete::class.java, mapper.export())
        assertEquals(6, requireNotNull(exported.handoff.calibration).centers.size)
    }

    @Test
    fun `geometry keeps a tracked face with absent cells and only visible rotated cells enter history`() {
        val mapper = ContinuousFaceletMapper()
        val complete = stillGreenFace(0.9)
        repeat(3) { mapper.processFrame(it, listOf(complete)) }

        val absent = setOf(0, 4)
        val clipped =
            complete.copy(
                quad = ContinuousColorModel.rollQuad(complete.quad, 1),
                cellRgbs = List(9) { if (it in absent) RgbColor(210.0, 40.0, 45.0) else complete.cellRgbs[it] },
                cellQualities =
                    List(9) {
                        when (it) {
                            0 -> -0.1
                            4 -> 0.0
                            else -> complete.cellQualities[it]
                        }
                    },
            )
        val absentAligned = setOf(2, 4)
        val clippedSnapshot = mapper.processFrame(3, listOf(clipped))
        assertEquals(1, clippedSnapshot.trackedQuads.size)
        assertEquals(0, clippedSnapshot.pendingFragmentFaces)
        for (ci in 0 until 9) {
            val expectedFrames = if (ci in absentAligned) listOf(1, 2) else listOf(1, 2, 3)
            assertEquals(expectedFrames, mapper.masterCellObservations(Face.F, ci).map { it.first }, "cell=$ci")
        }
        val completeSnapshot = mapper.processFrame(4, listOf(complete))
        assertEquals(1, completeSnapshot.trackedQuads.size)
        assertEquals(0, completeSnapshot.pendingFragmentFaces)
        assertEquals(listOf(1, 2, 4), mapper.masterCellObservations(Face.F, 4).map { it.first })
    }

    @Test
    fun `two contradictory cells in a clipped edge are withheld without latching a layer twist`() {
        val mapper = ContinuousFaceletMapper()
        val complete = stillGreenFace(0.9)
        repeat(7) { mapper.processFrame(it, listOf(complete)) }

        val masked = setOf(0, 3, 6)
        val changed = setOf(1, 2)
        val clipped =
            complete.copy(
                cellRgbs = List(9) { if (it in changed) RgbColor(204.0, 38.0, 42.0) else complete.cellRgbs[it] },
                cellQualities = List(9) { if (it in masked) 0.0 else 0.9 },
            )
        for (frame in 7..13) {
            val snapshot = mapper.processFrame(frame, listOf(clipped))
            assertFalse(snapshot.twistDetected, "three stable cells do not meet the twist threshold")
            assertEquals(1, snapshot.trackedQuads.size)
        }
        for (ci in 0 until 9) {
            val expectedFrames = if (ci in masked || ci in changed) 1..6 else 1..13
            assertEquals(expectedFrames.toList(), mapper.masterCellObservations(Face.F, ci).map { it.first }, "cell=$ci")
        }
    }

    @Test
    fun `withheld clipped edge colors cannot shift white balance before or after recovery`() {
        val mapper = ContinuousFaceletMapper()
        val complete = stillGreenFace(0.9)
        repeat(7) { mapper.processFrame(it, listOf(complete)) }

        val lowQuality = complete.copy(cellQualities = List(9) { if (it == 3 || it == 5) 0.45 else 0.9 })
        mapper.processFrame(7, listOf(lowQuality))
        val awbBeforeClipping = mapper.masterLogAwb.toList()
        val clipped =
            complete.copy(
                cellRgbs = List(9) { if (it in 0..2) RgbColor(204.0, 38.0, 42.0) else complete.cellRgbs[it] },
                cellQualities = List(9) { if (it >= 7) 0.0 else 0.9 },
            )
        // Only 0, 1, 2, 4 and 6 have enough quality in both frames for AWB. A contaminated median follows the three changed cells.
        val clippedSnapshot = mapper.processFrame(8, listOf(clipped))
        assertFalse(clippedSnapshot.twistDetected)
        assertEquals(1, clippedSnapshot.trackedQuads.size)
        assertEquals(awbBeforeClipping, mapper.masterLogAwb.toList(), "withheld current colors cannot alter AWB")
        for (ci in 0..2) {
            assertEquals((1..7).toList(), mapper.masterCellObservations(Face.F, ci).map { it.first })
        }
        assertEquals((1..8).toList(), mapper.masterCellObservations(Face.F, 4).map { it.first })
        assertEquals(complete.cellRgbs[4], mapper.masterLatestCellRgb(Face.F, 4))

        // The recovery frame creates the same five overlapping pairs unless the clipped tracker excludes the withheld cells.
        val recoveredSnapshot = mapper.processFrame(9, listOf(lowQuality))
        assertEquals(1, recoveredSnapshot.trackedQuads.size)
        assertEquals(awbBeforeClipping, mapper.masterLogAwb.toList(), "withheld previous colors cannot alter AWB")
        for (ci in 0..2) {
            assertEquals((1..7).toList() + 9, mapper.masterCellObservations(Face.F, ci).map { it.first })
            assertEquals(complete.cellRgbs[ci], mapper.masterLatestCellRgb(Face.F, ci))
        }
    }

    @Test
    fun `unavailable placeholders cannot make dim chroma loss look like glare on a clipped edge`() {
        val masked = setOf(0, 3, 6)
        val changed = setOf(1, 2)
        val dimGreen = RgbColor(20.0, 100.0, 43.0)
        val green = stillGreenFace(0.9)
        val complete = green.copy(cellRgbs = green.cellRgbs.mapIndexed { ci, rgb -> if (ci in 4..5) dimGreen else rgb })
        for (placeholder in listOf(RgbColor(0.0, 0.0, 0.0), RgbColor(255.0, 255.0, 255.0))) {
            val mapper = ContinuousFaceletMapper()
            repeat(7) { mapper.processFrame(it, listOf(complete)) }
            val clipped =
                complete.copy(
                    cellRgbs =
                        complete.cellRgbs.mapIndexed { ci, rgb ->
                            when (ci) {
                                in masked -> placeholder
                                in changed -> RgbColor(100.0, 100.0, 100.0)
                                else -> rgb
                            }
                        },
                    cellQualities = List(9) { if (it in masked) 0.0 else 0.9 },
                )
            val snapshot = mapper.processFrame(7, listOf(clipped))
            assertFalse(snapshot.twistDetected)
            // Visible median brightness is above 90, so the 100-level neutral patches are not bright glare.
            for (ci in changed) {
                assertEquals((1..6).toList(), mapper.masterCellObservations(Face.F, ci).map { it.first })
            }
            assertEquals((1..7).toList(), mapper.masterCellObservations(Face.F, 4).map { it.first })
        }
    }

    @Test
    fun `a shared edge attaches a face with unavailable center without duplicate color evidence`() {
        val mapper = ContinuousFaceletMapper()
        val front = stillGreenFace(0.9)
        val adjoining =
            front.copy(
                quad = Quad2D(listOf(Point2D(320.0, 150.0), Point2D(410.0, 125.0), Point2D(410.0, 245.0), Point2D(320.0, 270.0))),
                // The placeholder duplicates the trusted front centre's RGB; it carries no colour evidence.
                cellQualities = List(9) { if (it == 4) 0.0 else 0.9 },
            )
        repeat(3) { mapper.processFrame(it, listOf(front)) }
        val snapshot = mapper.processFrame(3, listOf(front, adjoining))
        assertEquals(2, snapshot.trackedQuads.size)
        assertTrue(mapper.masterCellObservations(Face.R, 4).isEmpty())
        for (ci in (0 until 9).filter { it != 4 }) {
            assertEquals(listOf(3 to 0.9), mapper.masterCellObservations(Face.R, ci), "cell=$ci")
        }
    }

    @Test
    fun `long still scans keep every per-cell list bounded and per-frame robust recomputations flat`() {
        val cfg = SyntheticCubeStream.buildScenarios()[0]
        val frames = SyntheticCubeStream.generateSequence(cfg)
        val oneFaceIdx = frames.indexOfFirst { it.frameIndex >= 20 && it.visibleFaces.size == 1 && it.detections.size == 1 }
        val threeFaceIdx = frames.indexOfFirst { it.visibleFaces.size == 3 && it.detections.size == 3 }
        assertTrue(oneFaceIdx >= 0 && threeFaceIdx >= 0, "Scenario must contain a 1-face and a 3-face view")

        for ((label, stillIdx) in listOf("1-face" to oneFaceIdx, "3-face" to threeFaceIdx)) {
            val mapper = ContinuousFaceletMapper()
            var idx = 0
            for (k in 0..stillIdx) mapper.processFrame(idx++, frames[k].detections)
            val still = frames[stillIdx].detections
            val facesInView = still.size
            val block = 1_000
            val blocks = 10
            val recomputesPerBlock = LongArray(blocks)
            val msPerFrame = DoubleArray(blocks)
            repeat(blocks) { b ->
                val before = mapper.robustRecomputeCount
                val t0 = System.nanoTime()
                repeat(block) { mapper.processFrame(idx++, still) }
                msPerFrame[b] = (System.nanoTime() - t0) / 1e6 / block
                recomputesPerBlock[b] = mapper.robustRecomputeCount - before
            }
            println(
                "GH-402 $label still scan: msPerFrame first=${"%.3f".format(msPerFrame.first())} " +
                    "last=${"%.3f".format(msPerFrame.last())} recomputes/block=${recomputesPerBlock.toList()}",
            )

            assertEquals(MAX_OBS_PER_CELL, mapper.maxObsListSize, "$label: per-cell lists must saturate at the cap")
            assertEquals(
                recomputesPerBlock[1],
                recomputesPerBlock[blocks - 1],
                "$label: recomputations in frames 1,001-2,000 must equal those in the last 1,000 frames",
            )
            assertTrue(
                recomputesPerBlock[blocks - 1] <= 2L * 9 * facesInView * block,
                "$label: steady-state recomputations per frame must stay <= 2 x 9 x faces in view",
            )
        }
    }

    @Test
    fun `regrip merge of a full pending fragment into a full master keeps per-cell lists bounded`() {
        val cfg =
            SyntheticCubeStream.ScenarioConfig(
                name = "awb_plus_regrip",
                state = SyntheticCubeStream.scramble("R U R' F' L2 D B' U2 R' F L D'"),
                awbDrift = true,
                regripRange = 52..65,
                jitterPx = 0.0,
                nFrames = 140,
            )
        val frames = SyntheticCubeStream.generateSequence(cfg)
        // Master sees only U/R/F (frame 40); after the regrip blackout pending sees only B (frame 80), which has no
        // shared face with master, so both fragments overfill the cap before R comes back into view.
        val masterStill = frames[40]
        val pendingStill = frames[80]
        assertEquals(setOf(Face.U, Face.R, Face.F), masterStill.visibleFaces.keys)
        assertEquals(setOf(Face.B), pendingStill.visibleFaces.keys)
        val stillRepeats = MAX_OBS_PER_CELL + 64

        val mapper = ContinuousFaceletMapper()
        var idx = 0
        for (k in 0..40) mapper.processFrame(idx++, frames[k].detections)
        repeat(stillRepeats) { mapper.processFrame(idx++, masterStill.detections) }
        assertEquals(MAX_OBS_PER_CELL, mapper.maxObsListSize, "Master must reach the cap before the regrip")
        repeat(5) { mapper.processFrame(idx++, emptyList()) }
        repeat(stillRepeats) { mapper.processFrame(idx++, pendingStill.detections) }
        assertEquals(0, mapper.reappearanceMergeCount, "Pending must not merge while it shares no face with master")
        assertEquals(MAX_OBS_PER_CELL, mapper.maxObsListSize)

        // Play the post-regrip stream backwards so R (shared with master) comes back into view next to B.
        assertTrue((79 downTo 66).any { Face.R in frames[it].visibleFaces }, "R must reappear in the reversed frames")
        for (k in 79 downTo 66) {
            mapper.processFrame(idx++, frames[k].detections)
            assertTrue(mapper.maxObsListSize <= MAX_OBS_PER_CELL)
        }
        assertTrue(mapper.reappearanceMergeCount >= 1)
        assertTrue(mapper.maxObsListSize <= MAX_OBS_PER_CELL)

        // A merge (not a promotion) keeps master's own pre-regrip observations and copies pending's into it. Frame
        // indices: master stills are 41 until masterStillEnd, pending stills are pendingStillStart until pendingStillEnd.
        val masterStillEnd = 41 + stillRepeats
        val pendingStillStart = masterStillEnd + 5
        val pendingStillEnd = pendingStillStart + stillRepeats
        val masterCells = Face.entries.flatMap { f -> (0 until 9).map { ci -> mapper.masterCellObservations(f, ci) } }
        assertTrue(
            masterCells.any { cell -> cell.any { it.first < masterStillEnd } },
            "Master must keep its own pre-regrip observations, so the reappearance was a merge, not a promotion",
        )
        val mostPendingInOneCell = masterCells.maxOf { cell -> cell.count { it.first in pendingStillStart until pendingStillEnd } }
        println("GH-402 merge: most pending observations in one master cell = $mostPendingInOneCell")
        assertTrue(
            mostPendingInOneCell >= MAX_OBS_PER_CELL - (79 - 66 + 1),
            "A full pending cell must have been merged into master (got $mostPendingInOneCell pending observations)",
        )
    }

    private fun stillGreenFace(quality: Double): QuadObservation =
        QuadObservation(
            quad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0))),
            cellRgbs = List(9) { RgbColor(34.0, 168.0, 72.0) },
            cellQualities = List(9) { quality },
            sharpness = 0.9,
            hasGlare = false,
        )

    @Test
    fun `long still scan with strictly rising quality evicts on every add and keeps recomputations flat and non-zero`() {
        val mapper = ContinuousFaceletMapper()
        // Qualities stay above the mapper's 0.55 / 0.60 twist-check gates so only the cap, not a gate, shapes the cost.
        val block = 1_000
        val recomputesPerBlock = LongArray(11)
        val nFrames = block * recomputesPerBlock.size
        for (f in 0 until nFrames) {
            val before = mapper.robustRecomputeCount
            mapper.processFrame(f, listOf(stillGreenFace(0.70 + 0.25 * f / nFrames)))
            recomputesPerBlock[f / block] += mapper.robustRecomputeCount - before
        }
        println("GH-402 rising-quality still scan: recomputes/block=${recomputesPerBlock.toList()}")

        assertEquals(MAX_OBS_PER_CELL, mapper.maxObsListSize)
        assertTrue(recomputesPerBlock[1] > 0, "Every add evicts, so every frame must recompute")
        assertEquals(recomputesPerBlock[1], recomputesPerBlock.last(), "Frames 1,001-2,000 vs the last 1,000 frames")
        // Every retained observation is newer than any evicted one: quality rises strictly, so the oldest goes first.
        val retained = mapper.masterCellObservations(Face.F, 4)
        assertEquals(((nFrames - MAX_OBS_PER_CELL) until nFrames).toList(), retained.map { it.first })
    }

    @Test
    fun `eviction keeps exactly the first cap entries of the stable descending-quality order of everything fed`() {
        val mapper = ContinuousFaceletMapper()
        val nFrames = MAX_OBS_PER_CELL + 64
        val levels = doubleArrayOf(0.50, 0.55, 0.60, 0.65, 0.70, 0.75, 0.80)
        val fed = ArrayList<Pair<Int, Double>>()
        for (f in 0 until nFrames) {
            val q = levels[(f * 37) % levels.size]
            mapper.processFrame(f, listOf(stillGreenFace(q)))
            // A single face is recorded from the second frame on (master needs a previous unattached sighting).
            if (f >= 1) fed.add(f to q)
        }
        assertEquals(fed.take(5), mapper.masterCellObservations(Face.F, 4).take(5), "Stored qualities must equal the fed ones")
        val expected = fed.sortedByDescending { it.second }.take(MAX_OBS_PER_CELL).sortedBy { it.first }
        val retained = mapper.masterCellObservations(Face.F, 4).sortedBy { it.first }
        assertEquals(MAX_OBS_PER_CELL, retained.size)
        assertEquals(expected, retained)
    }

    @Test
    fun `export mid-scan then more frames gives the same handoff as a single export at the end`() {
        val frames = SyntheticCubeStream.generateSequence(SyntheticCubeStream.buildScenarios()[0])
        val split = frames.size / 2
        val twice = ContinuousFaceletMapper()
        for (k in 0 until split) twice.processFrame(frames[k].frameIndex, frames[k].detections)
        twice.export()
        twice.exportHandoff()
        for (k in split until frames.size) twice.processFrame(frames[k].frameIndex, frames[k].detections)

        val once = ContinuousFaceletMapper()
        for (fr in frames) once.processFrame(fr.frameIndex, fr.detections)

        val expected = once.exportHandoff()
        val actual = twice.exportHandoff()
        assertEquals(expected.faces, actual.faces)
        assertEquals(expected.calibration, actual.calibration)
        assertEquals(expected, actual)
        assertEquals(once.export(), twice.export())
    }

    private fun spuriousRedFace(
        dx: Double = 300.0,
        dy: Double = 250.0,
    ): QuadObservation =
        QuadObservation(
            quad =
                Quad2D(
                    listOf(
                        Point2D(200.0 + dx, 150.0 + dy),
                        Point2D(320.0 + dx, 150.0 + dy),
                        Point2D(320.0 + dx, 270.0 + dy),
                        Point2D(200.0 + dx, 270.0 + dy),
                    ),
                ),
            cellRgbs = List(9) { RgbColor(204.0, 38.0, 42.0) },
            cellQualities = List(9) { 0.9 },
            sharpness = 0.9,
            hasGlare = false,
        )

    @Test
    fun `one-frame spurious quad keeps master tracked alive and resumes directly without regrip merge`() {
        val mapper = ContinuousFaceletMapper()
        val masterObs = stillGreenFace(0.9)
        repeat(3) { f -> mapper.processFrame(f, listOf(masterObs)) }

        val sDisturb = mapper.processFrame(3, listOf(spuriousRedFace()))
        assertTrue(sDisturb.pendingFragmentFaces >= 1, "Tentative pending fragment should start immediately")

        val sReturn = mapper.processFrame(4, listOf(masterObs))
        assertEquals(0, sReturn.pendingFragmentFaces, "Re-matching master within grace must cancel pending")
        assertEquals(0, mapper.reappearanceMergeCount, "Direct master resume must not trigger a regrip merge")
        assertEquals(1, sReturn.trackedQuads.size)
        assertNotEquals(ContinuousScanCue.TiltAdjacent, sReturn.cue)
        assertNotEquals(ContinuousScanCue.KeepTurningRealign, sReturn.cue)
    }

    private fun stillAsymmetricGreenFace(quality: Double = 0.9): QuadObservation {
        val green = RgbColor(34.0, 168.0, 72.0)
        val red = RgbColor(204.0, 38.0, 42.0)
        val blue = RgbColor(28.0, 86.0, 206.0)
        val yellow = RgbColor(235.0, 212.0, 32.0)
        val orange = RgbColor(238.0, 118.0, 28.0)
        val white = RgbColor(236.0, 238.0, 240.0)
        return QuadObservation(
            quad = Quad2D(listOf(Point2D(200.0, 150.0), Point2D(320.0, 150.0), Point2D(320.0, 270.0), Point2D(200.0, 270.0))),
            cellRgbs = listOf(red, blue, yellow, orange, green, white, green, red, blue),
            cellQualities = List(9) { quality },
            sharpness = 0.9,
            hasGlare = false,
        )
    }

    @Test
    fun `two-frame motion jump disturbance keeps master tracked alive and resumes directly without regrip merge`() {
        val mapper = ContinuousFaceletMapper()
        // Asymmetric face avoids 4-fold rotational symmetry so a premature frame-2 tryMergePending would merge.
        val masterObs = stillAsymmetricGreenFace()
        repeat(3) { f -> mapper.processFrame(f, listOf(masterObs)) }

        // edgeLen = 120 px -> 0.42 * edgeLen = 50.4 px; a 90 px jump exceeds the matching threshold.
        val jumpedQuad =
            Quad2D(listOf(Point2D(290.0, 150.0), Point2D(410.0, 150.0), Point2D(410.0, 270.0), Point2D(290.0, 270.0)))
        val jumpedObs = masterObs.copy(quad = jumpedQuad)

        val sJump1 = mapper.processFrame(3, listOf(jumpedObs))
        assertTrue(sJump1.pendingFragmentFaces >= 1)
        val sJump2 = mapper.processFrame(4, listOf(jumpedObs))
        assertTrue(sJump2.pendingFragmentFaces >= 1, "Pending must not merge prematurely during the 2-frame grace window")
        assertEquals(0, mapper.reappearanceMergeCount)

        val sReturn = mapper.processFrame(5, listOf(masterObs))
        assertEquals(0, sReturn.pendingFragmentFaces, "Re-matching master after 2 unmatched frames must cancel pending")
        assertEquals(0, mapper.reappearanceMergeCount)
        assertEquals(1, sReturn.trackedQuads.size)
        assertNotEquals(ContinuousScanCue.TiltAdjacent, sReturn.cue)
        assertNotEquals(ContinuousScanCue.KeepTurningRealign, sReturn.cue)
    }

    @Test
    fun `master rematch resets grace streak across separated disturbances`() {
        val mapper = ContinuousFaceletMapper()
        val masterObs = stillAsymmetricGreenFace()
        repeat(3) { f -> mapper.processFrame(f, listOf(masterObs)) }

        // First disturbance (1 frame) followed by direct master re-match must reset masterMissStreak to 0.
        mapper.processFrame(3, listOf(spuriousRedFace()))
        val sMidReturn = mapper.processFrame(4, listOf(masterObs))
        assertEquals(0, sMidReturn.pendingFragmentFaces)
        assertEquals(0, mapper.reappearanceMergeCount)

        // Second disturbance (2 frames) would exhaust grace if masterMissStreak had not been reset.
        mapper.processFrame(5, listOf(spuriousRedFace()))
        mapper.processFrame(6, listOf(spuriousRedFace()))
        val sFinalReturn = mapper.processFrame(7, listOf(masterObs))
        assertEquals(0, sFinalReturn.pendingFragmentFaces, "Second 2-frame disturbance must still resume master directly")
        assertEquals(0, mapper.reappearanceMergeCount)
    }

    @Test
    fun `one- and two-frame in-place center color flash resumes master directly without regrip merge`() {
        val mapper = ContinuousFaceletMapper()
        val masterObs = stillAsymmetricGreenFace()
        repeat(3) { f -> mapper.processFrame(f, listOf(masterObs)) }

        val inPlaceRedFlash = masterObs.copy(cellRgbs = List(9) { RgbColor(204.0, 38.0, 42.0) })

        // 1-frame in-place center-color flash
        val sFlash1 = mapper.processFrame(3, listOf(inPlaceRedFlash))
        assertTrue(sFlash1.pendingFragmentFaces >= 1)
        val sReturn1 = mapper.processFrame(4, listOf(masterObs))
        assertEquals(0, sReturn1.pendingFragmentFaces)
        assertEquals(0, mapper.reappearanceMergeCount)

        // 2-frame in-place center-color flash
        mapper.processFrame(5, listOf(inPlaceRedFlash))
        val sFlash2 = mapper.processFrame(6, listOf(inPlaceRedFlash))
        assertTrue(sFlash2.pendingFragmentFaces >= 1)
        val sReturn2 = mapper.processFrame(7, listOf(masterObs))
        assertEquals(0, sReturn2.pendingFragmentFaces)
        assertEquals(0, mapper.reappearanceMergeCount)
    }

    @Test
    fun `three consecutive unmatched non-empty frames exhaust grace and route returning frame through pending`() {
        val mapper = ContinuousFaceletMapper()
        val masterObs = stillGreenFace(0.9)
        repeat(3) { f -> mapper.processFrame(f, listOf(masterObs)) }

        val spurious = spuriousRedFace()
        repeat(MASTER_UNMATCHED_GRACE_FRAMES) { i ->
            val s = mapper.processFrame(3 + i, listOf(spurious))
            assertTrue(s.pendingFragmentFaces >= 1)
        }

        // On the 4th frame master.tracked is already cleared, so returning to the old position goes through pending.
        val sAfterGrace = mapper.processFrame(3 + MASTER_UNMATCHED_GRACE_FRAMES, listOf(masterObs))
        assertTrue(
            sAfterGrace.pendingFragmentFaces >= 1,
            "After 3 unmatched frames master.tracked must be cleared so returning frames stay on the pending path",
        )
    }

    @Test
    fun `unmatched frame interleaved with empty frames preserves grace under three empties and clears at three`() {
        // 1 unmatched + 2 empty + master return -> master.tracked still alive, cancels pending
        val mapperKeep = ContinuousFaceletMapper()
        val masterObs = stillGreenFace(0.9)
        repeat(3) { f -> mapperKeep.processFrame(f, listOf(masterObs)) }
        mapperKeep.processFrame(3, listOf(spuriousRedFace()))
        mapperKeep.processFrame(4, emptyList())
        mapperKeep.processFrame(5, emptyList())
        val sResume = mapperKeep.processFrame(6, listOf(masterObs))
        assertEquals(0, sResume.pendingFragmentFaces, "1 unmatched + 2 empty frames must keep master.tracked alive")
        assertEquals(0, mapperKeep.reappearanceMergeCount)

        // 1 unmatched + 3 empty + master return -> 3rd empty frame clears master.tracked and pending.tracked
        val mapperClear = ContinuousFaceletMapper()
        repeat(3) { f -> mapperClear.processFrame(f, listOf(masterObs)) }
        mapperClear.processFrame(3, listOf(spuriousRedFace()))
        repeat(3) { i -> mapperClear.processFrame(4 + i, emptyList()) }
        val sCleared = mapperClear.processFrame(7, listOf(masterObs))
        assertTrue(
            sCleared.pendingFragmentFaces >= 1,
            "3 consecutive empty frames must clear master.tracked so returning frames go through pending",
        )
    }

    @Test
    fun `reset clears master unmatched grace streak`() {
        val mapper = ContinuousFaceletMapper()
        val masterObs = stillGreenFace(0.9)
        repeat(3) { f -> mapper.processFrame(f, listOf(masterObs)) }
        // Advance masterMissStreak to 2, then reset.
        mapper.processFrame(3, listOf(spuriousRedFace()))
        mapper.processFrame(4, listOf(spuriousRedFace()))

        mapper.reset()

        // After reset, a new master must still get the full 2-frame grace window.
        repeat(3) { f -> mapper.processFrame(f, listOf(masterObs)) }
        mapper.processFrame(3, listOf(spuriousRedFace()))
        mapper.processFrame(4, listOf(spuriousRedFace()))
        val sReturn = mapper.processFrame(5, listOf(masterObs))
        assertEquals(0, sReturn.pendingFragmentFaces)
        assertEquals(0, mapper.reappearanceMergeCount)
    }

    @Test
    fun `real regrip without empty frames starts pending on frame one and merges cleanly`() {
        val cfg =
            SyntheticCubeStream.ScenarioConfig(
                name = "regrip_no_empties",
                state = SyntheticCubeStream.scramble("R U R' F' L2 D B' U2 R' F L D'"),
                regripRange = 52..65,
                jitterPx = 0.0,
                nFrames = 140,
            )
        val frames = SyntheticCubeStream.generateSequence(cfg)
        val mapper = ContinuousFaceletMapper()
        var idx = 0
        // Establish master on U/R/F (frames 0..40).
        for (k in 0..40) {
            mapper.processFrame(idx++, frames[k].detections)
        }
        // Jump straight to B-only pose (frame 80) with zero empty frames in between.
        val firstRegrip = mapper.processFrame(idx++, frames[80].detections)
        assertTrue(firstRegrip.pendingFragmentFaces >= 1, "Real regrip must start pending on the first unmatched frame")

        // Confirm B in pending, then play 79 downTo 66 so shared face R reappears next to B and merges into master.
        mapper.processFrame(idx++, frames[80].detections)
        for (k in 79 downTo 66) {
            mapper.processFrame(idx++, frames[k].detections)
        }
        val mergesAfterRegrip = mapper.reappearanceMergeCount
        assertTrue(mergesAfterRegrip >= 1, "Real regrip must still merge into master")

        // A 2-frame disturbance after merge resumes master directly without another regrip merge.
        val postMergePose = frames[66].detections
        mapper.processFrame(idx++, postMergePose)
        mapper.processFrame(idx++, listOf(spuriousRedFace()))
        mapper.processFrame(idx++, listOf(spuriousRedFace()))
        val sAfterPostMergeGrace = mapper.processFrame(idx++, postMergePose)
        assertEquals(0, sAfterPostMergeGrace.pendingFragmentFaces)
        assertEquals(mergesAfterRegrip, mapper.reappearanceMergeCount)
    }

    @Test
    fun `filterPlausibleQuads keeps steeply foreshortened side face in 0_18 to 0_28 maxA while rejecting smaller clutter`() {
        // GH #434 (B4 / I434): front face 150x150 (area 22,500) + skewed foreshortened side face sharing its right edge
        // (area 4,950 = 0.22 * maxA, >= 2800) must both pass; a 60x60 quad (3,600 = 0.16 * maxA < 0.18 * maxA) and a
        // 40x40 quad (1,600 < 2800) must still be rejected.
        val frontQuad =
            Quad2D(listOf(Point2D(100.0, 100.0), Point2D(250.0, 100.0), Point2D(250.0, 250.0), Point2D(100.0, 250.0)))
        val foreshortenedSideQuad =
            Quad2D(listOf(Point2D(250.0, 100.0), Point2D(283.0, 75.0), Point2D(283.0, 225.0), Point2D(250.0, 250.0)))
        val belowRelativeFloorQuad =
            Quad2D(listOf(Point2D(350.0, 100.0), Point2D(410.0, 100.0), Point2D(410.0, 160.0), Point2D(350.0, 160.0)))
        val belowAbsoluteFloorQuad =
            Quad2D(listOf(Point2D(350.0, 200.0), Point2D(390.0, 200.0), Point2D(390.0, 240.0), Point2D(350.0, 240.0)))

        val trackingQuad =
            Quad2D(listOf(Point2D(500.0, 100.0), Point2D(800.0, 100.0), Point2D(800.0, 400.0), Point2D(500.0, 400.0)))

        fun obs(
            q: Quad2D,
            rgb: RgbColor,
        ) = QuadObservation(
            quad = q,
            cellRgbs = List(9) { rgb },
            cellQualities = List(9) { 0.8 },
            sharpness = 0.9,
            hasGlare = false,
        )

        val mapper = ContinuousFaceletMapper()
        val snap =
            mapper.processFrame(
                frameIndex = 0,
                detections =
                    listOf(
                        obs(frontQuad, RgbColor(34.0, 168.0, 72.0)),
                        obs(foreshortenedSideQuad, RgbColor(210.0, 40.0, 45.0)),
                        obs(belowRelativeFloorQuad, RgbColor(235.0, 212.0, 32.0)),
                        obs(belowAbsoluteFloorQuad, RgbColor(30.0, 80.0, 210.0)),
                        obs(trackingQuad, RgbColor(0.0, 0.0, 0.0)).copy(trackingOnly = true),
                    ),
            )
        assertEquals(3, mapper.lastPlausibleQuadCount, "Expected two color faces and the tracking-only quad")
        assertEquals(2, snap.trackedQuads.size, "Expected foreshortened side face to attach via shared edge")
    }

    @Test
    fun `trackingOnly observation preserves tracking continuity without adding cell history or triggering layer twist`() {
        val quad0 =
            Quad2D(listOf(Point2D(100.0, 100.0), Point2D(250.0, 100.0), Point2D(250.0, 250.0), Point2D(100.0, 250.0)))
        val quad1 =
            Quad2D(listOf(Point2D(102.0, 101.0), Point2D(252.0, 101.0), Point2D(252.0, 251.0), Point2D(102.0, 251.0)))

        fun obs(
            q: Quad2D,
            rgb: RgbColor,
            trackingOnly: Boolean = false,
        ) = QuadObservation(
            quad = q,
            cellRgbs = List(9) { rgb },
            cellQualities = List(9) { 0.8 },
            sharpness = 0.9,
            hasGlare = false,
            trackingOnly = trackingOnly,
        )

        val mapper = ContinuousFaceletMapper()

        // Frame 0 & Frame 1 with 1 face: lone quad sets hasPrevUnattached on frame 0, creates master on frame 1
        mapper.processFrame(0, listOf(obs(quad0, RgbColor(34.0, 168.0, 72.0), trackingOnly = false)))
        val snap1 = mapper.processFrame(1, listOf(obs(quad0, RgbColor(34.0, 168.0, 72.0), trackingOnly = false)))
        assertEquals(1, snap1.trackedQuads.size, "Master fragment must be created and track quad0")
        val initialObsCount = mapper.masterCellObservations(Face.F, 0).size
        assertEquals(1, initialObsCount, "Frame 1 should record 1 cell observation")

        // Frame 2: trackingOnly observation updates frag.tracked (same quad tracking) but adds no cell history
        val snap2 = mapper.processFrame(2, listOf(obs(quad1, RgbColor(210.0, 40.0, 45.0), trackingOnly = true)))
        assertEquals(1, snap2.trackedQuads.size, "Tracking continuity must be maintained")
        assertEquals(quad1.corners, snap2.trackedQuads[0].quad.corners, "Tracked quad geometry must be updated")

        // Cell observations count must not increase on trackingOnly frame
        val frame2ObsCount = mapper.masterCellObservations(Face.F, 0).size
        assertEquals(initialObsCount, frame2ObsCount, "trackingOnly observation must not add cell history (addObs bypassed)")
    }
}
