package dev.cubentia.app.camera.session

import android.app.Application
import android.content.Intent
import android.os.Looper
import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.ContinuousModelIdentity
import dev.cubentia.app.camera.ExposureOffset
import dev.cubentia.app.camera.QuickScanSessionHost
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * GH #473: the adb `QUICK_SCAN_EXPOSURE` switch sets the offset from `--ef ev`, only for a sender holding
 * `android.permission.DUMP`, ignores another action or a missing extra, and is registered for a Quick Scan screen's life.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class QuickScanExposureReceiverTest {
    @get:Rule val temp = TemporaryFolder()

    private val app: Application = RuntimeEnvironment.getApplication()

    @After fun off() = ExposureOffset.set(0.0)

    private fun send(ev: Float? = null) {
        val intent = Intent(QuickScanExposureReceiver.ACTION).setPackage(app.packageName)
        if (ev != null) intent.putExtra(QuickScanExposureReceiver.EXTRA_EV, ev)
        app.sendBroadcast(intent)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun theExtraSetsTheOffset() {
        val receiver = QuickScanExposureReceiver.register(app)
        try {
            send(-0.5f)
            assertEquals("delivered without DUMP", 0.0, ExposureOffset.ev, 0.0)
            shadowOf(app).grantPermissions(QuickScanSessionReceiver.SENDER_PERMISSION)
            send(-0.5f)
            assertEquals(-0.5, ExposureOffset.ev, 0.0)
            send()
            assertEquals(-0.5, ExposureOffset.ev, 0.0)
            send(Float.NaN)
            assertEquals(-0.5, ExposureOffset.ev, 0.0)
            receiver.onReceive(app, Intent("dev.cubentia.debug.OTHER").putExtra(QuickScanExposureReceiver.EXTRA_EV, -1f))
            assertEquals(-0.5, ExposureOffset.ev, 0.0)
            send(0f)
            assertEquals(0.0, ExposureOffset.ev, 0.0)
        } finally {
            app.unregisterReceiver(receiver)
        }
    }

    @Test
    fun anIntOrStringExtraIsAcceptedToo() {
        shadowOf(app).grantPermissions(QuickScanSessionReceiver.SENDER_PERMISSION)
        val receiver = QuickScanExposureReceiver.register(app)
        try {
            val action = QuickScanExposureReceiver.ACTION
            val asString = Intent(action).setPackage(app.packageName).putExtra(QuickScanExposureReceiver.EXTRA_EV, "-0.5")
            app.sendBroadcast(asString)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(-0.5, ExposureOffset.ev, 0.0)
            val asInt = Intent(action).setPackage(app.packageName).putExtra(QuickScanExposureReceiver.EXTRA_EV, 0)
            app.sendBroadcast(asInt)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0.0, ExposureOffset.ev, 0.0)
            app.sendBroadcast(Intent(action).setPackage(app.packageName).putExtra(QuickScanExposureReceiver.EXTRA_EV, "abc"))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0.0, ExposureOffset.ev, 0.0)
        } finally {
            app.unregisterReceiver(receiver)
        }
    }

    @Test
    fun theDebugBindingRegistersItForTheScreensLifeOnly() {
        shadowOf(app).grantPermissions(QuickScanSessionReceiver.SENDER_PERMISSION)
        val writers = DebugContinuousSessionWriterFactory({ temp.root }, "c".repeat(40), "2.3.2")
        val session = DebugQuickScanSessionFactory(app, writers).create(Host())
        assertTrue(shadowOf(app).registeredReceivers.any { it.broadcastReceiver is QuickScanExposureReceiver })
        send(-1f)
        assertEquals(-1.0, ExposureOffset.ev, 0.0)
        session.release()
        assertTrue(shadowOf(app).registeredReceivers.none { it.broadcastReceiver is QuickScanExposureReceiver })
        send(0f)
        assertEquals("reached after the screen went", -1.0, ExposureOffset.ev, 0.0)
    }

    private class Host : QuickScanSessionHost {
        override val liveScanShown = true
        override val hostDialogShown = false
        override val modelIdentity: ContinuousModelIdentity? = null

        override fun startCapture(
            tap: ContinuousFrameTap,
            started: () -> Unit,
        ) = false

        override fun export(consume: (ContinuousScanExport) -> Unit): Boolean {
            consume(ContinuousScanExport.Partial(ContinuousScanHandoff(emptyMap())))
            return true
        }

        override fun resetMap() = Unit

        override fun startBaseline(
            tap: ContinuousFrameTap,
            started: () -> Unit,
        ) = false

        override fun endBaseline(ended: () -> Unit) = ended()

        override fun releaseHandOff() = Unit
    }
}
