package dev.cubentia.app.camera.continuous

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.lang.management.ManagementFactory

/** GH #406 I/O matrix: nearest-rank percentiles, the fixed field order, window emission, run capacity, fps and `-` fields. */
class ContinuousStageTimingsTest {
    private val windows = mutableListOf<String>()

    private fun timings(runCapacity: Int = ContinuousStageTimings.RUN_CAPACITY) =
        ContinuousStageTimings(NanoClock { 0L }, { windows += it }, runCapacity = runCapacity)

    /** A frame that reached the mapper, every stage [stageMs] long, the analyzer [analyzerMs], starting at [startMs]. */
    private fun ContinuousStageTimings.read(
        startMs: Long,
        analyzerMs: Long,
        stageMs: Long = 1,
        fitted: Int = 1,
        observations: Int = 1,
    ) = record(ms(startMs), ms(startMs + analyzerMs), ms(stageMs), ms(stageMs), ms(stageMs), ms(stageMs), ms(stageMs), fitted, observations)

    private fun ContinuousStageTimings.skipped(
        startMs: Long,
        analyzerMs: Long,
    ) = record(ms(startMs), ms(startMs + analyzerMs), -1, -1, -1, -1, -1, 0, 0)

    private fun ms(value: Long) = value * 1_000_000L

    private fun field(
        line: String,
        name: String,
    ) = Regex("(?:^| )$name=(\\S+)").find(line)!!.groupValues[1]

    @Test
    fun `known samples give nearest-rank percentiles in the fixed field order`() {
        val t = timings()
        // 10 frames, 100 ms apart, analyzer 1..10 ms.
        for (i in 1..10) t.read(startMs = (i - 1) * 100L, analyzerMs = i.toLong(), stageMs = 2, fitted = 2, observations = 3)
        assertEquals(
            "frames=10 read=10 fps=11.0 detectorMs=2.0/2.0/2.0 inferenceMs=2.0/2.0/2.0 fitMs=2.0/2.0/2.0 sampleMs=2.0/2.0/2.0 " +
                "mapMs=2.0/2.0/2.0 analyzerMs=5.0/9.0/10.0 fitted=20 observations=30",
            t.runLine(),
        )
        assertTrue(windows.isEmpty())
    }

    /**
     * Story 10.40 part B: with the free-order reader a read frame has no mapper stage but still counts as read, and the
     * line ends with the decode time (p50/p95/max over the frames that decoded) and the number of decodes.
     */
    @Test
    fun `with the free-order reader the lines count its read frames and end with the decode time`() {
        val t = timings().apply { decodeStage = true }
        // 40 read frames 100 ms apart; every other one decodes, taking 1..20 ms. One skipped frame at the end.
        for (i in 1..40) {
            val decodeNs = if (i % 2 == 0) ms(i / 2L) else -1L
            t.record(ms((i - 1) * 100L), ms((i - 1) * 100L + 5), ms(2), ms(2), ms(2), ms(2), -1, 2, 3, decodeNs, freeOrderRead = true)
        }
        t.record(ms(4000), ms(4005), -1, -1, -1, -1, -1, 0, 0)
        val line = t.runLine()!!
        assertEquals("41", field(line, "frames"))
        assertEquals("40", field(line, "read"))
        assertEquals("80", field(line, "fitted"))
        assertEquals("120", field(line, "observations"))
        assertEquals("-", field(line, "mapMs"))
        // Nearest rank over 1..20 ms: p50 the 10th, p95 the 19th, max the 20th.
        assertEquals("10.0/19.0/20.0", field(line, "decodeMs"))
        assertEquals("20", field(line, "decodes"))
        assertTrue(line.endsWith("fitted=80 observations=120 decodeMs=10.0/19.0/20.0 decodes=20"), line)
        // The other stages keep p50/p90/max.
        assertEquals("5.0/5.0/5.0", field(line, "analyzerMs"))
    }

    @Test
    fun `a free-order window line has the decode fields, with a dash when no frame of the window decoded`() {
        val t = timings().apply { decodeStage = true }
        t.record(ms(0), ms(5), ms(2), ms(2), ms(2), ms(2), -1, 1, 1, ms(30), freeOrderRead = true)
        t.record(ms(2000), ms(2005), ms(2), ms(2), ms(2), ms(2), -1, 1, 1, -1, freeOrderRead = true)
        assertEquals(1, windows.size)
        assertTrue(windows[0].startsWith("frames=2 read=2 "), windows[0])
        assertTrue(windows[0].endsWith(" decodeMs=30.0/30.0/30.0 decodes=1"), windows[0])
        t.record(ms(2100), ms(2105), ms(2), ms(2), ms(2), ms(2), -1, 1, 1, -1, freeOrderRead = true)
        t.record(ms(4200), ms(4205), ms(2), ms(2), ms(2), ms(2), -1, 1, 1, -1, freeOrderRead = true)
        assertEquals(2, windows.size)
        assertTrue(windows[1].endsWith(" decodeMs=- decodes=0"), windows[1])
        // The run line keeps counting over the windows.
        assertEquals("1", field(t.runLine()!!, "decodes"))
    }

    @Test
    fun `without the free-order reader the lines have no decode fields`() {
        val t = timings()
        t.read(startMs = 0, analyzerMs = 7)
        assertTrue(t.runLine()!!.endsWith("fitted=1 observations=1"))
    }

    @Test
    fun `a single sample has p50 equal to p90 equal to max`() {
        val t = timings()
        t.read(startMs = 0, analyzerMs = 7, stageMs = 3)
        val line = t.runLine()!!
        assertEquals("7.0/7.0/7.0", field(line, "analyzerMs"))
        assertEquals("3.0/3.0/3.0", field(line, "fitMs"))
        assertEquals("142.9", field(line, "fps"))
    }

    @Test
    fun `a skipped frame counts only in frames and analyzer and stages without samples print a dash`() {
        val t = timings()
        t.skipped(startMs = 0, analyzerMs = 4)
        assertEquals(
            "frames=1 read=0 fps=250.0 detectorMs=- inferenceMs=- fitMs=- sampleMs=- mapMs=- analyzerMs=4.0/4.0/4.0 fitted=0 observations=0",
            t.runLine(),
        )
        t.read(startMs = 10, analyzerMs = 6)
        val line = t.runLine()!!
        assertEquals("2", field(line, "frames"))
        assertEquals("1", field(line, "read"))
        assertEquals("1.0/1.0/1.0", field(line, "detectorMs"))
        assertEquals("4.0/6.0/6.0", field(line, "analyzerMs"))
    }

    @Test
    fun `fps over a zero-length span is a dash and no frame means no run line`() {
        val t = timings()
        assertNull(t.runLine())
        t.skipped(startMs = 5, analyzerMs = 0)
        assertEquals("-", field(t.runLine()!!, "fps"))
    }

    @Test
    fun `a window line is emitted once 2 s have passed since the window's first frame, then the window restarts`() {
        val t = timings()
        // Frames every 500 ms, 10 ms long: the frame starting at 2000 ms ends 2010 ms after the first frame's start.
        for (i in 0..3) t.read(startMs = i * 500L, analyzerMs = 10)
        assertTrue(windows.isEmpty())
        t.read(startMs = 2000, analyzerMs = 20)
        assertEquals(1, windows.size)
        assertEquals("5", field(windows[0], "frames"))
        assertEquals("10.0/20.0/20.0", field(windows[0], "analyzerMs"))
        assertEquals("2.5", field(windows[0], "fps"))

        // The next window starts at the next frame.
        for (i in 5..8) t.read(startMs = i * 500L, analyzerMs = 30)
        assertEquals(1, windows.size)
        t.skipped(startMs = 4500, analyzerMs = 1)
        assertEquals(2, windows.size)
        assertEquals("5", field(windows[1], "frames"))
        assertEquals("4", field(windows[1], "read"))
        assertEquals("30.0/30.0/30.0", field(windows[1], "analyzerMs"))

        // The run line is not cleared by a window.
        assertEquals("10", field(t.runLine()!!, "frames"))
    }

    @Test
    fun `over capacity the run percentiles cover the latest samples while the counts cover every frame`() {
        val t = timings()
        for (i in 1..5000) t.read(startMs = i * 10L, analyzerMs = i.toLong())
        val line = t.runLine()!!
        assertEquals("5000", field(line, "frames"))
        assertEquals("5000", field(line, "read"))
        // Latest 4096 samples are 905..5000 ms: p50 = sorted[2047], p90 = sorted[3686].
        assertEquals("2952.0/4591.0/5000.0", field(line, "analyzerMs"))
    }

    @Test
    fun `an idle gap above the pause threshold leaves the fps span of the run line`() {
        val t = timings()
        // Two spans of 10 frames, 100 ms apart, with a minute between them: 20 frames over 2 * 910 ms.
        for (i in 0..9) t.read(startMs = i * 100L, analyzerMs = 10)
        for (i in 0..9) t.read(startMs = 60_000 + i * 100L, analyzerMs = 10)
        val line = t.runLine()!!
        assertEquals("20", field(line, "frames"))
        assertEquals("11.0", field(line, "fps"))
        assertEquals("10.0/10.0/10.0", field(line, "analyzerMs"))
    }

    @Test
    fun `a window that spans a pause counts only its analysed time`() {
        val t = timings()
        t.read(startMs = 0, analyzerMs = 100)
        t.read(startMs = 100, analyzerMs = 100)
        t.read(startMs = 30_000, analyzerMs = 100)
        // The window interval runs on the clock, so the frame after the pause closes it: 3 frames over 300 ms.
        assertEquals("10.0", field(windows.single(), "fps"))
        // The next window starts clean: the pause is not subtracted twice.
        for (i in 0..4) t.read(startMs = 31_000 + i * 500L, analyzerMs = 100)
        assertEquals("2.4", field(windows[1], "fps"))
    }

    @Test
    fun `only idle time above the threshold is a pause`() {
        val threshold = ContinuousStageTimings.PAUSE_THRESHOLD_NS / 1_000_000
        val atThreshold = timings()
        atThreshold.read(startMs = 0, analyzerMs = 500)
        atThreshold.read(startMs = 500 + threshold, analyzerMs = 500)
        assertEquals("1.0", field(atThreshold.runLine()!!, "fps"))
        val above = timings()
        above.read(startMs = 0, analyzerMs = 500)
        above.read(startMs = 501 + threshold, analyzerMs = 500)
        assertEquals("2.0", field(above.runLine()!!, "fps"))
    }

    @Test
    fun `slow analysis and skipped frames are not pauses`() {
        val slow = timings()
        slow.read(startMs = 0, analyzerMs = 5_000)
        slow.read(startMs = 5_000, analyzerMs = 5_000)
        assertEquals("0.2", field(slow.runLine()!!, "fps"))
        // Skipped frames 900 ms apart keep the gap between the read frames under the threshold.
        val skipping = timings()
        skipping.read(startMs = 0, analyzerMs = 100)
        for (i in 1..3) skipping.skipped(startMs = i * 900L, analyzerMs = 1)
        skipping.read(startMs = 3_600, analyzerMs = 100)
        assertEquals("1.4", field(skipping.runLine()!!, "fps"))
    }

    @Test
    fun `recording does not allocate`() {
        val bean = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean
        assumeTrue(bean != null && bean.isThreadAllocatedMemorySupported)
        bean!!.isThreadAllocatedMemoryEnabled = true
        val t = timings()
        // Warm up (class loading, JIT) without reaching the 2 s window.
        for (i in 0 until 1_000) t.record(i.toLong(), i + 1L, 1, 1, 1, 1, 1, 1, 9)
        val before = bean.currentThreadAllocatedBytes
        for (i in 0 until 10_000) t.record(i.toLong(), i + 1L, 1, 1, 1, 1, 1, 1, 9)
        val allocated = bean.currentThreadAllocatedBytes - before
        assertTrue(windows.isEmpty())
        assertTrue(allocated < 64 * 1024, "allocated $allocated bytes")
    }
}
