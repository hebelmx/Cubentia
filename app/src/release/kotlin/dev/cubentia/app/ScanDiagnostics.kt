package dev.cubentia.app

import dev.cubentia.application.usecase.Recognition
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.FaceSample
import dev.cubentia.domain.recognition.FrameStats
import dev.cubentia.domain.recognition.PhysicalObservation
import dev.cubentia.domain.recognition.ScanReview
import dev.cubentia.domain.recognition.continuous.UnreadSlot
import dev.cubentia.domain.tutor.Certainty
import dev.cubentia.domain.tutor.PlacementOutcome

/** release and benchmark builds: no scan diagnostics are computed or logged. */
@Suppress("UNUSED_PARAMETER")
object ScanDiagnostics {
    /** GH #406: release creates no continuous stage-timing accumulator. */
    const val QUICK_SCAN_TIMINGS = false

    /** GH #409: release builds no peaks-and-lattice debug overlay, whatever the runtime toggle says. */
    const val QUICK_SCAN_DEBUG_VIEW = false

    /** GH #480: release draws no detector peak points. */
    const val QUICK_SCAN_PEAK_POINTS = false

    /** GH #473: release has no exposure offset. */
    const val QUICK_SCAN_EXPOSURE_OFFSET = false

    fun onExposure(
        ev: Double,
        index: Int,
        lower: Int,
        upper: Int,
        step: Double,
    ) = Unit

    fun onExposureUnsupported() = Unit

    /** GH #477: release meters exposure on the detected cube. */
    const val QUICK_SCAN_CUBE_METERING = true

    /** GH #477: release leaves autofocus continuous (product owner, 2026-12-01). */
    const val QUICK_SCAN_METER_FOCUS = false

    fun onCubeMetering(
        id: Long,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        frameWidth: Int,
        frameHeight: Int,
        focus: Boolean,
    ) = Unit

    fun onCubeMeteringCancel(
        id: Long,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
    ) = Unit

    fun onCubeMeteringResult(
        id: Long,
        cancel: Boolean,
        success: Boolean,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
    ) = Unit

    fun onQuickScanTimingWindow(body: String) = Unit

    fun onQuickScanTimingRun(body: String?) = Unit

    fun onQuickScanFrameFailed(failedFrames: Int) = Unit

    fun onTorch(
        hasFlash: Boolean,
        torch: Boolean,
    ) = Unit

    fun onFrame(
        stats: FrameStats,
        nowMs: Long,
        latticeScale: Double,
        latticeDx: Double,
        latticeDy: Double,
        latticeScore: Double,
    ) = Unit

    /** GH #405: never invokes [unread]. */
    fun onQuickScanUnread(
        nowMs: Long,
        frameIndex: Int,
        committedCount: Int,
        scanning: Boolean,
        globalAnchored: Boolean,
        mappedFacesCount: Int,
        unread: () -> List<UnreadSlot>,
    ) = Unit

    fun onAssembly(
        round: String,
        samples: List<FaceSample>,
        saved: CalibrationCenters?,
    ) = Unit

    fun onQuickCheck(
        expected: CubeState,
        observation: PhysicalObservation,
        certainty: Certainty?,
    ) = Unit

    fun startRun(): Long? = null

    fun onQuickScanRun(
        started: Long?,
        fallbackFaces: Int,
        corrections: Int,
        outcome: String,
        earlyReview: Boolean = false,
    ) = Unit

    fun onGuidedScanRun(
        started: Long?,
        repromptFaces: Int,
        review: ScanReview?,
        initial: List<Color?>?,
        corrections: Map<Int, Color>?,
        outcome: String,
    ) = Unit

    fun onQuickCheckCaptured(
        started: Long?,
        captures: Long,
    ) = Unit

    fun discardQuickCheckCapture() = Unit

    fun onQuickCheckRun(
        expected: CubeState,
        observation: PhysicalObservation?,
        certainty: Certainty?,
        matchesExpected: Boolean?,
    ) = Unit

    fun onCaseCaptured() = Unit

    fun discardCaseCapture() = Unit

    fun onRecognizeRun(
        result: Recognition?,
        captures: Int?,
        captureOutcome: String = "-",
    ) = Unit

    fun onPlacementScanAccepted() = Unit

    fun onPlacementSuggested(outcome: PlacementOutcome) = Unit

    fun onPlacementRun(accepted: String?) = Unit
}
