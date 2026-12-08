package dev.cubentia.domain.recognition.continuous.session

import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.StickerTruth
import dev.cubentia.domain.recognition.TruthSource
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.continuous.Quad2D
import dev.cubentia.domain.recognition.continuous.SyntheticCubeStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ContinuousSessionJsonTest {
    @TempDir lateinit var temp: File

    private val quad = Quad2D(listOf(Point2D(1.5, 2.25), Point2D(10.0, 2.0), Point2D(10.125, 11.0), Point2D(0.1, 10.0 / 3)))

    private fun manifest() =
        ContinuousSessionManifest(
            sessionId = "20261126-101010-lenovo",
            createdAt = "2026-11-26T10:10:10Z",
            device = SessionDevice("TB128XU", "LENOVO"),
            cube = "GAN stickerless",
            lighting = "desk lamp",
            partition = SessionPartition.HELDOUT,
            model = SessionModel("sticker_centers_v2_int8.tflite", "d18f", "2.3.2"),
            buildCommit = "0".repeat(40),
            frameCount = 3,
            framesWithObservations = 1,
            imageEvery = 3,
            imageFrames = 1,
            geometry = SessionGeometry(0, 640, 480, 0, 0, 640, 480, 640, 480, 256, 0.4, 0, 32),
            timing = SessionTiming(10, 76, 66, 33.0),
            captureSkips = 1,
            droppedFrames = 2,
            stopReason = SessionStopReason.FRAME_CAP,
            outcome = SessionOutcome.LOST_TRACKING,
            latencyP50Ms = 31.5,
            latencyP95Ms = 44.0,
            latencyBaselineP50Ms = 30.0,
            defective = true,
            defectReasons = listOf("captureSkips=1"),
            bytes = 1234,
        )

    @Test
    fun `manifest frames and labels round-trip with every field`() {
        val m = manifest()
        assertEquals(m, ContinuousSessionJson.decodeManifest(ContinuousSessionJson.encodeManifest(m)))
        val frame =
            ContinuousSessionFrame(
                frameIndex = 2,
                timestampMs = 76,
                analyzerMs = 12.375,
                inferenceMs = 8.5,
                observations = emptyList(),
                peaks = listOf(SessionPeak(12.5, 40.25, 0.875f)),
                image = ContinuousSessionFormat.imageName(2),
            )
        assertEquals(frame, ContinuousSessionJson.decodeFrame(ContinuousSessionJson.encodeFrame(frame)))
        assertEquals("images/frame-00002.png", frame.image)
        val labels =
            ContinuousSessionLabels.of(
                List(54) {
                    StickerTruth(
                        if (it ==
                            0
                        ) {
                            null
                        } else {
                            Color.home(Face.entries[it / 9])
                        },
                        // Story 10.28 provenance: the blank is an unset unknown; every pre-fill was reviewed.
                        if (it == 0) null else TruthSource.PREFILLED,
                        it != 0,
                    )
                },
                " why ",
            )
        assertEquals(SessionCountCheck.OVERRIDDEN, labels.countCheck)
        assertEquals("why", labels.overrideReason)
        assertNull(labels.stickers[0].color)
        assertEquals(labels, ContinuousSessionJson.decodeLabels(ContinuousSessionJson.encodeLabels(labels)))
        assertEquals(SessionCountCheck.REFUSED, ContinuousSessionLabels.of(labels.stickers.map { it.toTruth() }, " ").countCheck)
        assertThrows(IllegalArgumentException::class.java) {
            ContinuousSessionLabels(stickers = emptyList(), countCheck = SessionCountCheck.PASSED)
        }
    }

    @Test
    fun `another schema version is rejected`() {
        val text = ContinuousSessionJson.encodeManifest(manifest().copy(schemaVersion = 2))
        assertThrows(IllegalArgumentException::class.java) { ContinuousSessionJson.decodeManifest(text) }
    }

    @Test
    fun `observations round-trip exactly`() {
        val frames = SyntheticCubeStream.generateSequence(SyntheticCubeStream.buildScenarios()[0]).take(5)
        frames.flatMap { it.detections }.flatMap { listOf(it, it.copy(trackingOnly = true)) }.forEach { observation ->
            val dto = SessionObservation.of(observation)
            val decoded =
                ContinuousSessionJson
                    .decodeFrame(
                        ContinuousSessionJson.encodeFrame(ContinuousSessionFrame(0, 0L, 0.0, observations = listOf(dto))),
                    ).observations
                    .single()
            assertEquals(observation, decoded.toDomain())
        }
    }

    private val repo: File =
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "Fixtures/continuous").isDirectory }

    /**
     * Story 10.42: the continuous mapper and its cue type are removed; the cue of a mapper-era snapshot line is plain
     * data. Every cue the mapper could write still decodes, with its argument.
     */
    @Test
    fun `every cue of a mapper-era snapshot line decodes as plain data`() {
        val cues =
            mapOf(
                """{"type":"BringIntoView","count":null,"face":null}""" to "BringIntoView",
                """{"type":"TurnRemaining","count":3,"face":null}""" to "TurnRemaining(3)",
                """{"type":"TiltAdjacent","count":null,"face":null}""" to "TiltAdjacent",
                """{"type":"KeepTurningRealign","count":null,"face":null}""" to "KeepTurningRealign",
                """{"type":"TiltAwayLight","count":null,"face":null}""" to "TiltAwayLight",
                """{"type":"TiltAwayLightRemaining","count":2,"face":null}""" to "TiltAwayLightRemaining(2)",
                """{"type":"ResolveConflict","count":null,"face":"L"}""" to "ResolveConflict(L)",
                """{"type":"LayerTwistDetected","count":null,"face":null}""" to "LayerTwistDetected",
                """{"type":"AllVerified","count":null,"face":null}""" to "AllVerified",
                """{"type":"TiltRemainingStickers","count":40,"face":null}""" to "TiltRemainingStickers(40)",
            )
        val net = ".".repeat(54)
        cues.forEach { (cue, shown) ->
            val line =
                """{"frameIndex":1,"kind":"SCANNING","twistFrame":null,"net":"$net","state":null,"conflictedSlots":[],""" +
                    """"trackedQuads":[],"globalAnchored":false,"cue":$cue,"committedCount":0,"mappedFacesCount":0,""" +
                    """"invariantViolationCount":0,"pendingFragmentFaces":0}"""
            val snapshot = ContinuousSessionJson.decodeSnapshot(line)
            assertEquals(shown, snapshot.cue.toString())
            // What was read is written back as it was.
            assertEquals(line, ContinuousSessionJson.encodeSnapshot(snapshot))
        }
        assertEquals(Face.L, SessionCue("ResolveConflict", face = Face.L).face)
    }

    /** Story 10.42: a twist snapshot of a mapper-era session, with conflicts and tracked quads, still reads field by field. */
    @Test
    fun `a mapper-era twist snapshot line with conflicts and tracked quads decodes`() {
        val net = "....W........R........G........Y........O........B...."
        val line =
            """{"frameIndex":8,"kind":"TWIST_DETECTED","twistFrame":5,"net":"$net","state":null,"conflictedSlots":["R3"],""" +
                """"trackedQuads":[{"face":null,"localFace":"F","quad":[1.5,2.25,10.0,2.0,10.125,11.0,0.1,3.5]},""" +
                """{"face":"U","localFace":"U","quad":[1.5,2.25,10.0,2.0,10.125,11.0,0.1,3.5]}],"globalAnchored":true,""" +
                """"cue":{"type":"LayerTwistDetected","count":null,"face":null},"committedCount":6,"mappedFacesCount":2,""" +
                """"invariantViolationCount":1,"pendingFragmentFaces":1}"""
        val snapshot = ContinuousSessionJson.decodeSnapshot(line)
        assertEquals(SnapshotKind.TWIST_DETECTED, snapshot.kind)
        assertEquals(5, snapshot.twistFrame)
        assertEquals(listOf("R3"), snapshot.conflictedSlots)
        assertEquals(listOf(null, Face.U), snapshot.trackedQuads.map { it.face })
        assertEquals(listOf(Face.F, Face.U), snapshot.trackedQuads.map { it.localFace })
        assertEquals(8, snapshot.trackedQuads[0].quad.size)
        assertTrue(snapshot.globalAnchored)
        assertEquals(
            listOf(6, 2, 1, 1),
            snapshot.let {
                listOf(it.committedCount, it.mappedFacesCount, it.invariantViolationCount, it.pendingFragmentFaces)
            },
        )
        Face.entries.forEach { face ->
            assertEquals(List(9) { if (it == 4) Color.home(face) else null }, snapshot.netColors().getValue(face))
        }
        assertEquals(line, ContinuousSessionJson.encodeSnapshot(snapshot))
        assertEquals(net, SessionSnapshot.netString(Face.entries.flatMap { snapshot.netColors().getValue(it) }))
        assertThrows(IllegalArgumentException::class.java) { SessionSnapshot.colorOf('x') }
    }

    /**
     * Story 10.42: the two mapper-era sessions kept as frozen files (their generator went with the mapper) still read
     * whole: the manifest with the outcome it recorded, every frame, and every snapshot line as plain data, the last
     * one of the complete session with its cube.
     */
    @Test
    fun `the frozen mapper-era sessions still decode, with the outcome their manifest recorded`() {
        val expected = mapOf("synthetic-complete-v1" to SessionOutcome.COMPLETE, "synthetic-partial-v1" to SessionOutcome.PARTIAL)
        expected.forEach { (name, outcome) ->
            val dir = File(repo, "Fixtures/continuous/$name")
            val manifest = ContinuousSessionJson.readManifest(dir)
            assertEquals(SessionReader.CONTINUOUS, manifest.reader, name)
            assertEquals(outcome, manifest.outcome, name)
            assertTrue(manifest.synthetic, name)
            assertNotNull(manifest.goldenRevision, name)
            val frames = ContinuousSessionJson.readFrames(dir)
            assertEquals(manifest.frameCount, frames.size, name)
            val snapshots = ContinuousSessionJson.readSnapshots(dir)
            assertEquals(frames.count { !it.skipped }, snapshots.size, name)
            snapshots.forEach { assertEquals(54, it.net.length, name) }
            val last = snapshots.last()
            if (outcome == SessionOutcome.COMPLETE) {
                assertEquals(SnapshotKind.COMPLETE, last.kind)
                assertEquals("AllVerified", last.cue.type)
                assertEquals(54, last.state?.length)
                assertEquals(last.state, last.net)
            } else {
                assertEquals(SnapshotKind.SCANNING, last.kind)
                assertNull(last.state)
            }
            assertNull(ContinuousSessionJson.readDecodes(dir), name)
        }
    }

    /** Story 10.42: an outcome only the mapper could give (a layer turned mid-scan, or tracking lost) is read from the manifest. */
    @Test
    fun `a mapper-era outcome is read from the manifest, never derived`() {
        listOf(SessionOutcome.FAILED, SessionOutcome.LOST_TRACKING).forEach { outcome ->
            val text = ContinuousSessionJson.encodeManifest(manifest().copy(outcome = outcome))
            assertTrue("\"outcome\": \"$outcome\"" in text, text)
            assertEquals(outcome, ContinuousSessionJson.decodeManifest(text).outcome)
        }
    }

    /** GH #498: recordings and fixtures made before the two fields read and re-encode unchanged. */
    @Test
    fun `the preview region and the blanked mark are optional and round-trip`() {
        val plain = ContinuousSessionFrame(0, 1L, 1.0, observations = emptyList())
        assertFalse(ContinuousSessionJson.encodeFrame(plain).contains("preview"))
        assertFalse(ContinuousSessionJson.encodeManifest(manifest()).contains("imagesBlankedOutsidePreview"))
        val frame = plain.copy(preview = SessionInputRegion(1, 2, 3, 4))
        assertEquals(frame, ContinuousSessionJson.decodeFrame(ContinuousSessionJson.encodeFrame(frame)))
        val copy = manifest().copy(imagesBlankedOutsidePreview = true)
        assertEquals(copy, ContinuousSessionJson.decodeManifest(ContinuousSessionJson.encodeManifest(copy)))
        assertThrows(IllegalArgumentException::class.java) { SessionInputRegion(5, 0, 4, 1) }
    }

    @Test
    fun `only renamed directories with a manifest are complete sessions`() {
        val done = File(temp, "s1").apply { mkdirs() }
        File(done, ContinuousSessionFormat.MANIFEST).writeText(ContinuousSessionJson.encodeManifest(manifest()))
        val tmp = File(temp, ".tmp-s2").apply { mkdirs() }
        File(tmp, ContinuousSessionFormat.MANIFEST).writeText("{}")
        File(temp, "s3").mkdirs()
        File(temp, "file.txt").writeText("x")
        assertEquals(listOf("s1"), ContinuousSessionFormat.sessions(temp).map { it.name })
        assertTrue(ContinuousSessionFormat.isComplete(done))
        assertFalse(ContinuousSessionFormat.isComplete(tmp))
        assertEquals(manifest(), ContinuousSessionJson.readManifest(done))
        assertTrue(ContinuousSessionJson.readFrames(done).isEmpty())
        assertTrue(ContinuousSessionJson.readSnapshots(done).isEmpty())
        assertNull(ContinuousSessionJson.readLabels(done))
        assertTrue(ContinuousSessionFormat.sessions(File(temp, "missing")).isEmpty())
    }
}
