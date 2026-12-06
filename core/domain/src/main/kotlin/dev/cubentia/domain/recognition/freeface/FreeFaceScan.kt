package dev.cubentia.domain.recognition.freeface

import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.CubeValidator
import dev.cubentia.domain.cube.ValidationResult
import dev.cubentia.domain.recognition.continuous.QuadObservation

/** One decode of a [FreeFaceScan]: what it found, and the cube when the scan accepts it. */
data class FreeFaceStep(
    val decode: FreeFaceDecode,
    val accepted: CubeState?,
)

/**
 * A free-order face scan session: feeds each frame's face reads to a [FreeFaceAssembler], decodes at most once per
 * [decodeIntervalSeconds] and applies the acceptance rule (the frame loop of `evaluate.py` and
 * `FreeFaceAssembler.accept` in `tools/quick-scan-freeface-spike`).
 *
 * A cube is accepted when it is legal exactly as read and the only one that fits. On a two-color pattern (every face
 * shows only its own and the opposite color) it also needs every sticker nearest to its own color, or the same cube
 * [stableDecodes] decodes in a row.
 */
class FreeFaceScan(
    private val assembler: FreeFaceAssembler = FreeFaceAssembler(),
    private val minCellQuality: Double = 0.3,
    private val minSharpness: Double = 0.5,
    private val decodeIntervalSeconds: Double = 1.0,
    private val stableDecodes: Int = 4,
) {
    private var firstTimestampMs: Long? = null
    private var lastDecodeSeconds = NEVER
    private var dirty = false
    private var streakNet: String? = null
    private var streak = 0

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
        return FreeFaceStep(decode, accept(decode))
    }

    private fun accept(decode: FreeFaceDecode): CubeState? {
        if (decode !is FreeFaceDecode.Legal || decode.alternatives > 1) {
            streakNet = null
            streak = 0
            return null
        }
        streak = if (streakNet == decode.net) streak + 1 else 1
        streakNet = decode.net
        val net = IntArray(decode.net.length) { FreeFaceTables.COLOR_CHARS.indexOf(decode.net[it]) }
        if (FreeFaceTables.isTwoColorPattern(net) && decode.colorMargin < 0 && streak < stableDecodes) return null
        return (CubeValidator.validate(decode.facelets) as? ValidationResult.Valid)?.state
    }

    private companion object {
        const val MILLIS = 1000.0
        const val NEVER = -9.0
    }
}
