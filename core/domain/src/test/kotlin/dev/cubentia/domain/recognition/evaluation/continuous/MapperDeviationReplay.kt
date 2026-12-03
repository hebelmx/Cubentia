package dev.cubentia.domain.recognition.evaluation.continuous

import dev.cubentia.domain.recognition.continuous.ContinuousFaceletMapper
import dev.cubentia.domain.recognition.continuous.MapperDeviation
import dev.cubentia.domain.recognition.continuous.session.SessionOutcome
import java.io.File

/** GH #498: replays of a recorded session with deviations of [ContinuousFaceletMapper] switched to mapper.py's behaviour. */
internal object MapperDeviationReplay {
    /** The session [dir] replayed with every deviation in [off] switched off; empty replays the production mapper. */
    fun replay(
        dir: File,
        off: Set<MapperDeviation> = emptySet(),
    ): ContinuousSessionReplay.Report = ContinuousSessionReplay.replay(dir, ContinuousFaceletMapper(off))

    /** One side's last-snapshot score against a truth net. */
    data class Score(
        val wrong: Int,
        val outcome: SessionOutcome,
    )

    /** Wrong committed stickers of [net] (54 URFDLB characters, `.` uncommitted) against [truth] (`.` unknown). */
    fun wrongStickers(
        truth: String,
        net: String,
    ): Int {
        require(truth.length == net.length) { "truth has ${truth.length} stickers, net ${net.length}" }
        return net.indices.count { net[it] != '.' && truth[it] != '.' && net[it] != truth[it] }
    }

    /**
     * The decision rule of GitHub #411 part (b): [current] is not worse than [other] when it commits no more wrong
     * stickers and reaches [trueOutcome] whenever [other] does.
     */
    fun isNotWorse(
        trueOutcome: SessionOutcome,
        current: Score,
        other: Score,
    ): Boolean = current.wrong <= other.wrong && (other.outcome != trueOutcome || current.outcome == trueOutcome)
}
