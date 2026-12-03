package dev.cubentia.domain.recognition

import dev.cubentia.domain.cube.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertInstanceOf

class CaseCaptureControllerTest {
    private val labs =
        mapOf(
            Color.GREEN to Lab(55.0, -60.0, 40.0),
            Color.RED to Lab(45.0, 65.0, 45.0),
            Color.BLUE to Lab(40.0, 10.0, -50.0),
            Color.ORANGE to Lab(65.0, 45.0, 65.0),
            Color.WHITE to Lab(90.0, 0.0, 0.0),
            Color.YELLOW to Lab(85.0, -5.0, 80.0),
        )
    private val calibrated = CalibrationCenters(labs)
    private val controller = CaseCaptureController(calibrated, 2)
    private val first = corner(Color.YELLOW, Color.GREEN, Color.ORANGE)
    private val second = corner(Color.YELLOW, Color.BLUE, Color.RED)

    @Test
    fun repromptsTheCurrentHoldAndAcceptsOnlyTheOppositeCorner() {
        fun reject(
            frames: List<FrameStats>,
            hold: Int,
            prompt: String,
        ) {
            assertTrue(shutter(frames).isEmpty())
            assertEquals(hold, controller.hold)
            assertEquals("msg.recognize.$prompt", controller.prompt.key)
        }

        reject(corner(Color.WHITE, Color.GREEN, Color.RED), 1, "turn-yellow-up")
        reject(corner(Color.YELLOW, Color.WHITE, Color.ORANGE), 1, "keep-yellow-up")
        reject(corner(Color.YELLOW, Color.GREEN, Color.BLUE), 1, "hold-first")
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), shutter(first))
        assertEquals("msg.recognize.hold-second", controller.prompt.key)
        reject(first, 2, "same-corner")
        reject(corner(Color.YELLOW, Color.ORANGE, Color.BLUE), 2, "same-corner")
        reject(corner(Color.YELLOW, Color.BLUE, Color.GREEN), 2, "same-corner")
        reject(corner(Color.YELLOW, Color.BLUE, Color.YELLOW), 2, "keep-yellow-up")
        reject(corner(Color.WHITE, Color.BLUE, Color.ORANGE), 2, "turn-yellow-up")
        val done = shutter(second)
        assertEquals(CaseCaptureEffect.CornerCaptured(2), done.first())
        assertEquals(2, assertInstanceOf<CaseCaptureEffect.Done>(done.last()).views.size)
    }

    @Test
    fun waitsForChangeAfterACaptureAndAfterAReprompt() {
        assertEquals(listOf(CaseCaptureEffect.Remeter), controller.onFrame(true, first, 0))
        assertTrue(controller.onFrame(true, first, 1_000).isEmpty())
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), controller.onFrame(true, first, 2_000))
        assertTrue(controller.onFrame(true, first, 3_000).isEmpty())
        val quarterTurn = corner(Color.YELLOW, Color.ORANGE, Color.BLUE)
        controller.onFrame(true, quarterTurn, 4_000)
        assertTrue(controller.onShutter().isEmpty())
        assertTrue(controller.onFrame(true, quarterTurn, 5_000).isEmpty())
        assertEquals(listOf(CaseCaptureEffect.Remeter), controller.onFrame(true, second, 6_000))
        assertTrue(controller.onFrame(true, second, 7_000).isEmpty())
        assertInstanceOf<CaseCaptureEffect.Done>(controller.onFrame(true, second, 8_000).last())
    }

    @Test
    fun uncertainNonCentersAreUnseenAndCentersKeepTheirNearestColor() {
        val center = Lab(55.5, 54.5, 54.5) // Closer to orange than red, with a margin below 10.
        val oranged = first.last().copy(cells = List(9) { CellReading(center, true) })
        val frames = first.dropLast(1) + oranged
        val single = CaseCaptureController(calibrated, 1)
        single.onFrame(true, frames, 0)
        val captured = assertInstanceOf<CaseCaptureEffect.Done>(single.onShutter().last()).views.single()
        assertEquals(Color.ORANGE, captured.right[4])
        assertNull(captured.right[0])
        assertNull(ScanAssembler.cornerView(frames.dropLast(1), calibrated))
        assertNull(ScanAssembler.cornerView(frames.dropLast(1) + null, calibrated))
    }

    // The four tests below pin the corner hold's behaviour as it was before Story 10.32 trimmed CornerHold to Case capture.

    @Test
    fun coachesLowLightThenGlareThenBlurAndClearsOnAGoodFrame() {
        fun coached(change: (FrameStats) -> FrameStats): Coaching? {
            controller.onFrame(true, first.dropLast(1) + change(first.last()), 0)
            return controller.coaching
        }
        assertEquals(Coaching.GLARE, coached { it.copy(glareFraction = 0.3) })
        assertEquals(Coaching.BLURRED, coached { it.copy(sharpness = 5.0) })
        assertEquals(Coaching.LOW_LIGHT, coached { it.copy(meanLuma = 5.0) })
        // Precedence: low light, then glare, then blur.
        assertEquals(Coaching.LOW_LIGHT, coached { it.copy(meanLuma = 5.0, glareFraction = 0.3, sharpness = 5.0) })
        assertEquals(Coaching.GLARE, coached { it.copy(glareFraction = 0.3, sharpness = 5.0) })
        assertNull(coached { it })
    }

    @Test
    fun aBadQualityFrameNeverCapturesAndRestartsTheSteadyHold() {
        val glare = first.dropLast(1) + first.last().copy(glareFraction = 0.3)
        assertEquals(listOf(CaseCaptureEffect.Remeter), controller.onFrame(true, first, 0))
        assertTrue(controller.onFrame(true, first, 600).isEmpty())
        assertTrue(controller.onFrame(true, glare, 1_500).isEmpty())
        // The steady second starts over on the next good frame.
        assertTrue(controller.onFrame(true, first, 1_700).isEmpty())
        assertTrue(controller.onFrame(true, first, 2_699).isEmpty())
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), controller.onFrame(true, first, 2_700))
    }

    @Test
    fun coachesAPlainLightSurfaceAfterThreeSecondsUndetectedAndClearsWhenFound() {
        val none = List<FrameStats?>(3) { null }
        assertTrue(controller.onFrame(false, none, 0).isEmpty())
        assertNull(controller.coaching)
        controller.onFrame(false, none, 2_999)
        assertNull(controller.coaching)
        controller.onFrame(false, none, 3_000)
        assertEquals(Coaching.PLAIN_LIGHT_SURFACE, controller.coaching)
        assertEquals(listOf(CaseCaptureEffect.Remeter), controller.onFrame(true, first, 3_100))
        assertNull(controller.coaching)
        // A new undetected spell counts its three seconds from its own start.
        controller.onFrame(false, none, 3_200)
        controller.onFrame(false, none, 6_199)
        assertNull(controller.coaching)
        controller.onFrame(false, none, 6_200)
        assertEquals(Coaching.PLAIN_LIGHT_SURFACE, controller.coaching)
    }

    @Test
    fun aShortDetectionGapKeepsMeteringAndTheSteadyHoldAndALongerOneRestartsBoth() {
        val none = List<FrameStats?>(3) { null }
        assertEquals(listOf(CaseCaptureEffect.Remeter), controller.onFrame(true, first, 0))
        assertTrue(controller.onFrame(true, first, 600).isEmpty())
        // Undetected for 299 ms: below the lost threshold.
        assertTrue(controller.onFrame(false, none, 700).isEmpty())
        assertTrue(controller.onFrame(false, none, 999).isEmpty())
        assertTrue(controller.onFrame(true, first, 1_000).isEmpty())
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), controller.onFrame(true, first, 1_600))

        val other = CaseCaptureController(calibrated, 1)
        assertEquals(listOf(CaseCaptureEffect.Remeter), other.onFrame(true, first, 0))
        assertTrue(other.onFrame(true, first, 600).isEmpty())
        // Undetected for 300 ms: the cube is lost.
        assertTrue(other.onFrame(false, none, 700).isEmpty())
        assertTrue(other.onFrame(false, none, 1_000).isEmpty())
        assertEquals(listOf(CaseCaptureEffect.Remeter), other.onFrame(true, first, 1_100))
        assertTrue(other.onFrame(true, first, 1_699).isEmpty())
        assertTrue(other.onFrame(true, first, 1_700).isEmpty())
        assertTrue(other.onFrame(true, first, 2_699).isEmpty())
        assertInstanceOf<CaseCaptureEffect.Done>(other.onFrame(true, first, 2_700).last())
    }

    /** GH #505 (PO decision 2026-12-03). */
    @Test
    fun aShutterTapOnAnIncompleteViewCoachesAPlainSurfaceAtOnceUntilACompleteOneIsSeen() {
        val none = List<FrameStats?>(3) { null }
        val incomplete: List<FrameStats?> = first.dropLast(1) + null
        // Before any frame there is no view at all.
        assertTrue(controller.onShutter().isEmpty())
        assertEquals(Coaching.PLAIN_LIGHT_SURFACE, controller.coaching)
        assertEquals(1, controller.hold)
        assertEquals("msg.recognize.hold-first", controller.prompt.key)
        controller.onFrame(false, none, 0)
        controller.onFrame(true, incomplete, 100)
        assertEquals(Coaching.PLAIN_LIGHT_SURFACE, controller.coaching)
        controller.onFrame(true, first, 200)
        assertNull(controller.coaching)

        // A tap on a view the camera found but cannot read in full; nothing is captured.
        controller.onFrame(true, incomplete, 300)
        assertNull(controller.coaching)
        assertTrue(controller.onShutter().isEmpty())
        assertEquals(Coaching.PLAIN_LIGHT_SURFACE, controller.coaching)
        assertEquals(1, controller.hold)
        controller.onFrame(true, first, 400)
        assertNull(controller.coaching)
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), controller.onShutter())
        assertNull(controller.coaching)
    }

    /** GH #505 (PO decision 2026-12-03): after a rejected tap a quality problem in view comes before the surface line. */
    @Test
    fun aRejectedShutterTapShowsTheQualityLineBeforeThePlainSurfaceOne() {
        val incomplete: List<FrameStats?> = first.dropLast(1) + null

        fun bad(change: (FrameStats) -> FrameStats): List<FrameStats?> = listOf(change(first.first()), first[1], null)
        listOf(
            Coaching.GLARE to bad { it.copy(glareFraction = 0.3) },
            Coaching.BLURRED to bad { it.copy(sharpness = 5.0) },
            Coaching.LOW_LIGHT to bad { it.copy(meanLuma = 5.0) },
        ).forEach { (line, frames) ->
            val tapped = CaseCaptureController(calibrated, 2)
            tapped.onFrame(true, frames, 0)
            assertTrue(tapped.onShutter().isEmpty())
            assertEquals(line, tapped.coaching)
            assertEquals(1, tapped.hold)
            // The problem gone but the view still incomplete: the surface line, until a complete view.
            tapped.onFrame(true, incomplete, 100)
            assertEquals(Coaching.PLAIN_LIGHT_SURFACE, tapped.coaching)
            tapped.onFrame(true, frames, 200)
            assertEquals(line, tapped.coaching)
            tapped.onFrame(true, first, 300)
            assertNull(tapped.coaching)
        }
    }

    /** GH #505: the view in front of the camera counts, also while the next corner has not yet been seen to change. */
    @Test
    fun aRejectedShutterTapRightAfterACaptureStillSeesTheQualityProblemInView() {
        controller.onFrame(true, first, 0)
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), controller.onShutter())
        controller.onFrame(true, listOf(first.first().copy(glareFraction = 0.3), first[1], null), 100)
        assertTrue(controller.onShutter().isEmpty())
        assertEquals(Coaching.GLARE, controller.coaching)
    }

    /** GH #505: the hold's line, left from the undetected spell, never hides the quality of the frame in view. */
    @Test
    fun aRejectedShutterTapReadsTheLatestFrameNotALineLeftFromAnUndetectedSpell() {
        controller.onFrame(true, first, 0)
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), controller.onShutter())
        val none = List<FrameStats?>(3) { null }
        controller.onFrame(false, none, 100)
        controller.onFrame(false, none, 3_100)
        assertEquals(Coaching.PLAIN_LIGHT_SURFACE, controller.coaching)
        // Detected again, incomplete, glared and close to the captured corner: the hold leaves its line as it was.
        controller.onFrame(true, listOf(first.first().copy(glareFraction = 0.3), first[1], null), 3_200)
        assertTrue(controller.onShutter().isEmpty())
        assertEquals(Coaching.GLARE, controller.coaching)
    }

    /** GH #505: a quality line does not outlive the problem while a rejected tap stands. */
    @Test
    fun aRejectedShutterTapDropsAQualityLineOnceTheLatestFrameHasNoProblem() {
        controller.onFrame(true, first, 0)
        assertEquals(listOf(CaseCaptureEffect.CornerCaptured(1)), controller.onShutter())
        controller.onFrame(false, listOf(first.first().copy(glareFraction = 0.3), null, null), 100)
        assertEquals(Coaching.GLARE, controller.coaching)
        controller.onFrame(true, listOf(first.first(), first[1], null), 200)
        assertTrue(controller.onShutter().isEmpty())
        assertEquals(Coaching.PLAIN_LIGHT_SURFACE, controller.coaching)
    }

    /** GH #505: only a tap coaches at once; an automatic capture of a view it cannot read says nothing. */
    @Test
    fun anAutomaticCaptureOfAnUnreadableViewDoesNotCoachAPlainSurface() {
        // Steady and of acceptable quality, so the hold decides to capture, but one cell's value is no color.
        val side = first.last()
        val unreadable = first.dropLast(1) + side.copy(cells = listOf(CellReading(Lab(200.0, 0.0, 0.0), true)) + side.cells.drop(1))
        assertNull(ScanAssembler.cornerView(unreadable, calibrated))
        assertEquals(listOf(CaseCaptureEffect.Remeter), controller.onFrame(true, unreadable, 0))
        listOf(600L, 1_600L, 2_600L).forEach {
            assertTrue(controller.onFrame(true, unreadable, it).isEmpty())
            assertNull(controller.coaching)
        }
        assertEquals(1, controller.hold)
    }

    private fun shutter(frames: List<FrameStats>): List<CaseCaptureEffect> {
        controller.onFrame(true, frames, 0)
        return controller.onShutter()
    }

    private fun corner(vararg colors: Color): List<FrameStats> =
        colors.map { color ->
            FrameStats(List(9) { CellReading(labs.getValue(color), true) }, 120.0, 0.0, 100.0, 12)
        }
}
