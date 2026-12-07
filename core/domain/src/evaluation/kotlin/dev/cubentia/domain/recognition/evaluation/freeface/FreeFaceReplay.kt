package dev.cubentia.domain.recognition.evaluation.freeface

import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFormat
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFrame
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.FreeOrderSessionCheck
import dev.cubentia.domain.recognition.continuous.session.SessionDecode
import dev.cubentia.domain.recognition.continuous.session.isComplete
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import java.io.File

/**
 * Replays recorded continuous Quick Scan sessions (their `frames.jsonl` face reads) through a fresh [FreeFaceScan]. The rows
 * are [SessionDecode]s, which have the fields of `tools/quick-scan-freeface-spike/export_golden.py`, so the Kotlin and
 * Python back ends compare decode by decode, and a session recorded with the free-order reader compares with its own
 * `decodes.jsonl` ([check]).
 */
object FreeFaceReplay {
    /**
     * Every frame goes to the scan, as the Python spike feeds them, and the scan is fed on after an accepted cube. The
     * device does neither while it records; [check] replays as the device does.
     */
    fun replay(frames: List<ContinuousSessionFrame>): List<SessionDecode> {
        val scan = FreeFaceScan()
        return frames.mapNotNull { frame ->
            scan.onFrame(frame.frameIndex, frame.timestampMs, frame.observations.map { it.toDomain() })?.let {
                SessionDecode.of(frame.frameIndex, it)
            }
        }
    }

    fun replay(dir: File): List<SessionDecode> = replay(ContinuousSessionJson.readFrames(dir))

    /**
     * Story 10.40: replays the session in [dir] as the device fed its reader and compares the decodes with the session's
     * `decodes.jsonl`; a session without that file is not checkable, which is not a difference.
     */
    fun check(dir: File): FreeOrderSessionCheck.Result = FreeOrderSessionCheck.check(dir)

    /** The [check] result as the replay task prints it on a session's line; a session that cannot be compared says why. */
    fun describe(check: FreeOrderSessionCheck.Result): String =
        when (check) {
            is FreeOrderSessionCheck.Result.NotCheckable -> "check: not checkable (${check.reason})"
            is FreeOrderSessionCheck.Result.Compared -> "check: ${check.differences.size} differing of ${check.decodes} decodes"
        }

    /** Every complete session directory under [root], at any depth, by path; a session id counts once. */
    fun sessionsUnder(root: File): List<File> {
        val seen = HashSet<String>()
        return root
            .walkTopDown()
            .filter { ContinuousSessionFormat.isComplete(it) && File(it, ContinuousSessionFormat.FRAMES).isFile }
            .sortedBy { it.path }
            .filter { seen.add(ContinuousSessionJson.readManifest(it).sessionId) }
            .toList()
    }
}
