package dev.cubentia.domain.recognition.continuous.session

import dev.cubentia.domain.recognition.freeface.FreeFaceScan
import java.io.File
import kotlin.math.abs

/**
 * Story 10.40: the replay check of a session recorded with the free-order reader. Its `frames.jsonl` goes through a fresh
 * [FreeFaceScan] as the device fed it, and the decodes are compared with the `decodes.jsonl` the device wrote. It lives
 * with the session readers, so the offline replay task and the app's debug tests run the same check.
 *
 * A replay is exact only when the recording holds every frame the device's reader read, with the time it was read at.
 * A session that does not is reported as not checkable, with the reason, and never as differences.
 *
 * The replay runs the current reader. A session recorded before the reader's rules changed (an earlier
 * [FreeFaceScan.REVISION] in its manifest) is still compared, and is expected to differ ([recordedByAnotherRevision]).
 */
object FreeOrderSessionCheck {
    /** What [check] found for one session. */
    sealed interface Result {
        /**
         * The session cannot be compared, for [reason]: it has no `decodes.jsonl` ([NO_DECODES]: a mapper-era session, or
         * one recorded before decodes were), the device's reader read frames the recording does not hold, or it read
         * frames on a clock the recording does not have. None of these is a difference.
         */
        data class NotCheckable(
            val reason: String,
        ) : Result

        /** [decodes] recorded decodes were compared with the replay's; each entry of [differences] names its frame. */
        data class Compared(
            val decodes: Int,
            val differences: List<String>,
        ) : Result
    }

    /**
     * The decodes of [frames] as the device made them while it recorded: a frame the pipeline did not read
     * ([ContinuousSessionFrame.skipped]) is not given to the scan, and nothing is fed after the first accepted cube.
     */
    fun replay(frames: List<ContinuousSessionFrame>): List<SessionDecode> {
        val scan = FreeFaceScan()
        val decodes = ArrayList<SessionDecode>()
        for (frame in frames) {
            if (frame.skipped) continue
            val step = scan.onFrame(frame.frameIndex, frame.timestampMs, frame.observations.map { it.toDomain() }) ?: continue
            decodes += SessionDecode.of(frame.frameIndex, step)
            if (step.accepted != null) break
        }
        return decodes
    }

    /**
     * Replays the `frames.jsonl` of the session in [dir] ([replay]) and compares the decodes with its `decodes.jsonl`,
     * in order. The color margin may differ by [MARGIN_TOLERANCE], for a device whose arithmetic rounds the last digit
     * another way; every other field must be equal.
     *
     * Nothing is compared ([Result.NotCheckable]) when the session has no `decodes.jsonl`; when the reader read frames
     * that were not recorded, which is the manifest's `captureSkips` or a gap in the frame indices of `frames.jsonl`
     * (a frame the pipeline did not read is a line too, so the indices of a whole recording have no gap; a manifest
     * that cannot be read leaves the gaps alone to tell); or when a read frame has no sensor time (`timestampMs <= 0`),
     * which the device's reader replaced with a clock of its own.
     */
    fun check(dir: File): Result {
        val recorded = ContinuousSessionJson.readDecodes(dir) ?: return Result.NotCheckable(NO_DECODES)
        val frames = ContinuousSessionJson.readFrames(dir)
        val captureSkips = runCatching { ContinuousSessionJson.readManifest(dir).captureSkips }.getOrDefault(0)
        val missing = maxOf(captureSkips, indexGaps(frames))
        if (missing > 0) return Result.NotCheckable("$missing frames the reader read are not recorded")
        val untimed = frames.count { !it.skipped && it.timestampMs <= 0 }
        if (untimed > 0) return Result.NotCheckable("$untimed frames read on a fallback clock, without a sensor time")
        val replayed = replay(frames)
        val differences = ArrayList<String>()
        for (i in 0 until maxOf(recorded.size, replayed.size)) {
            val was = recorded.getOrNull(i)
            val now = replayed.getOrNull(i)
            when {
                was == null -> differences += "frame ${now?.frameIndex}: not recorded, replayed $now"
                now == null -> differences += "frame ${was.frameIndex}: recorded $was, not replayed"
                !same(was, now) -> differences += "frame ${was.frameIndex}: recorded $was, replayed $now"
            }
        }
        return Result.Compared(recorded.size, differences)
    }

    /**
     * Story 10.41 fix: the revision of the reader that recorded the session in [dir] (its manifest's `readerRevision`),
     * or null when the manifest cannot be read. [check] replays with the current reader ([FreeFaceScan.REVISION]), so
     * the decodes of a session recorded with another revision are expected to differ: see [recordedByAnotherRevision].
     */
    fun recordedRevision(dir: File): Int? = runCatching { ContinuousSessionJson.readManifest(dir).readerRevision }.getOrNull()

    /** Whether the session in [dir] was recorded by a reader revision other than the current one, so that differences in [check] are expected. */
    fun recordedByAnotherRevision(dir: File): Boolean = recordedRevision(dir).let { it != null && it != FreeFaceScan.REVISION }

    /** The frame indices missing between the first and the last line of [frames]. */
    private fun indexGaps(frames: List<ContinuousSessionFrame>): Int =
        frames.zipWithNext().sumOf { (a, b) -> maxOf(0, b.frameIndex - a.frameIndex - 1) }

    private fun same(
        a: SessionDecode,
        b: SessionDecode,
    ): Boolean {
        val marginA = a.colorMargin
        val marginB = b.colorMargin
        val margins = if (marginA == null || marginB == null) marginA == marginB else abs(marginA - marginB) <= MARGIN_TOLERANCE
        return margins && a.copy(colorMargin = null) == b.copy(colorMargin = null)
    }

    const val MARGIN_TOLERANCE = 1e-9

    /** The [Result.NotCheckable] reason of a session without `decodes.jsonl`. */
    const val NO_DECODES = "no decodes.jsonl"
}
