package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.ValidationResult
import dev.cubentia.domain.recognition.continuous.QuadObservation
import dev.cubentia.domain.text.Text

/** One decode of a [FreeFaceScan]: what it found, and the cube when the scan accepts it. */
data class FreeFaceStep(
    val decode: FreeFaceDecode,
    val accepted: CubeState?,
)

/** What a [FreeFaceScan] asks the Learner to do next. */
sealed interface FreeFaceCue {
    fun toText(): Text

    /**
     * The last decode had fewer than six sides read often enough; [seen] is the number of [FreeFaceProgress.sides], so
     * it can be six when a side seen before has since dropped out of the reads the scan keeps.
     */
    data class TurnToShowEverySide(
        val seen: Int,
    ) : FreeFaceCue {
        override fun toText(): Text = Text("msg.quick-scan.free.turn-all-sides", mapOf("count" to seen))
    }

    /**
     * Six sides are seen and the last decode was not accepted, for one of three reasons: several legal cubes fit the
     * stickers as read (frames with two sides settle how the sides touch); no legal cube fits them; or a two-color
     * pattern is held back until it is read the same several decodes in a row. In the last two, frames with two sides
     * may not help: the scan needs better or more reads.
     */
    data object ShowTwoSides : FreeFaceCue {
        override fun toText(): Text = Text("msg.quick-scan.free.show-two-sides")
    }

    /** The last decode was accepted. */
    data object AllVerified : FreeFaceCue {
        override fun toText(): Text = Text("msg.quick-scan.free.all-verified")
    }
}

/**
 * How far a [FreeFaceScan] is after its last decode: the [sides] seen and the [cue].
 *
 * The sides are tiles for showing progress, not the result. Their number never goes down during a scan and a tile
 * keeps its place and rotation from one decode to the next; its colors follow the last decode that had the side, and
 * until six sides are seen they come from a first palette and can be off (see [FreeFaceDecode.sides]). The number is
 * the most sides any decode had so far, so it can stay at six while the last decode has fewer.
 */
data class FreeFaceProgress(
    val sides: List<FreeFaceSide>,
    val cue: FreeFaceCue,
)

/**
 * The acceptance rule of the free-order face scan (`FreeFaceAssembler.accept` in `tools/quick-scan-freeface-spike`).
 * Call [accept] once per decode, in order.
 *
 * A cube is accepted when it is legal exactly as read and the only one that fits. On a two-color pattern (every face
 * shows only its own and the opposite color) it also needs every sticker nearest to its own color, or the same cube
 * [stableDecodes] decodes in a row.
 */
internal class FreeFaceAcceptance(
    private val stableDecodes: Int = 4,
) {
    private var streakNet: String? = null
    private var streak = 0

    fun accept(decode: FreeFaceDecode): CubeState? {
        if (decode !is FreeFaceDecode.Legal || decode.alternatives > 1) {
            reset()
            return null
        }
        streak = if (streakNet == decode.net) streak + 1 else 1
        streakNet = decode.net
        val net = IntArray(decode.net.length) { FreeFaceTables.COLOR_CHARS.indexOf(decode.net[it]) }
        if (FreeFaceTables.isTwoColorPattern(net) && decode.colorMargin < 0 && streak < stableDecodes) return null
        return (CubeValidator.validate(decode.facelets) as? ValidationResult.Valid)?.state
    }

    fun reset() {
        streakNet = null
        streak = 0
    }
}

/**
 * A free-order face scan session: feeds each frame's face reads to a [FreeFaceAssembler], decodes at most once per
 * [decodeIntervalSeconds] and applies the acceptance rule ([FreeFaceAcceptance]; the frame loop is that of
 * `evaluate.py` in `tools/quick-scan-freeface-spike`).
 *
 * [progress] follows the last decode. Stop feeding frames at the first step with an accepted cube and use that cube:
 * the scan keeps decoding if fed, and a later decode can differ (not accepted, or another cube). Not thread-safe.
 */
class FreeFaceScan(
    private val assembler: FreeFaceAssembler = FreeFaceAssembler(),
    private val minCellQuality: Double = 0.3,
    private val minSharpness: Double = 0.5,
    private val decodeIntervalSeconds: Double = 1.0,
    stableDecodes: Int = 4,
) {
    private val acceptance = FreeFaceAcceptance(stableDecodes)
    private val tiles = FreeFaceTiles()
    private var firstTimestampMs: Long? = null
    private var lastDecodeSeconds = NEVER
    private var dirty = false

    /** The sides seen and the cue after the last decode; nothing seen for a new or [reset] scan. */
    var progress: FreeFaceProgress = NOTHING_SEEN
        private set

    /**
     * Call for every analysed frame, in order, also when it has no [observations]. Returns the decode this frame
     * triggered, or null when none was due.
     */
    fun onFrame(
        frameIndex: Int,
        timestampMs: Long,
        observations: List<QuadObservation>,
    ): FreeFaceStep? {
        val first = firstTimestampMs ?: timestampMs.also { firstTimestampMs = it }
        // Seconds as doubles, as the spike computes them, so both decode on the same frames.
        val seconds = (timestampMs - first) / MILLIS
        for (observation in observations) {
            val quality = observation.cellQualities.min()
            val good =
                !(
                    observation.trackingOnly || observation.hasGlare || quality < minCellQuality ||
                        observation.sharpness < minSharpness
                )
            if (!good && quality <= 0.0) continue
            assembler.add(frameIndex, observation.quad, observation.cellRgbs, colorOk = good)
            dirty = dirty || good
        }
        if (!dirty || seconds - lastDecodeSeconds < decodeIntervalSeconds) return null
        dirty = false
        lastDecodeSeconds = seconds
        val decode = assembler.decode()
        val accepted = acceptance.accept(decode)
        tiles.update(decode.sides)
        val seen = tiles.sides
        val cue =
            when {
                decode !is FreeFaceDecode.SixFaces -> FreeFaceCue.TurnToShowEverySide(seen.size)
                accepted != null -> FreeFaceCue.AllVerified
                else -> FreeFaceCue.ShowTwoSides
            }
        progress = FreeFaceProgress(seen, cue)
        return FreeFaceStep(decode, accepted)
    }

    /** Starts over: every read, the decode clock, the acceptance streak and [progress] are cleared. */
    fun reset() {
        assembler.reset()
        acceptance.reset()
        tiles.reset()
        firstTimestampMs = null
        lastDecodeSeconds = NEVER
        dirty = false
        progress = NOTHING_SEEN
    }

    private companion object {
        const val MILLIS = 1000.0
        const val NEVER = -9.0
        val NOTHING_SEEN = FreeFaceProgress(emptyList(), FreeFaceCue.TurnToShowEverySide(0))
    }
}
