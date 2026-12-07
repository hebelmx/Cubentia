package dev.cubentia.app.camera

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.freeface.FreeFaceCue
import dev.cubentia.domain.recognition.freeface.FreeFaceProgress
import dev.cubentia.domain.recognition.freeface.FreeFaceSide
import dev.cubentia.domain.text.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Side [index] of a free-order scan as a tile shows it: its centre in the colour of that index, the rest white. */
internal fun testFreeSide(index: Int) = FreeFaceSide(List(9) { if (it == 4) Color.entries[index % Color.entries.size] else Color.WHITE })

/**
 * A frame of the free-order reader with [sides] sides seen. The cue is the reader's for that number unless [cue] is
 * given; [accepted] makes it the frame of an accepted cube.
 */
internal fun testFreeFrame(
    sides: Int,
    cue: FreeFaceCue? = null,
    accepted: CubeState? = null,
    facesRead: Int = 1,
    glareShare: Double = 0.0,
    overlays: List<ContinuousOverlayQuad> = emptyList(),
    analysed: Boolean = true,
    cubeSpacingPx: Double? = null,
): ContinuousFrame {
    val shown =
        cue ?: when {
            accepted != null -> FreeFaceCue.AllVerified
            sides >= 6 -> FreeFaceCue.ShowTwoSides
            else -> FreeFaceCue.TurnToShowEverySide(sides)
        }
    return ContinuousFrame(
        testSnapshot(testHandoff(emptyList(), anchored = false)),
        overlays,
        analysed = analysed,
        cubeSpacingPx = cubeSpacingPx,
        free = FreeOrderFrame(FreeFaceProgress(List(sides, ::testFreeSide), shown), accepted, if (analysed) facesRead else 0, glareShare),
    )
}

/**
 * Story 10.40: the Quick Scan screen state on the free-order reader, one test per row of the spec's I/O matrix that the
 * state decides (the screen, the activity and the recording have their own tests).
 */
class ContinuousQuickScanFreeOrderFlowTest {
    private val start = ContinuousQuickScanFlow(freeOrder = true)

    private fun quad(
        left: Double,
        right: Double,
    ) = ContinuousOverlayQuad(null, Face.U, listOf(Point2D(left, 0.2), Point2D(right, 0.2), Point2D(right, 0.6), Point2D(left, 0.6)))

    private fun text(flow: ContinuousQuickScanFlow) = flow.cueText

    private fun turn(seen: Int) = Text("msg.quick-scan.free.turn-all-sides", mapOf("count" to seen))

    private val bring = Text("msg.quick-scan.continuous.bring-into-view")
    private val twoSides = Text("msg.quick-scan.free.show-two-sides")

    @Test fun aNewFreeOrderScanHasNothingInViewNoTileAndNoSideSeen() {
        assertEquals(bring, text(start))
        assertEquals(0, start.count)
        assertEquals(Text("msg.quick-scan.sides-seen", mapOf("n" to 0)), start.countLabel())
        assertFalse(start.confirmClose)
        assertFalse(start.complete)
        assertFalse(start.reviewAndCorrectOffered())
        // Frames that read no face keep it so.
        val empty = start.next(testFreeFrame(0, facesRead = 0), 0).next(testFreeFrame(0, facesRead = 0), 33)
        assertEquals(bring, text(empty))
        assertEquals(0, empty.count)
        assertTrue(
            empty.free!!
                .progress.sides
                .isEmpty(),
        )
        assertNull(empty.announcement)
    }

    @Test fun aMapperFlowBecomesAFreeOrderOneOnTheFirstFreeOrderFrame() {
        val flow = ContinuousQuickScanFlow().next(testFreeFrame(2), 0)
        assertTrue(flow.freeOrder)
        assertNull(flow.snapshot)
        assertEquals(2, flow.count)
        assertEquals(Text("msg.quick-scan.sides-seen", mapOf("n" to 2)), flow.countLabel())
    }

    @Test fun bringIntoViewReturnsAfterThreeAnalysedFramesWithNoFaceRead() {
        var flow = start.next(testFreeFrame(2), 0)
        assertEquals(turn(2), text(flow))
        flow = flow.next(testFreeFrame(2, facesRead = 0), 33)
        flow = flow.next(testFreeFrame(2, facesRead = 0), 66)
        assertEquals("two empty frames are not enough", turn(2), text(flow))
        // A frame that was not analysed neither counts nor resets the run.
        flow = flow.next(testFreeFrame(2, analysed = false), 99)
        assertEquals(turn(2), text(flow))
        flow = flow.next(testFreeFrame(2, facesRead = 0), 132)
        assertEquals(bring, text(flow))
        // The tiles and the count stay: the cube is only out of view.
        assertEquals(2, flow.count)
        assertEquals(turn(2), text(flow.next(testFreeFrame(2), 165)))
    }

    @Test fun theFramingCuesWinOverTheReadersCuesByTheThreeFrameRule() {
        val outside = listOf(quad(-0.9, 0.1))
        var flow = start.next(testFreeFrame(3), 0)
        repeat(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES - 1) { flow = flow.next(testFreeFrame(3, overlays = outside), 33L * it) }
        assertEquals(turn(3), text(flow))
        flow = flow.next(testFreeFrame(3, overlays = outside), 99)
        assertEquals(Text(ContinuousQuickScanFlow.MOVE_INTO_FRAME_KEY), text(flow))
        // Also over "two sides at once" and the glare cue.
        assertEquals(
            Text(ContinuousQuickScanFlow.MOVE_INTO_FRAME_KEY),
            text(flow.next(testFreeFrame(6, overlays = outside, glareShare = 1.0), 132)),
        )
        repeat(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES) {
            flow =
                flow.next(testFreeFrame(3, overlays = listOf(quad(0.2, 0.6))), 200L + it)
        }
        assertEquals(turn(3), text(flow))

        repeat(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES) { flow = flow.next(testFreeFrame(3, cubeSpacingPx = 8.0), 300L + it) }
        assertEquals(Text(ContinuousQuickScanFlow.MOVE_CLOSER_KEY), text(flow))
        repeat(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES) { flow = flow.next(testFreeFrame(3, cubeSpacingPx = 20.0), 400L + it) }
        assertEquals(turn(3), text(flow))
    }

    @Test fun sidesArriveWithTheirTilesTheCountACueATickAndAnAnnouncementEach() {
        var flow = start
        for (seen in 1..5) {
            val before = flow
            flow = flow.next(testFreeFrame(seen), seen * 1000L)
            assertEquals(seen, flow.count)
            assertEquals(List(seen, ::testFreeSide), flow.free!!.progress.sides)
            assertEquals(turn(seen), text(flow))
            assertEquals(CountAnnouncement(seen, seen), flow.announcement)
            assertEquals(listOf(ContinuousQuickScanFlow.Pulse.Tick), flow.pulsesSince(before))
            assertTrue(flow.confirmClose)
        }
        // The same count again announces and ticks nothing.
        val same = flow.next(testFreeFrame(5), 6000)
        assertEquals(flow.announcement, same.announcement)
        assertTrue(same.pulsesSince(flow).isEmpty())
        assertFalse(same.reviewAndCorrectOffered())
    }

    @Test fun sixSidesWithoutACubeAskForTwoSidesAtOnce() {
        val flow = start.next(testFreeFrame(5), 0).next(testFreeFrame(6), 1000)
        assertEquals(6, flow.count)
        assertEquals(twoSides, text(flow))
        assertFalse(flow.complete)
        assertNull(flow.reviewAtMs)
        assertFalse(flow.reviewAndCorrectOffered())
        // Six tiles stay while a later decode has fewer sides: the reader's own cue then names all six as seen.
        val fewer = flow.next(testFreeFrame(6, cue = FreeFaceCue.TurnToShowEverySide(6)), 2000)
        assertEquals(turn(6), text(fewer))
    }

    @Test fun glareOnMoreThanHalfOfTheLastSecondsReadsReplacesTheReadersCue() {
        val glare = Text("msg.quick-scan.free.tilt-away-light")
        assertEquals(turn(3), text(start.next(testFreeFrame(3, glareShare = 0.5), 0)))
        assertEquals(glare, text(start.next(testFreeFrame(3, glareShare = 0.51), 0)))
        assertEquals(glare, text(start.next(testFreeFrame(6, glareShare = 1.0), 0)))
        assertEquals(twoSides, text(start.next(testFreeFrame(6, glareShare = 1.0), 0).next(testFreeFrame(6), 33)))
    }

    @Test fun stillUnsureShowsThirtySecondsAfterSixSidesWereFirstSeenUntilAcceptOrReset() {
        val unsure = Text("msg.quick-scan.free.still-unsure")
        var flow = start.next(testFreeFrame(5), 0)
        // The clock starts when six sides are first seen, not when the scan starts.
        flow = flow.next(testFreeFrame(6), 20_000)
        flow = flow.next(testFreeFrame(6), 49_999)
        assertEquals(twoSides, text(flow))
        flow = flow.next(testFreeFrame(6), 50_000)
        assertEquals(unsure, text(flow))
        // It stays over the reader's cue and the glare cue.
        flow = flow.next(testFreeFrame(6, cue = FreeFaceCue.TurnToShowEverySide(6), glareShare = 1.0), 51_000)
        assertEquals(unsure, text(flow))
        assertTrue(flow.pulsesSince(start).none { it == ContinuousQuickScanFlow.Pulse.Reject })
        // An accepted cube ends it.
        val accepted = flow.next(testFreeFrame(6, accepted = CubeState.SOLVED), 60_000)
        assertEquals(Text("msg.quick-scan.free.all-verified"), text(accepted))
        // Reset is a new state: no clock, no cue.
        val reset = ContinuousQuickScanFlow(freeOrder = true).next(testFreeFrame(6), 61_000)
        assertEquals(twoSides, text(reset))
        assertEquals(61_000L, reset.sixSeenAtMs)
    }

    @Test fun bringIntoViewAndTheFramingCuesWinOverStillUnsureWhichReturnsWhenTheyClear() {
        val unsure = Text("msg.quick-scan.free.still-unsure")
        val frames = ContinuousQuickScanFlow.FRAMING_CUE_FRAMES
        var flow = start.next(testFreeFrame(6), 0).next(testFreeFrame(6), ContinuousQuickScanFlow.STILL_UNSURE_MS)
        assertEquals(unsure, text(flow))
        // The cube mostly out of view: "Move the cube into the frame." wins, and "Still not sure" returns when it clears.
        repeat(frames) { flow = flow.next(testFreeFrame(6, overlays = listOf(quad(-0.9, 0.1))), 31_000L + it) }
        assertEquals(Text(ContinuousQuickScanFlow.MOVE_INTO_FRAME_KEY), text(flow))
        repeat(frames) { flow = flow.next(testFreeFrame(6, overlays = listOf(quad(0.2, 0.6))), 32_000L + it) }
        assertEquals(unsure, text(flow))
        // The cube too small: "Move the cube closer." wins, then clears.
        repeat(frames) { flow = flow.next(testFreeFrame(6, cubeSpacingPx = 8.0), 33_000L + it) }
        assertEquals(Text(ContinuousQuickScanFlow.MOVE_CLOSER_KEY), text(flow))
        repeat(frames) { flow = flow.next(testFreeFrame(6, cubeSpacingPx = 20.0), 34_000L + it) }
        assertEquals(unsure, text(flow))
        // No face read: "Bring the cube into view." wins, until a face is read again.
        repeat(frames) { flow = flow.next(testFreeFrame(6, facesRead = 0), 35_000L + it) }
        assertEquals(bring, text(flow))
        assertEquals(unsure, text(flow.next(testFreeFrame(6), 36_000)))
    }

    @Test fun anAcceptedCubeVerifiesAll54ConfirmsOnceAndOpensTheReviewAfterItsHold() {
        val before = start.next(testFreeFrame(6, overlays = listOf(quad(0.2, 0.6))), 0)
        assertEquals(1, before.outlines.size)
        val accepted = before.next(testFreeFrame(6, accepted = CubeState.SOLVED, overlays = listOf(quad(0.2, 0.6))), 5000)
        assertTrue(accepted.complete)
        assertEquals(6, accepted.count)
        assertEquals(Text("msg.quick-scan.free.all-verified"), text(accepted))
        assertEquals(listOf(ContinuousQuickScanFlow.Pulse.Confirm), accepted.pulsesSince(before))
        assertEquals(6000L, accepted.reviewAtMs)
        // The analysis stops there, so no outline is left on the screen.
        assertTrue(accepted.outlines.isEmpty())
        assertFalse(accepted.reviewAndCorrectOffered())
        val again = accepted.next(testFreeFrame(6, accepted = CubeState.SOLVED), 5500)
        assertEquals(6000L, again.reviewAtMs)
        assertTrue(again.pulsesSince(accepted).isEmpty())
        // A cube accepted from five tiles still counts six sides, with its tick.
        val early = start.next(testFreeFrame(5), 0)
        val jump = early.next(testFreeFrame(5, accepted = CubeState.SOLVED), 1000)
        assertEquals(6, jump.count)
        assertEquals(listOf(ContinuousQuickScanFlow.Pulse.Tick, ContinuousQuickScanFlow.Pulse.Confirm), jump.pulsesSince(early))
    }

    @Test fun theOutlinesAreTheFacesReadInTheFrameAsReadWithNoSmoothing() {
        val first = start.next(testFreeFrame(1, overlays = listOf(quad(0.1, 0.3), quad(0.5, 0.7))), 0)
        assertEquals(listOf(quad(0.1, 0.3).viewCorners, quad(0.5, 0.7).viewCorners), first.outlines.values.map { it.corners })
        // The next frame's faces replace them: not averaged, none kept.
        val second = first.next(testFreeFrame(1, overlays = listOf(quad(0.2, 0.4))), 33)
        assertEquals(listOf(quad(0.2, 0.4).viewCorners), second.outlines.values.map { it.corners })
        // A face wholly outside the preview has no outline; a frame that was not read keeps what is drawn.
        val outside = second.next(testFreeFrame(1, overlays = listOf(quad(1.2, 1.6))), 66)
        assertTrue(outside.outlines.isEmpty())
        val skipped = second.next(testFreeFrame(1, analysed = false), 66)
        assertEquals(second.outlines.values.map { it.corners }, skipped.outlines.values.map { it.corners })
        // GH #558: outlines from a preview that has since changed are kept only until the next current frame.
        val stale = second.next(testFreeFrame(1, overlays = listOf(quad(0.6, 0.8))), 99, viewCurrent = false)
        assertEquals(second.outlines, stale.outlines)
        assertTrue(stale.outlinesStale)
        assertTrue(stale.next(testFreeFrame(1, analysed = false), 132).outlines.isEmpty())
    }

    @Test fun theOutlinesGoAfterTwoFramesInARowThatWereNotRead() {
        val drawn = start.next(testFreeFrame(1, overlays = listOf(quad(0.1, 0.3))), 0)
        val one = drawn.next(testFreeFrame(1, analysed = false), 33)
        val two = one.next(testFreeFrame(1, analysed = false), 66)
        assertEquals(1, one.outlines.size)
        assertEquals(1, two.outlines.size)
        // As the mapper's outlines: drawn through two frames without a read, gone on the next.
        val three = two.next(testFreeFrame(1, analysed = false), 99)
        assertTrue(three.outlines.isEmpty())
        assertTrue(three.next(testFreeFrame(1, analysed = false), 132).outlines.isEmpty())
        // A frame of a changed preview is not a current one: it neither counts nor drops.
        assertEquals(1, two.next(testFreeFrame(1, analysed = false), 99, viewCurrent = false).outlines.size)
        // A read frame starts the count again.
        val again = two.next(testFreeFrame(1, overlays = listOf(quad(0.2, 0.4))), 99)
        assertEquals(
            1,
            again
                .next(testFreeFrame(1, analysed = false), 132)
                .next(testFreeFrame(1, analysed = false), 165)
                .outlines.size,
        )
    }

    @Test fun theFallbacksStartEmptyWhateverTheEngineExports() {
        val seen = start.next(testFreeFrame(5), 0)
        val full = testHandoff(Face.entries)
        assertNull(seen.fallback(full))
        assertEquals(ContinuousScanHandoff(emptyMap(), globalAnchored = false), seen.keptForGuided(full))
        val accepted = seen.next(testFreeFrame(6, accepted = CubeState.SOLVED), 1000)
        assertNull(accepted.fallback(full))
        assertTrue(accepted.keptForGuided(full).faces.isEmpty())
        // The mapper's scan keeps its hand-over.
        val mapper = ContinuousQuickScanFlow(snapshot = testSnapshot(full, ContinuousScanCue.AllVerified))
        assertEquals(full.toFallbackStickers(), mapper.fallback(full))
        assertEquals(full, mapper.keptForGuided(full))
    }

    @Test fun closeAsksFirstFromOneSideSeen() {
        assertFalse(start.next(testFreeFrame(0, facesRead = 0), 0).confirmClose)
        assertTrue(start.next(testFreeFrame(1), 0).confirmClose)
    }

    @Test fun everyFreeOrderCueIsAmongTheTextsTheCueLineIsMeasuredFor() {
        val all = ContinuousQuickScanFlow.allCueTexts(freeOrder = true)
        for (seen in 0..6) assertTrue(turn(seen) in all)
        for (shared in listOf(bring, Text(ContinuousQuickScanFlow.MOVE_INTO_FRAME_KEY), Text(ContinuousQuickScanFlow.MOVE_CLOSER_KEY))) {
            assertTrue(shared in all)
        }
        // Each mode's screen is measured for its own texts only: the mapper's are as they were before the story.
        val mapper = ContinuousQuickScanFlow.allCueTexts()
        assertTrue(mapper.none { it.key.startsWith("msg.quick-scan.free.") })
        assertEquals(6 + 7 + 7 + 6 + 55 + 2, mapper.size)
        assertTrue(all.none { it.key.contains("remaining") || it.key.contains("conflict") })
        for (key in listOf("show-two-sides", "all-verified", "still-unsure", "tilt-away-light")) {
            assertTrue(key, Text("msg.quick-scan.free.$key") in all)
        }
    }
}
