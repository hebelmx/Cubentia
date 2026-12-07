package dev.cubentia.app.camera.continuous

import dev.cubentia.app.camera.ContinuousFrameTap
import dev.cubentia.app.camera.ContinuousSessionSetup
import dev.cubentia.app.camera.ContinuousSessionTags
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterDetector
import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.app.camera.YuvFrame
import dev.cubentia.app.camera.YuvPlane
import dev.cubentia.app.camera.debugview.QuickScanDebugProbe
import dev.cubentia.app.camera.debugview.overlay
import dev.cubentia.app.camera.session.ContinuousSessionWriter
import dev.cubentia.app.flags.QuickScanReaderSwitch
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.ScanReview
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.FittedFace
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFormat
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFrame
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.FreeOrderSessionCheck
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import dev.cubentia.domain.recognition.continuous.session.SessionOutcome
import dev.cubentia.domain.recognition.continuous.session.SessionPartition
import dev.cubentia.domain.recognition.continuous.session.SessionReader
import dev.cubentia.domain.recognition.continuous.session.readDecodes
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.freeface.FreeFaceCue
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import dev.cubentia.domain.recognition.freeface.FreeFaceStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer
import java.util.Optional

/**
 * Story 10.40: the pipeline on the free-order reader. The detector and the sampler are scripted so that each frame's
 * face reads are those of a recorded session (`frames.jsonl`), which reach [FreeFaceScan] through the pipeline as they
 * would from the camera.
 */
class ContinuousScanPipelineFreeOrderTest {
    @TempDir lateinit var sessions: File

    private val repo: File =
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "Fixtures/continuous").isDirectory }
    private val recorded: List<ContinuousSessionFrame> by lazy { ContinuousSessionJson.readFrames(File(repo, SESSION)) }

    private fun reads(frame: ContinuousSessionFrame) = frame.observations.map { it.toDomain() }

    private fun frame(right: Int = WIDTH) =
        YuvFrame(
            y = YuvPlane(ByteBuffer.wrap(ByteArray(WIDTH * HEIGHT) { 180.toByte() }), WIDTH, 1),
            u = YuvPlane(ByteBuffer.wrap(ByteArray((WIDTH / 2) * (HEIGHT / 2)) { 100.toByte() }), WIDTH / 2, 1),
            v = YuvPlane(ByteBuffer.wrap(ByteArray((WIDTH / 2) * (HEIGHT / 2)) { 150.toByte() }), WIDTH / 2, 1),
            left = 0,
            top = 0,
            right = right,
            bottom = HEIGHT,
        )

    /** Emits [faces] 3×3 grids of peaks side by side, which the fitter reads as that many faces. */
    private class GridDetector : StickerCenterDetector {
        var faces = 0
        override val unavailable = false

        override fun detect(
            frame: YuvFrame,
            rotationDegrees: Int,
            viewWidth: Int,
            viewHeight: Int,
        ): StickerCenterDetection {
            val peaks =
                buildList {
                    for (face in 0 until faces) {
                        for (cell in 0 until 9) {
                            val x = 30.0 + face * 200.0 + (cell % 3 + 0.5) * 40.0 - frame.left
                            val y = 140.0 + (cell / 3 + 0.5) * 40.0 - frame.top
                            add(StickerCenterPeak(x, y, 0.95f, x / WIDTH, y / HEIGHT))
                        }
                    }
                }
            return StickerCenterDetection(peaks, frame.width, frame.height)
        }
    }

    /** Hands out the scripted reads, one per fitted face, whatever the pixels are. */
    private class ScriptedSampler : ContinuousFaceSampler() {
        val reads = ArrayDeque<QuadObservation>()

        override fun sample(
            frame: YuvFrame,
            rotationDegrees: Int,
            face: FittedFace,
        ): QuadObservation? = reads.removeFirstOrNull()
    }

    private val detector = GridDetector()
    private val sampler = ScriptedSampler()

    private fun pipeline(probe: QuickScanDebugProbe? = null) =
        ContinuousScanPipeline(detector, sampler, timings = null, probe = probe, fullFrameInterval = 1, freeScan = FreeFaceScan())

    private fun ContinuousScanPipeline.feed(
        index: Int,
        timestampMs: Long,
        reads: List<QuadObservation>,
        saved: CalibrationCenters? = null,
        extraNs: Long = 0L,
    ): ContinuousPipelineFrame {
        detector.faces = reads.size
        sampler.reads.clear()
        sampler.reads.addAll(reads)
        return processFrame(
            index,
            frame(),
            0,
            WIDTH,
            HEIGHT,
            saved,
            torchLit = true,
            sensorTimestampNs = timestampMs * 1_000_000L + extraNs,
        )
    }

    /** Story 10.40 part B: a clock that moves 1 ms each time it is read, so a timed decode is 1 ms long. */
    private class StepClock : NanoClock {
        var now = 0L

        override fun nanoTime(): Long {
            now += 1_000_000L
            return now
        }
    }

    private fun field(
        line: String,
        name: String,
    ) = Regex("(?:^| )$name=(\\S+)").find(line)!!.groupValues[1]

    /**
     * Story 10.40 part B: the recorded Lenovo scan goes through the pipeline into the debug session writer, as on the
     * device, with sensor times between whole milliseconds and a frame the pipeline cannot read in front. The saved
     * session names the reader, holds every decode, and replaying its `frames.jsonl` gives those decodes.
     */
    @Test
    fun `a session recorded through the writer replays to the decodes it recorded`() {
        val expected = FreeOrderSessionCheck.replay(recorded)
        val acceptedAt = expected.last().frameIndex
        assertTrue(expected.last().accepted && expected.size > 3)
        val setup = ContinuousSessionSetup("20261207-101500-tb128xu-free", "TB128XU", "LENOVO", null, SessionReader.FREE_ORDER)
        val writer = ContinuousSessionWriter(sessions, setup, "c".repeat(40), "2.3.2", imageEvery = 0)
        val pipeline = pipeline()
        pipeline.tap = writer

        fun done(sensorNs: Long) {
            writer.frameDone(sensorNs, 5_000_000L, 0, WIDTH, HEIGHT, 0, 0, WIDTH, HEIGHT)
            writer.awaitWritten()
        }
        // A frame the pipeline does not read, two seconds before the first read one: the reader's clock must not start on it.
        val early = (recorded.first().timestampMs - 2_000L) * 1_000_000L + 400_001L
        assertTrue(pipeline.processFrame(0, frame(right = 0), 0, WIDTH, HEIGHT, sensorTimestampNs = early).skipped)
        done(early)
        var cube: CubeState? = null
        for ((n, frame) in recorded.withIndex()) {
            if (frame.frameIndex > acceptedAt + 3) break
            // Never a whole millisecond, and a different part of one on every frame.
            val extraNs = 1L + (n * 379_123L) % 999_998L
            val free = checkNotNull(pipeline.feed(frame.frameIndex + 1, frame.timestampMs, reads(frame), extraNs = extraNs).free)
            cube = free.accepted
            done(frame.timestampMs * 1_000_000L + extraNs)
        }
        assertNotNull(cube)
        val saved = writer.save(pipeline.export(), ContinuousSessionTags("stla", "studio", SessionPartition.TUNING), null)
        val dir = File(saved.path)

        assertEquals(SessionOutcome.COMPLETE, saved.outcome)
        assertTrue(saved.defectReasons.isEmpty(), saved.defectReasons.toString())
        assertEquals(cube!!.toFacelets().colors, saved.net)
        val manifest = ContinuousSessionJson.readManifest(dir)
        assertEquals(SessionReader.FREE_ORDER, manifest.reader)
        assertEquals(SessionOutcome.COMPLETE, manifest.outcome)
        assertFalse(File(dir, ContinuousSessionFormat.SNAPSHOTS).exists())

        // The decodes are those of the recorded scan (one frame index later: the unread frame is in front).
        val decodes = checkNotNull(ContinuousSessionJson.readDecodes(dir))
        assertEquals(expected.map { it.copy(frameIndex = it.frameIndex + 1) }, decodes)
        assertTrue(decodes.last().accepted)
        assertEquals(1, decodes.count { it.accepted })
        // The frames keep the recorded whole milliseconds, which is the time the reader was given.
        val frames = ContinuousSessionJson.readFrames(dir)
        assertTrue(frames.first().skipped)
        assertEquals(recorded.take(frames.size - 1).map { it.timestampMs }, frames.drop(1).map { it.timestampMs })
        assertEquals(FreeOrderSessionCheck.Result.Compared(expected.size, emptyList()), FreeOrderSessionCheck.check(dir))
    }

    @Test
    fun `the timing lines count the frames the reader read and show its decode time`() {
        val clock = StepClock()
        val timings = ContinuousStageTimings(clock, {})
        val pipeline =
            ContinuousScanPipeline(detector, sampler, timings = timings, fullFrameInterval = 1, freeScan = FreeFaceScan())
        val expected = FreeOrderSessionCheck.replay(recorded)
        for (frame in recorded) {
            pipeline.analyzerStart()
            pipeline.feed(frame.frameIndex, frame.timestampMs, reads(frame))
            pipeline.analyzerEnd()
        }
        // One frame the pipeline cannot read: it counts in frames only.
        pipeline.analyzerStart()
        pipeline.processFrame(recorded.size, frame(right = 0), 0, WIDTH, HEIGHT)
        pipeline.analyzerEnd()
        val line = checkNotNull(pipeline.timingRunLine())
        assertEquals((recorded.size + 1).toString(), field(line, "frames"))
        assertEquals(recorded.size.toString(), field(line, "read"))
        assertEquals("-", field(line, "mapMs"))
        // Every decode took one read of the clock; after the accepted cube nothing more is decoded.
        assertEquals("1.0/1.0/1.0", field(line, "decodeMs"))
        assertEquals(expected.size.toString(), field(line, "decodes"))
        assertEquals(recorded.sumOf { it.observations.size }.toString(), field(line, "observations"))
        assertTrue(line.endsWith(" decodeMs=1.0/1.0/1.0 decodes=${expected.size}"), line)
        // The pattern of core/domain/src/evaluation/.../quickscan/QuickScanMeasurement.kt still reads the line.
        val stage = """(\d+\.\d/\d+\.\d/\d+\.\d|-)"""
        val parsed =
            Regex(
                "quickScan timing run frames=(\\d+) read=(\\d+) fps=(\\d+\\.\\d|-) detectorMs=$stage inferenceMs=$stage " +
                    "fitMs=$stage sampleMs=$stage mapMs=$stage analyzerMs=$stage fitted=(\\d+) observations=(\\d+)" +
                    "(?: [A-Za-z][A-Za-z0-9]*=[^\\s=]+)*\\s*$",
            )
        assertTrue(parsed.containsMatchIn("quickScan timing run $line device=TB128XU"), line)

        // The mapper's lines are as they were: no decode fields.
        val mapper = ContinuousScanPipeline(detector, sampler, timings = ContinuousStageTimings(StepClock(), {}), fullFrameInterval = 1)
        mapper.analyzerStart()
        detector.faces = 0
        mapper.processFrame(0, frame(), 0, WIDTH, HEIGHT)
        mapper.analyzerEnd()
        assertFalse(checkNotNull(mapper.timingRunLine()).contains("decode"))
    }

    @Test
    fun `the debug view shows the last decode's time where the mapper's stage was`() {
        val pipeline =
            ContinuousScanPipeline(
                detector,
                sampler,
                timings = ContinuousStageTimings(StepClock(), {}),
                probe = QuickScanDebugProbe(debugView = { true }),
                fullFrameInterval = 1,
                freeScan = FreeFaceScan(),
            )
        val empty = checkNotNull(pipeline.feed(0, 1_000L, emptyList()).overlay?.counts)
        assertEquals("peaks=0 fitted=0 sampled=0 detectMs=1.0 fitMs=1.0 sampleMs=1.0 decodeMs=-", empty)
        val busy =
            recorded.first { frame ->
                reads(frame).any {
                    !it.hasGlare && !it.trackingOnly && it.cellQualities.min() >= 0.3 &&
                        it.sharpness >= 0.5
                }
            }
        val decoded = checkNotNull(pipeline.feed(1, 1_033L, reads(busy)).overlay?.counts)
        assertTrue(decoded.endsWith(" decodeMs=1.0"), decoded)
        assertFalse(decoded.contains("mapMs"))
        // Between decodes the last one's time stays up; a reset clears it.
        assertTrue(checkNotNull(pipeline.feed(2, 1_066L, emptyList()).overlay?.counts).endsWith(" decodeMs=1.0"))
        pipeline.reset()
        assertTrue(checkNotNull(pipeline.feed(0, 1_099L, emptyList()).overlay?.counts).endsWith(" decodeMs=-"))
    }

    @Test
    fun `a recorded scan is accepted as the reader alone accepts it, nothing is fed after, and the mapper is never called`() {
        assertTrue(recorded.all { it.observations.size <= 3 })
        val alone = FreeFaceScan()
        var acceptedAt = -1
        var cube: CubeState? = null
        for (frame in recorded) {
            val step = alone.onFrame(frame.frameIndex, frame.timestampMs, reads(frame)) ?: continue
            if (step.accepted != null) {
                acceptedAt = frame.frameIndex
                cube = step.accepted
                break
            }
        }
        assertNotNull(cube, "the session is one the reader accepts")

        val pipeline = pipeline()
        val saved = CalibrationCenters(Color.entries.associateWith { Lab(50.0, it.ordinal * 10.0, 0.0) }, torchOn = true)
        val results = recorded.map { it to pipeline.feed(it.frameIndex, it.timestampMs, reads(it), saved) }
        for ((frame, result) in results) {
            val free = checkNotNull(result.free)
            assertFalse(result.skipped)
            assertEquals(frame.observations.size, free.facesRead, "frame ${frame.frameIndex}")
            assertEquals(if (frame.frameIndex >= acceptedAt) cube else null, free.accepted, "frame ${frame.frameIndex}")
            // The mapper's snapshot is an empty one.
            assertTrue(result.snapshot is ContinuousScanSnapshot.Scanning)
            assertTrue(result.snapshot.trackedQuads.isEmpty() && result.snapshot.mappedFacesCount == 0)
            // The outlines are the faces read in this frame, as read.
            assertEquals(frame.observations.size, result.viewOverlays.size)
            reads(frame).zip(result.viewOverlays).forEach { (read, outline) ->
                assertNull(outline.face)
                assertEquals(read.quad.corners[0].x / WIDTH, outline.viewCorners[0].x, 1e-6)
                assertEquals(read.quad.corners[2].y / HEIGHT, outline.viewCorners[2].y, 1e-6)
            }
        }
        val last = checkNotNull(results.last().second.free)
        assertEquals(FreeFaceCue.AllVerified, last.progress.cue)
        assertEquals(6, last.progress.sides.size)
        // After the accept the reader was not fed: its state is that of the accepting decode.
        val atAccept = checkNotNull(results.first { it.first.frameIndex == acceptedAt }.second.free)
        assertEquals(atAccept.progress, last.progress)

        assertNull(pipeline.mapper.frameCalibration)
        assertNull(pipeline.mapper.frameTorchLit)
        assertTrue(
            pipeline.mapper
                .export()
                .handoff.faces
                .isEmpty(),
        )

        val exported = pipeline.export() as ContinuousScanExport.Complete
        assertEquals(cube, exported.state)
        assertEquals(cube!!.toFacelets(), exported.facelets)
        assertTrue(exported.handoff.isComplete)
        // No measured centres: the review and its retakes read the saved calibration.
        assertNull(exported.handoff.calibration)
        assertTrue(
            exported.handoff.faces.values
                .all { face -> face.labs.all { it == null } },
        )
        assertEquals(exported.handoff, pipeline.exportHandoff())
        assertEquals(cube.toFacelets().colors, ScanReview.from(exported.handoff).stickers)

        pipeline.reset()
        val empty = pipeline.export()
        assertTrue(empty is ContinuousScanExport.Partial)
        assertTrue(empty.handoff.faces.isEmpty())
        assertFalse(empty.handoff.globalAnchored)
        val fresh = checkNotNull(pipeline.feed(0, 0L, emptyList()).free)
        assertNull(fresh.accepted)
        assertTrue(fresh.progress.sides.isEmpty())
        assertEquals(FreeFaceCue.TurnToShowEverySide(0), fresh.progress.cue)
    }

    @Test
    fun `a frame that is not read carries the reader's state as it was`() {
        val pipeline = pipeline()
        val busy = recorded.first { it.observations.size >= 2 }
        val before = checkNotNull(pipeline.feed(0, 0L, reads(busy)).free)
        assertEquals(busy.observations.size, before.facesRead)
        detector.faces = 1
        val skipped = pipeline.processFrame(1, frame(right = 0), 0, WIDTH, HEIGHT, sensorTimestampNs = 33_000_000L)
        assertTrue(skipped.skipped)
        assertTrue(skipped.viewOverlays.isEmpty())
        val free = checkNotNull(skipped.free)
        assertEquals(before.progress, free.progress)
        assertEquals(0, free.facesRead)
    }

    @Test
    fun `a frame that is not read reports no glare, however much the last reads had`() {
        val pipeline = pipeline()
        val glare = reads(recorded.first { it.observations.isNotEmpty() }).first().copy(hasGlare = true)
        assertEquals(1.0, checkNotNull(pipeline.feed(0, 5_000L, listOf(glare)).free).glareShare)
        detector.faces = 1
        // Unread frames do not age the reads, so they must not go on reporting them: the glare cue would stay up.
        for (index in 1..3) {
            val skipped =
                pipeline.processFrame(
                    index,
                    frame(right = 0),
                    0,
                    WIDTH,
                    HEIGHT,
                    sensorTimestampNs =
                        (5_000L + index * 2_000L) * 1_000_000L,
                )
            assertTrue(skipped.skipped)
            assertEquals(0.0, checkNotNull(skipped.free).glareShare)
        }
    }

    @Test
    fun `without sensor timestamps the reader runs on the fallback clock and decodes more than once`() {
        var nowNs = 0L
        val pipeline =
            ContinuousScanPipeline(
                detector,
                sampler,
                timings = null,
                fullFrameInterval = 1,
                freeScan = FreeFaceScan(),
                fallbackClock = { nowNs },
            )
        // The recorded scan at its own pace, every frame with the default (unavailable) timestamp of -1. An accepted cube
        // takes several equal decodes a second apart; on one constant time the reader would decode once and never again.
        var sidesGrew = 0
        var sides = 0
        var last: dev.cubentia.app.camera.FreeOrderFrame? = null
        for (frame in recorded) {
            nowNs = 7_000_000_000L + frame.timestampMs * 1_000_000L
            detector.faces = frame.observations.size
            sampler.reads.clear()
            sampler.reads.addAll(reads(frame))
            val free = checkNotNull(pipeline.processFrame(frame.frameIndex, frame(), 0, WIDTH, HEIGHT).free)
            if (free.progress.sides.size > sides) sidesGrew++
            sides = free.progress.sides.size
            last = free
        }
        assertTrue(sidesGrew > 1, "sides grew on $sidesGrew decodes")
        assertNotNull(checkNotNull(last).accepted)
        // The glare window ages on that clock too.
        val glare = reads(recorded.first { it.observations.isNotEmpty() }).first().copy(hasGlare = true)
        pipeline.reset()
        detector.faces = 1
        sampler.reads.add(glare)
        assertEquals(1.0, checkNotNull(pipeline.processFrame(0, frame(), 0, WIDTH, HEIGHT).free).glareShare)
        nowNs += 1_500_000_000L
        detector.faces = 0
        assertEquals(0.0, checkNotNull(pipeline.processFrame(1, frame(), 0, WIDTH, HEIGHT).free).glareShare)
    }

    @Test
    fun `the glare share is that of the last second's face reads`() {
        val pipeline = pipeline()
        val read = reads(recorded.first { it.observations.isNotEmpty() }).first()
        val glare = read.copy(hasGlare = true)
        val clear = read.copy(hasGlare = false)
        assertEquals(0.0, checkNotNull(pipeline.feed(0, 5_000L, emptyList()).free).glareShare)
        assertEquals(1.0, checkNotNull(pipeline.feed(1, 5_100L, listOf(glare, glare)).free).glareShare)
        assertEquals(2.0 / 3.0, checkNotNull(pipeline.feed(2, 5_600L, listOf(clear)).free).glareShare, 1e-9)
        // The two glare reads are a second old and no longer count.
        assertEquals(0.0, checkNotNull(pipeline.feed(3, 6_100L, listOf(clear)).free).glareShare)
        assertEquals(0.0, checkNotNull(pipeline.feed(4, 9_000L, emptyList()).free).glareShare)
    }

    @Test
    fun `a recording tap gets the free-order frame without a mapper snapshot, and skipped frames as before`() {
        val events = mutableListOf<String>()
        val decodes = mutableListOf<FreeFaceStep?>()
        val sides = mutableListOf<Int>()
        val tap =
            object : ContinuousFrameTap {
                override fun modelInputBuffer(frameIndex: Int): ByteArray? = null

                override fun onFrame(
                    frameIndex: Int,
                    observations: List<QuadObservation>,
                    snapshot: ContinuousScanSnapshot,
                    detection: StickerCenterDetection,
                    modelInputFilled: Boolean,
                    frameIntervalMs: Long?,
                    preview: SessionInputRegion?,
                ) {
                    events += "mapper $frameIndex"
                }

                override fun onFreeOrderFrame(
                    frameIndex: Int,
                    observations: List<QuadObservation>,
                    detection: StickerCenterDetection,
                    modelInputFilled: Boolean,
                    frameIntervalMs: Long?,
                    preview: SessionInputRegion?,
                    step: FreeFaceStep?,
                    sidesSeen: Int,
                ) {
                    events += "free $frameIndex reads=${observations.size} peaks=${detection.peaks.size}"
                    // Story 10.40 part B: the decode the frame triggered and the sides seen come with it.
                    decodes += step
                    sides += sidesSeen
                }

                override fun onSkippedFrame(frameIndex: Int) {
                    events += "skipped $frameIndex"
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
                ) = Unit
            }
        val pipeline = pipeline()
        pipeline.tap = tap
        val busy = recorded.first { it.observations.size == 2 }
        pipeline.feed(0, 0L, reads(busy))
        pipeline.processFrame(1, frame(right = 0), 0, WIDTH, HEIGHT)
        pipeline.feed(2, 66L, emptyList())
        assertEquals(listOf("free 0 reads=2 peaks=18", "skipped 1", "free 2 reads=0 peaks=0"), events)
        // The first frame after a reset decodes at once; the next, 66 ms later, does not.
        assertNotNull(decodes[0])
        assertNull(decodes[1])
        assertEquals(checkNotNull(pipeline.feed(3, 99L, emptyList()).free).progress.sides.size, sides.last())

        // A side is seen once enough reads agree on it, which the frames above are too few for: the recorded scan is fed
        // until the reader has seen one, and every frame's tap call carries the number the reader then had.
        val seeing = pipeline()
        seeing.tap = tap
        sides.clear()
        var seen = 0
        for (frame in recorded) {
            seen = checkNotNull(seeing.feed(frame.frameIndex, frame.timestampMs, reads(frame)).free).progress.sides.size
            assertEquals(seen, sides.last(), "frame ${frame.frameIndex}")
            if (seen >= 2) break
        }
        assertTrue(seen >= 2, "the reader saw $seen sides")
        assertEquals(seen, sides.last())
        // Not from the start: the first frame alone shows no side.
        assertEquals(0, sides.first())
    }

    @Test
    fun `the debug view's counts line leaves out what only the mapper has`() {
        val pipeline = pipeline(QuickScanDebugProbe(debugView = { true }))
        val busy = recorded.first { it.observations.size == 2 }
        val line = checkNotNull(pipeline.feed(0, 0L, reads(busy)).overlay?.counts)
        assertEquals("peaks=18 fitted=2 sampled=2", line)
    }

    @Test
    fun `the module builds engines on the free-order reader only when asked, and the build's switch decides`() {
        val mapper = ContinuousScanEngineModule.factory(detector, Optional.empty()).create()
        assertFalse(mapper.freeOrder)
        assertNull(mapper.processFrame(frame(), 0, WIDTH, HEIGHT).free)

        val free = ContinuousScanEngineModule.factory(detector, Optional.empty(), freeOrder = true).create()
        assertTrue(free.freeOrder)
        assertNotNull(free.processFrame(frame(), 0, WIDTH, HEIGHT).free)
        assertTrue(free.export() is ContinuousScanExport.Partial)
        free.reset()
        assertNotNull(free.processFrame(frame(), 0, WIDTH, HEIGHT).free)

        // The debug build's value is FREE_ORDER unless -PquickScanReader chose the mapper for an evidence run.
        assertTrue(QuickScanReaderSwitch.reader in setOf("FREE_ORDER", "CONTINUOUS"))
        val built = ContinuousScanEngineModule.buildFactory(detector, Optional.empty()).create()
        assertEquals(QuickScanReaderSwitch.freeOrder, built.freeOrder)
    }

    private companion object {
        const val WIDTH = 640
        const val HEIGHT = 480

        /** A Lenovo recording the free-order reader accepts (`FreeFaceParityTest` replays it too). */
        const val SESSION = "docs/evidence/quick-scan-2026-12/477-before/lenovo/20261201-100441-lenovo-tb128xu"
    }
}
