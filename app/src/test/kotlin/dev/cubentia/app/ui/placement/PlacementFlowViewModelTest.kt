package dev.cubentia.app.ui.placement

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import dev.cubentia.app.scan.ScanOutcome
import dev.cubentia.domain.content.CaseId
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.lastlayer.CaseStateResult
import dev.cubentia.domain.lastlayer.LastLayerMatcher
import dev.cubentia.domain.lastlayer.LastLayerMatcherResult
import dev.cubentia.domain.text.Text
import dev.cubentia.domain.tutor.PlacementOutcome
import dev.cubentia.domain.tutor.ProgressEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertTrue
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlacementFlowViewModelTest {
    private val vm by lazy { PlacementFlowViewModel() }
    private val stage = StageId("stage-03-first-layer-corners")

    @BeforeEach fun main() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach fun reset() {
        vm.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun aCheckPassThatFailsToSaveIsKeptUntilARetrySavesIt() {
        vm.endCheck(listOf(stage)) { false }
        vm.reset()
        assertEquals(listOf(stage), vm.unsavedCheckPass.value)
        vm.retryCheckPass { false }
        assertEquals(listOf(stage), vm.unsavedCheckPass.value)
        val retried = mutableListOf<List<StageId>>()
        vm.retryCheckPass {
            retried += it
            true
        }
        assertEquals(listOf(listOf(stage)), retried)
        assertEquals(emptyList<StageId>(), vm.unsavedCheckPass.value)
    }

    @Test fun aThrowingCheckPassWriteIsKeptAndAGivenUpCheckKeepsNothing() {
        vm.endCheck(emptyList()) { false }
        assertEquals(emptyList<StageId>(), vm.unsavedCheckPass.value)
        vm.endCheck(listOf(stage)) { error("disk") }
        assertEquals(listOf(stage), vm.unsavedCheckPass.value)
        vm.dismissUnsavedCheckPass()
        assertEquals(emptyList<StageId>(), vm.unsavedCheckPass.value)
    }

    @Test fun anUnsavedCheckPassSurvivesAProcessDeathUntilItIsSavedOrGivenUp() {
        val saved = SavedStateHandle()
        PlacementFlowViewModel(saved).endCheck(listOf(stage)) { false }
        val restored = PlacementFlowViewModel(saved)
        assertEquals(listOf(stage), restored.unsavedCheckPass.value)
        restored.retryCheckPass { true }
        assertEquals(emptyList<StageId>(), PlacementFlowViewModel(saved).unsavedCheckPass.value)
        restored.endCheck(listOf(stage)) { false }
        restored.dismissUnsavedCheckPass()
        assertEquals(emptyList<StageId>(), PlacementFlowViewModel(saved).unsavedCheckPass.value)
    }

    @Test fun aSecondAcceptWhileSavingDoesNotSaveAgain() {
        val gate = CompletableDeferred<Boolean>()
        var saves = 0
        vm.accept(stage, faster = false) {
            saves++
            gate.await()
        }
        assertEquals(PlacementAcceptance.Saving, vm.acceptance.value)
        vm.accept(stage, faster = true) {
            saves++
            true
        }
        assertEquals(1, saves)
        gate.complete(true)
        assertEquals(PlacementAcceptance.Saved(stage, false), vm.acceptance.value)
    }

    @Test fun theShownProgressIsHeldWhileSavingAndAfterSavedUntilConsumed() {
        val gate = CompletableDeferred<Boolean>()
        val shown = listOf<ProgressEvent>(ProgressEvent.StageSkippedByChoice(stage))
        vm.accept(stage, faster = false, shown = shown) { gate.await() }
        assertEquals(PlacementAcceptance.Saving, vm.acceptance.value)
        assertEquals(shown, vm.shownProgress)
        gate.complete(true)
        assertEquals(PlacementAcceptance.Saved(stage, false), vm.acceptance.value)
        assertEquals(shown, vm.shownProgress)
        vm.consumeSaved()
        assertNull(vm.shownProgress)
    }

    @Test fun aResetDropsTheShownProgress() {
        val gate = CompletableDeferred<Boolean>()
        vm.accept(stage, faster = false, shown = emptyList()) { gate.await() }
        assertEquals(emptyList<ProgressEvent>(), vm.shownProgress)
        vm.reset()
        assertNull(vm.shownProgress)
    }

    @Test fun aFailedSaveDropsTheShownProgress() {
        val gate = CompletableDeferred<Boolean>()
        vm.accept(stage, faster = false, shown = emptyList()) { gate.await() }
        assertEquals(emptyList<ProgressEvent>(), vm.shownProgress)
        gate.complete(false)
        assertEquals(PlacementAcceptance.Failed, vm.acceptance.value)
        assertNull(vm.shownProgress)
    }

    @Test fun aThrowingSaveEndsFailed() {
        vm.accept(stage, faster = false) { error("disk") }
        assertEquals(PlacementAcceptance.Failed, vm.acceptance.value)
    }

    @Test fun aResetWhileSavingDropsTheResult() {
        val gate = CompletableDeferred<Boolean>()
        vm.accept(stage, faster = false) { gate.await() }
        vm.reset()
        gate.complete(true)
        assertEquals(PlacementAcceptance.Idle, vm.acceptance.value)
        assertNull(vm.consumeSaved())
    }

    @Test fun consumeSavedReturnsTheSavedAcceptanceOnce() {
        vm.accept(stage, faster = true) { true }
        assertEquals(PlacementAcceptance.Saved(stage, true), vm.consumeSaved())
        assertNull(vm.consumeSaved())
        assertEquals(PlacementAcceptance.Idle, vm.acceptance.value)
    }

    @Test fun theMatcherReachesPlacementFromTheEditor() {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val matcher = (LastLayerMatcher.of(bundle.cases, bundle.algorithms) as LastLayerMatcherResult.Built).matcher
        val id = CaseId("case-oll-01")
        val primary = bundle.algorithms.single { it.isPrimary && it.caseId == id }
        val state = (LastLayerMatcher.caseState(primary, Color.YELLOW) as CaseStateResult.Derived).state

        vm.editorAccepted(state)
        vm.evaluateScan(bundle.stages, matcher)
        assertEquals(PlacementPhase.Result(PlacementOutcome.AtLastLayer(bundle.stages[4], oriented = false, case = id)), vm.phase.value)
        vm.editorAccepted(state)
        vm.evaluateScan(bundle.stages)
        assertEquals(PlacementPhase.Result(PlacementOutcome.AtLastLayer(bundle.stages[4], oriented = false, case = null)), vm.phase.value)
    }

    /** GH #559: an entered cube waits for the matcher, and whatever the Learner does meanwhile drops it. */
    @Test fun anEnteredCubeWaitsForTheMatcherAndNeverReplacesWhatTheLearnerOpenedSince() {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        vm.scanDenied()
        val editor = vm.phase.value
        vm.editorAccepted(CubeState.SOLVED)
        assertEquals(editor, vm.phase.value)
        assertEquals(CubeState.SOLVED, vm.acceptedScan.value)

        val leaves =
            listOf<(PlacementFlowViewModel) -> Unit>(
                { it.back() },
                { it.reset() },
                { it.scanDenied() },
                { it.onScanOutcome(ScanOutcome.FellBackToEditor()) },
                { it.onScanOutcome(ScanOutcome.Cancelled) },
                { it.accepted(stage) },
                { it.accept(stage, faster = false) { true } },
                {
                    it.editorAccepted(CubeState.SOLVED)
                    it.evaluateScan(bundle.stages)
                    it.editorAccepted(CubeState.SOLVED)
                    it.chooseAnother()
                    assertTrue(it.phase.value is PlacementPhase.Choosing)
                },
            )
        leaves.forEach { leave ->
            vm.editorAccepted(CubeState.SOLVED)
            leave(vm)
            val shown = vm.phase.value
            vm.evaluateScan(bundle.stages)
            assertEquals(shown, vm.phase.value)
            assertNull(vm.acceptedScan.value)
        }
    }

    @Test fun aPhaseChangeClearsAShownFailure() {
        vm.accept(stage, faster = false) { false }
        assertEquals(PlacementAcceptance.Failed, vm.acceptance.value)
        vm.scanDenied()
        assertEquals(PlacementPhase.Editing(Text("msg.solve.scan-camera-denied")), vm.phase.value)
        assertEquals(PlacementAcceptance.Idle, vm.acceptance.value)
    }
}
