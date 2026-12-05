package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.ViewfinderGrid
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.util.Random

/**
 * GH #498: the preview region a recording keeps for each stored model input. The proof that matters for a repository copy:
 * no input pixel inside the region depends on a frame pixel the preview did not show.
 */
class StickerCenterPreviewRegionTest {
    /** A crop that is off-centre in the image, as a viewport crop may be; all bounds even, so chroma splits cleanly. */
    private val crop = intArrayOf(120, 40, 520, 440)
    private val rois =
        listOf(
            null,
            StickerCenterModelTransform.UprightRoi(10, 10, 200, 200),
            StickerCenterModelTransform.UprightRoi(250, 100, 230, 230),
            StickerCenterModelTransform.UprightRoi(100, 100, 90, 90),
        )

    /** A 640×480 frame, noise everywhere; outside [shown] (frame pixels) drawn from [outsideSeed]. */
    private fun frame(
        shown: DoubleArray,
        outsideSeed: Long,
    ): YuvFrame {
        fun plane(
            width: Int,
            height: Int,
            step: Int,
            seed: Long,
        ): YuvPlane {
            val inside = Random(seed)
            val outside = Random(seed + outsideSeed)
            val bytes = ByteArray(width * height)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val kept = inside.nextInt(256)
                    val other = outside.nextInt(256)
                    // A sample counts as shown only when its whole footprint is.
                    val isShown =
                        x * step >= shown[0] && (x + 1) * step <= shown[2] && y * step >= shown[1] && (y + 1) * step <= shown[3]
                    bytes[y * width + x] = (if (isShown) kept else other).toByte()
                }
            }
            return YuvPlane(ByteBuffer.wrap(bytes), width, 1)
        }
        return YuvFrame(
            plane(640, 480, 1, 1),
            plane(320, 240, 2, 2),
            plane(320, 240, 2, 3),
            0,
            0,
            640,
            480,
            crop[0],
            crop[1],
            crop[2],
            crop[3],
        )
    }

    private fun input(
        frame: YuvFrame,
        rotation: Int,
        roi: StickerCenterModelTransform.UprightRoi?,
    ): ByteArray {
        val read = roi?.let { checkNotNull(StickerCenterModelTransform.roiSubFrame(frame, rotation, it)) } ?: frame
        return ByteArray(StickerCenterModelContract.INPUT_BYTES).also {
            checkNotNull(StickerCenterModelTransform.fillYuvInput(read, rotation, it))
        }
    }

    @Test
    fun `no pixel inside the region depends on anything the preview did not show`() {
        var kept = 0
        for (rotation in listOf(0, 90, 180, 270)) {
            // A square pane, a wider one and a taller one than the square crop.
            for ((viewWidth, viewHeight) in listOf(1000 to 1000, 1200 to 800, 700 to 1100)) {
                val shown =
                    ViewfinderGrid.visibleInFrame(
                        viewWidth.toDouble(),
                        viewHeight.toDouble(),
                        crop[0],
                        crop[1],
                        crop[2],
                        crop[3],
                        rotation,
                    )
                val a = frame(shown, 11)
                val b = frame(shown, 97)
                for (roi in rois) {
                    val case = "rotation=$rotation view=${viewWidth}x$viewHeight roi=$roi"
                    val region = checkNotNull(StickerCenterModelTransform.previewInInput(a, rotation, viewWidth, viewHeight, roi)) { case }
                    val first = input(a, rotation, roi)
                    val second = input(b, rotation, roi)
                    for (y in region.top until region.bottom) {
                        for (x in region.left until region.right) {
                            val i = (y * 256 + x) * 3
                            for (c in 0..2) assertEquals(first[i + c], second[i + c], "$case pixel $x,$y")
                            kept++
                        }
                    }
                    if (roi == null) {
                        // The full read holds area outside the preview, and the region is a real part of the input.
                        assertTrue(!first.contentEquals(second), case)
                        assertTrue((region.right - region.left) * (region.bottom - region.top) > 5_000, "$case $region")
                    }
                }
            }
        }
        assertTrue(kept > 0)
    }

    @Test
    fun `the shown part is the view's centred share of the crop, turned upright`() {
        // 90 degrees: a 2 to 1 pane (upright) over a 400 square crop shows its whole width and half its height, which is
        // half the frame's x axis.
        assertEquals(listOf(220.0, 40.0, 420.0, 440.0), ViewfinderGrid.visibleInFrame(800.0, 400.0, 120, 40, 520, 440, 90).toList())
        assertEquals(listOf(120.0, 140.0, 520.0, 340.0), ViewfinderGrid.visibleInFrame(800.0, 400.0, 120, 40, 520, 440, 0).toList())
        // The upright 480×640 read at scale 0.4 with 32 columns of padding; upright x 40..440 and y 220..420, inset by 3.
        val region = StickerCenterModelTransform.previewInInput(frame(DoubleArray(4), 1), 90, 800, 400, null)
        assertEquals(SessionInputRegion(50, 90, 206, 166), region)
    }

    @Test
    fun `an unknown preview size gives no region, and a tracked square outside the preview an empty one`() {
        val frame = frame(DoubleArray(4), 1)
        assertNull(StickerCenterModelTransform.previewInInput(frame, 90, 0, 400, null))
        assertNull(StickerCenterModelTransform.previewInInput(frame, 90, 800, 0, null))
        val outside = StickerCenterModelTransform.UprightRoi(0, 500, 100, 100)
        val region = checkNotNull(StickerCenterModelTransform.previewInInput(frame, 90, 800, 400, outside))
        assertEquals(0, (region.right - region.left) * (region.bottom - region.top))
    }
}
