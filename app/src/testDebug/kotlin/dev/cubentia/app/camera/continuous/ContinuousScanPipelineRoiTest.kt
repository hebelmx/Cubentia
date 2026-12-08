package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.app.camera.debugview.QuickScanDebugProbe
import dev.cubentia.app.camera.debugview.overlay
import dev.cubentia.domain.recognition.continuous.Point2D
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer

/**
 * GH #407: tracked-cube ROI cropping (the region of the faces fitted on the last analysed frame), all three full-frame
 * fallbacks (no face fitted on the last analysed frame, periodic full-frame interval,
 * cropped read fits fewer faces than last full-frame read), skipped-frame preservation, reset, and full-frame scaled
 * sticker spacing (`cubeSpacingPx`).
 */
class ContinuousScanPipelineRoiTest {
    private data class RecordedRead(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    private fun facePeaks(
        originX: Double,
        originY: Double,
        pitch: Double,
    ): List<Point2D> =
        buildList {
            for (r in 0..2) {
                for (c in 0..2) {
                    add(Point2D(originX + (c + 0.5) * pitch, originY + (r + 0.5) * pitch))
                }
            }
        }

    /**
     * Stub detector that receives whatever (full or ROI) [YuvFrame] the pipeline passes, records its bounds, and emits
     * peaks in that frame's local upright coordinates (rotation 0) for any configured full-frame point falling inside it.
     */
    private class RegionAwareDetector(
        private val exposeModelInput: Boolean = false,
        private val provider: (callIndex: Int, frame: YuvFrame) -> List<Point2D>?,
    ) : StickerCenterDetector {
        override val unavailable = false
        val reads = mutableListOf<RecordedRead>()
        private var calls = 0

        override fun detect(
            frame: YuvFrame,
            rotationDegrees: Int,
            viewWidth: Int,
            viewHeight: Int,
        ): StickerCenterDetection {
            val idx = calls++
            reads += RecordedRead(frame.left, frame.top, frame.right, frame.bottom)
            val fullPoints = provider(idx, frame) ?: return StickerCenterDetection.SKIPPED
            val (uprightW, uprightH) = StickerCenterModelTransform.uprightDimensions(frame.width, frame.height, rotationDegrees)
            val localPeaks =
                fullPoints.mapNotNull { p ->
                    val lx = p.x - frame.left
                    val ly = p.y - frame.top
                    if (rotationDegrees == 0 && (lx < 0.0 || lx >= frame.width || ly < 0.0 || ly >= frame.height)) {
                        null
                    } else {
                        val ux = if (rotationDegrees == 0) lx else p.x
                        val uy = if (rotationDegrees == 0) ly else p.y
                        val (vx, vy) =
                            StickerCenterModelTransform.uprightToViewFraction(
                                ux = ux,
                                uy = uy,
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
                        StickerCenterPeak(ux, uy, 0.95f, vx, vy)
                    }
                }
            val lb = checkNotNull(StickerCenterModelTransform.letterbox(uprightW, uprightH))
            return StickerCenterDetection(
                peaks = localPeaks,
                uprightWidth = uprightW,
                uprightHeight = uprightH,
                inputScale = lb.scale,
                inputPadLeft = lb.padLeft,
                inputPadTop = lb.padTop,
            )
        }

        override fun copyModelInput(into: ByteArray): Boolean {
            if (!exposeModelInput) return false
            into.fill(64)
            return true
        }
    }

    private fun solidFrame(
        w: Int = W,
        h: Int = H,
    ): YuvFrame {
        val y = ByteArray(w * h) { 180.toByte() }
        val u = ByteArray((w / 2) * (h / 2)) { 100.toByte() }
        val v = ByteArray((w / 2) * (h / 2)) { 150.toByte() }
        return YuvFrame(
            y = YuvPlane(ByteBuffer.wrap(y), w, 1),
            u = YuvPlane(ByteBuffer.wrap(u), w / 2, 1),
            v = YuvPlane(ByteBuffer.wrap(v), w / 2, 1),
            left = 0,
            top = 0,
            right = w,
            bottom = h,
        )
    }

    private fun shortYFrame(
        w: Int = W,
        h: Int = H,
    ): YuvFrame =
        YuvFrame(
            y = YuvPlane(ByteBuffer.allocate(16), w, 1),
            u = YuvPlane(ByteBuffer.allocate((w / 2) * (h / 2)), w / 2, 1),
            v = YuvPlane(ByteBuffer.allocate((w / 2) * (h / 2)), w / 2, 1),
            left = 0,
            top = 0,
            right = w,
            bottom = h,
        )

    private fun isFull(read: RecordedRead) = read.left == 0 && read.top == 0 && read.right == W && read.bottom == H

    @Test
    fun `reads the ROI of the faces fitted on the last analysed frame, maps peaks and thumbnail back, and falls back periodically`() {
        assertEquals(15, ContinuousScanPipeline.FULL_FRAME_INTERVAL)
        val face = facePeaks(originX = 240.0, originY = 160.0, pitch = 40.0)
        val detector = RegionAwareDetector(exposeModelInput = true) { _, _ -> face }
        val pipeline =
            ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { true }), fullFrameInterval = 4)
        val frame = solidFrame()

        val results = (0..9).map { i -> pipeline.processFrame(i, frame, rotationDegrees = 0, viewWidth = W, viewHeight = H) }

        // Frame 0 (full) fits the face; with fullFrameInterval=4, 3 cropped reads (1, 2, 3) are followed by a periodic
        // full-frame read (4), then 3 cropped reads (5, 6, 7), a periodic full-frame read (8), and a cropped one (9).
        val expectedFull = setOf(0, 4, 8)
        for (i in 0..9) {
            val read = detector.reads[i]
            if (i in expectedFull) {
                assertTrue(isFull(read), "frame $i should read full frame, got $read")
                assertEquals(0, results[i].detection.inputOriginX)
                assertEquals(0, results[i].detection.inputOriginY)
            } else {
                assertEquals(read.width, read.height, "frame $i ROI should be square: $read")
                assertTrue(read.width < W && read.height < H, "frame $i ROI should be smaller than full frame: $read")
                assertEquals(read.left, results[i].detection.inputOriginX)
                assertEquals(read.top, results[i].detection.inputOriginY)
                // Model-input thumbnail reports the actual square ROI resized dimensions (256x256) and aligned peaks.
                val thumb = checkNotNull(results[i].overlay?.thumbnail)
                assertTrue(thumb.info.startsWith("input=256x256 crop=${read.width}x${read.height}"), thumb.info)
                assertTrue(thumb.peaks.all { it.x in 0.0..256.0 && it.y in 0.0..256.0 })
            }
            // Full-frame scaled spacing is pitch * 256 / 640 = 40 * 256 / 640 = 16.0 px regardless of ROI crop.
            val spacing = assertNotNullAndReturn(results[i].cubeSpacingPx)
            assertEquals(16.0, spacing, 0.25, "frame $i cubeSpacingPx")
        }

        // Small cube (< 12.0 px): pitch 25 px on 640x480 -> 25 * 256 / 640 = 10.0 px.
        val smallFace = facePeaks(originX = 260.0, originY = 180.0, pitch = 25.0)
        val smallPipeline =
            ContinuousScanPipeline(
                RegionAwareDetector {
                    _,
                    _,
                    ->
                    smallFace
                },
                timings = null,
                probe = QuickScanDebugProbe(debugView = { false }),
            )
        val smallResult = smallPipeline.processFrame(0, frame, 0, W, H)
        assertEquals(10.0, assertNotNullAndReturn(smallResult.cubeSpacingPx), 0.25)

        // fullFrameInterval <= 1 always reads full frame.
        val alwaysFullDetector = RegionAwareDetector { _, _ -> face }
        val alwaysFull =
            ContinuousScanPipeline(
                alwaysFullDetector,
                timings = null,
                probe = QuickScanDebugProbe(debugView = { false }),
                fullFrameInterval = 1,
            )
        repeat(5) { i -> alwaysFull.processFrame(i, frame, 0, W, H) }
        assertTrue(alwaysFullDetector.reads.all(::isFull))
    }

    @Test
    fun `falls back to full frame on rotation or crop geometry change and resets periodic cadence after fallback`() {
        val face = facePeaks(originX = 240.0, originY = 160.0, pitch = 40.0)
        val detector = RegionAwareDetector { _, _ -> face }
        val pipeline =
            ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }), fullFrameInterval = 4)
        val frame = solidFrame()
        val shiftedCrop =
            YuvFrame(
                y = frame.y,
                u = frame.u,
                v = frame.v,
                left = 20,
                top = 10,
                right = W,
                bottom = H,
            )

        // Frame 0 full (fits the face), frames 1-2 ROI (croppedSinceFullFrame = 2).
        pipeline.processFrame(0, frame, 0, W, H)
        pipeline.processFrame(1, frame, 0, W, H)
        pipeline.processFrame(2, frame, 0, W, H)
        assertTrue(isFull(detector.reads[0]), "frame 0 full")
        assertTrue(!isFull(detector.reads[1]), "frame 1 ROI")
        assertTrue(!isFull(detector.reads[2]), "frame 2 ROI")

        // Rotation changes 0 -> 180 after a frame with a fitted face: must fall back to full frame and reset cadence.
        pipeline.processFrame(3, frame, 180, W, H)
        assertTrue(isFull(detector.reads[3]), "frame 3 falls back to full frame on rotation change")

        // Crop origin changes (left=20, top=10) at rotation 180: must read full shifted crop.
        pipeline.processFrame(4, shiftedCrop, 180, W, H)
        assertEquals(RecordedRead(20, 10, W, H), detector.reads[4])

        // Back to original geometry (rot=0, full frame): falls back to full frame, resetting croppedSinceFullFrame=0,
        // so the next 3 frames (6, 7, 8) stay cropped before periodic full-frame on frame 9.
        pipeline.processFrame(5, frame, 0, W, H)
        assertTrue(isFull(detector.reads[5]), "frame 5 falls back on geometry change")
        pipeline.processFrame(6, frame, 0, W, H)
        pipeline.processFrame(7, frame, 0, W, H)
        pipeline.processFrame(8, frame, 0, W, H)
        pipeline.processFrame(9, frame, 0, W, H)
        assertTrue(!isFull(detector.reads[6]), "frame 6 ROI (cadence reset by fallback)")
        assertTrue(!isFull(detector.reads[7]), "frame 7 ROI")
        assertTrue(!isFull(detector.reads[8]), "frame 8 ROI")
        assertTrue(isFull(detector.reads[9]), "frame 9 periodic full frame after 3 cropped reads")
    }

    @Test
    fun `falls back to full frame when no face was fitted on the last frame and after reset`() {
        val face = facePeaks(originX = 240.0, originY = 160.0, pitch = 40.0)
        // Frames 0..2 see face (frames 1 and 2 use its ROI), frame 3 sees nothing, frame 4 sees face again.
        val detector =
            RegionAwareDetector { idx, _ ->
                if (idx == 3) emptyList() else face
            }
        val pipeline =
            ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }), fullFrameInterval = 15)
        val frame = solidFrame()

        val f0 = pipeline.processFrame(0, frame, 0, W, H)
        val f1 = pipeline.processFrame(1, frame, 0, W, H)
        val f2 = pipeline.processFrame(2, frame, 0, W, H)
        val f3 = pipeline.processFrame(3, frame, 0, W, H)
        val f4 = pipeline.processFrame(4, frame, 0, W, H)

        assertTrue(isFull(detector.reads[0]), "frame 0 full")
        assertTrue(!isFull(detector.reads[1]), "frame 1 ROI (face fitted on frame 0)")
        assertTrue(!isFull(detector.reads[2]), "frame 2 ROI")
        assertTrue(!isFull(detector.reads[3]), "frame 3 ROI (loses face)")
        assertTrue(f3.fittedFaces.isEmpty())
        assertNull(f3.cubeSpacingPx)
        assertTrue(isFull(detector.reads[4]), "frame 4 falls back to full frame after a frame with no fitted face")
        assertNotNull(f0.cubeSpacingPx)
        assertNotNull(f1.cubeSpacingPx)
        assertNotNull(f2.cubeSpacingPx)
        assertNotNull(f4.cubeSpacingPx)

        // Frame 4 fitted the face again, so frame 5 is cropped; then reset() clears ROI state and the next frame reads
        // the full frame.
        assertEquals(1, f4.fittedFaces.size)
        pipeline.processFrame(5, frame, 0, W, H)
        assertTrue(!isFull(detector.reads[5]), "frame 5 ROI")
        pipeline.reset()
        pipeline.processFrame(6, frame, 0, W, H)
        assertTrue(isFull(detector.reads[6]), "frame after reset reads full frame")
    }

    @Test
    fun `falls back to full frame when a cropped read fits fewer faces than the last full-frame read`() {
        // Two faces separated horizontally, both fitted on frame 0.
        val faceA = facePeaks(originX = 180.0, originY = 160.0, pitch = 40.0)
        val faceB = facePeaks(originX = 304.0, originY = 160.0, pitch = 40.0)
        // Call 0 (full frame): 2 faces. Call 1 (ROI): 2 faces. Call 2 (ROI): only 1 face -> triggers fallback on call 3.
        var dropFaceBOnCall = -1
        val detector =
            RegionAwareDetector { idx, _ ->
                if (idx == dropFaceBOnCall) faceA else faceA + faceB
            }
        val pipeline =
            ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }), fullFrameInterval = 15)
        val frame = solidFrame()

        val r0 = pipeline.processFrame(0, frame, 0, W, H)
        assertEquals(2, r0.fittedFaces.size)
        assertTrue(isFull(detector.reads[0]), "frame 0 full")

        // Advance to the first cropped read (the frame after both faces were fitted), a ROI covering both.
        var nextIdx = 1
        while (pipeline.processFrame(nextIdx, frame, 0, W, H).let { isFull(detector.reads[nextIdx]) }) {
            nextIdx++
            assertTrue(nextIdx < 5, "expected ROI read within first few frames")
        }
        // detector.reads[nextIdx] was a cropped ROI that fitted 2 faces.
        assertTrue(!isFull(detector.reads[nextIdx]), "frame $nextIdx should be ROI")

        // On the next cropped ROI read, drop faceB so only 1 face (< 2) is fitted.
        val dropIdx = nextIdx + 1
        dropFaceBOnCall = dropIdx
        val dropped = pipeline.processFrame(dropIdx, frame, 0, W, H)
        assertTrue(!isFull(detector.reads[dropIdx]), "frame $dropIdx should still be ROI")
        assertEquals(1, dropped.fittedFaces.size)

        // The very next analysed frame must fall back to the full upright frame.
        val fallbackIdx = dropIdx + 1
        val recovered = pipeline.processFrame(fallbackIdx, frame, 0, W, H)
        assertTrue(
            isFull(detector.reads[fallbackIdx]),
            "frame $fallbackIdx must fall back to full frame after cropped read fitted fewer faces",
        )
        assertEquals(2, recovered.fittedFaces.size)

        // Subsequent frame returns to ROI.
        val afterIdx = fallbackIdx + 1
        pipeline.processFrame(afterIdx, frame, 0, W, H)
        assertTrue(!isFull(detector.reads[afterIdx]), "frame $afterIdx returns to ROI")
    }

    @Test
    fun `skipped frames neither advance the periodic counter nor reset ROI state`() {
        val face = facePeaks(originX = 240.0, originY = 160.0, pitch = 40.0)
        // Calls 0-1: good (analysed 0 full, analysed 1 cropped). Call 2: detector SKIPPED. Call 3: sampler throws.
        val detector =
            RegionAwareDetector { idx, _ ->
                if (idx == 2) null else face
            }
        val pipeline =
            ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }), fullFrameInterval = 4)
        val good = solidFrame()
        val badSampler = shortYFrame()

        // Analysed 0 -> full frame; analysed 1 -> cropped (croppedSinceFullFrame = 1).
        pipeline.processFrame(0, good, 0, W, H)
        pipeline.processFrame(1, good, 0, W, H)
        // Detector skipped -> does not advance croppedSinceFullFrame or clear ROI.
        val skippedDet = pipeline.processFrame(2, good, 0, W, H)
        assertTrue(skippedDet.skipped)
        assertNull(skippedDet.cubeSpacingPx)
        // Sampler throws -> does not advance croppedSinceFullFrame or clear ROI.
        val skippedSampler = pipeline.processFrame(3, badSampler, 0, W, H)
        assertTrue(skippedSampler.skipped)
        assertNull(skippedSampler.cubeSpacingPx)
        // 2 more cropped reads (croppedSinceFullFrame = 2, 3), then the periodic full frame (fullFrameInterval = 4), then
        // cropped again.
        pipeline.processFrame(4, good, 0, W, H)
        pipeline.processFrame(5, good, 0, W, H)
        pipeline.processFrame(6, good, 0, W, H)
        pipeline.processFrame(7, good, 0, W, H)

        assertTrue(isFull(detector.reads[0]), "analysed 0: full")
        assertTrue(!isFull(detector.reads[1]), "cropped 1: ROI")
        assertTrue(!isFull(detector.reads[2]), "skipped detector call still saw ROI")
        assertTrue(!isFull(detector.reads[3]), "skipped sampler call still saw ROI")
        assertTrue(!isFull(detector.reads[4]), "cropped 2: ROI")
        assertTrue(!isFull(detector.reads[5]), "cropped 3: ROI")
        assertTrue(isFull(detector.reads[6]), "periodic full frame after 3 cropped reads: the skipped frames did not count")
        assertTrue(!isFull(detector.reads[7]), "cropped again after the periodic full frame")
    }

    /**
     * Story 10.40: the reader tracks nothing, so the region the detector is handed is that of the faces fitted on the last
     * analysed frame: centred on them, holding them, and moving with the cube.
     */
    @Test
    fun `the region read is that of the faces fitted on the last analysed frame and follows them as the cube moves`() {
        // The face moves 12 px to the right on every call; call 3 is a frame the detector could not read.
        val detector =
            RegionAwareDetector { idx, _ ->
                if (idx == 3) null else facePeaks(originX = 200.0 + idx * 12.0, originY = 160.0, pitch = 40.0)
            }
        val pipeline =
            ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }), fullFrameInterval = 15)
        val frame = solidFrame()

        val results = (0..6).map { i -> pipeline.processFrame(i, frame, rotationDegrees = 0, viewWidth = W, viewHeight = H) }

        assertTrue(isFull(detector.reads[0]), "frame 0 full")
        var lastAnalysed = results[0]
        for (i in 1..6) {
            val read = detector.reads[i]
            assertTrue(!isFull(read), "frame $i ROI, got $read")
            val corners = lastAnalysed.fittedFaces.single().let { it.quad.corners }
            val centreX = (corners.minOf { it.x } + corners.maxOf { it.x }) / 2.0
            val centreY = (corners.minOf { it.y } + corners.maxOf { it.y }) / 2.0
            assertEquals(centreX, (read.left + read.right) / 2.0, 1.0, "frame $i ROI centre x: $read")
            assertEquals(centreY, (read.top + read.bottom) / 2.0, 1.0, "frame $i ROI centre y: $read")
            assertTrue(
                corners.all { it.x >= read.left && it.x <= read.right && it.y >= read.top && it.y <= read.bottom },
                "frame $i ROI holds the last fitted face: $read",
            )
            assertEquals(i == 3, results[i].skipped, "frame $i skipped")
            // A skipped frame fits nothing and changes nothing: the next read is still around the face of frame 2.
            if (!results[i].skipped) {
                assertEquals(1, results[i].fittedFaces.size, "frame $i fitted faces")
                lastAnalysed = results[i]
            }
        }
        assertEquals(detector.reads[3], detector.reads[4], "the frame after a skipped one reads the same region")
        // The face moved 12 px a frame, and the region with it: frame 6 reads around frame 5's face, frame 4 around frame 2's.
        assertEquals(12, detector.reads[2].left - detector.reads[1].left)
        assertEquals(36, detector.reads[6].left - detector.reads[4].left)
        assertEquals(detector.reads[1].top, detector.reads[6].top)
    }

    @Test
    fun `crops after a frame with fitted faces, reads the periodic full frame, and a full frame after reset`() {
        val face = facePeaks(originX = 240.0, originY = 160.0, pitch = 40.0)
        val detector = RegionAwareDetector { _, _ -> face }
        val pipeline =
            ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }), fullFrameInterval = 4)
        val frame = solidFrame()

        val results = (0..8).map { i -> pipeline.processFrame(i, frame, rotationDegrees = 0, viewWidth = W, viewHeight = H) }

        // Frame 0 (full) fits the face; 3 cropped reads (1, 2, 3), the periodic full frame (4), 3 cropped (5, 6, 7), full (8).
        val expectedFull = setOf(0, 4, 8)
        for (i in 0..8) {
            val read = detector.reads[i]
            assertEquals(1, results[i].fittedFaces.size, "frame $i fitted faces")
            if (i in expectedFull) {
                assertTrue(isFull(read), "frame $i should read full frame, got $read")
            } else {
                assertEquals(read.width, read.height, "frame $i ROI should be square: $read")
                assertTrue(read.width < W && read.height < H, "frame $i ROI should be smaller than full frame: $read")
                assertEquals(read.left, results[i].detection.inputOriginX)
                assertEquals(read.top, results[i].detection.inputOriginY)
            }
        }

        // reset() forgets the fitted faces: the next frame reads the full frame, and the one after is cropped again.
        pipeline.processFrame(9, frame, 0, W, H)
        assertTrue(!isFull(detector.reads[9]), "frame 9 ROI")
        pipeline.reset()
        pipeline.processFrame(10, frame, 0, W, H)
        assertTrue(isFull(detector.reads[10]), "frame after reset reads full frame")
        pipeline.processFrame(11, frame, 0, W, H)
        assertTrue(!isFull(detector.reads[11]), "frame 11 ROI")
    }

    private fun <T> assertNotNullAndReturn(value: T?): T {
        assertNotNull(value)
        return value!!
    }

    private companion object {
        const val W = 640
        const val H = 480
    }
}
