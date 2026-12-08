package dev.cubentia.domain.recognition.continuous.session

import dev.cubentia.domain.recognition.evaluation.freeface.FreeFaceReplay
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Story 10.40 part B: what a session of the free-order reader adds to the format (the manifest's reader, the decode
 * lines, its outcome) and the replay check of such a session against its own `decodes.jsonl`.
 */
class FreeOrderSessionTest {
    @TempDir lateinit var temp: File

    private val repo: File =
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "Fixtures/continuous").isDirectory }
    private val lenovo = File(repo, LENOVO)

    private fun manifest() = ContinuousSessionJson.readManifest(lenovo)

    /** A copy of the recorded Lenovo session's frames with [decodes] as its `decodes.jsonl` (none when null). */
    private fun session(
        name: String,
        frames: List<ContinuousSessionFrame> = ContinuousSessionJson.readFrames(lenovo),
        decodes: List<SessionDecode>? = FreeOrderSessionCheck.replay(frames),
        captureSkips: Int = 0,
        readerRevision: Int = FreeFaceScan.REVISION,
    ): File {
        val dir = File(temp, name).apply { mkdirs() }
        File(dir, ContinuousSessionFormat.MANIFEST).writeText(
            ContinuousSessionJson.encodeManifest(
                manifest().copy(
                    sessionId = name,
                    reader = SessionReader.FREE_ORDER,
                    readerRevision = readerRevision,
                    captureSkips = captureSkips,
                ),
            ),
        )
        File(dir, ContinuousSessionFormat.FRAMES).writeText(frames.joinToString("") { ContinuousSessionJson.encodeFrame(it) + "\n" })
        if (decodes != null) {
            File(dir, ContinuousSessionFormat.DECODES).writeText(decodes.joinToString("") { ContinuousSessionJson.encodeDecode(it) + "\n" })
        }
        return dir
    }

    @Test
    fun `the reader is written only for a free-order session, and a manifest without it is a mapper session`() {
        val mapper = manifest()
        assertEquals(SessionReader.CONTINUOUS, mapper.reader)
        val text = ContinuousSessionJson.encodeManifest(mapper)
        assertFalse(text.contains("reader"))
        assertEquals(mapper, ContinuousSessionJson.decodeManifest(text))
        val free = mapper.copy(reader = SessionReader.FREE_ORDER)
        val freeText = ContinuousSessionJson.encodeManifest(free)
        assertTrue(freeText.contains("\"reader\": \"free-order\""), freeText)
        assertEquals(free, ContinuousSessionJson.decodeManifest(freeText))
        // Nothing else moves: without the reader's line the two manifests are the same text.
        assertEquals(
            text.lines().map { it.removeSuffix(",") },
            freeText.lines().filterNot { it.contains("\"reader\"") }.map { it.removeSuffix(",") },
        )
    }

    /**
     * What holds for every session of [sessions], by the reader in its manifest: a mapper session encodes without a
     * reader, has no decodes and is not checkable; a free-order session encodes its reader and, when it has decodes,
     * replays to them or says why it cannot be compared; a session recorded by an earlier revision of the reader may
     * differ (Story 10.41 fix). Returns the number of sessions of each reader.
     */
    private fun assertReadByTheirReader(sessions: List<File>): Map<SessionReader, Int> {
        for (dir in sessions) {
            val read = ContinuousSessionJson.readManifest(dir)
            val text = ContinuousSessionJson.encodeManifest(read)
            val check = FreeFaceReplay.check(dir)
            when (read.reader) {
                SessionReader.CONTINUOUS -> {
                    assertFalse(text.contains("reader"), dir.path)
                    assertNull(ContinuousSessionJson.readDecodes(dir), dir.path)
                    // A session without decodes is not checkable, which is not a difference.
                    assertEquals(FreeOrderSessionCheck.Result.NotCheckable("no decodes.jsonl"), check, dir.path)
                }

                SessionReader.FREE_ORDER -> {
                    assertTrue(text.contains("\"reader\": \"free-order\""), dir.path)
                    assertFalse(File(dir, ContinuousSessionFormat.SNAPSHOTS).exists(), dir.path)
                    assertEquals(read.readerRevision, FreeOrderSessionCheck.recordedRevision(dir), dir.path)
                    if (check is FreeOrderSessionCheck.Result.Compared && !FreeOrderSessionCheck.recordedByAnotherRevision(dir)) {
                        assertEquals(emptyList<String>(), check.differences, dir.path)
                    }
                }
            }
        }
        return sessions.groupingBy { ContinuousSessionJson.readManifest(it).reader }.eachCount()
    }

    @Test
    fun `every session in the repository reads by the reader in its manifest`() {
        val sessions =
            listOf(
                "docs/evidence/quick-scan-2026-12",
                "Fixtures/continuous",
            ).flatMap { FreeFaceReplay.sessionsUnder(File(repo, it)) }
        assertTrue(sessions.size > MANY_SESSIONS)
        // Story 10.41: free-order sessions are among them; the mapper sessions recorded before stay as they were.
        // Story 10.42: the mapper is removed, so their number is final.
        assertEquals(MAPPER_ERA_SESSIONS, assertReadByTheirReader(sessions).getOrDefault(SessionReader.CONTINUOUS, 0))
    }

    @Test
    fun `the same holds with free-order sessions among the mapper sessions`() {
        lenovo.copyRecursively(File(temp, "evidence/mapper/a-mapper"))
        File(temp, "evidence/free-order").mkdirs()
        session("evidence/free-order/b-free")
        session("evidence/free-order/c-free-no-decodes", decodes = null)
        session("evidence/free-order/d-free-skips", captureSkips = 2)
        val sessions = FreeFaceReplay.sessionsUnder(File(temp, "evidence"))
        assertEquals(4, sessions.size)
        assertEquals(mapOf(SessionReader.CONTINUOUS to 1, SessionReader.FREE_ORDER to 3), assertReadByTheirReader(sessions))
    }

    @Test
    fun `the reader revision is written from the second on, and a session of an earlier one is expected to differ`() {
        val first = manifest().copy(reader = SessionReader.FREE_ORDER)
        assertEquals(FreeFaceScan.FIRST_REVISION, first.readerRevision)
        val firstText = ContinuousSessionJson.encodeManifest(first)
        assertFalse(firstText.contains("readerRevision"), firstText)
        val current = first.copy(readerRevision = FreeFaceScan.REVISION)
        val currentText = ContinuousSessionJson.encodeManifest(current)
        assertTrue(currentText.contains("\"readerRevision\": ${FreeFaceScan.REVISION}"), currentText)
        assertEquals(current, ContinuousSessionJson.decodeManifest(currentText))
        assertEquals(first, ContinuousSessionJson.decodeManifest(firstText))

        // The recorded decodes are changed in both sessions; only the one of the current revision must replay to them.
        val frames = ContinuousSessionJson.readFrames(lenovo)
        val decodes = FreeOrderSessionCheck.replay(frames)
        val changed = decodes.toMutableList().also { it[1] = it[1].copy(fixedFaces = it[1].fixedFaces + 1) }
        val old = session("old-revision", frames, changed, readerRevision = FreeFaceScan.FIRST_REVISION)
        val new = session("this-revision", frames, changed)
        assertTrue(FreeOrderSessionCheck.recordedByAnotherRevision(old))
        assertFalse(FreeOrderSessionCheck.recordedByAnotherRevision(new))
        assertEquals(FreeFaceScan.FIRST_REVISION, FreeOrderSessionCheck.recordedRevision(old))
        val check = FreeFaceReplay.check(old)
        assertEquals(1, (check as FreeOrderSessionCheck.Result.Compared).differences.size)
        assertEquals(
            "check: 1 differing of ${decodes.size} decodes (expected to differ: recorded with reader revision 1, " +
                "replayed with ${FreeFaceScan.REVISION})",
            FreeFaceReplay.describe(check, FreeFaceScan.FIRST_REVISION),
        )
        assertEquals("check: 1 differing of ${decodes.size} decodes", FreeFaceReplay.describe(FreeFaceReplay.check(new)))
        // An old session that replays the same does not claim to differ.
        val same = FreeFaceReplay.check(session("old-same", frames, decodes, readerRevision = FreeFaceScan.FIRST_REVISION))
        assertEquals(
            "check: 0 differing of ${decodes.size} decodes (recorded with reader revision 1; replays the same with " +
                "${FreeFaceScan.REVISION})",
            FreeFaceReplay.describe(same, FreeFaceScan.FIRST_REVISION),
        )
        // What fails the replay task: the current revision's differences and those of an unknown revision, not an earlier one's.
        assertEquals(1, FreeFaceReplay.failingDifferences(FreeFaceReplay.check(new), FreeOrderSessionCheck.recordedRevision(new)))
        assertEquals(0, FreeFaceReplay.failingDifferences(check, FreeOrderSessionCheck.recordedRevision(old)))
        assertEquals(0, FreeFaceReplay.failingDifferences(FreeOrderSessionCheck.Result.NotCheckable("x"), FreeFaceScan.REVISION))
        // Among the repository's sessions, the old one passes although it differs.
        assertReadByTheirReader(listOf(old))
        // Without a readable manifest nothing is known about the revision: differences count.
        File(old, ContinuousSessionFormat.MANIFEST).writeText("not a manifest")
        assertNull(FreeOrderSessionCheck.recordedRevision(old))
        assertFalse(FreeOrderSessionCheck.recordedByAnotherRevision(old))
        assertEquals(1, FreeFaceReplay.failingDifferences(FreeFaceReplay.check(old), FreeOrderSessionCheck.recordedRevision(old)))
    }

    @Test
    fun `a decode line round-trips exactly, with and without a color margin`() {
        val legal = SessionDecode(412, SessionDecode.LEGAL, 5, 2, true, "W".repeat(54), 10.0 / 3)
        val few = SessionDecode(3, SessionDecode.FEW, 0, 0, false, "", null)
        // Story 10.41 fix: whether the cube is unique only by votes is written only when it is.
        val byVotes = legal.copy(alternatives = 1, uniqueByVotes = true)
        assertTrue(ContinuousSessionJson.encodeDecode(byVotes).endsWith(",\"uniqueByVotes\":true}"))
        assertFalse(ContinuousSessionJson.encodeDecode(legal).contains("uniqueByVotes"))
        for (decode in listOf(legal, few, byVotes, legal.copy(colorMargin = -1.0e-7, accepted = false))) {
            val line = ContinuousSessionJson.encodeDecode(decode)
            assertFalse(line.contains("\n"))
            assertEquals(decode, ContinuousSessionJson.decodeDecode(line))
        }
        assertEquals(
            """{"frameIndex":3,"kind":"few","fixedFaces":0,"alternatives":0,"accepted":false,"net":"","colorMargin":null}""",
            ContinuousSessionJson.encodeDecode(few),
        )
    }

    @Test
    fun `a free-order session is complete when accepted, partial with a side seen, else lost`() {
        assertEquals(SessionOutcome.COMPLETE, SessionOutcome.deriveFreeOrder(accepted = true, sidesSeen = 6))
        assertEquals(SessionOutcome.PARTIAL, SessionOutcome.deriveFreeOrder(accepted = false, sidesSeen = 6))
        assertEquals(SessionOutcome.PARTIAL, SessionOutcome.deriveFreeOrder(accepted = false, sidesSeen = 1))
        assertEquals(SessionOutcome.LOST_TRACKING, SessionOutcome.deriveFreeOrder(accepted = false, sidesSeen = 0))
    }

    @Test
    fun `the decodes of a recorded scan have every kind's fields and end at the accepted cube`() {
        val decodes = FreeOrderSessionCheck.replay(ContinuousSessionJson.readFrames(lenovo))
        assertTrue(decodes.size > 3)
        assertTrue(decodes.last().accepted)
        assertEquals(1, decodes.count { it.accepted })
        assertEquals(54, decodes.last().net.length)
        assertEquals(1, decodes.last().alternatives)
        for (decode in decodes) {
            when (decode.kind) {
                SessionDecode.FEW -> assertTrue(decode.net.isEmpty() && decode.colorMargin == null && !decode.accepted)
                SessionDecode.NONE -> assertTrue(decode.net.isEmpty() && decode.colorMargin != null && decode.alternatives == 0)
                else -> assertTrue(decode.kind == SessionDecode.LEGAL && decode.net.length == 54 && decode.alternatives >= 1)
            }
        }
        assertTrue(decodes.any { it.kind == SessionDecode.FEW })
        // The Python-order replay feeds on after the accept; up to it the two agree on this session, which has no skipped frame.
        assertEquals(decodes, FreeFaceReplay.replay(lenovo).take(decodes.size))
    }

    @Test
    fun `a recorded free-order session replays to its decodes`() {
        val dir = session("same")
        val result = FreeFaceReplay.check(dir) as FreeOrderSessionCheck.Result.Compared
        assertEquals(ContinuousSessionJson.readDecodes(dir)!!.size, result.decodes)
        assertTrue(result.decodes > 3)
        assertEquals(emptyList<String>(), result.differences)
    }

    @Test
    fun `frames the pipeline did not read are not replayed, and nothing is replayed after the accept`() {
        val frames = ContinuousSessionJson.readFrames(lenovo)
        val first = frames.first()
        // A skipped frame two seconds before the first read one: fed to the scan it would move every decode's time.
        val skipped = first.copy(frameIndex = -1, timestampMs = first.timestampMs - 2_000, observations = emptyList(), skipped = true)
        val expected = FreeOrderSessionCheck.replay(frames)
        assertEquals(expected, FreeOrderSessionCheck.replay(listOf(skipped) + frames))
        assertTrue(frames.last().frameIndex > expected.last().frameIndex, "the recording goes on after the accept")
        val result = FreeFaceReplay.check(session("skipped", listOf(skipped) + frames, expected))
        assertEquals(FreeOrderSessionCheck.Result.Compared(expected.size, emptyList()), result)
    }

    @Test
    fun `a differing, missing or extra decode is reported with its frame`() {
        val frames = ContinuousSessionJson.readFrames(lenovo)
        val decodes = FreeOrderSessionCheck.replay(frames)
        val changed = decodes.toMutableList().also { it[1] = it[1].copy(fixedFaces = it[1].fixedFaces + 1) }
        val one = (FreeFaceReplay.check(session("changed", frames, changed)) as FreeOrderSessionCheck.Result.Compared).differences
        assertEquals(1, one.size)
        assertTrue(one.single().startsWith("frame ${decodes[1].frameIndex}: recorded "), one.single())

        val short = (FreeFaceReplay.check(session("short", frames, decodes.dropLast(1))) as FreeOrderSessionCheck.Result.Compared)
        assertEquals(decodes.size - 1, short.decodes)
        assertEquals(1, short.differences.size)
        assertTrue(short.differences.single().startsWith("frame ${decodes.last().frameIndex}: not recorded"), short.differences.single())

        val extra = decodes + decodes.last().copy(frameIndex = decodes.last().frameIndex + 40)
        val long = (FreeFaceReplay.check(session("long", frames, extra)) as FreeOrderSessionCheck.Result.Compared).differences
        assertTrue(long.single().endsWith("not replayed"), long.single())

        // The margin's last digits may differ between a device and the JVM; anything larger is a difference.
        val legal = decodes.indexOfFirst { it.colorMargin != null }

        fun withMargin(delta: Double) =
            decodes.toMutableList().also {
                it[legal] =
                    it[legal].copy(colorMargin = it[legal].colorMargin!! + delta)
            }
        val near = FreeFaceReplay.check(session("near", frames, withMargin(1e-12))) as FreeOrderSessionCheck.Result.Compared
        assertEquals(emptyList<String>(), near.differences)
        val far = FreeFaceReplay.check(session("far", frames, withMargin(1e-6))) as FreeOrderSessionCheck.Result.Compared
        assertEquals(1, far.differences.size)

        assertEquals(FreeOrderSessionCheck.Result.NotCheckable("no decodes.jsonl"), FreeFaceReplay.check(session("none", frames, null)))
    }

    @Test
    fun `a session whose reader read frames that were not recorded is not checkable, by the manifest's capture skips`() {
        // Every frame line is there, so only the manifest tells; the decodes are changed, and are still not differences.
        val frames = ContinuousSessionJson.readFrames(lenovo)
        val decodes = FreeOrderSessionCheck.replay(frames)
        val changed = decodes.toMutableList().also { it[1] = it[1].copy(fixedFaces = it[1].fixedFaces + 1) }
        val dir = session("skips", frames, changed, captureSkips = 3)
        val result = FreeFaceReplay.check(dir)
        assertEquals(FreeOrderSessionCheck.Result.NotCheckable("3 frames the reader read are not recorded"), result)
        assertEquals("check: not checkable (3 frames the reader read are not recorded)", FreeFaceReplay.describe(result))
        // The same files without the skips are compared, and differ.
        val compared = FreeFaceReplay.check(session("no-skips", frames, changed)) as FreeOrderSessionCheck.Result.Compared
        assertEquals(1, compared.differences.size)
        assertEquals("check: 1 differing of ${decodes.size} decodes", FreeFaceReplay.describe(compared))
    }

    @Test
    fun `a session with a gap in its frame indices is not checkable, with or without a readable manifest`() {
        val frames = ContinuousSessionJson.readFrames(lenovo)
        val decodes = FreeOrderSessionCheck.replay(frames)
        // Two frames the reader read are not in the recording; the manifest counts no skip.
        val holed = frames.filterNot { it.frameIndex == 7 || it.frameIndex == 8 }
        assertEquals(frames.size - 2, holed.size)
        val expected = FreeOrderSessionCheck.Result.NotCheckable("2 frames the reader read are not recorded")
        val dir = session("gap", holed, decodes)
        assertEquals(expected, FreeFaceReplay.check(dir))
        // Without a readable manifest the gap still tells.
        File(dir, ContinuousSessionFormat.MANIFEST).writeText("not a manifest")
        assertEquals(expected, FreeOrderSessionCheck.check(dir))
        // The larger of the two counts is reported: the manifest's skips include frames dropped at the end.
        assertEquals(
            FreeOrderSessionCheck.Result.NotCheckable("5 frames the reader read are not recorded"),
            FreeFaceReplay.check(session("gap-and-skips", holed, decodes, captureSkips = 5)),
        )

        // No gap: a skipped frame is a line of its own, and a recording may start above frame 0.
        val skipped = frames.map { if (it.frameIndex == 7) it.copy(observations = emptyList(), skipped = true) else it }
        assertTrue(
            FreeFaceReplay.check(
                session("skipped-line", skipped, FreeOrderSessionCheck.replay(skipped)),
            ) is FreeOrderSessionCheck.Result.Compared,
        )
        val later = frames.map { it.copy(frameIndex = it.frameIndex + 40) }
        assertEquals(
            FreeOrderSessionCheck.Result.Compared(decodes.size, emptyList()),
            FreeFaceReplay.check(session("later", later, FreeOrderSessionCheck.replay(later))),
        )
        // A whole recording without a readable manifest is still compared.
        val whole = session("no-manifest", frames, decodes)
        File(whole, ContinuousSessionFormat.MANIFEST).delete()
        assertEquals(FreeOrderSessionCheck.Result.Compared(decodes.size, emptyList()), FreeOrderSessionCheck.check(whole))
    }

    @Test
    fun `a session with a read frame that has no sensor time is not checkable`() {
        val frames = ContinuousSessionJson.readFrames(lenovo)
        val decodes = FreeOrderSessionCheck.replay(frames)
        // The device read these two frames on its fallback clock; the recording holds the unusable sensor time.
        val untimed =
            frames.map {
                if (it.frameIndex ==
                    4
                ) {
                    it.copy(timestampMs = 0)
                } else if (it.frameIndex == 5) {
                    it.copy(timestampMs = -1)
                } else {
                    it
                }
            }
        val result = FreeFaceReplay.check(session("untimed", untimed, decodes))
        assertEquals(FreeOrderSessionCheck.Result.NotCheckable("2 frames read on a fallback clock, without a sensor time"), result)
        assertEquals("check: not checkable (2 frames read on a fallback clock, without a sensor time)", FreeFaceReplay.describe(result))
        // A frame the pipeline did not read was not given to the reader: its time does not matter.
        val first = frames.first()
        val unread = first.copy(frameIndex = -1, timestampMs = 0, observations = emptyList(), skipped = true)
        assertEquals(
            FreeOrderSessionCheck.Result.Compared(decodes.size, emptyList()),
            FreeFaceReplay.check(session("unread", listOf(unread) + frames, decodes)),
        )
    }

    private companion object {
        /** A Lenovo TB128XU recording the free-order reader accepts (`FreeFaceParityTest` replays it too). */
        const val LENOVO = "docs/evidence/quick-scan-2026-12/477-before/lenovo/20261201-100441-lenovo-tb128xu"
        const val MANY_SESSIONS = 50

        /** The 44 device recordings of the mapper era in the December evidence and the two frozen synthetic sessions. */
        const val MAPPER_ERA_SESSIONS = 46
    }
}
