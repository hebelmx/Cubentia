package dev.cubentia.app.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.scan.QuickCheckCapture
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.ui.solve.ResolveState
import dev.cubentia.app.ui.solve.SegmentLabels
import dev.cubentia.app.ui.solve.SolutionStyleViewModel
import dev.cubentia.app.ui.solve.SolveFlowViewModel
import dev.cubentia.app.ui.solve.SolvePhase
import dev.cubentia.app.ui.solve.SolvePlaybackScreen
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.application.session.AttemptRecord
import dev.cubentia.application.session.CubeMode
import dev.cubentia.application.session.Effect
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionState
import dev.cubentia.domain.content.Algorithm
import dev.cubentia.domain.content.AlgorithmId
import dev.cubentia.domain.content.AlgorithmStatus
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.playback.AlgorithmPractice
import dev.cubentia.domain.playback.AlgorithmPracticeResult
import dev.cubentia.domain.recognition.PhysicalObservation
import dev.cubentia.domain.tutor.ProgressEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the Solve tab does with a solved cube: opens Solution Playback on it. */
@Composable
internal fun solveOnSolvedAction(
    ready: CatalogState.Ready?,
    host: SessionHost,
    solveFlow: SolveFlowViewModel,
    solutionStyles: SolutionStyleViewModel,
    practiceState: ShellPracticeState,
): suspend (CubeState, List<FaceTurn>) -> Unit =
    { state, moves ->
        if (ready != null) {
            val scanned = solveFlow.isAcceptedScan()
            val colors = if (scanned) solveFlow.acceptedScanColors() else null
            // A new playback opens on *Shortest* (Story 15.3).
            practiceState.practiceAlgorithm = null
            solutionStyles.opened(state, moves, scanned)
            host.dispatch(colors) { SessionEvent.SolvePlaybackStarted(state, moves, it, ready.bundle.tutorConfig, scanned) }
        }
    }

/** The SOLVE_PLAYBACK session as a full-screen task flow: Solution Playback, or the practice of an Algorithm. */
@Composable
@NonRestartableComposable
internal fun SolvePlaybackRoute(
    ready: CatalogState.Ready,
    session: SessionState,
    host: SessionHost,
    scope: CoroutineScope,
    solveFlow: SolveFlowViewModel,
    solvePhase: SolvePhase,
    solutionStyles: SolutionStyleViewModel,
    algorithmStatuses: Map<AlgorithmId, AlgorithmStatus>,
    progressEvents: List<ProgressEvent>,
    attemptRecords: List<AttemptRecord>,
    quickCheck: QuickCheckCapture?,
    nav: ShellNavState,
    practiceState: ShellPracticeState,
    startPractice: suspend (Algorithm, Boolean) -> Unit,
    modifier: Modifier,
) {
    // No virtual playback shows while a practice is still switching to the real cube (GH #503).
    if (practiceState.practiceStarting) {
        Box(modifier.fillMaxSize().background(CubentiaTheme.tokens.surfaceBase).testTag("practice:starting"))
        return
    }
    val practiced = ready.bundle.algorithms.firstOrNull { it.id.value == practiceState.practiceAlgorithm }
    // Whichever variant of the marked Algorithm the session plays (from the set-up or the Case): an *Again* restart
    // need not be in step with the marker.
    val practice =
        remember(practiced) {
            practiced?.let { algorithm ->
                listOf(true, false).mapNotNull { (AlgorithmPractice.of(algorithm, it) as? AlgorithmPracticeResult.Ready)?.practice }
            } ?: emptyList()
        }.firstOrNull { it.moves == session.solution }
    val practiceCase = practice?.let { ready.bundle.cases.firstOrNull { it.id == practiced?.caseId } }
    // AD-20: the practice's segments name what is practiced, *Set-up* then *Algorithm*.
    val practiceSegments =
        remember(practice) {
            practice?.let {
                val algorithmLabel =
                    dev.cubentia.domain.text
                        .Text("msg.practice.segment.algorithm")
                if (it.algorithmStart > 0) {
                    SegmentLabels(
                        it.moves,
                        listOf(it.algorithmStart, it.moves.size),
                        listOf(
                            dev.cubentia.domain.text
                                .Text("msg.practice.segment.set-up"),
                            algorithmLabel,
                        ),
                    )
                } else {
                    SegmentLabels(it.moves, listOf(it.moves.size), listOf(algorithmLabel))
                }
            }
        }
    LaunchedEffect(session.revision) { solutionStyles.sessionMoved(session.revision, session.expected) }
    val styles by solutionStyles.state.collectAsState()
    val suggested =
        remember(ready, progressEvents, attemptRecords) {
            dev.cubentia.app.ui.solve
                .suggestedStyle(ready.bundle, progressEvents, attemptRecords)
        }
    val segmentLabels =
        remember(ready, styles.segments) {
            dev.cubentia.app.ui.solve
                .segmentLabels(styles.segments, ready.bundle)
        }
    // Restarts the same SOLVE_PLAYBACK at step 1 on [moves] from the input, still following on the real cube (AD-3).
    val restartPlayback: suspend (List<Move>) -> Unit = { moves ->
        val input = solutionStyles.input
        val before = host.state.value
        if (input != null && before.kind == SessionKind.SOLVE_PLAYBACK) {
            val scanned = solutionStyles.fromAcceptedScan
            val colors = if (scanned) host.runScanColors() else null
            host.dispatch(colors) {
                SessionEvent.SolvePlaybackStarted(input, moves, it, ready.bundle.tutorConfig, scanned, restyle = true)
            }
            // A physical restyle of the same cube is already physical, so this changes nothing there.
            if (before.isPhysical) host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
        }
    }
    // A practice run is keyed by its counter, so *Again* (the same Moves) starts a fresh playback at step 1.
    key(if (practice != null) practiceState.practiceRun else -1) {
        SolvePlaybackScreen(
            title = practiceCase?.let { ready.strings.resolve(it.name) },
            // Story 14.2 AC1: a practice opens on the 2D net, whatever the saved view.
            opensOnNet = practice != null,
            onAgain = practiced?.takeIf { practice != null }?.let { algorithm -> { scope.launch { startPractice(algorithm, true) } } },
            styles = styles.takeIf { practice == null },
            suggestedStyle = suggested,
            // The real cube has left the start (after *Done*): the style changes only back at step 1.
            styleLocked = solutionStyles.input?.let { session.expected != it } ?: false,
            // Back reaches the start only through a physical history that began there.
            stepOneReachable = session.isPhysical && session.entry == solutionStyles.input,
            onChooseStyle = { style ->
                solutionStyles.choose(
                    style,
                    ready.bundle,
                    algorithmStatuses,
                    { host.state.value.revision },
                    { host.state.value.expected },
                    { effect -> host.dispatch { SessionEvent.MethodSolveDiscarded(effect.effectId, effect.revision, it) } },
                    restartPlayback,
                    // A built style loads only once a pending Quick Check is answered or cancelled (GH #557).
                    captureSettled = { host.state.first { it.pendingQuickCheck == null } },
                )
            },
            segments = practiceSegments ?: segmentLabels,
            quickCheck = quickCheck,
            requestQuickCheck = { full ->
                if (host.state.value.pendingQuickCheck == null) {
                    host
                        .dispatch {
                            SessionEvent.QuickCheckRequested(at = it, fullScan = full)
                        }.effects
                        .filterIsInstance<Effect.QuickCheck>()
                        .forEach { quickCheck?.start(it) }
                }
            },
            session = session,
            strings = ready.strings,
            onEvent = { event -> scope.launch { host.dispatch { event } } },
            resolve = ResolveState(solvePhase is SolvePhase.Solving, (solvePhase as? SolvePhase.Editing)?.error),
            onUseMyCube = {
                // Re-solves the observed cube off the main thread (the Solve tab's path) and restarts playback from it, still
                // following on the real cube; a result is dropped when the session moved on meanwhile (AD-3 revision echo).
                val from = host.state.value
                val observed = (from.observed as? PhysicalObservation.Full)?.state
                if (from.canResolveObserved && observed != null) {
                    solveFlow.confirm(observed) { state, moves ->
                        val now = host.state.value
                        if (now.revision == from.revision && now.canResolveObserved) {
                            // The re-solved session is a plain Solution Playback, no longer a practice (Story 14.2).
                            practiceState.practiceAlgorithm = null
                            solutionStyles.opened(state, moves, true)
                            host.dispatch { SessionEvent.SolvePlaybackStarted(state, moves, it, ready.bundle.tutorConfig, true) }
                            host.dispatch { SessionEvent.ModeSwitched(CubeMode.PHYSICAL, it) }
                        }
                    }
                    if (observed.isSolved) {
                        solutionStyles.left()
                        scope.launch {
                            host.endSolve(ready.bundle)
                            practiceState.practiceAlgorithm = null
                            nav.tab = Tab.SOLVE
                        }
                    }
                }
            },
            onClose = {
                solutionStyles.left()
                // A practice returns to the same Algorithm detail on the Library tab (UX-DR22), Solution Playback to Solve.
                val practicedId = practiced?.id?.value?.takeIf { practice != null }
                scope.launch {
                    host.endSolve(ready.bundle)
                    if (practicedId != null) {
                        practiceState.practiceAlgorithm = null
                        nav.openAlgorithm = practicedId
                        nav.tab = Tab.LIBRARY
                    } else {
                        nav.tab = Tab.SOLVE
                    }
                }
            },
            onLearn = {
                solutionStyles.left()
                scope.launch {
                    host.endSolve(ready.bundle)
                    practiceState.practiceAlgorithm = null
                    nav.tab = Tab.LEARN
                }
            },
            modifier = modifier,
        )
    }
}
