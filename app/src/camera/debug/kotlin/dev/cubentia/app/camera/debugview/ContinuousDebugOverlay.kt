package dev.cubentia.app.camera.debugview

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.cubentia.app.camera.ContinuousFrameLayer
import dev.cubentia.domain.recognition.continuous.Point2D

/** GH #409: the debug overlay's detector peaks (filled dots sized by score); distinct from the outline highlight. */
internal val DEBUG_PEAK_COLOR = Color(0xFF00E5FF)

/** GH #409: the debug overlay's lattice cells (inlier filled, no peak a ring). */
internal val DEBUG_LATTICE_COLOR = Color(0xFFFFEA00)

/** GH #414: the thumbnail's side on screen. */
private val DEBUG_INPUT_SIDE = 96.dp

/** GH #409: one detector peak in normalized `[0..1]` `PreviewView` coordinates, with its detector [score]. */
internal data class DebugPeak(
    val viewX: Double,
    val viewY: Double,
    val score: Float,
)

/**
 * GH #409: one fitted face's nine projected lattice cells (row-major) in `PreviewView` fractions; [inliers]`[i]` is true
 * when the fitter matched an inlier peak to cell i (GH #498), false for a projected cell no peak matched.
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
) : ContinuousFrameLayer {
    /** GH #409 / GH #414: the lattices and peaks, then the counts line and the model-input thumbnail. */
    @Composable
    override fun Draw(scope: BoxScope) =
        with(scope) {
            // GH #415: marks may reach past the visible preview; drawing stays inside the camera pane.
            Canvas(Modifier.fillMaxSize().clipToBounds()) { drawMarks() }
            // Numbers and fixed words only (AD-13); above the session recording's Rec control in the same corner.
            counts?.let {
                Text(
                    it,
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 4.dp, bottom = 56.dp)
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 4.dp)
                        .testTag("quickScan:debugCounts"),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            thumbnail?.let { ModelInputThumbnailView(it, Modifier.align(Alignment.BottomEnd).padding(4.dp)) }
            Unit
        }

    /** The fitted lattices, then the detector peaks over them. */
    private fun DrawScope.drawMarks() {
        val cell = 4.dp.toPx()
        lattices.forEach { lattice ->
            lattice.centers.forEachIndexed { i, c ->
                if (!c.x.inView() || !c.y.inView()) return@forEachIndexed
                val at = Offset(c.x.toFloat() * size.width, c.y.toFloat() * size.height)
                if (lattice.inliers.getOrElse(i) { false }) {
                    drawCircle(DEBUG_LATTICE_COLOR, cell, at)
                } else {
                    drawCircle(DEBUG_LATTICE_COLOR, cell, at, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
        peaks.forEach { peak ->
            if (!peak.viewX.inView() || !peak.viewY.inView()) return@forEach
            val radius = (1.5f + 2.5f * peak.score.coerceIn(0f, 1f)).dp.toPx()
            drawCircle(DEBUG_PEAK_COLOR, radius, Offset(peak.viewX.toFloat() * size.width, peak.viewY.toFloat() * size.height))
        }
    }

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

/** Whether a view fraction lies on the visible preview. */
private fun Double.inView() = this in 0.0..1.0

/**
 * GH #414 (debug only): the exact model input, drawn unsmoothed (nearest neighbour) so aliasing shows, its peaks as
 * dots, and its info line above it. Numbers and fixed words only (AD-13).
 */
@Composable
private fun ModelInputThumbnailView(
    thumbnail: ModelInputThumbnail,
    modifier: Modifier,
) {
    val image =
        remember(thumbnail) {
            Bitmap.createBitmap(thumbnail.pixels, thumbnail.size, thumbnail.size, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    Column(modifier, horizontalAlignment = Alignment.End) {
        Text(
            thumbnail.info,
            Modifier
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 4.dp)
                .testTag("quickScan:debugInputInfo"),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
        Canvas(Modifier.size(DEBUG_INPUT_SIDE).testTag("quickScan:debugInput")) {
            val side = size.width.toInt()
            drawImage(image, dstSize = IntSize(side, side), filterQuality = FilterQuality.None)
            val scale = size.width / thumbnail.size
            val radius = 1.5.dp.toPx()
            thumbnail.peaks.forEach { p -> drawCircle(DEBUG_PEAK_COLOR, radius, Offset(p.x.toFloat() * scale, p.y.toFloat() * scale)) }
        }
    }
}
