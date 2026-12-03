package dev.cubentia.domain.recognition.evaluation.continuous

import dev.cubentia.domain.recognition.continuous.MapperDeviation
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFormat
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.SessionOutcome
import dev.cubentia.domain.recognition.continuous.session.SessionSnapshot
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readLabels
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.continuous.session.readSnapshots
import dev.cubentia.domain.recognition.continuous.session.sessions
import dev.cubentia.domain.recognition.evaluation.continuous.MapperDeviationReplay.Score
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * GitHub #411 and #498: golden parity between `pc_spike/mapper.py` and [dev.cubentia.domain.recognition.continuous.ContinuousFaceletMapper].
 *
 * Each session under `Fixtures/continuous/mapper-parity/` was exported by `pc_spike/export_parity_sessions.py` (part a, three
 * run_spike scenarios) or `tools/mapper-parity/export_deviation_sessions.py` (part b, one scenario per deviation): its
 * `frames.jsonl` holds the cell samples mapper.py itself computed and its `snapshots.jsonl` holds mapper.py's snapshots
 * (Python predictions). Replaying it through a fresh Kotlin mapper with [ContinuousSessionReplay.replay] therefore yields
 * the parity differences directly. The set of (session, frame, field) differences on [COMPARED_FIELDS] must equal, exactly,
 * the list in `expected-differences.json`, and every listed difference must name a catalogued deviation (whose ids the
 * mapper's KDoc names). Not compared: `kind` and `state` (mapper.py has no validated complete state), `trackedQuads`,
 * the counts and `pendingFragmentFaces`.
 *
 * GH #498: every cited deviation has a test-only switch ([MapperDeviation]) that restores mapper.py's behaviour. With every
 * switch on, the replay equals mapper.py on every parity session. A listed difference labelled X must stop occurring with
 * only X switched, or else with X and the deviations it names in `alsoCausedBy` that do not stop it alone, each of them
 * and X being needed. Every other switch that alone stops it must be named in `alsoCausedBy` too. Each verdict is also
 * scored alone: on every evidence session the production mapper must be not worse than the mapper with only X switched.
 *
 * Part (b) sessions target one deviation each, D4 two. Each of [VERDICT_DEVIATIONS] carries a `verdict` (`keep` | `reverted`), a `reason` and `evidence` sessions with
 * their true outcome. A kept deviation must cite at least one listed difference in its evidence sessions (it bites there),
 * and on every evidence session Kotlin must be not worse than mapper.py against the `labels.json` truth: no more wrong
 * committed stickers in the last snapshot, and the true outcome whenever mapper.py reaches it.
 */
class MapperParityReplayTest {
    @TempDir lateinit var temp: File

    private val continuousRoot: File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "Fixtures/continuous") }
            .first { it.isDirectory }

    private val parityRoot = File(continuousRoot, PARITY_DIR)

    /** One expected or observed difference; [frame] is -1 for the session-level `outcome` and `snapshotCount`. */
    data class Key(
        val session: String,
        val frame: Int,
        val field: String,
    ) {
        override fun toString(): String = "$session frame $frame $field"
    }

    /** One evidence session of a verdict and the outcome its scenario truly has (FAILED for a real layer twist). */
    data class Evidence(
        val session: String,
        val trueOutcome: SessionOutcome,
    )

    /** A part (b) verdict: [verdict] is `keep` or `reverted`. */
    data class Verdict(
        val verdict: String,
        val reason: String,
        val evidence: List<Evidence>,
    )

    data class Expected(
        val comparedFields: Set<String>,
        val deviations: Map<String, Boolean>,
        val differences: Map<Key, String>,
        val problems: List<String>,
        val verdicts: Map<String, Verdict> = emptyMap(),
        /** The `alsoCausedBy` deviations of the differences that more than their labelled deviation is a cause of. */
        val overlaps: Map<Key, Set<String>> = emptyMap(),
    )

    private fun readExpected(file: File): Expected {
        val root = Json.parseToJsonElement(file.readText()).jsonObject
        val problems = mutableListOf<String>()
        val compared =
            root
                .getValue("comparedFields")
                .jsonArray
                .map { it.jsonPrimitive.content }
                .toSet()
        val deviations = LinkedHashMap<String, Boolean>()
        val verdicts = LinkedHashMap<String, Verdict>()
        root.getValue("deviations").jsonArray.forEach { element ->
            val d = element.jsonObject
            val id = d.getValue("id").jsonPrimitive.content
            if (id in deviations) problems += "deviation $id is catalogued twice"
            if (d["summary"]?.jsonPrimitive?.content.isNullOrBlank()) problems += "deviation $id has no summary"
            deviations[id] = d.getValue("deliberate").jsonPrimitive.boolean
            readVerdict(id, d, problems)?.let { verdicts[id] = it }
        }
        (VERDICT_DEVIATIONS - verdicts.keys).forEach { problems += "deviation $it has no complete verdict" }
        val differences = LinkedHashMap<Key, String>()
        val overlaps = LinkedHashMap<Key, Set<String>>()
        root.getValue("differences").jsonArray.forEach { element ->
            val d: JsonObject = element.jsonObject
            val session = d.getValue("session").jsonPrimitive.content
            val field = d.getValue("field").jsonPrimitive.content
            val deviation = d.getValue("deviation").jsonPrimitive.content
            if (deviation !in deviations) problems += "$session $field cites unknown deviation $deviation"
            if (d["reason"]?.jsonPrimitive?.content.isNullOrBlank()) problems += "$session $field has no reason"
            if (field !in compared) problems += "$session $field is not a compared field"
            val overlap = d["alsoCausedBy"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            overlap.filter { it !in SWITCHES || it == deviation }.forEach { problems += "$session $field has a bad alsoCausedBy $it" }
            d.getValue("frames").jsonArray.forEach { range ->
                val bounds = range.jsonArray.map { it.jsonPrimitive.int }
                if (bounds.size != 2) {
                    problems += "$session $field has a range that is not [from, to]: $bounds"
                    return@forEach
                }
                val (from, to) = bounds
                if (from > to) problems += "$session $field has an empty range [$from, $to]"
                for (frame in from..to) {
                    val key = Key(session, frame, field)
                    if (differences.put(key, deviation) != null) problems += "$key is listed twice"
                    if (overlap.isNotEmpty()) overlaps[key] = overlap.filter { it in SWITCHES }.toSet()
                }
            }
        }
        return Expected(compared, deviations, differences, problems, verdicts, overlaps)
    }

    /** The verdict of [d]; null when it has none, or (with a problem) when `verdict`, `reason` or `evidence` is invalid. */
    private fun readVerdict(
        id: String,
        d: JsonObject,
        problems: MutableList<String>,
    ): Verdict? {
        val verdict = d["verdict"]?.jsonPrimitive?.content
        val reason = d["reason"]?.jsonPrimitive?.content
        val evidence = d["evidence"]?.jsonArray
        if (verdict == null && reason == null && evidence == null) return null
        val issues = mutableListOf<String>()
        if (verdict !in VERDICTS) issues += "verdict $verdict is not one of $VERDICTS"
        if (reason.isNullOrBlank()) issues += "no reason"
        if (evidence.isNullOrEmpty()) issues += "no evidence"
        val sessions =
            evidence.orEmpty().mapNotNull { element ->
                val e = element.jsonObject
                val session = e["session"]?.jsonPrimitive?.content
                val trueOutcome = TRUE_OUTCOMES.firstOrNull { it.name == e["trueOutcome"]?.jsonPrimitive?.content }
                if (session.isNullOrBlank() || trueOutcome == null) {
                    issues += "evidence $e needs a session and a trueOutcome in $TRUE_OUTCOMES"
                    null
                } else {
                    Evidence(session, trueOutcome)
                }
            }
        if (issues.isNotEmpty() || verdict == null || reason == null) {
            problems += "deviation $id verdict: " + issues.joinToString("; ")
            return null
        }
        return Verdict(verdict, reason, sessions)
    }

    /** The score of [net] and [outcome] against the truth labels of [dir]. */
    private fun score(
        dir: File,
        net: String,
        outcome: SessionOutcome,
    ): Score {
        val labels = requireNotNull(ContinuousSessionJson.readLabels(dir)) { "${dir.name} has no labels.json" }
        return Score(MapperDeviationReplay.wrongStickers(SessionSnapshot.netString(labels.stickers.map { it.color }), net), outcome)
    }

    /** The last-snapshot score of a replay [report] of [dir]. */
    private fun score(
        dir: File,
        report: ContinuousSessionReplay.Report,
    ): Score = score(dir, report.replayed.last().net, report.outcome)

    /** Kotlin's and mapper.py's last-snapshot scores on the session [dir]. */
    private fun scores(dir: File): Pair<Score, Score> {
        val report = ContinuousSessionReplay.replay(dir)
        val python = score(dir, ContinuousSessionJson.readSnapshots(dir).last().net, report.manifest.outcome)
        return score(dir, report) to python
    }

    /**
     * The part (b) decision rule: Kotlin is not worse than [reference] when it commits no more wrong stickers and reaches
     * [trueOutcome] whenever [reference] does. Null when not worse, else the failure message.
     */
    private fun notWorse(
        id: String,
        session: String,
        trueOutcome: SessionOutcome,
        kotlin: Score,
        other: Score,
        reference: String = "mapper.py",
    ): String? {
        if (MapperDeviationReplay.isNotWorse(trueOutcome, kotlin, other)) return null
        return "$id is worse than $reference on $session (true outcome $trueOutcome): Kotlin wrong ${kotlin.wrong} / " +
            "${kotlin.outcome}, $reference wrong ${other.wrong} / ${other.outcome}"
    }

    private val occurringCache = HashMap<Set<MapperDeviation>, Set<Key>>()

    /** The compared differences from mapper.py of every parity session when the deviations [off] are switched. */
    private fun occurring(off: Set<MapperDeviation>): Set<Key> = occurringCache.getOrPut(off) { observed(parityRoot, off).keys }

    /** Every listed difference whose label or `alsoCausedBy` the switches do not bear out; empty when all do. */
    private fun labelProblems(expected: Expected): List<String> =
        expected.differences.flatMap { (key, label) ->
            val own = MapperDeviation.entries.firstOrNull { it.name == label }
            val named =
                expected.overlaps[key]
                    .orEmpty()
                    .map(MapperDeviation::valueOf)
                    .toSet()
            if (own == null) listOf("$key cites $label, which has no switch") else causeProblems(key, own, named)
        }

    /** What the switches contradict about [key] being caused by its label [own] and the [named] deviations. */
    private fun causeProblems(
        key: Key,
        own: MapperDeviation,
        named: Set<MapperDeviation>,
    ): List<String> {
        val alone = MapperDeviation.entries.filter { key !in occurring(setOf(it)) }.toSet()
        val unnamed =
            (alone - named - own).map { "$key stops with $it switched alone, which is neither its label nor in alsoCausedBy" }
        // The named deviations that only stop the difference together with the label.
        val joint = named - alone
        if (own in alone) {
            return unnamed + joint.map { "$key lists $it in alsoCausedBy but it does not stop it and $own needs no help" }
        }
        if (joint.isEmpty()) return unnamed + "$key is labelled $own but still occurs with only $own switched"
        val all = joint + own
        return unnamed +
            listOfNotNull(
                "$key still occurs with $all switched".takeIf { key in occurring(all) },
                "$key is labelled $own but stops without it".takeIf { key !in occurring(all - own) },
            ) +
            joint.filter { key !in occurring(all - it) }.map { "$key lists $it in alsoCausedBy but stops without it" }
    }

    @Test
    fun `with every deviation switched the replay equals mapper py on every parity session`() {
        assertEquals(emptySet<Key>(), occurring(MapperDeviation.entries.toSet()))
    }

    @Test
    fun `switching one deviation stops exactly the differences labelled with it or lists their overlapping causes`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        assertEquals(emptyList<String>(), expected.problems)
        assertTrue(expected.deviations.keys.containsAll(SWITCHES), "uncatalogued switches: ${SWITCHES - expected.deviations.keys}")
        val problems = labelProblems(expected)
        assertTrue(problems.isEmpty(), "Mislabelled differences (${problems.size}):\n" + problems.sorted().joinToString("\n"))
    }

    @Test
    fun `a wrong label and a wrong overlapping cause are reported by name`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))

        fun problems(
            key: Key,
            label: String,
            vararg also: String,
        ): List<String> =
            labelProblems(
                expected.copy(
                    differences = mapOf(key to label),
                    overlaps = if (also.isEmpty()) emptyMap() else mapOf(key to linkedSetOf(*also)),
                ),
            )
        val outcome = Key("pyspike-d3-regrip-cast-drift-v1", -1, "outcome")
        assertEquals("D3", expected.differences[outcome])
        assertEquals(
            listOf(
                "$outcome stops with D3 switched alone, which is neither its label nor in alsoCausedBy",
                "$outcome is labelled D4 but still occurs with only D4 switched",
            ),
            problems(outcome, "D4"),
        )
        assertEquals(
            listOf("$outcome lists I434 in alsoCausedBy but it does not stop it and D3 needs no help"),
            problems(outcome, "D3", "I434"),
        )
        val shared = Key("pyspike-d3-regrip-cast-drift-v1", 95, "net")
        assertEquals(setOf("D4"), expected.overlaps[shared])
        assertEquals(
            listOf("$shared stops with D4 switched alone, which is neither its label nor in alsoCausedBy"),
            problems(shared, "D3"),
        )
        val joint = Key("pyspike-d2-strong-cast-v1", 116, "net")
        assertEquals(setOf("I405", "I432"), expected.overlaps[joint])
        assertEquals(
            listOf("$joint lists E8 in alsoCausedBy but stops without it"),
            problems(joint, "D2", "I405", "I432", "E8"),
        )
        // An irrelevant label on a joint entry whose real causes are all named.
        assertEquals(
            listOf("$joint is labelled E8 but stops without it"),
            problems(joint, "E8", "D2", "I405", "I432"),
        )
    }

    @Test
    fun `every verdict deviation is not worse than the mapper with only it switched against the truth labels`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        val failures =
            expected.verdicts
                .filterValues { it.verdict == KEEP }
                .flatMap { (id, v) ->
                    v.evidence.mapNotNull { e ->
                        val dir = File(parityRoot, e.session)
                        val current = score(dir, ContinuousSessionReplay.replay(dir))
                        val switched = score(dir, MapperDeviationReplay.replay(dir, setOf(MapperDeviation.valueOf(id))))
                        notWorse(id, e.session, e.trueOutcome, current, switched, reference = "Kotlin with only $id switched")
                    }
                }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `only D2 changes nothing when switched alone on its evidence sessions`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        val undecided =
            expected.verdicts
                .filter { (id, v) ->
                    v.evidence.all { e ->
                        val dir = File(parityRoot, e.session)
                        val switched = MapperDeviationReplay.replay(dir, setOf(MapperDeviation.valueOf(id)))
                        ContinuousSessionReplay.diff(ContinuousSessionReplay.replay(dir).replayed, switched.replayed).isEmpty()
                    }
                }.keys
        // D2 stopped deciding its own session when GH #405 moved the balanced solve (I405); see its catalogue note.
        assertEquals(setOf("D2"), undecided)
    }

    @Test
    fun `the decisive D4 session completes only with the compensated centre guard`() {
        val dir = File(parityRoot, DECISIVE_D4_SESSION)
        assertEquals(Score(0, SessionOutcome.COMPLETE), score(dir, ContinuousSessionReplay.replay(dir)))
        assertEquals(Score(0, SessionOutcome.PARTIAL), score(dir, MapperDeviationReplay.replay(dir, setOf(MapperDeviation.D4))))
    }

    /** The compared-field differences of every parity session under [root], with their recorded and replayed values. */
    private fun observed(
        root: File,
        off: Set<MapperDeviation> = emptySet(),
    ): Map<Key, ContinuousSessionReplay.FrameDiff> =
        ContinuousSessionFormat
            .sessions(root)
            .flatMap { dir ->
                MapperDeviationReplay
                    .replay(dir, off)
                    .diffs
                    .filter { it.field in COMPARED_FIELDS }
                    .map { Key(dir.name, it.frameIndex, it.field) to it }
            }.toMap()

    /** Every way [observed] differs from [expected]: unlisted entries (new drift) and stale ones (no longer occurring). */
    private fun mismatches(
        observed: Map<Key, ContinuousSessionReplay.FrameDiff>,
        expected: Expected,
    ): List<String> {
        val unlisted =
            (observed.keys - expected.differences.keys).map { key ->
                val d = observed.getValue(key)
                "unlisted: $key recorded (mapper.py)=${d.recorded} replayed (Kotlin)=${d.replayed}"
            }
        val stale =
            (expected.differences.keys - observed.keys).map { "stale: $it (${expected.differences.getValue(it)}) no longer occurs" }
        return unlisted + stale
    }

    @Test
    fun `the parity sessions differ from mapper py exactly as the expected-difference list says`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        assertEquals(emptyList<String>(), expected.problems)
        assertEquals(COMPARED_FIELDS, expected.comparedFields)
        val problems = mismatches(observed(parityRoot), expected)
        assertTrue(problems.isEmpty(), "Mapper parity drift (${problems.size}):\n" + problems.sorted().joinToString("\n"))
    }

    @Test
    fun `the catalogue names every known deviation and every listed difference cites one`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        assertTrue(expected.deviations.keys.containsAll(REQUIRED_DEVIATIONS), "missing: ${REQUIRED_DEVIATIONS - expected.deviations.keys}")
        assertTrue(expected.differences.values.all { it in expected.deviations }, expected.problems.joinToString())
        // Every catalogued id is named in the mapper's KDoc.
        val mapperSource =
            generateSequence(File("").absoluteFile) { it.parentFile }
                .map { File(it, MAPPER_SOURCE) }
                .first { it.isFile }
                .readText()
        val unnamed = expected.deviations.keys.filter { "**$it**" !in mapperSource }
        assertEquals(emptyList<String>(), unnamed, "catalogue ids missing from the ContinuousFaceletMapper KDoc")
    }

    @Test
    fun `the parity sessions are ten decodable synthetic sessions`() {
        val sessions = ContinuousSessionFormat.sessions(parityRoot)
        assertEquals(SESSION_COUNT, sessions.size, sessions.map { it.name }.toString())
        sessions.forEach { dir ->
            assertTrue(dir.name.matches(Regex("pyspike-[a-z0-9]+-[a-z0-9-]+-v1")), dir.name)
            val manifest = ContinuousSessionJson.readManifest(dir)
            assertTrue(manifest.synthetic, dir.name)
            assertEquals("synthetic (pc_spike synth_video.py)", manifest.device.model)
            val frames = ContinuousSessionJson.readFrames(dir)
            assertEquals(manifest.frameCount, frames.size)
            assertEquals(frames.indices.toList(), frames.map { it.frameIndex })
            assertTrue(frames.none { it.skipped })
            assertTrue(frames.flatMap { it.observations }.all { it.toDomain().cellRgbs.size == 9 })
            assertEquals(frames.indices.toList(), ContinuousSessionJson.readSnapshots(dir).map { it.frameIndex })
            assertTrue(ContinuousSessionJson.readLabels(dir) != null, dir.name)
            val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            assertTrue(bytes <= SESSION_MAX_BYTES, "${dir.name}: $bytes B")
            if (manifest.outcome == SessionOutcome.COMPLETE) {
                val report = ContinuousSessionReplay.replay(dir)
                assertTrue(report.labelMismatches.isEmpty(), report.labelMismatches.toString())
                assertEquals(0, report.uncommittedLabelled, dir.name)
            }
        }
    }

    @Test
    fun `every named deviation has a verdict with a reason and evidence sessions that exist`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        assertEquals(emptyList<String>(), expected.problems)
        val sessions = ContinuousSessionFormat.sessions(parityRoot).map { it.name }.toSet()
        VERDICT_DEVIATIONS.forEach { id ->
            val verdict = expected.verdicts[id]
            assertTrue(verdict != null, "$id has no verdict")
            verdict!!.evidence.forEach { assertTrue(it.session in sessions, "$id evidence ${it.session} is not a parity session") }
        }
    }

    @Test
    fun `every kept deviation bites in its evidence sessions`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        val kept = expected.verdicts.filterValues { it.verdict == KEEP }
        assertTrue(kept.isNotEmpty())
        val unbitten =
            kept.filter { (id, v) ->
                val evidence = v.evidence.map { it.session }.toSet()
                expected.differences.none { (key, cause) -> cause == id && key.session in evidence }
            }
        assertEquals(emptyMap<String, Verdict>(), unbitten, "kept deviations no listed difference cites in their evidence sessions")
    }

    @Test
    fun `every kept deviation is not worse than mapper py against the truth labels`() {
        val expected = readExpected(File(parityRoot, EXPECTED_FILE))
        val failures =
            expected.verdicts
                .filterValues { it.verdict == KEEP }
                .flatMap { (id, v) ->
                    v.evidence.mapNotNull { e ->
                        val (kotlin, python) = scores(File(parityRoot, e.session))
                        notWorse(id, e.session, e.trueOutcome, kotlin, python)
                    }
                }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `a worse kept deviation and an incomplete verdict are reported`() {
        val worse =
            notWorse("D9", "s", SessionOutcome.COMPLETE, Score(2, SessionOutcome.PARTIAL), Score(1, SessionOutcome.COMPLETE))
        assertEquals(
            "D9 is worse than mapper.py on s (true outcome COMPLETE): Kotlin wrong 2 / PARTIAL, mapper.py wrong 1 / COMPLETE",
            worse,
        )
        assertTrue(
            notWorse("D9", "s", SessionOutcome.FAILED, Score(0, SessionOutcome.PARTIAL), Score(0, SessionOutcome.FAILED)) != null,
        )
        assertNull(notWorse("D9", "s", SessionOutcome.FAILED, Score(0, SessionOutcome.FAILED), Score(3, SessionOutcome.PARTIAL)))
        assertNull(notWorse("D9", "s", SessionOutcome.COMPLETE, Score(1, SessionOutcome.PARTIAL), Score(1, SessionOutcome.PARTIAL)))
        val file = File(temp, EXPECTED_FILE)
        file.writeText(
            """
            {"comparedFields": ["net"], "deviations": [
              {"id": "D1", "summary": "s", "deliberate": true, "verdict": "keep", "reason": "r"},
              {"id": "D2", "summary": "s", "deliberate": true, "verdict": "maybe", "reason": "r",
               "evidence": [{"session": "x", "trueOutcome": "COMPLETE"}]}],
             "differences": []}
            """.trimIndent(),
        )
        val problems = readExpected(file).problems
        assertTrue(problems.any { "D1 verdict: no evidence" in it }, problems.toString())
        assertTrue(problems.any { "D2 verdict: verdict maybe" in it }, problems.toString())
        assertTrue(problems.any { "deviation I402 has no complete verdict" in it }, problems.toString())
    }

    @Test
    fun `the nested parity folder is not a session of the golden replay`() {
        val names = ContinuousSessionReplay.sessionsUnder(continuousRoot).map { it.name }
        assertFalse(PARITY_DIR in names, names.toString())
        assertTrue(names.none { it.startsWith("pyspike-") }, names.toString())
    }

    @Test
    fun `a changed python snapshot fails naming its frame`() {
        val copy = File(temp, PARITY_DIR).also { parityRoot.copyRecursively(it) }
        val expected = readExpected(File(copy, EXPECTED_FILE))
        val dir = ContinuousSessionFormat.sessions(copy).first()
        val snapshots = File(dir, ContinuousSessionFormat.SNAPSHOTS)
        val lines = snapshots.readLines().toMutableList()
        // A frame with no listed compared-field difference, so the edit adds one diff rather than removing one.
        val index =
            lines.indices.first { i ->
                val frame = ContinuousSessionJson.decodeSnapshot(lines[i]).frameIndex
                i > 10 && COMPARED_FIELDS.none { Key(dir.name, frame, it) in expected.differences }
            }
        val recorded = ContinuousSessionJson.decodeSnapshot(lines[index])
        lines[index] = ContinuousSessionJson.encodeSnapshot(recorded.copy(globalAnchored = !recorded.globalAnchored))
        snapshots.writeText(lines.joinToString("\n"))
        val problems = mismatches(observed(copy), expected)
        assertEquals(1, problems.size, problems.toString())
        assertTrue("${dir.name} frame ${recorded.frameIndex} globalAnchored" in problems.single(), problems.single())
        assertTrue("recorded (mapper.py)=${!recorded.globalAnchored}" in problems.single(), problems.single())
    }

    @Test
    fun `a stale entry and an unknown deviation id are reported`() {
        val file = File(temp, EXPECTED_FILE)
        file.writeText(
            """
            {"comparedFields": ["net"], "deviations": [{"id": "D1", "summary": "s", "deliberate": true}],
             "differences": [{"session": "s", "field": "net", "frames": [[3, 4]], "deviation": "X9", "reason": "r"}]}
            """.trimIndent(),
        )
        val expected = readExpected(file)
        assertTrue(expected.problems.any { "unknown deviation X9" in it }, expected.problems.toString())
        val problems = mismatches(emptyMap(), expected)
        assertEquals(listOf("stale: s frame 3 net (X9) no longer occurs", "stale: s frame 4 net (X9) no longer occurs"), problems)
    }

    companion object {
        const val PARITY_DIR = "mapper-parity"
        const val EXPECTED_FILE = "expected-differences.json"
        val COMPARED_FIELDS = setOf("net", "globalAnchored", "twistFrame", "conflictedSlots", "cue", "outcome", "snapshotCount")
        val REQUIRED_DEVIATIONS = setOf("D1", "D2", "D3", "D4", "I401", "I402", "I432")

        /** The deviations part (b) decides (keep or revert) with truth-scored evidence. */
        val VERDICT_DEVIATIONS = REQUIRED_DEVIATIONS
        val SWITCHES = MapperDeviation.entries.map { it.name }.toSet()
        const val DECISIVE_D4_SESSION = "pyspike-d4-regrip-red-blue-cast-v1"
        const val KEEP = "keep"
        val VERDICTS = setOf(KEEP, "reverted")
        val TRUE_OUTCOMES = listOf(SessionOutcome.COMPLETE, SessionOutcome.FAILED)

        /** Three part (a) run_spike sessions plus seven part (b) sessions: one each for D1-D3, I401 and I402, two for D4. */
        const val SESSION_COUNT = 10
        const val SESSION_MAX_BYTES = 15_000_000L
        const val MAPPER_SOURCE =
            "core/domain/src/main/kotlin/dev/cubentia/domain/recognition/continuous/ContinuousFaceletMapper.kt"
    }
}
