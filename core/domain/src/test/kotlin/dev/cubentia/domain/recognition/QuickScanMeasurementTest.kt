package dev.cubentia.domain.recognition

import dev.cubentia.domain.recognition.evaluation.quickscan.QuickScanMeasurement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class QuickScanMeasurementTest {
    @Test
    fun `recommendation includes the 95 percent boundary and excludes slow edited and cancelled runs`() {
        val good = "D/CubentiaScanDiag: quickScan run elapsedMs=14999 fallbackFaces=1 repromptFaces=1 corrections=3 outcome=ACCEPTED"
        val slow = good.replace("14999", "15000")
        val edited = good.replace("corrections=3", "corrections=4")
        val cancelled = good.replace("ACCEPTED", "CANCELLED")
        val ga = QuickScanMeasurement.measure((List(19) { good } + slow + "quickScan frame detected=true").asSequence())
        assertEquals(QuickScanMeasurement.Report(20, 19, 20, 20), ga)
        assertTrue("Recommendation: GA" in ga.markdown())
        val beta = QuickScanMeasurement.measure(sequenceOf(good, slow, edited, cancelled))
        assertEquals(1, beta.successes)
        assertEquals("BETA", beta.recommendation)
        assertEquals("BETA", QuickScanMeasurement.measure(emptySequence()).recommendation)
    }

    @Test
    fun `extended records retain the timing result`() {
        val record = "quickScan run elapsedMs=14999 fallbackFaces=0 repromptFaces=0 corrections=0 outcome=ACCEPTED"
        val state = "W".repeat(54)
        val report = QuickScanMeasurement.measure(sequenceOf("$record state=$state initial=$state device=SM-S721U1"))
        assertEquals(QuickScanMeasurement.Report(1, 1, 0, 0), report)
    }

    @Test
    fun `a run marked as ended from an early review is parsed like any other run`() {
        // The debug run line adds earlyReview=1 after the outcome (Story 10.32); the measurement does not read the mark.
        val record = "quickScan run elapsedMs=14999 fallbackFaces=0 repromptFaces=0 corrections=2 outcome=ACCEPTED earlyReview=1"
        val report = QuickScanMeasurement.measure(sequenceOf("D/CubentiaScanDiag: $record device=SM-S721U1"))
        assertEquals(QuickScanMeasurement.Report(1, 1, 0, 0), report)
    }

    @Test
    fun `untimed records count as unsuccessful runs`() {
        val report =
            QuickScanMeasurement.measure(
                sequenceOf("quickScan run elapsedMs=- fallbackFaces=0 repromptFaces=0 corrections=0 outcome=CANCELLED"),
            )
        assertEquals(QuickScanMeasurement.Report(1, 0, 0, 0), report)
    }

    /**
     * GH #498: the parser side of the shared fixture of debug `quickScan timing run` lines: a full run, then a run of one
     * skipped frame, each in two shapes. Lines 1-2 are the shape logged before Story 10.42 (a timed `mapMs`, no decode
     * fields), which older logs have; lines 3-4 (with `decodes=`) are what the app logs now, and
     * `ScanDiagnosticsTimingLineTest` (`:app`) pins that the app emits exactly those.
     */
    private val timingLines: List<String> =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "Fixtures/diagnostics/quick-scan-timing-run-lines.txt") }
            .first { it.isFile }
            .readLines()
            .filter { it.isNotBlank() }
    private val timing = "D/CubentiaScanDiag: ${timingLines[0]}"
    private val runLine =
        "D/CubentiaScanDiag: quickScan run elapsedMs=9000 fallbackFaces=0 repromptFaces=0 corrections=0 outcome=ACCEPTED device=SM-S721U1"

    @Test
    fun `a timing line attaches to the following run and a run without one counts as missing`() {
        val report = QuickScanMeasurement.measure(sequenceOf(runLine, timing, "quickScan timing window frames=1", runLine, runLine))
        assertEquals(3, report.runs)
        assertEquals(3, report.successes)
        assertEquals(2, report.runsMissingTimings)
        val t = report.runTimings.single()
        assertEquals(2, t.run)
        assertEquals(11, t.frames)
        assertEquals(10, t.read)
        assertEquals(11.0, t.fps)
        assertEquals(QuickScanMeasurement.Percentiles(15.0, 19.0, 20.0), t.detectorMs)
        assertEquals(QuickScanMeasurement.Percentiles(13.0, 17.0, 18.0), t.inferenceMs)
        assertEquals(QuickScanMeasurement.Percentiles(0.5, 0.9, 1.0), t.fitMs)
        assertEquals(QuickScanMeasurement.Percentiles(1.0, 1.8, 2.0), t.sampleMs)
        assertEquals(QuickScanMeasurement.Percentiles(0.5, 0.9, 1.0), t.mapMs)
        assertEquals(QuickScanMeasurement.Percentiles(25.0, 29.0, 30.0), t.analyzerMs)
    }

    @Test
    fun `a timing line without a following run is not attached`() {
        val report = QuickScanMeasurement.measure(sequenceOf(runLine, timing))
        assertEquals(1, report.runs)
        assertTrue(report.runTimings.isEmpty())
        assertEquals(1, report.runsMissingTimings)
    }

    @Test
    fun `dash fields parse as null`() {
        val t = QuickScanMeasurement.measure(sequenceOf(timingLines[1], runLine)).runTimings.single()
        assertEquals(null, t.fps)
        assertEquals(null, t.detectorMs)
        assertEquals(null, t.inferenceMs)
        assertEquals(null, t.fitMs)
        assertEquals(null, t.sampleMs)
        assertEquals(null, t.mapMs)
        assertEquals(QuickScanMeasurement.Percentiles(0.0, 0.0, 0.0), t.analyzerMs)
    }

    /**
     * Story 10.42: every fixture line the app emits now (those with `decodes=`) parses when a run line follows, with no
     * mapper stage. The parser reads past the decode fields: [QuickScanMeasurement.RunTiming] does not carry them.
     */
    @Test
    fun `every fixture line the app now emits attaches to its run with no mapper stage`() {
        val emitted = timingLines.filter { " decodes=" in it }
        assertEquals(2, emitted.size)
        val timings = emitted.map { QuickScanMeasurement.measure(sequenceOf(it, runLine)).runTimings.single() }
        timings.forEach { assertEquals(null, it.mapMs) }
        val (full, skipped) = timings
        assertEquals(11, full.frames)
        assertEquals(10, full.read)
        assertEquals(11.0, full.fps)
        assertEquals(QuickScanMeasurement.Percentiles(15.0, 19.0, 20.0), full.detectorMs)
        assertEquals(QuickScanMeasurement.Percentiles(1.0, 1.8, 2.0), full.sampleMs)
        assertEquals(QuickScanMeasurement.Percentiles(25.0, 29.0, 30.0), full.analyzerMs)
        assertEquals(1, skipped.frames)
        assertEquals(0, skipped.read)
        assertEquals(null, skipped.detectorMs)
        assertEquals(QuickScanMeasurement.Percentiles(0.0, 0.0, 0.0), skipped.analyzerMs)
    }

    /**
     * Story 10.40: the free-order reader's run line, as `ContinuousStageTimings` builds it: no mapper stage (`mapMs=-`)
     * and the decode stage's two fields after `observations=`, before the device.
     */
    @Test
    fun `a free-order timing line with its decode fields parses, with no mapper stage`() {
        val freeOrder =
            "D/CubentiaScanDiag: quickScan timing run frames=412 read=410 fps=27.4 detectorMs=15.0/19.0/20.0 " +
                "inferenceMs=13.0/17.0/18.0 fitMs=0.5/0.9/1.0 sampleMs=1.0/1.8/2.0 mapMs=- analyzerMs=25.0/29.0/30.0 " +
                "fitted=700 observations=690 decodeMs=16.3/31.7/31.7 decodes=12 device=SM-S721U1"
        val report = QuickScanMeasurement.measure(sequenceOf(freeOrder, runLine))
        assertEquals(1, report.runs)
        assertEquals(0, report.runsMissingTimings)
        val t = report.runTimings.single()
        assertEquals(412, t.frames)
        assertEquals(410, t.read)
        assertEquals(27.4, t.fps)
        assertEquals(QuickScanMeasurement.Percentiles(15.0, 19.0, 20.0), t.detectorMs)
        assertEquals(QuickScanMeasurement.Percentiles(1.0, 1.8, 2.0), t.sampleMs)
        assertEquals(null, t.mapMs)
        assertEquals(QuickScanMeasurement.Percentiles(25.0, 29.0, 30.0), t.analyzerMs)
        // The same line without a decode stage sample.
        val none = freeOrder.replace("decodeMs=16.3/31.7/31.7 decodes=12", "decodeMs=- decodes=0")
        assertEquals(1, QuickScanMeasurement.measure(sequenceOf(none, runLine)).runTimings.size)
    }

    @Test
    fun `the markdown lists each run's timings and the runs missing them`() {
        val markdown = QuickScanMeasurement.measure(sequenceOf(timing, runLine, runLine)).markdown()
        assertTrue("- Runs missing timings: 1" in markdown, markdown)
        assertTrue(
            "| Run | Frames | Read | fps | detector ms | inference ms | fit ms | sample ms | map ms | analyzer ms |" in markdown,
            markdown,
        )
        assertTrue(
            "| 1 | 11 | 10 | 11.0 | 15.0/19.0/20.0 | 13.0/17.0/18.0 | 0.5/0.9/1.0 | 1.0/1.8/2.0 | 0.5/0.9/1.0 | 25.0/29.0/30.0 |" in
                markdown,
            markdown,
        )
        val untimed = QuickScanMeasurement.measure(sequenceOf(runLine)).markdown()
        assertTrue("- Runs missing timings: 1" in untimed, untimed)
        assertTrue("| Run |" !in untimed, untimed)
    }
}
