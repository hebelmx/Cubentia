package dev.cubentia.app.camera.continuous

import android.os.SystemClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.cubentia.app.ScanDiagnostics
import dev.cubentia.app.camera.ContinuousFrame
import dev.cubentia.app.camera.ContinuousFrameProbeFactory
import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.ContinuousModelIdentity
import dev.cubentia.app.camera.ContinuousScanEngine
import dev.cubentia.app.camera.ContinuousScanEngineFactory
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.flags.QuickScanReaderSwitch
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import java.util.Optional

@Module
@InstallIn(SingletonComponent::class)
internal object ContinuousScanEngineModule {
    /** Story 10.34: the identity of the bundled detector, for the debug Quick Scan session manifest. */
    val MODEL_IDENTITY =
        ContinuousModelIdentity(
            file = StickerCenterModelContract.MODEL_ASSET,
            sha256 = StickerCenterModelContract.MODEL_SHA256,
            inputSize = StickerCenterModelContract.INPUT_SIZE,
            delegate = "XNNPACK",
            threads = StickerCenterModelContract.NUM_THREADS,
        )

    /**
     * Story 10.40: the build's engines, on the reader the build type's one switch names: the free-order reader in the
     * debug build, the continuous mapper in every other. GH #498: [probes] is bound only in the debug build
     * ([ContinuousFrameProbeFactory]).
     */
    @Provides
    fun buildFactory(
        detector: StickerCenterDetector,
        probes: Optional<ContinuousFrameProbeFactory>,
    ): ContinuousScanEngineFactory = factory(detector, probes, freeOrder = QuickScanReaderSwitch.freeOrder)

    /** Engines over [detector]: on the free-order reader when [freeOrder], else (the default) on the continuous mapper. */
    fun factory(
        detector: StickerCenterDetector,
        probes: Optional<ContinuousFrameProbeFactory>,
        freeOrder: Boolean = false,
    ): ContinuousScanEngineFactory =
        object : ContinuousScanEngineFactory {
            override fun create(): ContinuousScanEngine =
                PipelineEngine(
                    ContinuousScanPipeline(
                        detector,
                        probe = probes.map { it.create() }.orElse(null),
                        freeScan = if (freeOrder) FreeFaceScan() else null,
                    ),
                )

            override val modelIdentity: ContinuousModelIdentity get() = MODEL_IDENTITY
        }
}

/** Internal for tests (Story 10.37 E9): the module's engine over [pipeline]. */
internal class PipelineEngine(
    internal val pipeline: ContinuousScanPipeline,
) : ContinuousScanEngine {
    override val detectorUnavailable get() = pipeline.detectorUnavailable

    override val freeOrder get() = pipeline.freeOrder

    private var frameIndex = 0
    private var open = true

    init {
        // GH #404: a detector closed after the last scan opens again for this one.
        pipeline.retainDetector()
    }

    override fun processFrame(
        frame: YuvFrame,
        rotationDegrees: Int,
        viewWidth: Int,
        viewHeight: Int,
        savedCalibration: CalibrationCenters?,
        torchLit: Boolean,
        sensorTimestampNs: Long,
    ): ContinuousFrame {
        val result =
            pipeline.processFrame(
                frameIndex++,
                frame,
                rotationDegrees,
                viewWidth,
                viewHeight,
                savedCalibration,
                torchLit,
                sensorTimestampNs,
            )
        // GH #405: debug builds log why stickers stay unread once all six sides are mapped; release never calls the supplier.
        // The clock is read only for an anchored six-side frame, the only kind the log considers.
        val snapshot = result.snapshot
        if (snapshot.globalAnchored && snapshot.mappedFacesCount == Face.entries.size) {
            // AD-13, GH #415: only numbers cross into the diagnostics, never the snapshot or its net.
            ScanDiagnostics.onQuickScanUnread(
                SystemClock.elapsedRealtime(),
                snapshot.frameIndex,
                snapshot.committedCount,
                scanning = snapshot is ContinuousScanSnapshot.Scanning,
                globalAnchored = snapshot.globalAnchored,
                mappedFacesCount = snapshot.mappedFacesCount,
            ) { pipeline.unreadSlots() }
        }
        return ContinuousFrame(
            result.snapshot,
            result.viewOverlays,
            result.layer,
            analysed = !result.skipped,
            cubeSpacingPx = result.cubeSpacingPx,
            cubeRegion = result.cubeRegion,
            free = result.free,
        )
    }

    override fun holdColor(held: Boolean) {
        pipeline.colorHeld = held
    }

    override fun reset() = record(null)

    /** Story 10.34: a new scan whose frames [tap] sees; the frame index restarts at 0. */
    override fun record(tap: ContinuousFrameTap?) {
        frameIndex = 0
        pipeline.tap = tap
        pipeline.reset()
    }

    override fun frameDone(
        sensorTimestampNs: Long,
        analyzerNs: Long,
        rotation: Int,
        imageWidth: Int,
        imageHeight: Int,
        cropLeft: Int,
        cropTop: Int,
        cropRight: Int,
        cropBottom: Int,
    ) {
        pipeline.tap?.frameDone(sensorTimestampNs, analyzerNs, rotation, imageWidth, imageHeight, cropLeft, cropTop, cropRight, cropBottom)
    }

    override fun export() = pipeline.export()

    override fun timingRunLine(): String? = pipeline.timingRunLine()

    override fun analyzerStart() = pipeline.analyzerStart()

    override fun analyzerEnd() = pipeline.analyzerEnd()

    override fun countFailedFrame() = pipeline.countFailedFrame()

    override fun close() {
        if (!open) return
        open = false
        pipeline.releaseDetector()
    }
}
