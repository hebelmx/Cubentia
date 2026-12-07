package dev.cubentia.domain.recognition.evaluation.freeface

import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationError
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFrame
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.FreeOrderSessionCheck
import dev.cubentia.domain.recognition.continuous.session.SessionOutcome
import dev.cubentia.domain.recognition.continuous.session.SessionReader
import dev.cubentia.domain.recognition.continuous.session.SessionSnapshot
import dev.cubentia.domain.recognition.continuous.session.readDecodes
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.evaluation.continuous.ContinuousSessionReplay
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Story 10.41: scores sessions recorded with the free-order reader against the cube each scan really showed, and
 * gives the pass line per device. The truth of a scan is its written scramble, never what a reader decoded.
 *
 * ## The truth file
 *
 * A JSON object with one member, `sessions`: per session id (the manifest's `sessionId`) an object with
 *
 * - `scramble` (required): the moves applied to the solved cube held white on top and green in front, in standard
 *   notation: the face turns `U D L R F B`, each plain, with `'` or with `2`, separated by spaces. An empty text is
 *   the solved cube. Wide moves, slice moves and cube rotations are refused: they move the centres, and the reader's
 *   net is in the fixed centre frame (white U, red R, green F, yellow D, orange L, blue B).
 * - `turn` (only for a scan with a layer turned while it was scanned): the one face turn made during the scan, in
 *   the same notation. The truth is then two cubes, the state after the scramble and that state with the turn applied.
 * - `tags` (optional): any of `near-solved`, `new-lighting`, `new-brand`, `layer-turned`. A scan has `turn` exactly
 *   when it is tagged `layer-turned`.
 * - `note` (optional): free text of the operator; not read.
 *
 * ```json
 * {
 *   "sessions": {
 *     "20261207-114726-lenovo-tb128xu": { "scramble": "R F L U R F", "tags": ["new-lighting"] },
 *     "20261207-120001-sm-s721u1": { "scramble": "R U", "turn": "F'", "tags": ["near-solved", "layer-turned"] }
 *   }
 * }
 * ```
 *
 * An entry that does not follow this (a scramble that does not parse, an unknown tag, a turn without its tag) fails
 * the run; its session is listed as unscorable.
 *
 * ## What is scored
 *
 * - Accepted: the first accepted line of the session's `decodes.jsonl`, as the device recorded it. Right when its net
 *   is the truth (either cube of a layer-turned scan), wrong otherwise. A scan without an accepted decode is not
 *   finished and never wrong.
 * - Time to accept: sensor time (`timestampMs` in `frames.jsonl`) from the first frame the pipeline read that holds
 *   at least one face read to the frame of the accepting decode, so the time before the cube is in view does not count.
 * - The mapper on the same frames: [ContinuousSessionReplay.replay], an offline replay of the recorded face reads,
 *   not the mapper running live with its own cues. Finished is the outcome `COMPLETE`, right or wrong against the
 *   same truth; a session with frames missing is marked inexact.
 * - The current reader on the same frames (Story 10.41 fix): the session's `frames.jsonl` replayed on the PC through
 *   the reader as it is in this build, fed as the device fed it ([FreeOrderSessionCheck.replay]). Accepted right or
 *   wrong against the same truth, or not accepted within the recording: a recording ends when the device's reader
 *   accepted, so a reader that needs more decodes than the device's did shows as not accepted, which says nothing
 *   about what it does when scanning goes on. These are replay numbers, never device results, and the pass line does
 *   not use them.
 * - The replay check of the session ([FreeOrderSessionCheck]): the recorded decodes against that replay. A session
 *   recorded by an earlier revision of the reader is expected to differ, and its cell says so.
 *
 * A session recorded by the mapper, marked `defective`, without `decodes.jsonl` or without a usable truth entry is
 * unscorable: listed with its reason and left out of every count.
 *
 * ## The pass line, per device
 *
 * No wrong accepted scan (layer-turned scans included), more scans accepted than the mapper finishes, and a median
 * time to accept under [MEDIAN_LIMIT_SECONDS] s. The last two are counted on the scans without a turned layer: a
 * layer-turned scan has no single right cube, and refusing it is a right answer. Those scans have a row of their own.
 */
object FreeOrderGate {
    /** The median time to accept must be under this many seconds. */
    const val MEDIAN_LIMIT_SECONDS = 15.0

    private const val MS_PER_SECOND = 1000.0

    /** The tags a truth entry may carry. */
    enum class Tag(
        val text: String,
    ) {
        NEAR_SOLVED("near-solved"),
        NEW_LIGHTING("new-lighting"),
        NEW_BRAND("new-brand"),
        LAYER_TURNED("layer-turned"),
    }

    /** The truth file as written. */
    @Serializable
    data class TruthFile(
        val sessions: Map<String, TruthEntry>,
    )

    /** One session's entry of the truth file as written. */
    @Serializable
    data class TruthEntry(
        val scramble: String,
        val turn: String? = null,
        val tags: List<String> = emptyList(),
        val note: String? = null,
    )

    /** A usable truth entry: [nets] holds the cube after the scramble and, for a layer-turned scan, after the turn too. */
    data class Truth(
        val scramble: String,
        val turn: String?,
        val tags: List<Tag>,
        val nets: List<String>,
    ) {
        val layerTurned: Boolean get() = turn != null
    }

    /**
     * The truth file read: [entries] by session id, [errors] the entries that cannot be used (session id to reason),
     * [fileError] when the file as a whole cannot be read. Any error fails the run.
     */
    data class TruthSet(
        val entries: Map<String, Truth> = emptyMap(),
        val errors: Map<String, String> = emptyMap(),
        val fileError: String? = null,
    ) {
        val valid: Boolean get() = errors.isEmpty() && fileError == null
    }

    /** What the mapper did with the session's frames, offline. [right] is null when it did not finish. */
    data class MapperRun(
        val outcome: SessionOutcome,
        val right: Boolean?,
        val missingFrames: Int,
    ) {
        val finished: Boolean get() = outcome == SessionOutcome.COMPLETE
        val exact: Boolean get() = missingFrames == 0
    }

    /**
     * What the current reader does with the session's frames, replayed on the PC. [right] is null when it accepted
     * nothing within the recording; [exact] is false when the recording lacks frames or times the device's reader had.
     */
    data class ReplayRun(
        val acceptedNet: String?,
        val right: Boolean?,
        val timeToAcceptMs: Long?,
        val exact: Boolean,
    ) {
        val accepted: Boolean get() = acceptedNet != null
        val wrongAccepted: Boolean get() = right == false
    }

    /**
     * One scored scan. [right] is null when the reader accepted nothing; [timeToAcceptMs] when it cannot be told.
     * [acceptedNet], [timeToAcceptMs] and [right] are the device's; [replay] is the current reader on the PC, and
     * [recordedRevision] the reader revision the device ran.
     */
    data class Scan(
        val sessionId: String,
        val device: String,
        val cube: String,
        val lighting: String,
        val truth: Truth,
        val acceptedNet: String?,
        val timeToAcceptMs: Long?,
        val mapper: MapperRun,
        val check: FreeOrderSessionCheck.Result,
        val replay: ReplayRun,
        val recordedRevision: Int,
    ) {
        val accepted: Boolean get() = acceptedNet != null
        val right: Boolean? get() = acceptedNet?.let { it in truth.nets }
        val wrongAccepted: Boolean get() = right == false
    }

    /** A session left out of every count, with the [reason]. */
    data class Unscorable(
        val sessionId: String,
        val device: String,
        val reason: String,
    )

    /** The counts of one table row: the [scans] of one device, with or without a turned layer. */
    data class Row(
        val device: String,
        val layerTurned: Boolean,
        val scans: List<Scan>,
    ) {
        val accepted: Int get() = scans.count { it.accepted }
        val wrongAccepted: Int get() = scans.count { it.wrongAccepted }
        val mapperFinished: Int get() = scans.count { it.mapper.finished }
        val mapperWrong: Int get() = scans.count { it.mapper.right == false }
        val mapperInexact: Int get() = scans.count { !it.mapper.exact }
        val replayRight: Int get() = scans.count { it.replay.right == true }
        val replayWrong: Int get() = scans.count { it.replay.wrongAccepted }
        val replayNotAccepted: Int get() = scans.count { !it.replay.accepted }
        val replayInexact: Int get() = scans.count { !it.replay.exact }

        /** The known times to accept of the replay, ascending. */
        val replayTimesMs: List<Long> get() = scans.mapNotNull { it.replay.timeToAcceptMs }.sorted()

        /** The known times to accept, ascending. */
        val timesMs: List<Long> get() = scans.mapNotNull { it.timeToAcceptMs }.sorted()
        val medianMs: Double? get() = median(timesMs)
    }

    /** One device: its scans without a turned layer ([plain]), those with one ([turned]) and the pass line. */
    data class Device(
        val name: String,
        val plain: Row,
        val turned: Row,
    ) {
        val wrongAccepted: Int get() = plain.wrongAccepted + turned.wrongAccepted

        /** Why the device fails; empty when it passes. */
        val failures: List<String>
            get() =
                buildList {
                    if (wrongAccepted > 0) add("$wrongAccepted wrong accepted")
                    if (plain.accepted <= plain.mapperFinished) {
                        add("accepted ${plain.accepted}, not more than the mapper's ${plain.mapperFinished}")
                    }
                    val median = plain.medianMs
                    when {
                        median == null -> add("no time to accept")
                        median >= MEDIAN_LIMIT_SECONDS * MS_PER_SECOND -> add("median ${seconds(median)}, not under 15 s")
                    }
                }
        val passed: Boolean get() = failures.isEmpty()
    }

    /** The whole result. [orphans] are truth entries no session was found for. */
    data class Result(
        val sessions: Int,
        val scans: List<Scan>,
        val unscorable: List<Unscorable>,
        val truth: TruthSet,
        val orphans: List<String>,
    ) {
        val devices: List<Device>
            get() =
                scans.groupBy { it.device }.toSortedMap().map { (device, all) ->
                    val (turned, plain) = all.partition { it.truth.layerTurned }
                    Device(device, Row(device, false, plain), Row(device, true, turned))
                }

        /** Passed: the truth file is usable, at least one scan is scored and every device passes. */
        val passed: Boolean get() = truth.valid && scans.isNotEmpty() && devices.all { it.passed }
        val exitCode: Int get() = if (passed) 0 else 1
    }

    /** The face turns of [text], or the reason it is not a list of them. */
    private fun faceTurns(text: String): Pair<List<FaceTurn>?, String?> =
        when (val parsed = Notation.parse(text)) {
            is NotationResult.Invalid -> {
                val token = (parsed.error as NotationError.BadToken).token
                null to "\"$token\" is not a move"
            }

            is NotationResult.Parsed -> {
                val other = parsed.moves.firstOrNull { it !is FaceTurn }
                if (other != null) {
                    null to "\"${Notation.format(other)}\" is not a face turn (only U D L R F B, with ' or 2)"
                } else {
                    parsed.moves.filterIsInstance<FaceTurn>() to null
                }
            }
        }

    /** The URFDLB net (as in `decodes.jsonl`) of the solved cube, white on U and green on F, after [moves]. */
    fun netOf(moves: List<Move>): String =
        SessionSnapshot.netString(
            CubeState.SOLVED
                .apply(moves)
                .toFacelets()
                .colors,
        )

    /** The net after the face turns of [scramble], or null when it is not a list of face turns. */
    fun netOf(scramble: String): String? = faceTurns(scramble).first?.let { netOf(it) }

    private fun truthOf(entry: TruthEntry): Pair<Truth?, String?> {
        val (moves, scrambleError) = faceTurns(entry.scramble)
        if (moves == null) return null to "scramble \"${entry.scramble}\" does not parse: $scrambleError"
        val known = Tag.entries.joinToString(", ") { it.text }
        val tags =
            entry.tags.map { text ->
                Tag.entries.firstOrNull { it.text == text } ?: return null to "unknown tag \"$text\" (known: $known)"
            }
        val turn =
            entry.turn?.let { text ->
                val (turnMoves, turnError) = faceTurns(text)
                when {
                    turnMoves == null -> return null to "turn \"$text\" does not parse: $turnError"
                    turnMoves.size != 1 -> return null to "turn \"$text\" must be one face turn"
                    else -> turnMoves.single()
                }
            }
        if ((turn != null) != (Tag.LAYER_TURNED in tags)) {
            return null to "a layer-turned scan needs both the turn and the tag \"${Tag.LAYER_TURNED.text}\""
        }
        val nets = listOfNotNull(netOf(moves), turn?.let { netOf(moves + it) })
        return Truth(Notation.format(moves), turn?.let { Notation.format(it) }, tags.distinct(), nets) to null
    }

    /** Reads the truth file's [text]; nothing is thrown, every problem is in the result. */
    fun parseTruth(text: String): TruthSet {
        val file =
            try {
                Json.decodeFromString(TruthFile.serializer(), text)
            } catch (e: IllegalArgumentException) {
                return TruthSet(fileError = "the truth file is not readable: ${e.message?.lineSequence()?.firstOrNull()}")
            }
        val entries = LinkedHashMap<String, Truth>()
        val errors = LinkedHashMap<String, String>()
        for ((session, entry) in file.sessions) {
            val (truth, error) = truthOf(entry)
            if (truth != null) entries[session] = truth else errors[session] = error.orEmpty()
        }
        return TruthSet(entries, errors)
    }

    /**
     * The sensor time from the first frame the pipeline read with at least one face read to frame [acceptFrame], or null
     * when either frame is not in [frames] or has no sensor time.
     */
    fun timeToAcceptMs(
        frames: List<ContinuousSessionFrame>,
        acceptFrame: Int,
    ): Long? {
        val first = frames.sortedBy { it.frameIndex }.firstOrNull { !it.skipped && it.observations.isNotEmpty() } ?: return null
        val last = frames.firstOrNull { it.frameIndex == acceptFrame } ?: return null
        if (first.timestampMs <= 0 || last.timestampMs < first.timestampMs) return null
        return last.timestampMs - first.timestampMs
    }

    /** Scores the session directories [dirs] against [truth]. Every directory ends in the scans or in the unscorable list. */
    fun score(
        dirs: List<File>,
        truth: TruthSet,
    ): Result {
        val scans = ArrayList<Scan>()
        val unscorable = ArrayList<Unscorable>()
        val seen = HashSet<String>()
        for (dir in dirs) {
            val manifest = ContinuousSessionJson.readManifest(dir)
            val id = manifest.sessionId
            seen += id
            val entry = truth.entries[id]
            val decodes = ContinuousSessionJson.readDecodes(dir)
            val defects = manifest.defectReasons.joinToString("; ").ifEmpty { "no reason given" }
            val reason =
                when {
                    manifest.reader != SessionReader.FREE_ORDER -> "recorded with the mapper, not the free-order reader"
                    manifest.defective -> "defective recording ($defects)"
                    id in truth.errors -> "truth entry not usable: ${truth.errors.getValue(id)}"
                    entry == null -> "no truth entry"
                    decodes == null -> "no decodes.jsonl"
                    else -> null
                }
            if (reason != null || entry == null || decodes == null) {
                unscorable += Unscorable(id, manifest.device.model, reason.orEmpty())
                continue
            }
            val accept = decodes.firstOrNull { it.accepted }
            val replay = ContinuousSessionReplay.replay(dir)
            val mapperNet = SessionSnapshot.netString(replay.net)
            val frames = ContinuousSessionJson.readFrames(dir)
            val check = FreeOrderSessionCheck.check(dir)
            val replayedAccept = FreeOrderSessionCheck.replay(frames).firstOrNull { it.accepted }
            scans +=
                Scan(
                    sessionId = id,
                    device = manifest.device.model,
                    cube = manifest.cube,
                    lighting = manifest.lighting,
                    truth = entry,
                    acceptedNet = accept?.net,
                    timeToAcceptMs = accept?.let { timeToAcceptMs(frames, it.frameIndex) },
                    mapper =
                        MapperRun(
                            outcome = replay.outcome,
                            right = (mapperNet in entry.nets).takeIf { replay.outcome == SessionOutcome.COMPLETE },
                            missingFrames = replay.missingFrames,
                        ),
                    check = check,
                    replay =
                        ReplayRun(
                            acceptedNet = replayedAccept?.net,
                            right = replayedAccept?.let { it.net in entry.nets },
                            timeToAcceptMs = replayedAccept?.let { timeToAcceptMs(frames, it.frameIndex) },
                            exact = check !is FreeOrderSessionCheck.Result.NotCheckable,
                        ),
                    recordedRevision = manifest.readerRevision,
                )
        }
        val orphans = (truth.entries.keys + truth.errors.keys).filterNot { it in seen }
        return Result(dirs.size, scans.sortedBy { it.sessionId }, unscorable.sortedBy { it.sessionId }, truth, orphans)
    }

    /** Scores every session under [root] (any depth) against the truth file's [truthText]. */
    fun score(
        root: File,
        truthText: String,
    ): Result = score(FreeFaceReplay.sessionsUnder(root), parseTruth(truthText))

    /** The middle of the ascending [sorted] values (the mean of the two middle ones), or null for none. */
    fun median(sorted: List<Long>): Double? =
        when {
            sorted.isEmpty() -> null
            sorted.size % 2 == 1 -> sorted[sorted.size / 2].toDouble()
            else -> (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }

    private fun seconds(ms: Double?): String = ms?.let { String.format(Locale.ROOT, "%.1f s", it / MS_PER_SECOND) } ?: "-"

    private fun seconds(ms: Long?): String = seconds(ms?.toDouble())

    private fun row(
        row: Row,
        gate: String,
    ): String {
        val name = if (row.layerTurned) "${row.device}, layer turned" else row.device
        val inexact = if (row.mapperInexact > 0) " (${row.mapperInexact} inexact)" else ""
        val times = row.timesMs
        return "| $name | ${row.scans.size} | ${row.accepted} | ${row.wrongAccepted} | ${seconds(row.medianMs)} | " +
            "${seconds(
                times.firstOrNull(),
            )} | ${seconds(times.lastOrNull())} | ${row.mapperFinished}$inexact | ${row.mapperWrong} | $gate |"
    }

    private fun reader(scan: Scan): String =
        when (scan.right) {
            null -> "not accepted"
            true -> "accepted, right"
            false -> "accepted, WRONG"
        }

    private fun mapper(run: MapperRun): String {
        val result =
            when (run.right) {
                null -> "not finished (${run.outcome})"
                true -> "finished, right"
                false -> "finished, WRONG"
            }
        return if (run.exact) result else "$result; inexact, ${run.missingFrames} frames missing"
    }

    private fun replayRow(row: Row): String {
        val name = if (row.layerTurned) "${row.device}, layer turned" else row.device
        val inexact = if (row.replayInexact > 0) " (${row.replayInexact} inexact)" else ""
        val times = row.replayTimesMs
        return "| $name | ${row.scans.size}$inexact | ${row.replayRight} | ${row.replayWrong} | ${row.replayNotAccepted} | " +
            "${seconds(median(times))} | ${seconds(times.firstOrNull())} | ${seconds(times.lastOrNull())} |"
    }

    private fun replayed(
        run: ReplayRun,
        check: FreeOrderSessionCheck.Result,
    ): String {
        val result =
            when (run.right) {
                null -> "not accepted within the recording"
                true -> "accepted, right, ${seconds(run.timeToAcceptMs)}"
                false -> "accepted, WRONG, ${seconds(run.timeToAcceptMs)}"
            }
        val reason = (check as? FreeOrderSessionCheck.Result.NotCheckable)?.reason
        return if (run.exact) result else "$result; inexact, $reason"
    }

    /** The scans the current reader accepts wrong in the PC replay. */
    private fun replayWrong(result: Result): List<Scan> = result.scans.filter { it.replay.wrongAccepted }

    private fun sessionRow(scan: Scan): String {
        val tags =
            scan.truth.tags
                .joinToString(", ") { it.text }
                .ifEmpty { "-" }
        val scramble = scan.truth.scramble.ifEmpty { "(solved)" }
        val check = FreeFaceReplay.describe(scan.check, scan.recordedRevision).removePrefix("check: ")
        return "| `${scan.sessionId}` | ${scan.device} | ${scan.cube} | ${scan.lighting} | $tags | $scramble | " +
            "${scan.truth.turn ?: "-"} | ${reader(scan)} | ${seconds(scan.timeToAcceptMs)} | ${replayed(scan.replay, scan.check)} | " +
            "${mapper(scan.mapper)} | $check |"
    }

    /** The Markdown report of [result]. */
    fun markdown(result: Result): String =
        buildString {
            appendLine("# Free-order reader: recorded scans against their written scramble")
            appendLine()
            appendLine("Sessions found: ${result.sessions}; scored: ${result.scans.size}; unscorable: ${result.unscorable.size}.")
            appendLine()
            if (replayWrong(result).isNotEmpty()) {
                val sessions = replayWrong(result).joinToString(", ") { "`${it.sessionId}`" }
                appendLine(
                    "**WRONG ACCEPT IN THE PC REPLAY: the current reader (revision ${FreeFaceScan.REVISION}) accepts a wrong cube on " +
                        "the recorded frames of $sessions.** This is not a device result and the gate below does not count it.",
                )
                appendLine()
            }
            result.truth.fileError?.let {
                appendLine("**Truth file error: $it**")
                appendLine()
            }
            if (result.truth.errors.isNotEmpty()) {
                appendLine("## Truth entries that cannot be used (the run fails)")
                appendLine()
                result.truth.errors.forEach { (session, error) -> appendLine("- `$session`: $error") }
                appendLine()
            }
            appendLine("## Per device, as recorded on the device")
            appendLine()
            if (result.devices.isEmpty()) {
                appendLine("No scan was scored.")
            } else {
                appendLine(
                    "| Device | Scans | Accepted | Wrong accepted | Time to accept, median | min | max | Mapper finished | " +
                        "Mapper wrong | Gate |",
                )
                appendLine("|---|---|---|---|---|---|---|---|---|---|")
                for (device in result.devices) {
                    val gate = if (device.passed) "PASS" else "FAIL: ${device.failures.joinToString("; ")}"
                    appendLine(row(device.plain, gate))
                    if (device.turned.scans.isNotEmpty()) appendLine(row(device.turned, "counts in wrong accepted only"))
                }
            }
            appendLine()
            appendLine(
                "Pass line per device: 0 wrong accepted scans (layer-turned scans included), more scans accepted than the mapper " +
                    "finishes, and a median time to accept under 15 s; the last two on the scans without a turned layer.",
            )
            appendLine()
            appendLine(
                "- Truth is the written scramble applied to the solved cube (white on top, green in front). A layer-turned scan " +
                    "is right as the cube before or after the turn.",
            )
            appendLine(
                "- Time to accept is sensor time from the first frame with a face read to the accepting frame; the time before " +
                    "the cube is in view does not count.",
            )
            appendLine(
                "- The mapper columns are an offline replay of the same recorded face reads, not the mapper running live with " +
                    "its own cues. Inexact: the recording lacks frames the device read.",
            )
            val wrong = result.scans.filter { it.wrongAccepted }
            if (wrong.isNotEmpty()) {
                appendLine()
                appendLine("## Wrong accepted scans")
                appendLine()
                wrong.forEach { scan ->
                    val truth = scan.truth.nets.joinToString(" or ") { "`$it`" }
                    appendLine("- `${scan.sessionId}` (${scan.device}): accepted `${scan.acceptedNet}`, truth $truth")
                }
            }
            if (result.devices.isNotEmpty()) {
                appendLine()
                appendLine("## Per device, the current reader replayed on the PC (not a device result)")
                appendLine()
                appendLine(
                    "| Device | Scans | Accepted right | Accepted wrong | Not accepted within the recording | " +
                        "Time to accept, median | min | max |",
                )
                appendLine("|---|---|---|---|---|---|---|---|")
                for (device in result.devices) {
                    appendLine(replayRow(device.plain))
                    if (device.turned.scans.isNotEmpty()) appendLine(replayRow(device.turned))
                }
                appendLine()
                appendLine(
                    "- The reader of this build (revision ${FreeFaceScan.REVISION}) fed the recorded frames as the device fed its " +
                        "reader. The pass line above does not use these numbers.",
                )
                appendLine(
                    "- A recording ends when the device's reader accepted. A reader that needs more decodes shows as not accepted " +
                        "within the recording; what it does when scanning goes on is not in the recording.",
                )
                if (result.scans.any { !it.replay.exact }) {
                    appendLine(
                        "- Inexact: the recording lacks frames, or sensor times, that the device's reader had, so the replay " +
                            "is not what the device fed. Such a scan is still in the counts above; its row says why.",
                    )
                }
                replayWrong(result).forEach { scan ->
                    val truth = scan.truth.nets.joinToString(" or ") { "`$it`" }
                    appendLine(
                        "- WRONG in the replay: `${scan.sessionId}` (${scan.device}) accepted `${scan.replay.acceptedNet}`, truth $truth",
                    )
                }
            }
            appendLine()
            appendLine("## Per session")
            appendLine()
            if (result.scans.isEmpty()) {
                appendLine("None.")
            } else {
                appendLine(
                    "| Session | Device | Cube | Lighting | Tags | Scramble | Turn | Reader, on the device | Time to accept | " +
                        "Current reader, PC replay | Mapper, same frames | Replay check |",
                )
                appendLine("|---|---|---|---|---|---|---|---|---|---|---|---|")
                result.scans.forEach { appendLine(sessionRow(it)) }
            }
            appendLine()
            appendLine("## Unscorable sessions (in no count)")
            appendLine()
            if (result.unscorable.isEmpty()) appendLine("None.")
            result.unscorable.forEach { appendLine("- `${it.sessionId}` (${it.device}): ${it.reason}") }
            if (result.orphans.isNotEmpty()) {
                appendLine()
                appendLine("## Truth entries without a session")
                appendLine()
                result.orphans.forEach { appendLine("- `$it`") }
            }
            appendLine()
            val why =
                when {
                    result.passed -> ""
                    !result.truth.valid -> " (the truth file has errors)"
                    result.scans.isEmpty() -> " (no scan was scored)"
                    else -> " (${result.devices.filterNot { it.passed }.joinToString(", ") { it.name }})"
                }
            appendLine("**Gate: ${if (result.passed) "PASS" else "FAIL"}$why**")
        }
}
