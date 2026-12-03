package dev.cubentia.application.session

import dev.cubentia.domain.content.FaceletString
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.tutor.AssistanceLevel
import dev.cubentia.domain.tutor.HintRung
import dev.cubentia.domain.tutor.TeachingMode

/** Process-death data only: no content, derived step or pending effect is persisted. */
data class SessionSnapshot(
    val attemptOpen: Boolean = false,
    val attemptAssistance: AssistanceLevel = AssistanceLevel.USUAL,
    /** The open attempt's stable id, assigned by the host; `null` when no attempt is open. */
    val attemptId: String? = null,
    val kind: SessionKind,
    val sessionId: String,
    val revision: Long,
    val lessonId: String?,
    val contentRevision: String?,
    val start: String,
    val done: String,
    val undone: String,
    val solution: String,
    val checkpoint: String?,
    val teachingMode: TeachingMode,
    val adaptiveAssistance: Boolean,
    val hintsUsed: Int,
    val hintRung: HintRung,
    val revealRequested: Boolean,
    val noticeStep: Int?,
    val stepMistakes: Map<Int, Int>,
    val cleanSteps: Int,
    val cleanCredited: Set<Int>,
    val stepHelped: Set<Int>,
    val assistanceDismissed: Map<Int, AssistanceLevel>,
    val mode: CubeMode = CubeMode.VIRTUAL,
    val physicalSolveConfirmed: Boolean = false,
    val physicalSolveUnconfirmed: Boolean = false,
    /**
     * In LL practice, the generated scramble the attempt started from ([SessionState.pathEntry]); [start] may
     * differ after a mode switch or the Manual Cube Editor replaced the history. A restore rebuilds the practice
     * here so that replacement still counts as an error. `null` outside LL practice and in older snapshots.
     */
    val practiceEntry: String? = null,
    /** The steps whose adaptive demonstration has started (an interrupted one is not replayed); empty in older snapshots. */
    val demonstratedSteps: Set<Int> = emptySet(),
    /** Written by an ordinary session end; restore treats it as no snapshot. */
    val ended: Boolean = false,
) {
    companion object {
        fun of(
            state: SessionState,
            sessionId: String,
            contentRevision: String?,
            attemptId: String? = null,
        ): SessionSnapshot? {
            val kind = state.kind ?: return null
            return SessionSnapshot(
                attemptOpen = state.attemptOpen,
                attemptAssistance = state.attemptAssistance,
                attemptId = attemptId.takeIf { state.attemptOpen },
                kind = kind,
                sessionId = sessionId,
                revision = state.revision,
                lessonId = state.lesson?.id?.value,
                contentRevision = contentRevision.takeIf { kind.isTaught || kind == SessionKind.PRACTICE },
                start = FaceletString.encode(state.entry.toFacelets()),
                done = Notation.format(state.history.done),
                undone = Notation.format(state.history.undone),
                solution = Notation.format(state.solution),
                checkpoint = state.checkpoint?.let { Notation.format(it.done) },
                teachingMode = state.teachingMode,
                adaptiveAssistance = state.adaptiveAssistance,
                hintsUsed = state.hintsUsed,
                hintRung = state.hintRung,
                revealRequested = state.revealRequested,
                noticeStep = state.noticeStep,
                stepMistakes = state.stepMistakes,
                cleanSteps = state.cleanSteps,
                cleanCredited = state.cleanCredited,
                stepHelped = state.stepHelped,
                assistanceDismissed = state.assistanceDismissed,
                demonstratedSteps = state.demonstratedSteps,
                mode = state.mode,
                physicalSolveConfirmed = state.physicalSolveConfirmed,
                physicalSolveUnconfirmed = state.physicalSolveUnconfirmed,
                practiceEntry =
                    if (kind == SessionKind.PRACTICE && state.twoLookAlgorithms.isNotEmpty()) {
                        FaceletString.encode(state.pathEntry.toFacelets())
                    } else {
                        null
                    },
            )
        }
    }
}
