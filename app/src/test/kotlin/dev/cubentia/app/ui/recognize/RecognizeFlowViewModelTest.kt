package dev.cubentia.app.ui.recognize

import dev.cubentia.app.scan.ScanOutcome
import dev.cubentia.application.usecase.Recognition
import dev.cubentia.application.usecase.RecognizeCase
import dev.cubentia.domain.content.CaseSet
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Orientation
import dev.cubentia.domain.lastlayer.CaseStateResult
import dev.cubentia.domain.lastlayer.LastLayerMatcher
import dev.cubentia.domain.text.Text
import org.junit.Assert.assertEquals
import org.junit.Test

class RecognizeFlowViewModelTest {
    private val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
    private val recognize = checkNotNull(RecognizeCase.of(bundle.cases, bundle.algorithms))

    @Test
    fun cancelKeepsThePhaseAndTheEditorRoutesCarryTheirNotes() {
        val flow = RecognizeFlowViewModel()
        flow.onScanOutcome(ScanOutcome.Cancelled)
        assertEquals(RecognizePhase.Idle, flow.phase.value)
        flow.onScanOutcome(ScanOutcome.FellBackToEditor())
        assertEquals(RecognizePhase.Editing(Text("msg.solve.scan-fell-back")), flow.phase.value)
        flow.scanDenied()
        assertEquals(RecognizePhase.Editing(Text("msg.solve.scan-camera-denied")), flow.phase.value)
    }

    @Test
    fun anAcceptedScanIsRecognizedAsAWholeCube() {
        val flow = RecognizeFlowViewModel()
        val algorithm = bundle.algorithms.single { it.id.value == "alg-oll-45-a" }
        flow.onScanOutcome(ScanOutcome.Accepted(stateOf(algorithm).reoriented(Orientation.HOME)))
        assertEquals(true, flow.pending.value)
        flow.evaluate(recognize)
        assertEquals(Recognition.Unique(algorithm.caseId), result(flow))
        assertEquals(false, flow.pending.value)

        // A closed scan keeps the result; a new accepted one replaces it.
        flow.onScanOutcome(ScanOutcome.Cancelled)
        assertEquals(Recognition.Unique(algorithm.caseId), result(flow))
        flow.onScanOutcome(ScanOutcome.Accepted(CubeState.SOLVED))
        flow.evaluate(recognize)
        assertEquals(Recognition.LastLayerSolved, result(flow))
    }

    /** GH #505: a whole cube waits on a working screen while the matcher is built, and closing it drops the input. */
    @Test
    fun anAcceptedCubeShowsAWorkingPhaseUntilItsResultAndClosingDropsIt() {
        val inputs =
            listOf<(RecognizeFlowViewModel) -> Unit>(
                { it.onScanOutcome(ScanOutcome.Accepted(CubeState.SOLVED)) },
                { it.editorAccepted(CubeState.SOLVED) },
            )
        inputs.forEach { input ->
            val flow = RecognizeFlowViewModel()
            input(flow)
            assertEquals(RecognizePhase.Evaluating, flow.phase.value)
            flow.evaluate(recognize)
            assertEquals(Recognition.LastLayerSolved, result(flow))

            input(flow)
            flow.reset()
            flow.evaluate(recognize)
            assertEquals(RecognizePhase.Idle, flow.phase.value)
        }
    }

    @Test
    fun aClosedScanStaysIdleAndEnterColorsInsteadOpensTheEditor() {
        val flow = RecognizeFlowViewModel()
        flow.onScanOutcome(ScanOutcome.Cancelled)
        assertEquals(RecognizePhase.Idle, flow.phase.value)
        assertEquals(false, flow.pending.value)
        flow.onScanOutcome(ScanOutcome.FellBackToEditor())
        assertEquals(RecognizePhase.Editing(Text("msg.solve.scan-fell-back")), flow.phase.value)
    }

    @Test
    fun anInputStillWaitingForTheMatcherNeverReplacesTheEditor() {
        val inputs =
            listOf<(RecognizeFlowViewModel) -> Unit>(
                { it.onScanOutcome(ScanOutcome.Accepted(CubeState.SOLVED)) },
                { it.editorAccepted(CubeState.SOLVED) },
            )
        val editors =
            listOf<Pair<String, (RecognizeFlowViewModel) -> Unit>>(
                "msg.solve.scan-fell-back" to { it.onScanOutcome(ScanOutcome.FellBackToEditor()) },
                "msg.solve.scan-camera-denied" to { it.scanDenied() },
            )
        inputs.forEach { input ->
            editors.forEach { (note, open) ->
                val flow = RecognizeFlowViewModel()
                input(flow)
                open(flow)
                assertEquals(false, flow.pending.value)
                flow.evaluate(recognize)
                assertEquals(RecognizePhase.Editing(Text(note)), flow.phase.value)
            }
        }
    }

    private fun stateOf(algorithm: dev.cubentia.domain.content.Algorithm): CubeState =
        (LastLayerMatcher.caseState(algorithm, Color.YELLOW) as CaseStateResult.Derived).state

    private fun result(flow: RecognizeFlowViewModel): Recognition = (flow.phase.value as RecognizePhase.Result).recognition
}
