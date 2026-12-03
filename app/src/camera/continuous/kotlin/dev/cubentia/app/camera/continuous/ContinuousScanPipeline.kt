package dev.cubentia.app.camera.continuous

import dev.cubentia.app.ScanDiagnostics
import dev.cubentia.app.camera.ContinuousDebugOverlay
import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.ContinuousOverlayQuad
import dev.cubentia.app.camera.CubeRegion
import dev.cubentia.app.camera.DebugLattice
import dev.cubentia.app.camera.DebugPeak
import dev.cubentia.app.camera.ModelInputThumbnail
import dev.cubentia.app.camera.QuickScanDebugView
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.continuous.ContinuousFaceletMapper
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.FaceLatticeFitter
import dev.cubentia.domain.recognition.continuous.FittedFace
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.ScoredPeak
import dev.cubentia.domain.recognition.continuous.UnreadSlot
import java.util.Locale
import kotlin.math.hypot

/** Per-frame result of the continuous Quick Scan pipeline (detector -> lattice -> sampler -> mapper). */
internal data class ContinuousPipelineFrame(
    val snapshot: ContinuousScanSnapshot,
    val detection: StickerCenterDetection,
    val fittedFaces: List<FittedFace>,
    val viewOverlays: List<ContinuousOverlayQuad>,
    /** GH #409: the debug overlay; null unless the pipeline's debug view is on. */
    val debug: ContinuousDebugOverlay? = null,
    /** GH #415: a frame the pipeline did not read ([ContinuousScanPipeline] skipped it); it neither advances nor resets the framing cue. */
    val skipped: Boolean = false,
    /** GH #407: largest per-face median sticker spacing scaled to the full frame's 256-pixel input; null when no face was fitted. */
    val cubeSpacingPx: Double? = null,
    /** GH #477: the bounding box of this frame's fitted faces in analysis-buffer pixels, clamped; null with none. */
    val cubeRegion: CubeRegion? = null,
)

/**
 * Connects [StickerCenterDetector] → [FaceLatticeFitter.fit] → [ContinuousFaceSampler.sample] →
 * [ContinuousFaceletMapper.processFrame] and maps tracked quads to `PreviewView` fractions via
 * [dev.cubentia.app.camera.ViewfinderGrid.frameToViewFraction] (Story 10.31, AC4).
 *
 * Single-threaded on `analyzerExecutor`; holds no frames between calls (AD-13).
 */
internal class ContinuousScanPipeline(
    private val detector: StickerCenterDetector,
    private val sampler: ContinuousFaceSampler = ContinuousFaceSampler(),
    /** Internal for tests (Story 10.37 E9): the pipeline's mapper. */
    internal val mapper: ContinuousFaceletMapper = ContinuousFaceletMapper(),
    /** GH #406: per-stage timings (debug only); with null no clock is read. */
    private val timings: ContinuousStageTimings? = ContinuousStageTimings.forBuild(),
    /** GH #409: whether to build the debug overlay of each frame; false in release by the const gate. */
    private val debugView: () -> Boolean = QuickScanDebugView::enabled,
    /** GH #480: whether to attach the peak points alone while the debug view is off; false in release by the const gate. */
    private val peakPoints: () -> Boolean = { ScanDiagnostics.QUICK_SCAN_PEAK_POINTS },
    /** GH #407: fall back to a full upright frame read every this many analysed frames (`<= 1` always reads full frame). */
    private val fullFrameInterval: Int = FULL_FRAME_INTERVAL,
) {
    /** Story 10.34: the debug Quick Scan session recording's neutral frame tap; null unless a session records. */
    var tap: ContinuousFrameTap? = null

    /**
     * GH #477: while true, every observation is made tracking-only (it follows the cube but adds no colour), because the
     * camera is still metering on the cube. Set by the engine before each frame, on the analyzer thread.
     */
    var colorHeld = false

    /** GH #390: the detector's own state, readable from any thread with or without a frame. */
    val detectorUnavailable get() = detector.unavailable

    private var lastSnapshot: ContinuousScanSnapshot? = null

    // GH #412: monotonic sensor timestamp (ns) of the previous analysed frame; -1 when none yet or after reset().
    // Untouched on skipped frames so the next analysed frame sees the true elapsed interval.
    private var lastAnalysedTimestampNs = -1L

    // GH #407: tracked-cube ROI state across analysed frames (cleared in reset(), untouched by skipped frames).
    private var croppedSinceFullFrame = 0
    private var lastFullFrameFittedCount = 0
    private var forceFullFrameNext = false
    private var lastRotation = Int.MIN_VALUE
    private var lastCropLeft = Int.MIN_VALUE
    private var lastCropTop = Int.MIN_VALUE
    private var lastFullUprightW = 0
    private var lastFullUprightH = 0

    // GH #414: the debug view's own copy of the model input, allocated on its first use (never with the view off).
    private var debugInput: ByteArray? = null

    // GH #406: the clock at [analyzerStart], -1 when no analyzer interval is open.
    private var analyzerStartNs = -1L

    // GH #406: this frame's stage durations in ns (-1: the stage did not run), primitives so timing never allocates.
    private val clock: NanoClock? = timings?.clock
    private var detectorNs = -1L
    private var inferenceNs = -1L
    private var fitNs = -1L
    private var sampleNs = -1L
    private var mapNs = -1L
    private var fittedCount = 0
    private var observationCount = 0

    /** Reads [clock] only when timings are on; never boxes. */
    private fun now(): Long {
        val c = clock
        return if (c == null) 0L else c.nanoTime()
    }

    /**
     * Story 10.37 E9: [savedCalibration] and [torchLit] go to the mapper with the frame ([ContinuousFaceletMapper.processFrame]).
     * GH #412: [sensorTimestampNs] is the monotonic CameraX sensor timestamp in nanoseconds (`<= 0L` if unavailable);
     * consecutive analysed timestamps supply `frameIntervalMs` to the mapper while skipped frames leave it untouched.
     */
    fun processFrame(
        frameIndex: Int,
        frame: YuvFrame,
        rotationDegrees: Int,
        viewWidth: Int = 0,
        viewHeight: Int = 0,
        savedCalibration: CalibrationCenters? = null,
        torchLit: Boolean = false,
        sensorTimestampNs: Long = -1L,
    ): ContinuousPipelineFrame {
        if (timings != null) resetStageTimings()
        return analyse(frameIndex, frame, rotationDegrees, viewWidth, viewHeight, savedCalibration, torchLit, sensorTimestampNs)
    }

    /**
     * GH #406: opens the frame's analyzer interval, before the analyzer converts the image; [analyzerEnd] closes it after
     * the frame is delivered, so the analyzer stage covers conversion, [processFrame], `frameDone` and delivery.
     * Without timings neither reads the clock.
     */
    fun analyzerStart() {
        val t = timings ?: return
        resetStageTimings()
        analyzerStartNs = t.clock.nanoTime()
    }

    /** GH #406: closes the interval [analyzerStart] opened and records the frame's stages; without one it does nothing. */
    fun analyzerEnd() {
        val t = timings ?: return
        val start = analyzerStartNs
        if (start < 0L) return
        analyzerStartNs = -1L
        t.record(start, t.clock.nanoTime(), detectorNs, inferenceNs, fitNs, sampleNs, mapNs, fittedCount, observationCount)
    }

    /** GH #438: counts a frame that failed conversion or processing before or outside [StickerCenterDetector.detect]. */
    fun countFailedFrame() = detector.countFailedFrame()

    /** GH #404: this pipeline's engine starts using the detector. */
    fun retainDetector() = detector.retain()

    /** GH #404: this pipeline's engine is done with the detector. */
    fun releaseDetector() = detector.release()

    private fun resetStageTimings() {
        detectorNs = -1L
        inferenceNs = -1L
        fitNs = -1L
        sampleNs = -1L
        mapNs = -1L
        fittedCount = 0
        observationCount = 0
    }

    /** GH #406 (debug diagnostics): the body of the `quickScan timing run` line for this pipeline's life; null without timings or frames. */
    fun timingRunLine(): String? = timings?.runLine()

    private fun analyse(
        frameIndex: Int,
        frame: YuvFrame,
        rotationDegrees: Int,
        viewWidth: Int,
        viewHeight: Int,
        savedCalibration: CalibrationCenters?,
        torchLit: Boolean,
        sensorTimestampNs: Long,
    ): ContinuousPipelineFrame {
        if (detectorUnavailable || frame.left < 0 || frame.top < 0 || frame.width <= 0 || frame.height <= 0) {
            return skippedFrame(frameIndex)
        }
        val (fullUprightW, fullUprightH) =
            StickerCenterModelTransform.uprightDimensions(frame.width, frame.height, rotationDegrees)
        val geometryChanged =
            rotationDegrees != lastRotation ||
                frame.left != lastCropLeft ||
                frame.top != lastCropTop ||
                fullUprightW != lastFullUprightW ||
                fullUprightH != lastFullUprightH
        val periodicFull = fullFrameInterval <= 1 || croppedSinceFullFrame >= fullFrameInterval - 1
        val trackedQuads = lastSnapshot?.trackedQuads.orEmpty()
        val roi =
            if (geometryChanged || periodicFull || forceFullFrameNext || trackedQuads.isEmpty()) {
                null
            } else {
                StickerCenterModelTransform.computeRoi(trackedQuads.map { it.quad }, fullUprightW, fullUprightH)
            }
        val subFrame = roi?.let { StickerCenterModelTransform.roiSubFrame(frame, rotationDegrees, it) }
        val detectorFrame = subFrame ?: frame
        val activeRoi = if (subFrame != null) roi else null

        val detectStart = now()
        val rawDetection = detector.detect(detectorFrame, rotationDegrees, viewWidth, viewHeight)
        val detectEnd = now()
        // GH #390: the frame that latched the detector is not an empty view of the cube; the map stays as it was.
        if (detectorUnavailable) return skippedFrame(frameIndex)
        // GH #403: a frame the detector could not read is not "cube lost"; it already counted it, so no second count here.
        if (rawDetection.skipped) return skippedFrame(frameIndex)
        val detection =
            if (activeRoi != null) {
                StickerCenterModelTransform.mapRoiDetection(rawDetection, activeRoi)
            } else {
                rawDetection
            }
        detectorNs = detectEnd - detectStart
        inferenceNs = (detection.inferenceMs * NANOS_PER_MS).toLong()
        val fitStart = now()
        val scoredPeaks = detection.peaks.map { ScoredPeak(it.toPoint2D(), it.score.toDouble()) }
        val priorQuads = if (geometryChanged) emptyList() else trackedQuads.map { it.quad }
        val fittedFaces = FaceLatticeFitter.fitScored(scoredPeaks, priorQuads = priorQuads)
        val sampleStart = now()
        val observations =
            if (fittedFaces.isEmpty()) {
                emptyList()
            } else {
                // GH #397: a plane short in rows the detector never read is a bad frame, not the end of the scan.
                try {
                    fittedFaces.mapNotNull { face ->
                        sampler.sample(frame, rotationDegrees, if (colorHeld) face.copy(trackingOnly = true) else face)
                    }
                } catch (_: Exception) {
                    detector.countFailedFrame()
                    return skippedFrame(frameIndex)
                }
            }
        val previousTimestampNs = lastAnalysedTimestampNs
        // After an unreadable timestamp, re-anchor on the next frame instead of charging two analysed frames to one.
        lastAnalysedTimestampNs = if (sensorTimestampNs > maxOf(0L, previousTimestampNs)) sensorTimestampNs else -1L
        // Frame-interval scaling (I412) caused regressions on Galaxy; fall back to frame-count rules until validated.
        val frameIntervalMs: Long? = null
        val mapStart = now()
        val snapshot = mapper.processFrame(frameIndex, observations, savedCalibration, torchLit, frameIntervalMs)
        val mapEnd = now()
        fitNs = sampleStart - fitStart
        sampleNs = mapStart - sampleStart
        mapNs = mapEnd - mapStart
        fittedCount = fittedFaces.size
        observationCount = observations.size
        lastSnapshot = snapshot
        lastRotation = rotationDegrees
        lastCropLeft = frame.left
        lastCropTop = frame.top
        lastFullUprightW = fullUprightW
        lastFullUprightH = fullUprightH
        if (activeRoi == null) {
            croppedSinceFullFrame = 0
            lastFullFrameFittedCount = fittedFaces.size
            forceFullFrameNext = false
        } else {
            croppedSinceFullFrame++
            forceFullFrameNext = fittedFaces.size < lastFullFrameFittedCount
        }
        val cubeSpacingPx = StickerCenterModelTransform.maxFaceMedianSpacingPx(fittedFaces, fullUprightW, fullUprightH)
        tap?.let { t ->
            // One copy, straight into the tap's preallocated buffer; no allocation on the analyzer thread.
            val buffer = t.modelInputBuffer(frameIndex)
            val filled = buffer != null && copyModelInput(buffer)
            t.onFrame(frameIndex, observations, snapshot, detection, filled, frameIntervalMs)
        }
        val overlays =
            snapshot.trackedQuads.map { tracked ->
                ContinuousOverlayQuad(
                    face = tracked.face,
                    localFace = tracked.localFace,
                    viewCorners =
                        tracked.quad.corners.map { corner ->
                            val (vx, vy) =
                                StickerCenterModelTransform.uprightToViewFraction(
                                    ux = corner.x,
                                    uy = corner.y,
                                    viewWidth = viewWidth,
                                    viewHeight = viewHeight,
                                    cropLeft = frame.left,
                                    cropTop = frame.top,
                                    cropRight = frame.right,
                                    cropBottom = frame.bottom,
                                    rotationDegrees = rotationDegrees,
                                    viewLeft = frame.viewLeft,
                                    viewTop = frame.viewTop,
                                    viewRight = frame.viewRight,
                                    viewBottom = frame.viewBottom,
                                )
                            Point2D(vx, vy)
                        },
                )
            }
        val debug =
            if (debugView()) {
                debugOverlay(
                    frame = frame,
                    detectorFrame = detectorFrame,
                    rotationDegrees = rotationDegrees,
                    viewWidth = viewWidth,
                    viewHeight = viewHeight,
                    detection = detection,
                    fittedFaces = fittedFaces,
                    sampled = observations.size,
                    snapshot = snapshot,
                )
            } else if (peakPoints()) {
                ContinuousDebugOverlay(peaksOnCube(detection, overlays), emptyList(), counts = null)
            } else {
                null
            }
        val result =
            ContinuousPipelineFrame(
                snapshot = snapshot,
                detection = detection,
                fittedFaces = fittedFaces,
                viewOverlays = overlays,
                debug = debug,
                cubeSpacingPx = cubeSpacingPx,
                cubeRegion = cubeRegion(fittedFaces, frame, rotationDegrees),
            )
        // GH #390: only a frame read to the end breaks a run of failed frames; a failed sample or a throw above does not.
        detector.countGoodFrame()
        return result
    }

    /**
     * GH #477: the box around [fittedFaces]' corners in [frame]'s buffer pixels. From this frame's fits, not the mapper's
     * tracked quads: held (tracking-only) observations cannot start a face, so no quad would be tracked during a hold.
     */
    private fun cubeRegion(
        fittedFaces: List<FittedFace>,
        frame: YuvFrame,
        rotationDegrees: Int,
    ): CubeRegion? =
        CubeRegion.of(
            fittedFaces.flatMap { face ->
                face.quad.corners.map { c ->
                    StickerCenterModelTransform.uprightToFrame(
                        ux = c.x,
                        uy = c.y,
                        cropLeft = frame.left,
                        cropTop = frame.top,
                        cropRight = frame.right,
                        cropBottom = frame.bottom,
                        rotationDegrees = rotationDegrees,
                    )
                }
            },
            frame.left,
            frame.top,
            frame.right,
            frame.bottom,
        )

    private fun debugPeaks(detection: StickerCenterDetection) = detection.peaks.map { DebugPeak(it.viewX, it.viewY, it.score) }

    /** GH #480: the peaks inside a drawn face outline; the stray peaks around the cube are not shown, nor any with no outline. */
    private fun peaksOnCube(
        detection: StickerCenterDetection,
        outlines: List<ContinuousOverlayQuad>,
    ) = debugPeaks(detection).filter { peak -> outlines.any { insidePolygon(peak.viewX, peak.viewY, it.viewCorners) } }

    /** Even-odd ray cast: whether ([x], [y]) lies inside the polygon [corners], given in order around it. */
    private fun insidePolygon(
        x: Double,
        y: Double,
        corners: List<Point2D>,
    ): Boolean {
        var inside = false
        var previous = corners.lastOrNull() ?: return false
        for (corner in corners) {
            if ((corner.y > y) != (previous.y > y) &&
                x < (previous.x - corner.x) * (y - corner.y) / (previous.y - corner.y) + corner.x
            ) {
                inside = !inside
            }
            previous = corner
        }
        return inside
    }

    /**
     * GH #409: every peak with its score, each fitted face's nine cells mapped upright → view as the outlines are, and the
     * counts line. A cell is an inlier when an inlier peak of the fit lies nearest it ([FittedFace] keeps no cell index).
     */
    private fun debugOverlay(
        frame: YuvFrame,
        detectorFrame: YuvFrame,
        rotationDegrees: Int,
        viewWidth: Int,
        viewHeight: Int,
        detection: StickerCenterDetection,
        fittedFaces: List<FittedFace>,
        sampled: Int,
        snapshot: ContinuousScanSnapshot,
    ): ContinuousDebugOverlay {
        val peaks = debugPeaks(detection)
        val lattices =
            fittedFaces.map { face ->
                val inliers = BooleanArray(face.gridCenters.size)
                for (index in face.inlierIndices) {
                    val peak = detection.peaks.getOrNull(index) ?: continue
                    val nearest =
                        face.gridCenters.indices.minByOrNull { i ->
                            val dx = face.gridCenters[i].x - peak.x
                            val dy = face.gridCenters[i].y - peak.y
                            dx * dx + dy * dy
                        } ?: continue
                    inliers[nearest] = true
                }
                DebugLattice(
                    centers =
                        face.gridCenters.map { c ->
                            val (vx, vy) =
                                StickerCenterModelTransform.uprightToViewFraction(
                                    ux = c.x,
                                    uy = c.y,
                                    viewWidth = viewWidth,
                                    viewHeight = viewHeight,
                                    cropLeft = frame.left,
                                    cropTop = frame.top,
                                    cropRight = frame.right,
                                    cropBottom = frame.bottom,
                                    rotationDegrees = rotationDegrees,
                                    viewLeft = frame.viewLeft,
                                    viewTop = frame.viewTop,
                                    viewRight = frame.viewRight,
                                    viewBottom = frame.viewBottom,
                                )
                            Point2D(vx, vy)
                        },
                    inliers = inliers.toList(),
                )
            }
        val counts =
            buildList {
                add("peaks=${detection.peaks.size}")
                add("fitted=${fittedFaces.size}")
                add("sampled=$sampled")
                add("kept=${mapper.lastPlausibleQuadCount}")
                add("tracked=${snapshot.trackedQuads.size}")
                if (timings != null) {
                    add("detectMs=${ms(detectorNs)}")
                    add("fitMs=${ms(fitNs)}")
                    add("sampleMs=${ms(sampleNs)}")
                    add("mapMs=${ms(mapNs)}")
                }
            }.joinToString(" ")
        return ContinuousDebugOverlay(peaks, lattices, counts, modelInputThumbnail(detectorFrame, detection))
    }

    /**
     * GH #414 / GH #407: the detector's last model input (the exact interpreter bytes) as an ARGB thumbnail, with the
     * peaks mapped upright → model input (`(upright - origin) × inputScale + pad`) and the info line; null when the
     * detector exposes no input.
     */
    private fun modelInputThumbnail(
        detectorFrame: YuvFrame,
        detection: StickerCenterDetection,
    ): ModelInputThumbnail? {
        val buffer = debugInput ?: ByteArray(StickerCenterModelContract.INPUT_BYTES).also { debugInput = it }
        if (!copyModelInput(buffer)) return null
        val size = StickerCenterModelContract.INPUT_SIZE
        val pixels =
            IntArray(size * size) { i ->
                val o = i * 3
                OPAQUE or
                    ((buffer[o].toInt() and BYTE_MASK) shl RED_SHIFT) or
                    ((buffer[o + 1].toInt() and BYTE_MASK) shl GREEN_SHIFT) or
                    (buffer[o + 2].toInt() and BYTE_MASK)
            }
        val scale = detection.inputScale
        val peaks =
            detection.peaks.map {
                Point2D(
                    (it.x - detection.inputOriginX) * scale + detection.inputPadLeft,
                    (it.y - detection.inputOriginY) * scale + detection.inputPadTop,
                )
            }
        val resized =
            StickerCenterModelTransform
                .letterbox(detection.uprightWidth, detection.uprightHeight)
                ?.let { "${it.resizedWidth}x${it.resizedHeight}" } ?: "-"
        val info = "input=$resized crop=${detectorFrame.width}x${detectorFrame.height} spacing=${spacing(peaks)}"
        return ModelInputThumbnail(size, pixels, peaks, info)
    }

    /** GH #414: the median nearest-peak distance of model-input [peaks], in heatmap cells; `-` below two peaks. */
    private fun spacing(peaks: List<Point2D>): String {
        if (peaks.size < 2) return "-"
        val nearest =
            peaks
                .mapIndexed { i, p ->
                    peaks.indices.filter { it != i }.minOf { j -> hypot(peaks[j].x - p.x, peaks[j].y - p.y) }
                }.sorted()
        val n = nearest.size
        val median = if (n % 2 == 1) nearest[n / 2] else (nearest[n / 2 - 1] + nearest[n / 2]) / 2.0
        return String.format(Locale.ROOT, "%.1f", median / StickerCenterModelContract.HEATMAP_STRIDE)
    }

    private fun ms(ns: Long): String = if (ns < 0L) "-" else String.format(Locale.ROOT, "%.1f", ns / NANOS_PER_MS)

    /**
     * A frame that is not read (an invalid crop, the detector unavailable, a frame the detector could not read, GH #403,
     * or a frame the sampler cannot read, GH #397): the last snapshot again, the mapper untouched.
     */
    private fun skippedFrame(frameIndex: Int): ContinuousPipelineFrame {
        val snapshot =
            lastSnapshot ?: ContinuousScanSnapshot.Scanning(
                frameIndex = frameIndex,
                net = Face.entries.associateWith { List(9) { null } },
                conflictedSlots = emptyList(),
                trackedQuads = emptyList(),
                globalAnchored = false,
                cue = ContinuousScanCue.BringIntoView,
                committedCount = 0,
                mappedFacesCount = 0,
                invariantViolationCount = 0,
                pendingFragmentFaces = 0,
            )
        // Story 10.34: the mapper was not called, so the tap records a skipped frame, never this (stale) snapshot.
        tap?.onSkippedFrame(frameIndex)
        return ContinuousPipelineFrame(
            snapshot = snapshot,
            detection = StickerCenterDetection.EMPTY,
            fittedFaces = emptyList(),
            viewOverlays = emptyList(),
            debug = if (debugView()) ContinuousDebugOverlay.SKIPPED else null,
            skipped = true,
        )
    }

    /** GH #389: a failing model-input copy drops only this frame's input, never the analyzer. */
    private fun copyModelInput(buffer: ByteArray): Boolean =
        try {
            detector.copyModelInput(buffer)
        } catch (_: Exception) {
            false
        }

    fun reset() {
        lastSnapshot = null
        lastAnalysedTimestampNs = -1L
        croppedSinceFullFrame = 0
        lastFullFrameFittedCount = 0
        forceFullFrameNext = false
        lastRotation = Int.MIN_VALUE
        lastCropLeft = Int.MIN_VALUE
        lastCropTop = Int.MIN_VALUE
        lastFullUprightW = 0
        lastFullUprightH = 0
        mapper.reset()
    }

    fun exportHandoff(): ContinuousScanHandoff = mapper.exportHandoff()

    fun export(): ContinuousScanExport = mapper.export()

    /** GH #405 (debug diagnostics): why each unread non-centre slot is unread after the latest mapped frame. */
    fun unreadSlots(): List<UnreadSlot> = mapper.unreadSlots()

    companion object {
        /** GH #407: read the full upright frame every this many analysed frames. */
        const val FULL_FRAME_INTERVAL = 15
        private const val NANOS_PER_MS = 1_000_000.0
        private const val NANOS_PER_MS_LONG = 1_000_000L
        private const val HALF_MS_NS = 500_000L
        private const val OPAQUE = -0x1000000
        private const val BYTE_MASK = 0xFF
        private const val RED_SHIFT = 16
        private const val GREEN_SHIFT = 8
    }
}
