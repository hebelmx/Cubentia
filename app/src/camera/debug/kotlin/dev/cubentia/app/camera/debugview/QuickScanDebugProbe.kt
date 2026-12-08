package dev.cubentia.app.camera.debugview

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.cubentia.app.ScanDiagnostics
import dev.cubentia.app.camera.ContinuousFrameLayer
import dev.cubentia.app.camera.ContinuousFrameProbe
import dev.cubentia.app.camera.ContinuousFrameProbeFactory
import dev.cubentia.app.camera.ContinuousOverlayQuad
import dev.cubentia.app.camera.ProbedContinuousFrame
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.continuous.StickerCenterModelContract
import dev.cubentia.app.camera.continuous.StickerCenterModelTransform
import dev.cubentia.domain.recognition.continuous.FittedFace
import dev.cubentia.domain.recognition.continuous.Point2D
import java.util.Locale
import kotlin.math.hypot

@Module
@InstallIn(SingletonComponent::class)
internal object QuickScanDebugViewModule {
    @Provides
    fun probeFactory(): ContinuousFrameProbeFactory = ContinuousFrameProbeFactory { QuickScanDebugProbe() }
}

/**
 * GH #409 / GH #414 / GH #480: the debug build's view of the continuous Quick Scan's frames: the full overlay while
 * [debugView] is on, else the peak points alone while [peakPoints] is. One per pipeline, on its analyzer thread.
 */
internal class QuickScanDebugProbe(
    private val debugView: () -> Boolean = QuickScanDebugView::enabled,
    private val peakPoints: () -> Boolean = { ScanDiagnostics.QUICK_SCAN_PEAK_POINTS },
) : ContinuousFrameProbe {
    // GH #414: the view's own copy of the model input, allocated on its first use (never with the view off, nor while a
    // recording tap already copied the frame's input, GH #498).
    private var debugInput: ByteArray? = null

    override fun read(probed: ProbedContinuousFrame): ContinuousFrameLayer? =
        if (debugView()) {
            debugOverlay(probed)
        } else if (peakPoints()) {
            ContinuousDebugOverlay(peaksOnCube(probed.detection, probed.outlines), emptyList(), counts = null)
        } else {
            null
        }

    override fun skipped(): ContinuousFrameLayer? = if (debugView()) ContinuousDebugOverlay.SKIPPED else null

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
     * counts line. A cell is an inlier when the fitter matched an inlier peak to it ([FittedFace.inlierCells], GH #498).
     */
    private fun debugOverlay(probed: ProbedContinuousFrame): ContinuousDebugOverlay {
        val frame = probed.frame
        val detection = probed.detection
        val fittedFaces = probed.fittedFaces
        val peaks = debugPeaks(detection)
        val lattices =
            fittedFaces.map { face ->
                DebugLattice(
                    centers =
                        face.gridCenters.map { c ->
                            val (vx, vy) =
                                StickerCenterModelTransform.uprightToViewFraction(
                                    ux = c.x,
                                    uy = c.y,
                                    viewWidth = probed.viewWidth,
                                    viewHeight = probed.viewHeight,
                                    cropLeft = frame.left,
                                    cropTop = frame.top,
                                    cropRight = frame.right,
                                    cropBottom = frame.bottom,
                                    rotationDegrees = probed.rotationDegrees,
                                    viewLeft = frame.viewLeft,
                                    viewTop = frame.viewTop,
                                    viewRight = frame.viewRight,
                                    viewBottom = frame.viewBottom,
                                )
                            Point2D(vx, vy)
                        },
                    inliers = List(face.gridCenters.size) { it in face.inlierCells },
                )
            }
        val counts =
            buildList {
                add("peaks=${detection.peaks.size}")
                add("fitted=${fittedFaces.size}")
                add("sampled=${probed.sampled}")
                // Story 10.40: the free-order reader keeps and tracks no quads.
                probed.kept?.let { add("kept=$it") }
                probed.snapshot?.let { add("tracked=${it.trackedQuads.size}") }
                if (probed.timed) {
                    add("detectMs=${ms(probed.detectorNs)}")
                    add("fitMs=${ms(probed.fitNs)}")
                    add("sampleMs=${ms(probed.sampleNs)}")
                    // Story 10.40: the free-order reader has no mapper stage; its last decode's time stands there.
                    add(if (probed.snapshot != null) "mapMs=${ms(probed.mapNs)}" else "decodeMs=${ms(probed.decodeNs)}")
                }
            }.joinToString(" ")
        return ContinuousDebugOverlay(peaks, lattices, counts, modelInputThumbnail(probed))
    }

    /**
     * GH #414 / GH #407: the detector's last model input (the exact interpreter bytes) as an ARGB thumbnail, with the
     * peaks mapped upright → model input (`(upright - origin) × inputScale + pad`) and the info line; null when the
     * detector exposes no input.
     */
    private fun modelInputThumbnail(probed: ProbedContinuousFrame): ModelInputThumbnail? {
        val detection = probed.detection
        // GH #498: one copy per frame; a recorded frame's input is read from the recording tap's buffer.
        val buffer =
            probed.recordedInput ?: run {
                val own = debugInput ?: ByteArray(StickerCenterModelContract.INPUT_BYTES).also { debugInput = it }
                own.takeIf(probed.copyModelInput) ?: return null
            }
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
        val info = "input=$resized crop=${probed.detectorFrame.width}x${probed.detectorFrame.height} spacing=${spacing(peaks)}"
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

    private companion object {
        const val NANOS_PER_MS = 1_000_000.0
        const val OPAQUE = -0x1000000
        const val BYTE_MASK = 0xFF
        const val RED_SHIFT = 16
        const val GREEN_SHIFT = 8
    }
}
