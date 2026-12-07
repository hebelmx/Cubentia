package dev.cubentia.domain.recognition.evaluation.freeface

import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.ValidationResult
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFormat
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFrame
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.FreeOrderSessionCheck
import dev.cubentia.domain.recognition.continuous.session.SessionDecode
import dev.cubentia.domain.recognition.continuous.session.SessionDevice
import dev.cubentia.domain.recognition.continuous.session.SessionOutcome
import dev.cubentia.domain.recognition.continuous.session.SessionReader
import dev.cubentia.domain.recognition.continuous.session.SessionSnapshot
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readManifest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Story 10.41: the scoring of free-order sessions against their written scramble, one test per row of the story's
 * matrix. The sessions are made in a temp directory from the frames of one recording of the `R F L U R F` scramble,
 * which the free-order reader accepts and the mapper finishes; nothing is added to the repository.
 */
class FreeOrderGateTest {
    @TempDir lateinit var temp: File

    private val repo: File =
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "Fixtures/continuous").isDirectory }
    private val source = File(repo, SOURCE)
    private val frames: List<ContinuousSessionFrame> by lazy { ContinuousSessionJson.readFrames(source) }
    private val decodes: List<SessionDecode> by lazy { FreeOrderSessionCheck.replay(frames) }
    private val acceptFrame: Int by lazy { decodes.single { it.accepted }.frameIndex }

    /** The recording up to the frame the reader accepts on: the mapper has not finished by then. */
    private val framesToAccept: List<ContinuousSessionFrame> by lazy { frames.filter { it.frameIndex <= acceptFrame } }

    /** A session in the temp directory: [frames] of the recording, with [decodes] as its `decodes.jsonl` (none when null). */
    private fun session(
        name: String,
        frames: List<ContinuousSessionFrame> = this.frames,
        decodes: List<SessionDecode>? = this.decodes,
        device: String = LENOVO,
        reader: SessionReader = SessionReader.FREE_ORDER,
        defectReasons: List<String> = emptyList(),
    ): File {
        val dir = File(temp, "sessions/$name").apply { mkdirs() }
        val manifest =
            ContinuousSessionJson.readManifest(source).copy(
                sessionId = name,
                device = SessionDevice(device, "test"),
                reader = reader,
                captureSkips = 0,
                defective = defectReasons.isNotEmpty(),
                defectReasons = defectReasons,
            )
        File(dir, ContinuousSessionFormat.MANIFEST).writeText(ContinuousSessionJson.encodeManifest(manifest))
        File(dir, ContinuousSessionFormat.FRAMES).writeText(frames.joinToString("") { ContinuousSessionJson.encodeFrame(it) + "\n" })
        if (decodes != null) {
            File(dir, ContinuousSessionFormat.DECODES).writeText(decodes.joinToString("") { ContinuousSessionJson.encodeDecode(it) + "\n" })
        }
        return dir
    }

    /** The recorded decodes with the accepted cube replaced by [net]. */
    private fun acceptedAs(net: String): List<SessionDecode> = decodes.map { if (it.accepted) it.copy(net = net) else it }

    private fun truth(vararg entries: Pair<String, String>): String =
        entries.joinToString(",", "{\"sessions\":{", "}}") { (session, entry) -> "\"$session\":{$entry}" }

    private fun scramble(
        moves: String,
        rest: String = "",
    ): String = "\"scramble\":\"$moves\"$rest"

    private fun score(truth: String): FreeOrderGate.Result = FreeOrderGate.score(File(temp, "sessions"), truth)

    @Test
    fun `the written scramble gives the net written down for its recordings, in the reader's centre frame`() {
        // The convention the whole gate rests on: the same net the README gives and the reader accepts (FreeFaceParityTest).
        assertEquals(R_F_L_U_R_F, FreeOrderGate.netOf("R F L U R F"))
        assertTrue(R_F_L_U_R_F in File(repo, "docs/evidence/quick-scan-2026-12/README.md").readText())
        assertEquals(R_F_L_U_R_F, decodes.single { it.accepted }.net)
        assertEquals("W".repeat(9) + "R".repeat(9) + "G".repeat(9) + "Y".repeat(9) + "O".repeat(9) + "B".repeat(9), FreeOrderGate.netOf(""))
        // A net the reader accepted on both devices (Story 10.40 device check): a legal cube with the same six centres.
        for (net in listOf(DEVICE_ACCEPTED, R_F_L_U_R_F, checkNotNull(FreeOrderGate.netOf("D2 B' L")))) {
            assertEquals("WRGYOB", (0 until 6).joinToString("") { net[it * 9 + 4].toString() })
            val facelets = Facelets(net.map { checkNotNull(SessionSnapshot.colorOf(it)) })
            assertTrue(CubeValidator.validate(facelets) is ValidationResult.Valid, net)
        }
    }

    @Test
    fun `an accepted scan of its scramble is right, timed from the first face read, and the device passes`() {
        session("full")
        session("to-accept", framesToAccept)
        val result = score(truth("full" to scramble("R F L U R F", ",\"tags\":[\"new-brand\"]"), "to-accept" to scramble("R F L U R F")))
        assertEquals(2, result.scans.size)
        val full = result.scans.single { it.sessionId == "full" }
        assertEquals(true, full.right)
        assertFalse(full.wrongAccepted)
        val firstRead = frames.first { !it.skipped && it.observations.isNotEmpty() }
        val expected = frames.single { it.frameIndex == acceptFrame }.timestampMs - firstRead.timestampMs
        assertEquals(expected, full.timeToAcceptMs)
        assertTrue(expected in 1 until 15_000, "$expected ms")
        assertEquals(FreeOrderSessionCheck.Result.Compared(decodes.size, emptyList()), full.check)
        // The mapper finishes the whole recording, and has not when the reader accepts.
        assertEquals(FreeOrderGate.MapperRun(SessionOutcome.COMPLETE, true, 0), full.mapper)
        val early = result.scans.single { it.sessionId == "to-accept" }
        assertFalse(early.mapper.finished)
        assertNull(early.mapper.right)
        val device = result.devices.single()
        assertEquals(LENOVO, device.name)
        assertEquals(
            listOf(2, 2, 0, 1, 0),
            device.plain.let {
                listOf(it.scans.size, it.accepted, it.wrongAccepted, it.mapperFinished, it.mapperWrong)
            },
        )
        assertEquals(emptyList<String>(), device.failures)
        assertTrue(result.passed)
        assertEquals(0, result.exitCode)
        val text = FreeOrderGate.markdown(result)
        assertTrue("| $LENOVO | 2 | 2 | 0 | " in text, text)
        assertTrue(" | 1 | 0 | PASS |" in text, text)
        assertTrue("| `full` | $LENOVO | " in text && "| new-brand | R F L U R F | - | accepted, right | " in text, text)
        assertTrue("| finished, right | 0 differing of ${decodes.size} decodes |" in text, text)
        assertTrue("**Gate: PASS**" in text, text)
    }

    @Test
    fun `an accepted scan of another cube is a wrong accepted scan, fails its device and is named`() {
        session("good", framesToAccept)
        session("bad", framesToAccept, acceptedAs(checkNotNull(FreeOrderGate.netOf("R F L U R F'"))))
        session("other-device", framesToAccept, device = GALAXY)
        val entries = listOf("good", "bad", "other-device").map { it to scramble("R F L U R F") }
        val result = score(truth(*entries.toTypedArray()))
        assertEquals(listOf("bad"), result.scans.filter { it.wrongAccepted }.map { it.sessionId })
        val (lenovo, galaxy) = result.devices.partition { it.name == LENOVO }.let { it.first.single() to it.second.single() }
        assertEquals(listOf("1 wrong accepted"), lenovo.failures)
        assertTrue(galaxy.passed)
        assertFalse(result.passed)
        assertEquals(1, result.exitCode)
        val text = FreeOrderGate.markdown(result)
        assertTrue("## Wrong accepted scans" in text, text)
        assertTrue("- `bad` ($LENOVO): accepted `${FreeOrderGate.netOf("R F L U R F'")}`, truth `$R_F_L_U_R_F`" in text, text)
        assertTrue("| accepted, WRONG |" in text, text)
        assertTrue("FAIL: 1 wrong accepted |" in text, text)
        assertTrue("**Gate: FAIL ($LENOVO)**" in text, text)
    }

    @Test
    fun `a scan that ends without an accepted decode is not finished and never wrong`() {
        val before = frames.filter { it.frameIndex < acceptFrame }
        session("stopped", before, FreeOrderSessionCheck.replay(before))
        // The truth is another cube: without an accepted decode there is still nothing wrong.
        val result = score(truth("stopped" to scramble("U")))
        val scan = result.scans.single()
        assertFalse(scan.accepted)
        assertNull(scan.right)
        assertFalse(scan.wrongAccepted)
        assertNull(scan.timeToAcceptMs)
        val device = result.devices.single()
        assertEquals(0, device.wrongAccepted)
        assertEquals(listOf("accepted 0, not more than the mapper's 0", "no time to accept"), device.failures)
        assertEquals(1, result.exitCode)
        assertTrue("| not accepted | - | not finished (" in FreeOrderGate.markdown(result))
    }

    @Test
    fun `a layer-turned scan is right as the cube before or after the turn, wrong otherwise, and has its own row`() {
        session("plain", framesToAccept)
        listOf("before", "after", "neither").forEach { session(it, framesToAccept) }
        val turned = ",\"tags\":[\"layer-turned\"]"
        val result =
            score(
                truth(
                    "plain" to scramble("R F L U R F"),
                    // Accepted as the state before the turn, and as the state after it.
                    "before" to scramble("R F L U R F", ",\"turn\":\"U'\"$turned"),
                    "after" to scramble("R F L U R", ",\"turn\":\"F\"$turned"),
                    "neither" to scramble("R F L U", ",\"turn\":\"R\"$turned"),
                ),
            )
        val right = result.scans.associate { it.sessionId to it.right }
        assertEquals(mapOf("plain" to true, "before" to true, "after" to true, "neither" to false), right)
        assertEquals(
            2,
            result.scans
                .single { it.sessionId == "after" }
                .truth.nets.size,
        )
        val device = result.devices.single()
        assertEquals(listOf("plain"), device.plain.scans.map { it.sessionId })
        assertEquals(3, device.turned.scans.size)
        assertEquals(1, device.turned.wrongAccepted)
        // The wrong layer-turned scan fails the device, although its row without turned layers is clean.
        assertEquals(0, device.plain.wrongAccepted)
        assertEquals(listOf("1 wrong accepted"), device.failures)
        val text = FreeOrderGate.markdown(result)
        assertTrue("| $LENOVO, layer turned | 3 | 3 | 1 | " in text, text)
        assertTrue("| layer-turned | R F L U R | F | accepted, right |" in text, text)
        assertTrue("- `neither` ($LENOVO): accepted `$R_F_L_U_R_F`, truth `" in text && "` or `" in text, text)

        // Without the wrong one the device passes on its plain scans; the turned ones are not in its counts.
        File(temp, "sessions/neither").deleteRecursively()
        val clean = score(truth("plain" to scramble("R F L U R F"), "after" to scramble("R F L U R", ",\"turn\":\"F\"$turned")))
        assertTrue(
            clean.passed,
            clean.devices
                .single()
                .failures
                .toString(),
        )
        assertEquals(
            1,
            clean.devices
                .single()
                .plain.accepted,
        )
    }

    @Test
    fun `the mapper on the same frames is finished or not, right or wrong against the same truth, inexact with frames missing`() {
        val quarterTurn = checkNotNull(FreeOrderGate.netOf("U"))
        // The reader's decode is made up as the cube of the truth; the mapper finishes the recording as its real cube.
        session("mapper-wrong", decodes = acceptedAs(quarterTurn))
        // One frame the device read after the accept is not in the recording.
        session("gap", frames.filterNot { it.frameIndex == acceptFrame + 3 })
        val result = score(truth("mapper-wrong" to scramble("U"), "gap" to scramble("R F L U R F")))
        val wrong = result.scans.single { it.sessionId == "mapper-wrong" }
        assertEquals(true, wrong.right)
        assertEquals(FreeOrderGate.MapperRun(SessionOutcome.COMPLETE, false, 0), wrong.mapper)
        val gap = result.scans.single { it.sessionId == "gap" }
        assertEquals(1, gap.mapper.missingFrames)
        assertFalse(gap.mapper.exact)
        assertEquals(FreeOrderSessionCheck.Result.NotCheckable("1 frames the reader read are not recorded"), gap.check)
        val row = result.devices.single().plain
        assertEquals(1, row.mapperWrong)
        assertEquals(1, row.mapperInexact)
        val text = FreeOrderGate.markdown(result)
        assertTrue("| finished, WRONG |" in text, text)
        assertTrue("inexact, 1 frames missing | not checkable (1 frames the reader read are not recorded) |" in text, text)
        assertTrue("${row.mapperFinished} (1 inexact) | 1 |" in text, text)
    }

    @Test
    fun `a session without truth, defective, of the mapper or without decodes is unscorable, named and in no count`() {
        session("scored", framesToAccept)
        session("no-truth", framesToAccept)
        session("defective", framesToAccept, acceptedAs(checkNotNull(FreeOrderGate.netOf("U"))), defectReasons = listOf("latency"))
        session("mapper", framesToAccept, decodes = null, reader = SessionReader.CONTINUOUS)
        session("no-decodes", framesToAccept, decodes = null)
        val entries = listOf("scored", "defective", "mapper", "no-decodes", "gone").map { it to scramble("R F L U R F") }
        val result = score(truth(*entries.toTypedArray()))
        assertEquals(5, result.sessions)
        assertEquals(listOf("scored"), result.scans.map { it.sessionId })
        assertEquals(
            mapOf(
                "defective" to "defective recording (latency)",
                "mapper" to "recorded with the mapper, not the free-order reader",
                "no-decodes" to "no decodes.jsonl",
                "no-truth" to "no truth entry",
            ),
            result.unscorable.associate { it.sessionId to it.reason },
        )
        // The defective scan accepted another cube: it is named, and counted nowhere.
        assertEquals(0, result.devices.single().wrongAccepted)
        assertEquals(
            1,
            result.devices
                .single()
                .plain.scans.size,
        )
        assertEquals(listOf("gone"), result.orphans)
        val text = FreeOrderGate.markdown(result)
        assertTrue("Sessions found: 5; scored: 1; unscorable: 4." in text, text)
        assertTrue("- `defective` ($LENOVO): defective recording (latency)" in text, text)
        assertTrue("## Truth entries without a session" in text && "- `gone`" in text, text)

        // Nothing scored is not a pass.
        val none = score(truth())
        assertTrue(none.scans.isEmpty() && none.unscorable.size == 5)
        assertFalse(none.passed)
        assertTrue(
            "No scan was scored." in FreeOrderGate.markdown(none) && "**Gate: FAIL (no scan was scored)**" in FreeOrderGate.markdown(none),
        )
    }

    @Test
    fun `a truth entry that does not parse fails the run and leaves its session unscorable`() {
        session("full")
        session("to-accept", framesToAccept)
        session("bad-truth", framesToAccept)
        val good = arrayOf("full" to scramble("R F L U R F"), "to-accept" to scramble("R F L U R F"))
        assertTrue(score(truth(*good)).devices.single().passed)
        val result = score(truth(*good, "bad-truth" to scramble("R F L X")))
        assertEquals(mapOf("bad-truth" to "scramble \"R F L X\" does not parse: \"X\" is not a move"), result.truth.errors)
        assertTrue(result.devices.single().passed)
        assertFalse(result.passed)
        assertEquals(1, result.exitCode)
        assertEquals(
            listOf("truth entry not usable: scramble \"R F L X\" does not parse: \"X\" is not a move"),
            result.unscorable.map {
                it.reason
            },
        )
        val text = FreeOrderGate.markdown(result)
        assertTrue("## Truth entries that cannot be used (the run fails)" in text, text)
        assertTrue("**Gate: FAIL (the truth file has errors)**" in text, text)

        fun error(entry: String): String = FreeOrderGate.parseTruth(truth("s" to entry)).errors.getValue("s")
        assertTrue("\"r\" is not a face turn" in error(scramble("R r")))
        assertTrue("\"x'\" is not a face turn" in error(scramble("x' R")))
        assertTrue("\"M2\" is not a face turn" in error(scramble("M2")))
        assertTrue("unknown tag \"dark\"" in error(scramble("R", ",\"tags\":[\"dark\"]")))
        assertTrue("needs both the turn and the tag" in error(scramble("R", ",\"turn\":\"U\"")))
        assertTrue("needs both the turn and the tag" in error(scramble("R", ",\"tags\":[\"layer-turned\"]")))
        assertTrue("must be one face turn" in error(scramble("R", ",\"turn\":\"U U\",\"tags\":[\"layer-turned\"]")))
        assertTrue("turn \"Q\" does not parse" in error(scramble("R", ",\"turn\":\"Q\",\"tags\":[\"layer-turned\"]")))

        val entry =
            FreeOrderGate.parseTruth(
                truth("s" to scramble(" R2  U' ", ",\"tags\":[\"near-solved\",\"new-lighting\"],\"note\":\"x\"")),
            )
        assertTrue(entry.valid)
        assertEquals("R2 U'", entry.entries.getValue("s").scramble)
        assertEquals(listOf(FreeOrderGate.Tag.NEAR_SOLVED, FreeOrderGate.Tag.NEW_LIGHTING), entry.entries.getValue("s").tags)

        for (broken in listOf("not json", "{}", "{\"sessions\":{\"s\":{}}}", "{\"sessions\":{\"s\":{\"scramble\":\"R\",\"cube\":1}}}")) {
            val file = FreeOrderGate.parseTruth(broken)
            assertNotNull(file.fileError, broken)
            assertFalse(file.valid)
        }
        val unread = score("not json")
        assertEquals(1, unread.exitCode)
        assertEquals(3, unread.unscorable.size)
        assertTrue("**Truth file error: the truth file is not readable" in FreeOrderGate.markdown(unread))
    }

    @Test
    fun `a median time to accept of 15 s or more fails the device`() {
        // The same scan three times slower: only the frames' sensor times change.
        val start = framesToAccept.first().timestampMs
        val slow = framesToAccept.map { it.copy(timestampMs = start + (it.timestampMs - start) * SLOWER) }
        session("slow", slow)
        val result = score(truth("slow" to scramble("R F L U R F")))
        val device = result.devices.single()
        assertTrue(checkNotNull(device.plain.medianMs) >= 15_000, device.plain.medianMs.toString())
        assertEquals(1, device.failures.size)
        assertTrue(
            device.failures.single().startsWith("median ") && device.failures.single().endsWith("not under 15 s"),
            device.failures.single(),
        )
        assertEquals(1, result.exitCode)
    }

    @Test
    fun `the clock starts at the first read frame with a face read and stops at the accepting frame`() {
        val read = frames.first { it.observations.isNotEmpty() }
        val template = read.copy(skipped = false)

        fun frame(
            index: Int,
            at: Long,
            reads: Boolean = true,
            skipped: Boolean = false,
        ) = template.copy(
            frameIndex = index,
            timestampMs = at,
            observations = if (reads) template.observations else emptyList(),
            skipped = skipped,
        )
        val scan =
            listOf(
                frame(0, 1_000, reads = false),
                frame(1, 2_000, reads = false, skipped = true),
                frame(2, 3_000),
                frame(3, 4_500),
                frame(4, 9_000),
            )
        assertEquals(6_000L, FreeOrderGate.timeToAcceptMs(scan, 4))
        assertEquals(6_000L, FreeOrderGate.timeToAcceptMs(scan.reversed(), 4))
        assertEquals(0L, FreeOrderGate.timeToAcceptMs(scan, 2))
        // The accepting frame is not recorded, no frame has a face read, or the frames have no sensor time.
        assertNull(FreeOrderGate.timeToAcceptMs(scan, 5))
        assertNull(FreeOrderGate.timeToAcceptMs(scan.take(2), 1))
        assertNull(FreeOrderGate.timeToAcceptMs(scan.map { it.copy(timestampMs = 0) }, 4))

        assertNull(FreeOrderGate.median(emptyList()))
        assertEquals(7.0, FreeOrderGate.median(listOf(7L)))
        assertEquals(5.5, FreeOrderGate.median(listOf(1L, 5L, 6L, 40L)))
        assertEquals(5.0, FreeOrderGate.median(listOf(1L, 5L, 40L)))
    }

    private companion object {
        /** A Lenovo recording of the `R F L U R F` scramble that the free-order reader accepts and the mapper finishes. */
        const val SOURCE = "docs/evidence/quick-scan-2026-12/473-recordings-b790ea56/lenovo/20261201-124303-lenovo-tb128xu"

        /** The cube after `R F L U R F` from solved, as `docs/evidence/quick-scan-2026-12/README.md` writes it. */
        const val R_F_L_U_R_F = "BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR"

        /** The net both devices accepted in the Story 10.40 device check (its scramble was not written down). */
        const val DEVICE_ACCEPTED = "WOWRWBGRBYWBRRROBWWWROGBGYBYGYWYOYBOBYRGOYROOOGRGBWGYG"
        const val LENOVO = "Lenovo TB128XU"
        const val GALAXY = "SM-S721U1"
        const val SLOWER = 3
    }
}
