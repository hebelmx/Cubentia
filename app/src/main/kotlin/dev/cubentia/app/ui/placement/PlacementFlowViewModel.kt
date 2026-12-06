package dev.cubentia.app.ui.placement

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.cubentia.app.ScanDiagnostics
import dev.cubentia.app.scan.ScanOutcome
import dev.cubentia.application.usecase.EntryLevel
import dev.cubentia.application.usecase.PlaceFromScan
import dev.cubentia.domain.content.Stage
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.lastlayer.LastLayerMatcher
import dev.cubentia.domain.text.Text
import dev.cubentia.domain.tutor.Placement
import dev.cubentia.domain.tutor.PlacementOutcome
import dev.cubentia.domain.tutor.ProgressEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface PlacementPhase {
    data object Idle : PlacementPhase

    data class Editing(
        val note: Text,
    ) : PlacementPhase

    data class Result(
        val outcome: PlacementOutcome,
    ) : PlacementPhase

    data class Choosing(
        val outcome: PlacementOutcome,
    ) : PlacementPhase
}

/** The accept write of a suggested Stage; held by the view model so an Activity recreation mid-write keeps its outcome. */
sealed interface PlacementAcceptance {
    data object Idle : PlacementAcceptance

    data object Saving : PlacementAcceptance

    data object Failed : PlacementAcceptance

    data class Saved(
        val stageId: StageId,
        val faster: Boolean,
    ) : PlacementAcceptance
}

private const val UNSAVED_CHECK_PASS = "unsavedCheckPass"

/** The entry-level write (Story 14.1); held like [PlacementAcceptance] so an Activity recreation mid-write keeps it. */
sealed interface EntryLevelWrite {
    data object Idle : EntryLevelWrite

    data object Saving : EntryLevelWrite

    data object Failed : EntryLevelWrite

    data class Saved(
        val level: EntryLevel,
    ) : EntryLevelWrite
}

@HiltViewModel
class PlacementFlowViewModel private constructor(
    private val suggest: (CubeState, List<Stage>, LastLayerMatcher?) -> PlacementOutcome,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    @Inject
    constructor(placeFromScan: PlaceFromScan, savedState: SavedStateHandle) : this(placeFromScan::suggest, savedState)

    internal constructor(savedState: SavedStateHandle = SavedStateHandle()) : this(Placement::evaluate, savedState)

    private val mutablePhase = MutableStateFlow<PlacementPhase>(PlacementPhase.Idle)
    val phase = mutablePhase.asStateFlow()

    private val mutableAcceptedScan = MutableStateFlow<CubeState?>(null)
    val acceptedScan = mutableAcceptedScan.asStateFlow()

    private val mutableAcceptance = MutableStateFlow<PlacementAcceptance>(PlacementAcceptance.Idle)
    val acceptance = mutableAcceptance.asStateFlow()

    private var acceptShown: List<ProgressEvent>? = null

    /**
     * The progress the result showed when its accept write started, while that write is saving or saved (GH #501): the
     * result decides from it until navigation, so the write's own refresh never flips it. Null: read live progress.
     * Held here so it survives an Activity recreation; read it where [acceptance] is observed.
     */
    val shownProgress: List<ProgressEvent>?
        get() =
            acceptShown.takeIf {
                mutableAcceptance.value == PlacementAcceptance.Saving || mutableAcceptance.value is PlacementAcceptance.Saved
            }

    /** Bumped by [reset], so a write still saving when the flow is reset cannot report into the next one. */
    private var acceptEpoch = 0

    /** Shows [next]; a shown save failure belongs to the phase it was shown in. */
    private fun show(next: PlacementPhase) {
        if (next != mutablePhase.value && mutableAcceptance.value == PlacementAcceptance.Failed) {
            mutableAcceptance.value = PlacementAcceptance.Idle
        }
        mutablePhase.value = next
    }

    /**
     * Runs the accept write [save] in this view model's scope, keeping the progress the result [shown] for
     * [shownProgress]; ignored while a write is already saving.
     */
    fun accept(
        stageId: StageId,
        faster: Boolean,
        shown: List<ProgressEvent>? = null,
        save: suspend () -> Boolean,
    ) {
        if (mutableAcceptance.value == PlacementAcceptance.Saving) return
        dropWaitingCube()
        val epoch = acceptEpoch
        acceptShown = shown
        mutableAcceptance.value = PlacementAcceptance.Saving
        viewModelScope.launch {
            val saved = succeeded(save)
            if (epoch == acceptEpoch) {
                mutableAcceptance.value = if (saved) PlacementAcceptance.Saved(stageId, faster) else PlacementAcceptance.Failed
            }
        }
    }

    /** Returns a finished accept write once, clearing it. */
    fun consumeSaved(): PlacementAcceptance.Saved? {
        val saved = mutableAcceptance.value as? PlacementAcceptance.Saved ?: return null
        mutableAcceptance.value = PlacementAcceptance.Idle
        return saved
    }

    private val mutableEntryLevelWrite = MutableStateFlow<EntryLevelWrite>(EntryLevelWrite.Idle)

    /** Separate from [acceptance] and kept by [reset]: the Placement run ending never drops an entry-level write. */
    val entryLevelWrite = mutableEntryLevelWrite.asStateFlow()

    /** Runs the write [save] of [level] in this view model's scope; ignored while one is saving or not yet consumed. */
    fun chooseEntryLevel(
        level: EntryLevel,
        save: suspend () -> Boolean,
    ) {
        if (mutableEntryLevelWrite.value != EntryLevelWrite.Idle) return
        mutableEntryLevelWrite.value = EntryLevelWrite.Saving
        viewModelScope.launch {
            mutableEntryLevelWrite.value = if (succeeded(save)) EntryLevelWrite.Saved(level) else EntryLevelWrite.Failed
        }
    }

    /** Returns a finished entry-level write ([EntryLevelWrite.Saved] or [EntryLevelWrite.Failed]) once, clearing it. */
    fun consumeEntryLevelWrite(): EntryLevelWrite? {
        val write = mutableEntryLevelWrite.value
        if (write == EntryLevelWrite.Idle || write == EntryLevelWrite.Saving) return null
        mutableEntryLevelWrite.value = EntryLevelWrite.Idle
        return write
    }

    private val mutableUnsavedCheckPass =
        MutableStateFlow(savedState.get<ArrayList<String>>(UNSAVED_CHECK_PASS).orEmpty().map(::StageId))

    /**
     * The Stages of passed skip-ahead checks whose write failed (GH #556); empty when none. Kept by [reset] and, in
     * [savedState], across a process death by the system.
     */
    val unsavedCheckPass = mutableUnsavedCheckPass.asStateFlow()

    /**
     * Runs the write [save] that ends a skip-ahead check in this view model's scope, so recreating the Activity never
     * cancels it (GH #556); a false result keeps the [passed] Stages in [unsavedCheckPass].
     */
    fun endCheck(
        passed: List<StageId>,
        save: suspend () -> Boolean,
    ) {
        viewModelScope.launch {
            if (!succeeded(save)) mutableUnsavedCheckPass.update { (it + passed).distinct() }
            keepUnsavedCheckPass()
        }
    }

    /** Runs [save] for the [unsavedCheckPass] Stages, which leave it unless the write fails again. */
    fun retryCheckPass(save: suspend (List<StageId>) -> Boolean) {
        val passed = mutableUnsavedCheckPass.getAndUpdate { emptyList() }
        if (passed.isNotEmpty()) endCheck(passed) { save(passed) }
    }

    fun dismissUnsavedCheckPass() {
        mutableUnsavedCheckPass.value = emptyList()
        keepUnsavedCheckPass()
    }

    private fun keepUnsavedCheckPass() {
        savedState[UNSAVED_CHECK_PASS] = ArrayList(mutableUnsavedCheckPass.value.map { it.value })
    }

    private suspend fun succeeded(save: suspend () -> Boolean): Boolean =
        try {
            save()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }

    /** Clears a shown save failure, as when the Learner scans again. */
    fun clearSaveFailure() {
        if (mutableAcceptance.value == PlacementAcceptance.Failed) mutableAcceptance.value = PlacementAcceptance.Idle
    }

    fun onScanOutcome(outcome: ScanOutcome) {
        when (outcome) {
            is ScanOutcome.Accepted -> {
                ScanDiagnostics.onPlacementScanAccepted()
                mutableAcceptedScan.value = outcome.state
            }

            is ScanOutcome.FellBackToEditor -> {
                dropWaitingCube()
                show(PlacementPhase.Editing(Text("msg.solve.scan-fell-back")))
            }

            ScanOutcome.Cancelled -> {
                reset()
            }
        }
    }

    /** Places the waiting cube; [matcher] names a last-layer Case when exactly one fits. */
    fun evaluateScan(
        stages: List<Stage>,
        matcher: LastLayerMatcher? = null,
    ) {
        val state = mutableAcceptedScan.value ?: return
        mutableAcceptedScan.value = null
        val outcome = suggest(state, stages, matcher)
        ScanDiagnostics.onPlacementSuggested(outcome)
        show(PlacementPhase.Result(outcome))
    }

    fun scanDenied() {
        dropWaitingCube()
        show(PlacementPhase.Editing(Text("msg.solve.scan-camera-denied")))
    }

    /** The editor's accepted cube waits, like a scan, for [evaluateScan] once the matcher is built (GH #559). */
    fun editorAccepted(state: CubeState) {
        mutableAcceptedScan.value = state
    }

    /** A cube still waiting for the matcher never replaces what the Learner opened or left since. */
    private fun dropWaitingCube() {
        mutableAcceptedScan.value = null
    }

    fun chooseAnother() {
        val result = mutablePhase.value as? PlacementPhase.Result ?: return
        dropWaitingCube()
        show(PlacementPhase.Choosing(result.outcome))
    }

    fun accepted(stageId: StageId) {
        dropWaitingCube()
        ScanDiagnostics.onPlacementRun(stageId.value)
    }

    override fun onCleared() = ScanDiagnostics.onPlacementRun(null)

    fun scanningAgain() = ScanDiagnostics.onPlacementRun(null)

    fun back() {
        dropWaitingCube()
        val current = mutablePhase.value
        if (current !is PlacementPhase.Choosing) ScanDiagnostics.onPlacementRun(null)
        show(if (current is PlacementPhase.Choosing) PlacementPhase.Result(current.outcome) else PlacementPhase.Idle)
    }

    fun reset() {
        ScanDiagnostics.onPlacementRun(null)
        dropWaitingCube()
        acceptEpoch++
        mutableAcceptance.value = PlacementAcceptance.Idle
        mutablePhase.value = PlacementPhase.Idle
    }
}
