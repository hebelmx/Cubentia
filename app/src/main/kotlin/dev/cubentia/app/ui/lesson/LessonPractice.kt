package dev.cubentia.app.ui.lesson

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.cubentia.app.content.CatalogEntry
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.Spacing
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.session.SyncState
import dev.cubentia.domain.content.Lesson
import dev.cubentia.domain.content.TextKey
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.tutor.HintLadder
import dev.cubentia.domain.tutor.HintRung
import dev.cubentia.domain.tutor.TutorDecision
import dev.cubentia.domain.text.Text as ContentText

// The practice and skip-ahead check modes of [LessonScreen].

/** Whether opening the screen starts a practice run (a practice or a skip-ahead check) rather than a taught Lesson. */
internal fun isPracticeRun(
    isTwoLook: Boolean,
    isPractice: Boolean,
    isSkipCheck: Boolean,
): Boolean = !isTwoLook && (isPractice || isSkipCheck)

/** Starts [entry]'s practice run in [host] unless the session already holds that Lesson at the same entry state. */
internal suspend fun startPracticeRun(
    host: SessionHost,
    entry: CatalogEntry,
    twoLookPractice: Boolean,
    twoLookAlgorithms: List<List<Move>>,
) {
    val lesson = entry.lesson
    val shouldStart =
        host.state.value.lesson
            ?.id != lesson.id || host.state.value.lesson
            ?.entryState != lesson.entryState
    if (shouldStart) {
        host.dispatch {
            SessionEvent.PracticeStarted(
                lesson,
                entry.tutorConfig,
                it,
                twoLookAlgorithms = if (twoLookPractice) twoLookAlgorithms else emptyList(),
            )
        }
    }
}

/** A practice run's step card: the Objective alone, with a Hint only on request. */
internal fun practiceStepCard(
    session: SessionState,
    decision: TutorDecision,
    lesson: Lesson,
    strings: ContentStrings,
    camera: Boolean,
): StepCardContent =
    StepCardContent(
        number = 1,
        count = 1,
        goal = strings.resolve(lesson.objective),
        keep = "",
        watch = "",
        notice = null,
        moves = null,
        objectiveMet = decision.satisfied || (session.syncState != SyncState.VIRTUAL && session.objectiveMet),
        feedback = null,
        diagnosis = null,
        recoveryPrompt = null,
        showMeHow = null,
        showMeHowLabel = "",
        feedbackMove = session.revision,
        showMoveControl = false,
        hint =
            when (session.shownRung) {
                HintRung.NONE -> {
                    null
                }

                HintRung.CLUE -> {
                    strings.resolve(HintLadder.clue(lesson, 0))
                }

                HintRung.TARGET -> {
                    strings.resolve(ContentText("msg.practice.hint.target"))
                }

                HintRung.DEMONSTRATION -> {
                    null
                }
            },
        recoveryActions = emptyList(),
        guidedRecovery = null,
        assistance = null,
        isPractice = true,
        isPhysical = session.syncState != SyncState.VIRTUAL,
        objectiveMetCopy = physicalObjectiveMetCopy(session, lesson, strings, camera),
        isEndOfStage6 = lesson.isCourseFinale,
    )

/** The 2-look practice's result line, or null until the Learner's solve counts. */
@Composable
internal fun twoLookPracticeResult(
    twoLookPractice: Boolean,
    session: SessionState,
    isPhysical: Boolean,
    strings: ContentStrings,
): String? =
    if (
        twoLookPractice &&
        session.objectiveMet &&
        (if (isPhysical) session.physicalSolveConfirmed else !session.physicalSolveUnconfirmed)
    ) {
        val errors = remember(session.history, session.twoLookAlgorithms) { session.twoLookErrors }
        val qualified = session.hintsUsed == 0 && errors == 0
        strings.resolve(
            TextKey(if (qualified) "msg.lesson.two-look.qualified" else "msg.lesson.two-look.not-qualified"),
        )
    } else {
        null
    }

/** A 2-look practice on the physical cube whose met Objective still awaits the Learner's confirmation. */
internal val SessionState.isTwoLookPracticeAwaitingConfirm: Boolean
    get() =
        kind == SessionKind.PRACTICE && twoLookAlgorithms.isNotEmpty() &&
            (syncState == SyncState.PHYSICAL_PREDICTED || syncState == SyncState.PHYSICAL_VERIFIED) &&
            objectiveMet && !physicalSolveConfirmed

/** The skip-ahead check's instruction, under the top bar. */
@Composable
@NonRestartableComposable
internal fun SkipCheckInstruction(instruction: String) {
    Text(
        text = instruction,
        style = MaterialTheme.typography.bodyMedium,
        color = CubentiaTheme.tokens.inkSecondary,
        modifier =
            Modifier
                .padding(horizontal = Spacing.s4, vertical = Spacing.s2)
                .testTag("lesson:skipCheckInstruction"),
    )
}
