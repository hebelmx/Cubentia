package dev.cubentia.app.camera

import dev.cubentia.app.ScanRouteTest
import dev.cubentia.app.camera.debugview.ContinuousDebugOverlay
import dev.cubentia.app.camera.debugview.DebugLattice
import dev.cubentia.app.camera.debugview.DebugPeak
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.CaptureQuality
import dev.cubentia.domain.recognition.FaceSample
import dev.cubentia.domain.recognition.ScanReview
import dev.cubentia.domain.recognition.StickerConfidence
import dev.cubentia.domain.recognition.continuous.ContinuousFaceHandoff
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import dev.cubentia.domain.recognition.continuous.FaceSlot
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.freeface.FreeFaceCue
import dev.cubentia.domain.text.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A hand-off of [faces] of the solved cube, as a complete Quick Scan exports its six; [blank] leaves one sticker unread. */
internal fun testHandoff(
    faces: Collection<Face>,
    blank: FaceSlot? = null,
): ContinuousScanHandoff {
    val state = CubeState.SOLVED.toFacelets().colors
    return ContinuousScanHandoff(
        faces.associateWith { face ->
            val colors = List(9) { i -> state[face.ordinal * 9 + i].takeUnless { FaceSlot(face, i) == blank } }
            ContinuousFaceHandoff(
                face,
                colors,
                colors.map { if (it == null) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT },
                List(9) { ScanRouteTest.labs.getValue(Color.home(face)) },
                true,
            )
        },
        CalibrationCenters(ScanRouteTest.labs).takeIf { faces.size == 6 },
        true,
    )
}

class ContinuousQuickScanFlowTest {
    private val start = ContinuousQuickScanFlow()

    /** The reader's cue with [seen] sides seen and no cube yet (below six sides). */
    private fun turn(seen: Int) = FreeFaceCue.TurnToShowEverySide(seen).toText()

    /** GH #415: an axis-aligned quad from ([left], [top]) of [width]×[height] in view fractions. */
    private fun rect(
        left: Double,
        top: Double,
        width: Double = 0.4,
        height: Double = 0.4,
    ) = ContinuousOverlayQuad(
        listOf(Point2D(left, top), Point2D(left + width, top), Point2D(left + width, top + height), Point2D(left, top + height)),
    )

    /** [n] frames of one side seen, each with [overlays] as the faces read in it. */
    private fun ContinuousQuickScanFlow.frames(
        n: Int,
        overlays: List<ContinuousOverlayQuad>,
        analysed: Boolean = true,
        cubeSpacingPx: Double? = null,
    ): ContinuousQuickScanFlow =
        (1..n).fold(this) { flow, _ ->
            flow.next(testFreeFrame(1, overlays = overlays, analysed = analysed, cubeSpacingPx = cubeSpacingPx), 250L)
        }

    private val moveIntoFrame = Text("msg.quick-scan.continuous.move-into-frame")
    private val moveCloser = Text("msg.quick-scan.continuous.move-closer")
    private val bringIntoView = Text(ContinuousQuickScanFlow.BRING_INTO_VIEW_KEY)

    /** 75 % of the quad's area is right of the preview. */
    private val mostlyOff = listOf(rect(0.9, 0.2))
    private val inView = listOf(rect(0.2, 0.2))

    @Test fun aCountThatFallsAnnouncesAndTicksNothingAndTheNextIncreaseIsAnnouncedAnew() {
        val three = start.next(testFreeFrame(3), 250L)
        assertEquals(CountAnnouncement(3, 1), three.announcement)
        assertEquals(listOf(ContinuousQuickScanFlow.Pulse.Tick), three.pulsesSince(start))
        assertTrue(three.confirmClose)
        val fewer = three.next(testFreeFrame(2), 250L)
        assertEquals(2, fewer.count)
        assertEquals(three.announcement, fewer.announcement)
        assertTrue(fewer.pulsesSince(three).isEmpty())
        assertEquals(CountAnnouncement(3, 2), fewer.next(testFreeFrame(3), 250L).announcement)
    }

    @Test fun aFaceWhollyOffThePreviewHasNoOutlineButItsSideStays() {
        val onScreen = rect(0.2, 0.2)
        // All four corners right of x = 1.
        val offScreen = rect(1.1, 0.2)
        val frame = testFreeFrame(1, overlays = listOf(onScreen, offScreen), facesRead = 2)
        val flow = start.next(frame, 250L)
        assertEquals(listOf(onScreen.viewCorners), flow.outlines.map { it.corners })
        assertEquals(frame.free, flow.free)
        assertEquals(listOf(testFreeSide(0)), flow.free?.progress?.sides)
        // An outline drawn last frame goes at once when its face leaves the preview; the side seen stays.
        val left = flow.next(testFreeFrame(1, overlays = listOf(rect(1.2, 0.2))), 250L)
        assertTrue(left.outlines.isEmpty())
        assertEquals(1, left.count)
        // A face partly in view keeps its outline (drawing is clipped to the pane).
        val partly = rect(0.8, 0.2)
        assertEquals(listOf(partly.viewCorners), start.next(testFreeFrame(1, overlays = listOf(partly)), 250L).outlines.map { it.corners })
    }

    @Test fun mostlyOutOfViewForThreeAnalysedFramesShowsTheFramingCue() {
        val one = start.frames(1, mostlyOff)
        val two = one.frames(1, mostlyOff)
        assertEquals(turn(1), one.cueText)
        assertEquals(turn(1), two.cueText)
        val three = two.frames(1, mostlyOff)
        assertEquals(moveIntoFrame, three.cueText)
        // The reader's own cue is still the state's: the framing cue only covers it on the line.
        assertEquals(FreeFaceCue.TurnToShowEverySide(1), three.free?.progress?.cue)
        // Summed over all quads: one in view and one mostly out is under half out.
        assertFalse(ViewClip.mostlyOutOfView(listOf(rect(0.1, 0.1).viewCorners, rect(0.9, 0.2).viewCorners)))
        assertEquals(turn(1), start.frames(5, listOf(rect(0.1, 0.1), rect(0.9, 0.2))).cueText)
    }

    @Test fun backInViewTheReadersCueReturnsAfterTheThirdAnalysedFrame() {
        val shown = start.frames(3, mostlyOff)
        assertEquals(moveIntoFrame, shown.cueText)
        for (back in listOf(inView, listOf(rect(0.7, 0.2)))) {
            val two = shown.frames(2, back)
            assertEquals(moveIntoFrame, two.cueText)
            assertEquals(turn(1), two.frames(1, back).cueText)
        }
        // No face read at all clears it by the same count; by then "Bring the cube into view." is due.
        val none = testFreeFrame(1, facesRead = 0)
        val twoEmpty = shown.next(none, 250L).next(none, 250L)
        assertEquals(moveIntoFrame, twoEmpty.cueText)
        val threeEmpty = twoEmpty.next(none, 250L)
        assertFalse(threeEmpty.framingShown)
        assertEquals(bringIntoView, threeEmpty.cueText)
        // A frame mostly out again restarts the count to clear.
        val interrupted = shown.frames(2, inView).frames(1, mostlyOff).frames(2, inView)
        assertEquals(moveIntoFrame, interrupted.cueText)
    }

    @Test fun theCuesAheadOfTheFramingCueWinAndTheCuesAfterItDoNot() {
        val shown = start.frames(3, mostlyOff)
        assertEquals(moveIntoFrame, shown.cueText)
        // An accepted cube, and no face read for three frames, come before it.
        val accepted = shown.next(testFreeFrame(6, accepted = CubeState.SOLVED, overlays = mostlyOff), 250L)
        assertTrue(accepted.framingShown)
        assertEquals(FreeFaceCue.AllVerified.toText(), accepted.cueText)
        val faceless = shown.copy(facelessFrames = ContinuousQuickScanFlow.FRAMING_CUE_FRAMES)
        assertTrue(faceless.framingShown)
        assertEquals(bringIntoView, faceless.cueText)
        // "Still not sure", the glare cue and the reader's cues come after it.
        assertEquals(moveIntoFrame, shown.copy(stillUnsure = true).cueText)
        for (later in listOf(
            testFreeFrame(3, overlays = mostlyOff, glareShare = 1.0),
            testFreeFrame(6, overlays = mostlyOff),
            testFreeFrame(6, cue = FreeFaceCue.TurnToShowEverySide(6), overlays = mostlyOff),
        )) {
            assertEquals(moveIntoFrame, shown.next(later, 250L).cueText)
        }
    }

    @Test fun skippedFramesNeitherAdvanceNorResetTheFramingCount() {
        val held = start.frames(2, mostlyOff)
        val skipped = held.frames(4, emptyList(), analysed = false)
        assertEquals(turn(1), skipped.cueText)
        assertEquals(moveIntoFrame, skipped.frames(1, mostlyOff).cueText)
        // Clearing too: two frames back in view, a skipped frame, then one more.
        val shown = skipped.frames(1, mostlyOff)
        val clearing = shown.frames(2, inView).frames(1, emptyList(), analysed = false)
        assertEquals(moveIntoFrame, clearing.cueText)
        assertEquals(turn(1), clearing.frames(1, inView).cueText)
    }

    @Test fun exactlyHalfOutOfViewIsNotMostlyOut() {
        val half = rect(0.5, 0.2, width = 1.0)
        assertFalse(ViewClip.mostlyOutOfView(listOf(half.viewCorners)))
        assertFalse(start.frames(5, listOf(half)).framingShown)
        assertTrue(ViewClip.mostlyOutOfView(listOf(rect(0.51, 0.2, width = 1.0).viewCorners)))
        assertEquals(ContinuousQuickScanFlow.MOSTLY_OUT_OF_VIEW_FRACTION, 0.5, 0.0)
        assertEquals(3, ContinuousQuickScanFlow.FRAMING_CUE_FRAMES)
        // No quads, or no area: not out of view.
        assertFalse(ViewClip.mostlyOutOfView(emptyList()))
        assertFalse(ViewClip.mostlyOutOfView(listOf(List(4) { Point2D(2.0, 2.0) })))
        // A quad across a corner of the preview: a quarter of it in view.
        assertEquals(0.01, ViewClip.visibleArea(rect(-0.1, -0.1, 0.2, 0.2).viewCorners), 1e-12)
        assertEquals(0.0, ViewClip.visibleArea(rect(-0.5, 0.2, 0.3, 0.3).viewCorners), 0.0)
    }

    @Test fun moveCloserCueShowsClearsHoldsDeadbandAndRespectsBoundariesAndSkippedFrames() {
        assertEquals(12.0, ContinuousQuickScanFlow.MOVE_CLOSER_SHOW_PX, 0.0)
        assertEquals(14.0, ContinuousQuickScanFlow.MOVE_CLOSER_CLEAR_PX, 0.0)
        assertTrue(Text(ContinuousQuickScanFlow.MOVE_CLOSER_KEY) in ContinuousQuickScanFlow.allCueTexts())

        // Normal distance (> 14 px) never shows the cue.
        assertEquals(turn(1), start.frames(5, inView, cubeSpacingPx = 16.0).cueText)

        // Exact show boundary (12.0 px) and invalid spacings (0.0, NaN, +Infinity) when hidden do not trigger.
        assertFalse(start.frames(5, inView, cubeSpacingPx = 12.0).moveCloserShown)
        assertFalse(start.frames(5, inView, cubeSpacingPx = 0.0).moveCloserShown)
        assertFalse(start.frames(5, inView, cubeSpacingPx = Double.NaN).moveCloserShown)
        assertFalse(start.frames(5, inView, cubeSpacingPx = Double.POSITIVE_INFINITY).moveCloserShown)

        // Interrupted show run resets: 2 small -> 1 normal -> 2 small stays hidden.
        val interruptedShow =
            start
                .frames(2, inView, cubeSpacingPx = 10.5)
                .frames(1, inView, cubeSpacingPx = 15.0)
                .frames(2, inView, cubeSpacingPx = 10.5)
        assertFalse(interruptedShow.moveCloserShown)
        assertEquals(turn(1), interruptedShow.cueText)

        // Small cube (< 12.0 px) shows on frame 3, not frames 1-2.
        val one = start.frames(1, inView, cubeSpacingPx = 10.5)
        val two = one.frames(1, inView, cubeSpacingPx = 10.5)
        assertEquals(turn(1), one.cueText)
        assertEquals(turn(1), two.cueText)
        // Skipped frames neither advance nor reset the show count.
        val skippedWhileShowing = two.frames(3, inView, analysed = false, cubeSpacingPx = 20.0)
        assertEquals(turn(1), skippedWhileShowing.cueText)
        val shown = skippedWhileShowing.frames(1, inView, cubeSpacingPx = 10.5)
        assertTrue(shown.moveCloserShown)
        assertEquals(moveCloser, shown.cueText)

        // Deadband [12.0, 14.0] and exact clear boundary (14.0) keep the cue shown and reset the clear count.
        val inDeadband =
            shown
                .frames(2, inView, cubeSpacingPx = 15.0)
                .frames(1, inView, cubeSpacingPx = 13.0)
                .frames(2, inView, cubeSpacingPx = 15.0)
        assertTrue(inDeadband.moveCloserShown)
        assertEquals(moveCloser, inDeadband.cueText)
        assertTrue(shown.frames(5, inView, cubeSpacingPx = 14.0).moveCloserShown)

        // Clears on 3rd consecutive frame with spacing > 14.0 (skipping frames preserves progress).
        val clearing =
            shown
                .frames(2, inView, cubeSpacingPx = 14.5)
                .frames(2, inView, analysed = false, cubeSpacingPx = 8.0)
        assertEquals(moveCloser, clearing.cueText)
        val cleared = clearing.frames(1, inView, cubeSpacingPx = 14.5)
        assertFalse(cleared.moveCloserShown)
        assertEquals(turn(1), cleared.cueText)

        // Also clears after 3 consecutive frames with no fitted faces (null) or invalid spacing (0.0, NaN, +Infinity).
        for (invalid in listOf(null, 0.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val twoInvalid = shown.frames(2, inView, cubeSpacingPx = invalid)
            assertEquals(moveCloser, twoInvalid.cueText)
            assertEquals(turn(1), twoInvalid.frames(1, inView, cubeSpacingPx = invalid).cueText)
        }
    }

    @Test fun moveCloserCueRespectsTheFullCuePrecedence() {
        val bothShown =
            start
                .frames(3, inView, cubeSpacingPx = 10.0)
                .frames(3, mostlyOff, cubeSpacingPx = 10.0)
        assertTrue(bothShown.framingShown)
        assertTrue(bothShown.moveCloserShown)
        // "Move the cube into the frame." beats "Move the cube closer.".
        assertEquals(moveIntoFrame, bothShown.cueText)

        val closerOnly = start.frames(3, inView, cubeSpacingPx = 10.0)
        assertFalse(closerOnly.framingShown)
        assertTrue(closerOnly.moveCloserShown)
        // An accepted cube, and no face read for three frames, beat "Move the cube closer.".
        val accepted = closerOnly.next(testFreeFrame(6, accepted = CubeState.SOLVED, overlays = inView, cubeSpacingPx = 10.0), 250L)
        assertTrue(accepted.moveCloserShown)
        assertEquals(FreeFaceCue.AllVerified.toText(), accepted.cueText)
        val faceless = closerOnly.copy(facelessFrames = ContinuousQuickScanFlow.FRAMING_CUE_FRAMES)
        assertTrue(faceless.moveCloserShown)
        assertEquals(bringIntoView, faceless.cueText)
        // "Move the cube closer." beats "Still not sure", the glare cue and every cue of the reader.
        assertEquals(moveCloser, closerOnly.copy(stillUnsure = true).cueText)
        val later =
            (0..6).map { testFreeFrame(it, cue = FreeFaceCue.TurnToShowEverySide(it), overlays = inView, cubeSpacingPx = 10.0) } +
                testFreeFrame(6, overlays = inView, cubeSpacingPx = 10.0) +
                testFreeFrame(3, overlays = inView, cubeSpacingPx = 10.0, glareShare = 1.0)
        for (frame in later) assertEquals(moveCloser, closerOnly.next(frame, 250L).cueText)
    }

    /** GH #409: each frame's debug overlay is carried as it came, and a frame without one clears it. */
    @Test fun theFramesDebugOverlayIsCarriedAndClearedWithIt() {
        val frame = testFreeFrame(0, facesRead = 0)
        val debug =
            ContinuousDebugOverlay(
                listOf(DebugPeak(0.3, 0.4, 0.9f)),
                listOf(DebugLattice(List(9) { Point2D(0.5, 0.5) }, List(9) { it != 8 })),
                "peaks=1 fitted=1 sampled=1",
            )
        val shown = start.next(frame.copy(layer = debug), 0)
        assertEquals(debug, shown.layer)
        assertEquals(ContinuousDebugOverlay.SKIPPED, shown.next(frame.copy(layer = ContinuousDebugOverlay.SKIPPED), 0).layer)
        assertNull(shown.next(frame, 0).layer)
        assertNull(start.next(frame, 0).layer)
    }

    /**
     * GH #499: a frame whose preview is gone by the time main handles it applies the reader's sides, count, cue and
     * completion, and leaves the outlines, the framing cues' counts and the debug overlay as they were.
     */
    @Test fun aStaleFrameKeepsOutlinesFramingCountsAndDebugOverlay() {
        val offView = listOf(rect(0.9, 0.9))
        val debug = ContinuousDebugOverlay(listOf(DebugPeak(0.3, 0.4, 0.9f)), emptyList(), "peaks=1")
        val before =
            start
                .frames(1, inView)
                .next(testFreeFrame(1, overlays = offView, cubeSpacingPx = 10.0).copy(layer = debug), 0)
        assertEquals(1, before.framingRun)
        assertEquals(1, before.moveCloserRun)
        assertTrue(before.outlines.isNotEmpty())
        val three = testFreeFrame(3, overlays = listOf(rect(0.5, 0.5)), cubeSpacingPx = 10.0)
        var after = before
        repeat(4) { after = after.next(three, 5_000, false) }
        assertEquals(before.outlines, after.outlines)
        assertEquals(before.layer, after.layer)
        assertEquals(before.framingShown to before.framingRun, after.framingShown to after.framingRun)
        assertEquals(before.moveCloserShown to before.moveCloserRun, after.moveCloserShown to after.moveCloserRun)
        assertEquals(three.free, after.free)
        assertEquals(3, after.count)
        assertEquals(CountAnnouncement(3, 2), after.announcement)
        assertEquals(turn(3), after.cueText)
        val complete = after.next(testFreeFrame(6, accepted = CubeState.SOLVED), 5_000, false)
        assertTrue(complete.complete)
        assertEquals(6_000L, complete.reviewAtMs)
        assertTrue(complete.outlines.isEmpty())
    }

    /** GH #558: outlines of a preview that changed are not kept by the first current frame. */
    @Test fun theFirstCurrentFrameAfterAResizeStartsItsOutlinesAfresh() {
        val before = start.next(testFreeFrame(1, overlays = listOf(rect(0.1, 0.1))), 0)
        val moved = testFreeFrame(1, overlays = listOf(rect(0.5, 0.5)))
        val stale = before.next(moved, 0, false)
        assertEquals(listOf(rect(0.1, 0.1).viewCorners), stale.outlines.map { it.corners })
        val current = stale.next(moved, 0)
        assertEquals(listOf(rect(0.5, 0.5).viewCorners), current.outlines.map { it.corners })
        assertFalse(current.outlinesStale)
        val empty = stale.next(testFreeFrame(1, facesRead = 0), 0)
        assertTrue(empty.outlines.isEmpty())
    }

    @Test fun completeHoldsForASecondAndRetakeUsesEvidenceWithoutSixSamples() {
        val full = testHandoff(Face.entries)
        val before = start.next(testFreeFrame(6), 250L)
        val complete = before.next(testFreeFrame(6, accepted = CubeState.SOLVED), 250L)
        assertEquals(1250L, complete.reviewAtMs)
        assertEquals(listOf(ContinuousQuickScanFlow.Pulse.Confirm), complete.pulsesSince(before))
        val original = GuidedScanPhase.Review(ScanReview.from(full))
        val retaken = GuidedScanFlow.reviewAfterRetake(original, listOf(sample(Face.F)))
        assertEquals(CubeState.SOLVED.toFacelets().colors, retaken.review.stickers)
        assertNotNull(retaken.review.evidence)
    }

    /**
     * *Scan face by face* hands nothing over (the reader places no side before it accepts a cube), so Guided is asked for
     * all six faces: they alone make the review, with no blank, and a later retake of one face calibrates from them.
     */
    @Test fun scanFaceByFaceHandsNothingOverAndTheSixGuidedFacesMakeAReviewWithNoBlanks() {
        val kept = ContinuousScanHandoff(emptyMap(), globalAnchored = false)
        val asked = Face.entries - kept.faces.keys
        assertEquals(Face.entries.toList(), asked)
        val review = handoverReview(kept, asked.map(::sample), null)
        assertEquals(6, review.samples.size)
        assertTrue(review.review.blanks.isEmpty())
        assertEquals(CubeState.SOLVED, review.review.accepted)
        val retaken = GuidedScanFlow.reviewAfterRetake(review, listOf(sample(Face.F)))
        assertEquals(CubeState.SOLVED.toFacelets().colors, retaken.review.stickers)
        assertNotNull(retaken.review.accepted)
        // Before Guided has captured a face, the review holds only the six fixed home centres.
        val partial = handoverReview(kept, emptyList(), null).review
        assertEquals(6, partial.stickers.count { it != null })
    }

    private fun sample(face: Face) =
        FaceSample(
            face = face,
            orientationDegrees = 0,
            stickers = List(9) { ScanRouteTest.labs.getValue(Color.home(face)) },
            quality = CaptureQuality.ACCEPTABLE,
            centerColor = Color.home(face),
            centerPlain = true,
        )
}
