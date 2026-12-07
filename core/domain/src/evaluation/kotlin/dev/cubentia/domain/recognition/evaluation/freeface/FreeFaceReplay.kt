package dev.cubentia.domain.recognition.evaluation.freeface

import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFormat
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionFrame
import dev.cubentia.domain.recognition.continuous.session.ContinuousSessionJson
import dev.cubentia.domain.recognition.continuous.session.isComplete
import dev.cubentia.domain.recognition.continuous.session.readFrames
import dev.cubentia.domain.recognition.continuous.session.readManifest
import dev.cubentia.domain.recognition.freeface.FreeFaceDecode
import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import java.io.File

/**
 * Replays recorded continuous Quick Scan sessions (their `frames.jsonl` face reads) through a fresh [FreeFaceScan]. The rows
 * have the format of `tools/quick-scan-freeface-spike/export_golden.py`, so the Kotlin and Python back ends compare decode by
 * decode.
 */
object FreeFaceReplay {
    /**
     * One decode: [kind] is `few` (fewer than six faces), `none` (no legal cube) or `legal`; [net] is empty when there is
     * none; [colorMargin] is null for `few`.
     */
    data class Row(
        val frameIndex: Int,
        val kind: String,
        val fixedFaces: Int,
        val alternatives: Int,
        val accepted: Boolean,
        val net: String,
        val colorMargin: Double?,
    )

    fun replay(frames: List<ContinuousSessionFrame>): List<Row> {
        val scan = FreeFaceScan()
        return frames.mapNotNull { frame ->
            val step = scan.onFrame(frame.frameIndex, frame.timestampMs, frame.observations.map { it.toDomain() }) ?: return@mapNotNull null
            when (val decode = step.decode) {
                is FreeFaceDecode.NotEnoughFaces -> {
                    Row(frame.frameIndex, "few", 0, 0, false, "", null)
                }

                is FreeFaceDecode.NoLegalCube -> {
                    Row(frame.frameIndex, "none", decode.fixedFaces, 0, false, "", decode.colorMargin)
                }

                is FreeFaceDecode.Legal -> {
                    Row(
                        frame.frameIndex,
                        "legal",
                        decode.fixedFaces,
                        decode.alternatives,
                        step.accepted != null,
                        decode.net,
                        decode.colorMargin,
                    )
                }
            }
        }
    }

    fun replay(dir: File): List<Row> = replay(ContinuousSessionJson.readFrames(dir))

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
