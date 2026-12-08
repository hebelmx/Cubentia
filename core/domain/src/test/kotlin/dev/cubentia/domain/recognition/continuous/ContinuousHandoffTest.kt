package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Orientation
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.CaptureQuality
import dev.cubentia.domain.recognition.FaceSample
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.RecognitionFixtures
import dev.cubentia.domain.recognition.ScanAssembler
import dev.cubentia.domain.recognition.ScanGap
import dev.cubentia.domain.recognition.ScanResult
import dev.cubentia.domain.recognition.ScanReview
import dev.cubentia.domain.recognition.StickerConfidence
import dev.cubentia.domain.recognition.SuspectRanking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContinuousHandoffTest {
    private val scrambled = SyntheticCubeStream.scramble("R U R' F' L2 D B' U2 R' F L D'")
    private val scrambledFacelets = scrambled.toFacelets()
    private val scrambledNet = SyntheticCubeStream.stateToNet(scrambled)

    /**
     * Story 10.42: a complete export built by hand (the continuous mapper that used to make one is removed): all six
     * faces of the scrambled cube in `Orientation.HOME`, every sticker confirmed, with its Lab and the six centres.
     */
    private fun completeExport(): ContinuousScanExport.Complete {
        val faces =
            Face.entries.associateWith { f ->
                ContinuousFaceHandoff(
                    face = f,
                    colors = scrambledNet.getValue(f),
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs = scrambledNet.getValue(f).map { RecognitionFixtures.LABS.getValue(it) },
                    orientationLocked = true,
                )
            }
        val handoff = ContinuousScanHandoff(faces, CalibrationCenters(RecognitionFixtures.LABS), globalAnchored = true)
        return ContinuousScanExport.Complete(scrambled, scrambledFacelets, handoff)
    }

    @Test
    fun `a complete hand-off with Labs and centres reviews as all 54 stickers with their evidence`() {
        val exported = completeExport()
        assertEquals(Orientation.HOME, exported.state.orientation)
        assertTrue(exported.handoff.isComplete)

        val review = ScanReview.from(exported.handoff)
        assertTrue(review.blanks.isEmpty(), "Expected 0 blanks, got ${review.blanks}")
        assertTrue(review.problems.isEmpty(), "Expected 0 problems, got ${review.problems}")
        assertEquals(scrambledFacelets, review.accepted?.toFacelets())
        val evidence = requireNotNull(review.evidence)
        assertEquals(6, evidence.centers.size)
        assertEquals(54, evidence.labs.count { it != null })
    }

    /**
     * Story 10.42: the shape the free-order reader's accepted cube is exported in (`ContinuousScanPipeline`): every
     * sticker confirmed, no Lab and no centres. Its review has all 54 stickers and no evidence, so a retake reads the
     * saved calibration.
     */
    @Test
    fun `an accepted free-order cube without Labs or centres reviews as all 54 stickers with no evidence`() {
        val faces =
            Face.entries.associateWith { f ->
                ContinuousFaceHandoff(
                    face = f,
                    colors = scrambledNet.getValue(f),
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs = List(9) { null },
                    orientationLocked = true,
                )
            }
        val handoff = ContinuousScanHandoff(faces)
        assertTrue(handoff.isComplete)
        assertNull(handoff.calibration)
        val review = ScanReview.from(handoff)
        assertTrue(review.blanks.isEmpty(), "Expected 0 blanks, got ${review.blanks}")
        assertEquals(scrambledFacelets, review.accepted?.toFacelets())
        assertNull(review.evidence)
    }

    /**
     * Story 10.42: the hand-over a Quick Scan makes today: nothing kept (the free-order reader places no face before
     * it accepts), so *Scan face by face* captures all six faces and they assemble as a Guided scan does.
     */
    @Test
    fun `an empty unanchored hand-off and six Guided faces assemble into the scanned cube`() {
        val empty = ContinuousScanHandoff(emptyMap(), globalAnchored = false)
        assertFalse(empty.isComplete)
        assertEquals(List(54) { null }, empty.toFallbackStickers())
        val none = assertInstanceOf(ScanResult.Partial::class.java, ScanAssembler.assembleHandover(empty, emptyList()))
        assertEquals(Face.entries.toSet(), none.gaps.keys)
        val six =
            Face.entries.map { f ->
                RecognitionFixtures.sample(
                    center = Color.home(f),
                    up = null,
                    stickers = ScanAssembler.rotateClockwise(scrambledNet.getValue(f), 1).map { RecognitionFixtures.LABS.getValue(it) },
                    face = f,
                )
            }
        val full =
            assertInstanceOf(ScanResult.Full::class.java, ScanAssembler.assembleHandover(empty, six, saved = null, preserveUnread = true))
        assertEquals(scrambledFacelets, full.facelets)
        assertTrue(full.confidence.all { it == StickerConfidence.CONFIDENT })
    }

    @Test
    fun `Story 10-16 sequential retakes from a Quick Scan ScanReview work with standard CIELAB samples and no saved calibration`() {
        val exported = completeExport()
        val review = ScanReview.from(exported.handoff)

        // Standard D65 CIELAB Guided samples (as FrameReader.rgbToLab produces)
        val standardPalette = RecognitionFixtures.LABS

        // 1st retake: Learner edits one sticker on U, then retakes F (rotated 90 deg, saved = null, empty Guided samples)
        val edited = review.corrected(mapOf(0 to Color.YELLOW))
        val fColors = scrambledNet.getValue(Face.F)
        val fSample =
            FaceSample(
                face = Face.F,
                orientationDegrees = 90,
                stickers = fColors.map { standardPalette.getValue(it) },
                quality = CaptureQuality.ACCEPTABLE,
                centerColor = Color.GREEN,
            )

        val afterFirstRetake = ScanReview.retaken(edited, listOf(fSample), samples = emptyList(), saved = null)
        assertTrue(afterFirstRetake.blanks.isEmpty(), "First retake must not fail with NeedsCalibration")
        assertEquals(Color.YELLOW, afterFirstRetake.stickers[0], "Kept face edit must be preserved")
        assertEquals(fColors, afterFirstRetake.stickers.subList(18, 27), "First retaken face must orient cleanly")
        assertNotNull(afterFirstRetake.evidence)

        // 2nd consecutive retake: samples now holds [fSample] (size 1, non-empty!) and saved is still null
        val mergedAfterFirst = ScanReview.mergedSamples(emptyList(), listOf(fSample))
        assertEquals(1, mergedAfterFirst.size)
        val rColors = scrambledNet.getValue(Face.R)
        val rSample =
            FaceSample(
                face = Face.R,
                orientationDegrees = 180,
                stickers = rColors.map { standardPalette.getValue(it) },
                quality = CaptureQuality.ACCEPTABLE,
                centerColor = Color.RED,
            )
        val afterSecondRetake = ScanReview.retaken(afterFirstRetake, listOf(rSample), samples = mergedAfterFirst, saved = null)
        assertTrue(afterSecondRetake.blanks.isEmpty(), "Second consecutive retake must reuse evidence centers")
        assertEquals(Color.YELLOW, afterSecondRetake.stickers[0])
        assertEquals(rColors, afterSecondRetake.stickers.subList(9, 18), "Second retaken face must orient cleanly")
    }

    @Test
    fun `issue 323 SuspectRanking ranks perturbed stickers from a Quick Scan ScanReview's evidence`() {
        val exported = completeExport()
        val cal = requireNotNull(exported.handoff.calibration)
        val baseReview = ScanReview.from(exported.handoff)

        // Perturb one non-center RED sticker to ORANGE with a Lab right between RED and ORANGE
        val redIdx = (0 until 54).first { it % 9 != 4 && baseReview.stickers[it] == Color.RED }
        val redLab = cal.centers.getValue(Color.RED)
        val orangeLab = cal.centers.getValue(Color.ORANGE)
        val boundaryLab =
            Lab(
                (redLab.l + orangeLab.l) / 2.0,
                (redLab.a + orangeLab.a) / 2.0,
                (redLab.b + orangeLab.b) / 2.0,
            )
        val baseEvidence = requireNotNull(baseReview.evidence)
        val perturbedStickers = baseReview.stickers.toMutableList().also { it[redIdx] = Color.ORANGE }
        val perturbedLabs = baseEvidence.labs.toMutableList().also { it[redIdx] = boundaryLab }
        val perturbedEvidence = baseEvidence.copy(labs = perturbedLabs)

        val suspects = SuspectRanking.rank(perturbedStickers, perturbedEvidence)
        assertTrue(suspects.isNotEmpty(), "SuspectRanking must flag the boundary sticker")
        assertEquals(redIdx, suspects.first().index)
        assertEquals(Color.RED, suspects.first().likely)

        val perturbedReview = ScanReview(perturbedStickers, null, perturbedEvidence)
        assertTrue(perturbedReview.suspects.isNotEmpty())
        assertEquals(redIdx, perturbedReview.suspects.first().index)
        assertEquals(Color.RED, perturbedReview.suspects.first().likely)
    }

    @Test
    fun `Story 10-17 assembleHandover keeps confirmed continuous faces untouched without reclassifying`() {
        // Put bogus Labs on kept faces (U, F, R) that would classify as BLUE if reclassified,
        // proving assembleHandover NEVER reclassifies confirmed continuous faces!
        val keptFaces = listOf(Face.U, Face.F, Face.R)
        val bogusLab = RecognitionFixtures.LABS.getValue(Color.BLUE)
        val handoffFaces =
            keptFaces.associateWith { f ->
                val colors = scrambledNet.getValue(f)
                ContinuousFaceHandoff(
                    face = f,
                    colors = colors,
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs = List(9) { idx -> if (idx == 4) RecognitionFixtures.LABS.getValue(Color.home(f)) else bogusLab },
                    orientationLocked = true,
                )
            }
        val handoff = ContinuousScanHandoff(faces = handoffFaces, calibration = null, globalAnchored = true)

        val addedFaces = listOf(Face.D, Face.L, Face.B)
        val addedSamples =
            addedFaces.map { f ->
                // Rotate sample by 90 deg and omit upNeighborColor so ScanAssembler must orient them!
                val rotatedColors = ScanAssembler.rotateClockwise(scrambledNet.getValue(f), 3)
                RecognitionFixtures.sample(
                    center = Color.home(f),
                    up = null,
                    stickers = rotatedColors.map { RecognitionFixtures.LABS.getValue(it) },
                    face = f,
                )
            }

        val result = ScanAssembler.assembleHandover(handoff, addedSamples, saved = null)
        val full = assertInstanceOf(ScanResult.Full::class.java, result)
        assertEquals(scrambledFacelets, full.facelets)
        assertTrue(full.confidence.all { it == StickerConfidence.CONFIDENT })
    }

    @Test
    fun `Story 10-17 assembleHandover aligns spun Labs and rejects unoriented partial faces`() {
        // Single isolated face U rotated 90 deg CW from canonical net (orientationLocked = false)
        // Distinct per-cell Labs + null at index 0 (unrotated) to verify fallback Lab is NOT double-rotated
        val rawUColors = ScanAssembler.rotateClockwise(scrambledNet.getValue(Face.U), 1)
        val rawULabs =
            List(9) { idx ->
                if (idx == 0) null else Lab(50.0 + idx * 3.0, idx.toDouble(), -idx.toDouble())
            }
        val isolatedU =
            ContinuousFaceHandoff(
                face = Face.U,
                colors = rawUColors,
                confidence = List(9) { StickerConfidence.CONFIDENT },
                labs = rawULabs,
                orientationLocked = false,
            )
        val handoff =
            ContinuousScanHandoff(
                faces = mapOf(Face.U to isolatedU),
                calibration = CalibrationCenters(RecognitionFixtures.LABS),
                globalAnchored = true,
            )

        val otherSamples =
            (Face.entries - Face.U).map { f ->
                val rotColors = ScanAssembler.rotateClockwise(scrambledNet.getValue(f), 3)
                RecognitionFixtures.sample(
                    center = Color.home(f),
                    up = null,
                    stickers = rotColors.map { RecognitionFixtures.LABS.getValue(it) },
                    face = f,
                )
            }
        val full = assertInstanceOf(ScanResult.Full::class.java, ScanAssembler.assembleHandover(handoff, otherSamples))
        assertEquals(scrambledFacelets, full.facelets)
        val fullLabs = requireNotNull(full.labs)
        // rawUColors was rotated 1 CW from canonical, so assembler rotates by 3 CW (= 1 CCW).
        // Unrotated index 0 maps under 3 CW turns to canonical index 6!
        assertEquals(RecognitionFixtures.LABS.getValue(scrambledNet.getValue(Face.U)[6]), fullLabs[6])
        // Unrotated index 1 maps under 3 CW turns to canonical index 3!
        assertEquals(rawULabs[1], fullLabs[3])
        // Added rotated faces must have their Labs rotated to match canonical sticker colors
        for (f in Face.entries - Face.U) {
            val expectedLabs = scrambledNet.getValue(f).map { RecognitionFixtures.LABS.getValue(it) }
            assertEquals(expectedLabs, fullLabs.subList(f.ordinal * 9, f.ordinal * 9 + 9))
        }

        // Partial handover with unoriented kept face marks it NO_POSE rather than emitting wrong rotation
        val partialUnoriented = assertInstanceOf(ScanResult.Partial::class.java, ScanAssembler.assembleHandover(handoff, emptyList()))
        assertTrue(Face.U !in partialUnoriented.observation.faces)
        assertEquals(ScanGap.NO_POSE, partialUnoriented.gaps[Face.U])
        for (f in Face.entries - Face.U) {
            assertEquals(ScanGap.MISSING, partialUnoriented.gaps[f])
        }

        // Partial handover with orientationLocked = true kept face keeps it in observation.faces
        val lockedHandoff =
            handoff.copy(
                faces =
                    mapOf(Face.U to isolatedU.copy(colors = scrambledNet.getValue(Face.U), orientationLocked = true)),
            )
        val partialLocked = assertInstanceOf(ScanResult.Partial::class.java, ScanAssembler.assembleHandover(lockedHandoff, emptyList()))
        assertEquals(setOf(Face.U), partialLocked.observation.faces.keys)
        for (f in Face.entries - Face.U) {
            assertEquals(ScanGap.MISSING, partialLocked.gaps[f])
        }
    }

    @Test
    fun `assembleHandover never throws on partial fallbackCenters and downgrades ambiguous spins`() {
        // 6 kept faces, calibration = null, one face has null center Lab -> fallbackCenters is partial (5 colors).
        // Must return ScanResult.Full with labs = null rather than throwing NoSuchElementException.
        val partialLabFaces =
            Face.entries.associateWith { f ->
                ContinuousFaceHandoff(
                    face = f,
                    colors = scrambledNet.getValue(f),
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs = List(9) { idx -> if (f == Face.B && idx == 4) null else RecognitionFixtures.LABS.getValue(Color.home(f)) },
                    orientationLocked = true,
                )
            }
        val sixKeptPartialCal = ContinuousScanHandoff(faces = partialLabFaces, calibration = null, globalAnchored = true)
        val fullNoCal = assertInstanceOf(ScanResult.Full::class.java, ScanAssembler.assembleHandover(sixKeptPartialCal, emptyList()))
        assertEquals(scrambledFacelets, fullNoCal.facelets)
        assertNull(fullNoCal.labs)

        // Ambiguous/unresolved spin: corrupt one sticker on locked U so no valid state exists;
        // spinning unposed added face D differs across best candidates -> downgraded to UNCERTAIN while locked U stays CONFIDENT.
        val brokenU = scrambledNet.getValue(Face.U).toMutableList().also { it[0] = Color.YELLOW }
        val lockedFaces =
            (Face.entries - Face.D).associateWith { f ->
                ContinuousFaceHandoff(
                    face = f,
                    colors = if (f == Face.U) brokenU else scrambledNet.getValue(f),
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs = List(9) { RecognitionFixtures.LABS.getValue(Color.home(f)) },
                    orientationLocked = true,
                )
            }
        val dWrong =
            List(9) { i ->
                if (i == 4) {
                    Color.YELLOW
                } else if (i == 0) {
                    Color.WHITE
                } else {
                    Color.YELLOW
                }
            }
        val dSample =
            RecognitionFixtures.sample(
                center = Color.YELLOW,
                up = null,
                stickers = dWrong.map { RecognitionFixtures.LABS.getValue(it) },
                face = Face.D,
            )
        val ambigResult =
            assertInstanceOf(
                ScanResult.Full::class.java,
                ScanAssembler.assembleHandover(
                    ContinuousScanHandoff(lockedFaces, CalibrationCenters(RecognitionFixtures.LABS), globalAnchored = true),
                    listOf(dSample),
                ),
            )
        assertTrue(ambigResult.confidence.subList(0, 9).all { it == StickerConfidence.CONFIDENT })
        val dConf = ambigResult.confidence.subList(Face.D.ordinal * 9, Face.D.ordinal * 9 + 9)
        assertTrue(dConf.filterIndexed { i, _ -> i != 4 }.all { it == StickerConfidence.UNCERTAIN })
    }

    @Test
    fun `ScanReview from ContinuousScanHandoff enforces unanchored uncertain and invalid calibration guards`() {
        val validCal = CalibrationCenters(RecognitionFixtures.LABS)
        // 1. globalAnchored = false -> all 48 non-center stickers blank, evidence.labs all null
        val unanchoredHandoff =
            ContinuousScanHandoff(
                faces =
                    mapOf(
                        Face.U to
                            ContinuousFaceHandoff(
                                face = Face.U,
                                colors = scrambledNet.getValue(Face.U),
                                confidence = List(9) { StickerConfidence.CONFIDENT },
                                labs = List(9) { RecognitionFixtures.LABS.getValue(Color.WHITE) },
                                orientationLocked = false,
                            ),
                    ),
                calibration = validCal,
                globalAnchored = false,
            )
        val unanchoredReview = ScanReview.from(unanchoredHandoff)
        assertEquals(48, unanchoredReview.blanks.size)
        assertNotNull(unanchoredReview.evidence)
        assertTrue(unanchoredReview.evidence!!.labs.all { it == null })

        // 2. Partial with UNCERTAIN / null stickers and missing faces -> blanks kept and first blank selected
        val partialFaces =
            mapOf(
                Face.U to
                    ContinuousFaceHandoff(
                        face = Face.U,
                        colors = scrambledNet.getValue(Face.U).mapIndexed { i, c -> if (i == 1) null else c },
                        confidence = List(9) { i -> if (i == 0 || i == 1) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT },
                        labs = List(9) { RecognitionFixtures.LABS.getValue(Color.WHITE) },
                        orientationLocked = true,
                    ),
            )
        val partialReview = ScanReview.from(ContinuousScanHandoff(partialFaces, calibration = null, globalAnchored = true))
        assertNull(partialReview.evidence)
        assertNull(partialReview.stickers[0])
        assertNull(partialReview.stickers[1])
        assertEquals(scrambledNet.getValue(Face.U)[2], partialReview.stickers[2])
        assertEquals(0, partialReview.selected)
        // Story 10.32, Review and Correct: a sticker to check first is selected ahead of an earlier blank.
        val checkFirstReview =
            ScanReview.from(ContinuousScanHandoff(partialFaces, calibration = null, globalAnchored = true), checkFirst = setOf(1))
        assertEquals(1, checkFirstReview.selected)
        assertEquals(partialReview.stickers, checkFirstReview.stickers)

        // 3. Incomplete/invalid calibration -> review.evidence == null without throwing
        val badCal = CalibrationCenters(mapOf(Color.WHITE to Lab(Double.NaN, 0.0, 0.0)))
        val badCalReview = ScanReview.from(ContinuousScanHandoff(partialFaces, calibration = badCal, globalAnchored = true))
        assertNull(badCalReview.evidence)
    }

    @Test
    fun `issue 321 toFallbackStickers seeds confirmed confident stickers only and leaves unmapped or unanchored null`() {
        val emptyHandoff = ContinuousScanHandoff(emptyMap(), calibration = null, globalAnchored = false)
        assertEquals(List(54) { null }, emptyHandoff.toFallbackStickers())

        val unanchored =
            ContinuousScanHandoff(
                faces =
                    mapOf(
                        Face.F to
                            ContinuousFaceHandoff(
                                face = Face.F,
                                colors = scrambledNet.getValue(Face.F),
                                confidence = List(9) { StickerConfidence.CONFIDENT },
                                labs = List(9) { null },
                                orientationLocked = false,
                            ),
                    ),
                calibration = null,
                globalAnchored = false,
            )
        assertEquals(List(54) { null }, unanchored.toFallbackStickers())

        val partialFaces =
            mapOf(
                Face.U to
                    ContinuousFaceHandoff(
                        face = Face.U,
                        colors = scrambledNet.getValue(Face.U),
                        confidence = List(9) { i -> if (i == 0) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT },
                        labs = List(9) { null },
                        orientationLocked = true,
                    ),
                Face.F to
                    ContinuousFaceHandoff(
                        face = Face.F,
                        colors = scrambledNet.getValue(Face.F),
                        confidence = List(9) { StickerConfidence.CONFIDENT },
                        labs = List(9) { null },
                        orientationLocked = true,
                    ),
            )
        val partial = ContinuousScanHandoff(faces = partialFaces, calibration = null, globalAnchored = true)
        assertFalse(partial.isComplete)
        val fallback = partial.toFallbackStickers()
        assertEquals(54, fallback.size)
        assertNull(fallback[0], "Uncertain sticker must stay null")
        for (i in 1 until 9) assertEquals(scrambledNet.getValue(Face.U)[i], fallback[i])
        for (i in 9 until 18) assertNull(fallback[i], "Unmapped R face must stay null")
        for (i in 18 until 27) assertEquals(scrambledNet.getValue(Face.F)[i - 18], fallback[i])
        for (i in 27 until 54) assertNull(fallback[i], "Unmapped D/L/B faces must stay null")

        // Anchored face with orientationLocked = false must not leak non-center stickers into Editor or ScanReview
        val unorientedAnchored =
            ContinuousScanHandoff(
                faces =
                    mapOf(
                        Face.U to
                            ContinuousFaceHandoff(
                                face = Face.U,
                                colors = scrambledNet.getValue(Face.U),
                                confidence = List(9) { StickerConfidence.CONFIDENT },
                                labs = List(9) { RecognitionFixtures.LABS.getValue(Color.WHITE) },
                                orientationLocked = false,
                            ),
                    ),
                calibration = CalibrationCenters(RecognitionFixtures.LABS),
                globalAnchored = true,
            )
        assertFalse(unorientedAnchored.isComplete)
        val unorientedFallback = unorientedAnchored.toFallbackStickers()
        assertEquals(Color.WHITE, unorientedFallback[4])
        for (i in 0 until 9) {
            if (i != 4) assertNull(unorientedFallback[i], "Unoriented non-center cell $i must stay null")
        }
        val unorientedReview = ScanReview.from(unorientedAnchored)
        assertEquals(48, unorientedReview.blanks.size)
        val reviewLabs = requireNotNull(unorientedReview.evidence).labs
        assertNotNull(reviewLabs[4])
        for (i in 0 until 9) {
            if (i != 4) assertNull(reviewLabs[i], "Unoriented non-center Lab $i must stay null")
        }

        // Key vs face mismatch must fail fast
        assertThrows(IllegalArgumentException::class.java) {
            ContinuousScanHandoff(
                faces =
                    mapOf(
                        Face.U to
                            ContinuousFaceHandoff(
                                face = Face.F,
                                colors = List(9) { null },
                                confidence = List(9) { StickerConfidence.UNCERTAIN },
                                labs = List(9) { null },
                                orientationLocked = false,
                            ),
                    ),
                globalAnchored = true,
            )
        }
    }

    @Test
    fun `assembleHandover preserves conflict-reopened nulls on 6-face handoffs and supports saved fallback plus logo derivation`() {
        // 1. 6-face handoff with a conflict-reopened null sticker (and populated Lab) must stay UNCERTAIN, never CIE76-reclassified
        val reopenedFaces =
            Face.entries.associateWith { f ->
                val colors = scrambledNet.getValue(f).mapIndexed { i, c -> if (f == Face.U && i == 0) null else c }
                val conf = List(9) { i -> if (f == Face.U && i == 0) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT }
                ContinuousFaceHandoff(
                    face = f,
                    colors = colors,
                    confidence = conf,
                    labs = scrambledNet.getValue(f).map { RecognitionFixtures.LABS.getValue(it) },
                    orientationLocked = true,
                )
            }
        val sixFaceWithConflict =
            ContinuousScanHandoff(
                faces = reopenedFaces,
                calibration = CalibrationCenters(RecognitionFixtures.LABS),
                globalAnchored = true,
            )
        val resConflict =
            assertInstanceOf(
                ScanResult.Full::class.java,
                ScanAssembler.assembleHandover(sixFaceWithConflict, emptyList()),
            )
        assertEquals(StickerConfidence.UNCERTAIN, resConflict.confidence[0], "Reopened cell must stay UNCERTAIN")

        // 2. Saved FR-24 calibration fills a missing/logo center while live handoff centers override stale saved centers
        val kept3 =
            listOf(Face.U, Face.F, Face.R).associateWith { f ->
                ContinuousFaceHandoff(
                    face = f,
                    colors = scrambledNet.getValue(f),
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs =
                        List(9) { idx ->
                            if (f == Face.U && idx == 4) null else RecognitionFixtures.LABS.getValue(scrambledNet.getValue(f)[idx])
                        },
                    orientationLocked = true,
                )
            }
        val staleSaved =
            CalibrationCenters(
                RecognitionFixtures.LABS.mapValues { (c, lab) ->
                    if (c == Color.WHITE) lab else Lab(lab.l, lab.a + 40.0, lab.b - 40.0)
                },
            )
        val added3 =
            listOf(Face.D, Face.L, Face.B).map { f ->
                RecognitionFixtures.sample(
                    center = Color.home(f),
                    up = Face.U.let { if (f == Face.D) Color.GREEN else Color.WHITE },
                    stickers = scrambledNet.getValue(f).map { RecognitionFixtures.LABS.getValue(it) },
                    face = f,
                )
            }
        // Include a stray colliding sample for kept Face.F with bad Labs to verify colliding added samples are filtered
        val strayF =
            RecognitionFixtures.sample(
                center = Color.GREEN,
                up = Color.WHITE,
                stickers = List(9) { Lab(10.0, 0.0, 0.0) },
                face = Face.F,
            )
        val savedRes =
            assertInstanceOf(
                ScanResult.Full::class.java,
                ScanAssembler.assembleHandover(
                    ContinuousScanHandoff(kept3, calibration = null, globalAnchored = true),
                    added3 + strayF,
                    saved = staleSaved,
                ),
            )
        assertEquals(scrambledFacelets, savedRes.facelets)

        // 3. Logo-guarded added face with saved = null derives center across kept + added 6-face Labs
        val fullLabKept3 =
            listOf(Face.U, Face.F, Face.R).associateWith { f ->
                ContinuousFaceHandoff(
                    face = f,
                    colors = scrambledNet.getValue(f),
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs = scrambledNet.getValue(f).map { RecognitionFixtures.LABS.getValue(it) },
                    orientationLocked = true,
                )
            }
        val addedWithLogo =
            listOf(Face.D, Face.L, Face.B).map { f ->
                RecognitionFixtures
                    .sample(
                        center = Color.home(f),
                        up = null,
                        stickers = scrambledNet.getValue(f).map { RecognitionFixtures.LABS.getValue(it) },
                        face = f,
                    ).copy(centerPlain = f != Face.D)
            }
        val logoRes =
            assertInstanceOf(
                ScanResult.Full::class.java,
                ScanAssembler.assembleHandover(
                    ContinuousScanHandoff(fullLabKept3, calibration = null, globalAnchored = true),
                    addedWithLogo,
                    saved = null,
                ),
            )
        assertEquals(scrambledFacelets, logoRes.facelets)
    }

    @Test
    fun `assembleHandover handles posed added samples and reports Partial gaps cleanly`() {
        val keptUF =
            listOf(Face.U, Face.F).associateWith { f ->
                ContinuousFaceHandoff(
                    face = f,
                    colors = scrambledNet.getValue(f),
                    confidence = List(9) { StickerConfidence.CONFIDENT },
                    labs = scrambledNet.getValue(f).map { RecognitionFixtures.LABS.getValue(it) },
                    orientationLocked = true,
                )
            }
        val handoffWithCal =
            ContinuousScanHandoff(
                faces = keptUF,
                calibration = CalibrationCenters(RecognitionFixtures.LABS),
                globalAnchored = true,
            )

        val posedR =
            RecognitionFixtures.sample(
                center = Color.RED,
                up = Color.WHITE,
                stickers = scrambledNet.getValue(Face.R).map { RecognitionFixtures.LABS.getValue(it) },
                face = Face.R,
            )
        val unposedD =
            RecognitionFixtures.sample(
                center = Color.YELLOW,
                up = null,
                stickers = scrambledNet.getValue(Face.D).map { RecognitionFixtures.LABS.getValue(it) },
                face = Face.D,
            )
        val dupL1 =
            RecognitionFixtures.sample(
                center = Color.ORANGE,
                up = Color.WHITE,
                stickers = scrambledNet.getValue(Face.L).map { RecognitionFixtures.LABS.getValue(it) },
                face = Face.L,
            )
        val dupL2 = dupL1.copy(orientationDegrees = 90)
        val blurredB =
            RecognitionFixtures.sample(
                center = Color.BLUE,
                up = Color.WHITE,
                stickers = scrambledNet.getValue(Face.B).map { RecognitionFixtures.LABS.getValue(it) },
                face = Face.B,
                quality = CaptureQuality.BLURRED,
            )

        val partial =
            assertInstanceOf(
                ScanResult.Partial::class.java,
                ScanAssembler.assembleHandover(handoffWithCal, listOf(posedR, unposedD, dupL1, dupL2, blurredB)),
            )
        assertEquals(setOf(Face.U, Face.F, Face.R), partial.observation.faces.keys)
        assertEquals(scrambledNet.getValue(Face.R), partial.observation.faces.getValue(Face.R))
        assertEquals(ScanGap.NO_POSE, partial.gaps[Face.D])
        assertEquals(ScanGap.DUPLICATE, partial.gaps[Face.L])
        assertEquals(ScanGap.POOR_QUALITY, partial.gaps[Face.B])

        // Uncalibrated and unclaimed (centerColor == null) gaps
        val unclaimedB =
            FaceSample(
                face = Face.B,
                orientationDegrees = 0,
                stickers = scrambledNet.getValue(Face.B).map { RecognitionFixtures.LABS.getValue(it) },
                quality = CaptureQuality.ACCEPTABLE,
                centerColor = null,
            )
        val uncalPartial =
            assertInstanceOf(
                ScanResult.Partial::class.java,
                ScanAssembler.assembleHandover(
                    ContinuousScanHandoff(keptUF, calibration = null, globalAnchored = true),
                    listOf(posedR, unclaimedB),
                    saved = null,
                ),
            )
        assertEquals(ScanGap.UNCALIBRATED, uncalPartial.gaps[Face.R])
        assertEquals(ScanGap.NO_POSE, uncalPartial.gaps[Face.B])
    }

    @Test
    fun `Story 10-32 assembleHandover with preserveUnread keeps unread kept stickers unread even when their Labs would classify`() {
        val home = Face.entries.associateWith { face -> List(9) { Color.home(face) } }
        val kept =
            ContinuousScanHandoff(
                faces =
                    listOf(Face.U, Face.F, Face.R).associateWith { face ->
                        ContinuousFaceHandoff(
                            face = face,
                            colors = home.getValue(face).mapIndexed { i, c -> c.takeUnless { face == Face.U && i == 0 } },
                            confidence =
                                List(9) { i ->
                                    if (face == Face.U && i == 0) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT
                                },
                            // The unread sticker carries a Lab that classifies cleanly as white.
                            labs = home.getValue(face).map { RecognitionFixtures.LABS.getValue(it) },
                            orientationLocked = true,
                        )
                    },
                calibration = null,
                globalAnchored = true,
            )
        val added =
            listOf(Face.D, Face.L, Face.B).map { face ->
                FaceSample(
                    face = face,
                    orientationDegrees = 0,
                    stickers = home.getValue(face).map { RecognitionFixtures.LABS.getValue(it) },
                    quality = CaptureQuality.ACCEPTABLE,
                    centerColor = Color.home(face),
                    centerPlain = true,
                )
            }
        // Default (Story 10.17 behaviour, unchanged): a partial hand-off with no calibration classifies the unread Lab.
        val classified = assertInstanceOf(ScanResult.Full::class.java, ScanAssembler.assembleHandover(kept, added))
        assertEquals(Color.WHITE, classified.facelets.colors[0])
        assertEquals(StickerConfidence.CONFIDENT, classified.confidence[0])
        assertNotNull(ScanReview.from(classified).stickers[0])

        val preserved = assertInstanceOf(ScanResult.Full::class.java, ScanAssembler.assembleHandover(kept, added, preserveUnread = true))
        assertEquals(StickerConfidence.UNCERTAIN, preserved.confidence[0])
        assertNull(ScanReview.from(preserved).stickers[0])
        // Every other kept sticker is untouched.
        assertEquals(classified.facelets.colors.drop(1), preserved.facelets.colors.drop(1))
        assertEquals(classified.confidence.drop(1), preserved.confidence.drop(1))
    }
}
