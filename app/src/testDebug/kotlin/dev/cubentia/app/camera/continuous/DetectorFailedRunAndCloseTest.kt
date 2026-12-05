package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.StickerCenterDetection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.nio.ByteBuffer
import java.util.Optional
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * PO decisions of 2026-12-03: a run of [LiteRtStickerCenterDetector.FAILED_FRAMES_LIMIT] failed frames makes the detector
 * unavailable (GH #390), and the engines' use of it closes and reopens the model session (GH #404).
 */
class DetectorFailedRunAndCloseTest {
    private val valid = makeBlankYuv(64, 48)

    /** Fails conversion inside `detect`. */
    private val short = makeBlankYuv(64, 48).apply { y.buffer.limit(1) }

    private val limit = LiteRtStickerCenterDetector.FAILED_FRAMES_LIMIT

    @Test
    fun `29 failed frames then a good one start the count again`() {
        val session = CountingStickerCenterSession()
        val pipeline = ContinuousScanPipeline(session.detector)
        var index = 0
        repeat(2) {
            repeat(limit - 1) { pipeline.processFrame(index++, short, 0) }
            assertFalse(pipeline.detectorUnavailable)
            pipeline.processFrame(index++, valid, 0)
        }
        repeat(limit - 1) { pipeline.processFrame(index++, short, 0) }
        assertFalse(pipeline.detectorUnavailable)
        assertEquals(0, session.closes)
        assertEquals(3 * (limit - 1), session.detector.failedFrames)
    }

    @Test
    fun `the 30th failed frame in a row, of any kind, closes the session until the next scan`() {
        assertEquals(30, limit)
        var fillable = true
        var closes = 0
        var runs = 0
        val detector =
            LiteRtStickerCenterDetector(
                loadModel = { ByteBuffer.allocateDirect(16) },
                openSession = {
                    object : StickerCenterInferenceSession {
                        override fun run(
                            input: ByteBuffer,
                            output: ByteBuffer,
                        ) {
                            runs++
                        }

                        override fun close() {
                            closes++
                        }
                    }
                },
                fillYuvInput = { frame, rotation, output, scratch ->
                    if (fillable) StickerCenterModelTransform.fillYuvInput(frame, rotation, output, scratch) else null
                },
            )
        detector.detect(valid, 0)
        repeat(limit - 1) { i ->
            when (i % 3) {
                // Conversion throws, the fill gives nothing, and a frame fails outside the detector (convert or sample).
                0 -> {
                    assertEquals(StickerCenterDetection.SKIPPED, detector.detect(short, 0))
                }

                1 -> {
                    fillable = false
                    assertEquals(StickerCenterDetection.SKIPPED, detector.detect(valid, 0))
                    fillable = true
                }

                else -> {
                    detector.countFailedFrame()
                }
            }
            assertFalse(detector.unavailable, "after ${i + 1}")
        }
        detector.countFailedFrame()
        assertTrue(detector.unavailable)
        assertEquals(1, closes)
        // No retry within this scan: not on a good frame or a good-frame signal.
        assertEquals(StickerCenterDetection.EMPTY, detector.detect(valid, 0))
        detector.countGoodFrame()
        assertTrue(detector.unavailable)
        assertEquals(StickerCenterDetection.EMPTY, detector.detect(valid, 0))
        assertEquals(1, runs)
        assertEquals(1, closes)
        // The next scan tries again, on a new session (PO decision 2026-12-03).
        detector.retain()
        assertFalse(detector.unavailable)
        detector.detect(valid, 0)
        assertEquals(2, runs)
        assertEquals(1, closes)
    }

    @Test
    fun `the next scan after a failed run gets a new session and a new run of 30`() {
        val session = CountingStickerCenterSession()
        val factory = ContinuousScanEngineModule.factory(session.detector, Optional.empty())
        // Closed first, and also opened before the old screen has closed its engine.
        listOf(true, false).forEach { closedFirst ->
            val old = factory.create()
            old.processFrame(valid, 0, 0, 0)
            repeat(limit) { old.countFailedFrame() }
            assertTrue(old.detectorUnavailable)
            old.processFrame(valid, 0, 0, 0)
            assertTrue(old.detectorUnavailable, "within that scan")
            val opened = session.opens
            if (closedFirst) old.close()
            val next = factory.create()
            if (!closedFirst) old.close()
            assertFalse(next.detectorUnavailable)
            next.processFrame(valid, 0, 0, 0)
            assertEquals(opened + 1, session.opens)
            repeat(limit - 1) { next.countFailedFrame() }
            assertFalse(next.detectorUnavailable)
            next.countFailedFrame()
            assertTrue(next.detectorUnavailable)
            next.close()
        }
    }

    @Test
    fun `a scan opened before the last engine closed does not inherit its run of failed frames`() {
        val factory = ContinuousScanEngineModule.factory(CountingStickerCenterSession().detector, Optional.empty())
        val old = factory.create()
        repeat(limit - 1) { old.countFailedFrame() }
        val next = factory.create()
        old.close()
        repeat(limit - 1) { next.countFailedFrame() }
        assertFalse(next.detectorUnavailable)
        next.countFailedFrame()
        assertTrue(next.detectorUnavailable)
    }

    @Test
    fun `a load failure in the scan after a failed run latches`() {
        var loads = 0
        val detector =
            LiteRtStickerCenterDetector {
                loads++
                throw FileNotFoundException(StickerCenterModelContract.MODEL_ASSET)
            }
        val factory = ContinuousScanEngineModule.factory(detector, Optional.empty())
        val first = factory.create()
        // Every frame fails before the detector, so the model is first loaded in the next scan.
        repeat(limit) { first.countFailedFrame() }
        first.close()
        val second = factory.create()
        assertFalse(second.detectorUnavailable)
        second.processFrame(valid, 0, 0, 0)
        assertTrue(second.detectorUnavailable)
        second.close()
        assertTrue(factory.create().detectorUnavailable)
        assertEquals(1, loads)
    }

    @Test
    fun `an inference failure latch outlives the next scan`() {
        var opens = 0
        val detector =
            LiteRtStickerCenterDetector(
                loadModel = { ByteBuffer.allocateDirect(16) },
                openSession = {
                    opens++
                    object : StickerCenterInferenceSession {
                        override fun run(
                            input: ByteBuffer,
                            output: ByteBuffer,
                        ) = error("inference")

                        override fun close() = Unit
                    }
                },
            )
        val factory = ContinuousScanEngineModule.factory(detector, Optional.empty())
        val engine = factory.create()
        engine.processFrame(valid, 0, 0, 0)
        assertTrue(engine.detectorUnavailable)
        engine.close()
        assertTrue(factory.create().detectorUnavailable)
        assertEquals(1, opens)
    }

    @Test
    fun `frames that all fail before the detector make it unavailable without ever loading the model`() {
        var loads = 0
        val detector =
            LiteRtStickerCenterDetector {
                loads++
                ByteBuffer.allocateDirect(16)
            }
        val engine = ContinuousScanEngineModule.factory(detector, Optional.empty()).create()
        repeat(limit - 1) { engine.countFailedFrame() }
        assertFalse(engine.detectorUnavailable)
        engine.countFailedFrame()
        assertTrue(engine.detectorUnavailable)
        assertEquals(0, loads)
    }

    @Test
    fun `sample failures after successful inference are consecutive failures`() {
        val session = CountingStickerCenterSession()
        val detector = session.detector
        // As the pipeline does on a frame it cannot sample (GH #397): detect succeeds, then the failure is counted.
        repeat(limit) {
            assertFalse(detector.unavailable)
            detector.detect(valid, 0)
            detector.countFailedFrame()
        }
        assertTrue(detector.unavailable)
        assertEquals(limit, session.runs)
        assertEquals(1, session.closes)
    }

    @Test
    fun `the last engine's close closes the session and the next engine opens a new one`() {
        val session = CountingStickerCenterSession()
        val factory = ContinuousScanEngineModule.factory(session.detector, Optional.empty())
        val first = factory.create()
        val second = factory.create()
        first.processFrame(valid, 0, 0, 0)
        assertEquals(1, session.opens)

        first.close()
        first.close()
        assertEquals(0, session.closes, "the second engine still uses the detector")
        assertFalse(second.detectorUnavailable)
        second.processFrame(valid, 0, 0, 0)
        assertEquals(2, session.runs)

        second.close()
        assertEquals(1, session.closes)
        assertTrue(session.detector.unavailable)
        // A frame left over from the closed scan reads nothing and opens nothing.
        second.processFrame(valid, 0, 0, 0)
        assertEquals(2, session.runs)
        assertEquals(1, session.opens)

        val next = factory.create()
        assertFalse(next.detectorUnavailable)
        assertEquals(1, session.opens, "the session reopens lazily")
        next.processFrame(valid, 0, 0, 0)
        assertEquals(2, session.opens)
        assertEquals(3, session.runs)
        next.close()
        assertEquals(2, session.closes)
    }

    @Test
    fun `a reopened detector starts a new run of failed frames`() {
        val detector = CountingStickerCenterSession().detector
        val factory = ContinuousScanEngineModule.factory(detector, Optional.empty())
        val first = factory.create()
        repeat(limit - 1) { first.countFailedFrame() }
        first.close()

        val next = factory.create()
        next.countFailedFrame()
        assertFalse(next.detectorUnavailable)
        repeat(limit - 2) { next.countFailedFrame() }
        assertFalse(next.detectorUnavailable)
        next.countFailedFrame()
        assertTrue(next.detectorUnavailable)
    }

    @Test
    fun `a load failure latch outlives a close`() {
        var loads = 0
        val detector =
            LiteRtStickerCenterDetector {
                loads++
                throw FileNotFoundException(StickerCenterModelContract.MODEL_ASSET)
            }
        val factory = ContinuousScanEngineModule.factory(detector, Optional.empty())
        val engine = factory.create()
        engine.processFrame(valid, 0, 0, 0)
        engine.close()
        assertTrue(factory.create().detectorUnavailable)
        assertEquals(1, loads)
    }

    @Test
    fun `a release waits for the frame being inferred`() {
        val running = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val events = java.util.concurrent.CopyOnWriteArrayList<String>()
        val detector =
            LiteRtStickerCenterDetector(
                loadModel = { ByteBuffer.allocateDirect(16) },
                openSession = {
                    object : StickerCenterInferenceSession {
                        override fun run(
                            input: ByteBuffer,
                            output: ByteBuffer,
                        ) {
                            running.countDown()
                            finish.await(10, TimeUnit.SECONDS)
                            events += "ran"
                        }

                        override fun close() {
                            events += "closed"
                        }
                    }
                },
            )
        detector.retain()
        val frame = thread { detector.detect(valid, 0) }
        assertTrue(running.await(10, TimeUnit.SECONDS))
        val release = thread { detector.release() }
        release.join(200)
        assertTrue(release.isAlive)
        finish.countDown()
        frame.join(10_000)
        release.join(10_000)
        assertEquals(listOf("ran", "closed"), events.toList())
    }
}
