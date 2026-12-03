package dev.cubentia.domain.content

import dev.cubentia.domain.cube.NotationError
import dev.cubentia.domain.cube.ValidationResult

/** One reason a decoded [ContentBundle] is not valid content; see [ContentValidator]. */
sealed interface ContentProblem {
    data class UnknownAlgorithm(
        val lesson: LessonId,
        val algorithm: AlgorithmId,
    ) : ContentProblem

    /** Two Stages share [id]. */
    data class DuplicateStageId(
        val id: StageId,
    ) : ContentProblem

    /** Two Lessons share [id]. */
    data class DuplicateLessonId(
        val id: LessonId,
    ) : ContentProblem

    /** [id] is not of the form `stage-NN-<slug>`. */
    data class MalformedStageId(
        val id: StageId,
    ) : ContentProblem

    /** [id] is not of the form `lesson-NN-NN`. */
    data class MalformedLessonId(
        val id: LessonId,
    ) : ContentProblem

    /** Lesson [lesson] has a [recovery] reference not of the form `recovery-<slug>`. */
    data class MalformedRecoveryRef(
        val lesson: LessonId,
        val recovery: RecoveryRef,
    ) : ContentProblem

    /** Lesson [lesson] names [declared] as its Stage but sits in [containing]. */
    data class StageMismatch(
        val lesson: LessonId,
        val declared: StageId,
        val containing: StageId,
    ) : ContentProblem

    /** Lesson [lesson] requires [prerequisite], which no Stage defines. */
    data class UnknownPrerequisite(
        val lesson: LessonId,
        val prerequisite: LessonId,
    ) : ContentProblem

    /** The Notation in [field] of Lesson [lesson] does not parse. */
    data class BadNotation(
        val lesson: LessonId,
        val field: String,
        val error: NotationError,
    ) : ContentProblem

    /** The `entryState` of Lesson [lesson] is not a 54-letter facelet string. */
    data class MalformedEntryState(
        val lesson: LessonId,
        val error: FaceletStringResult,
    ) : ContentProblem

    /** The `entryState` of Lesson [lesson] spells a cube that cannot exist. */
    data class ImpossibleEntryState(
        val lesson: LessonId,
        val reason: ValidationResult.Invalid,
    ) : ContentProblem

    /** [key], owned by [owner], is not `<area>.<owner>.<field>[.<n>]`. */
    data class MalformedTextKey(
        val owner: String,
        val key: TextKey,
    ) : ContentProblem

    /** [key] has no message in `strings/en.json`. */
    data class MissingTextKey(
        val key: TextKey,
    ) : ContentProblem

    /** [key] is used by content, which passes no arguments, but its message takes [arguments]. */
    data class TextKeyTakesArguments(
        val key: TextKey,
        val arguments: Set<String>,
    ) : ContentProblem

    /** The message for [key] in `strings/en.json` is not valid ICU (unbalanced braces at [index]). */
    data class MalformedMessage(
        val key: String,
        val index: Int,
    ) : ContentProblem

    /** Lesson [lesson] has no steps, so it has no path to teach. */
    data class NoSteps(
        val lesson: LessonId,
    ) : ContentProblem

    /** Step [index] (0-based) of Lesson [lesson] has Moves that parse to nothing. */
    data class EmptyStep(
        val lesson: LessonId,
        val index: Int,
    ) : ContentProblem

    /**
     * Step [index] (0-based) of Lesson [lesson] ends on the same Cube State it started from, so the
     * authored path would reach its end state before the Learner turns anything.
     */
    data class NoOpStep(
        val lesson: LessonId,
        val index: Int,
    ) : ContentProblem

    /** The `demonstration` of Lesson [lesson] is not the Moves of its steps in order. */
    data class DemonstrationMismatch(
        val lesson: LessonId,
    ) : ContentProblem

    /** Two Cases share [id], in one Algorithm file or across files. */
    data class DuplicateCaseId(
        val id: CaseId,
    ) : ContentProblem

    /** Two Algorithms share [id], in one Algorithm file or across files. */
    data class DuplicateAlgorithmId(
        val id: AlgorithmId,
    ) : ContentProblem

    /** [id] is not of the form `case-oll-NN` or `case-pll-<letters>`. */
    data class MalformedCaseId(
        val id: CaseId,
    ) : ContentProblem

    /** [id] is not of the form `alg-<case suffix>-<letter>`. */
    data class MalformedAlgorithmId(
        val id: AlgorithmId,
    ) : ContentProblem

    /** Case [case] has no `-a` Algorithm. */
    data class NoPrimaryAlgorithm(
        val case: CaseId,
    ) : ContentProblem

    /** The ID of Algorithm [algorithm] names another Case than the [declared] `caseId`. */
    data class AlgorithmCaseMismatch(
        val algorithm: AlgorithmId,
        val declared: CaseId,
    ) : ContentProblem

    /** Algorithm [algorithm] declares [case], which no Algorithm file defines. */
    data class UnknownCase(
        val algorithm: AlgorithmId,
        val case: CaseId,
    ) : ContentProblem

    /** The Notation of Algorithm [algorithm] does not parse. */
    data class BadAlgorithmNotation(
        val algorithm: AlgorithmId,
        val error: NotationError,
    ) : ContentProblem

    /** The Notation of Algorithm [algorithm] names no Moves. */
    data class EmptyAlgorithm(
        val algorithm: AlgorithmId,
    ) : ContentProblem

    /** Case [case] declares [set], which disagrees with its ID. */
    data class CaseSetMismatch(
        val case: CaseId,
        val set: CaseSet,
    ) : ContentProblem

    /** Case [case] has [family], which is malformed or belongs to the other set than its ID names. */
    data class MalformedFamily(
        val case: CaseId,
        val family: FamilyId,
    ) : ContentProblem

    /** Field [field] of `tutor-config.json` holds a value the tutor cannot use, for the reason [detail]. */
    data class InvalidTutorConfig(
        val field: String,
        val detail: Detail,
    ) : ContentProblem {
        /** Why the value is unusable. */
        enum class Detail {
            /** A number outside the supported range. */
            OUT_OF_RANGE,

            /** Text that is not valid Notation. */
            BAD_NOTATION,

            /** Notation that names no Moves. */
            NO_MOVES,

            /** A Move that is not a face turn (wide, slice or Cube Rotation). */
            NOT_FACE_TURN,

            /** The same Move listed twice. */
            DUPLICATE_MOVE,

            /** A face named with only some of its three turns. */
            PARTIAL_FACE,

            /** Thresholds that must rise strictly, in order, do not. */
            NOT_INCREASING,

            /** Reduced help required exceeds the total solves required. */
            REDUCED_EXCEEDS_SOLVES,
        }
    }
}
