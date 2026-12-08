package dev.cubentia.app.camera

import android.app.Application
import android.graphics.ImageFormat
import android.graphics.Rect
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.camera.core.MeteringPointFactory
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.ExifData
import com.google.common.util.concurrent.ListenableFuture
import dev.cubentia.app.ScanDiagnostics
import dev.cubentia.domain.recognition.freeface.FreeFaceCue
import dev.cubentia.domain.recognition.freeface.FreeFaceProgress
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * GH #477: the real [CameraXFrameSource] drives the cube metering of a fake camera: what each action carries, the colour
 * hold given to the engine, and every release (held analysis, Reset, leaving continuous, stop, background).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CubeMeteringSourceTest {
    private class FakeFuture(
        private val delegate: CompletableFuture<Unit> = CompletableFuture(),
    ) : ListenableFuture<Unit>,
        Future<Unit> by delegate {
        override fun addListener(
            listener: Runnable,
            executor: Executor,
        ) {
            delegate.whenComplete { _, _ -> executor.execute(listener) }
        }

        fun succeed() {
            delegate.complete(Unit)
        }

        fun fail() {
            delegate.completeExceptionally(IllegalStateException("refused"))
        }
    }

    private class FakeMeteringCamera : CubeMeteringCamera {
        val actions = mutableListOf<FocusMeteringAction>()
        val frames = mutableListOf<Pair<Int, Int>>()
        val starts = mutableListOf<FakeFuture>()
        val cancels = mutableListOf<FakeFuture>()
        var unbound = false

        override fun pointFactory(
            width: Int,
            height: Int,
        ): MeteringPointFactory {
            check(!unbound) { "analysis unbound" }
            frames += width to height
            return SurfaceOrientedMeteringPointFactory(width.toFloat(), height.toFloat())
        }

        override fun start(action: FocusMeteringAction): ListenableFuture<*> {
            actions += action
            return FakeFuture().also { starts += it }
        }

        override fun cancel(): ListenableFuture<*> = FakeFuture().also { cancels += it }

        override fun exposureSupport(): ExposureSupport? = null

        override fun setExposureIndex(index: Int): ListenableFuture<*> = FakeFuture()
    }

    private val region = CubeRegion(100.0, 200.0, 300.0, 440.0)
    private val camera = FakeMeteringCamera()
    private val source = CameraXFrameSource()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java)
    private val executor = Executors.newSingleThreadExecutor()
    private var now = 0L

    /** The cube region the fake engine reports, and whether it read the frame. */
    private var seen: CubeRegion? = region
    private var analysed = true
    private var analysing = true
    private val holds = mutableListOf<Boolean>()

    private val engine =
        object : ContinuousScanEngine {
            override val detectorUnavailable = false

            private var held = false

            override fun holdColor(held: Boolean) {
                this.held = held
            }

            override fun processFrame(
                frame: YuvFrame,
                rotationDegrees: Int,
                viewWidth: Int,
                viewHeight: Int,
                sensorTimestampNs: Long,
            ): ContinuousFrame {
                holds += held
                val free = FreeOrderFrame(FreeFaceProgress(emptyList(), FreeFaceCue.TurnToShowEverySide(0)))
                return ContinuousFrame(free, emptyList(), analysed = analysed, cubeRegion = seen)
            }

            override fun reset() = Unit

            override fun export() = error("unexpected export")
        }

    private var onDelivered: () -> Unit = {}

    @Before fun start() {
        activity.setup()
        source.cubeCamera = { camera }
        source.cubeClock = { now }
        source.start(activity.get(), executor, { onDelivered() }, {})
        source.continuousMode(engine) { analysing }
        // The camera is bound: the hold is armed, as after a real bind.
        source.releaseMetering()
    }

    @After fun stop() {
        source.stop()
        executor.shutdownNow()
        activity.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    /** One analyzer frame, then what it posted to main. */
    private fun frame(atMs: Long = now) {
        now = atMs
        analyse()
        idle()
    }

    private fun analyse() {
        executor.submit { source.read(GrayImage()) }.get()
    }

    private fun succeed(future: FakeFuture) {
        future.succeed()
        idle()
    }

    private fun fail(future: FakeFuture) {
        future.fail()
        idle()
    }

    @Test fun theDebugBuildMetersTheCubeWithoutFocus() {
        assertTrue(ScanDiagnostics.QUICK_SCAN_CUBE_METERING)
        assertFalse(ScanDiagnostics.QUICK_SCAN_METER_FOCUS)
        val fresh = CameraXFrameSource()
        assertTrue(fresh.cubeMetering.enabled)
        assertFalse(fresh.meterCubeFocus)
    }

    @Test fun withTheFocusSwitchOnTheCubeMetersExposureAndFocusAndNeverCancelsItself() {
        source.meterCubeFocus = true
        frame()
        val action = camera.actions.single()
        assertEquals(1, action.meteringPointsAe.size)
        assertEquals(1, action.meteringPointsAf.size)
        assertTrue(action.meteringPointsAwb.isEmpty())
        assertFalse(action.isAutoCancelEnabled)
        // The point's size on the 640x480 analysis frame: 0.8 of the region's longer side over the frame's.
        assertEquals(listOf(640 to 480), camera.frames)
        assertEquals((0.8 * 240 / 640).toFloat(), action.meteringPointsAe.single().size, 1e-6f)
        assertEquals(FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE, CameraXFrameSource.cubeMeteringFlags(true))
    }

    @Test fun withTheFocusSwitchOffTheActionCarriesExposureOnly() {
        source.meterCubeFocus = false
        frame()
        val action = camera.actions.single()
        assertEquals(1, action.meteringPointsAe.size)
        assertTrue(action.meteringPointsAf.isEmpty())
        assertTrue(action.meteringPointsAwb.isEmpty())
        assertFalse(action.isAutoCancelEnabled)
        assertEquals(FocusMeteringAction.FLAG_AE, CameraXFrameSource.cubeMeteringFlags(false))
    }

    @Test fun guidedMeteringKeepsItsFlagsAndItsThreeSecondCancel() {
        val factory = SurfaceOrientedMeteringPointFactory(640f, 480f)
        val action = CameraXFrameSource.meteringAction(factory, MeteringRegion(320.0, 240.0, 0.3))
        assertEquals(1, action.meteringPointsAf.size)
        assertEquals(1, action.meteringPointsAe.size)
        assertEquals(1, action.meteringPointsAwb.size)
        assertTrue(action.isAutoCancelEnabled)
        assertEquals(3_000L, action.autoCancelDurationInMillis)
    }

    @Test fun withTheMeteringSwitchOffThereIsNoActionAndNoHold() {
        source.cubeMetering = CubeMetering(enabled = false)
        source.releaseMetering()
        repeat(3) { frame(it * 5_000L) }
        analysing = false
        frame(20_000)
        source.releaseMetering()
        idle()
        assertTrue(camera.actions.isEmpty())
        assertTrue(camera.cancels.isEmpty())
        assertEquals(listOf(false, false, false), holds)
    }

    @Test fun theEngineHoldsColourFromTheFirstCubeFrameUntilTheMeteringCompletes() {
        frame(0)
        frame(100)
        succeed(camera.starts.single())
        frame(200)
        assertEquals(listOf(true, true, false), holds)
        assertEquals(1, camera.actions.size)
    }

    @Test fun theHoldEndsAfterOneSecondWithoutAResult() {
        frame(0)
        frame(1_000)
        frame(1_033)
        assertEquals(listOf(true, true, false), holds)
    }

    @Test fun aRefusedMeteringHoldsNoColourAndIsRetriedAfterThreeSeconds() {
        frame(0)
        fail(camera.starts.single())
        frame(100)
        frame(2_999)
        assertEquals(1, camera.actions.size)
        frame(3_000)
        assertEquals(2, camera.actions.size)
        frame(3_033)
        assertEquals(listOf(true, false, false, false, false), holds)
    }

    @Test fun anUnboundAnalysisUseCaseCountsAsARefusal() {
        camera.unbound = true
        frame(0)
        frame(100)
        assertTrue(camera.actions.isEmpty())
        assertEquals(listOf(true, false), holds)
        camera.unbound = false
        frame(3_000)
        assertEquals(1, camera.actions.size)
    }

    @Test fun withNoBoundCameraNothingIsHeld() {
        source.cubeCamera = { null }
        source.releaseMetering()
        frame(0)
        frame(100)
        assertEquals(listOf(false, false), holds)
    }

    @Test fun unreadAndFailedFramesNeitherMeterNorLoseTheCube() {
        analysed = false
        frame(0)
        assertTrue(camera.actions.isEmpty())
        analysed = true
        frame(100)
        succeed(camera.starts.single())
        analysed = false
        seen = null
        frame(5_000)
        frame(9_000)
        assertTrue(camera.cancels.isEmpty())
    }

    @Test fun aCubeGoneForTwoSecondsIsCancelled() {
        frame(0)
        succeed(camera.starts.single())
        seen = null
        frame(1_000)
        assertTrue(camera.cancels.isEmpty())
        frame(3_000)
        assertEquals(1, camera.cancels.size)
    }

    @Test fun heldAnalysisCancelsAtOnce() {
        frame(0)
        analysing = false
        frame(10)
        assertEquals(1, camera.cancels.size)
        // The held frame never reached the engine, and a second one asks nothing more.
        frame(20)
        assertEquals(1, camera.cancels.size)
        assertEquals(1, holds.size)
    }

    @Test fun aFrameWhoseDeliveryHoldsAnalysisCancelsAtOnceAndNeverMeters() {
        frame(0)
        onDelivered = { analysing = false }
        frame(4_000)
        assertEquals(1, camera.actions.size)
        assertEquals(1, camera.cancels.size)
    }

    @Test fun aFramePostedBeforeAnalysisWasHeldCancelsAndNeverMeters() {
        frame(0)
        // Read while analysing, handled after a dialog opened.
        now = 4_000
        seen = CubeRegion(400.0, 100.0, 600.0, 300.0)
        analyse()
        analysing = false
        idle()
        assertEquals(1, camera.actions.size)
        assertEquals(1, camera.cancels.size)
    }

    @Test fun aGridMeteringOutsideContinuousDropsTheOwedCubeCancel() {
        frame(0)
        source.continuousMode(null) { false }
        fail(camera.cancels.single())
        var started = 0
        source.startGridMetering { started++ }
        frame(1_000)
        frame(5_000)
        assertEquals(1, started)
        assertEquals(1, camera.cancels.size)
    }

    @Test fun aGridMeteringInContinuousKeepsTheOwedCubeCancel() {
        frame(0)
        analysing = false
        frame(10)
        fail(camera.cancels.single())
        source.startGridMetering {}
        frame(1_010)
        assertEquals(2, camera.cancels.size)
    }

    @Test fun resetCancelsAtOnceAndDropsAFramePostedBeforeIt() {
        frame(0)
        // Read before the Reset, handled after it.
        now = 4_000
        seen = CubeRegion(400.0, 100.0, 600.0, 300.0)
        analyse()
        source.releaseMetering()
        idle()
        assertEquals(1, camera.cancels.size)
        assertEquals(1, camera.actions.size)
        // The scan goes on, but the first appearance waits for the cancel to finish.
        frame(4_100)
        assertEquals(1, camera.actions.size)
        succeed(camera.cancels.single())
        frame(4_200)
        assertEquals(2, camera.actions.size)
        assertTrue(holds.last())
    }

    @Test fun leavingContinuousCancelsAndMetersNoMore() {
        frame(0)
        source.continuousMode(null) { false }
        idle()
        assertEquals(1, camera.cancels.size)
        succeed(camera.cancels.single())
        frame(20_000)
        assertEquals(1, camera.actions.size)
        assertEquals(1, camera.cancels.size)
        assertEquals(1, holds.size)
    }

    @Test fun bindingTheSameEngineAgainKeepsTheMetering() {
        frame(0)
        source.continuousMode(engine) { analysing }
        idle()
        assertTrue(camera.cancels.isEmpty())
    }

    @Test fun aCancelThatFailsAfterLeavingContinuousIsRetriedOnLaterFrames() {
        frame(0)
        source.continuousMode(null) { false }
        fail(camera.cancels.single())
        frame(500)
        assertEquals(1, camera.cancels.size)
        frame(1_000)
        assertEquals(2, camera.cancels.size)
        succeed(camera.cancels.last())
        frame(5_000)
        assertEquals(2, camera.cancels.size)
    }

    @Test fun stoppingTheCameraCancelsAndIgnoresTheOldResults() {
        frame(0)
        source.stop()
        idle()
        assertEquals(1, camera.cancels.size)
        ShadowLog.clear()
        fail(camera.starts.single())
        fail(camera.cancels.single())
        assertTrue(ShadowLog.getLogsForTag(ScanDiagnostics.TAG).none { it.msg.startsWith("quickScan metering result") })
    }

    @Test fun theBackgroundCancelsAndNothingIsMeteredUntilItEnds() {
        frame(0)
        source.suspendTorch(true)
        idle()
        assertEquals(1, camera.cancels.size)
        frame(5_000)
        assertEquals(1, camera.actions.size)
        source.suspendTorch(false)
        frame(5_100)
        assertEquals(2, camera.actions.size)
    }

    @Test fun theLogsCarryTheRegionNumbersAndFixedWords() {
        ShadowLog.clear()
        frame(0)
        succeed(camera.starts.single())
        analysing = false
        frame(10)
        succeed(camera.cancels.single())
        assertEquals(
            listOf(
                "quickScan metering meter id=1 region=100,200,300,440 frame=640x480 focus=off",
                "quickScan metering result id=1 region=100,200,300,440 of=meter ok=true",
                "quickScan metering cancel id=2 region=100,200,300,440",
                "quickScan metering result id=2 region=100,200,300,440 of=cancel ok=true",
            ),
            ShadowLog.getLogsForTag(ScanDiagnostics.TAG).map { it.msg }.filter { it.startsWith("quickScan metering") },
        )
    }

    /** A flat 640×480 YUV_420_888 image: the fake engine reads nothing from it. */
    private class GrayImage : ImageProxy {
        private val info =
            object : ImageInfo {
                override fun getTagBundle(): TagBundle = TagBundle.emptyBundle()

                override fun getTimestamp() = 0L

                override fun getRotationDegrees() = 90

                override fun populateExifData(exifBuilder: ExifData.Builder) = Unit
            }

        private fun plane(
            stride: Int,
            rows: Int,
        ) = object : ImageProxy.PlaneProxy {
            private val bytes = ByteBuffer.wrap(ByteArray(stride * rows) { 100 })

            override fun getRowStride() = stride

            override fun getPixelStride() = 1

            override fun getBuffer(): ByteBuffer = bytes
        }

        private val data = arrayOf(plane(640, 480), plane(320, 240), plane(320, 240))

        override fun getCropRect() = Rect(0, 0, 640, 480)

        override fun setCropRect(rect: Rect?) = Unit

        override fun getFormat() = ImageFormat.YUV_420_888

        override fun getHeight() = 480

        override fun getWidth() = 640

        override fun getPlanes() = data

        override fun getImageInfo() = info

        override fun getImage() = null

        override fun close() = Unit
    }
}
