package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.domain.recognition.continuous.ContinuousFaceletMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test

/**
 * GH #412: verifies that [ContinuousScanPipeline] computes `frameIntervalMs` from monotonic `sensorTimestampNs` on
 * analysed frames only, preserves elapsed time across skipped frames, falls back to `null` on invalid or
 * non-monotonic timestamps, and clears timestamp state on [ContinuousScanPipeline.reset].
 */
@Disabled("GH #412: frame-interval scaling is off (c04caa33) until validated on devices; re-enable with it")
class ContinuousScanPipelineIntervalTest {
    private class ScriptedSkipDetector(
        private val skipCalls: Set<Int> = emptySet(),
    ) : StickerCenterDetector {
        override val unavailable = false
        private var calls = 0

        override fun detect(
            frame: YuvFrame,
            rotationDegrees: Int,
            viewWidth: Int,
            viewHeight: Int,
        ): StickerCenterDetection {
            val idx = calls++
            if (idx in skipCalls) return StickerCenterDetection.SKIPPED
            return StickerCenterDetection(emptyList(), frame.width, frame.height)
        }
    }

    private fun msToNs(ms: Long): Long = ms * 1_000_000L

    @Test
    fun `computes frameIntervalMs from monotonic sensorTimestampNs across analysed frames`() {
        val mapper = ContinuousFaceletMapper()
        val pipeline = ContinuousScanPipeline(ScriptedSkipDetector(), mapper = mapper)
        val yuv = makeBlankYuv(64, 48)

        // First analysed frame has no predecessor -> null.
        pipeline.processFrame(0, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_000L))
        assertNull(mapper.frameIntervalMs)

        // Second frame +67 ms -> 67L.
        pipeline.processFrame(1, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_067L))
        assertEquals(67L, mapper.frameIntervalMs)

        // Third frame +100 ms -> 100L.
        pipeline.processFrame(2, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_167L))
        assertEquals(100L, mapper.frameIntervalMs)
    }

    @Test
    fun `skipped frame leaves lastAnalysedTimestampNs untouched so next analysed frame receives full elapsed interval`() {
        val mapper = ContinuousFaceletMapper()
        val pipeline = ContinuousScanPipeline(ScriptedSkipDetector(skipCalls = setOf(1)), mapper = mapper)
        val yuv = makeBlankYuv(64, 48)

        val f0 = pipeline.processFrame(0, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_000L))
        assertFalse(f0.skipped)
        assertNull(mapper.frameIntervalMs)

        // Skipped frame at t + 70 ms must not advance lastAnalysedTimestampNs or call the mapper.
        val f1 = pipeline.processFrame(1, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_070L))
        assertTrue(f1.skipped)
        assertNull(mapper.frameIntervalMs)

        // Next analysed frame at t + 140 ms must receive 140 ms, not 70 ms.
        val f2 = pipeline.processFrame(2, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_140L))
        assertFalse(f2.skipped)
        assertEquals(140L, mapper.frameIntervalMs)
    }

    @Test
    fun `invalid crop skipped frame does not alter timestamp tracking`() {
        val mapper = ContinuousFaceletMapper()
        val pipeline = ContinuousScanPipeline(ScriptedSkipDetector(), mapper = mapper)
        val yuv = makeBlankYuv(64, 48)
        val badCrop = YuvFrame(yuv.y, yuv.u, yuv.v, left = -1, top = 0, right = 64, bottom = 48)

        pipeline.processFrame(0, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(2_000L))
        assertNull(mapper.frameIntervalMs)

        val skipped = pipeline.processFrame(1, badCrop, rotationDegrees = 0, sensorTimestampNs = msToNs(2_050L))
        assertTrue(skipped.skipped)

        pipeline.processFrame(2, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(2_120L))
        assertEquals(120L, mapper.frameIntervalMs)
    }

    @Test
    fun `invalid or non-monotonic sensorTimestampNs falls back to null and reanchors after invalid timestamps`() {
        val mapper = ContinuousFaceletMapper()
        val pipeline = ContinuousScanPipeline(ScriptedSkipDetector(), mapper = mapper)
        val yuv = makeBlankYuv(64, 48)

        pipeline.processFrame(0, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(5_000L))
        assertNull(mapper.frameIntervalMs)

        pipeline.processFrame(1, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(4_900L))
        assertNull(mapper.frameIntervalMs)

        pipeline.processFrame(2, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(5_080L))
        assertNull(mapper.frameIntervalMs)
        pipeline.processFrame(3, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(5_160L))
        assertEquals(80L, mapper.frameIntervalMs)

        pipeline.processFrame(4, yuv, rotationDegrees = 0, sensorTimestampNs = 0L)
        assertNull(mapper.frameIntervalMs)
        pipeline.processFrame(5, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(5_500L))
        assertNull(mapper.frameIntervalMs)
    }

    @Test
    fun `rounds a large timestamp interval without overflow`() {
        val mapper = ContinuousFaceletMapper()
        val pipeline = ContinuousScanPipeline(ScriptedSkipDetector(), mapper = mapper)
        val yuv = makeBlankYuv(64, 48)

        pipeline.processFrame(0, yuv, rotationDegrees = 0, sensorTimestampNs = 1L)
        pipeline.processFrame(1, yuv, rotationDegrees = 0, sensorTimestampNs = Long.MAX_VALUE)
        assertEquals(9_223_372_036_855L, mapper.frameIntervalMs)
    }

    @Test
    fun `reset clears lastAnalysedTimestampNs so the first frame after reset receives null`() {
        val mapper = ContinuousFaceletMapper()
        val pipeline = ContinuousScanPipeline(ScriptedSkipDetector(), mapper = mapper)
        val yuv = makeBlankYuv(64, 48)

        pipeline.processFrame(0, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_000L))
        pipeline.processFrame(1, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(1_067L))
        assertEquals(67L, mapper.frameIntervalMs)

        pipeline.reset()
        assertNull(mapper.frameIntervalMs)

        pipeline.processFrame(0, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(2_000L))
        assertNull(mapper.frameIntervalMs)
        pipeline.processFrame(1, yuv, rotationDegrees = 0, sensorTimestampNs = msToNs(2_050L))
        assertEquals(50L, mapper.frameIntervalMs)
    }

    @Test
    fun `PipelineEngine forwards sensorTimestampNs to ContinuousScanPipeline`() {
        val mapper = ContinuousFaceletMapper()
        val pipeline = ContinuousScanPipeline(ScriptedSkipDetector(), mapper = mapper)
        val engine = PipelineEngine(pipeline)
        val yuv = makeBlankYuv(64, 48)

        engine.processFrame(yuv, rotationDegrees = 0, viewWidth = 64, viewHeight = 48, sensorTimestampNs = msToNs(3_000L))
        assertNull(mapper.frameIntervalMs)

        engine.processFrame(yuv, rotationDegrees = 0, viewWidth = 64, viewHeight = 48, sensorTimestampNs = msToNs(3_075L))
        assertEquals(75L, mapper.frameIntervalMs)
    }
}
