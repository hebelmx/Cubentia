package dev.cubentia.app

import dev.cubentia.app.camera.continuous.ContinuousStageTimings
import dev.cubentia.app.camera.continuous.NanoClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import java.io.File

/** GH #406: the debug `quickScan timing window` and `quickScan timing run` lines `evaluateQuickScan` parses. */
@RunWith(RobolectricTestRunner::class)
class ScanDiagnosticsTimingLineTest {
    private val body =
        "frames=120 read=110 fps=29.8 detectorMs=21.0/30.5/41.2 inferenceMs=18.0/26.1/37.9 fitMs=0.4/0.9/2.1 " +
            "sampleMs=1.2/2.0/3.3 mapMs=- analyzerMs=24.0/33.8/45.0 fitted=140 observations=135 decodeMs=2.1/6.4/9.0 decodes=31"

    @Before fun clear() = ShadowLog.clear()

    private fun lines() = ShadowLog.getLogsForTag(ScanDiagnostics.TAG).map { it.msg }

    @Test fun `a window line carries the body after its prefix`() {
        ScanDiagnostics.onQuickScanTimingWindow(body)
        assertEquals(listOf("quickScan timing window $body"), lines())
    }

    @Test fun `a null run body logs nothing`() {
        ScanDiagnostics.onQuickScanTimingRun(null)
        assertTrue(lines().isEmpty())
    }

    /**
     * GH #498: the producer side of the shared fixture. `QuickScanMeasurementTest` parses the same file, so a change to
     * the line's format fails here, and a change to the fixture or the parser fails there. Story 10.42: the fixture also
     * keeps the lines logged before the mapper was removed (a timed `mapMs`, no `decodeMs`), which older logs have and
     * the parser must still read; the accumulator produces the lines that carry `decodes=`.
     */
    @Test fun `the run lines the accumulator produces are the shared fixture lines up to the device`() {
        val full = timings()
        for (i in 1..10) {
            val startNs = (i - 1) * 100 * MS
            // The reader decodes on every second read frame.
            val decodeNs = if (i % 2 == 0) i * MS else -1
            full.record(startNs, startNs + (20 + i) * MS, (10 + i) * MS, (8 + i) * MS, i * MS / 10, i * MS / 5, 2, 3, decodeNs, true)
        }
        full.record(1_000 * MS, 1_004 * MS, -1, -1, -1, -1, 0, 0, -1, false)
        val skippedOnly = timings()
        skippedOnly.record(5 * MS, 5 * MS, -1, -1, -1, -1, 0, 0, -1, false)

        ScanDiagnostics.onQuickScanTimingRun(full.runLine())
        ScanDiagnostics.onQuickScanTimingRun(skippedOnly.runLine())

        val logged = lines()
        logged.forEach { assertTrue(it, Regex(".* device=[A-Za-z0-9-]+").matches(it)) }
        assertEquals(fixtureLines().map(::withoutDevice), logged.map(::withoutDevice))
    }

    private fun timings() = ContinuousStageTimings(NanoClock { 0L }, {})

    private fun withoutDevice(line: String) = line.substringBeforeLast(" device=")

    private fun fixtureLines(): List<String> =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, FIXTURE) }
            .first { it.isFile }
            .readLines()
            .filter { " decodes=" in it }

    private companion object {
        const val MS = 1_000_000L
        const val FIXTURE = "Fixtures/diagnostics/quick-scan-timing-run-lines.txt"
    }

    @Test fun `the timing run line is logged before the quick scan run line`() {
        ScanDiagnostics.onQuickScanTimingRun(body)
        ScanDiagnostics.onQuickScanRun(ScanDiagnostics.startRun(), 0, 0, "ACCEPTED")
        val logged = lines()
        assertEquals(2, logged.size)
        assertTrue(logged[0], logged[0].startsWith("quickScan timing run frames="))
        assertTrue(logged[1], logged[1].startsWith("quickScan run elapsedMs="))
    }
}
