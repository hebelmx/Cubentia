package dev.cubentia.app.camera

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.FittedFace

/*
 * GH #498 (AD-15): the neutral port of the debug build's Quick Scan frame views. Interfaces and the frame handed across,
 * no overlay data. [ContinuousFrameProbeFactory] is `@BindsOptionalOf` and bound only in the debug camera source set
 * (package `dev.cubentia.app.camera.debugview`), which holds every debug overlay type: every other variant compiles none
 * of them and gets `Optional.empty()`. `check<Variant>FixtureWriter` fails a non-debuggable variant that compiles one.
 */

/** What a probe made of one frame; the Quick Scan screen draws it over the preview. */
internal interface ContinuousFrameLayer {
    /** Draws into the camera pane, above the tracked outlines; main thread. */
    @Composable
    fun Draw(scope: BoxScope)
}

/** One read frame of the continuous pipeline as a [ContinuousFrameProbe] sees it, valid only during the call. */
internal class ProbedContinuousFrame(
    /** The analysis frame; its view region maps points to the preview. */
    val frame: YuvFrame,
    /** What the detector was handed: [frame], or the tracked cube's region of it (GH #407). */
    val detectorFrame: YuvFrame,
    val rotationDegrees: Int,
    val viewWidth: Int,
    val viewHeight: Int,
    val detection: StickerCenterDetection,
    val fittedFaces: List<FittedFace>,
    /** Faces the sampler returned an observation for. */
    val sampled: Int,
    /** Quads the mapper kept as plausible on this frame; null with the free-order reader (Story 10.40). */
    val kept: Int?,
    /** The mapper's snapshot; null with the free-order reader, which has none. */
    val snapshot: ContinuousScanSnapshot?,
    val outlines: List<ContinuousOverlayQuad>,
    /** GH #406: whether stages are timed; the four durations are in ns, -1 for a stage that did not run. */
    val timed: Boolean,
    val detectorNs: Long,
    val fitNs: Long,
    val sampleNs: Long,
    val mapNs: Long,
    /** Story 10.40: how long the free-order reader's last decode took, in ns; -1 before its first, and with the mapper. */
    val decodeNs: Long = -1L,
    /** GH #498: this frame's model input where a recording tap already had it copied; read only, never kept. */
    val recordedInput: ByteArray?,
    /** Copies the detector's last model input into the given buffer; false when there is none. Never throws. */
    val copyModelInput: (ByteArray) -> Boolean,
)

/** Looks at one pipeline's frames, on its analyzer thread. */
internal interface ContinuousFrameProbe {
    fun read(probed: ProbedContinuousFrame): ContinuousFrameLayer?

    /** A frame the pipeline did not read. */
    fun skipped(): ContinuousFrameLayer?
}

/** One probe per continuous pipeline. */
internal fun interface ContinuousFrameProbeFactory {
    fun create(): ContinuousFrameProbe
}

@Module
@InstallIn(SingletonComponent::class)
internal interface ContinuousFrameProbeOptionalModule {
    @BindsOptionalOf fun continuousFrameProbeFactory(): ContinuousFrameProbeFactory
}
