package dev.cubentia.app.camera

import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import dev.cubentia.domain.recognition.freeface.FreeFaceProgress
import dev.cubentia.domain.recognition.freeface.FreeFaceStep

/**
 * Live tracked face quad projected to normalized `PreviewView` coordinates: `[0..1]` on the visible preview; GH #415: a
 * quad read outside the viewport crop has corners outside that range.
 */
internal data class ContinuousOverlayQuad(
    val face: Face?,
    val localFace: Face,
    val viewCorners: List<Point2D>,
)

/**
 * Story 10.40: what the free-order reader (`FreeFaceScan`) made of the scan up to one frame. A frame that carries it
 * comes from that reader, and the screen shows side tiles for it instead of the mapper's net.
 */
internal data class FreeOrderFrame(
    /** The sides seen and the reader's cue after its last decode. */
    val progress: FreeFaceProgress,
    /** The cube the reader accepted; null until it accepts one. From then on no frame is fed to the reader. */
    val accepted: CubeState? = null,
    /** How many faces were read in this frame; 0 for a frame that was not read. */
    val facesRead: Int = 0,
    /** The share of the last second's face reads that had glare, 0 to 1; 0 with no read. */
    val glareShare: Double = 0.0,
)

internal data class ContinuousFrame(
    /** The mapper's state; with the free-order reader ([free]) an empty scanning one, which nothing reads. */
    val snapshot: ContinuousScanSnapshot,
    val viewOverlays: List<ContinuousOverlayQuad>,
    /** GH #409 / GH #498: what the build's [ContinuousFrameProbe] made of this frame; null without one (release). */
    val layer: ContinuousFrameLayer? = null,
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
    /** Story 10.40: the free-order reader's state; null when the continuous mapper reads the scan. */
    val free: FreeOrderFrame? = null,
)

/** Session-scoped mapper. Frame processing, reset and export belong to the scan's single analyzer executor. */
internal interface ContinuousScanEngine {
    /** The detector cannot run ([StickerCenterDetector.unavailable]), readable on any thread without starting analysis. */
    val detectorUnavailable: Boolean

    /**
     * Story 10.40: true when the free-order reader reads the scan; every frame then carries [ContinuousFrame.free], and
     * the saved calibration is not read.
     */
    val freeOrder: Boolean get() = false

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

    /**
     * A read frame: its neutral [observations], the mapper's [snapshot], the [detection]; [modelInputFilled] when the buffer
     * holds its input, and then [preview] is the part of that input the camera preview showed (GH #498; null when unknown).
     */
    fun onFrame(
        frameIndex: Int,
        observations: List<QuadObservation>,
        snapshot: ContinuousScanSnapshot,
        detection: StickerCenterDetection,
        modelInputFilled: Boolean,
        frameIntervalMs: Long? = null,
        preview: SessionInputRegion? = null,
    )

    /**
     * Story 10.40: a read frame of the free-order reader, which has no mapper snapshot; the other arguments are those of
     * [onFrame]. [step] is the decode this frame triggered (null on most frames: the reader decodes at most once a
     * second, and never after it accepted a cube) and [sidesSeen] the number of sides the reader has seen so far. A tap
     * that does not record does nothing.
     */
    fun onFreeOrderFrame(
        frameIndex: Int,
        observations: List<QuadObservation>,
        detection: StickerCenterDetection,
        modelInputFilled: Boolean,
        frameIntervalMs: Long? = null,
        preview: SessionInputRegion? = null,
        step: FreeFaceStep? = null,
        sidesSeen: Int = 0,
    ) = Unit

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
