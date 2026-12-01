package dev.cubentia.app.camera

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * GH #477: the detected cube on one frame, in analysis-buffer pixels: the bounding box of the frame's fitted faces,
 * clamped to the frame. Numbers only.
 */
internal data class CubeRegion(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
) {
    val centerX: Double get() = (left + right) / 2

    val centerY: Double get() = (top + bottom) / 2

    /** L, the longer side of the region. */
    val longSide: Double get() = max(right - left, bottom - top)

    companion object {
        /**
         * The box around the finite [points] (buffer x to y), clamped to the frame; null with no such point or when
         * nothing of the box is left inside the frame (no cube).
         */
        fun of(
            points: List<Pair<Double, Double>>,
            frameLeft: Int,
            frameTop: Int,
            frameRight: Int,
            frameBottom: Int,
        ): CubeRegion? {
            val finite = points.filter { (x, y) -> x.isFinite() && y.isFinite() }
            if (finite.isEmpty()) return null

            fun clampX(x: Double) = x.coerceIn(frameLeft.toDouble(), frameRight.toDouble())

            fun clampY(y: Double) = y.coerceIn(frameTop.toDouble(), frameBottom.toDouble())
            val region =
                CubeRegion(
                    left = clampX(finite.minOf { it.first }),
                    top = clampY(finite.minOf { it.second }),
                    right = clampX(finite.maxOf { it.first }),
                    bottom = clampY(finite.maxOf { it.second }),
                )
            return region.takeIf { it.right > it.left && it.bottom > it.top }
        }
    }
}

/**
 * GH #477: the one metering point on [region] of a [width]×[height] analysis frame: its centre, sized [CubeMetering.POINT_SHARE]
 * of the region's longer side as a share of the frame's longer side. CameraX applies the share to width and height
 * separately, so the longer side keeps the metered area inside the cube; the factor keeps the box corners' background out.
 */
internal fun cubeMeteringPoint(
    region: CubeRegion,
    width: Int,
    height: Int,
): MeteringRegion =
    MeteringRegion(
        region.centerX,
        region.centerY,
        CubeMetering.POINT_SHARE * region.longSide / max(width, height),
    )

/** GH #477: what one analyzer frame tells [CubeMetering]. */
internal sealed interface CubeFrame {
    /** A frame the pipeline read, with its cube [region]; null when no face was fitted. */
    data class Read(
        val region: CubeRegion?,
    ) : CubeFrame

    /** A frame not read (skipped, detector unavailable, failed): neither a loss of the cube nor a reason to meter. */
    data object Unread : CubeFrame

    /** The metering is released: analysis held, Reset, leaving continuous, camera stop or background. */
    data object Held : CubeFrame
}

/** GH #477: the camera call [CubeMetering] asks for; its result comes back with the same [id]. */
internal sealed interface CubeCommand {
    val id: Long

    /** The region to meter, or the one whose metering is cancelled. */
    val region: CubeRegion

    data class Meter(
        override val id: Long,
        override val region: CubeRegion,
    ) : CubeCommand

    data class Cancel(
        override val id: Long,
        override val region: CubeRegion,
    ) : CubeCommand
}

/**
 * GH #477: decides when the continuous Quick Scan meters the camera on the detected cube, when it releases that metering,
 * and when the colour of observations is held back. Pure: frames, camera results and the time go in; commands and
 * [holdColor] come out. Not thread-safe (the camera adapter uses it on the main thread only). With [enabled] false it
 * never meters and never holds.
 */
internal class CubeMetering(
    val enabled: Boolean,
) {
    /** The colour hold: [ARMED] with no cube yet, [RUNNING] during the first metering since it appeared, then [OVER]. */
    private enum class Hold { ARMED, RUNNING, OVER }

    private class Metered(
        val id: Long,
        val region: CubeRegion,
        val atMs: Long,
    ) {
        var changedFrames = 0
    }

    private var lastId = 0L

    /** The metering in force (pending or completed); null while not metering. */
    private var metered: Metered? = null

    private var hold = Hold.ARMED

    private var holdSinceMs = 0L

    private var failedAtMs: Long? = null

    private var lostSinceMs: Long? = null

    /** A region the camera may still be metering although [metered] is not it; null after a successful cancel. */
    private var applied: CubeRegion? = null

    private var cancelWanted = false

    /** The cancel awaiting its result. */
    private var cancelId: Long? = null

    private var cancelAtMs: Long? = null

    /** Whether observations must not count for colour. */
    val holdColor: Boolean get() = enabled && hold != Hold.OVER

    /** Whether a cancel is still owed, so later frames must keep coming here. */
    val cancelPending: Boolean get() = cancelWanted

    /** One analyzer frame at [nowMs]; returns the camera call to make now, if any. */
    fun onFrame(
        frame: CubeFrame,
        nowMs: Long,
    ): CubeCommand? {
        if (!enabled) return null
        endHoldAfterLimit(nowMs)
        return when (frame) {
            is CubeFrame.Read -> {
                val region = frame.region
                if (region == null) onNoCube(nowMs) else onCube(region, nowMs)
            }

            CubeFrame.Unread -> {
                cancelIfDue(nowMs)
            }

            CubeFrame.Held -> {
                forgetCube()
                cancelIfDue(nowMs)
            }
        }
    }

    /** The result of command [id]; false when a newer command or a rebind superseded it, and it is ignored. */
    fun onResult(
        id: Long,
        success: Boolean,
        nowMs: Long,
    ): Boolean {
        endHoldAfterLimit(nowMs)
        val current = metered
        if (current != null && current.id == id) {
            hold = Hold.OVER
            if (success) {
                applied = current.region
            } else {
                metered = null
                failedAtMs = nowMs
            }
            return true
        }
        if (cancelId != id) return false
        cancelId = null
        if (success) {
            cancelWanted = false
            applied = null
        }
        return true
    }

    /** The camera was bound anew or released: everything is forgotten, with nothing left to cancel. */
    fun rebound() {
        metered = null
        hold = Hold.ARMED
        failedAtMs = null
        lostSinceMs = null
        applied = null
        clearCancel()
    }

    private fun endHoldAfterLimit(nowMs: Long) {
        if (hold == Hold.RUNNING && nowMs - holdSinceMs >= HOLD_LIMIT_MS) hold = Hold.OVER
    }

    private fun onCube(
        region: CubeRegion,
        nowMs: Long,
    ): CubeCommand? {
        lostSinceMs = null
        if (cancelId != null && cancelAtMs?.let { nowMs - it < CANCEL_WAIT_MS } == true) return null
        val current = metered
        val due =
            if (current == null) {
                failedAtMs?.let { nowMs - it >= RETRY_MS } ?: true
            } else {
                current.changedFrames =
                    if (changed(current.region, region)) min(current.changedFrames + 1, CHANGE_FRAMES) else 0
                val since = nowMs - current.atMs
                since >= REFRESH_MS || (since >= MIN_INTERVAL_MS && current.changedFrames == CHANGE_FRAMES)
            }
        return if (due) meter(region, nowMs) else null
    }

    private fun meter(
        region: CubeRegion,
        nowMs: Long,
    ): CubeCommand {
        // The superseded metering may stay applied if the newer one fails.
        metered?.let { applied = it.region }
        val id = ++lastId
        metered = Metered(id, region, nowMs)
        failedAtMs = null
        clearCancel()
        if (hold == Hold.ARMED) {
            hold = Hold.RUNNING
            holdSinceMs = nowMs
        }
        return CubeCommand.Meter(id, region)
    }

    private fun onNoCube(nowMs: Long): CubeCommand? {
        metered?.changedFrames = 0
        val since = lostSinceMs ?: nowMs.also { lostSinceMs = it }
        if (nowMs - since >= LOSS_MS) forgetCube()
        return cancelIfDue(nowMs)
    }

    /** Not metering any more, the hold armed for the next appearance, and a cancel owed if the camera may be metering. */
    private fun forgetCube() {
        val onCamera = metered?.region ?: applied
        if (onCamera != null) {
            applied = onCamera
            cancelWanted = true
        }
        metered = null
        hold = Hold.ARMED
        failedAtMs = null
        lostSinceMs = null
    }

    private fun cancelIfDue(nowMs: Long): CubeCommand? {
        val region = applied ?: return null
        if (!cancelWanted || cancelId != null) return null
        if (cancelAtMs?.let { nowMs - it < CANCEL_RETRY_MS } == true) return null
        val id = ++lastId
        cancelId = id
        cancelAtMs = nowMs
        return CubeCommand.Cancel(id, region)
    }

    private fun clearCancel() {
        cancelWanted = false
        cancelId = null
        cancelAtMs = null
    }

    /** Whether the cube moved or resized from [from], the metered region, past either limit. */
    private fun changed(
        from: CubeRegion,
        to: CubeRegion,
    ): Boolean {
        val moved = hypot(to.centerX - from.centerX, to.centerY - from.centerY) > MOVE_LIMIT * from.longSide
        val resized = max(from.longSide, to.longSide) > SIZE_LIMIT * min(from.longSide, to.longSide)
        return moved || resized
    }

    companion object {
        /** The metering point's size as a share of the region's longer side. */
        const val POINT_SHARE = 0.8

        /** The centre may move this share of L before the cube is metered again. */
        const val MOVE_LIMIT = 0.5

        /** L may grow or shrink by this ratio before the cube is metered again. */
        const val SIZE_LIMIT = 1.5

        /** Consecutive read frames beyond either limit needed to confirm a change. */
        private const val CHANGE_FRAMES = 3

        /** A moved or resized cube is metered again no sooner than this after the last metering. */
        const val MIN_INTERVAL_MS = 3_000L

        /** A cube still present is metered again this long after the last metering. */
        const val REFRESH_MS = 10_000L

        /** Read frames with no fitted face for this long mean the cube is gone. */
        const val LOSS_MS = 2_000L

        /** The colour hold ends at the latest this long after the first metering started. */
        const val HOLD_LIMIT_MS = 1_000L

        /** A refused metering is tried again after this long. */
        const val RETRY_MS = 3_000L

        /** A failed cancel is tried again on a later frame, this far apart. */
        const val CANCEL_RETRY_MS = 1_000L

        /** A pending cancel can overwrite new metering, so give it up to this long to finish. */
        private const val CANCEL_WAIT_MS = 1_000L
    }
}
