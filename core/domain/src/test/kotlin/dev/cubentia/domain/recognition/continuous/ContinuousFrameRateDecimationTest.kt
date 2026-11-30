package dev.cubentia.domain.recognition.continuous

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.Face
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * GH #412: verifies frame-rate-scaled tracking tolerance and time-based streak limits in [ContinuousFaceletMapper]
 * across decimated [SyntheticCubeStream] replays (30 fps / 15 fps / 10 fps) and the I/O & edge-case matrix.
 */
class ContinuousFrameRateDecimationTest {
    private data class DecimationResult(
        val correct: Int,
        val wrong: Int,
        val maxTransientWrong: Int,
        val lastSnapshot: ContinuousScanSnapshot,
        val twistFrame: Int?,
        val merges: Int,
        val trackingBreaks: Int,
        val pendingFragments: Int,
    )

    private fun runDecimated(
        frames: List<SyntheticCubeStream.SyntheticFrame>,
        truth: Map<Face, List<Color>>,
        stride: Int,
        frameIntervalMs: Long?,
    ): DecimationResult {
        val mapper = ContinuousFaceletMapper()

        var maxTransientWrong = 0
        var lastSnap: ContinuousScanSnapshot? = null
        var firstTwistFrame: Int? = null
        var trackingBreaks = 0

        for (i in frames.indices step stride) {
            val fr = frames[i]
            val dt = if (i == 0) null else frameIntervalMs
            val hadTrackedMaster = mapper.hasTrackedMaster
            val snap = mapper.processFrame(fr.frameIndex, fr.detections, frameIntervalMs = dt)
            lastSnap = snap
            if (snap.twistDetected && firstTwistFrame == null) {
                firstTwistFrame = (snap as? ContinuousScanSnapshot.TwistDetected)?.twistFrame ?: fr.frameIndex
            }
            val (_, wrong) = scoreNet(snap.net, truth)
            if (wrong > maxTransientWrong) maxTransientWrong = wrong
            if (hadTrackedMaster && !mapper.hasTrackedMaster) trackingBreaks++
        }

        val finalSnap = requireNotNull(lastSnap)
        val (correct, wrong) = scoreNet(finalSnap.net, truth)
        return DecimationResult(
            correct = correct,
            wrong = wrong,
            maxTransientWrong = maxTransientWrong,
            lastSnapshot = finalSnap,
            twistFrame = firstTwistFrame,
            merges = mapper.reappearanceMergeCount,
            trackingBreaks = trackingBreaks,
            pendingFragments = mapper.pendingFragmentsStarted,
        )
    }

    private fun scoreNet(
        pred: Map<Face, List<Color?>>,
        truth: Map<Face, List<Color>>,
    ): Pair<Int, Int> {
        var correct = 0
        var wrong = 0
        for (f in Face.entries) {
            val pList = pred.getValue(f)
            val tList = truth.getValue(f)
            for (i in 0 until 9) {
                val p = pList[i]
                if (p != null) {
                    if (p == tList[i]) correct++ else wrong++
                }
            }
        }
        return correct to wrong
    }

    private fun squareObs(
        x: Double,
        y: Double,
        size: Double = 120.0,
        rgb: RgbColor = RgbColor(40.0, 175.0, 75.0),
        cellRgbs: List<RgbColor> = List(9) { rgb },
    ): QuadObservation =
        QuadObservation(
            quad =
                Quad2D(
                    listOf(
                        Point2D(x, y),
                        Point2D(x + size, y),
                        Point2D(x + size, y + size),
                        Point2D(x, y + size),
                    ),
                ),
            cellRgbs = cellRgbs,
            cellQualities = List(9) { 0.95 },
            hasGlare = false,
            sharpness = 0.9,
        )

    private fun seedTrackedMaster(
        mapper: ContinuousFaceletMapper,
        obs: QuadObservation,
        frameIntervalMs: Long? = null,
    ) {
        mapper.processFrame(0, listOf(obs), frameIntervalMs = null)
        val s1 = mapper.processFrame(1, listOf(obs), frameIntervalMs = frameIntervalMs)
        assertEquals(1, s1.trackedQuads.size, "Master should be tracking after 2 frames")
    }

    @Test
    fun `reports full-rate and decimated tracking and completion with and without scaling`() {
        val scenarios = SyntheticCubeStream.buildScenarios()
        println("scenario,stride,interval_ms,tracking_breaks,pending_fragments,merges,correct,wrong,peak_wrong,twist_frame,missing")
        for ((idx, scenario) in scenarios.withIndex()) {
            val frames = SyntheticCubeStream.generateSequence(scenario)
            val truth = SyntheticCubeStream.stateToNet(scenario.state)
            // 33 ms approximates 29 fps (S24 FE), 72 ms is inside the Lenovo range, and 100 ms is a stress cadence.
            for ((stride, intervalMs) in listOf(1 to 33L, 2 to 72L, 3 to 100L)) {
                val baseline = runDecimated(frames, truth, stride, frameIntervalMs = null)
                val scaled = runDecimated(frames, truth, stride, frameIntervalMs = intervalMs)
                val label = "${scenario.name} stride=$stride"
                for ((timing, result) in listOf("fixed" to baseline, intervalMs.toString() to scaled)) {
                    val missing =
                        result.lastSnapshot.net
                            .mapValues { (_, cells) -> cells.count { it == null } }
                            .filterValues { it > 0 }
                    println(
                        "${scenario.name},$stride,$timing,${result.trackingBreaks},${result.pendingFragments}," +
                            "${result.merges},${result.correct},${result.wrong},${result.maxTransientWrong},${result.twistFrame},$missing",
                    )
                }
                assertEquals(0, scaled.wrong, "$label final wrong")
                assertEquals(0, scaled.maxTransientWrong, "$label peak wrong")
                if (idx == 6) {
                    assertInstanceOf(ContinuousScanSnapshot.TwistDetected::class.java, scaled.lastSnapshot, label)
                    val twistFrame = requireNotNull(scaled.twistFrame)
                    assertTrue(twistFrame >= requireNotNull(scenario.twistAtFrame), label)
                    if (stride > 1) assertTrue(twistFrame < requireNotNull(baseline.twistFrame), label)
                } else if (stride == 1 || (stride == 2 && idx != 4) || idx in setOf(3, 5)) {
                    assertEquals(54, scaled.correct, label)
                    assertInstanceOf(ContinuousScanSnapshot.Complete::class.java, scaled.lastSnapshot, label)
                }
                if (idx == 4) {
                    assertTrue(scaled.correct >= baseline.correct, "$label scaled tracking lost usable readings")
                    assertTrue(scaled.trackingBreaks <= baseline.trackingBreaks, "$label scaled tracking broke more often")
                }
                if (stride == 2 && idx == 3) {
                    assertTrue(baseline.wrong > 0, "$label fixed thresholds should misread the regrip")
                    assertTrue(scaled.pendingFragments < baseline.pendingFragments, "$label scaled tracking should start fewer fragments")
                }
            }
        }
    }

    @Test
    fun `matchToTracked displacement scales with interval and clamps to 42 to 90 percent of edgeLen`() {
        val base = squareObs(x = 100.0, y = 100.0, size = 100.0)

        fun matchesAfterShift(
            shiftPx: Double,
            intervalMs: Long?,
        ): Boolean {
            val mapper = ContinuousFaceletMapper()
            seedTrackedMaster(mapper, base, frameIntervalMs = intervalMs)
            val shifted = squareObs(x = 100.0 + shiftPx, y = 100.0, size = 100.0)
            val snap = mapper.processFrame(2, listOf(shifted), frameIntervalMs = intervalMs)
            return snap.pendingFragmentFaces == 0
        }

        // Null (nominal) and 33 ms: exact 0.42 * edgeLen
        assertTrue(matchesAfterShift(40.0, null))
        assertFalse(matchesAfterShift(45.0, null))
        assertTrue(matchesAfterShift(40.0, 33L))
        assertFalse(matchesAfterShift(45.0, 33L))

        // 16 ms (60 fps): rateScale clamped >= 1.0, never shrinks below 0.42 * edgeLen
        assertTrue(matchesAfterShift(40.0, 16L))
        assertFalse(matchesAfterShift(45.0, 16L))

        // 67 ms (~15 fps): ~0.84 * edgeLen
        assertTrue(matchesAfterShift(75.0, 67L))
        assertFalse(matchesAfterShift(88.0, 67L))

        // 100 ms (~10 fps) and 600 ms (clamped to 500 ms): capped at 0.90 * edgeLen
        assertTrue(matchesAfterShift(88.0, 100L))
        assertFalse(matchesAfterShift(95.0, 100L))
        assertTrue(matchesAfterShift(88.0, 600L))
        assertFalse(matchesAfterShift(95.0, 600L))
    }

    @Test
    fun `wider motion match requires usable centre colours while a nearby match can bridge occlusion`() {
        val base = squareObs(x = 100.0, y = 100.0, size = 100.0)
        val obscured = List(9) { cell -> if (cell == 4) 0.10 else 0.95 }

        fun matchesAfterShift(
            shiftPx: Double,
            previous: QuadObservation,
            currentQualities: List<Double>,
        ): Boolean {
            val mapper = ContinuousFaceletMapper()
            seedTrackedMaster(mapper, previous)
            val moved = squareObs(x = 100.0 + shiftPx, y = 100.0, size = 100.0).copy(cellQualities = currentQualities)
            return mapper.processFrame(2, listOf(moved), frameIntervalMs = 100L).pendingFragmentFaces == 0
        }

        assertTrue(matchesAfterShift(30.0, base, obscured))
        assertFalse(matchesAfterShift(70.0, base, obscured))
        assertFalse(matchesAfterShift(70.0, base.copy(cellQualities = obscured), base.cellQualities))
        assertTrue(matchesAfterShift(70.0, base, base.cellQualities))
    }

    @Test
    fun `msSinceTrackedUpdate accumulates across a single empty frame so recovery scales maxDisp`() {
        val base = squareObs(x = 100.0, y = 100.0, size = 100.0)
        val mapper = ContinuousFaceletMapper()
        seedTrackedMaster(mapper, base, frameIntervalMs = 33L)

        // One empty frame at 33 ms: tracking survives, msSinceTrackedUpdate becomes 33 ms.
        val emptySnap = mapper.processFrame(2, emptyList(), frameIntervalMs = 33L)
        assertEquals(1, mapper.emptyFrameStreak)
        assertTrue(emptySnap.trackedQuads.isEmpty())

        // Next frame at 33 ms: total elapsed = 66 ms -> rateScale = 1.98 -> maxDisp = 83.16 px.
        val shifted = squareObs(x = 170.0, y = 100.0, size = 100.0)
        val recovered = mapper.processFrame(3, listOf(shifted), frameIntervalMs = 33L)
        assertEquals(0, recovered.pendingFragmentFaces, "Should match master using accumulated 66 ms elapsed time")
    }

    @Test
    fun `empty streak clears tracking at time-scaled frame counts with minimum floor and large-gap single-frame loss`() {
        val base = squareObs(x = 100.0, y = 100.0, size = 100.0)

        fun emptiesUntilTrackingCleared(intervalMs: Long?): Int {
            for (k in 1..10) {
                val probeMapper = ContinuousFaceletMapper()
                seedTrackedMaster(probeMapper, base, frameIntervalMs = intervalMs)
                for (j in 1..k) {
                    probeMapper.processFrame(1 + j, emptyList(), frameIntervalMs = intervalMs)
                }
                val after = probeMapper.processFrame(2 + k, listOf(base), frameIntervalMs = intervalMs)
                if (after.pendingFragmentFaces > 0) return k
            }
            return -1
        }

        assertEquals(3, emptiesUntilTrackingCleared(null))
        assertEquals(3, emptiesUntilTrackingCleared(33L))
        assertEquals(2, emptiesUntilTrackingCleared(67L))
        assertEquals(2, emptiesUntilTrackingCleared(100L))
        assertEquals(7, emptiesUntilTrackingCleared(16L))
        assertEquals(1, emptiesUntilTrackingCleared(600L))
    }

    @Test
    fun `masterMissStreak scales with interval, survives 1 miss at 100 ms, and clears on 2nd miss or 600 ms gap`() {
        val base = squareObs(x = 100.0, y = 100.0, size = 100.0, rgb = RgbColor(40.0, 175.0, 75.0))
        val unrelated = squareObs(x = 500.0, y = 500.0, size = 100.0, rgb = RgbColor(210.0, 45.0, 45.0))

        fun missesUntilMasterCleared(intervalMs: Long?): Int {
            for (k in 1..10) {
                val mapper = ContinuousFaceletMapper()
                seedTrackedMaster(mapper, base, frameIntervalMs = intervalMs)
                for (j in 1..k) {
                    mapper.processFrame(1 + j, listOf(unrelated), frameIntervalMs = intervalMs)
                }
                // If master.tracked is still alive, returning `base` re-matches master and cancels pending (0).
                // If master.tracked was cleared, `base` cannot re-match master directly (pending stays > 0).
                val after = mapper.processFrame(2 + k, listOf(base), frameIntervalMs = intervalMs)
                if (after.pendingFragmentFaces > 0) return k
            }
            return -1
        }

        assertEquals(3, missesUntilMasterCleared(null))
        assertEquals(3, missesUntilMasterCleared(33L))
        assertEquals(2, missesUntilMasterCleared(67L))
        assertEquals(2, missesUntilMasterCleared(100L))
        assertEquals(1, missesUntilMasterCleared(600L))
    }

    @Test
    fun `twist streak scales with interval and enforces 2-frame minimum floor even on 600 ms gaps`() {
        val green = RgbColor(40.0, 175.0, 75.0)
        val red = RgbColor(210.0, 45.0, 45.0)
        val stableObs = squareObs(x = 100.0, y = 100.0, size = 120.0, rgb = green)
        val twistedCells = List(9) { idx -> if (idx in 0..2) red else green }
        val twistedObs = squareObs(x = 100.0, y = 100.0, size = 120.0, cellRgbs = twistedCells)

        fun twistFramesToLatch(intervalMs: Long?): Int {
            val mapper = ContinuousFaceletMapper()
            for (f in 0 until 8) {
                mapper.processFrame(f, listOf(stableObs), frameIntervalMs = if (f == 0) null else intervalMs)
            }
            for (k in 1..15) {
                val snap = mapper.processFrame(7 + k, listOf(twistedObs), frameIntervalMs = intervalMs)
                if (snap.twistDetected) return k
            }
            return -1
        }

        assertEquals(5, twistFramesToLatch(null))
        assertEquals(5, twistFramesToLatch(33L))
        assertEquals(3, twistFramesToLatch(67L))
        assertEquals(2, twistFramesToLatch(100L))
        assertEquals(11, twistFramesToLatch(16L))
        assertEquals(-1, twistFramesToLatch(600L), "A pause interrupts consecutive twist evidence")
    }

    @Test
    fun `missing timing uses nominal duration during a timed loss streak`() {
        val mapper = ContinuousFaceletMapper()
        val face = squareObs(x = 100.0, y = 100.0)
        seedTrackedMaster(mapper, face, frameIntervalMs = 16L)
        mapper.processFrame(2, emptyList(), frameIntervalMs = 16L)
        mapper.processFrame(3, emptyList(), frameIntervalMs = 16L)
        mapper.processFrame(4, emptyList())
        assertTrue(mapper.hasTrackedMaster, "32 ms plus a 33 ms fallback is below the loss threshold")
        mapper.processFrame(5, emptyList(), frameIntervalMs = 35L)
        assertFalse(mapper.hasTrackedMaster)
    }

    @Test
    fun `tentative pending fragment has nominal time to recover at high frame rates`() {
        val master = squareObs(x = 100.0, y = 100.0)
        val pending = squareObs(x = 400.0, y = 100.0)
        val unrelated = squareObs(x = 700.0, y = 100.0)
        val mapper = ContinuousFaceletMapper()
        seedTrackedMaster(mapper, master, frameIntervalMs = 33L)
        val before =
            mapper
                .processFrame(2, listOf(pending), frameIntervalMs = 16L)
                .trackedQuads
                .single()
                .quad
        repeat(2) { i ->
            val snapshot = mapper.processFrame(3 + i, listOf(unrelated), frameIntervalMs = 16L)
            assertEquals(before, snapshot.trackedQuads.single().quad)
        }
        val expired = mapper.processFrame(5, listOf(unrelated), frameIntervalMs = 16L)
        assertEquals(unrelated.quad, expired.trackedQuads.single().quad)
    }

    @Test
    fun `confirmed pending fragment survives a brief miss and expires on one long miss`() {
        val master = squareObs(x = 100.0, y = 100.0)
        val pending = squareObs(x = 400.0, y = 100.0, rgb = RgbColor(210.0, 45.0, 45.0))
        val other = squareObs(x = 700.0, y = 100.0, rgb = RgbColor(28.0, 86.0, 206.0))

        fun pendingReplacement(intervalMs: Long): Boolean {
            val mapper = ContinuousFaceletMapper()
            seedTrackedMaster(mapper, master, frameIntervalMs = 33L)
            mapper.processFrame(2, listOf(master), frameIntervalMs = 33L)
            repeat(2) { mapper.processFrame(3 + it, emptyList(), frameIntervalMs = 67L) }
            mapper.processFrame(5, listOf(pending), frameIntervalMs = 67L)
            val before = mapper.processFrame(6, listOf(pending), frameIntervalMs = 67L)
            val after = mapper.processFrame(7, listOf(other), frameIntervalMs = intervalMs)
            return before.trackedQuads.single().quad != after.trackedQuads.single().quad
        }

        assertFalse(pendingReplacement(249L))
        assertTrue(pendingReplacement(250L))
    }

    @Test
    fun `reset clears frameIntervalMs and streak timers`() {
        val mapper = ContinuousFaceletMapper()
        val obs = squareObs(x = 100.0, y = 100.0, size = 100.0)
        mapper.processFrame(0, listOf(obs), frameIntervalMs = 67L)
        assertEquals(67L, mapper.frameIntervalMs)

        mapper.reset()
        assertNull(mapper.frameIntervalMs)
        assertEquals(0, mapper.emptyFrameStreak)
    }
}
