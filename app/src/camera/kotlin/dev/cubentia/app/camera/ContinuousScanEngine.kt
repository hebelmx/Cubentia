package dev.cubentia.app.camera

import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.QuadObservation

/**
 * Live tracked face quad projected to normalized `PreviewView` coordinates: `[0..1]` on the visible preview; GH #415: a
 * quad read outside the viewport crop has corners outside that range.
 */
internal data class ContinuousOverlayQuad(
    val face: Face?,
    val localFace: Face,
    val viewCorners: List<Point2D>,
)

internal data class ContinuousFrame(
    val snapshot: ContinuousScanSnapshot,
    val viewOverlays: List<ContinuousOverlayQuad>,
    /**
     * GH #409: the debug overlay of this frame: the full view while [QuickScanDebugView.enabled], else the peak points
     * alone where the build's compile switch is on (GH #480); null in release.
     */
    val debug: ContinuousDebugOverlay? = null,
    /**
     * GH #415: false for a frame the pipeline did not read (detector skipped or unavailable, sampler failure); such a
     * frame neither advances nor resets the framing cue's count.
     */
    val analysed: Boolean = true,
    /**
     * GH #407: largest per-face median neighbouring-sticker spacing scaled to the full frame's 256-pixel model input,
     * or null when no face was fitted on this frame.
     */
    val cubeSpacingPx: Double? = null,
    /**
     * GH #477: this frame's fitted faces as one box in analysis-buffer pixels, for metering the camera on the cube; null
     * when no face was fitted, or the box lies outside the frame.
     */
    val cubeRegion: CubeRegion? = null,
)

/** GH #409: one detector peak in normalized `[0..1]` `PreviewView` coordinates, with its detector [score]. */
internal data class DebugPeak(
    val viewX: Double,
    val viewY: Double,
    val score: Float,
)

/**
 * GH #409: one fitted face's nine projected lattice cells (row-major) in `PreviewView` fractions; [inliers]`[i]` is true
 * when an inlier peak of the fit lies nearest cell i, false for a projected cell no peak matched.
 */
internal data class DebugLattice(
    val centers: List<Point2D>,
    val inliers: List<Boolean>,
)

/**
 * GH #409 (debug only): what one frame's detector and lattice fitter saw: every peak, each fitted face's lattice, and a
 * [counts] line of numbers and fixed words (`peaks= fitted= sampled= kept= tracked=`, plus stage timings when timed).
 * GH #480: with the peak points alone, [peaks] holds only those inside a drawn face outline, [lattices] is empty and
 * [counts] and [thumbnail] are null.
 */
internal data class ContinuousDebugOverlay(
    val peaks: List<DebugPeak>,
    val lattices: List<DebugLattice>,
    val counts: String?,
    /** GH #414: the exact model input of this frame; null when the detector exposes none. */
    val thumbnail: ModelInputThumbnail? = null,
) {
    companion object {
        /** A frame the pipeline did not read (detector skipped or unavailable, bad crop, sampler failure). */
        val SKIPPED = ContinuousDebugOverlay(emptyList(), emptyList(), "skipped")
    }
}

/**
 * GH #414 (debug only): the exact [size]x[size] model input of one frame, letterbox bars included. [pixels]`[i]` is
 * `0xFF000000 | r << 16 | g << 8 | b` of model-input bytes `3i..3i+2`; [peaks] are the frame's detector peaks in
 * model-input pixels; [info] is numbers and fixed words only (`input=WxH crop=WxH spacing=S`, AD-13). Drawn on screen
 * only, never stored, logged or exported. A plain class: it holds an array.
 */
internal class ModelInputThumbnail(
    val size: Int,
    val pixels: IntArray,
    val peaks: List<Point2D>,
    val info: String,
)

/** Session-scoped mapper. Frame processing, reset and export belong to the scan's single analyzer executor. */
internal interface ContinuousScanEngine {
    /** The detector cannot run ([StickerCenterDetector.unavailable]), readable on any thread without starting analysis. */
    val detectorUnavailable: Boolean

    /**
     * Story 10.37 E9: [savedCalibration] is the Learner's persisted calibration as of this frame (null: none) and [torchLit]
     * the torch state the camera last reported applied when the frame is processed; both reach the mapper with the frame.
     * GH #412: [sensorTimestampNs] is the monotonic CameraX `ImageInfo.timestamp` in nanoseconds (`<= 0L` if unavailable).
     */
    fun processFrame(
        frame: YuvFrame,
        rotationDegrees: Int,
        viewWidth: Int,
        viewHeight: Int,
        savedCalibration: CalibrationCenters? = null,
        torchLit: Boolean = false,
        sensorTimestampNs: Long = -1L,
    ): ContinuousFrame

    /**
     * GH #477: while [held], the following frames' observations track the cube but do not count for colour, because the
     * camera is still metering on it. Set on the analyzer thread before [processFrame].
     */
    fun holdColor(held: Boolean) = Unit

    /** A new scan with an empty map; it ends any recording ([record]). */
    fun reset()

    fun export(): ContinuousScanExport

    /**
     * GH #406 (debug diagnostics): the body of the `quickScan timing run` line (per-stage timings over the engine's
     * life), or null when there are none (release, or no frame analysed).
     */
    fun timingRunLine(): String? = null

    /** GH #406 (debug diagnostics): the analyzer starts a frame, before it converts the image; release does nothing. */
    fun analyzerStart() = Unit

    /** GH #406 (debug diagnostics): the analyzer ends the frame, after [frameDone] and delivery; release does nothing. */
    fun analyzerEnd() = Unit

    /**
     * GH #438: a frame the analyzer could not convert or process (e.g. a recycled/malformed `ImageProxy` or unexpected
     * pipeline exception). Counted with the detector's failed frames; never throws.
     */
    fun countFailedFrame() = Unit

    /**
     * GH #404: ends this engine's use of the detector; the last open engine's close frees the model session. Analyzer
     * thread, after its last frame; a second close does nothing.
     */
    fun close() = Unit

    /**
     * Story 10.34: a new scan (as [reset]: empty map, frame index 0) whose every frame [tap] sees; null records nothing.
     * Only the debug Quick Scan session recording passes a tap.
     */
    fun record(tap: ContinuousFrameTap?) = reset()

    /**
     * Story 10.34: ends the frame [processFrame] just returned, with its sensor timestamp, the analyzer time
     * [processFrame] took and its geometry, all primitives (no allocation). Forwarded to the active [record] tap only;
     * without one it does nothing.
     */
    fun frameDone(
        sensorTimestampNs: Long,
        analyzerNs: Long,
        rotation: Int,
        imageWidth: Int,
        imageHeight: Int,
        cropLeft: Int,
        cropTop: Int,
        cropRight: Int,
        cropBottom: Int,
    ) = Unit
}

/**
 * Neutral per-frame tap of the continuous pipeline (Story 10.34, AD-9 Frames), called on the analyzer thread. For a read
 * frame the pipeline asks [modelInputBuffer] after the mapper, fills the buffer it gets with the detector's model input,
 * then calls [onFrame]; a frame it does not read (an invalid crop, the detector unavailable, a frame the detector could
 * not read (GH #403), or a frame it cannot sample (GH #397)) leaves the mapper untouched and calls [onSkippedFrame]
 * instead. [frameDone] then ends the frame. Shipped code only invokes it; the only implementations are the debug Quick
 * Scan session recording's, reached through an optional binding. The Solve-tab scan passes none.
 */
internal interface ContinuousFrameTap {
    /**
     * A preallocated buffer (`INPUT_SIZE² × 3` bytes) the pipeline fills with frame [frameIndex]'s model input, or null when
     * the tap does not want it; it belongs to the tap and stays valid until the tap reuses it.
     */
    fun modelInputBuffer(frameIndex: Int): ByteArray?

    /** A read frame: its neutral [observations], the mapper's [snapshot], the [detection]; [modelInputFilled] when the buffer holds its input. */
    fun onFrame(
        frameIndex: Int,
        observations: List<QuadObservation>,
        snapshot: ContinuousScanSnapshot,
        detection: StickerCenterDetection,
        modelInputFilled: Boolean,
        frameIntervalMs: Long? = null,
    )

    /** A frame the pipeline did not read: no observation, and the mapper was not called. */
    fun onSkippedFrame(frameIndex: Int)

    /** See [ContinuousScanEngine.frameDone]. */
    fun frameDone(
        sensorTimestampNs: Long,
        analyzerNs: Long,
        rotation: Int,
        imageWidth: Int,
        imageHeight: Int,
        cropLeft: Int,
        cropTop: Int,
        cropRight: Int,
        cropBottom: Int,
    )
}

/** The detector a continuous engine runs (Story 10.34): model file and SHA-256, input side, delegate and threads. */
internal data class ContinuousModelIdentity(
    val file: String,
    val sha256: String,
    val inputSize: Int,
    val delegate: String,
    val threads: Int,
)

internal fun interface ContinuousScanEngineFactory {
    /** A new scan session (Story 10.34: a recording one through [ContinuousScanEngine.record]). */
    fun create(): ContinuousScanEngine

    /** The detector the engines run, when known (Story 10.34, for the session manifest). */
    val modelIdentity: ContinuousModelIdentity? get() = null
}
