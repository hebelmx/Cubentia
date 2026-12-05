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
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.ui.OffMainHolder
import dev.cubentia.app.ui.placement.PlacementAcceptance
import dev.cubentia.app.ui.placement.PlacementFlowViewModel
import dev.cubentia.app.ui.placement.PlacementPhase
import dev.cubentia.app.ui.placement.PlacementScreen
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FeatureFlags
import dev.cubentia.domain.content.Stage
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.lastlayer.LastLayerMatcher
import dev.cubentia.domain.lastlayer.LastLayerMatcherResult
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.StageProgress
import dev.cubentia.domain.tutor.StageStatus

/**
 * The Placement run as the shell sees it: the flow's phase, accepted scan and accept write, whether the run was started
 * from Learn (Story 14.1, UX Flow 8), and whether its phase has left Idle since.
 */
@Stable
internal class ShellPlacementState(
    phase: State<PlacementPhase>,
    acceptedScan: State<CubeState?>,
    acceptance: State<PlacementAcceptance>,
    fromLearn: MutableState<Boolean>,
    leftIdle: MutableState<Boolean>,
) {
    val phase by phase
    val acceptedScan by acceptedScan
    val acceptance by acceptance
    var fromLearn by fromLearn
    var leftIdle by leftIdle
}

@Composable
internal fun rememberShellPlacementState(placementFlow: PlacementFlowViewModel): ShellPlacementState {
    val phase = placementFlow.phase.collectAsState()
    val acceptedScan = placementFlow.acceptedScan.collectAsState()
    val acceptance = placementFlow.acceptance.collectAsState()
    val fromLearn = rememberSaveable { mutableStateOf(false) }
    val leftIdle = rememberSaveable { mutableStateOf(false) }
    return remember(phase, acceptedScan, acceptance, fromLearn, leftIdle) {
        ShellPlacementState(phase, acceptedScan, acceptance, fromLearn, leftIdle)
    }
}

/** One Placement matcher per loaded catalog, built only once a Placement cube waits (GH #559). */
@Composable
internal fun rememberPlacementMatcher(ready: CatalogState.Ready?): OffMainHolder<LastLayerMatcher?>? =
    remember(ready) {
        ready?.let {
            OffMainHolder { (LastLayerMatcher.of(it.bundle.cases, it.bundle.algorithms) as? LastLayerMatcherResult.Built)?.matcher }
        }
    }

/** Places a waiting cube (scanned or entered) once the content is ready, building the matcher off the main thread. */
@Composable
@NonRestartableComposable
internal fun PlacementScanEvaluation(
    ready: CatalogState.Ready?,
    placementFlow: PlacementFlowViewModel,
    placement: ShellPlacementState,
    matcher: OffMainHolder<LastLayerMatcher?>?,
) {
    LaunchedEffect(ready, placement.acceptedScan, placementFlow) {
        if (ready != null && placement.acceptedScan != null) {
            val built = matcher?.get()
            placementFlow.evaluateScan(ready.bundle.stages, built)
        }
    }
}

/**
 * The run's own effects: a saved accept write navigates, a run from Learn ends, and a stale run is dropped. Returns
 * whether the run is stale. Placement is entered from Welcome or, with [recognizeOffersPlacement], from a Recognize
 * result's "Start from my cube" (Library tab): a phase or scan still set once neither is the active screen is a late
 * scan outcome (or a denial) for a flow the Learner already left, so it is dropped instead of rendering.
 */
@Composable
internal fun placementRunStale(
    placementFlow: PlacementFlowViewModel,
    placement: ShellPlacementState,
    nav: ShellNavState,
    practice: ShellPracticeState,
    entryLevel: ShellEntryLevelState,
    course: ShellCourse,
    recognizeOffersPlacement: Boolean,
): Boolean {
    // An accept write finished, possibly in a composition lost to recreation: this one navigates and onboards.
    LaunchedEffect(placement.acceptance) {
        if (placement.acceptance is PlacementAcceptance.Saved) {
            placementFlow.consumeSaved()?.let { saved ->
                placementFlow.accepted(saved.stageId)
                course.startCourse(saved.stageId.value.takeUnless { saved.faster })
                nav.scrollToTwoLook = saved.faster
            }
        }
    }
    // The skip-ahead check opened from the solved outcome's picker keeps the run underneath, for giving it up (GH #501).
    val checkOverPlacement = practice.openSkipCheck != null && entryLevel.fromPlacement
    val stale =
        !checkOverPlacement &&
            (practice.openSkipCheck != null || (nav.welcome == false && !recognizeOffersPlacement && !placement.fromLearn))
    // A Placement run from Learn ends once its phase returns to Idle after having left it.
    LaunchedEffect(placement.phase) {
        if (placement.phase != PlacementPhase.Idle) {
            placement.leftIdle = true
        } else if (placement.leftIdle) {
            placement.leftIdle = false
            placement.fromLearn = false
        }
    }
    LaunchedEffect(stale, placement.phase, placement.acceptedScan) {
        if (stale && (placement.phase != PlacementPhase.Idle || placement.acceptedScan != null)) placementFlow.reset()
    }
    return stale
}

/** The Placement scan action, offered once the content is ready and while `PLACEMENT` is enabled. */
internal fun placementScanAction(
    onPlacementScan: (() -> Unit)?,
    ready: CatalogState.Ready?,
    flags: FeatureFlags,
): (() -> Unit)? = onPlacementScan.takeIf { ready != null && flags.isEnabled(FeatureFlag.PLACEMENT) }

@Composable
@NonRestartableComposable
internal fun PlacementRoute(
    ready: CatalogState.Ready,
    host: SessionHost,
    placementFlow: PlacementFlowViewModel,
    placement: ShellPlacementState,
    entryLevel: ShellEntryLevelState,
    course: ShellCourse,
    progressEvents: List<ProgressEvent>,
    placementScan: () -> Unit,
    modifier: Modifier,
) {
    // A re-placement from Learn (GH #252): a Stage the Learner already reached, 2-look included (GH #501), opens
    // without any write. While an accept write saves, the progress the result showed decides, not the refreshed one.
    val courseStages = ready.bundle.stages
    val allStages = courseStages + ready.bundle.twoLookStages
    val shownProgress = placementFlow.shownProgress ?: progressEvents
    val reachedFromLearn: (Stage) -> Boolean = { stage ->
        // A 2-look Stage is reached only with the whole Course finished: until then Learn has no row to open and the
        // accept write still has Course Stages to skip.
        val courseFirst =
            stage in courseStages ||
                courseStages.none {
                    val status = StageProgress.status(it, courseStages, shownProgress)
                    status == StageStatus.LOCKED || status == StageStatus.IN_PROGRESS
                }
        // A Course Stage is judged as Learn shows it, with the Course list alone: a 2-look event unlocks none.
        val judgedWith = if (stage in courseStages) courseStages else allStages
        placement.fromLearn && courseFirst && StageProgress.status(stage, judgedWith, shownProgress) != StageStatus.LOCKED
    }

    fun openReached(stage: Stage) {
        placementFlow.accepted(stage.id)
        course.startCourse(stage.id.value)
    }
    PlacementScreen(
        phase = placement.phase,
        flow = placementFlow,
        strings = ready.strings,
        stages = ready.bundle.stages,
        twoLookStages = ready.bundle.twoLookStages,
        cases = ready.bundle.cases,
        onAccept = { target, faster ->
            if (placement.acceptance != PlacementAcceptance.Saving) {
                if (target == courseStages.first()) {
                    placementFlow.accepted(target.id)
                    course.startStageOne()
                } else if (reachedFromLearn(target)) {
                    openReached(target)
                } else {
                    // Runs in the view model's scope so recreating the Activity mid-write keeps the outcome.
                    placementFlow.accept(target.id, faster, shownProgress) {
                        host.placeFromScan(target.id, if (target in courseStages) courseStages else courseStages + target)
                    }
                }
            }
        },
        onScanAgain = {
            placementFlow.clearSaveFailure()
            placementScan()
        },
        modifier = modifier,
        accepting = placement.acceptance == PlacementAcceptance.Saving,
        saveFailed = placement.acceptance == PlacementAcceptance.Failed,
        reached = reachedFromLearn,
        onOpen = ::openReached,
        onCanAlreadySolve = entryLevel::openFromPlacement,
    )
}
