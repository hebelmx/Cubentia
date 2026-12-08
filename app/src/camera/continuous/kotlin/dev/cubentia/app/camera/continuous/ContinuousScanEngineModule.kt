package dev.cubentia.app.camera.continuous

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.cubentia.app.camera.ContinuousFrame
import dev.cubentia.app.camera.ContinuousFrameProbeFactory
import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.ContinuousModelIdentity
import dev.cubentia.app.camera.ContinuousScanEngine
import dev.cubentia.app.camera.ContinuousScanEngineFactory
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.YuvFrame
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
     * The build's engines over [detector], each with a pipeline and free-order reader of its own (Story 10.42: in every
     * build). GH #498: [probes] is bound only in the debug build ([ContinuousFrameProbeFactory]).
     */
    @Provides
    fun factory(
        detector: StickerCenterDetector,
        probes: Optional<ContinuousFrameProbeFactory>,
    ): ContinuousScanEngineFactory =
        object : ContinuousScanEngineFactory {
            override fun create(): ContinuousScanEngine =
                PipelineEngine(ContinuousScanPipeline(detector, probe = probes.map { it.create() }.orElse(null)))

            override val modelIdentity: ContinuousModelIdentity get() = MODEL_IDENTITY
        }
}

/** Internal for tests: the module's engine over [pipeline]. */
internal class PipelineEngine(
    internal val pipeline: ContinuousScanPipeline,
) : ContinuousScanEngine {
    override val detectorUnavailable get() = pipeline.detectorUnavailable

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
        sensorTimestampNs: Long,
    ): ContinuousFrame {
        val result = pipeline.processFrame(frameIndex++, frame, rotationDegrees, viewWidth, viewHeight, sensorTimestampNs)
        return ContinuousFrame(
            result.free,
            result.viewOverlays,
            result.layer,
            analysed = !result.skipped,
            cubeSpacingPx = result.cubeSpacingPx,
            cubeRegion = result.cubeRegion,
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
