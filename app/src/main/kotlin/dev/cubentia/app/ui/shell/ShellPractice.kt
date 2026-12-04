package dev.cubentia.app.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.cubentia.app.R
import dev.cubentia.app.content.CatalogEntry
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.content.twoLookMoves
import dev.cubentia.app.random.KotlinRandomSource
import dev.cubentia.app.scan.QuickCheckCapture
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.solver.SolveDeadline
import dev.cubentia.app.ui.lesson.LessonScreen
import dev.cubentia.app.ui.solve.SolutionStyleViewModel
import dev.cubentia.application.port.FlagLevel
import dev.cubentia.application.session.CubeMode
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.usecase.PlanRecovery
import dev.cubentia.application.usecase.StagePractice
import dev.cubentia.application.usecase.TwoLookPractice
import dev.cubentia.domain.content.Algorithm
import dev.cubentia.domain.content.Lesson
import dev.cubentia.domain.content.Stage
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.playback.AlgorithmPractice
import dev.cubentia.domain.playback.AlgorithmPracticeResult
import dev.cubentia.domain.tutor.TwoLookMastery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The `openPractice` key of the LL practice (Story 9.8); any other key is a Stage id. */
private const val TWO_LOOK_PRACTICE = "two-look-practice"

/** The `openSkipCheck` key of the whole-Course check; any other key is a Stage id. */
internal const val COURSE_CHECK = "course"

/** The practices and skip-ahead checks the shell has open. All of it survives recreation but [practiceStarting]. */
@Stable
internal class ShellPracticeState(
    practiceAlgorithm: MutableState<String?>,
    practiceRun: MutableIntState,
    practiceStarting: MutableState<Boolean>,
    openPractice: MutableState<String?>,
    practiceEpoch: MutableIntState,
    twoLookScramble: MutableState<String?>,
    openSkipCheck: MutableState<String?>,
    skipCheckEpoch: MutableIntState,
    practiceScramble: MutableState<String?>,
    skipCheckScramble: MutableState<String?>,
) {
    /**
     * The Algorithm practice marker (Story 14.2): which Algorithm the SOLVE_PLAYBACK session practices (from the set-up
     * or the Case, whichever the session plays). UI navigation state only (AD-3, AD-20): ignored unless its Moves are
     * the session's.
     */
    var practiceAlgorithm by practiceAlgorithm

    /** A run counter, so *Again* rebuilds playback. */
    var practiceRun by practiceRun

    /** True between a practice's start and its switch to Physical-cube Mode; not saved, so recreation never holds. */
    var practiceStarting by practiceStarting
    var openPractice by openPractice
    var practiceEpoch by practiceEpoch

    /** The LL practice's generated scramble, saved so recreation keeps the attempt; replaced only on a new practice. */
    var twoLookScramble by twoLookScramble
    var openSkipCheck by openSkipCheck
    var skipCheckEpoch by skipCheckEpoch

    /**
     * The Stage practice's and skip-ahead check's generated scrambles, saved so recreation keeps the attempt (and a
     * reached milestone); a new practice or check bumps its epoch, which resets the saved scramble and deals a new one.
     */
    var practiceScramble by practiceScramble
    var skipCheckScramble by skipCheckScramble

    val isTwoLookPractice get() = openPractice == TWO_LOOK_PRACTICE

    fun openStagePractice(stageId: StageId) {
        openPractice = stageId.value
        practiceEpoch++
    }

    /** Opens the LL practice at [scramble]; without one a fresh scramble is dealt. */
    fun openTwoLookPractice(scramble: String?) {
        twoLookScramble = scramble
        openPractice = TWO_LOOK_PRACTICE
        practiceEpoch++
    }

    fun openTwoLookPractice(ready: CatalogState.Ready?) = openTwoLookPractice(ready?.let { newTwoLookPractice(it).entryState })

    /** A new scramble for what the finished Lesson of [stage] teaches. */
    fun practiceAfterLesson(
        ready: CatalogState.Ready,
        stage: Stage,
    ) {
        if (stage in ready.bundle.twoLookStages) {
            openTwoLookPractice(ready)
        } else {
            openStagePractice(if (stage.id != StagePractice.STAGE_1_ID) stage.id else StageId("stage-07-independent-practice"))
        }
    }

    /** Opens the skip-ahead check [key]: a Stage id, or [COURSE_CHECK]. */
    fun openCheck(key: String) {
        openSkipCheck = key
        skipCheckEpoch++
    }

    fun closePractice(
        scope: CoroutineScope,
        host: SessionHost,
    ) {
        openPractice = null
        scope.launch { host.endSession() }
    }
}

@Composable
internal fun rememberShellPracticeState(): ShellPracticeState {
    val practiceAlgorithm = rememberSaveable { mutableStateOf<String?>(null) }
    val practiceRun = rememberSaveable { mutableIntStateOf(0) }
    val practiceStarting = remember { mutableStateOf(false) }
    val openPractice = rememberSaveable { mutableStateOf<String?>(null) }
    val practiceEpoch = rememberSaveable { mutableIntStateOf(0) }
    val twoLookScramble = rememberSaveable { mutableStateOf<String?>(null) }
    val openSkipCheck = rememberSaveable { mutableStateOf<String?>(null) }
    val skipCheckEpoch = rememberSaveable { mutableIntStateOf(0) }
    val practiceScramble =
        rememberSaveable(openPractice.value, practiceEpoch.intValue) { mutableStateOf<String?>(null) }
    val skipCheckScramble =
        rememberSaveable(openSkipCheck.value, skipCheckEpoch.intValue) { mutableStateOf<String?>(null) }
    // A new holder with each new scramble state.
    return remember(practiceScramble, skipCheckScramble) {
        ShellPracticeState(
            practiceAlgorithm,
            practiceRun,
            practiceStarting,
            openPractice,
            practiceEpoch,
            twoLookScramble,
            openSkipCheck,
            skipCheckEpoch,
            practiceScramble,
            skipCheckScramble,
        )
    }
}

/**
 * Starts practicing an Algorithm on the real cube (Story 14.2, UX Flow 11): a SOLVE_PLAYBACK session over the set-up and
 * the Algorithm (or the Algorithm only), switched to Physical-cube Mode (AD-3). The run counter moves once the session
 * is physical, so *Again* builds a fresh playback at step 1 rather than reusing the one at its end.
 */
@Composable
internal fun algorithmPracticeStart(
    ready: CatalogState.Ready?,
    host: SessionHost,
    solutionStyles: SolutionStyleViewModel,
    practiceState: ShellPracticeState,
): suspend (Algorithm, Boolean) -> Unit =
    { algorithm, fromSetUp ->
        val practice = (AlgorithmPractice.of(algorithm, fromSetUp) as? AlgorithmPracticeResult.Ready)?.practice
        if (ready != null && practice != null) {
            solutionStyles.left()
            practiceState.practiceAlgorithm = algorithm.id.value
            practiceState.practiceStarting = true
            try {
                host.dispatch { SessionEvent.SolvePlaybackStarted(practice.start, practice.moves, it, ready.bundle.tutorConfig) }
                host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
                practiceState.practiceRun++
            } finally {
                practiceState.practiceStarting = false
            }
        }
    }

@Composable
internal fun rememberTwoLookMoves(ready: CatalogState.Ready?): List<List<Move>> =
    remember(ready) { ready?.bundle?.twoLookMoves().orEmpty() }

/** The open Stage practice or LL practice as a Lesson, or null when none is open or the content is not ready. */
@Composable
internal fun rememberPracticeEntry(
    ready: CatalogState.Ready?,
    practice: ShellPracticeState,
    stagePractice: StagePractice,
): CatalogEntry? =
    remember(practice.openPractice, practice.practiceEpoch, ready, practice.twoLookScramble) {
        val stageId = practice.openPractice?.let(::StageId)
        val stage = stageId?.takeIf { it != StagePractice.STAGE_1_ID }?.let { id -> ready?.bundle?.stages?.firstOrNull { it.id == id } }
        if (practice.openPractice == TWO_LOOK_PRACTICE && ready != null) {
            val lesson =
                practice.twoLookScramble?.let(TwoLookPractice::lessonAt)
                    ?: newTwoLookPractice(ready).also { practice.twoLookScramble = it.entryState }
            twoLookEntry(lesson, ready)
        } else if (stageId != null && stage != null && ready != null) {
            val lesson = stagePractice(stageId).keepingScramble(practice.practiceScramble) { practice.practiceScramble = it }
            CatalogEntry(lesson, stage, ready.bundle.tutorConfig)
        } else {
            null
        }
    }

@Composable
@NonRestartableComposable
internal fun PracticeLessonRoute(
    ready: CatalogState.Ready,
    entry: CatalogEntry,
    twoLookMoves: List<List<Move>>,
    host: SessionHost,
    scope: CoroutineScope,
    nav: ShellNavState,
    practice: ShellPracticeState,
    quickCheck: QuickCheckCapture?,
    solveDeadline: SolveDeadline,
    modifier: Modifier,
) {
    LessonScreen(
        quickCheck = quickCheck,
        planRecovery = remember(solveDeadline) { PlanRecovery(deadlineMillis = solveDeadline.millis) },
        host = host,
        entry = entry,
        strings = ready.strings,
        modes = emptyList(),
        onClose = { practice.closePractice(scope, host) },
        modifier = modifier,
        adaptiveAssistance = FlagLevel.OFF,
        onPracticeNewScramble = {
            if (practice.isTwoLookPractice) practice.twoLookScramble = newTwoLookPractice(ready).entryState
            practice.openStagePractice(entry.stage.id)
        },
        twoLookStages = ready.bundle.twoLookStages,
        stages = ready.bundle.stages,
        onNextStage = { nextStageId ->
            scope.launch { host.endSession() }
            nav.openLesson = null
            practice.openPractice = null
            nav.selectedStage = nextStageId.value
            nav.tab = Tab.LEARN
        },
        isPractice = true,
        twoLookPractice = practice.isTwoLookPractice,
        twoLookAlgorithms = twoLookMoves,
    )
}

/** The open skip-ahead check as a Lesson, or null when none is open or the content is not ready. */
@Composable
internal fun rememberSkipCheckEntry(
    ready: CatalogState.Ready?,
    practice: ShellPracticeState,
    stagePractice: StagePractice,
): CatalogEntry? {
    return remember(practice.openSkipCheck, practice.skipCheckEpoch, ready) {
        val key = practice.openSkipCheck
        if (key == null || ready == null) {
            null
        } else if (key == COURSE_CHECK) {
            val lesson =
                stagePractice.courseSkipCheckLesson().keepingSkipCheckScramble(practice)
            val stage = ready.bundle.stages.lastOrNull() ?: return@remember null
            CatalogEntry(lesson, stage, ready.bundle.tutorConfig)
        } else {
            val stageId = StageId(key)
            val stage = ready.bundle.stages.firstOrNull { it.id == stageId }
            if (stage != null) {
                val lesson =
                    stagePractice.skipCheckLesson(stageId).keepingSkipCheckScramble(practice)
                CatalogEntry(lesson, stage, ready.bundle.tutorConfig)
            } else {
                null
            }
        }
    }
}

@Composable
@NonRestartableComposable
internal fun SkipCheckRoute(
    ready: CatalogState.Ready,
    entry: CatalogEntry,
    host: SessionHost,
    scope: CoroutineScope,
    nav: ShellNavState,
    practice: ShellPracticeState,
    course: ShellCourse,
    quickCheck: QuickCheckCapture?,
    solveDeadline: SolveDeadline,
    modifier: Modifier,
) {
    LessonScreen(
        quickCheck = quickCheck,
        planRecovery = remember(solveDeadline) { PlanRecovery(deadlineMillis = solveDeadline.millis) },
        host = host,
        entry = entry,
        strings = ready.strings,
        modes = emptyList(),
        onClose = {
            val isCourse = practice.openSkipCheck == COURSE_CHECK
            val stageId = practice.openSkipCheck
            val wasSatisfied =
                host.state.value.decision
                    ?.satisfied == true
            practice.openSkipCheck = null
            scope.launch { if (isCourse) host.endCheck(ready.bundle) else host.endSession() }
            if (!wasSatisfied) {
                if (isCourse) {
                    course.giveUpCourseCheck()
                } else if (stageId != null) {
                    nav.stageAbandoned = stageId
                }
            }
        },
        modifier = modifier,
        adaptiveAssistance = FlagLevel.OFF,
        twoLookStages = ready.bundle.twoLookStages,
        stages = ready.bundle.stages,
        isSkipCheck = true,
        skipCheckInstruction = stringResource(R.string.skip_check_instruction),
        onSkipCheckPassed = {
            val isCourse = practice.openSkipCheck == COURSE_CHECK
            val currentStageId = practice.openSkipCheck?.let(::StageId)
            practice.openSkipCheck = null
            if (isCourse) {
                course.courseCheckPassed()
                scope.launch { host.endCheck(ready.bundle, ready.bundle.stages.map { it.id }) }
            } else if (currentStageId != null) {
                nav.stageAbandoned = null
                val stageIndex = ready.bundle.stages.indexOfFirst { it.id == currentStageId }
                if (stageIndex >= 0) {
                    val nextStage = ready.bundle.stages.getOrNull(stageIndex + 1)
                    nav.selectedStage = nextStage?.id?.value
                }
                scope.launch {
                    host.endSession()
                    host.passSkipCheck(listOf(currentStageId), ready.bundle.stages)
                }
            }
        },
    )
}

/** Back out of the open skip-ahead check: ends it and notes it as given up. */
internal fun leaveSkipCheckByBack(
    ready: CatalogState.Ready?,
    host: SessionHost,
    scope: CoroutineScope,
    nav: ShellNavState,
    practice: ShellPracticeState,
    course: ShellCourse,
) {
    val isCourse = practice.openSkipCheck == COURSE_CHECK
    val stageId = practice.openSkipCheck
    practice.openSkipCheck = null
    scope.launch {
        val bundle = ready?.bundle
        if (isCourse && bundle != null) host.endCheck(bundle) else host.endSession()
    }
    if (isCourse) {
        course.giveUpCourseCheck()
    } else if (stageId != null) {
        nav.stageAbandoned = stageId
    }
}

/**
 * This generated practice or skip-check Lesson at the [saved] scramble when there is one, so recreation rebuilds the
 * same attempt; otherwise this Lesson as dealt, its scramble handed to [save] (Story 12.2 AC3).
 */
private fun Lesson.keepingScramble(
    saved: String?,
    save: (String) -> Unit,
): Lesson = if (saved != null) copy(entryState = saved) else also { save(it.entryState) }

private fun Lesson.keepingSkipCheckScramble(practice: ShellPracticeState): Lesson =
    keepingScramble(practice.skipCheckScramble) { practice.skipCheckScramble = it }

/** A fresh LL practice scramble over every bundled Algorithm (Story 9.8). */
private fun newTwoLookPractice(ready: CatalogState.Ready): Lesson =
    TwoLookPractice(KotlinRandomSource()).lesson(
        ready.bundle.algorithms.map {
            (
                Notation
                    .parse(it.notation) as NotationResult.Parsed
            ).moves
        },
    )

/** The *Continue* entry for an unfinished LL practice, live or restored on cold start (AD-10). */
internal fun twoLookPracticeContinue(
    session: SessionState,
    ready: CatalogState.Ready?,
): CatalogEntry? {
    val lesson = session.lesson?.takeIf { it.id == TwoLookMastery.PRACTICE_ID } ?: return null
    if (session.kind != SessionKind.PRACTICE || session.objectiveMet || ready == null) return null
    return twoLookEntry(lesson, ready)
}

private fun twoLookEntry(
    lesson: Lesson,
    ready: CatalogState.Ready,
): CatalogEntry =
    CatalogEntry(
        lesson,
        Stage(
            lesson.stageId,
            dev.cubentia.domain.content
                .TextKey("stage.two-look-practice.title"),
            listOf(lesson),
        ),
        ready.bundle.tutorConfig,
    )
