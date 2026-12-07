package dev.cubentia.app.camera.session

import dev.cubentia.app.camera.ContinuousModelIdentity
import dev.cubentia.app.camera.ContinuousSessionSetup
import dev.cubentia.app.camera.ContinuousSessionTags
import dev.cubentia.app.camera.StickerCenterDetection
import dev.cubentia.app.camera.StickerCenterPeak
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import dev.cubentia.domain.recognition.continuous.ContinuousScanExport
import dev.cubentia.domain.recognition.continuous.ContinuousScanHandoff
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.recognition.continuous.RgbColor
import dev.cubentia.domain.recognition.continuous.TrackedQuadOverlay
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFormat
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFrame
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionLabels
import dev.cubentia.domain.recognition.continuous.session.FreeOrderSessionCheck
import dev.cubentia.domain.recognition.continuous.session.SessionDecode
import dev.cubentia.domain.recognition.continuous.session.SessionInputRegion
import dev.cubentia.domain.recognition.continuous.session.SessionOutcome
import dev.cubentia.domain.recognition.continuous.session.SessionPartition
import dev.cubentia.domain.recognition.continuous.session.SessionReader
import dev.cubentia.domain.recognition.continuous.session.SessionSnapshot
import dev.cubentia.domain.recognition.continuous.session.SessionStopReason
import dev.cubentia.domain.recognition.continuous.session.readDecodes
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readLabels
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.continuous.session.readSnapshots
import dev.cubentia.domain.recognition.continuous.session.sessions
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import dev.cubentia.domain.recognition.freeface.FreeFaceStep
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import java.util.Random
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ThreadFactory
import javax.imageio.ImageIO

/**
 * Story 10.34: the debug session writer. Analyzer side: 8 preallocated slots offered to a bounded queue, a skip counted
 * when none is free; writer side: one long-lived thread, temp dir, manifest last, atomic rename.
 */
class ContinuousSessionWriterTest {
    @TempDir lateinit var root: File

    private val model = ContinuousModelIdentity("sticker_centers_v2_int8.tflite", "d18f", 256, "XNNPACK", 2)
    private val setup = ContinuousSessionSetup("20261126-120000-tb128xu-a", "TB128XU", "LENOVO", model)
    private val tags = ContinuousSessionTags("stla", "studio", SessionPartition.TUNING)
    private val quad = Quad2D(listOf(Point2D(10.0, 10.0), Point2D(60.0, 12.0), Point2D(58.0, 62.0), Point2D(9.0, 60.0)))
    private val observation = QuadObservation(quad, List(9) { RgbColor(200.0, 30.0 + it, 40.0) }, List(9) { 0.9 }, 0.8, false, 0.95)
    private val detection = StickerCenterDetection(listOf(StickerCenterPeak(100.0, 50.0, 0.9f, 0.1, 0.2)), 480, 640, 7.5, 0.4, 32, 0)

    private fun snapshot(
        index: Int,
        tracked: Boolean = true,
    ) = ContinuousScanSnapshot.Scanning(
        index,
        Face.entries.associateWith { List(9) { null } },
        emptyList(),
        if (tracked) listOf(TrackedQuadOverlay(null, Face.F, quad)) else emptyList(),
        false,
        ContinuousScanCue.TurnRemaining(6),
        0,
        3,
        0,
        0,
    )

    private val partial = ContinuousScanExport.Partial(ContinuousScanHandoff(emptyMap()))

    /** A writer thread that starts only once [gate] opens: a slow writer, so the analyzer side fills every slot. */
    private fun gated(gate: CountDownLatch) =
        ThreadFactory { work ->
            Thread {
                gate.await()
                work.run()
            }
        }

    private fun writer(
        sizeCap: Long = ContinuousSessionFormat.SIZE_CAP_BYTES,
        imageEvery: Int = ContinuousSessionFormat.IMAGE_EVERY,
        threads: ThreadFactory = ThreadFactory { Thread(it) },
    ) = ContinuousSessionWriter(
        root = root,
        setup = setup,
        buildCommit = "c".repeat(40),
        litertVersion = "2.3.2",
        createdAt = "2026-11-26T12:00:00Z",
        sizeCapBytes = sizeCap,
        imageEvery = imageEvery,
        threadFactory = threads,
    )

    private val image = ByteArray(256 * 256 * 3).also { Random(7).nextBytes(it) }

    /** One analyzer frame as the pipeline and ScanFrameSource drive the tap: buffer, onFrame, frameDone. */
    private fun ContinuousSessionWriter.frame(
        index: Int,
        observations: List<QuadObservation> = listOf(observation),
        analyzerMs: Double = 10.0,
        tracked: Boolean = true,
        detected: StickerCenterDetection = detection,
        crop: Int = 640,
        preview: SessionInputRegion? = null,
    ) {
        val buffer = modelInputBuffer(index)
        buffer?.let { image.copyInto(it) }
        onFrame(index, observations, snapshot(index, tracked), detected, buffer != null, preview = preview)
        frameDone(1_000_000_000L + index * 33_000_000L, (analyzerMs * 1_000_000).toLong(), 90, 640, 480, 0, 0, crop, 480)
    }

    private fun ContinuousSessionWriter.skipped(index: Int) {
        onSkippedFrame(index)
        frameDone(1_000_000_000L + index * 33_000_000L, 1_000_000L, 90, 640, 480, 0, 0, 640, 480)
    }

    // ---- Story 10.40 part B: sessions of the free-order reader ----

    private val repo: File =
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "Fixtures/continuous").isDirectory }

    /** A recorded Lenovo TB128XU scan the free-order reader accepts: its frames, each with the decode it triggers. */
    private class Fed(
        val frame: ContinuousSessionFrame,
        val step: FreeFaceStep?,
        val sidesSeen: Int,
    )

    private val lenovo: List<Fed> by lazy {
        val scan = FreeFaceScan()
        var accepted = false
        ContinuousSessionJson.readFrames(File(repo, LENOVO)).map { frame ->
            // As the pipeline: nothing is fed after the accepted cube.
            val step = if (accepted) null else scan.onFrame(frame.frameIndex, frame.timestampMs, frame.observations.map { it.toDomain() })
            accepted = accepted || step?.accepted != null
            Fed(frame, step, scan.progress.sides.size)
        }
    }
    private val acceptedAt by lazy { lenovo.indexOfFirst { it.step?.accepted != null } }
    private val freeSetup = setup.copy(reader = SessionReader.FREE_ORDER)

    private fun freeWriter(
        frameCap: Int = ContinuousSessionFormat.FRAME_CAP,
        sizeCap: Long = ContinuousSessionFormat.SIZE_CAP_BYTES,
    ) = ContinuousSessionWriter(
        root,
        freeSetup,
        "c".repeat(40),
        "2.3.2",
        "2026-11-26T12:00:00Z",
        frameCap = frameCap,
        sizeCapBytes = sizeCap,
        imageEvery = 0,
    )

    /** One frame of the free-order reader as the pipeline drives the tap, at a sensor time between whole milliseconds. */
    private fun ContinuousSessionWriter.free(fed: Fed) {
        onFreeOrderFrame(
            fed.frame.frameIndex,
            fed.frame.observations.map { it.toDomain() },
            detection,
            false,
            null,
            null,
            fed.step,
            fed.sidesSeen,
        )
        frameDone(fed.frame.timestampMs * 1_000_000L + 617_283L, 10_000_000L, 90, 640, 480, 0, 0, 640, 480)
        awaitWritten()
    }

    private fun decodesOf(fed: List<Fed>) = fed.mapNotNull { f -> f.step?.let { SessionDecode.of(f.frame.frameIndex, it) } }

    @Test
    fun `an accepted free-order session names its reader, holds every decode and the accepted cube, and no snapshots`() {
        val w = freeWriter()
        assertTrue(w.freeOrder)
        // Three frames more than the scan needed: the recording goes on until the screen stops it.
        val fed = lenovo.take(acceptedAt + 4)
        fed.forEach { w.free(it) }
        val cube = checkNotNull(lenovo[acceptedAt].step?.accepted)
        // The outcome is that of the decodes the session holds, whatever the engine exports.
        val saved = w.save(partial, tags, null)
        assertEquals(SessionOutcome.COMPLETE, saved.outcome)
        assertTrue(saved.defectReasons.isEmpty())
        assertEquals(cube.toFacelets().colors, saved.net)
        val dir = File(saved.path)
        val text = File(dir, ContinuousSessionFormat.MANIFEST).readText()
        assertTrue(text.contains("\"reader\": \"free-order\""), text)
        val m = ContinuousSessionJson.readManifest(dir)
        assertEquals(SessionReader.FREE_ORDER, m.reader)
        // Story 10.41 fix: the session names the revision of the reader that read it, so its replay check is not excused.
        assertEquals(FreeFaceScan.REVISION, m.readerRevision)
        assertFalse(FreeOrderSessionCheck.recordedByAnotherRevision(dir))
        assertEquals(SessionOutcome.COMPLETE, m.outcome)
        assertEquals(fed.size, m.frameCount)
        assertFalse(File(dir, ContinuousSessionFormat.SNAPSHOTS).exists())
        val decodes = checkNotNull(ContinuousSessionJson.readDecodes(dir))
        assertEquals(decodesOf(fed), decodes)
        assertTrue(decodes.size > 3 && decodes.last().accepted && decodes.count { it.accepted } == 1)
        assertEquals(SessionSnapshot.netString(cube.toFacelets().colors), decodes.last().net)
        // The decode lines count in the session's bytes.
        assertEquals(File(dir, ContinuousSessionFormat.FRAMES).length() + File(dir, ContinuousSessionFormat.DECODES).length(), m.bytes)
        // Replaying the frames it wrote gives the decodes it wrote.
        assertEquals(lenovo.take(fed.size).map { it.frame.timestampMs }, ContinuousSessionJson.readFrames(dir).map { it.timestampMs })
        assertEquals(FreeOrderSessionCheck.Result.Compared(decodes.size, emptyList()), FreeOrderSessionCheck.check(dir))
    }

    @Test
    fun `a free-order session stopped before the accept is partial once a side was seen, with its decodes up to the stop`() {
        val seen = lenovo.indexOfFirst { it.sidesSeen > 0 }
        assertTrue(seen in 0 until acceptedAt - 5)
        val fed = lenovo.take(acceptedAt - 1)
        val complete = ContinuousScanExport.Complete(CubeState.SOLVED, CubeState.SOLVED.toFacelets(), ContinuousScanHandoff(emptyMap()))
        // Stopped by the operator, by Reset, and by the frame cap; an engine that read on to a cube changes nothing.
        val stops =
            listOf<Pair<SessionStopReason, (ContinuousSessionWriter) -> Unit>>(
                SessionStopReason.OPERATOR to { it.stop(SessionStopReason.OPERATOR) },
                SessionStopReason.RESET to { it.stop(SessionStopReason.RESET) },
                SessionStopReason.FRAME_CAP to {},
            )
        for ((reason, stop) in stops) {
            val w = freeWriter(frameCap = if (reason == SessionStopReason.FRAME_CAP) fed.size else ContinuousSessionFormat.FRAME_CAP)
            fed.forEach { w.free(it) }
            stop(w)
            // Frames after the stop are not recorded, nor their decodes.
            lenovo.drop(fed.size).forEach { w.free(it) }
            assertEquals(SessionOutcome.PARTIAL, w.writtenOutcome(), reason.name)
            val saved = w.save(complete, tags, null)
            assertEquals(SessionOutcome.PARTIAL, saved.outcome, reason.name)
            assertEquals(List(54) { null }, saved.net, reason.name)
            val dir = File(saved.path)
            val m = ContinuousSessionJson.readManifest(dir)
            assertEquals(reason, m.stopReason)
            assertEquals(SessionOutcome.PARTIAL, m.outcome)
            assertEquals(SessionReader.FREE_ORDER, m.reader)
            assertEquals(fed.size, m.frameCount)
            val decodes = checkNotNull(ContinuousSessionJson.readDecodes(dir))
            assertEquals(decodesOf(fed), decodes)
            assertTrue(decodes.isNotEmpty() && decodes.none { it.accepted })
            assertEquals(FreeOrderSessionCheck.Result.Compared(decodes.size, emptyList()), FreeOrderSessionCheck.check(dir), reason.name)
            assertTrue(dir.deleteRecursively())
        }
    }

    @Test
    fun `a free-order session in which no side was seen lost tracking, and a cap on the accepting frame keeps the cube`() {
        val nothing = freeWriter()
        // Frames with no face read: no decode, no side.
        repeat(5) { i ->
            nothing.onFreeOrderFrame(i, emptyList(), detection, false, null, null, null, 0)
            nothing.frameDone(1_000_000_000L + i * 33_000_000L, 10_000_000L, 90, 640, 480, 0, 0, 640, 480)
        }
        nothing.skipped(5)
        val lost = nothing.save(partial, tags, null)
        assertEquals(SessionOutcome.LOST_TRACKING, lost.outcome)
        assertEquals(List(54) { null }, lost.net)
        val dir = File(lost.path)
        assertEquals(SessionReader.FREE_ORDER, ContinuousSessionJson.readManifest(dir).reader)
        assertEquals(emptyList<SessionDecode>(), ContinuousSessionJson.readDecodes(dir))
        assertFalse(File(dir, ContinuousSessionFormat.SNAPSHOTS).exists())
        assertEquals(FreeOrderSessionCheck.Result.Compared(0, emptyList()), FreeOrderSessionCheck.check(dir))
        assertTrue(dir.deleteRecursively())

        val capped = freeWriter(frameCap = acceptedAt + 1)
        lenovo.forEach { capped.free(it) }
        assertTrue(capped.capStopped)
        val saved = capped.save(partial, tags, null)
        assertEquals(SessionOutcome.COMPLETE, saved.outcome)
        assertEquals(checkNotNull(lenovo[acceptedAt].step?.accepted).toFacelets().colors, saved.net)
        assertEquals(SessionStopReason.FRAME_CAP, ContinuousSessionJson.readManifest(File(saved.path)).stopReason)
    }

    @Test
    fun `a size cap that drops the accepting frame leaves a free-order session without the cube`() {
        // The bytes of every frame before the accepting one, measured on a session that is thrown away.
        val before = lenovo.take(acceptedAt)
        val measure = freeWriter()
        before.forEach { measure.free(it) }
        val bytesBefore = measure.status.bytes
        assertTrue(bytesBefore > 0)
        assertTrue(measure.discard())

        // One byte of room past those frames: the accepting frame, with its decode line, does not fit and is dropped.
        val w = freeWriter(sizeCap = bytesBefore + ContinuousSessionWriter.MANIFEST_RESERVE_BYTES + 1)
        lenovo.take(acceptedAt + 3).forEach { w.free(it) }
        assertNotNull(lenovo[acceptedAt].step?.accepted)
        assertTrue(w.capStopped)
        assertEquals(bytesBefore, w.status.bytes)
        // The reader accepted a cube the session does not hold: it is judged by what was written.
        assertEquals(SessionOutcome.PARTIAL, w.writtenOutcome())
        val complete = ContinuousScanExport.Complete(CubeState.SOLVED, CubeState.SOLVED.toFacelets(), ContinuousScanHandoff(emptyMap()))
        val saved = w.save(complete, tags, null)
        assertFalse(saved.outcome == SessionOutcome.COMPLETE)
        assertEquals(SessionOutcome.PARTIAL, saved.outcome)
        assertEquals(List(54) { null }, saved.net)
        val dir = File(saved.path)
        val m = ContinuousSessionJson.readManifest(dir)
        assertEquals(SessionStopReason.SIZE_CAP, m.stopReason)
        assertEquals(SessionOutcome.PARTIAL, m.outcome)
        assertEquals(before.size, m.frameCount)
        assertEquals(1, m.captureSkips)
        assertEquals(before.map { it.frame.frameIndex }, ContinuousSessionJson.readFrames(dir).map { it.frameIndex })
        val decodes = checkNotNull(ContinuousSessionJson.readDecodes(dir))
        assertEquals(decodesOf(before), decodes)
        assertTrue(decodes.isNotEmpty() && decodes.none { it.accepted })
        assertFalse(File(dir, ContinuousSessionFormat.DECODES).readText().contains("\"accepted\":true"))
        // The reader read a frame the recording does not hold: its replay is not compared.
        assertEquals(
            FreeOrderSessionCheck.Result.NotCheckable("1 frames the reader read are not recorded"),
            FreeOrderSessionCheck.check(dir),
        )
    }

    /**
     * Story 10.40: the free-order reader's frames are written as the mapper's are (`frames.jsonl` keeps its format), and a
     * mapper session is as it was before the reader was recorded: snapshots, no decodes, no reader in its manifest.
     */
    @Test
    fun `free-order frames are written as the mapper's are, and a mapper session records no reader and no decodes`() {
        val mapper = writer()
        assertFalse(mapper.freeOrder)
        repeat(4) { i -> mapper.frame(i, observations = if (i == 1) emptyList() else listOf(observation)) }
        mapper.skipped(4)
        mapper.awaitWritten()
        mapper.save(partial, tags, null)
        val dir = File(root, setup.sessionId)
        val mapperFrames = File(dir, ContinuousSessionFormat.FRAMES).readText()
        assertEquals(4, ContinuousSessionJson.readSnapshots(dir).size)
        assertFalse(File(dir, ContinuousSessionFormat.DECODES).exists())
        assertNull(ContinuousSessionJson.readDecodes(dir))
        assertFalse(File(dir, ContinuousSessionFormat.MANIFEST).readText().contains("reader"))
        assertEquals(SessionReader.CONTINUOUS, ContinuousSessionJson.readManifest(dir).reader)
        assertEquals(FreeOrderSessionCheck.Result.NotCheckable("no decodes.jsonl"), FreeOrderSessionCheck.check(dir))
        assertTrue(dir.deleteRecursively())

        val free = ContinuousSessionWriter(root, freeSetup, "c".repeat(40), "2.3.2", "2026-11-26T12:00:00Z")
        repeat(4) { i ->
            val buffer = free.modelInputBuffer(i)
            buffer?.let { image.copyInto(it) }
            free.onFreeOrderFrame(i, if (i == 1) emptyList() else listOf(observation), detection, buffer != null)
            free.frameDone(1_000_000_000L + i * 33_000_000L, 10_000_000L, 90, 640, 480, 0, 0, 640, 480)
        }
        free.skipped(4)
        free.awaitWritten()
        assertNull(free.lastSnapshot)
        val saved = free.save(partial, tags, null)
        assertEquals(SessionOutcome.LOST_TRACKING, saved.outcome)
        assertTrue(saved.defectReasons.isEmpty())
        assertEquals(mapperFrames, File(dir, ContinuousSessionFormat.FRAMES).readText())
        assertFalse(File(dir, ContinuousSessionFormat.SNAPSHOTS).exists())
        val m = ContinuousSessionJson.readManifest(dir)
        assertEquals(5, m.frameCount)
        assertEquals(3, m.framesWithObservations)
        assertEquals(2, m.imageFrames)
        assertEquals(listOf(0, 3), ContinuousSessionJson.readFrames(dir).filter { it.image != null }.map { it.frameIndex })
    }

    @Test
    fun `a saved session has every manifest field, keeps empty frames and a lossless 256 PNG every third frame`() {
        val w = writer()
        repeat(7) { i -> w.frame(i, observations = if (i == 1) emptyList() else listOf(observation)) }
        w.awaitWritten()
        assertTrue(File(w.tempDir, ContinuousSessionFormat.FRAMES).isFile, "frames stream into the temp dir")
        val saved = w.save(partial, tags, null)
        assertEquals(SessionOutcome.PARTIAL, saved.outcome)
        assertTrue(saved.defectReasons.isEmpty())
        val dir = File(root, setup.sessionId)
        assertEquals(dir.path, saved.path)
        assertFalse(w.tempDir.exists())
        val m = ContinuousSessionJson.readManifest(dir)
        assertEquals(setup.sessionId, m.sessionId)
        assertEquals("TB128XU", m.device.model)
        assertEquals("LENOVO", m.device.manufacturer)
        assertEquals("stla", m.cube)
        assertEquals("studio", m.lighting)
        assertEquals(SessionPartition.TUNING, m.partition)
        assertEquals("sticker_centers_v2_int8.tflite", m.model.file)
        assertEquals("d18f", m.model.sha256)
        assertEquals("2.3.2", m.model.litertVersion)
        assertEquals("XNNPACK", m.model.delegate)
        assertEquals(2, m.model.threads)
        assertEquals("c".repeat(40), m.buildCommit)
        assertEquals(7, m.frameCount)
        assertEquals(6, m.framesWithObservations)
        assertEquals(3, m.imageEvery)
        assertEquals(3, m.imageFrames)
        assertEquals(90, m.geometry?.rotationDegrees)
        assertEquals(480, m.geometry?.uprightWidth)
        assertEquals(0.4, m.geometry?.letterboxScale)
        assertEquals(32, m.geometry?.padLeft)
        assertTrue(m.geometryChanges.isEmpty())
        assertEquals(1000L, m.timing.firstTimestampMs)
        assertEquals(1198L, m.timing.lastTimestampMs)
        assertEquals(0, m.captureSkips)
        assertEquals(0, m.droppedFrames)
        assertEquals(SessionStopReason.OPERATOR, m.stopReason)
        assertEquals(10.0, m.latencyP50Ms)
        assertEquals(10.0, m.latencyP95Ms)
        assertNull(m.latencyBaselineP50Ms)
        assertFalse(m.defective)
        assertTrue(m.bytes > 0)
        assertFalse(m.synthetic)
        assertNull(m.goldenRevision)
        val frames = ContinuousSessionJson.readFrames(dir)
        assertEquals((0..6).toList(), frames.map { it.frameIndex })
        assertTrue(frames[1].observations.isEmpty())
        assertEquals(observation, frames[0].observations.single().toDomain())
        assertEquals(10.0, frames[0].analyzerMs)
        assertEquals(7.5, frames[0].inferenceMs)
        // Peaks in model-input pixels: upright × scale + pad.
        assertEquals(100.0 * 0.4 + 32, frames[0].peaks.single().x, 1e-9)
        assertEquals(50.0 * 0.4, frames[0].peaks.single().y, 1e-9)
        assertEquals(listOf(0, 3, 6), frames.filter { it.image != null }.map { it.frameIndex })
        frames.mapNotNull { it.image }.forEach { name ->
            val png = ImageIO.read(File(dir, name))
            assertEquals(256, png.width)
            assertEquals(256, png.height)
            val rgb = png.getRGB(5, 3)
            val at = (3 * 256 + 5) * 3
            assertEquals(image[at].toInt() and 0xff, rgb shr 16 and 0xff)
            assertEquals(image[at + 1].toInt() and 0xff, rgb shr 8 and 0xff)
            assertEquals(image[at + 2].toInt() and 0xff, rgb and 0xff)
        }
        assertEquals(7, ContinuousSessionJson.readSnapshots(dir).size)
        assertEquals(listOf(dir), ContinuousSessionFormat.sessions(root))
    }

    /** GH #498: the recording keeps the exact input and, beside each stored image, what of it the preview showed. */
    @Test
    fun `each stored image keeps its preview region and the exact input`() {
        val region = SessionInputRegion(40, 0, 200, 256)
        val w = writer()
        repeat(4) { w.frame(it, preview = region) }
        w.skipped(4)
        w.frame(6)
        w.awaitWritten()
        w.save(partial, tags, null)
        val dir = File(root, setup.sessionId)
        val frames = ContinuousSessionJson.readFrames(dir)
        assertEquals(listOf(region, null, null, region, null, null), frames.map { it.preview })
        assertFalse(ContinuousSessionJson.readManifest(dir).imagesBlankedOutsidePreview)
        val png = ImageIO.read(File(dir, checkNotNull(frames[0].image)))
        val at = (3 * 256 + 5) * 3
        assertEquals(image[at].toInt() and 0xff, png.getRGB(5, 3) shr 16 and 0xff, "a pixel outside the region stays on the device")
    }

    @Test
    fun `cropped ROI detections subtract inputOrigin for session peaks and do not append spurious geometryChanges`() {
        val w = writer(imageEvery = 0)
        // Frame 0: full-frame detection (480x640 upright at rot=90, scale 0.4, padLeft 32).
        w.frame(0, detected = detection)
        // Frame 1: cropped square 200x200 ROI at origin (120, 140), scale 256/200 = 1.28, pad (0, 0).
        val roiDetection =
            StickerCenterDetection(
                peaks = listOf(StickerCenterPeak(170.0, 240.0, 0.92f, 0.4, 0.5)),
                uprightWidth = 200,
                uprightHeight = 200,
                inferenceMs = 6.0,
                inputScale = 1.28,
                inputPadLeft = 0,
                inputPadTop = 0,
                inputOriginX = 120,
                inputOriginY = 140,
            )
        w.frame(1, detected = roiDetection)
        val saved = w.save(partial, tags, null)
        val dir = File(saved.path)
        val m = ContinuousSessionJson.readManifest(dir)
        assertEquals(480, m.geometry?.uprightWidth)
        assertEquals(640, m.geometry?.uprightHeight)
        assertEquals(0.4, m.geometry?.letterboxScale)
        assertTrue(m.geometryChanges.isEmpty(), "ROI crop must not record spurious geometryChanges: ${m.geometryChanges}")

        val frames = ContinuousSessionJson.readFrames(dir)
        assertEquals(2, frames.size)
        val roiPeak = frames[1].peaks.single()
        assertEquals((170.0 - 120) * 1.28, roiPeak.x, 1e-9)
        assertEquals((240.0 - 140) * 1.28, roiPeak.y, 1e-9)
    }

    @Test
    fun `the analyzer side allocates its 8 slots once, for 600 frames, and every frame is written or skipped`() {
        val w = writer(imageEvery = 0)
        repeat(600) {
            w.frame(it)
            if (it % 4 == 3) w.awaitWritten()
        }
        assertEquals(8, w.slotAllocations)
        assertEquals(ContinuousSessionFormat.QUEUE_FRAMES, w.slotAllocations)
        val m = ContinuousSessionJson.readManifest(File(w.save(partial, tags, null).path))
        assertEquals(600, m.frameCount + m.captureSkips)
        assertEquals(8, w.slotAllocations)
    }

    @Test
    fun `a full queue skips the frame, counts it and marks the session defective`() {
        val gate = CountDownLatch(1)
        val w = writer(threads = gated(gate))
        repeat(8) { w.frame(it) }
        assertEquals(0, w.status.skips)
        // With the writer blocked all 8 slots are in use: the next image frame gets no buffer and is counted as a skip.
        assertNull(w.modelInputBuffer(9))
        w.frame(9)
        assertEquals(1, w.status.skips)
        assertEquals(8, w.status.frames)
        assertEquals(8, w.slotAllocations)
        gate.countDown()
        val saved = w.save(partial, tags, null)
        assertEquals(listOf("captureSkips=1"), saved.defectReasons)
        val m = ContinuousSessionJson.readManifest(File(saved.path))
        assertEquals(1, m.captureSkips)
        assertTrue(m.defective)
        assertEquals(8, m.frameCount)
    }

    @Test
    fun `capture stops itself at 600 frames`() {
        val w = writer(imageEvery = 0)
        repeat(605) {
            w.frame(it)
            w.awaitWritten()
        }
        assertFalse(w.status.recording)
        assertFalse(w.recording)
        assertEquals(SessionStopReason.FRAME_CAP, w.status.stopReason)
        assertEquals(null, w.modelInputBuffer(0))
        val m = ContinuousSessionJson.readManifest(File(w.save(partial, tags, null).path))
        assertEquals(600, m.frameCount)
        assertEquals(SessionStopReason.FRAME_CAP, m.stopReason)
        assertEquals(600, ContinuousSessionFormat.FRAME_CAP)
        assertEquals(40_000_000L, ContinuousSessionFormat.SIZE_CAP_BYTES)
        assertEquals(8, ContinuousSessionFormat.QUEUE_FRAMES)
    }

    @Test
    fun `capture stops itself before the byte cap is passed`() {
        val cap = ContinuousSessionWriter.MANIFEST_RESERVE_BYTES + 300_000
        val w = writer(sizeCap = cap, imageEvery = 1)
        repeat(4) {
            w.frame(it)
            w.awaitWritten()
        }
        val saved = w.save(partial, tags, null)
        val m = ContinuousSessionJson.readManifest(File(saved.path))
        assertEquals(SessionStopReason.SIZE_CAP, m.stopReason)
        assertEquals(1, m.frameCount)
        assertTrue(m.bytes <= cap - ContinuousSessionWriter.MANIFEST_RESERVE_BYTES)
        val total = File(saved.path).walkTopDown().filter { it.isFile }.sumOf { it.length() }
        assertTrue(total <= cap, "$total > $cap")
    }

    @Test
    fun `frames queued when the byte cap is hit are counted in captureSkips, not lost`() {
        val gate = CountDownLatch(1)
        val cap = ContinuousSessionWriter.MANIFEST_RESERVE_BYTES + 300_000
        val w = writer(sizeCap = cap, imageEvery = 1, threads = gated(gate))
        // All four are queued while recording; frame 0 fits, frame 1 passes the cap, frames 2-3 are then dropped.
        repeat(4) { w.frame(it) }
        assertEquals(4, w.status.frames)
        gate.countDown()
        val m = ContinuousSessionJson.readManifest(File(w.save(partial, tags, null).path))
        assertEquals(1, m.frameCount)
        assertEquals(3, m.captureSkips)
        assertEquals(m.frameCount + m.captureSkips, 4)
        assertTrue(m.defective)
    }

    @Test
    fun `after a failed save a discard still deletes the temp dir`() {
        val w = writer()
        repeat(3) { w.frame(it) }
        w.awaitWritten()
        // A directory already at the final name makes the rename step fail.
        w.finalDir.mkdirs()
        org.junit.jupiter.api.Assertions
            .assertThrows(IllegalStateException::class.java) { w.save(partial, tags, null) }
        assertTrue(w.tempDir.isDirectory)
        assertTrue(w.discard())
        assertFalse(w.tempDir.exists())
    }

    @Test
    fun `a discard right after a failed save does not wait on a writer thread that is still exiting`() {
        // The writer thread outlives its failed command, as it does while it closes the PNG encoder.
        val lingering =
            ThreadFactory { work ->
                Thread {
                    work.run()
                    Thread.sleep(500)
                }
            }
        val w = writer(threads = lingering)
        w.frame(0)
        w.awaitWritten()
        w.finalDir.mkdirs()
        assertThrows(IllegalStateException::class.java) { w.save(partial, tags, null) }
        assertTimeoutPreemptively(Duration.ofSeconds(20)) { assertTrue(w.discard()) }
        assertFalse(w.tempDir.exists())
    }

    @Test
    fun `the first session of a process deletes temp dirs a process death left`() {
        val orphan = File(root, ContinuousSessionFormat.TEMP_PREFIX + "20261125-101010-tb128xu").apply { mkdirs() }
        File(orphan, ContinuousSessionFormat.FRAMES).writeText("{}\n")
        val kept = File(root, "20261125-101010-tb128xu-done").apply { mkdirs() }
        val factory = DebugContinuousSessionWriterFactory({ root }, "b".repeat(40), "2.3.2")
        val first = factory.create(setup) as ContinuousSessionWriter
        assertFalse(orphan.exists())
        assertTrue(kept.isDirectory)
        first.onFrame(0, emptyList(), snapshot(0), detection, false)
        first.frameDone(1, 1, 90, 640, 480, 0, 0, 640, 480)
        first.awaitWritten()
        // A later session of the same process never sweeps a live one.
        val second = factory.create(setup.copy(sessionId = "20261126-120001-tb128xu")) as ContinuousSessionWriter
        assertTrue(first.tempDir.isDirectory)
        first.discard()
        second.discard()
    }

    @Test
    fun `an interrupted write leaves only the temp dir, which no reader takes as complete`() {
        val w = writer()
        repeat(3) { w.frame(it) }
        w.awaitWritten()
        w.kill()
        assertTrue(w.tempDir.isDirectory)
        assertFalse(File(w.tempDir, ContinuousSessionFormat.MANIFEST).exists())
        assertFalse(w.finalDir.exists())
        assertTrue(ContinuousSessionFormat.sessions(root).isEmpty())
    }

    @Test
    fun `discard deletes the temp dir and leaves nothing under the session id`() {
        val w = writer()
        repeat(4) { w.frame(it) }
        assertTrue(w.discard())
        assertFalse(w.tempDir.exists())
        assertFalse(w.finalDir.exists())
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `p50 more than 10 percent over the device baseline is defective, 10 percent or less is not, and none is null`() {
        val slow = writer()
        repeat(3) { slow.frame(it, analyzerMs = 11.5) }
        val saved = slow.save(partial, tags, 10.0)
        assertEquals(listOf("capture p50 11.50 ms > 1.10 × baseline p50 10.00 ms"), saved.defectReasons)
        assertEquals(10.0, ContinuousSessionJson.readManifest(File(saved.path)).latencyBaselineP50Ms)
        File(saved.path).deleteRecursively()
        val ok = writer()
        repeat(3) { ok.frame(it, analyzerMs = 11.0) }
        assertTrue(ok.save(partial, tags, 10.0).defectReasons.isEmpty())
        File(root, setup.sessionId).deleteRecursively()
        val noBaseline = writer()
        repeat(3) { noBaseline.frame(it, analyzerMs = 50.0) }
        val unjudged = noBaseline.save(partial, tags, null)
        assertTrue(unjudged.defectReasons.isEmpty())
        assertNull(ContinuousSessionJson.readManifest(File(unjudged.path)).latencyBaselineP50Ms)
    }

    @Test
    fun `outcome follows the export and the last snapshot, and the net is the labeller's pre-fill`() {
        val lost = writer()
        lost.frame(0, tracked = false)
        assertEquals(SessionOutcome.LOST_TRACKING, lost.save(partial, tags, null).outcome)
        File(root, setup.sessionId).deleteRecursively()
        val failed = writer()
        failed.frame(0)
        val saved = failed.save(ContinuousScanExport.TwistDetected(0, ContinuousScanHandoff(emptyMap())), tags, null)
        assertEquals(SessionOutcome.FAILED, saved.outcome)
        assertEquals(54, saved.net.size)
    }

    @Test
    fun `a skipped frame is a frames line without observations and without a snapshot line`() {
        val w = writer(imageEvery = 0)
        w.frame(0)
        w.skipped(1)
        w.frame(2)
        val dir = File(w.save(partial, tags, null).path)
        val frames = ContinuousSessionJson.readFrames(dir)
        assertEquals(listOf(false, true, false), frames.map { it.skipped })
        assertTrue(frames[1].observations.isEmpty())
        assertEquals(listOf(0, 2), ContinuousSessionJson.readSnapshots(dir).map { it.frameIndex })
        assertEquals(3, ContinuousSessionJson.readManifest(dir).frameCount)
    }

    @Test
    fun `geometry is taken from the first frame with a letterbox, and a later change is appended`() {
        val w = writer(imageEvery = 0)
        w.frame(0, observations = emptyList(), detected = StickerCenterDetection.EMPTY)
        w.frame(1)
        w.frame(2)
        val other = StickerCenterDetection(emptyList(), 480, 600, 1.0, 0.4, 0, 8)
        w.frame(3, detected = other, crop = 600)
        w.frame(4, detected = other, crop = 600)
        val m = ContinuousSessionJson.readManifest(File(w.save(partial, tags, null).path))
        assertEquals(0.4, m.geometry?.letterboxScale)
        assertEquals(32, m.geometry?.padLeft)
        assertEquals(640, m.geometry?.cropRight)
        assertEquals(listOf(3), m.geometryChanges.map { it.frameIndex })
        assertEquals(
            600,
            m.geometryChanges
                .single()
                .geometry.cropRight,
        )
        assertEquals(
            8,
            m.geometryChanges
                .single()
                .geometry.padTop,
        )
    }

    @Test
    fun `latency statistics, dropped-frame estimate, session ids and baselines`() {
        assertEquals(2.0, SessionLatency.p50(listOf(3.0, 1.0, 2.0)))
        assertEquals(19.0, SessionLatency.p95((1..20).map { it.toDouble() }))
        assertNull(SessionLatency.p50(emptyList()))
        assertEquals(0, SessionLatency.droppedFrames(listOf(0, 33, 66, 99)))
        assertEquals(3, SessionLatency.droppedFrames(listOf(0, 33, 66, 165, 198, 264)))
        // W8: <yyyyMMdd-HHmmss>-<device>-<label>, sanitised to [a-z0-9-].
        assertEquals("20261126-091502-tb128xu-run-1", SessionFiles.sessionId(LocalDateTime.of(2026, 11, 26, 9, 15, 2), "TB128XU", "Run 1"))
        assertEquals("20261126-091502-sm-s721b", SessionFiles.sessionId(LocalDateTime.of(2026, 11, 26, 9, 15, 2), "SM-S721B", null))
        assertEquals(
            "20261126-091502-lenovo-tb128xu",
            SessionFiles.sessionId(LocalDateTime.of(2026, 11, 26, 9, 15, 2), "Lenovo TB128XU", "  "),
        )
        val stored = SessionFiles.writeBaseline(root, "TB128XU", listOf(30.0, 32.0, 31.0), "2026-11-26T00:00:00Z")
        assertNotNull(stored)
        assertEquals(31.0, SessionFiles.readBaseline(root, "TB128XU")?.p50Ms)
        assertTrue(SessionFiles.baselineFile(root, "TB128XU").name.startsWith(".baseline-"))
        assertNull(SessionFiles.readBaseline(root, "other"))
        assertNull(SessionFiles.writeBaseline(root, "x", emptyList()))
        // Baselines sit outside any session dir and are never read as a session.
        assertTrue(ContinuousSessionFormat.sessions(root).isEmpty())
    }

    @Test
    fun `the debug factory writes under files continuous-sessions, keeps baselines and writes labels beside predictions`() {
        val sessions = SessionFiles.root(root)
        assertEquals("continuous-sessions", sessions.name)
        val factory = DebugContinuousSessionWriterFactory({ sessions }, "b".repeat(40), "2.3.2")
        val session = factory.create(setup)
        session.onFrame(0, emptyList(), snapshot(0), detection, false)
        session.frameDone(1, 1, 90, 640, 480, 0, 0, 640, 480)
        val saved = session.save(partial, tags, null)
        assertEquals(File(sessions, setup.sessionId).path, saved.path)
        assertEquals("b".repeat(40), ContinuousSessionJson.readManifest(File(saved.path)).buildCommit)
        assertNull(factory.baseline("TB128XU"))
        assertEquals(20.0, factory.saveBaseline("TB128XU", listOf(20.0))?.p50Ms)
        assertEquals(20.0, factory.baseline("TB128XU")?.p50Ms)
        val labels =
            ContinuousSessionLabels.of(
                List(54) {
                    dev.cubentia.domain.recognition
                        .StickerTruth(null, null, false)
                },
                null,
            )
        factory.writeLabels(saved, labels)
        assertEquals(labels, ContinuousSessionJson.readLabels(File(saved.path)))
        // labels.json sits beside the predictions, never inside them.
        assertEquals(1, ContinuousSessionJson.readSnapshots(File(saved.path)).size)
    }

    @Test
    fun `a frame write failure with a successful rename is saved as a defective session`() {
        val w = writer(imageEvery = 1)
        // A directory where frame 1's PNG goes: that write throws after the streams are open.
        File(w.tempDir, ContinuousSessionFormat.imageName(1)).mkdirs()
        repeat(3) {
            w.frame(it)
            w.awaitWritten()
        }
        assertFalse(w.status.recording)
        val saved = w.save(partial, tags, null)
        val m = ContinuousSessionJson.readManifest(File(saved.path))
        assertTrue(m.defective)
        assertTrue(m.defectReasons.any { it.startsWith("WRITE_FAILED") }, m.defectReasons.toString())
        assertEquals(1, m.frameCount)
    }

    @Test
    fun `a write failure stops the session without throwing on the writer thread`() {
        root.mkdirs()
        // A file where the temp directory should be: every write fails.
        File(root, ContinuousSessionFormat.TEMP_PREFIX + setup.sessionId).writeText("blocker")
        val w = writer()
        w.frame(0)
        w.awaitWritten()
        assertFalse(w.status.recording)
        org.junit.jupiter.api.Assertions
            .assertThrows(Exception::class.java) { w.save(partial, tags, null) }
    }

    @Test
    fun `the PNG encoder reuses its buffers across frames and stays lossless`() {
        val encoder = RgbPng(256, 256)
        val first = encoder.encode(image)
        val again = encoder.encode(image)
        assertEquals(first, again)
        val bytes =
            java.io
                .ByteArrayOutputStream()
                .also(encoder::writeTo)
                .toByteArray()
        assertEquals(first, bytes.size)
        val png = ImageIO.read(bytes.inputStream())
        assertEquals(image[0].toInt() and 0xff, png.getRGB(0, 0) shr 16 and 0xff)
        encoder.close()
        assertTrue(RgbPng.encode(image, 256, 256).contentEquals(bytes))
        assertEquals(5, ContinuousSessionWriter.utf8Length("a·bc") - 0)
    }

    private companion object {
        /** A Lenovo TB128XU recording the free-order reader accepts (`FreeFaceParityTest` replays it too). */
        const val LENOVO = "docs/evidence/quick-scan-2026-12/477-before/lenovo/20261201-100441-lenovo-tb128xu"
    }
}
