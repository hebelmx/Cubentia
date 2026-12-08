package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.CubeRegion
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.app.camera.debugview.QuickScanDebugProbe
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import dev.cubentia.domain.recognition.freeface.FreeFaceStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import kotlin.math.roundToInt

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
        val steps = mutableListOf<FreeFaceStep?>()

        override fun modelInputBuffer(frameIndex: Int): ByteArray? = null

        override fun onFrame(
            frameIndex: Int,
            observations: List<QuadObservation>,
            detection: StickerCenterDetection,
            modelInputFilled: Boolean,
            preview: SessionInputRegion?,
            step: FreeFaceStep?,
            sidesSeen: Int,
        ) {
            this.observations += observations
            steps += step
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

    private fun solidFrame() =
        YuvFrame(
            y = YuvPlane(ByteBuffer.wrap(ByteArray(W * H) { 180.toByte() }), W, 1),
            u = YuvPlane(ByteBuffer.wrap(ByteArray(W / 2 * (H / 2)) { 100 }), W / 2, 1),
            v = YuvPlane(ByteBuffer.wrap(ByteArray(W / 2 * (H / 2)) { 150.toByte() }), W / 2, 1),
            left = 0,
            top = 0,
            right = W,
            bottom = H,
        )

    /** A frame showing [twoFaces] as coloured stickers, which the sampler reads well enough for the reader to count. */
    private fun stickerFrame() =
        YuvFrame(
            y = YuvPlane(ByteBuffer.wrap(STICKERS.y), W, 1),
            u = YuvPlane(ByteBuffer.wrap(STICKERS.u), W / 2, 1),
            v = YuvPlane(ByteBuffer.wrap(STICKERS.v), W / 2, 1),
            left = 0,
            top = 0,
            right = W,
            bottom = H,
        )

    private val twoFaces = FACE_ORIGINS.flatMap { (left, top) -> face(left.toDouble(), top.toDouble()) }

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
        val pipeline = pipeline(BufferPointDetector(twoFaces))
        val tap = RecordingTap()
        val engine = PipelineEngine(pipeline)
        engine.record(tap)

        engine.holdColor(true)
        repeat(3) {
            val held = engine.processFrame(stickerFrame(), 0, 0, 0, sensorTimestampNs = timeNs(it))
            assertNotNull(held.cubeRegion, "the region comes from the fits, while nothing counts for colour")
            assertEquals(2, held.free.facesRead)
            val progress = held.free.progress
            assertTrue(progress.sides.isEmpty())
        }
        assertEquals(3, tap.observations.size)
        for (frame in tap.observations) {
            assertEquals(2, frame.size)
            assertTrue(frame.all { it.trackingOnly && it.cellQualities.all { q -> q == 0.0 } })
        }
        // The reader was given nothing it counts, so it decoded nothing.
        assertEquals(listOf<FreeFaceStep?>(null, null, null), tap.steps)

        engine.holdColor(false)
        val released = engine.processFrame(stickerFrame(), 0, 0, 0, sensorTimestampNs = timeNs(3))
        assertTrue(tap.observations.last().none { it.trackingOnly })
        assertNotNull(released.cubeRegion)
        // The first frame that counts is decoded at once.
        assertNotNull(tap.steps.last())
    }

    @Test
    fun `held colour adds nothing to a scan under way, whose faces go on being read`() {
        val pipeline = pipeline(BufferPointDetector(twoFaces))
        val tap = RecordingTap()
        pipeline.tap = tap
        var index = 0

        // A second apart, so the reader (one decode a second) decodes on every frame that gives it a read it counts.
        fun next() = pipeline.processFrame(index, stickerFrame(), 0, sensorTimestampNs = timeNs(index)).also { index++ }
        val before = (0..2).map { next() }.last()
        assertEquals(listOf(true, true, true), tap.steps.map { it != null })

        pipeline.colorHeld = true
        repeat(8) {
            val held = next()
            assertEquals(2, held.free.facesRead)
            assertNotNull(held.cubeRegion)
            assertSame(before.free.progress, held.free.progress)
        }
        // Eight seconds of held frames: not one decode, so nothing was added to the scan.
        assertEquals(3, tap.steps.count { it != null })
        assertTrue(tap.observations.drop(3).all { frame -> frame.size == 2 && frame.all { it.trackingOnly } })

        pipeline.colorHeld = false
        next()
        assertNotNull(tap.steps.last())
        assertEquals(4, tap.steps.count { it != null })
    }

    private companion object {
        const val W = 640
        const val H = 480
        const val PITCH = 40.0
        const val TOLERANCE = 3.0

        /** The outer corners (left, top) of the two faces the colour-hold tests show. */
        val FACE_ORIGINS = listOf(100 to 100, 340 to 200)

        /** The sensor time of frame [index], one second after the frame before. */
        fun timeNs(index: Int) = (1_000L + index * 1_000L) * 1_000_000L

        class Planes(
            val y: ByteArray,
            val u: ByteArray,
            val v: ByteArray,
        )

        /** [FACE_ORIGINS] as 3×3 grids of distinct colours on a dark background (I420, pixel stride 1), rendered once. */
        val STICKERS: Planes by lazy {
            val colors = List(9) { idx -> Triple(200 - idx * 12, 80 + idx * 12, 120) }
            val cell = PITCH.toInt()

            fun rgbAt(
                x: Int,
                y: Int,
            ): Triple<Int, Int, Int> {
                for ((left, top) in FACE_ORIGINS) {
                    val dx = x - left
                    val dy = y - top
                    if (dx < 0 || dy < 0 || dx >= 3 * cell || dy >= 3 * cell) continue
                    val (ix, iy) = dx % cell to dy % cell
                    if (ix < 2 || iy < 2 || ix >= cell - 2 || iy >= cell - 2) break
                    return colors[dy / cell * 3 + dx / cell]
                }
                return Triple(20, 20, 20)
            }
            val y = ByteArray(W * H)
            val u = ByteArray((W / 2) * (H / 2))
            val v = ByteArray((W / 2) * (H / 2))
            for (py in 0 until H) {
                for (px in 0 until W) {
                    val (r, g, b) = rgbAt(px, py)
                    y[py * W + px] = (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255).toByte()
                    if (py % 2 == 0 && px % 2 == 0) {
                        val uv = (py / 2) * (W / 2) + px / 2
                        u[uv] = (128 - 0.168736 * r - 0.331264 * g + 0.5 * b).roundToInt().coerceIn(0, 255).toByte()
                        v[uv] = (128 + 0.5 * r - 0.418688 * g - 0.081312 * b).roundToInt().coerceIn(0, 255).toByte()
                    }
                }
            }
            Planes(y, u, v)
        }
    }
}
