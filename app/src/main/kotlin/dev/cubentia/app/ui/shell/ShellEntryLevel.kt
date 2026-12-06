package dev.cubentia.app.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.preferences.PreferenceStore
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.ui.placement.EntryLevelWrite
import dev.cubentia.app.ui.placement.PlacementFlowViewModel
import dev.cubentia.app.ui.placement.PlacementPhase
import dev.cubentia.app.ui.recognize.RecognizeFlowViewModel
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FeatureFlags
import dev.cubentia.application.port.showsBeta
import dev.cubentia.application.preference.Preference
import dev.cubentia.application.session.AttemptRecord
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.usecase.ChooseEntryLevel
import dev.cubentia.application.usecase.EntryLevel
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.tutor.ProgressEvent

/** The `from` values of the entry-level picker: who opened it. */
private const val FROM_WELCOME = "welcome"
private const val FROM_LEARN = "learn"
private const val FROM_PLACEMENT = "placement"

/**
 * The entry-level picker (Story 14.1, UX Flow 8): its caller ("welcome", "learn", or "placement" for Placement's solved
 * outcome, GH #324, which keeps the Placement Result phase underneath so Back shows it again), the Learn *Find my place*
 * sheet, and the entry-level write.
 */
@Stable
internal class ShellEntryLevelState(
    from: MutableState<String?>,
    findMyPlace: MutableState<Boolean>,
    write: State<EntryLevelWrite>,
    failed: MutableState<Boolean>,
) {
    var from by from
        private set
    var findMyPlace by findMyPlace
    val write by write
    var failed by failed

    val saving get() = write == EntryLevelWrite.Saving || write is EntryLevelWrite.Saved
    val fromLearn get() = from == FROM_LEARN
    val fromPlacement get() = from == FROM_PLACEMENT

    fun openFromWelcome() = open(FROM_WELCOME)

    fun openFromLearn() = open(FROM_LEARN)

    fun openFromPlacement() = open(FROM_PLACEMENT)

    private fun open(caller: String) {
        failed = false
        from = caller
    }

    fun close() {
        from = null
    }
}

@Composable
internal fun rememberShellEntryLevelState(placementFlow: PlacementFlowViewModel): ShellEntryLevelState {
    val from = rememberSaveable { mutableStateOf<String?>(null) }
    val findMyPlace = rememberSaveable { mutableStateOf(false) }
    val write = placementFlow.entryLevelWrite.collectAsState()
    val failed = rememberSaveable { mutableStateOf(false) }
    return remember(from, findMyPlace, write, failed) { ShellEntryLevelState(from, findMyPlace, write, failed) }
}

/** The ways into the Course from Welcome, the entry-level picker, Placement and the whole-Course check. */
@Stable
internal class ShellCourse(
    private val ready: CatalogState.Ready?,
    private val host: SessionHost,
    private val preferenceStore: PreferenceStore,
    private val placementFlow: PlacementFlowViewModel,
    private val recognizeFlow: RecognizeFlowViewModel,
    private val nav: ShellNavState,
    private val entryLevel: ShellEntryLevelState,
    private val placement: ShellPlacementState,
) {
    fun startCourse(stage: String?) {
        preferenceStore.update(Preference.Onboarded(true))
        nav.welcome = false
        nav.tab = Tab.LEARN
        nav.selectedStage = stage
        placementFlow.reset()
        recognizeFlow.reset()
        entryLevel.close()
        entryLevel.failed = false
        placement.fromLearn = false
    }

    fun startStageOne() {
        startCourse(
            ready
                ?.bundle
                ?.stages
                ?.firstOrNull()
                ?.id
                ?.value ?: "stage-01-fundamentals",
        )
    }

    /**
     * Records the chosen entry level (Story 14.1) in the view model's scope, so recreating the Activity mid-write keeps
     * the outcome; navigation follows only once the write succeeded.
     */
    fun chooseEntryLevel(level: EntryLevel) {
        val bundle = ready?.bundle ?: return
        if (placementFlow.entryLevelWrite.value != EntryLevelWrite.Idle) return
        entryLevel.failed = false
        placementFlow.chooseEntryLevel(level) {
            host.chooseEntryLevel(level, bundle.stages, bundle.twoLookStages, bundle.tutorConfig.mastery)
        }
    }

    /**
     * Giving up the whole-Course check returns to where its picker was: Learn's picker stays (with no abandon line on
     * it), Placement's solved outcome shows again from its surviving phase (GH #501), Welcome gets its abandon line.
     */
    fun giveUpCourseCheck() {
        if (entryLevel.fromLearn) return
        if (!entryLevel.fromPlacement) nav.welcomeAbandoned = true
        entryLevel.close()
    }

    /**
     * Ends the open skip-ahead check, recording the [passed] Stages if any, in the view model's scope (GH #556): the
     * Lesson it replaced reopens, and a pass that could not be saved is offered again.
     */
    fun endCheck(passed: List<StageId> = emptyList()) {
        val bundle = ready?.bundle
        placementFlow.endCheck(passed) {
            if (bundle != null) {
                host.endCheck(bundle, passed)
            } else {
                host.endSession()
                true
            }
        }
    }

    fun courseCheckPassed() {
        entryLevel.close()
        // Passing ends a Placement run kept under the check (GH #501), so its outcome does not show again.
        placementFlow.reset()
        placement.fromLearn = false
        nav.welcome = false
        nav.welcomeAbandoned = false
        nav.tab = Tab.LEARN
        nav.selectedStage = null
    }
}

@Composable
internal fun rememberShellCourse(
    ready: CatalogState.Ready?,
    host: SessionHost,
    preferenceStore: PreferenceStore,
    placementFlow: PlacementFlowViewModel,
    recognizeFlow: RecognizeFlowViewModel,
    nav: ShellNavState,
    entryLevel: ShellEntryLevelState,
    placement: ShellPlacementState,
): ShellCourse =
    remember(ready, host, preferenceStore, placementFlow, recognizeFlow, nav, entryLevel, placement) {
        ShellCourse(ready, host, preferenceStore, placementFlow, recognizeFlow, nav, entryLevel, placement)
    }

/** An entry-level write finished, possibly started in a composition lost to recreation. */
@Composable
@NonRestartableComposable
internal fun EntryLevelWriteEffect(
    placementFlow: PlacementFlowViewModel,
    nav: ShellNavState,
    entryLevel: ShellEntryLevelState,
    course: ShellCourse,
) {
    LaunchedEffect(entryLevel.write) {
        when (val write = placementFlow.consumeEntryLevelWrite()) {
            is EntryLevelWrite.Saved -> {
                nav.welcomeAbandoned = false
                course.startCourse(null)
                // Levels 1 and 2 land on the Learn Stage list (level 2 at *Faster last layer*); 2-look opens the OLL Library.
                nav.scrollToTwoLook = write.level == EntryLevel.BEGINNER_METHOD
                if (write.level == EntryLevel.TWO_LOOK) nav.openTwoLookLibrary()
            }

            EntryLevelWrite.Failed -> {
                entryLevel.failed = true
            }

            else -> {}
        }
    }
}

/**
 * Whether the picker was opened from Placement's solved outcome and has outlived its Placement phase, which happens only
 * across process death: its caller is then dropped (GH #501).
 */
@Composable
internal fun entryLevelOrphaned(
    entryLevel: ShellEntryLevelState,
    placementPhase: PlacementPhase,
): Boolean {
    val orphaned = entryLevel.fromPlacement && placementPhase == PlacementPhase.Idle
    LaunchedEffect(orphaned) { if (orphaned) entryLevel.close() }
    return orphaned
}

@Composable
@NonRestartableComposable
internal fun EntryLevelRoute(
    ready: CatalogState.Ready,
    placementFlow: PlacementFlowViewModel,
    entryLevel: ShellEntryLevelState,
    placement: ShellPlacementState,
    practice: ShellPracticeState,
    course: ShellCourse,
    placementScan: (() -> Unit)?,
    flags: FeatureFlags,
    session: SessionState,
    progressEvents: List<ProgressEvent>,
    attemptRecords: List<AttemptRecord>,
    modifier: Modifier,
) {
    val fromLearn = entryLevel.fromLearn
    EntryLevelScreen(
        strings = ready.strings,
        onChoose = course::chooseEntryLevel,
        onCheck = {
            entryLevel.failed = false
            practice.openCheck(COURSE_CHECK)
        },
        onBack = {
            if (placementFlow.entryLevelWrite.value == EntryLevelWrite.Idle) {
                entryLevel.close()
                entryLevel.failed = false
            }
        },
        onScan =
            placementScan?.let { scan ->
                {
                    entryLevel.failed = false
                    if (entryLevel.fromPlacement) {
                        // Opened from Placement's solved outcome: leave the picker so the new scan's result shows;
                        // the run keeps its own Welcome/Learn origin.
                        entryLevel.close()
                    } else {
                        placement.fromLearn = fromLearn
                    }
                    scan()
                }
            },
        scanBeta = flags.showsBeta(FeatureFlag.PLACEMENT),
        // Also for the picker opened from the solved outcome of a Learn re-placement (12.18 pass 3).
        scanKeepsProgress = fromLearn || (entryLevel.fromPlacement && placement.fromLearn),
        checkEndsLesson = checkEndsLesson(session),
        checkEndsPractice = checkEndsPractice(session),
        levelsEndingLesson = levelsEndingLesson(ready, session, progressEvents, attemptRecords),
        saving = entryLevel.saving,
        saveFailed = entryLevel.failed,
        modifier = modifier,
    )
}

/** The line under a skip-ahead check that cannot restore what it replaces (GH #503, GH #556); null when it can. */
internal fun checkEndsKey(session: SessionState): String? =
    when {
        checkEndsLesson(session) -> "msg.entry-level.check-ends-lesson"
        checkEndsPractice(session) -> "msg.entry-level.check-ends-practice"
        else -> null
    }

/** A check restores a Course Lesson from its Checkpoint; a 2-look Lesson (GH #503) has none. */
private fun checkEndsLesson(session: SessionState) = session.kind == SessionKind.TWO_LOOK

private fun checkEndsPractice(session: SessionState) = session.kind == SessionKind.PRACTICE && !session.objectiveMet

/** The entry levels that would end the live Course or 2-look Lesson by skipping its Stage (GH #556). */
private fun levelsEndingLesson(
    ready: CatalogState.Ready,
    session: SessionState,
    progressEvents: List<ProgressEvent>,
    attemptRecords: List<AttemptRecord>,
): Set<EntryLevel> {
    val stage = session.lesson?.stageId?.takeIf { session.kind?.isTaught == true } ?: return emptySet()
    val bundle = ready.bundle
    return EntryLevel.entries.filterTo(mutableSetOf()) {
        stage in
            ChooseEntryLevel.wouldSkip(
                it,
                bundle.stages,
                bundle.twoLookStages,
                progressEvents,
                attemptRecords,
                bundle.tutorConfig.mastery,
            )
    }
}

/** The Learn *Find my place* sheet. */
@Composable
@NonRestartableComposable
internal fun ShellFindMyPlace(
    ready: CatalogState.Ready,
    entryLevel: ShellEntryLevelState,
    placement: ShellPlacementState,
    placementScan: (() -> Unit)?,
    flags: FeatureFlags,
) {
    FindMyPlaceSheet(
        strings = ready.strings,
        onChooseLevel = entryLevel::openFromLearn,
        onDismiss = { entryLevel.findMyPlace = false },
        onScan =
            placementScan?.let { scan ->
                {
                    placement.fromLearn = true
                    scan()
                }
            },
        scanBeta = flags.showsBeta(FeatureFlag.PLACEMENT),
    )
}
