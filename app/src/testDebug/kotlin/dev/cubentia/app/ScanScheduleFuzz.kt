package dev.cubentia.app

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import dev.cubentia.app.camera.GuidedScanActivity
import dev.cubentia.app.camera.GuidedScanViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Opt-in schedule fuzz of the scan route tests (GH #497, after the GH #400 investigation):
 * `-Pcubentia.scheduleFuzzMs=N` blocks `Dispatchers.IO` and the scan's analyzer thread for random stretches of up to
 * N ms, so a test that waits by luck fails. Without the property nothing here runs and no delay is added.
 */
internal object ScanScheduleFuzz {
    val maxMs: Long =
        System.getProperty("cubentia.scheduleFuzzMs")?.let { set ->
            requireNotNull(set.toLongOrNull()?.takeIf { it >= 0 }) {
                "-Pcubentia.scheduleFuzzMs must be a non-negative integer number of milliseconds, was '$set'"
            }
        } ?: 0

    private val ioStarted = AtomicBoolean()

    private fun pause() = Thread.sleep(Random.nextLong(maxMs + 1))

    /** Once per test JVM: waves that fill every `Dispatchers.IO` thread, so work dispatched during a wave waits it out. */
    fun delayIo() {
        if (!ioStarted.compareAndSet(false, true)) return
        val width =
            System.getProperty("kotlinx.coroutines.io.parallelism")?.toIntOrNull()
                ?: maxOf(64, Runtime.getRuntime().availableProcessors())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        thread(isDaemon = true, name = "scan-fuzz-io") {
            while (true) {
                val wave = Random.nextLong(maxMs + 1)
                runBlocking { List(width) { scope.launch { Thread.sleep(wave) } }.joinAll() }
                pause()
            }
        }
    }

    /** Queues random sleeps on [executor], one at a time, until it shuts down; the first is queued before this returns. */
    fun delay(executor: ExecutorService) {
        try {
            var queued = executor.submit { pause() }
            thread(isDaemon = true, name = "scan-fuzz-analyzer") {
                try {
                    while (!executor.isShutdown) {
                        queued.get()
                        pause()
                        queued = executor.submit { pause() }
                    }
                } catch (_: RejectedExecutionException) {
                    // The scan screen closed between the check and the submit.
                }
            }
        } catch (_: RejectedExecutionException) {
            // Already shut down: nothing left to delay.
        }
    }
}

/** Builds and sets up the scan screen as every route test does, under [ScanScheduleFuzz] when it is switched on. */
internal fun setupScan(intent: Intent? = null): ActivityController<GuidedScanActivity> {
    val scan =
        if (intent == null) {
            Robolectric.buildActivity(GuidedScanActivity::class.java)
        } else {
            Robolectric.buildActivity(GuidedScanActivity::class.java, intent)
        }
    if (ScanScheduleFuzz.maxMs == 0L) return scan.setup()
    ScanScheduleFuzz.delayIo()
    scan.create()
    ScanScheduleFuzz.delay(ViewModelProvider(scan.get())[GuidedScanViewModel::class.java].analyzerExecutor)
    return scan
        .start()
        .postCreate(null)
        .resume()
        .visible()
}
