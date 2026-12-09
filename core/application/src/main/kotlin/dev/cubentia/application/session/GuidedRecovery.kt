package dev.cubentia.application.session

import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.predicate.Piece
import dev.cubentia.domain.text.Text
import dev.cubentia.domain.tutor.RecoveryPlanner

/**
 * Where the Learner's *Guide me back* stands (FR-12, AD-5): tutor state, so it never advances
 * [SessionState.revision]. Each state but [None] has the keyed [text] the lesson panel shows.
 */
sealed interface GuidedRecovery {
    /** The line the lesson panel shows, or null when there is none. */
    val text: Text?

    /** No Guided recovery asked for, or the last one ended (a Done one included, at the next Move). */
    data object None : GuidedRecovery {
        override val text: Text? get() = null
    }

    /** The plan is being computed by [effect]: "Finding the shortest way back…". */
    data class Planning(
        val effect: Effect.PlanRecovery,
    ) : GuidedRecovery {
        override val text: Text get() = RecoveryPlanner.PENDING
    }

    /** The shortest correction [moves], which restores the preserved [pieces]; [text] says so. */
    data class Planned(
        val moves: List<Move>,
        val pieces: Set<Piece>,
        override val text: Text,
    ) : GuidedRecovery

    /**
     * The Learner made the plan's last Move (GH-506): "Good — your cross is back." about the restored
     * [pieces], until the next Move or a Lesson event that ends a Guided recovery.
     */
    data class Done(
        val pieces: Set<Piece>,
    ) : GuidedRecovery {
        override val text: Text get() = RecoveryPlanner.done(pieces)
    }

    /** No correction within the bound or the time: "I can't find a short way back…". */
    data object NotFound : GuidedRecovery {
        override val text: Text get() = RecoveryPlanner.NOT_FOUND
    }
}
