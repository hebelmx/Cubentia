package dev.cubentia.app.session

import dev.cubentia.app.content.twoLookMoves
import dev.cubentia.app.data.SerialWriter
import dev.cubentia.app.preferences.PreferenceStore
import dev.cubentia.application.port.AlgorithmStatusLoad
import dev.cubentia.application.port.AlgorithmStatusRepository
import dev.cubentia.application.port.AlgorithmStatusWrite
import dev.cubentia.application.port.AttemptLoad
import dev.cubentia.application.port.AttemptRepository
import dev.cubentia.application.port.CheckpointLoad
import dev.cubentia.application.port.CheckpointRepository
import dev.cubentia.application.port.CheckpointSave
import dev.cubentia.application.port.Clock
import dev.cubentia.application.port.ProgressLoad
import dev.cubentia.application.port.ProgressRepository
import dev.cubentia.application.port.ProgressWrite
import dev.cubentia.application.port.SessionSnapshotRepository
import dev.cubentia.application.port.SnapshotLoad
import dev.cubentia.application.port.SnapshotSave
import dev.cubentia.application.session.AttemptOutcome
import dev.cubentia.application.session.AttemptRecord
import dev.cubentia.application.session.Checkpoint
import dev.cubentia.application.session.Effect
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionSnapshot
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.session.Transition
import dev.cubentia.application.session.reduce
import dev.cubentia.application.usecase.ChooseEntryLevel
import dev.cubentia.application.usecase.CompleteLesson
import dev.cubentia.application.usecase.EntryLevel
import dev.cubentia.application.usecase.PassSkipCheck
import dev.cubentia.application.usecase.PlaceFromScan
import dev.cubentia.application.usecase.ResetProgress
import dev.cubentia.application.usecase.SetAlgorithmStatus
import dev.cubentia.application.usecase.TwoLookPractice
import dev.cubentia.domain.content.AlgorithmId
import dev.cubentia.domain.content.AlgorithmStatus
import dev.cubentia.domain.content.ContentBundle
import dev.cubentia.domain.content.MasteryThresholds
import dev.cubentia.domain.content.Stage
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.StageProgress
import dev.cubentia.domain.tutor.StageStatus
import dev.cubentia.domain.tutor.TwoLookMastery
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Instant

/**
 * The one owner of the app's `LearningSession` (AD-3): it holds exactly one [SessionState] ([state])
 * and is the only place it changes. [dispatch] stamps each event with [Clock.now] and runs the pure
 * [reduce] on one confined dispatcher, so events apply one at a time, in dispatch order.
 */
@Singleton
class SessionHost internal constructor(
    private val clock: Clock,
    private val confined: CoroutineDispatcher,
    private val repository: SessionSnapshotRepository? = null,
    private val writer: SerialWriter? = null,
    private val checkpoints: CheckpointRepository? = null,
    private val preferences: PreferenceStore? = null,
    private val completeLesson: CompleteLesson? = null,
    private val progress: ProgressRepository? = null,
    private val attempts: AttemptRepository? = null,
    private val resetProgress: ResetProgress? = null,
    private val passSkipCheck: PassSkipCheck? = null,
    private val algorithmStatusRepository: AlgorithmStatusRepository? = null,
    private val setAlgorithmStatus: SetAlgorithmStatus? = null,
    private val placeFromScan: PlaceFromScan? = null,
    private val chooseEntryLevel: ChooseEntryLevel? = null,
    /** Sees every event this host reduced, in order; tests use it to observe events that change no state. */
    private val reduced: (SessionEvent) -> Unit = {},
) {
    @Inject
    constructor(
        clock: Clock,
        repository: SessionSnapshotRepository,
        writer: SerialWriter,
        checkpoints: CheckpointRepository,
        preferences: PreferenceStore,
        completeLesson: CompleteLesson,
        progress: ProgressRepository,
        attempts: AttemptRepository,
        resetProgress: ResetProgress,
        passSkipCheck: PassSkipCheck,
        placeFromScan: PlaceFromScan,
        algorithmStatusRepository: AlgorithmStatusRepository,
        setAlgorithmStatus: SetAlgorithmStatus,
        chooseEntryLevel: ChooseEntryLevel,
    ) :
        this(
            clock,
            Dispatchers.Default.limitedParallelism(1),
            repository,
            writer,
            checkpoints = checkpoints,
            preferences = preferences,
            completeLesson = completeLesson,
            progress = progress,
            attempts = attempts,
            resetProgress = resetProgress,
            passSkipCheck = passSkipCheck,
            placeFromScan = placeFromScan,
            algorithmStatusRepository = algorithmStatusRepository,
            setAlgorithmStatus = setAlgorithmStatus,
            chooseEntryLevel = chooseEntryLevel,
        )

    constructor(clock: Clock) : this(clock, Dispatchers.Default.limitedParallelism(1))

    private val memoryStatuses = MutableStateFlow<Map<AlgorithmId, AlgorithmStatus>>(emptyMap())
    val algorithmStatusLoad: Flow<AlgorithmStatusLoad> =
        algorithmStatusRepository?.statuses() ?: memoryStatuses.map {
            AlgorithmStatusLoad
                .Loaded(it)
        }
    val algorithmStatuses: Flow<Map<AlgorithmId, AlgorithmStatus>> =
        algorithmStatusLoad.mapNotNull {
            (it as? AlgorithmStatusLoad.Loaded)?.statuses
        }
    private val statusUseCase = setAlgorithmStatus ?: algorithmStatusRepository?.let { SetAlgorithmStatus(it) }

    /** Status taps belong to no solve session; together these name each Learner command for this app run (AD-10). */
    private val statusSessionId = UUID.randomUUID().toString()
    private val nextStatusRevision = AtomicLong()

    suspend fun setAlgorithmStatus(
        id: AlgorithmId,
        status: AlgorithmStatus,
    ): Boolean {
        val useCase = statusUseCase
        if (useCase == null) {
            memoryStatuses.value = memoryStatuses.value + (id to status)
            return true
        }
        return writeStatus { revision -> useCase(id, status, clock.now(), statusSessionId, revision) } is AlgorithmStatusWrite.Written
    }

    /**
     * Moves [id] from *Not started* to *Learning*, checking the persisted status in the same writer step as the
     * append, so a *Learning* or *Learned* status not yet seen by the caller is never overwritten. Returns false
     * only when the read or write failed.
     */
    suspend fun startLearning(id: AlgorithmId): Boolean {
        val useCase = statusUseCase
        if (useCase == null) {
            memoryStatuses.update {
                if ((it[id] ?: AlgorithmStatus.NOT_STARTED) ==
                    AlgorithmStatus.NOT_STARTED
                ) {
                    it + (id to AlgorithmStatus.LEARNING)
                } else {
                    it
                }
            }
            return true
        }
        return writeStatus { revision -> useCase.startLearning(id, clock.now(), statusSessionId, revision) } != AlgorithmStatusWrite.Failed
    }

    private suspend fun writeStatus(write: suspend (revision: Long) -> AlgorithmStatusWrite): AlgorithmStatusWrite {
        val revision = nextStatusRevision.getAndIncrement()
        return try {
            if (writer != null) writer.read { write(revision) } else write(revision)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AlgorithmStatusWrite.Failed
        }
    }

    private val resetProgressUseCase = resetProgress ?: progress?.let { ResetProgress(it) }
    private val passSkipCheckUseCase = passSkipCheck ?: progress?.let { PassSkipCheck(it) }

    private val restored =
        CompletableDeferred<Unit>().also {
            if (repository == null && checkpoints == null && progress == null && attempts == null) it.complete(Unit)
        }
    private val restoring = Mutex()
    private var sessionId = ""
    private var contentRevision: String? = null
    private var stages: List<Stage> = emptyList()

    /**
     * The run-scan colors of the current physical run (GH #172): in memory only, never in Session State or any store;
     * written only inside [dispatch] on the confined loop.
     */
    @Volatile private var heldRunScanColors: CalibrationCenters? = null

    /** The start scan's centers for this run's Quick Checks when no calibration is saved, or null (6 faces). */
    fun runScanColors(): CalibrationCenters? = heldRunScanColors

    /** The open attempt's id; confined like [sessionId]. */
    private var attemptId: String? = null

    /** Attempt rows whose snapshot save failed; touched only inside [writer] operations, which run one at a time. */
    private var pendingAttempts = emptyList<AttemptRecord>()

    private var pendingEnd: SessionSnapshot? = null

    init {
        writer?.beforeEach { retryPendingEndNow() }
    }

    /** Enqueues a barrier whose before-each hook retries the pending end on backgrounding. */
    fun retryPendingEnd() {
        writer?.enqueue { }
    }

    private suspend fun retryPendingEndNow() {
        val snapshot = pendingEnd ?: return
        saveSnapshotNow(snapshot, emptyList(), notifyFailure = false)
    }

    private suspend fun saveSnapshotNow(
        snapshot: SessionSnapshot,
        rows: List<AttemptRecord>,
        notifyFailure: Boolean = true,
    ) {
        val batch = pendingAttempts + rows
        val saved =
            try {
                repository?.save(snapshot, batch) ?: SnapshotSave.Saved
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                pendingAttempts = batch
                if (snapshot.ended && writer != null) pendingEnd = snapshot
                throw cancelled
            } catch (_: Exception) {
                SnapshotSave.Failed
            }
        if (saved is SnapshotSave.Failed) {
            pendingAttempts = batch
            if (snapshot.ended && writer != null) pendingEnd = snapshot
            if (notifyFailure) dispatch { SessionEvent.SnapshotSaveFailed(it) }
        } else {
            pendingEnd = null
            pendingAttempts = emptyList()
            if (batch.isNotEmpty()) refreshAttemptsAfterWrite(batch)
        }
    }

    suspend fun awaitRestored() {
        restored.await()
    }

    /**
     * One cold-start read, ordered with all saves; every outcome but cancellation releases waiting
     * screens. A cancelled attempt (the shell left composition mid-read) stays open for the next call.
     */
    suspend fun restore(bundle: ContentBundle) {
        withContext(confined) {
            contentRevision = bundle.contentRevision
            stages = bundle.stages
        }
        restoring.withLock {
            if (restored.isCompleted) return
            try {
                restoreLatest(bundle)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed restore releases the screen to start a fresh Lesson.
            }
            restored.complete(Unit)
        }
    }

    private suspend fun restoreLatest(bundle: ContentBundle) {
        withContext(confined) {
            contentRevision = bundle.contentRevision
            stages = bundle.stages
        }
        reloadProgress()
        reloadAttempts()
        val loaded =
            try {
                writer?.read { repository?.latest() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SnapshotLoad.Failed
            }
        // AD-16: a failed read is an event, not an absent snapshot; the state stays idle, so the Lesson starts fresh.
        if (loaded is SnapshotLoad.Failed) dispatch { SessionEvent.SnapshotLoadFailed(it) }
        val snapshot = (loaded as? SnapshotLoad.Found)?.snapshot
        if (snapshot != null && !snapshot.ended && snapshot.kind.resumesOnColdStart && snapshot.contentRevision == bundle.contentRevision) {
            val lesson = (bundle.stages + bundle.twoLookStages).flatMap { it.lessons }.firstOrNull { it.id.value == snapshot.lessonId }
            if (lesson != null) {
                dispatch { SessionEvent.SessionRestored(snapshot, lesson, bundle.tutorConfig, it) }
            } else if (snapshot.kind == SessionKind.PRACTICE && snapshot.lessonId == TwoLookMastery.PRACTICE_ID.value) {
                // The generated LL practice is not content: rebuild it at its stored scramble with its 2-look set.
                // An older snapshot has no practiceEntry and falls back to its start cube.
                val practice = TwoLookPractice.lessonAt(snapshot.practiceEntry ?: snapshot.start)
                dispatch { SessionEvent.SessionRestored(snapshot, practice, bundle.tutorConfig, it, bundle.twoLookMoves()) }
            }
        }
        if (state.value.isActive) return
        resumeCheckpoint(bundle)
    }

    /** End playback, then read the Lesson Checkpoint after all queued writes. */
    suspend fun endSolve(bundle: ContentBundle) {
        withContext(confined) {
            contentRevision = bundle.contentRevision
            stages = bundle.stages
        }
        dispatch { SessionEvent.SolvePlaybackEnded(it) }
        if (!state.value.isActive) resumeCheckpoint(bundle)
    }

    /**
     * Ends a skip-ahead check, of one Stage or of the whole Course (GH #503, #556): records the [passed] Stages, if any,
     * then reopens the Lesson the check replaced from its Checkpoint, unless the pass skipped that Lesson's Stage. False
     * when the pass could not be saved; the Lesson then reopens, and [retryCheckPass] writes the pass again.
     */
    suspend fun endCheck(
        bundle: ContentBundle,
        passed: List<StageId> = emptyList(),
    ): Boolean {
        withContext(confined) {
            contentRevision = bundle.contentRevision
            stages = bundle.stages
        }
        endSession()
        val saved = passed.isEmpty() || passSkipCheck(passed, bundle.stages)
        if (!state.value.isActive) resumeCheckpoint(bundle)
        return saved
    }

    /**
     * Writes a pass [endCheck] could not save (GH #556). Once saved, a live Lesson in a [passed] Stage (the one the
     * failed check reopened) ends, as it would not have reopened had the first write succeeded.
     */
    suspend fun retryCheckPass(
        bundle: ContentBundle,
        passed: List<StageId>,
    ): Boolean {
        if (!passSkipCheck(passed, bundle.stages)) return false
        val live = state.value
        if (live.kind?.isTaught == true && live.lesson?.stageId in passed) endSession()
        return true
    }

    /** Whether the current epoch skips [stageId] at or after [savedAt] (epoch milliseconds). */
    private fun skippedSince(
        stageId: StageId,
        savedAt: Long,
    ): Boolean =
        StageProgress.currentEpochEvents(currentProgress.value).any { event ->
            val skipped =
                when (event) {
                    is ProgressEvent.StageSkippedByCheck -> event.stageId
                    is ProgressEvent.StageSkippedByChoice -> event.stageId
                    is ProgressEvent.StageSkippedByPlacement -> event.stageId
                    else -> null
                }
            skipped == stageId && event.at.toEpochMilliseconds() >= savedAt
        }

    private suspend fun resumeCheckpoint(bundle: ContentBundle) {
        withContext(confined) {
            contentRevision = bundle.contentRevision
            stages = bundle.stages
        }
        val checkpoint =
            try {
                writer?.read { checkpoints?.find(SessionKind.LESSON) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                CheckpointLoad.Failed
            }
        if (checkpoint is CheckpointLoad.Failed) dispatch { SessionEvent.CheckpointLoadFailed(it) }
        if (checkpoint is CheckpointLoad.Found) {
            val stored = checkpoint.checkpoint
            // A Checkpoint older than a skip of its Stage is not offered again; the row is kept (GH #503).
            if (skippedSince(StageId(stored.stageId), stored.savedAt)) return
            // A removed Lesson restarts its Stage's first Lesson at the stored cube; a removed Stage stays IDLE.
            val lesson =
                bundle.stages.flatMap { it.lessons }.firstOrNull { it.id.value == stored.lessonId }
                    ?: bundle.stages
                        .firstOrNull { it.id.value == stored.stageId }
                        ?.lessons
                        ?.firstOrNull()
                    ?: return
            dispatch { SessionEvent.CheckpointRestored(checkpoint.checkpoint, lesson, bundle.tutorConfig, bundle.contentRevision, it) }
        }
    }

    private val current = MutableStateFlow(SessionState.IDLE)

    val state: StateFlow<SessionState> = current.asStateFlow()

    private val currentProgress = MutableStateFlow<List<ProgressEvent>>(emptyList())

    /** Reactive `progress_event` log loaded from [progress] on [restore] and refreshed on Lesson completion or [reloadProgress]. */
    val progressEvents: StateFlow<List<ProgressEvent>> = currentProgress.asStateFlow()

    private val currentAttempts = MutableStateFlow<List<AttemptRecord>>(emptyList())

    /** Reactive `attempt` log loaded from [attempts] on [restore] and refreshed on attempt completion or [reloadAttempts]. */
    val attemptRecords: StateFlow<List<AttemptRecord>> = currentAttempts.asStateFlow()

    /** Reloads [progressEvents] from [progress], ordered with queued writes when [writer] is present. */
    suspend fun reloadProgress() {
        val repo = progress ?: return
        val loaded =
            try {
                if (writer != null) writer.read { repo.all() } else repo.all()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ProgressLoad.Failed
            }
        if (loaded is ProgressLoad.Found) {
            currentProgress.value = loaded.events
        }
    }

    suspend fun endSession() {
        dispatch { SessionEvent.SessionEnded(it) }
    }

    /** Runs inside a [writer] operation (or directly without one); returns false when the delete failed. */
    private suspend fun clearSnapshotsNow(rows: List<AttemptRecord>): Boolean {
        val batch = pendingAttempts + rows
        val saved =
            try {
                repository?.clear(batch) ?: SnapshotSave.Saved
            } catch (
                cancelled: kotlinx.coroutines.CancellationException,
            ) {
                pendingAttempts = batch
                throw cancelled
            } catch (_: Exception) {
                SnapshotSave.Failed
            }
        pendingAttempts = if (saved is SnapshotSave.Failed) batch else emptyList()
        if (saved is SnapshotSave.Failed) {
            dispatch { SessionEvent.SnapshotSaveFailed(it) }
        } else if (batch.isNotEmpty()) {
            refreshAttemptsAfterWrite(batch)
        }
        return saved !is SnapshotSave.Failed
    }

    /** Runs inside a [writer] operation (or directly without one); returns false when the delete failed. */
    private suspend fun clearCheckpointNow(): Boolean {
        val repo = checkpoints ?: return true
        val result =
            try {
                repo.clear()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                CheckpointSave.Failed
            }
        if (result is CheckpointSave.Failed) dispatch { SessionEvent.CheckpointSaveFailed(it) }
        return result !is CheckpointSave.Failed
    }

    private var resettingProgress = false

    /**
     * Appends a [ProgressEvent.ProgressReset] via [resetProgress] single-writer use case
     * and refreshes [progressEvents].
     *
     * The snapshot and Checkpoint deletes run first, in the same [writer] operation as the reset write, and the
     * reset is written only when both succeed, so no row survives a reset to reopen locked content (AD-10).
     * Returns true if the reset succeeded, or false if a delete or the repository write failed.
     */
    suspend fun resetProgress(): Boolean {
        val useCase = resetProgressUseCase
        // Also clear when already idle, so rows left by a failed restore or delete cannot reopen locked content.
        val operation: suspend () -> ProgressWrite? = {
            val cleared = clearSnapshotsNow(emptyList()) and clearCheckpointNow()
            when {
                !cleared -> {
                    ProgressWrite.Failed
                }

                useCase == null -> {
                    pendingEnd = null
                    null
                }

                else -> {
                    useCase(at = clock.now()).also {
                        if (it is ProgressWrite.Written) pendingEnd = null
                    }
                }
            }
        }
        // NonCancellable: once the session ends here, the reset operation must be enqueued and awaited in the same
        // block. Returning from a separate block can throw on the caller's cancellation before the enqueue, which
        // would leave the live snapshot with neither an ended row nor a pending end write.
        val result =
            withContext(confined + kotlinx.coroutines.NonCancellable) {
                resettingProgress = true
                try {
                    endSession()
                } finally {
                    resettingProgress = false
                }
                try {
                    if (writer != null) writer.read(operation) else operation()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ProgressWrite.Failed
                }
            }
        if (useCase == null && result == null) {
            val nextEpoch = StageProgress.currentEpoch(currentProgress.value) + 1L
            val event = ProgressEvent.ProgressReset(nextEpoch, clock.now())
            currentProgress.value = currentProgress.value + event
            if (algorithmStatusRepository == null) memoryStatuses.value = emptyMap()
            return true
        }
        return when (result) {
            is ProgressWrite.Written -> {
                refreshProgressAfterWrite(result.events)
                if (algorithmStatusRepository == null) memoryStatuses.value = emptyMap()
                true
            }

            else -> {
                false
            }
        }
    }

    /**
     * Appends a [ProgressEvent.StageSkippedByCheck] for [stageIds] and [ProgressEvent.StageUnlocked]
     * for newly unlocked stages via [passSkipCheck] single-writer use case and refreshes [progressEvents].
     */
    suspend fun passSkipCheck(
        stageIds: List<StageId>,
        stages: List<Stage>,
    ): Boolean {
        val useCase = passSkipCheckUseCase
        if (useCase == null) {
            val now = clock.now()
            val skipped = stageIds.map { ProgressEvent.StageSkippedByCheck(it, now) }
            val skippedSet = stageIds.toSet()
            val newlyUnlocked =
                StageProgress.newlyUnlocked(stages, currentProgress.value, currentProgress.value + skipped).toSet()
            val immediatelyFollowingLocked =
                stageIds
                    .mapNotNull { id ->
                        val index = stages.indexOfFirst { it.id == id }
                        stages.getOrNull(index + 1)?.id
                    }.filter { nextId ->
                        nextId !in skippedSet &&
                            StageProgress.status(stages.first { it.id == nextId }, stages, currentProgress.value) == StageStatus.LOCKED
                    }.toSet()
            val unlocked =
                stages
                    .map { it.id }
                    .filter { it in newlyUnlocked || it in immediatelyFollowingLocked }
                    .map { ProgressEvent.StageUnlocked(it, now) }
            val written = skipped + unlocked
            currentProgress.value = currentProgress.value + written
            return true
        }
        val result =
            try {
                if (writer != null) {
                    writer.read { useCase(stageIds, stages, at = clock.now()) }
                } else {
                    useCase(stageIds, stages, at = clock.now())
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ProgressWrite.Failed
            }
        return when (result) {
            is ProgressWrite.Written -> {
                refreshProgressAfterWrite(result.events)
                true
            }

            else -> {
                false
            }
        }
    }

    suspend fun passSkipCheck(
        stageId: StageId,
        stages: List<Stage>,
    ): Boolean = passSkipCheck(listOf(stageId), stages)

    private val placementUseCase = placeFromScan ?: progress?.let(::PlaceFromScan)
    private val memoryPlacement =
        PlaceFromScan.inMemory(
            events = { currentProgress.value },
            onWritten = { written -> currentProgress.update { it + written } },
        )

    /** Records placement progress without opening or changing a LearningSession. */
    suspend fun placeFromScan(
        target: StageId,
        stages: List<Stage>,
    ): Boolean {
        val useCase = placementUseCase
        if (useCase == null) {
            return withContext(confined) { memoryPlacement(target, stages, at = clock.now()) is ProgressWrite.Written }
        }
        val result =
            try {
                if (writer != null) {
                    writer.read { useCase(target, stages, at = clock.now()) }
                } else {
                    useCase(target, stages, at = clock.now())
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ProgressWrite.Failed
            }
        if (result !is ProgressWrite.Written) return false
        refreshProgressAfterWrite(result.events)
        return true
    }

    private val entryLevelUseCase =
        chooseEntryLevel ?: progress?.let {
            ChooseEntryLevel(
                it,
                attempts
                    ?: object : AttemptRepository {
                        override suspend fun all(): AttemptLoad = AttemptLoad.Found(attemptRecords.value)
                    },
            )
        }
    private val memoryEntryLevel =
        ChooseEntryLevel.inMemory(
            events = { currentProgress.value },
            onWritten = { written -> currentProgress.update { it + written } },
            attempts = { currentAttempts.value },
        )

    /**
     * Records a chosen entry level through the [ChooseEntryLevel] single writer (FR-4, AD-10); true when the write
     * (possibly empty) succeeded. It opens no LearningSession, and ends only a live Lesson (2-look included) whose
     * Stage the write newly skipped (GH #503).
     */
    suspend fun chooseEntryLevel(
        level: EntryLevel,
        courseStages: List<Stage>,
        twoLookStages: List<Stage>,
        thresholds: MasteryThresholds,
    ): Boolean {
        val useCase = entryLevelUseCase
        val result =
            if (useCase == null) {
                withContext(confined) { memoryEntryLevel(level, courseStages, twoLookStages, thresholds, at = clock.now()) }
            } else {
                try {
                    if (writer != null) {
                        writer.read { useCase(level, courseStages, twoLookStages, thresholds, at = clock.now()) }
                    } else {
                        useCase(level, courseStages, twoLookStages, thresholds, at = clock.now())
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ProgressWrite.Failed
                }
            }
        if (result !is ProgressWrite.Written) return false
        if (useCase != null) refreshProgressAfterWrite(result.events)
        endSkippedLesson(result.events)
        return true
    }

    private suspend fun endSkippedLesson(written: List<ProgressEvent>) {
        val skipped = written.filterIsInstance<ProgressEvent.StageSkippedByChoice>().mapTo(mutableSetOf()) { it.stageId }
        val live = state.value
        if (live.kind?.isTaught == true && live.lesson?.stageId in skipped) endSession()
    }

    /** Reloads [attemptRecords] from [attempts], ordered with queued writes when [writer] is present. */
    suspend fun reloadAttempts() {
        val repo = attempts ?: return
        val loaded =
            try {
                if (writer != null) writer.read { repo.all() } else repo.all()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                AttemptLoad.Failed
            }
        if (loaded is AttemptLoad.Found) {
            currentAttempts.value = loaded.records
        }
    }

    private suspend fun refreshAttemptsAfterWrite(written: List<AttemptRecord>) {
        val repo = attempts
        if (repo != null) {
            val loaded =
                try {
                    repo.all()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    AttemptLoad.Failed
                }
            if (loaded is AttemptLoad.Found) {
                val knownKeys = loaded.records.map { it.attemptId to it.revision }.toSet()
                val uncommitted = written.filter { (it.attemptId to it.revision) !in knownKeys }
                currentAttempts.value = loaded.records + uncommitted
            } else {
                currentAttempts.value = currentAttempts.value + written
            }
        } else {
            currentAttempts.value = currentAttempts.value + written
        }
    }

    private suspend fun refreshProgressAfterWrite(written: List<ProgressEvent>) {
        val repo = progress
        if (repo != null) {
            val loaded =
                try {
                    repo.all()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ProgressLoad.Failed
                }
            if (loaded is ProgressLoad.Found) {
                currentProgress.value = loaded.events
            } else {
                currentProgress.value = currentProgress.value + written
            }
        } else {
            currentProgress.value = currentProgress.value + written
        }
    }

    /**
     * Builds the event with the dispatch time (`SessionEvent::Undo`, or `{ MoveCommitted(move, it) }`),
     * reduces it and publishes the new state; returns the [Transition] for its effects and presentation.
     */
    suspend fun dispatch(event: (at: Instant) -> SessionEvent): Transition = dispatch(null, event)

    /**
     * The start-scan form of [dispatch]: [runScanColors] are the centers the accepted Guided 6-face Scan behind a
     * start-scan event measured (GH #172). They are held only when that event is applied ([setsRunScanColors]).
     */
    suspend fun dispatch(
        runScanColors: CalibrationCenters?,
        event: (at: Instant) -> SessionEvent,
    ): Transition =
        withContext(confined) {
            val previousSessionId = sessionId
            val before = current.value
            val stamped = event(clock.now())
            val transition = reduce(before, stamped)
            // Before the state is published, so a reader reacting to the new state sees the matching colors.
            heldRunScanColors =
                when {
                    runScanColors != null && setsRunScanColors(before, stamped, transition.state) -> runScanColors
                    keepsRunScanColors(before, stamped, transition.state) -> heldRunScanColors
                    else -> null
                }
            current.value = transition.state
            reduced(stamped)
            if (stamped is SessionEvent.SessionEnded && transition.state !== before) {
                val rows =
                    transition.effects
                        .filterIsInstance<Effect.AttemptEnded>()
                        .filterNot { it.objectiveId.startsWith("skip-check-") }
                        .map { AttemptRecord.of(it, previousSessionId, attemptId ?: UUID.randomUUID().toString()) }
                attemptId = null
                val ended =
                    SessionSnapshot
                        .of(before, previousSessionId, contentRevision)
                        ?.copy(revision = transition.state.revision, attemptOpen = false, attemptId = null, ended = true)
                if (resettingProgress) {
                    if (writer !=
                        null
                    ) {
                        writer.enqueue { pendingAttempts = pendingAttempts + rows }
                    } else {
                        pendingAttempts = pendingAttempts + rows
                    }
                } else if (ended != null) {
                    if (writer != null) writer.enqueue { saveSnapshotNow(ended, rows) } else saveSnapshotNow(ended, rows)
                }
            }
            if (transition.state !== before && transition.state.isActive) {
                if (stamped is SessionEvent.LessonStarted || stamped is SessionEvent.PracticeStarted ||
                    stamped is SessionEvent.SolvePlaybackStarted ||
                    stamped is SessionEvent.SessionRestored || stamped is SessionEvent.CheckpointRestored
                ) {
                    sessionId = UUID.randomUUID().toString()
                }
                // The open attempt keeps its id across a snapshot restore, so its STARTED and ENDED rows pair exactly.
                if (stamped is SessionEvent.SessionRestored) attemptId = stamped.snapshot.attemptId
                val attempts =
                    transition.effects.mapNotNull { effect ->
                        when (effect) {
                            is Effect.AttemptStarted -> {
                                if (effect.objectiveId.startsWith("skip-check-")) {
                                    null
                                } else {
                                    val id = UUID.randomUUID().toString()
                                    attemptId = id
                                    AttemptRecord.of(effect, sessionId, id)
                                }
                            }

                            is Effect.AttemptEnded -> {
                                if (effect.objectiveId.startsWith("skip-check-")) {
                                    attemptId = null
                                    null
                                } else {
                                    val id = attemptId ?: UUID.randomUUID().toString()
                                    attemptId = null
                                    val owner = if (effect.outcome == AttemptOutcome.ABANDONED) previousSessionId else sessionId
                                    AttemptRecord.of(effect, owner, id)
                                }
                            }

                            else -> {
                                null
                            }
                        }
                    }
                val snapshot = SessionSnapshot.of(transition.state, sessionId, contentRevision, attemptId)
                if (snapshot != null && repository != null && writer != null) {
                    writer.enqueue {
                        saveSnapshotNow(snapshot, attempts)
                    }
                } else if (attempts.isNotEmpty()) {
                    refreshAttemptsAfterWrite(attempts)
                }
            }
            val lesson = transition.state.lesson
            // In physical mode objectiveMet is only a prediction: completion waits for the Learner's word.
            val completed =
                if (transition.state.isPhysical) {
                    !before.physicalSolveConfirmed && transition.state.physicalSolveConfirmed
                } else {
                    transition.state.objectiveMet && (!before.objectiveMet || before.lesson?.id != lesson?.id)
                }
            if (completeLesson != null &&
                transition.state.kind?.isTaught == true &&
                lesson != null &&
                !lesson.id.value.startsWith("skip-check-") &&
                stamped !is SessionEvent.SessionRestored &&
                stamped !is SessionEvent.CheckpointRestored &&
                completed
            ) {
                val cube = transition.state.virtual
                val currentStages = stages
                val at = stamped.at
                val currentSessionId = sessionId
                val currentRevision = transition.state.revision
                if (writer != null) {
                    writer.enqueue {
                        val written = completeLesson.invoke(lesson, cube, currentStages, at, currentSessionId, currentRevision)
                        if (written is ProgressWrite.Written) {
                            refreshProgressAfterWrite(written.events)
                        }
                    }
                } else {
                    val written = completeLesson.invoke(lesson, cube, currentStages, at, currentSessionId, currentRevision)
                    if (written is ProgressWrite.Written) {
                        refreshProgressAfterWrite(written.events)
                    }
                }
            }
            transition.effects.filterIsInstance<Effect.PersistCheckpoint>().forEach { effect ->
                val dto = Checkpoint.of(effect, contentRevision.orEmpty())
                if (checkpoints != null) {
                    writer?.enqueue {
                        val saved =
                            try {
                                checkpoints.save(dto)
                            } catch (
                                cancelled: kotlinx.coroutines.CancellationException,
                            ) {
                                throw cancelled
                            } catch (_: Exception) {
                                CheckpointSave.Failed
                            }
                        if (saved is CheckpointSave.Failed) dispatch { SessionEvent.CheckpointSaveFailed(it) }
                    }
                }
            }
            transition.effects.filterIsInstance<Effect.UpdatePreference>().forEach { preferences?.update(it.preference) }
            transition
        }
}
