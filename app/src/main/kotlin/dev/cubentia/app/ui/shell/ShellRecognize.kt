package dev.cubentia.app.ui.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.ui.recognize.RecognizeCaseHolder
import dev.cubentia.app.ui.recognize.RecognizeFlowViewModel
import dev.cubentia.app.ui.recognize.RecognizePhase
import dev.cubentia.app.ui.recognize.RecognizeScreen
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FeatureFlags
import dev.cubentia.application.port.showsBeta
import dev.cubentia.application.usecase.RecognizeCase
import dev.cubentia.domain.content.AlgorithmId

/** Case recognition as the shell sees it: the flow's phase and waiting input, and the scan while `CASE_RECOGNITION` is on. */
@Stable
internal class ShellRecognizeState(
    phase: State<RecognizePhase>,
    pending: State<Boolean>,
    val scan: ((Int) -> Unit)?,
) {
    val phase by phase
    val pending by pending

    /** The Library tab's entry: a recognition starting at two sides. */
    val scanFromLibrary: (() -> Unit)? = scan?.let { start -> { start(2) } }
}

@Composable
internal fun rememberShellRecognizeState(
    recognizeFlow: RecognizeFlowViewModel,
    flags: FeatureFlags,
    onRecognize: ((Int) -> Unit)?,
): ShellRecognizeState {
    val phase = recognizeFlow.phase.collectAsState()
    val pending = recognizeFlow.pending.collectAsState()
    val scan = onRecognize.takeIf { flags.isEnabled(FeatureFlag.CASE_RECOGNITION) }
    return remember(phase, pending, scan) { ShellRecognizeState(phase, pending, scan) }
}

/** One Recognize matcher per loaded catalog, built only once a Recognize input waits (GH #505). */
@Composable
internal fun rememberRecognizeCases(content: CatalogState): RecognizeCaseHolder? =
    remember(content) {
        (content as? CatalogState.Ready)?.let { RecognizeCaseHolder { RecognizeCase.of(it.bundle.cases, it.bundle.algorithms) } }
    }

/** Evaluates a waiting Recognize input once the content is ready. */
@Composable
@NonRestartableComposable
internal fun RecognizeEvaluation(
    ready: CatalogState.Ready?,
    recognizeFlow: RecognizeFlowViewModel,
    recognize: ShellRecognizeState,
    cases: RecognizeCaseHolder?,
) {
    LaunchedEffect(ready, recognize.pending, recognizeFlow) {
        if (ready != null && recognize.pending) {
            recognizeFlow.evaluate(cases?.get())
        }
    }
}

@Composable
@NonRestartableComposable
internal fun ShellRecognizeScreen(
    ready: CatalogState.Ready,
    recognizeFlow: RecognizeFlowViewModel,
    recognize: ShellRecognizeState,
    scan: (Int) -> Unit,
    placementScan: (() -> Unit)?,
    flags: FeatureFlags,
    nav: ShellNavState,
    modifier: Modifier,
) {
    RecognizeScreen(
        recognize.phase,
        ready,
        recognizeFlow,
        scan,
        placementScan,
        placementBeta = flags.showsBeta(FeatureFlag.PLACEMENT),
        onOpen = { id: AlgorithmId, autoPlay ->
            nav.autoPlayAlgorithm = autoPlay
            nav.openAlgorithm = id.value
        },
        modifier = modifier,
    )
}
