package dev.cubentia.app.camera

import android.app.Application
import android.graphics.ImageFormat
import android.graphics.Rect
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.ExifData
import dev.cubentia.app.ScanDiagnostics
import dev.cubentia.app.camera.FrameReader.asYuvFrame
import dev.cubentia.app.camera.continuous.ContinuousScanEngineModule
import dev.cubentia.app.camera.continuous.LiteRtStickerCenterDetector
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.CaptureQuality
import dev.cubentia.domain.recognition.FrameCheck
import dev.cubentia.domain.recognition.FrameQuality
import dev.cubentia.domain.recognition.Lab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.nio.ByteBuffer
import java.util.Optional
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CameraXFrameSourceTest {
    @Test fun continuousFramesUseTheAnalyzerAndStopDuringTheCompletionHold() {
        val source = CameraXFrameSource()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val delivered = mutableListOf<ScanFrame>()
        val calls = mutableListOf<String>()
        val snap = testSnapshot(testHandoff(emptyList()))
        val inputs = mutableListOf<Pair<CalibrationCenters?, Boolean>>()
        val timestamps = mutableListOf<Long>()
        val engine =
            object : ContinuousScanEngine {
                override val detectorUnavailable = false

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ): ContinuousFrame {
                    inputs += savedCalibration to torchLit
                    timestamps += sensorTimestampNs
                    assertNotEquals(
                        android.os.Looper
                            .getMainLooper()
                            .thread,
                        Thread.currentThread(),
                    )
                    assertTrue(frame.width > 0)
                    assertEquals(90, rotationDegrees)
                    assertEquals(360 to 480, viewWidth to viewHeight)
                    calls += "process"
                    return ContinuousFrame(snap, emptyList())
                }

                override fun reset() = error("unexpected reset")

                override fun export() = error("unexpected export")

                override fun analyzerStart() {
                    calls += "start"
                }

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
                ) {
                    calls += "done"
                }

                override fun analyzerEnd() {
                    calls += "end"
                }
            }
        try {
            source.start(activity.get(), executor, {
                calls += "deliver"
                delivered.add(it)
            }, {})
            source.preview(activity.get()).layout(0, 0, 360, 480)
            source.continuousMode(engine) { true }
            executor.submit { source.read(dimFace()) }.get()
            source.continuousMode(engine) { false }
            executor.submit { source.read(dimFace()) }.get()
            assertEquals(snap, delivered.single().continuous?.snapshot)
            assertEquals(listOf(42_000_000L), timestamps)
            // GH #406: the timed analyzer interval opens before processing and closes after frameDone and delivery.
            assertEquals(listOf("start", "process", "done", "deliver", "end"), calls)
            // Story 10.37 E9: no calibration supplier and no applied torch reach the engine as none and unlit.
            assertEquals(listOf<Pair<CalibrationCenters?, Boolean>>(null to false), inputs)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    /**
     * GH #499: a continuous frame says whether the preview it was mapped to is still on screen: not after that preview
     * was resized or replaced, or the camera stopped, once its analysis had begun.
     */
    @Test fun aContinuousFrameTurnsStaleWhenItsPreviewChanges() {
        val source = CameraXFrameSource()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val delivered = mutableListOf<ScanFrame>()
        val snap = testSnapshot(testHandoff(emptyList()))
        var during: (() -> Unit)? = null
        val engine =
            object : ContinuousScanEngine {
                override val detectorUnavailable = false

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ): ContinuousFrame {
                    during?.invoke()
                    return ContinuousFrame(snap, emptyList())
                }

                override fun reset() = error("unexpected reset")

                override fun export() = error("unexpected export")
            }

        fun read(): ScanFrame {
            executor.submit { source.read(dimFace()) }.get()
            return delivered.last()
        }
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, {})
            val preview = source.preview(activity.get())
            preview.layout(0, 0, 360, 480)
            source.continuousMode(engine) { true }
            val first = read()
            assertTrue(first.viewCurrent())
            // Laid out again, or moved, at the same size: still the same view.
            preview.layout(0, 10, 360, 490)
            assertTrue(first.viewCurrent())
            preview.layout(0, 0, 480, 360)
            assertFalse(first.viewCurrent())
            assertTrue(read().viewCurrent())
            // A resize after the frame read the old size, while it is still being analysed.
            val inAnalysis = java.util.concurrent.CountDownLatch(1)
            val resized = java.util.concurrent.CountDownLatch(1)
            during = {
                inAnalysis.countDown()
                resized.await()
            }
            val running = executor.submit { source.read(dimFace()) }
            inAnalysis.await()
            preview.layout(0, 0, 360, 480)
            resized.countDown()
            running.get()
            during = null
            assertFalse(delivered.last().viewCurrent())
            val replaced = read()
            val next = source.preview(activity.get())
            assertFalse(replaced.viewCurrent())
            // Analysed before the new preview was laid out: its size is still the old one's.
            val early = read()
            assertFalse(early.viewCurrent())
            next.layout(0, 0, 480, 360)
            assertFalse(early.viewCurrent())
            // The replaced preview's later layouts change nothing.
            val current = read()
            preview.layout(0, 0, 100, 100)
            assertTrue(current.viewCurrent())
            // A replacement laid out at the old preview's size: current again once it is laid out.
            val sameSize = source.preview(activity.get())
            val waiting = read()
            assertFalse(waiting.viewCurrent())
            sameSize.layout(0, 0, 480, 360)
            assertTrue(waiting.viewCurrent())
            val again = read()
            assertTrue(again.viewCurrent())
            source.stop()
            assertFalse(again.viewCurrent())
            assertFalse(current.viewCurrent())
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    @Test fun continuousReadGuardsThrowingImageProxyAndKeepsAnalyzerAlive() {
        val source = CameraXFrameSource()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val delivered = mutableListOf<ScanFrame>()
        val calls = mutableListOf<String>()
        val snap = testSnapshot(testHandoff(emptyList()))
        val engine =
            object : ContinuousScanEngine {
                override val detectorUnavailable = false

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ): ContinuousFrame {
                    calls += "process"
                    return ContinuousFrame(snap, emptyList())
                }

                override fun reset() = error("unexpected reset")

                override fun export() = error("unexpected export")

                override fun analyzerStart() {
                    calls += "start"
                }

                override fun analyzerEnd() {
                    calls += "end"
                }

                override fun countFailedFrame() {
                    calls += "failed"
                }
            }
        val recycledImage =
            object : ImageProxy by dimFace() {
                override fun getPlanes(): Array<ImageProxy.PlaneProxy> = throw IllegalStateException("Image is already closed")
            }
        val brokenInfoImage =
            object : ImageProxy by dimFace() {
                override fun getImageInfo(): ImageInfo = throw IllegalStateException("ImageInfo unavailable")
            }
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, {})
            source.continuousMode(engine) { true }
            executor.submit { source.read(recycledImage) }.get()
            executor.submit { source.read(brokenInfoImage) }.get()
            assertTrue(delivered.isEmpty())
            assertEquals(listOf("start", "failed", "end", "start", "failed", "end"), calls)

            // Next valid frame still processes and delivers normally on the same analyzer thread.
            executor.submit { source.read(dimFace()) }.get()
            assertEquals(1, delivered.size)
            assertEquals(snap, delivered.single().continuous?.snapshot)
            assertEquals(listOf("start", "failed", "end", "start", "failed", "end", "start", "process", "end"), calls)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    /** GH #390 (PO decision 2026-12-03): a camera whose every frame fails to convert still gets the unavailable card. */
    @Test fun aRunOfFramesThatAllFailToConvertEndsWithADetectorFailedNotice() {
        val source = CameraXFrameSource()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val delivered = mutableListOf<ScanFrame>()
        val engine =
            ContinuousScanEngineModule
                .factory(
                    LiteRtStickerCenterDetector { error("never loaded: no frame gets that far") },
                    Optional.empty(),
                ).create()
        val recycledImage =
            object : ImageProxy by dimFace() {
                override fun getPlanes(): Array<ImageProxy.PlaneProxy> = throw IllegalStateException("Image is already closed")
            }
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, {})
            source.continuousMode(engine) { true }
            repeat(LiteRtStickerCenterDetector.FAILED_FRAMES_LIMIT - 1) { executor.submit { source.read(recycledImage) }.get() }
            assertTrue(delivered.isEmpty())
            assertTrue(!engine.detectorUnavailable)
            executor.submit { source.read(recycledImage) }.get()
            assertTrue(engine.detectorUnavailable)
            assertTrue(delivered.single().detectorFailed)
            assertEquals(null, delivered.single().continuous)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    @Test fun continuousReadGuardsThrowingProcessFrameAndPropagatesErrors() {
        val source = CameraXFrameSource()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val delivered = mutableListOf<ScanFrame>()
        val calls = mutableListOf<String>()
        val snap = testSnapshot(testHandoff(emptyList()))
        var mode = "throwException"
        val engine =
            object : ContinuousScanEngine {
                override val detectorUnavailable = false

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ): ContinuousFrame {
                    calls += "process"
                    return when (mode) {
                        "throwException" -> throw RuntimeException("unexpected mapper failure")
                        "throwError" -> throw AssertionError("fatal jvm error")
                        else -> ContinuousFrame(snap, emptyList())
                    }
                }

                override fun reset() = error("unexpected reset")

                override fun export() = error("unexpected export")

                override fun analyzerStart() {
                    calls += "start"
                }

                override fun analyzerEnd() {
                    calls += "end"
                }

                override fun countFailedFrame() {
                    calls += "failed"
                }
            }
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, {})
            source.continuousMode(engine) { true }

            executor.submit { source.read(dimFace()) }.get()
            assertTrue(delivered.isEmpty())
            assertEquals(listOf("start", "process", "failed", "end"), calls)

            mode = "ok"
            executor.submit { source.read(dimFace()) }.get()
            assertEquals(1, delivered.size)
            assertEquals(listOf("start", "process", "failed", "end", "start", "process", "end"), calls)

            mode = "throwError"
            var caughtError: Throwable? = null
            try {
                source.read(dimFace())
            } catch (e: AssertionError) {
                caughtError = e
            }
            assertTrue(caughtError is AssertionError)
            assertEquals(
                listOf("start", "process", "failed", "end", "start", "process", "end", "start", "process", "end"),
                calls,
            )
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    @Test fun continuousReadGuardsThrowingFrameDoneAndDeliversTheNextFrame() {
        val source = CameraXFrameSource()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val delivered = mutableListOf<ScanFrame>()
        val calls = mutableListOf<String>()
        val snap = testSnapshot(testHandoff(emptyList()))
        var throwing = true
        val engine =
            object : ContinuousScanEngine {
                override val detectorUnavailable = false

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ): ContinuousFrame {
                    calls += "process"
                    return ContinuousFrame(snap, emptyList())
                }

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
                ) {
                    calls += "frameDone"
                    if (throwing) throw IllegalStateException("tap failure")
                }

                override fun reset() = error("unexpected reset")

                override fun export() = error("unexpected export")

                override fun analyzerStart() {
                    calls += "start"
                }

                override fun analyzerEnd() {
                    calls += "end"
                }

                override fun countFailedFrame() {
                    calls += "failed"
                }
            }
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, {})
            source.continuousMode(engine) { true }

            executor.submit { source.read(dimFace()) }.get()
            assertTrue(delivered.isEmpty())
            assertEquals(listOf("start", "process", "frameDone", "failed", "end"), calls)

            throwing = false
            executor.submit { source.read(dimFace()) }.get()
            assertEquals(1, delivered.size)
            assertEquals(snap, delivered.single().continuous?.snapshot)
            assertEquals(listOf("start", "process", "frameDone", "failed", "end", "start", "process", "frameDone", "end"), calls)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    @Test fun continuousFramesCarryTheCurrentSavedCalibrationAndTheAppliedTorch() {
        // Story 10.37 E9: read per frame on the analyzer thread, so a late load, a mid-screen save and a torch change reach
        // the next frame.
        val source = CameraXFrameSource()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val inputs = mutableListOf<Pair<CalibrationCenters?, Boolean>>()
        val snap = testSnapshot(testHandoff(emptyList()))
        val engine =
            object : ContinuousScanEngine {
                override val detectorUnavailable = false

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ): ContinuousFrame {
                    inputs += savedCalibration to torchLit
                    return ContinuousFrame(snap, emptyList())
                }

                override fun reset() = error("unexpected reset")

                override fun export() = error("unexpected export")
            }
        val first =
            CalibrationCenters(
                dev.cubentia.domain.cube.Color.entries
                    .associateWith { Lab(50.0, it.ordinal.toDouble(), 0.0) },
            )
        val saved = CalibrationCenters(first.centers, torchOn = true)
        var current: CalibrationCenters? = null
        try {
            source.start(activity.get(), executor, {}, {})
            source.continuousMode(engine) { true }
            source.savedCalibration { current }
            executor.submit { source.read(dimFace()) }.get()
            current = first
            executor.submit { source.read(dimFace()) }.get()
            current = saved
            source.applyTorchForTest(true)
            executor.submit { source.read(dimFace()) }.get()
            source.applyTorchForTest(false)
            executor.submit { source.read(dimFace()) }.get()
            assertEquals(listOf(null to false, first to false, saved to true, saved to false), inputs)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    /**
     * GH #415: Guided and corner reads get exactly the viewport crop; only the continuous read gets the whole image, with
     * the crop as its view region, and records the region it read.
     */
    @Test fun onlyTheContinuousReadReadsTheWholeFrame() {
        val crop = Rect(10, 20, 110, 100)

        fun image() = dimFace().also { it.setCropRect(crop) }

        fun YuvFrame.read() = listOf(left, top, right, bottom)

        fun YuvFrame.view() = listOf(viewLeft, viewTop, viewRight, viewBottom)
        val cropBounds = listOf(10, 20, 110, 100)
        val guided = image().asYuvFrame()
        assertEquals(cropBounds, guided.read())
        assertEquals(cropBounds, guided.view())
        val full = with(FrameReader) { image().asFullYuvFrame() }
        assertEquals(listOf(0, 0, 120, 120), full.read())
        assertEquals(cropBounds, full.view())

        val cornerFrames = mutableListOf<YuvFrame>()
        val continuousFrames = mutableListOf<YuvFrame>()
        val recorded = mutableListOf<List<Int>>()
        val snap = testSnapshot(testHandoff(emptyList()))
        val engine =
            object : ContinuousScanEngine {
                override val detectorUnavailable = false

                override fun processFrame(
                    frame: YuvFrame,
                    rotationDegrees: Int,
                    viewWidth: Int,
                    viewHeight: Int,
                    savedCalibration: CalibrationCenters?,
                    torchLit: Boolean,
                    sensorTimestampNs: Long,
                ): ContinuousFrame {
                    continuousFrames += frame
                    return ContinuousFrame(snap, emptyList())
                }

                override fun reset() = error("unexpected reset")

                override fun export() = error("unexpected export")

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
                ) {
                    recorded += listOf(cropLeft, cropTop, cropRight, cropBottom)
                }
            }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val source = CameraXFrameSource(Optional.of(CornerDetector { frame, _ -> null.also { cornerFrames += frame } }))
        val delivered = mutableListOf<ScanFrame>()
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, { error("Camera unexpectedly unavailable") })
            // Guided (and calibration, the same read): the reading is the one of the crop's frame.
            val guidedImage = image()
            val rotation = guidedImage.imageInfo.rotationDegrees
            val grid = ViewfinderGrid.inFrame(0.0, 0.0, crop.left, crop.top, crop.right, crop.bottom, rotation)
            executor.submit { source.read(guidedImage) }.get()
            val expected = FrameReader.locate(guided, grid, rotation)
            assertEquals(expected.stats, delivered.single().stats)
            assertEquals(expected.samplingSquare(grid), source.meteringSquare)
            source.calibrationMode(true)
            executor.submit { source.read(image()) }.get()
            assertEquals(expected.stats, delivered.last().stats)
            source.calibrationMode(false)
            // Corner: the detector gets exactly the crop.
            source.cornerMode(true)
            executor.submit { source.read(image()) }.get()
            assertEquals(cropBounds, cornerFrames.single().read())
            source.cornerMode(false)
            // Continuous: the whole image, the crop kept as the view region, and the read bounds recorded.
            source.continuousMode(engine) { true }
            executor.submit { source.read(image()) }.get()
            assertEquals(listOf(0, 0, 120, 120), continuousFrames.single().read())
            assertEquals(cropBounds, continuousFrames.single().view())
            assertEquals(listOf(listOf(0, 0, 120, 120)), recorded)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    @Test fun meteringIncludesAfAeAndAwb() {
        val afAe = FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        assertEquals(afAe or FocusMeteringAction.FLAG_AWB, CameraXFrameSource.meteringFlags())
    }

    @Test fun cornerFramesUseTheInjectedDetectorInsteadOfTheHeuristic() {
        val guides = mutableListOf<CornerGuide>()
        val recording = CornerDetector { _, guide -> null.also { guides += guide } }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val source = CameraXFrameSource(Optional.of(recording))
        val delivered = mutableListOf<ScanFrame>()
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, { error("Camera unexpectedly unavailable") })
            source.cornerMode(true)
            executor.submit { source.read(dimFace()) }.get()

            assertEquals(1, guides.size)
            assertEquals(90, guides.single().rotationDegrees)
            assertEquals(false, delivered.single().corner?.detected)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    @Test fun deliversLocatedStatsAndLogsTheLatticeForAReadableDimFace() {
        val image = dimFace()
        val crop = image.cropRect
        val rotation = image.imageInfo.rotationDegrees
        val grid = ViewfinderGrid.inFrame(0.0, 0.0, crop.left, crop.top, crop.right, crop.bottom, rotation)
        val expected = FrameReader.locate(image.asYuvFrame(), grid, rotation).stats
        val inspection = FrameQuality.inspect(expected)
        assertEquals(FrameQuality.CELLS, inspection.readableCells)
        assertEquals(FrameCheck.LIGHT, inspection.failed)

        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val source = CameraXFrameSource()
        val delivered = mutableListOf<ScanFrame>()
        try {
            // Without a preview, start registers the receiver without binding CameraX.
            source.start(activity.get(), executor, { delivered.add(it) }, { error("Camera unexpectedly unavailable") })
            SystemClock.sleep(1_000)
            ShadowLog.clear()
            executor.submit { source.read(image) }.get()

            assertEquals(grid, source.meteringSquare)
            assertEquals(expected, delivered.single().stats)
            assertEquals(rotation, delivered.single().rotationDegrees)
            val logs = ShadowLog.getLogsForTag(ScanDiagnostics.TAG)
            assertTrue(logs.single().msg.contains("lattice=scale"))
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    @Test fun deliversTheLocatedLatticeReadingWhenTheFaceIsOffTheDrawnGrid() {
        val size = 240
        val image = offsetFace(size, offset = (size * FrameReader.GRID_FRACTION / 6).toInt())
        val crop = image.cropRect
        val rotation = image.imageInfo.rotationDegrees
        val grid = ViewfinderGrid.inFrame(0.0, 0.0, crop.left, crop.top, crop.right, crop.bottom, rotation)
        val yuv = image.asYuvFrame()
        val fixed = FrameReader.readAt(yuv, grid)
        val located = FrameReader.locate(yuv, grid, rotation)
        // The drawn grid alone reads it as misaligned; only the lattice search finds the face.
        assertEquals(CaptureQuality.MISALIGNED, FrameQuality.assess(fixed))
        assertEquals(CaptureQuality.ACCEPTABLE, FrameQuality.assess(located.stats))
        assertNotEquals(1.0 to 0.0, located.lattice.scale to located.lattice.dx)

        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val executor = Executors.newSingleThreadExecutor()
        val source = CameraXFrameSource()
        val delivered = mutableListOf<ScanFrame>()
        try {
            source.start(activity.get(), executor, { delivered.add(it) }, { error("Camera unexpectedly unavailable") })
            executor.submit { source.read(image) }.get()
            assertEquals(located.lattice.square(grid), source.meteringSquare)
            assertEquals(located.stats, delivered.single().stats)
            assertNotEquals(fixed, delivered.single().stats)
            // The corner view meters the drawn grid again, not the lattice the last Guided frame located.
            source.cornerMode(true)
            executor.submit { source.read(image) }.get()
            assertEquals(grid, source.meteringSquare)
        } finally {
            source.stop()
            executor.shutdownNow()
            activity.pause().stop().destroy()
        }
    }

    /** A [width]×[height] YUV_420_888 image with planar chroma; [chroma] gives (U, V) at a full-resolution pixel. */
    private class FakeImage(
        private val width: Int,
        private val height: Int,
        luma: (Int, Int) -> Int,
        chroma: (Int, Int) -> Pair<Int, Int>,
        private val sensorTimestampNs: Long = 0L,
    ) : ImageProxy {
        private var crop = Rect(0, 0, width, height)
        private val info =
            object : ImageInfo {
                override fun getTagBundle(): TagBundle = TagBundle.emptyBundle()

                override fun getTimestamp() = sensorTimestampNs

                override fun getRotationDegrees() = 90

                override fun populateExifData(exifBuilder: ExifData.Builder) = Unit
            }

        private val data =
            arrayOf(
                plane(width, height) { x, y -> luma(x, y) },
                plane(width / 2, height / 2) { x, y -> chroma(x * 2, y * 2).first },
                plane(width / 2, height / 2) { x, y -> chroma(x * 2, y * 2).second },
            )

        private fun plane(
            stride: Int,
            rows: Int,
            value: (Int, Int) -> Int,
        ): ImageProxy.PlaneProxy =
            object : ImageProxy.PlaneProxy {
                private val bytes =
                    ByteBuffer.wrap(ByteArray(stride * rows) { value(it % stride, it / stride).coerceIn(0, 255).toByte() })

                override fun getRowStride() = stride

                override fun getPixelStride() = 1

                override fun getBuffer(): ByteBuffer = bytes
            }

        override fun getCropRect() = Rect(crop)

        override fun setCropRect(rect: Rect?) {
            crop = rect?.let(::Rect) ?: Rect(0, 0, width, height)
        }

        override fun getFormat() = ImageFormat.YUV_420_888

        override fun getHeight() = height

        override fun getWidth() = width

        override fun getPlanes() = data

        override fun getImageInfo() = info

        override fun getImage() = null

        override fun close() = Unit
    }

    private companion object {
        /** Nine dim stickers with distinct luma values, separated by dark seams. */
        fun dimFace(): ImageProxy {
            val size = 120
            val cell = 32
            val left = (size - cell * 3) / 2
            return FakeImage(size, size, { x, y ->
                val fx = x - left
                val fy = y - left
                if (fx in 0 until cell * 3 && fy in 0 until cell * 3 && fx % cell in 2..29 && fy % cell in 2..29) {
                    25 + (fy / cell * 3 + fx / cell) * 3
                } else {
                    10
                }
            }, { _, _ -> 90 to 175 }, sensorTimestampNs = 42_000_000L)
        }

        /** A bright stickered face (FrameReaderTest's colors) [offset] pixels right of and below the drawn grid. */
        fun offsetFace(
            size: Int,
            offset: Int,
        ): ImageProxy {
            val side = size * FrameReader.GRID_FRACTION
            val cell = side / 3
            val origin = (size - side) / 2 + offset
            val colors =
                listOf(
                    Triple(200, 128, 128),
                    Triple(80, 90, 200),
                    Triple(110, 70, 100),
                    Triple(180, 30, 150),
                    Triple(110, 70, 100),
                    Triple(60, 200, 110),
                    Triple(130, 70, 190),
                    Triple(200, 128, 128),
                    Triple(80, 90, 200),
                )

            fun sticker(
                x: Int,
                y: Int,
            ): Triple<Int, Int, Int>? {
                val fx = x - origin
                val fy = y - origin
                if (fx < 0 || fy < 0 || fx >= side || fy >= side) return null
                val inX = fx % cell
                val inY = fy % cell
                if (inX < 3 || inX >= cell - 3 || inY < 3 || inY >= cell - 3) return null
                return colors[(fy / cell).toInt() * 3 + (fx / cell).toInt()]
            }
            val noise = java.util.Random(7)
            return FakeImage(
                size,
                size,
                { x, y -> (sticker(x, y)?.first ?: 20) + noise.nextInt(7) - 3 },
                { x, y -> sticker(x, y)?.let { it.second to it.third } ?: (128 to 128) },
            )
        }
    }
}
