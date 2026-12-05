package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.CubeRegion
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.app.camera.debugview.QuickScanDebugProbe
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer

/**
 * GH #477: the pipeline's cube region (this frame's fitted faces, in analysis-buffer pixels, at any sensor rotation) and
 * its colour hold (observations tracking-only).
 */
class ContinuousScanPipelineCubeRegionTest {
    /**
     * Stub detector: the buffer points of [faces] as upright peaks of the frame it is handed, at the frame's rotation. The
     * inverse of [StickerCenterModelTransform.uprightToFrame], written out so the test checks the mapping independently.
     */
    private class BufferPointDetector(
        var points: List<Point2D>,
    ) : StickerCenterDetector {
        override val unavailable = false
        var skip = false

        override fun detect(
            frame: YuvFrame,
            rotationDegrees: Int,
            viewWidth: Int,
            viewHeight: Int,
        ): StickerCenterDetection {
            if (skip) return StickerCenterDetection.SKIPPED
            val (uprightW, uprightH) = StickerCenterModelTransform.uprightDimensions(frame.width, frame.height, rotationDegrees)
            val peaks =
                points.mapNotNull { p ->
                    val (ux, uy) =
                        when (rotationDegrees) {
                            90 -> (frame.bottom - p.y) to (p.x - frame.left)
                            180 -> (frame.right - p.x) to (frame.bottom - p.y)
                            270 -> (p.y - frame.top) to (frame.right - p.x)
                            else -> (p.x - frame.left) to (p.y - frame.top)
                        }
                    if (ux < 0.0 || uy < 0.0 || ux >= uprightW || uy >= uprightH) {
                        null
                    } else {
                        StickerCenterPeak(ux, uy, 0.95f, 0.0, 0.0)
                    }
                }
            return StickerCenterDetection(peaks, uprightW, uprightH)
        }
    }

    private class RecordingTap : ContinuousFrameTap {
        val observations = mutableListOf<List<QuadObservation>>()

        override fun modelInputBuffer(frameIndex: Int): ByteArray? = null

        override fun onFrame(
            frameIndex: Int,
            observations: List<QuadObservation>,
            snapshot: ContinuousScanSnapshot,
            detection: StickerCenterDetection,
            modelInputFilled: Boolean,
            frameIntervalMs: Long?,
            preview: SessionInputRegion?,
        ) {
            this.observations += observations
        }

        override fun onSkippedFrame(frameIndex: Int) = Unit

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
        ) = Unit
    }

    /** A front-on 3×3 face whose outer corner is ([left], [top]) in buffer pixels. */
    private fun face(
        left: Double,
        top: Double,
        pitch: Double = PITCH,
    ): List<Point2D> = (0..2).flatMap { r -> (0..2).map { c -> Point2D(left + (c + 0.5) * pitch, top + (r + 0.5) * pitch) } }

    private fun solidFrame(luma: Int = 180) =
        YuvFrame(
            y = YuvPlane(ByteBuffer.wrap(ByteArray(W * H) { luma.toByte() }), W, 1),
            u = YuvPlane(ByteBuffer.wrap(ByteArray(W / 2 * (H / 2)) { 100 }), W / 2, 1),
            v = YuvPlane(ByteBuffer.wrap(ByteArray(W / 2 * (H / 2)) { 150.toByte() }), W / 2, 1),
            left = 0,
            top = 0,
            right = W,
            bottom = H,
        )

    private fun pipeline(detector: StickerCenterDetector) =
        ContinuousScanPipeline(detector, timings = null, probe = QuickScanDebugProbe(debugView = { false }), fullFrameInterval = 1)

    private fun assertRegion(
        expected: CubeRegion,
        actual: CubeRegion?,
        context: String,
    ) {
        val region = checkNotNull(actual) { context }
        assertEquals(expected.left, region.left, TOLERANCE, "$context left $region")
        assertEquals(expected.top, region.top, TOLERANCE, "$context top $region")
        assertEquals(expected.right, region.right, TOLERANCE, "$context right $region")
        assertEquals(expected.bottom, region.bottom, TOLERANCE, "$context bottom $region")
    }

    @Test
    fun `the region is the fitted face in buffer pixels at each of the four rotations`() {
        for (rotation in listOf(0, 90, 180, 270)) {
            // Off-centre, so a wrong rotation puts the box elsewhere.
            val pipeline = pipeline(BufferPointDetector(face(340.0, 90.0)))
            val result = pipeline.processFrame(0, solidFrame(), rotation)
            assertEquals(1, result.fittedFaces.size, "rotation $rotation")
            assertRegion(CubeRegion(340.0, 90.0, 460.0, 210.0), result.cubeRegion, "rotation $rotation")
        }
    }

    @Test
    fun `two faces give one box around both`() {
        val pipeline = pipeline(BufferPointDetector(face(100.0, 100.0) + face(340.0, 200.0)))
        val result = pipeline.processFrame(0, solidFrame(), 90)
        assertEquals(2, result.fittedFaces.size)
        assertRegion(CubeRegion(100.0, 100.0, 460.0, 320.0), result.cubeRegion, "two faces")
    }

    @Test
    fun `a face crossing the frame edge is clamped to the frame`() {
        // The sticker centres are inside; the face's outer edge is 8 px left of the buffer.
        val pipeline = pipeline(BufferPointDetector(face(-8.0, 150.0)))
        val result = pipeline.processFrame(0, solidFrame(), 0)
        assertEquals(1, result.fittedFaces.size)
        assertRegion(CubeRegion(0.0, 150.0, 112.0, 270.0), result.cubeRegion, "clamped")
        assertEquals(0.0, checkNotNull(result.cubeRegion).left, 0.0)
    }

    @Test
    fun `no fitted face and a skipped frame give no region`() {
        val detector = BufferPointDetector(face(340.0, 90.0))
        val pipeline = pipeline(detector)
        assertNotNull(pipeline.processFrame(0, solidFrame(), 0).cubeRegion)
        detector.points = emptyList()
        val empty = pipeline.processFrame(1, solidFrame(), 0)
        assertNull(empty.cubeRegion)
        detector.skip = true
        val skipped = pipeline.processFrame(2, solidFrame(), 0)
        assertTrue(skipped.skipped)
        assertNull(skipped.cubeRegion)
    }

    @Test
    fun `held colour makes every observation tracking-only, still gives the region, and ends with the hold`() {
        val pipeline = pipeline(BufferPointDetector(face(100.0, 100.0) + face(340.0, 200.0)))
        val tap = RecordingTap()
        val engine = PipelineEngine(pipeline)
        engine.record(tap)

        engine.holdColor(true)
        repeat(3) {
            val held = engine.processFrame(solidFrame(), 0, 0, 0)
            assertNotNull(held.cubeRegion, "the region comes from the fits, with no quad tracked yet")
            assertTrue(held.snapshot.trackedQuads.isEmpty())
        }
        assertEquals(3, tap.observations.size)
        for (frame in tap.observations) {
            assertEquals(2, frame.size)
            assertTrue(frame.all { it.trackingOnly && it.cellQualities.all { q -> q == 0.0 } })
        }

        engine.holdColor(false)
        val released = engine.processFrame(solidFrame(), 0, 0, 0)
        assertTrue(tap.observations.last().none { it.trackingOnly })
        assertTrue(released.snapshot.trackedQuads.isNotEmpty())
    }

    @Test
    fun `held colour adds nothing to a face already tracked, which stays tracked`() {
        val pipeline = pipeline(BufferPointDetector(face(100.0, 100.0) + face(340.0, 200.0)))
        pipeline.processFrame(0, solidFrame(), 0)
        pipeline.processFrame(1, solidFrame(), 0)
        val before = pipeline.exportHandoff().faces
        assertTrue(before.isNotEmpty())
        pipeline.colorHeld = true
        // Much darker frames: were they to count, the faces' colours would move.
        repeat(8) {
            val held = pipeline.processFrame(2 + it, solidFrame(luma = 60), 0)
            assertTrue(held.snapshot.trackedQuads.isNotEmpty())
        }
        assertEquals(before, pipeline.exportHandoff().faces)
        pipeline.colorHeld = false
        repeat(8) { pipeline.processFrame(10 + it, solidFrame(luma = 60), 0) }
        assertNotEquals(before, pipeline.exportHandoff().faces)
    }

    private companion object {
        const val W = 640
        const val H = 480
        const val PITCH = 40.0
        const val TOLERANCE = 3.0
    }
}
