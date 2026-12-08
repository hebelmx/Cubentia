package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.app.camera.debugview.ContinuousDebugOverlay
import dev.cubentia.app.camera.debugview.DebugPeak
import dev.cubentia.app.camera.debugview.QuickScanDebugProbe
import dev.cubentia.app.camera.debugview.QuickScanDebugView
import dev.cubentia.app.camera.debugview.QuickScanDebugViewModule
import dev.cubentia.app.camera.debugview.overlay
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import dev.cubentia.domain.recognition.freeface.FreeFaceStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.util.Optional

/** Story 10.32: the production engine the module provides, run over a fake detector (route tests fake the engine). */
class ContinuousScanEngineModuleTest {
    private val frame =
        ByteBuffer.allocate(64 * 48).let { y ->
            val uv = ByteBuffer.allocate(32 * 24)
            YuvFrame(y = YuvPlane(y, 64, 1), u = YuvPlane(uv, 32, 1), v = YuvPlane(uv, 32, 1), left = 0, top = 0, right = 64, bottom = 48)
        }

    @Test
    fun `the frame that disables detection preserves the reader's state and new engines see the failure immediately`() {
        var failInference = false
        val session =
            object : StickerCenterInferenceSession {
                override fun run(
                    input: ByteBuffer,
                    output: ByteBuffer,
                ) {
                    check(!failInference)
                }

                override fun close() = Unit
            }
        val detector = LiteRtStickerCenterDetector(loadModel = { ByteBuffer.allocateDirect(1) }, openSession = { session })
        val factory = ContinuousScanEngineModule.factory(detector, Optional.empty())
        val engine = factory.create()
        assertFalse(engine.detectorUnavailable)
        val previous = engine.processFrame(frame, 90, 1080, 1920)
        val exported = engine.export()
        failInference = true
        repeat(2) {
            assertEquals(previous.free, engine.processFrame(frame, 90, 1080, 1920).free)
            assertEquals(exported, engine.export())
            assertTrue(engine.detectorUnavailable)
        }
        assertTrue(factory.create().detectorUnavailable)
    }

    @Test
    fun `over a detector that is already unavailable every engine reports it before any frame and reads no frame`() {
        var detections = 0
        val detector =
            object : StickerCenterDetector {
                override val unavailable = true

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ): StickerCenterDetection {
                    detections++
                    return StickerCenterDetection.EMPTY
                }
            }
        val factory = ContinuousScanEngineModule.factory(detector, Optional.empty())
        val engine = factory.create()
        assertTrue(engine.detectorUnavailable)
        val second = factory.create()
        assertTrue(second.detectorUnavailable)
        val exported = engine.export()
        // A frame handed to the engine all the same is not read: nothing seen, nothing outlined, and the scan as it was.
        val frames = List(3) { engine.processFrame(frame, 90, 1080, 1920) }
        assertTrue(frames.all { !it.analysed && it.viewOverlays.isEmpty() })
        val reads = frames.map { it.free }
        assertTrue(reads.all { it.facesRead == 0 && it.progress.sides.isEmpty() && it.accepted == null })
        assertEquals(0, detections)
        assertEquals(exported, engine.export())
        assertTrue(exported.handoff.faces.isEmpty())
        assertTrue(engine.detectorUnavailable)
    }

    /** GH #409, #480: the engine hands the screen the full overlay with the debug view on, and the peak points on the cube with it off. */
    @Test
    fun `the engine forwards the full debug overlay while the debug view is on, else the peak points`() {
        val detector =
            object : StickerCenterDetector {
                override val unavailable = false

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ) = StickerCenterDetection(listOf(StickerCenterPeak(10.0, 20.0, 0.75f, 0.25, 0.5)), 48, 64)
            }
        try {
            QuickScanDebugView.set(false)
            val engine = ContinuousScanEngineModule.factory(detector, Optional.of(QuickScanDebugViewModule.probeFactory())).create()
            // One peak fits no face, so no outline is drawn and the peak points alone hold none.
            val pointsOnly = ContinuousDebugOverlay(emptyList(), emptyList(), counts = null)
            assertEquals(pointsOnly, engine.processFrame(frame, 90, 1080, 1920).overlay)
            QuickScanDebugView.set(true)
            val debug = checkNotNull(engine.processFrame(frame, 90, 1080, 1920).overlay)
            val expected =
                checkNotNull(
                    ContinuousScanPipeline(
                        detector,
                        timings = null,
                        probe = QuickScanDebugProbe(),
                    ).processFrame(0, frame, 90, 1080, 1920).overlay,
                )
            assertEquals(listOf(DebugPeak(0.25, 0.5, 0.75f)), debug.peaks)
            assertEquals(expected.peaks, debug.peaks)
            assertEquals(expected.lattices, debug.lattices)
            // The engine's pipeline is timed in debug builds, so its line adds the stage timings after the same counts.
            assertTrue(checkNotNull(debug.counts).startsWith(checkNotNull(expected.counts)), debug.counts)
            QuickScanDebugView.set(false)
            assertEquals(pointsOnly, engine.processFrame(frame, 90, 1080, 1920).overlay)
        } finally {
            QuickScanDebugView.set(false)
        }
    }

    @Test
    fun `the engine numbers frames from zero, restarts with a new scan and exports an empty unanchored hand-off after reset`() {
        var detections = 0
        val detector =
            object : StickerCenterDetector {
                override val unavailable = false

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ): StickerCenterDetection {
                    detections++
                    return StickerCenterDetection.EMPTY
                }
            }
        val engine = ContinuousScanEngineModule.factory(detector, Optional.empty()).create()
        // The frame carries no index of its own now: the recording tap is what sees the index the reader is given.
        val indices = mutableListOf<Int>()
        val tap =
            object : ContinuousFrameTap {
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
                    indices += frameIndex
                }

                override fun onSkippedFrame(frameIndex: Int) = error("unexpected skipped frame")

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

        engine.record(tap)
        repeat(3) { engine.processFrame(frame, 90, 1080, 1920) }
        assertEquals(listOf(0, 1, 2), indices)
        assertEquals(3, detections)

        // A new scan (reset is record without a tap) starts at frame 0 again.
        engine.record(tap)
        repeat(2) { engine.processFrame(frame, 90, 1080, 1920) }
        assertEquals(listOf(0, 1, 2, 0, 1), indices)

        engine.reset()
        val exported = engine.export()
        assertTrue(exported is ContinuousScanExport.Partial)
        assertTrue(exported.handoff.faces.isEmpty())
        assertFalse(exported.handoff.globalAnchored)
    }

    @Test
    fun `PipelineEngine forwards cubeSpacingPx when a face is fitted and null when none is fitted`() {
        val w = 640
        val h = 480
        val bigFrame =
            YuvFrame(
                y = YuvPlane(ByteBuffer.wrap(ByteArray(w * h) { 180.toByte() }), w, 1),
                u = YuvPlane(ByteBuffer.wrap(ByteArray((w / 2) * (h / 2)) { 100.toByte() }), w / 2, 1),
                v = YuvPlane(ByteBuffer.wrap(ByteArray((w / 2) * (h / 2)) { 150.toByte() }), w / 2, 1),
                left = 0,
                top = 0,
                right = w,
                bottom = h,
            )
        var emitFace = true
        val detector =
            object : StickerCenterDetector {
                override val unavailable = false

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ): StickerCenterDetection {
                    if (!emitFace) return StickerCenterDetection.EMPTY
                    val peaks =
                        buildList {
                            for (r in 0..2) {
                                for (c in 0..2) {
                                    val x = 200.0 + (c + 0.5) * 40.0 - frame.left
                                    val y = 140.0 + (r + 0.5) * 40.0 - frame.top
                                    add(StickerCenterPeak(x, y, 0.95f, x / w, y / h))
                                }
                            }
                        }
                    return StickerCenterDetection(peaks, frame.width, frame.height)
                }
            }
        val engine = ContinuousScanEngineModule.factory(detector, Optional.empty()).create()
        val withFace = engine.processFrame(bigFrame, 0, w, h)
        assertEquals(16.0, checkNotNull(withFace.cubeSpacingPx), 0.25)

        emitFace = false
        val withoutFace = engine.processFrame(bigFrame, 0, w, h)
        assertNull(withoutFace.cubeSpacingPx)
    }

    @Test
    fun `PipelineEngine forwards countFailedFrame to the detector`() {
        var failedCount = 0
        val detector =
            object : StickerCenterDetector {
                override val unavailable = false

                override fun detect(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                ): StickerCenterDetection = StickerCenterDetection.EMPTY

                override fun countFailedFrame() {
                    failedCount++
                }
            }
        val engine = ContinuousScanEngineModule.factory(detector, Optional.empty()).create()
        engine.countFailedFrame()
        assertEquals(1, failedCount)
    }
}
