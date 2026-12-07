package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.ContinuousFrameLayer
import dev.cubentia.app.camera.ContinuousFrameProbe
import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.ContinuousOverlayQuad
import dev.cubentia.app.camera.CubeRegion
import dev.cubentia.app.camera.FreeOrderFrame
import dev.cubentia.app.camera.ProbedContinuousFrame
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.StickerConfidence
import dev.cubentia.domain.recognition.continuous.ContinuousFaceHandoff
import dev.cubentia.domain.recognition.continuous.ContinuousFaceletMapper
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.FaceLatticeFitter
import dev.cubentia.domain.recognition.continuous.FittedFace
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.ScoredPeak
import dev.cubentia.domain.recognition.continuous.UnreadSlot
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import dev.cubentia.domain.recognition.freeface.FreeFaceStep

/** Per-frame result of the continuous Quick Scan pipeline (detector -> lattice -> sampler -> mapper). */
internal data class ContinuousPipelineFrame(
    val snapshot: ContinuousScanSnapshot,
    val detection: StickerCenterDetection,
    val fittedFaces: List<FittedFace>,
    val viewOverlays: List<ContinuousOverlayQuad>,
    /** GH #409 / GH #498: what the pipeline's probe made of the frame; null without one. */
    val layer: ContinuousFrameLayer? = null,
    /** GH #415: a frame the pipeline did not read ([ContinuousScanPipeline] skipped it); it neither advances nor resets the framing cue. */
    val skipped: Boolean = false,
    /** GH #407: largest per-face median sticker spacing scaled to the full frame's 256-pixel input; null when no face was fitted. */
    val cubeSpacingPx: Double? = null,
    /** GH #477: the bounding box of this frame's fitted faces in analysis-buffer pixels, clamped; null with none. */
    val cubeRegion: CubeRegion? = null,
    /** Story 10.40: the free-order reader's state after this frame; null when the mapper reads the scan. */
    val free: FreeOrderFrame? = null,
)

/**
 * Connects [StickerCenterDetector] → [FaceLatticeFitter.fit] → [ContinuousFaceSampler.sample] →
 * [ContinuousFaceletMapper.processFrame] and maps tracked quads to `PreviewView` fractions via
 * [dev.cubentia.app.camera.ViewfinderGrid.frameToViewFraction] (Story 10.31, AC4).
 *
 * Story 10.40: with a [freeScan] the observations go to that free-order reader instead and the mapper is never called:
 * the frame carries the reader's state ([ContinuousPipelineFrame.free]) beside an empty snapshot, the outlines are the
 * faces read in the frame, and the saved calibration is not read.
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
    /** GH #409 / GH #498: the debug build's view of each frame; null in every other build. */
    private val probe: ContinuousFrameProbe? = null,
    /** GH #407: fall back to a full upright frame read every this many analysed frames (`<= 1` always reads full frame). */
    private val fullFrameInterval: Int = FULL_FRAME_INTERVAL,
    /** Story 10.40: the free-order reader; null (every build but debug, and the default) keeps the mapper. */
    private val freeScan: FreeFaceScan? = null,
    /** Story 10.40: the free-order reader's time for a frame whose sensor timestamp is unavailable (`<= 0`). */
    private val fallbackClock: NanoClock = NanoClock.SYSTEM,
) {
    /** Story 10.40: whether the free-order reader reads this pipeline's frames. */
    val freeOrder get() = freeScan != null

    // Story 10.40, free-order reader only: the cube it accepted (no frame is fed after it), the faces fitted on the last
    // analysed frame (the region the detector reads next, as the mapper's tracked quads are for it), and the last
    // second's face reads as `timestampMs * 2 + glare`.
    private var accepted: CubeState? = null
    private var lastFittedQuads: List<Quad2D> = emptyList()
    private val recentReads = ArrayDeque<Long>()

    // Story 10.40, free-order reader only: the decode the frame in progress triggered (for the recording tap), and how
    // long the scan's last decode took (ns, -1 before its first; the debug view shows it between decodes).
    private var frameStep: FreeFaceStep? = null
    private var lastDecodeNs = -1L

    init {
        timings?.decodeStage = freeScan != null
    }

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

    // GH #406: the clock at [analyzerStart], -1 when no analyzer interval is open.
    private var analyzerStartNs = -1L

    // GH #406: this frame's stage durations in ns (-1: the stage did not run), primitives so timing never allocates.
    private val clock: NanoClock? = timings?.clock
    private var detectorNs = -1L
    private var inferenceNs = -1L
    private var fitNs = -1L
    private var sampleNs = -1L
    private var mapNs = -1L

    // Story 10.40: the free-order reader's decode on this frame (-1: none), and whether the frame reached that reader.
    private var decodeNs = -1L
    private var freeOrderRead = false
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
        t.record(
            start,
            t.clock.nanoTime(),
            detectorNs,
            inferenceNs,
            fitNs,
            sampleNs,
            mapNs,
            fittedCount,
            observationCount,
            decodeNs,
            freeOrderRead,
        )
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
        decodeNs = -1L
        freeOrderRead = false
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
        val trackedQuads = if (freeScan != null) lastFittedQuads else lastSnapshot?.trackedQuads.orEmpty().map { it.quad }
        val roi =
            if (geometryChanged || periodicFull || forceFullFrameNext || trackedQuads.isEmpty()) {
                null
            } else {
                StickerCenterModelTransform.computeRoi(trackedQuads, fullUprightW, fullUprightH)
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
        val priorQuads = if (geometryChanged) emptyList() else trackedQuads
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
        val scan = freeScan
        frameStep = null
        val free = scan?.let { readFreeOrder(it, frameIndex, sensorTimestampNs, observations) }
        val step = frameStep
        frameStep = null
        val snapshot =
            if (scan == null) {
                mapper.processFrame(frameIndex, observations, savedCalibration, torchLit, frameIntervalMs)
            } else {
                emptySnapshot(frameIndex)
            }
        val mapEnd = now()
        fitNs = sampleStart - fitStart
        sampleNs = mapStart - sampleStart
        // The mapper's stage only: it did not run with the free-order reader, whose decode has its own stage.
        if (scan == null) mapNs = mapEnd - mapStart else freeOrderRead = true
        fittedCount = fittedFaces.size
        observationCount = observations.size
        if (scan == null) lastSnapshot = snapshot else lastFittedQuads = fittedFaces.map { it.quad }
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
        var recordedInput: ByteArray? = null
        tap?.let { t ->
            // One copy, straight into the tap's preallocated buffer; no allocation on the analyzer thread.
            val buffer = t.modelInputBuffer(frameIndex)
            val filled = buffer != null && copyModelInput(buffer)
            // GH #498: the probe reads that copy, valid until the tap's next modelInputBuffer, instead of making its own.
            if (filled) recordedInput = buffer
            // GH #498: what of that input the preview showed, so a repository copy can blank the rest.
            val preview =
                if (filled) {
                    StickerCenterModelTransform.previewInInput(frame, rotationDegrees, viewWidth, viewHeight, activeRoi)
                } else {
                    null
                }
            if (scan == null) {
                t.onFrame(frameIndex, observations, snapshot, detection, filled, frameIntervalMs, preview)
            } else {
                // Story 10.40: the same frame line, no mapper snapshot, and the decode this frame triggered, if any.
                t.onFreeOrderFrame(
                    frameIndex,
                    observations,
                    detection,
                    filled,
                    frameIntervalMs,
                    preview,
                    step,
                    free?.progress?.sides?.size ?: 0,
                )
            }
        }
        val viewCorners = { quad: Quad2D ->
            quad.corners.map { corner ->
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
            }
        }
        val overlays =
            if (scan == null) {
                snapshot.trackedQuads.map { ContinuousOverlayQuad(it.face, it.localFace, viewCorners(it.quad)) }
            } else {
                // Story 10.40: the faces read in this frame, as read; the reader says nothing of which face each is, so
                // the label only tells this frame's outlines apart.
                observations.mapIndexed { index, read ->
                    ContinuousOverlayQuad(face = null, localFace = Face.entries[index % Face.entries.size], viewCorners(read.quad))
                }
            }
        val layer =
            probe?.read(
                ProbedContinuousFrame(
                    frame = frame,
                    detectorFrame = detectorFrame,
                    rotationDegrees = rotationDegrees,
                    viewWidth = viewWidth,
                    viewHeight = viewHeight,
                    detection = detection,
                    fittedFaces = fittedFaces,
                    sampled = observations.size,
                    kept = if (scan == null) mapper.lastPlausibleQuadCount else null,
                    snapshot = snapshot.takeIf { scan == null },
                    outlines = overlays,
                    timed = timings != null,
                    detectorNs = detectorNs,
                    fitNs = fitNs,
                    sampleNs = sampleNs,
                    mapNs = mapNs,
                    decodeNs = lastDecodeNs,
                    recordedInput = recordedInput,
                    copyModelInput = ::copyModelInput,
                ),
            )
        val result =
            ContinuousPipelineFrame(
                snapshot = snapshot,
                detection = detection,
                fittedFaces = fittedFaces,
                viewOverlays = overlays,
                layer = layer,
                cubeSpacingPx = cubeSpacingPx,
                cubeRegion = cubeRegion(fittedFaces, frame, rotationDegrees),
                free = free,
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

    /**
     * A frame that is not read (an invalid crop, the detector unavailable, a frame the detector could not read, GH #403,
     * or a frame the sampler cannot read, GH #397): the last snapshot again, the mapper untouched.
     */
    private fun skippedFrame(frameIndex: Int): ContinuousPipelineFrame {
        val snapshot = lastSnapshot ?: emptySnapshot(frameIndex)
        // Story 10.34: the mapper was not called, so the tap records a skipped frame, never this (stale) snapshot.
        tap?.onSkippedFrame(frameIndex)
        return ContinuousPipelineFrame(
            snapshot = snapshot,
            detection = StickerCenterDetection.EMPTY,
            fittedFaces = emptyList(),
            viewOverlays = emptyList(),
            layer = probe?.skipped(),
            skipped = true,
            // Story 10.40: the reader was not fed, so its state is as it was. No glare share: the last reads may be older
            // than a second by now, and only a read frame ages them.
            free = freeScan?.let { FreeOrderFrame(it.progress, accepted, facesRead = 0, glareShare = 0.0) },
        )
    }

    private fun emptySnapshot(frameIndex: Int) =
        ContinuousScanSnapshot.Scanning(
            frameIndex = frameIndex,
            net = Face.entries.associateWith { List(QuadObservation.CELLS) { null } },
            conflictedSlots = emptyList(),
            trackedQuads = emptyList(),
            globalAnchored = false,
            cue = ContinuousScanCue.BringIntoView,
            committedCount = 0,
            mappedFacesCount = 0,
            invariantViolationCount = 0,
            pendingFragmentFaces = 0,
        )

    /**
     * Story 10.40: gives one analysed frame's [observations] to the free-order reader, with the timestamp the session
     * recording writes for the frame (whole milliseconds of the sensor time), so a replay of `frames.jsonl` decodes on the
     * same frames. The reader decodes at most once a second by itself. After the first accepted cube nothing more is fed:
     * a later decode could differ.
     */
    private fun readFreeOrder(
        scan: FreeFaceScan,
        frameIndex: Int,
        sensorTimestampNs: Long,
        observations: List<QuadObservation>,
    ): FreeOrderFrame {
        // Without a sensor timestamp the reader would see one constant time: decode once and never again.
        val timestampMs = (if (sensorTimestampNs > 0L) sensorTimestampNs else fallbackClock.nanoTime()) / NANOS_PER_MS_LONG
        // The last second's reads; a clock that went back (it never should) starts the window again.
        while (recentReads.isNotEmpty()) {
            val age = timestampMs - (recentReads.first() shr 1)
            if (age in 0 until GLARE_WINDOW_MS) break
            recentReads.removeFirst()
        }
        for (read in observations) recentReads.addLast((timestampMs shl 1) or (if (read.hasGlare) 1L else 0L))
        if (accepted == null) {
            val start = now()
            val step = scan.onFrame(frameIndex, timestampMs, observations)
            if (step != null) {
                // The decode's time is this call's: adding the frame's reads costs next to nothing beside it.
                if (clock != null) {
                    decodeNs = now() - start
                    lastDecodeNs = decodeNs
                }
                frameStep = step
                accepted = step.accepted
            }
        }
        return FreeOrderFrame(scan.progress, accepted, facesRead = observations.size, glareShare = glareShare())
    }

    private fun glareShare(): Double =
        if (recentReads.isEmpty()) 0.0 else recentReads.count { it and 1L == 1L }.toDouble() / recentReads.size

    /**
     * Story 10.40: the free-order reader's export. An accepted cube is a complete scan in the mapper's hand-off type: the
     * 54 colours as accepted (`Orientation.HOME`), every one confirmed, with no measured centres, so its review and
     * retakes read the saved calibration. Before that there is nothing to hand over: no face is placed or confirmed.
     */
    private fun freeOrderExport(): ContinuousScanExport {
        val cube = accepted ?: return ContinuousScanExport.Partial(ContinuousScanHandoff(emptyMap(), globalAnchored = false))
        val facelets = cube.toFacelets()
        val cells = QuadObservation.CELLS
        val faces =
            Face.entries.associateWith { face ->
                ContinuousFaceHandoff(
                    face = face,
                    colors = facelets.colors.subList(face.ordinal * cells, (face.ordinal + 1) * cells).toList(),
                    confidence = List(cells) { StickerConfidence.CONFIDENT },
                    labs = List(cells) { null },
                    orientationLocked = true,
                )
            }
        return ContinuousScanExport.Complete(cube, facelets, ContinuousScanHandoff(faces))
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
        freeScan?.reset()
        accepted = null
        frameStep = null
        lastDecodeNs = -1L
        lastFittedQuads = emptyList()
        recentReads.clear()
    }

    fun exportHandoff(): ContinuousScanHandoff = if (freeScan == null) mapper.exportHandoff() else freeOrderExport().handoff

    fun export(): ContinuousScanExport = if (freeScan == null) mapper.export() else freeOrderExport()

    /** GH #405 (debug diagnostics): why each unread non-centre slot is unread after the latest mapped frame. */
    fun unreadSlots(): List<UnreadSlot> = mapper.unreadSlots()

    companion object {
        /** GH #407: read the full upright frame every this many analysed frames. */
        const val FULL_FRAME_INTERVAL = 15
        private const val NANOS_PER_MS = 1_000_000.0
        private const val NANOS_PER_MS_LONG = 1_000_000L
        private const val HALF_MS_NS = 500_000L

        /** Story 10.40: the glare cue looks at the face reads of this long. */
        private const val GLARE_WINDOW_MS = 1000L
    }
}
