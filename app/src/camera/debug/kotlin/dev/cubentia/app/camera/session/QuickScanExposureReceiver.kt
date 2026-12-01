package dev.cubentia.app.camera.session

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import dev.cubentia.app.camera.ExposureOffset

/**
 * GH #473: the adb switch of the exposure offset of the continuous Quick Scan:
 * `adb shell am broadcast -a dev.cubentia.debug.QUICK_SCAN_EXPOSURE --ef ev -0.5 -p com.exxerpro.cubentia`.
 * Without a finite `ev` extra nothing changes. Registered only from the debug binding while a Quick Scan screen lives, and
 * like [QuickScanSessionReceiver] only senders holding `android.permission.DUMP` (the shell) reach it.
 */
internal class QuickScanExposureReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION) return
        if (!intent.hasExtra(EXTRA_EV)) {
            runCatching { Log.w(QuickScanSessionController.TAG, "QUICK_SCAN_EXPOSURE without an ev extra ignored") }
            return
        }
        val ev = readEv(intent)
        if (!ev.isFinite()) {
            runCatching { Log.w(QuickScanSessionController.TAG, "QUICK_SCAN_EXPOSURE with an unusable ev ignored") }
            return
        }
        ExposureOffset.set(ev)
        runCatching { Log.i(QuickScanSessionController.TAG, "exposure ev set") }
    }

    /** The `ev` extra as a number, whether sent as float, double, int, long or a numeric string; NaN when it is none. */
    @Suppress("DEPRECATION")
    private fun readEv(intent: Intent): Double =
        when (val value = intent.extras?.get(EXTRA_EV)) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull() ?: Double.NaN
            else -> Double.NaN
        }

    companion object {
        const val ACTION = "dev.cubentia.debug.QUICK_SCAN_EXPOSURE"
        const val EXTRA_EV = "ev"

        /** Registers a receiver on the main thread; unregister it with [Context.unregisterReceiver]. */
        fun register(context: Context): QuickScanExposureReceiver =
            QuickScanExposureReceiver().also { receiver ->
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter(ACTION),
                    QuickScanSessionReceiver.SENDER_PERMISSION,
                    null,
                    ContextCompat.RECEIVER_EXPORTED,
                )
            }
    }
}
