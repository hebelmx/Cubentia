package dev.cubentia.app.camera

import dev.cubentia.domain.text.Text

/**
 * GH #499: paces what TalkBack is told about Quick Scan's cue line, so its speech backlog never crowds out the side
 * count. The cue shown is due once it has been stable for [STABLE_MS], at least [MIN_INTERVAL_MS] after the last
 * announced one (the final cue of a complete scan waits for neither), and never within [QUIET_AFTER_COUNT_MS] of a count
 * increase. Immutable; times are milliseconds on the caller's clock.
 */
internal data class CueAnnouncer(
    /** The cue shown, and since when; null before the first [observe]. */
    val cue: Text? = null,
    val cueSinceMs: Long = 0,
    val count: Int? = null,
    val countRoseMs: Long? = null,
    val final: Boolean = false,
    /** The last announced cue, and when; null before the first. */
    val announced: Text? = null,
    val announcedMs: Long? = null,
) {
    /** The state once [cue], [count] and [final] are what is shown at [nowMs]. */
    fun observe(
        cue: Text,
        count: Int,
        final: Boolean,
        nowMs: Long,
    ) = copy(
        cue = cue,
        cueSinceMs = if (cue == this.cue) cueSinceMs else nowMs,
        count = count,
        countRoseMs = if (this.count != null && count > this.count) nowMs else countRoseMs,
        final = final,
    )

    /** When the cue shown is to be announced; null when nothing is owed (also when it is the last announced one). */
    val dueMs: Long? get() {
        if (cue == null || cue == announced) return null
        val paced =
            if (final) {
                cueSinceMs
            } else {
                maxOf(cueSinceMs + STABLE_MS, announcedMs?.plus(MIN_INTERVAL_MS) ?: Long.MIN_VALUE)
            }
        return maxOf(paced, countRoseMs?.plus(QUIET_AFTER_COUNT_MS) ?: Long.MIN_VALUE)
    }

    /** The state at [nowMs]: the cue shown is announced if it is due. */
    fun at(nowMs: Long): CueAnnouncer {
        val due = dueMs ?: return this
        return if (nowMs < due) this else copy(announced = cue, announcedMs = nowMs)
    }

    companion object {
        /** How long a cue is unchanged before it is announced. */
        const val STABLE_MS = 1000L

        /** The least time between two cue announcements: more than one utterance takes to speak. */
        const val MIN_INTERVAL_MS = 4000L

        /** No cue is announced this soon after the count increased. */
        const val QUIET_AFTER_COUNT_MS = 3000L
    }
}
