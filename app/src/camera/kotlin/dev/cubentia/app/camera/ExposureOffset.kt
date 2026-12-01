package dev.cubentia.app.camera

import dev.cubentia.app.ScanDiagnostics
import kotlin.math.roundToInt

/** GH #473: a camera's exposure compensation range (in steps) and the size of one step in EV. */
internal data class ExposureSupport(
    val lower: Int,
    val upper: Int,
    val step: Double,
)

/**
 * GH #473: the process-wide, debug-only exposure offset in EV of the continuous Quick Scan, 0 by default. Only the debug adb
 * receiver sets it; the camera source applies it only when the compile-time [ScanDiagnostics.QUICK_SCAN_EXPOSURE_OFFSET]
 * switch is on (false in release). It lives for the process and is never persisted.
 */
internal object ExposureOffset {
    @Volatile var ev: Double = 0.0
        private set

    fun set(value: Double) {
        ev = if (value.isFinite()) value else 0.0
    }

    /** The nearest compensation step to [ev] EV, clamped to [lower]..[upper]; 0 for an unusable step. */
    fun indexFor(
        ev: Double,
        step: Double,
        lower: Int,
        upper: Int,
    ): Int {
        if (!ev.isFinite() || !step.isFinite() || step <= 0.0 || lower > upper) return 0
        val steps = (ev / step).coerceIn(lower.toDouble(), upper.toDouble())
        return steps.roundToInt().coerceIn(lower, upper)
    }
}
