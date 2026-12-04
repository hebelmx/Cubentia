package dev.cubentia.app.ui.lesson

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.cubentia.app.content.CatalogEntry
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.session.SessionHost
import dev.cubentia.application.session.AttemptRecord
import dev.cubentia.application.session.SessionState
import dev.cubentia.domain.content.Lesson
import dev.cubentia.domain.content.Stage
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.content.TextKey
import dev.cubentia.domain.tutor.Mastery
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.StageProgress
import dev.cubentia.domain.tutor.TwoLookMastery
import dev.cubentia.domain.text.Text as ContentText

// The milestone mode of [LessonScreen]: the first solve, a mastered Stage and the mastered 2-look.

/** The course's last Lesson, whose solve is the first-solve milestone; the one place its id is named. */
internal val Lesson.isCourseFinale: Boolean get() = id.value == "lesson-06-03"

/**
 * What a Lesson's milestones remember: what was already reached when it was opened (null until
 * [captureBaseline] reads it) and whether the Learner dismissed the milestone. All of it survives recreation.
 */
@Stable
internal class LessonMilestoneState(
    initialCompleted: MutableState<Boolean?>,
    initialMastered: MutableState<Boolean?>,
    initialTwoLookMastered: MutableState<Boolean?>,
    dismissed: MutableState<Boolean>,
) {
    var initialCompleted by initialCompleted
    var initialMastered by initialMastered
    var initialTwoLookMastered by initialTwoLookMastered
    var dismissed by dismissed

    /** Reads what [host] already holds as reached, once: a restored baseline is kept. */
    fun captureBaseline(
        host: SessionHost,
        entry: CatalogEntry,
        twoLookStages: List<Stage>,
    ) {
        val lesson = entry.lesson
        if (initialTwoLookMastered == null) {
            initialTwoLookMastered =
                TwoLookMastery
                    .evaluate(
                        twoLookStages,
                        host.attemptRecords.value,
                        host.progressEvents.value,
                        entry.tutorConfig.twoLookSolvesRequired,
                    ).mastered
        }
        if (initialCompleted == null) {
            val epochEvents = StageProgress.currentEpochEvents(host.progressEvents.value)
            initialCompleted = epochEvents.any { it is ProgressEvent.LessonCompleted && it.lessonId == lesson.id }
        }
        if (initialMastered == null) {
            val epochAttempts = Mastery.currentEpochAttempts(host.attemptRecords.value, host.progressEvents.value)
            initialMastered = Mastery.evaluate(entry.stage, epochAttempts, entry.tutorConfig.mastery).isMastered
        }
    }
}

@Composable
internal fun rememberLessonMilestoneState(lesson: Lesson): LessonMilestoneState {
    val initialCompleted = rememberSaveable(lesson.id.value) { mutableStateOf<Boolean?>(null) }
    val initialMastered = rememberSaveable(lesson.id.value) { mutableStateOf<Boolean?>(null) }
    val initialTwoLookMastered = rememberSaveable(lesson.id.value, lesson.entryState) { mutableStateOf<Boolean?>(null) }
    val dismissed = rememberSaveable(lesson.id.value, lesson.entryState) { mutableStateOf(false) }
    // A new holder with each new saved state.
    return remember(initialCompleted, initialMastered, initialTwoLookMastered, dismissed) {
        LessonMilestoneState(initialCompleted, initialMastered, initialTwoLookMastered, dismissed)
    }
}

/** Which milestones the open Lesson has just reached. */
internal class LessonMilestoneFlags(
    val isFirstSolve: Boolean,
    val isMastery: Boolean,
    val isTwoLook: Boolean,
) {
    val show: Boolean get() = isFirstSolve || isMastery || isTwoLook
}

@Composable
internal fun lessonMilestoneFlags(
    state: LessonMilestoneState,
    entry: CatalogEntry,
    session: SessionState,
    attemptRecords: List<AttemptRecord>,
    progressEvents: List<ProgressEvent>,
    twoLookStages: List<Stage>,
    isPhysical: Boolean,
    isTwoLook: Boolean,
    twoLookPractice: Boolean,
): LessonMilestoneFlags {
    val lesson = entry.lesson
    val twoLookProgress =
        TwoLookMastery.evaluate(
            twoLookStages,
            attemptRecords,
            progressEvents,
            entry.tutorConfig.twoLookSolvesRequired,
        )

    val currentEpochAttempts =
        remember(attemptRecords, progressEvents) {
            Mastery.currentEpochAttempts(attemptRecords, progressEvents)
        }
    val masteryProgress =
        remember(entry.stage, currentEpochAttempts, entry.tutorConfig.mastery) {
            Mastery.evaluate(entry.stage, currentEpochAttempts, entry.tutorConfig.mastery)
        }
    val isMasteryMilestone =
        !isTwoLook && !twoLookPractice && !isPhysical &&
            state.initialMastered == false &&
            !state.dismissed &&
            session.lesson?.id == lesson.id &&
            (session.decision?.satisfied == true || session.objectiveMet) &&
            masteryProgress.isMastered

    val isFirstSolveMilestone =
        lesson.isCourseFinale &&
            state.initialCompleted == false &&
            !state.dismissed &&
            session.lesson?.id == lesson.id &&
            if (isPhysical) {
                session.physicalSolveConfirmed
            } else {
                session.decision?.satisfied == true && !session.physicalSolveUnconfirmed
            }

    val isTwoLookMilestone =
        (twoLookPractice || isTwoLook) && state.initialTwoLookMastered == false && twoLookProgress.mastered && !state.dismissed &&
            session.lesson?.id == lesson.id &&
            session.objectiveMet &&
            (!twoLookPractice || if (isPhysical) session.physicalSolveConfirmed else !session.physicalSolveUnconfirmed)
    return LessonMilestoneFlags(isFirstSolveMilestone, isMasteryMilestone, isTwoLookMilestone)
}

/** The reached milestone over the Lesson. Each of its actions dismisses it first. */
@Composable
@NonRestartableComposable
internal fun LessonMilestoneOverlay(
    state: LessonMilestoneState,
    flags: LessonMilestoneFlags,
    entry: CatalogEntry,
    stages: List<Stage>,
    strings: ContentStrings,
    onPracticeNewScramble: () -> Unit,
    onClose: () -> Unit,
    onNextStage: ((StageId) -> Unit)?,
) {
    val stageIndex = stages.indexOfFirst { it.id == entry.stage.id }
    val nextStage = if (stageIndex >= 0 && stageIndex < stages.size - 1) stages[stageIndex + 1] else null

    val headline =
        if (flags.isTwoLook) {
            strings.resolve(TextKey("msg.milestone.two-look-mastered"))
        } else if (flags.isFirstSolve) {
            strings.resolve(TextKey("msg.milestone.first-solve"))
        } else {
            strings.resolve(
                ContentText(
                    "msg.milestone.stage-mastered",
                    mapOf("stage" to strings.resolve(entry.stage.title)),
                ),
            )
        }

    val offerNextStage =
        if (flags.isMastery && nextStage != null && onNextStage != null) {
            {
                state.dismissed = true
                onNextStage(nextStage.id)
            }
        } else {
            null
        }

    val nextStageLabel =
        if (flags.isMastery && nextStage != null) {
            strings.resolve(nextStage.title)
        } else {
            null
        }

    FirstSolveMilestone(
        headline = headline,
        onPracticeNewScramble = {
            state.dismissed = true
            onPracticeNewScramble()
        },
        onContinue = {
            state.dismissed = true
            onClose()
        },
        nextStageLabel = nextStageLabel,
        onNextStage = offerNextStage,
    )
}
