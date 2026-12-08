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
 * GH #473: the debug-only exposure offset of the continuous Quick Scan, on a fake camera: the EV-to-index mapping, what is
 * applied and when, the restore on every way out of the continuous scan, and the release switch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ExposureOffsetSourceTest {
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

    private class FakeCamera : CubeMeteringCamera {
        var support: ExposureSupport? = ExposureSupport(-12, 12, 1.0 / 6.0)
        val indices = mutableListOf<Int>()
        val futures = mutableListOf<FakeFuture>()
        var autoSucceed = true

        override fun pointFactory(
            width: Int,
            height: Int,
        ): MeteringPointFactory = SurfaceOrientedMeteringPointFactory(width.toFloat(), height.toFloat())

        override fun start(action: FocusMeteringAction): ListenableFuture<*> = FakeFuture()

        override fun cancel(): ListenableFuture<*> = FakeFuture().also { it.succeed() }

        override fun exposureSupport(): ExposureSupport? = support

        override fun setExposureIndex(index: Int): ListenableFuture<*> {
            indices += index
            return FakeFuture().also {
                futures += it
                if (autoSucceed) it.succeed()
            }
        }
    }

    private val camera = FakeCamera()
    private val source = CameraXFrameSource()
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java)
    private val executor = Executors.newSingleThreadExecutor()
    private var now = 0L

    private val engine =
        object : ContinuousScanEngine {
            override val detectorUnavailable = false

            override fun holdColor(held: Boolean) = Unit

            override fun processFrame(
                frame: YuvFrame,
                rotationDegrees: Int,
                viewWidth: Int,
                viewHeight: Int,
                sensorTimestampNs: Long,
            ): ContinuousFrame {
                val free = FreeOrderFrame(FreeFaceProgress(emptyList(), FreeFaceCue.TurnToShowEverySide(0)))
                return ContinuousFrame(free, emptyList(), analysed = true, cubeRegion = null)
            }

            override fun reset() = Unit

            override fun export() = error("unexpected export")
        }

    @Before fun start() {
        ExposureOffset.set(0.0)
        activity.setup()
        source.cubeCamera = { camera }
        source.cubeClock = { now }
        source.start(activity.get(), executor, {}, {})
        source.continuousMode(engine) { true }
        source.rebindCubeMetering()
        ShadowLog.clear()
    }

    @After fun stop() {
        ExposureOffset.set(0.0)
        source.stop()
        executor.shutdownNow()
        activity.pause().stop().destroy()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun frame(atMs: Long = now) {
        now = atMs
        executor.submit { source.read(GrayImage()) }.get()
        idle()
    }

    private fun exposureLogs() = ShadowLog.getLogsForTag(ScanDiagnostics.TAG).map { it.msg }.filter { it.startsWith("quickScan exposure") }

    @Test fun theIndexIsTheNearestStepClampedToTheRange() {
        assertEquals(-3, ExposureOffset.indexFor(-0.5, 1.0 / 6.0, -12, 12))
        assertEquals(-6, ExposureOffset.indexFor(-1.0, 1.0 / 6.0, -12, 12))
        assertEquals(-5, ExposureOffset.indexFor(-0.5, 0.1, -20, 20))
        assertEquals(-12, ExposureOffset.indexFor(-5.0, 1.0 / 6.0, -12, 12))
        assertEquals(12, ExposureOffset.indexFor(5.0, 1.0 / 6.0, -12, 12))
        assertEquals(0, ExposureOffset.indexFor(0.0, 1.0 / 6.0, -12, 12))
        assertEquals(0, ExposureOffset.indexFor(-0.5, 0.0, -12, 12))
        assertEquals(0, ExposureOffset.indexFor(Double.NaN, 1.0 / 6.0, -12, 12))
    }

    @Test fun anOffsetOfZeroMakesNoCameraCall() {
        repeat(5) { frame(it * 2_000L) }
        assertTrue(camera.indices.isEmpty())
    }

    @Test fun anOffsetIsAppliedOnceAndLogged() {
        ExposureOffset.set(-0.5)
        frame(0)
        frame(10)
        frame(20)
        assertEquals(listOf(-3), camera.indices)
        assertEquals(listOf("quickScan exposure ev=-0.50 index=-3 range=-12,12 step=0.167"), exposureLogs())
    }

    @Test fun anOffsetBeyondTheRangeIsClampedAndTheLogShowsTheClampedIndex() {
        ExposureOffset.set(-5.0)
        frame(0)
        assertEquals(listOf(-12), camera.indices)
        assertEquals(listOf("quickScan exposure ev=-5.00 index=-12 range=-12,12 step=0.167"), exposureLogs())
    }

    @Test fun aCameraWithoutExposureCompensationGetsNoCallAndOneLogLine() {
        camera.support = null
        ExposureOffset.set(-0.5)
        frame(0)
        frame(2_000)
        assertTrue(camera.indices.isEmpty())
        assertEquals(listOf("quickScan exposure unsupported"), exposureLogs())
    }

    @Test fun aReboundCameraGetsTheOffsetAgain() {
        ExposureOffset.set(-0.5)
        frame(0)
        source.rebindCubeMetering()
        frame(10)
        assertEquals(listOf(-3, -3), camera.indices)
    }

    @Test fun leavingContinuousRestoresIndexZeroAndTheValueIsKeptForTheNextScan() {
        ExposureOffset.set(-0.5)
        frame(0)
        source.continuousMode(null) { false }
        idle()
        assertEquals(listOf(-3, 0), camera.indices)
        assertEquals(-0.5, ExposureOffset.ev, 0.0)
        // Guided frames keep index 0 and make no further call.
        frame(2_000)
        assertEquals(listOf(-3, 0), camera.indices)
        source.continuousMode(engine) { true }
        frame(3_000)
        assertEquals(listOf(-3, 0, -3), camera.indices)
    }

    @Test fun stoppingAndTheBackgroundRestoreIndexZero() {
        ExposureOffset.set(-0.5)
        frame(0)
        source.suspendTorch(true)
        idle()
        assertEquals(listOf(-3, 0), camera.indices)
        frame(2_000)
        assertEquals(listOf(-3, 0), camera.indices)
        source.suspendTorch(false)
        frame(3_000)
        assertEquals(listOf(-3, 0, -3), camera.indices)
        source.stop()
        idle()
        assertEquals(listOf(-3, 0, -3, 0), camera.indices)
    }

    @Test fun aRefusedCallIsNotMarkedAppliedAndIsRetriedAtMostOncePerSecond() {
        camera.autoSucceed = false
        ExposureOffset.set(-0.5)
        frame(0)
        camera.futures.last().fail()
        idle()
        assertTrue(exposureLogs().isEmpty())
        frame(500)
        assertEquals(listOf(-3), camera.indices)
        frame(1_000)
        assertEquals(listOf(-3, -3), camera.indices)
        camera.futures.last().succeed()
        idle()
        frame(1_100)
        frame(5_000)
        assertEquals(listOf(-3, -3), camera.indices)
        assertEquals(1, exposureLogs().size)
    }

    @Test fun aReleaseBuildMakesNoCameraCall() {
        source.exposureOffsetEnabled = false
        ExposureOffset.set(-0.5)
        frame(0)
        frame(2_000)
        source.continuousMode(null) { false }
        idle()
        assertTrue(camera.indices.isEmpty())
        assertTrue(exposureLogs().isEmpty())
    }

    @Test fun theSwitchIsOnInDebug() {
        assertTrue(ScanDiagnostics.QUICK_SCAN_EXPOSURE_OFFSET)
        assertFalse(ExposureOffset.ev != 0.0)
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
