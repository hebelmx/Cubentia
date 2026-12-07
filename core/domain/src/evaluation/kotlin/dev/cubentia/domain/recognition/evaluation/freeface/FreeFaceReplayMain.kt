package dev.cubentia.domain.recognition.evaluation.freeface

import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.readManifest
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
 */
fun main(args: Array<String>) {
    if (args.size < 3) {
        System.err.println("usage: replayFreeFace OUT.jsonl REPO_ROOT SESSION_ROOT...")
        exitProcess(2)
    }
    val repo = File(args[1]).absoluteFile
    val seen = HashSet<String>()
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
                                        },
                                    )
                                    if (row.net.isNotEmpty()) previous = row.net
                                }
                            },
                        )
                    }
                out.write(line.toString())
                out.newLine()
                println("$session ${rows.size} decodes, ${rows.count { it.accepted }} accepted, $millis ms")
            }
        }
    }
}
