package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFormat
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.FreeOrderSessionCheck
import dev.cubentia.domain.recognition.continuous.session.SessionDecode
import dev.cubentia.domain.recognition.continuous.session.SessionReader
import dev.cubentia.domain.recognition.continuous.session.readDecodes
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.evaluation.freeface.FreeFaceReplay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs

/**
 * Parity of [FreeFaceScan] with the PC spike it was ported from (`tools/quick-scan-freeface-spike/freeface.py`).
 *
 * `freeface/python-decodes.jsonl` holds what the Python decodes on every recorded session in the repository (the
 * device recordings under `docs/evidence/quick-scan-2026-12`, those of the free-order reader included, and the generated
 * sessions under `Fixtures/continuous`),
 * written by `export_golden.py`. Replaying the same sessions through the Kotlin must give the same decodes on the same
 * frames: kind, faces fixed by two-face frames, number of legal cubes, the net, the color margin and whether the scan
 * accepts. To change the algorithm, change both sides and export the file again.
 */
class FreeFaceParityTest {
    private val repo: File =
        generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "Fixtures/continuous").isDirectory }

    private class Session(
        val id: String,
        val dir: String,
        val rows: List<SessionDecode>,
    )

    private val sessions: List<Session> =
        checkNotNull(javaClass.getResourceAsStream("/freeface/python-decodes.jsonl"))
            .bufferedReader()
            .readLines()
            .filter { it.isNotBlank() }
            .map { line ->
                val json = Json.parseToJsonElement(line).jsonObject
                var previous = ""
                val rows =
                    json.getValue("decodes").jsonArray.map { element ->
                        val row = element.jsonArray
                        val written = row[NET].jsonPrimitive.content
                        val net = if (written == "=") previous else written
                        if (net.isNotEmpty()) previous = net
                        SessionDecode(
                            frameIndex = row[FRAME].jsonPrimitive.int,
                            kind = row[KIND].jsonPrimitive.content,
                            fixedFaces = row[FIXED].jsonPrimitive.int,
                            alternatives = row[ALTERNATIVES].jsonPrimitive.int,
                            accepted = row[ACCEPTED].jsonPrimitive.int == 1,
                            net = net,
                            colorMargin = row[MARGIN].takeUnless { it is JsonNull }?.jsonPrimitive?.double,
                            uniqueByVotes = row[BY_VOTES].jsonPrimitive.int == 1,
                        )
                    }
                Session(json.getValue("session").jsonPrimitive.content, json.getValue("dir").jsonPrimitive.content, rows)
            }

    private val replayed: Map<String, List<SessionDecode>> by lazy {
        sessions.associate { it.id to FreeFaceReplay.replay(File(repo, it.dir)) }
    }

    @Test
    fun `every recorded session decodes as the Python spike decodes it`() {
        val differences = ArrayList<String>()
        for (session in sessions) {
            val actual = replayed.getValue(session.id)
            if (actual.size != session.rows.size) differences += "${session.id}: ${actual.size} decodes, Python has ${session.rows.size}"
            for ((expected, row) in session.rows.zip(actual)) {
                if (!same(expected, row)) differences += "${session.id} frame ${expected.frameIndex}: Kotlin $row, Python $expected"
            }
        }
        assertEquals(emptyList<String>(), differences)
    }

    /**
     * What is wrong with a decode file that covers [covered] (paths relative to [root]) for the sessions under [roots]:
     * every mapper session must be covered, and nothing that is not a recorded session. Story 10.41: a session recorded
     * with the free-order reader may be covered or not; its own `decodes.jsonl` is its check (`FreeOrderSessionCheck`).
     */
    private fun coverageProblems(
        root: File,
        roots: List<String>,
        covered: Set<String>,
    ): List<String> {
        val recorded = roots.flatMap { FreeFaceReplay.sessionsUnder(File(root, it)) }
        val mapper = recorded.filter { ContinuousSessionJson.readManifest(it).reader == SessionReader.CONTINUOUS }

        fun paths(dirs: List<File>) = dirs.map { it.relativeTo(root).invariantSeparatorsPath }.toSet()
        return (paths(mapper) - covered).map { "not covered: $it" } + (covered - paths(recorded)).map { "not a recorded session: $it" }
    }

    @Test
    fun `the file covers every recorded mapper session in the repository`() {
        val roots = listOf("docs/evidence/quick-scan-2026-12", "Fixtures/continuous")
        assertEquals(emptyList<String>(), coverageProblems(repo, roots, sessions.map { it.dir }.toSet()))
        assertTrue(sessions.sumOf { it.rows.size } > MANY_DECODES)
    }

    @Test
    fun `a free-order session among the recordings need not be in the file`(
        @TempDir temp: File,
    ) {
        val source = File(repo, sessions.first { "quick-scan-2026-12" in it.dir }.dir)
        source.copyRecursively(File(temp, "evidence/a-mapper"))
        val free = File(temp, "evidence/b-free").also { source.copyRecursively(it) }
        val manifest = ContinuousSessionJson.readManifest(free).copy(sessionId = "b-free", reader = SessionReader.FREE_ORDER)
        File(free, ContinuousSessionFormat.MANIFEST).writeText(ContinuousSessionJson.encodeManifest(manifest))
        File(free, ContinuousSessionFormat.SNAPSHOTS).delete()
        val roots = listOf("evidence")
        assertEquals(emptyList<String>(), coverageProblems(temp, roots, setOf("evidence/a-mapper")))
        assertEquals(emptyList<String>(), coverageProblems(temp, roots, setOf("evidence/a-mapper", "evidence/b-free")))
        assertEquals(listOf("not covered: evidence/a-mapper"), coverageProblems(temp, roots, setOf("evidence/b-free")))
        assertEquals(
            listOf("not a recorded session: evidence/gone"),
            coverageProblems(temp, roots, setOf("evidence/a-mapper", "evidence/gone")),
        )
    }

    @Test
    fun `accepted scans of the written scramble are that cube and an accepted cube never changes`() {
        var accepted = 0
        for (session in sessions) {
            val nets =
                replayed
                    .getValue(session.id)
                    .filter { it.accepted }
                    .map { it.net }
                    .distinct()
            assertTrue(nets.size <= 1, "${session.id} accepts ${nets.size} different cubes")
            if (nets.isEmpty()) continue
            accepted++
            if (KNOWN_SCRAMBLE_FOLDERS.any { it in session.dir }) assertEquals(R_F_L_U_R_F, nets.single(), session.id)
        }
        assertEquals(ACCEPTED_SESSIONS, accepted)
    }

    @Test
    fun `the recording whose mirror cube was accepted on the device is not accepted, and its two cubes stay two`() {
        // Story 10.41 fix. The device recorded an accepted decode of the mirror on the last frame of this session.
        val dir = File(repo, sessions.single { it.id == MIRROR_SESSION }.dir)
        val recorded = checkNotNull(ContinuousSessionJson.readDecodes(dir)).last()
        assertTrue(recorded.accepted && recorded.net == MIRROR_OF_R && recorded.alternatives == 1)
        val python = sessions.single { it.id == MIRROR_SESSION }.rows
        val kotlin = replayed.getValue(MIRROR_SESSION)
        val asTheDeviceFedIt = FreeOrderSessionCheck.replay(ContinuousSessionJson.readFrames(dir))
        for (rows in listOf(python, kotlin, asTheDeviceFedIt)) {
            assertEquals(emptyList<SessionDecode>(), rows.filter { it.accepted })
            // The same frame now has both cubes: the weakly colored reads no longer vote.
            val last = rows.last()
            assertEquals(recorded.frameIndex, last.frameIndex)
            assertEquals(listOf(2, 0, false), listOf(last.alternatives, last.fixedFaces, last.uniqueByVotes))
        }
    }

    @Test
    fun `a cube that is unique only by votes is accepted on its third decode in a row at the earliest`() {
        var byVotes = 0
        for (session in sessions) {
            var streak = 0
            var net = ""
            for (row in replayed.getValue(session.id)) {
                val unique = row.kind == SessionDecode.LEGAL && row.alternatives == 1
                streak =
                    if (unique && row.net == net) {
                        streak + 1
                    } else if (unique) {
                        1
                    } else {
                        0
                    }
                net = if (unique) row.net else ""
                if (row.uniqueByVotes) {
                    byVotes++
                    assertTrue(unique, "${session.id} frame ${row.frameIndex}")
                    // Rule 2 only: never before the third in a row. A later decode may still be held (a two-color pattern).
                    if (streak < FreeFaceAcceptance.VOTE_STABLE_DECODES) assertFalse(row.accepted, "${session.id} frame ${row.frameIndex}")
                }
            }
        }
        // The recordings do hold such decodes (three near-solved scans of 2026-12-07 end on one).
        assertTrue(byVotes >= 3, "$byVotes")
    }

    private fun same(
        a: SessionDecode,
        b: SessionDecode,
    ): Boolean {
        val marginA = a.colorMargin
        val marginB = b.colorMargin
        val margins = if (marginA == null || marginB == null) marginA == marginB else abs(marginA - marginB) < MARGIN_TOLERANCE
        return margins && a.copy(colorMargin = null) == b.copy(colorMargin = null)
    }

    private companion object {
        const val FRAME = 0
        const val KIND = 1
        const val FIXED = 2
        const val ALTERNATIVES = 3
        const val ACCEPTED = 4
        const val NET = 5
        const val MARGIN = 6
        const val BY_VOTES = 7
        const val MARGIN_TOLERANCE = 1e-5
        const val MANY_DECODES = 1000

        /**
         * Sessions of the 93 in the file that the scan accepts within the recording: 33 of the 44 device recordings of the
         * mapper era, neither of the two generated sessions, and 38 of the 47 recorded with the free-order reader on
         * 2026-12-07 (14 of 19 in the first folder, 24 of 28 in the re-record).
         */
        const val ACCEPTED_SESSIONS = 71

        /** Story 10.41: the Lenovo scan of the cube `R` whose mirror the first free-order reader accepted, and that mirror (`L'`). */
        const val MIRROR_SESSION = "20261207-124558-lenovo-tb128xu"
        const val MIRROR_OF_R = "GWWGWWGWWRRRRRRRRRYGGYGGYGGBYYBYYBYYOOOOOOOOOBBWBBWBBW"

        /** The cube after `R F L U R F` from solved, the scramble written down for the recordings in these folders. */
        const val R_F_L_U_R_F = "BBROWGYOGOWWGRBYRYOWWYGRBBRRRGGYWYYOWGGOORBYWGOOWBYBBR"
        val KNOWN_SCRAMBLE_FOLDERS = listOf("473-recordings", "473-exposure")
    }
}
