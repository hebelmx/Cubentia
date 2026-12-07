package dev.cubentia.domain.recognition.evaluation.freeface

import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.FreeOrderSessionCheck
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import java.io.File
import kotlin.system.exitProcess

/**
 * `./gradlew :core:domain:replayFreeFace --args='OUT.jsonl REPO_ROOT SESSION_ROOT...'` (session roots relative to REPO_ROOT):
 * writes one line per session in the format of `tools/quick-scan-freeface-spike/export_golden.py`. Compare the two files
 * with `tools/quick-scan-freeface-spike/compare_golden.py`.
 *
 * Story 10.40: each session's line also says how its replay compares with the `decodes.jsonl` the device recorded
 * ([FreeFaceReplay.check]): `check: 0 differing of N decodes`, the differing decodes with their frames, or
 * `check: not checkable (REASON)` for a session that cannot be compared (no such file, frames the reader read that
 * were not recorded, or frames read without a sensor time). A differing decode makes the task fail (exit 1) at the end,
 * unless the session was recorded by an earlier reader revision (Story 10.41 fix): its line says the differences are expected.
 */
fun main(args: Array<String>) {
    if (args.size < 3) {
        System.err.println("usage: replayFreeFace OUT.jsonl REPO_ROOT SESSION_ROOT...")
        exitProcess(2)
    }
    val repo = File(args[1]).absoluteFile
    val seen = HashSet<String>()
    var differing = 0
    File(args[0]).absoluteFile.bufferedWriter().use { out ->
        for (root in args.drop(2)) {
            for (dir in FreeFaceReplay.sessionsUnder(File(repo, root))) {
                val session = ContinuousSessionJson.readManifest(dir).sessionId
                if (!seen.add(session)) continue
                val started = System.nanoTime()
                val rows = FreeFaceReplay.replay(dir)
                val millis = (System.nanoTime() - started) / 1_000_000
                var previous: String? = null
                val line =
                    buildJsonObject {
                        put("session", JsonPrimitive(session))
                        put("dir", JsonPrimitive(dir.relativeTo(repo).invariantSeparatorsPath))
                        put(
                            "decodes",
                            buildJsonArray {
                                for (row in rows) {
                                    add(
                                        buildJsonArray {
                                            add(JsonPrimitive(row.frameIndex))
                                            add(JsonPrimitive(row.kind))
                                            add(JsonPrimitive(row.fixedFaces))
                                            add(JsonPrimitive(row.alternatives))
                                            add(JsonPrimitive(if (row.accepted) 1 else 0))
                                            add(JsonPrimitive(if (row.net.isNotEmpty() && row.net == previous) "=" else row.net))
                                            add(row.colorMargin?.let { JsonPrimitive(it) } ?: JsonNull)
                                            add(JsonPrimitive(if (row.uniqueByVotes) 1 else 0))
                                        },
                                    )
                                    if (row.net.isNotEmpty()) previous = row.net
                                }
                            },
                        )
                    }
                out.write(line.toString())
                out.newLine()
                val check = FreeFaceReplay.check(dir)
                val revision = FreeOrderSessionCheck.recordedRevision(dir)
                println(
                    "$session ${rows.size} decodes, ${rows.count { it.accepted }} accepted, $millis ms, " +
                        FreeFaceReplay.describe(check, revision ?: FreeFaceScan.REVISION),
                )
                // A session recorded by an earlier reader revision is expected to differ: listed, not a failure.
                differing += FreeFaceReplay.failingDifferences(check, revision)
                if (check is FreeOrderSessionCheck.Result.Compared) check.differences.forEach { println("  $session $it") }
            }
        }
    }
    if (differing > 0) {
        System.err.println("replayFreeFace: $differing recorded decodes differ from their replay")
        exitProcess(1)
    }
}
