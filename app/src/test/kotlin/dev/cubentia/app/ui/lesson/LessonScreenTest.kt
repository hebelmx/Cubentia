package dev.cubentia.app.ui.lesson

import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAncestors
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.cubentia.app.content.CatalogEntry
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.content.LessonCatalog
import dev.cubentia.app.data.SerialWriter
import dev.cubentia.app.render.Net2DRenderer
import dev.cubentia.app.render.PreviewedMoveKey
import dev.cubentia.app.render.RenderedArrow
import dev.cubentia.app.render.RenderedArrowKey
import dev.cubentia.app.render.RenderedFovKey
import dev.cubentia.app.render.RenderedOrbitKey
import dev.cubentia.app.render.RenderedStickersKey
import dev.cubentia.app.render.StickerDimmedKey
import dev.cubentia.app.render.StickerHighlightedKey
import dev.cubentia.app.render.StickerPulsingKey
import dev.cubentia.app.render.gl.PresentationQueue
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.TickingClock
import dev.cubentia.app.session.oneLongStepLesson
import dev.cubentia.app.session.testBundle
import dev.cubentia.app.session.testFlags
import dev.cubentia.app.session.twoStepLesson
import dev.cubentia.app.session.whiteCrossLesson
import dev.cubentia.app.ui.a11y.assertNoMidWordBreaks
import dev.cubentia.app.ui.freecube.FreeCubeViewModel
import dev.cubentia.app.ui.freecube.MoveKeys
import dev.cubentia.app.ui.shell.AppShell
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.application.port.AttemptLoad
import dev.cubentia.application.port.AttemptRepository
import dev.cubentia.application.port.FlagLevel
import dev.cubentia.application.port.ProgressLoad
import dev.cubentia.application.port.ProgressRecord
import dev.cubentia.application.port.ProgressRepository
import dev.cubentia.application.port.ProgressSave
import dev.cubentia.application.port.SessionSnapshotRepository
import dev.cubentia.application.port.SnapshotLoad
import dev.cubentia.application.port.SnapshotSave
import dev.cubentia.application.session.AttemptOutcome
import dev.cubentia.application.session.AttemptRecord
import dev.cubentia.application.session.GuidedRecovery
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionSnapshot
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.session.reduce
import dev.cubentia.application.usecase.PlanRecovery
import dev.cubentia.application.usecase.StagePractice
import dev.cubentia.domain.appearance.StickerAppearance
import dev.cubentia.domain.content.AdaptiveThresholds
import dev.cubentia.domain.content.AlgorithmStatus
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.FaceletString
import dev.cubentia.domain.content.LessonId
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.cube.Axis
import dev.cubentia.domain.cube.CubeGeometry
import dev.cubentia.domain.cube.CubeRotation
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.input.GestureInterpreter
import dev.cubentia.domain.input.Vector3
import dev.cubentia.domain.input.ViewOrbit
import dev.cubentia.domain.input.ViewPose
import dev.cubentia.domain.lastlayer.RecognitionDiagram
import dev.cubentia.domain.lastlayer.RecognitionDiagramResult
import dev.cubentia.domain.playback.Demonstration
import dev.cubentia.domain.playback.DemonstrationResult
import dev.cubentia.domain.playback.PlaybackSpeed
import dev.cubentia.domain.predicate.Piece
import dev.cubentia.domain.tutor.AssistanceLevel
import dev.cubentia.domain.tutor.Certainty
import dev.cubentia.domain.tutor.HintLadder
import dev.cubentia.domain.tutor.HintRung
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.RecoveryPlan
import dev.cubentia.domain.tutor.RecoveryPlanner
import dev.cubentia.domain.tutor.TeachingMode
import dev.cubentia.domain.tutor.Tutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Instant

/** AC 2–4: Show me follows the Demonstration, Guide me reveals on request, and the Objective-met state. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class LessonScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test fun twoLookOfferAcceptsOnlyOnExplicitAction() = twoLookOfferScenario(accept = true)

    @Test fun twoLookPracticeFirstSolveResult() = twoLookPracticeResult(false)

    @Test fun twoLookPracticeHintResult() = twoLookPracticeResult(true)

    @Test fun twoLookPracticeMasteryMilestone() = twoLookPracticeResult(false, 1)

    @Test fun twoLookPracticeOffPathResult() = twoLookPracticeResult(false, offPath = true)

    @Test fun twoLookPracticePhysicalConfirmedMilestone() = twoLookPracticeResult(false, 1, physical = true)

    @Test fun twoLookPracticeAlreadyMasteredHasNoMilestone() = twoLookPracticeResult(false, 2)

    @Test fun twoLookPracticeUnfinishedLessonsHasNoMilestone() = twoLookPracticeResult(false, 1, completed = false)

    private fun twoLookPracticeResult(
        hint: Boolean,
        prior: Int = 0,
        physical: Boolean = false,
        offPath: Boolean = false,
        completed: Boolean = true,
    ) {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val ready = CatalogState.Ready(bundle)
        val authored = bundle.twoLookStages.first().lessons[1]
        val lesson = authored.copy(id = LessonId("practice-two-look"), completion = dev.cubentia.domain.predicate.CubeSolved)
        val entry = CatalogEntry(lesson, bundle.twoLookStages.first(), bundle.tutorConfig)
        val selectedAlgorithms =
            bundle.lessonAlgorithms.values.flatten().toSet().map { id ->
                (Notation.parse(bundle.algorithms.single { it.id == id }.notation) as NotationResult.Parsed).moves
            }
        val algorithms = if (offPath) listOf(listOf(FaceTurn(Face.U, Turn.CLOCKWISE))) else selectedAlgorithms
        val priorAttempts =
            (0 until prior).map {
                AttemptRecord(
                    "prior-$it",
                    "prior",
                    it.toLong(),
                    dev.cubentia.application.session.AttemptEvent.ENDED,
                    "practice-two-look",
                    AttemptOutcome.COMPLETED,
                    0,
                    0,
                    AssistanceLevel.REDUCED,
                    kotlin.time.Instant.fromEpochMilliseconds(0),
                )
            }
        val repository =
            object : AttemptRepository {
                override suspend fun all(): AttemptLoad = AttemptLoad.Found(priorAttempts)
            }
        val progressRepo =
            object : ProgressRepository {
                override suspend fun all(): ProgressLoad =
                    ProgressLoad.Found(
                        if (completed) {
                            bundle.twoLookStages
                                .flatMap {
                                    it.lessons
                                }.map { ProgressEvent.LessonCompleted(it.id) }
                        } else {
                            emptyList()
                        },
                    )

                override suspend fun append(records: List<ProgressRecord>): ProgressSave = ProgressSave.Saved
            }
        val localHost =
            SessionHost(TickingClock(), Dispatchers.Default.limitedParallelism(1), attempts = repository, progress = progressRepo)
        runBlocking { localHost.restore(bundle) }
        var practiceAgain = 0
        rule.setContent {
            CubentiaTheme {
                LessonScreen(
                    localHost,
                    entry,
                    ready.strings,
                    emptyList(),
                    {},
                    onPracticeNewScramble = { practiceAgain++ },
                    isPractice = true,
                    twoLookPractice = true,
                    twoLookAlgorithms = algorithms,
                    twoLookStages = bundle.twoLookStages,
                )
            }
        }
        rule.waitUntil(5_000) { localHost.state.value.kind == SessionKind.PRACTICE }
        runBlocking {
            if (physical) {
                localHost.dispatch { SessionEvent.ModeSwitched(dev.cubentia.application.session.CubeMode.PHYSICAL, it) }
                localHost.dispatch { SessionEvent.PhysicalConfirmed(at = it) }
            }
            if (hint) localHost.dispatch { SessionEvent.HintRequested(it) }
            (Notation.parse(authored.demonstration) as NotationResult.Parsed).moves.forEach { move ->
                localHost.dispatch {
                    if (physical) SessionEvent.PhysicalConfirmed(move, it) else SessionEvent.MoveCommitted(move, it)
                }
            }
        }
        if (physical) {
            rule.onNodeWithTag("lesson:yesItsSolved").performScrollTo().performClick()
            // The result line waits for the confirmation, which the host reduces on its background dispatcher.
            rule.waitUntil(5_000) { localHost.state.value.physicalSolveConfirmed }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("lesson:twoLookResult").assertTextContains(
            if (hint ||
                offPath
            ) {
                "Solved. Only 2-look algorithms with no hints count toward mastery."
            } else {
                "Last layer solved with 2-look, no hints."
            },
        )
        if (completed && prior == 1 && !hint && !offPath) {
            // Physical confirmation dispatches on the host's background dispatcher; Compose idleness
            // alone does not wait for the attempt log update and its milestone recomposition.
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag("milestone:headline").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("milestone:headline").assertTextContains("2-look last layer mastered!")
            rule.onNodeWithTag("milestone:nextStage").assertDoesNotExist()
            rule.onNodeWithTag("milestone:practice").performClick()
            rule.runOnIdle { assertEquals(1, practiceAgain) }
        } else {
            rule.onNodeWithTag("milestone:overlay").assertDoesNotExist()
        }
    }

    @Test fun lastTwoLookLessonTriggersMasteryOnce() {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val ready = CatalogState.Ready(bundle)
        val lessons = bundle.twoLookStages.flatMap { it.lessons }
        val entry = ready.find(lessons.last().id)!!
        val events = lessons.dropLast(1).map { ProgressEvent.LessonCompleted(it.id) }.toMutableList<ProgressEvent>()
        val progressRepo =
            object : ProgressRepository {
                override suspend fun all(): ProgressLoad = ProgressLoad.Found(events.toList())

                override suspend fun append(records: List<ProgressRecord>): ProgressSave {
                    events.addAll(records.map { it.event })
                    return ProgressSave.Saved
                }
            }
        val prior =
            (0..1).map { index ->
                AttemptRecord(
                    "prior-$index",
                    "prior",
                    index.toLong(),
                    dev.cubentia.application.session.AttemptEvent.ENDED,
                    "practice-two-look",
                    AttemptOutcome.COMPLETED,
                    0,
                    0,
                    AssistanceLevel.REDUCED,
                    Instant.fromEpochMilliseconds(0),
                )
            }
        val repo =
            object : AttemptRepository {
                override suspend fun all(): AttemptLoad = AttemptLoad.Found(prior)
            }
        val localHost =
            SessionHost(
                TickingClock(),
                Dispatchers.Default.limitedParallelism(1),
                attempts = repo,
                progress = progressRepo,
                completeLesson =
                    dev.cubentia.application.usecase
                        .CompleteLesson(progressRepo),
            )
        runBlocking { localHost.restore(bundle) }
        var epoch by mutableStateOf(0)
        rule.setContent {
            CubentiaTheme {
                androidx.compose.runtime.key(epoch) {
                    LessonScreen(
                        localHost,
                        entry,
                        ready.strings,
                        TeachingMode.entries,
                        {},
                        isTwoLook = true,
                        twoLookStages = bundle.twoLookStages,
                    )
                }
            }
        }
        rule.waitUntil(5_000) { localHost.state.value.kind == SessionKind.TWO_LOOK }
        runBlocking {
            (Notation.parse(entry.lesson.demonstration) as NotationResult.Parsed).moves.forEach { move ->
                localHost.dispatch { SessionEvent.MoveCommitted(move, it) }
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("milestone:headline").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("milestone:headline").assertTextContains("2-look last layer mastered!")
        assertTrue(localHost.progressEvents.value.any { it is ProgressEvent.LessonCompleted && it.lessonId == entry.lesson.id })
        assertTrue(
            dev.cubentia.domain.tutor.TwoLookMastery
                .evaluate(
                    bundle.twoLookStages,
                    localHost.attemptRecords.value,
                    localHost.progressEvents.value,
                    2,
                ).mastered,
        )
        rule.runOnIdle { epoch++ }
        rule.waitForIdle()
        rule.onNodeWithTag("milestone:overlay").assertDoesNotExist()
    }

    @Test fun twoLookOfferDeclinesWithoutWriting() = twoLookOfferScenario(accept = false)

    @Test fun twoLookNextDoesNotAcceptOffer() = twoLookOfferScenario(accept = null)

    @Test fun twoLookAlreadyLearnedHasNoOffer() = twoLookOfferScenario(accept = null, alreadyLearned = true)

    @Test fun twoLookOfferStaysWithErrorWhenWriteFails() = twoLookOfferScenario(accept = true, writeFails = true)

    private fun twoLookOfferScenario(
        accept: Boolean?,
        alreadyLearned: Boolean = false,
        writeFails: Boolean = false,
    ) {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val ready = CatalogState.Ready(bundle)
        val entry =
            ready.find(
                bundle.twoLookStages
                    .first()
                    .lessons
                    .first()
                    .id,
            )!!
        val host = SessionHost(TickingClock())
        val ids = bundle.lessonAlgorithms.getValue(entry.lesson.id)
        val algorithm = bundle.algorithms.single { it.id == ids.first() }
        val diagram =
            (
                RecognitionDiagram.derive(
                    algorithm,
                ) as RecognitionDiagramResult.Derived
            ).diagram
        var writes = 0
        runBlocking {
            host.restore(bundle)
            if (alreadyLearned) ids.forEach { host.setAlgorithmStatus(it, AlgorithmStatus.LEARNED) }
        }
        rule.setContent {
            CubentiaTheme {
                LessonScreen(
                    host,
                    entry,
                    ready.strings,
                    TeachingMode.entries,
                    {},
                    isTwoLook = true,
                    recognition = diagram,
                    offerAlgorithms = if (alreadyLearned) emptyList() else ids,
                    onAddToLearning = {
                        writes++
                        !writeFails && ids.map { host.setAlgorithmStatus(it, AlgorithmStatus.LEARNING) }.all { it }
                    },
                )
            }
        }
        rule.waitUntil(5_000) {
            host.state.value.kind == SessionKind.TWO_LOOK &&
                rule.onAllNodesWithTag("lesson:panel").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        assertEquals(SessionKind.TWO_LOOK, host.state.value.kind)
        rule.onNodeWithTag("lesson:recognition").assertExists()
        rule.onNodeWithTag("lesson:twoLookOffer").assertDoesNotExist()
        rule.onNodeWithTag("lesson:modeSwitcher").assertExists()
        rule.onNodeWithTag("lesson:hint").assertExists()
        runBlocking {
            (Notation.parse(entry.lesson.demonstration) as NotationResult.Parsed).moves.forEach { move ->
                host.dispatch { SessionEvent.MoveCommitted(move, it) }
            }
        }
        rule.waitForIdle()
        assertEquals(0, writes)
        if (accept == null) {
            if (alreadyLearned) rule.onNodeWithTag("lesson:twoLookOffer").assertDoesNotExist()
            rule.onNodeWithTag("lesson:next").performScrollTo().performClick()
            assertEquals(0, writes)
            val statuses = runBlocking { host.algorithmStatuses.first() }
            assertEquals(if (alreadyLearned) AlgorithmStatus.LEARNED else null, statuses[ids.first()])
            return
        }
        rule.onNodeWithTag(if (accept) "lesson:twoLookOffer:add" else "lesson:twoLookOffer:decline").performScrollTo().performClick()
        rule.waitForIdle()
        if (writeFails) {
            rule.onNodeWithTag("lesson:twoLookOffer").assertExists()
            rule.onNodeWithTag("lesson:twoLookOffer:failed").assertExists()
            rule.onNodeWithTag("lesson:twoLookOffer:add").assertExists()
            assertEquals(1, writes)
            assertEquals(null, runBlocking { host.algorithmStatuses.first() }[ids.first()])
            return
        }
        rule.onNodeWithTag("lesson:twoLookOffer").assertDoesNotExist()
        assertEquals(if (accept) 1 else 0, writes)
        val statuses = runBlocking { host.algorithmStatuses.first() }
        assertEquals(if (accept) AlgorithmStatus.LEARNING else null, statuses[ids.first()])
    }

    @Test fun `Course Lesson replaces practice even when its Lesson id is identical`() {
        val ready = CatalogState.Ready((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle)
        val entry = ready.lessons.first()
        runBlocking {
            host.restore(ready.bundle)
            host.dispatch { SessionEvent.PracticeStarted(entry.lesson, entry.tutorConfig, it) }
        }
        rule.setContent {
            CubentiaTheme { LessonScreen(host, entry, ready.strings, TeachingMode.entries, {}) }
        }
        rule.waitUntil(5000) { host.state.value.kind == dev.cubentia.application.session.SessionKind.LESSON }
        rule.onNodeWithTag("lesson:modeSwitcher").assertExists()
    }

    @Test
    fun restoredLessonIsKeptBeforeStartCheck() {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val ready = CatalogState.Ready(bundle)
        val entry = ready.lessons.first()
        val original =
            reduce(
                reduce(
                    SessionState.IDLE,
                    SessionEvent.LessonStarted(entry.lesson, entry.tutorConfig, Instant.fromEpochMilliseconds(0)),
                ).state,
                SessionEvent.MoveCommitted(FaceTurn(Face.R, Turn.CLOCKWISE), Instant.fromEpochMilliseconds(1)),
            ).state
        val snapshot =
            checkNotNull(
                SessionSnapshot.of(original, "old", bundle.contentRevision),
            )
        val repository =
            object : SessionSnapshotRepository {
                override suspend fun clear(attempts: List<dev.cubentia.application.session.AttemptRecord>) =
                    dev.cubentia.application.port.SnapshotSave.Saved

                override suspend fun latest() = SnapshotLoad.Found(snapshot)

                override suspend fun save(
                    snapshot: SessionSnapshot,
                    attempts: List<AttemptRecord>,
                ) = SnapshotSave.Saved
            }
        val writer = SerialWriter()
        val restoringHost =
            SessionHost(
                TickingClock(),
                Dispatchers.Default.limitedParallelism(1),
                repository,
                writer,
            )
        try {
            rule.setContent {
                CubentiaTheme {
                    LessonScreen(restoringHost, entry, ready.strings, TeachingMode.entries, {})
                }
            }
            rule.waitForIdle()
            assertFalse(restoringHost.state.value.isActive)
            runBlocking { restoringHost.restore(bundle) }
            rule.waitForIdle()
            assertEquals(original.history, restoringHost.state.value.history)
            assertEquals(1L, restoringHost.state.value.revision)
        } finally {
            runBlocking { writer.close() }
        }
    }

    @Test fun contentChangedCheckpointShowsNoteAndKeepsStoredCube() {
        val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val ready = CatalogState.Ready(bundle)
        val entry = ready.lessons.single { it.lesson.id.value == "lesson-02-05" }
        val start = reduce(SessionState.IDLE, SessionEvent.LessonStarted(entry.lesson, entry.tutorConfig, Instant.fromEpochMilliseconds(0)))
        val moves =
            (
                dev.cubentia.domain.cube.Notation
                    .parse(
                        entry.lesson.steps
                            .first()
                            .moves,
                    ) as
                    dev.cubentia.domain.cube.NotationResult.Parsed
            ).moves
        val storedCube = moves.fold(start.state.virtual) { cube, move -> cube.apply(move) }
        val checkpoint =
            dev.cubentia.application.session.Checkpoint
                .of(
                    start.effects.filterIsInstance<dev.cubentia.application.session.Effect.PersistCheckpoint>().single(),
                    "old-content",
                ).copy(
                    cube =
                        dev.cubentia.domain.content.FaceletString
                            .encode(storedCube.toFacelets()),
                    history =
                        dev.cubentia.domain.cube.Notation
                            .format(moves),
                )
        val writer = SerialWriter()
        val repository =
            object : dev.cubentia.application.port.CheckpointRepository {
                override suspend fun clear() = dev.cubentia.application.port.CheckpointSave.Saved

                override suspend fun find(kind: SessionKind) =
                    dev.cubentia.application.port.CheckpointLoad
                        .Found(checkpoint)

                override suspend fun save(checkpoint: dev.cubentia.application.session.Checkpoint) =
                    dev.cubentia.application.port.CheckpointSave.Saved
            }
        val restoringHost =
            SessionHost(TickingClock(), Dispatchers.Default.limitedParallelism(1), writer = writer, checkpoints = repository)
        try {
            runBlocking {
                restoringHost.restore(bundle)
                restoringHost.awaitRestored()
            }
            rule.setContent { CubentiaTheme { LessonScreen(restoringHost, entry, ready.strings, TeachingMode.entries, {}) } }
            rule.waitForIdle()
            rule
                .onNodeWithTag(
                    "lesson:restoreNote",
                ).assertTextEquals("This lesson was updated. We've restarted it with your cube as it was.")
            rule.onNodeWithTag("lesson:stepNumber").assertTextEquals("Step 2 of 4")
            assertEquals(storedCube, restoringHost.state.value.virtual)
            assertTrue(
                restoringHost.state.value.history.done
                    .isEmpty(),
            )
        } finally {
            runBlocking { writer.close() }
        }
    }

    /**
     * Restores [crossLesson] at the guide level from a content-changed Checkpoint whose stored cube is the
     * authored entry after [stored], then opens the screen on it.
     */
    private fun openRestoredCross(stored: String) {
        runBlocking { catalog.load() }
        val ready = catalog.state.value as CatalogState.Ready
        val shipped = ready.lessons.single { it.lesson.id == crossLesson.id }
        val config = shipped.tutorConfig.copy(adaptive = AdaptiveThresholds(0, 0, 0, 2))
        val started = reduce(SessionState.IDLE, SessionEvent.LessonStarted(crossLesson, config, Instant.fromEpochMilliseconds(0), true))
        val moves = (Notation.parse(stored) as dev.cubentia.domain.cube.NotationResult.Parsed).moves
        val history = moves.fold(started.state.history) { h, move -> h.commit(move) }
        val checkpoint =
            dev.cubentia.application.session.Checkpoint.of(
                dev.cubentia.application.session.Effect.PersistCheckpoint(
                    1,
                    1,
                    crossLesson.id.value,
                    crossLesson.stageId.value,
                    history,
                    TeachingMode.GUIDE_ME,
                    true,
                    Instant.fromEpochMilliseconds(0),
                ),
                "old-content",
            )
        runBlocking { host.dispatch { SessionEvent.CheckpointRestored(checkpoint, crossLesson, config, "new-content", it) } }
        val restored = host.state.value
        assertEquals(history.state, restored.entry)
        assertNotEquals("the stored cube is not the authored entry", restored.pathEntry, restored.entry)
        open(crossLesson.id.value, adaptiveAssistance = true, thresholds = AdaptiveThresholds(0, 0, 0, 2))
        assertEquals(AssistanceLevel.GUIDE, host.state.value.assistance)
        assertEquals(HintRung.TARGET, host.state.value.shownRung)
    }

    @Test fun `restored on path mid lesson the arrow and guide chip follow the authored path`() {
        openRestoredCross("F2")
        assertEquals(1, host.state.value.stepIndex)
        node("lesson:stepNumber").assertTextEquals("Step 2 of 4")
        assertEquals(RenderedArrow("R2", 1f), node("cube3d").fetchSemanticsNode().config[RenderedArrowKey])
        assertEquals(listOf("moveChip:R2"), tagsStartingWith("moveChip:"))
    }

    @Test fun `restored off path shows no arrow, no guide chip and the off path Assistance line`() {
        openRestoredCross("R")
        assertEquals(null, node("cube3d").fetchSemanticsNode().config.getOrNull(RenderedArrowKey))
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
        node("lesson:assistance")
            .performScrollTo()
            .assertTextContains("You're off the path now — Undo back to it, and I'll show one turn at a time again.")
    }

    private val host = SessionHost(TickingClock())
    private lateinit var accessibilityHost: android.view.View

    /** The shipped four-step `lesson-02-05` (F2 R2 B2 L2), moved into the test Stage with no prerequisite. */
    private val crossLesson =
        (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded)
            .bundle.stages
            .flatMap { it.lessons }
            .single { it.id.value == "lesson-02-05" }
            .copy(stageId = StageId("stage-01-basics"), prerequisites = emptyList())

    /** The shipped `lesson-02-04` (U' R' U, then F'), whose first step has no target of its own. */
    private val flippedEdgeLesson =
        (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded)
            .bundle.stages
            .flatMap { it.lessons }
            .single { it.id.value == "lesson-02-04" }
            .copy(stageId = StageId("stage-01-basics"), prerequisites = emptyList())

    /** The shipped `lesson-03-01` (R' D' R), whose entry has the cross solved, moved into the test Stage with no prerequisite. */
    private val cornerLesson =
        (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded)
            .bundle.stages
            .flatMap { it.lessons }
            .single { it.id.value == "lesson-03-01" }
            .copy(stageId = StageId("stage-01-basics"), prerequisites = emptyList())
    private val catalog =
        LessonCatalog.of(
            ContentLoadResult.Loaded(
                testBundle(whiteCrossLesson(), twoStepLesson(), oneLongStepLesson(), crossLesson, flippedEdgeLesson, cornerLesson),
            ),
        )
    private var closed = 0
    private var practiceNewScrambleClicked = 0

    /** Whether [open]'s Lesson screen is in the composition; false and true again leaves and reopens it. */
    private var screenShown by mutableStateOf(true)

    /** The Lesson screen alone for [lessonId]. */
    private fun open(
        lessonId: String,
        modes: List<TeachingMode> = TeachingMode.entries,
        planRecovery: PlanRecovery = PlanRecovery(),
        adaptiveAssistance: Boolean = false,
        adaptiveLevel: FlagLevel = if (adaptiveAssistance) FlagLevel.GA else FlagLevel.OFF,
        thresholds: AdaptiveThresholds? = null,
        fontScale: Float = 1f,
        testMe: FlagLevel = FlagLevel.GA,
    ) {
        runBlocking { catalog.load() }
        val ready = catalog.state.value as CatalogState.Ready
        val shipped = ready.lessons.single { it.lesson.id.value == lessonId }
        val entry = thresholds?.let { shipped.copy(tutorConfig = shipped.tutorConfig.copy(adaptive = it)) } ?: shipped
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            val density = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit
                        .Density(density.density, fontScale = fontScale),
            ) {
                CubentiaTheme {
                    if (screenShown) {
                        LessonScreen(
                            host = host,
                            entry = entry,
                            strings = ready.strings,
                            modes = modes,
                            onClose = { closed++ },
                            planRecovery = planRecovery,
                            adaptiveAssistance = adaptiveLevel,
                            testMe = testMe,
                            onPracticeNewScramble = { practiceNewScrambleClicked++ },
                        )
                    }
                }
            }
        }
        rule.waitUntil(5_000) {
            host.state.value.lesson
                ?.id
                ?.value == lessonId &&
                rule.onAllNodesWithTag("lesson:panel").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w640dp-h240dp")
    fun `a short window keeps the cube at its minimum and every Move key reachable`() = assertShortStage(fontScale = 1f)

    @Test
    @Config(qualifiers = "w640dp-h240dp")
    fun `a short window at 200 percent type keeps the cube at its minimum and every Move key reachable`() = assertShortStage(fontScale = 2f)

    /**
     * In a stage too short for the cube's 96dp minimum plus a key row, the stage scrolls: the cube
     * keeps its minimum, and every Move key (with the extra rows open too) can be scrolled into view.
     */
    private fun assertShortStage(fontScale: Float) {
        open(whiteCrossLesson().id.value, fontScale = fontScale)
        switchTo(TeachingMode.LET_ME_TRY)
        node("cube3d").assertHeightIsAtLeast(96.dp)

        fun reach(moves: List<Move>) =
            moves.forEach {
                assertFullyVisible(scrolledIntoView("moveKey:${Notation.format(it)}").assertHeightIsAtLeast(48.dp))
            }
        reach(MoveKeys.face + MoveKeys.rotation)
        assertFullyVisible(scrolledIntoView("moveKey:more")).performClick()
        rule.waitForIdle()
        node("cube3d").assertHeightIsAtLeast(96.dp)
        reach(MoveKeys.wide + MoveKeys.slice)
    }

    /** Fails unless [key] is whole on screen inside the Lesson stage: no viewport clips it and it does not spill out of the stage. */
    private fun assertFullyVisible(key: SemanticsNodeInteraction): SemanticsNodeInteraction {
        val visible = key.fetchSemanticsNode().boundsInRoot
        val whole = key.wholeBounds()
        assertTrue("key clipped: visible $visible of $whole", visible.height >= whole.height - 0.5f && visible.width >= whole.width - 0.5f)
        val stage = node("lesson:stage").fetchSemanticsNode().boundsInRoot
        assertTrue("key at $visible spills out of the stage $stage", stage.intersect(visible) == visible)
        return key
    }

    /** The node's bounds in root pixels, ignoring any clipping. */
    private fun SemanticsNodeInteraction.wholeBounds(): Rect =
        with(rule.density) { getUnclippedBoundsInRoot().let { Rect(it.left.toPx(), it.top.toPx(), it.right.toPx(), it.bottom.toPx()) } }

    /** How far to scroll so [start]..[end] lies inside [viewStart]..[viewEnd]. */
    private fun scrollDelta(
        start: Float,
        end: Float,
        viewStart: Float,
        viewEnd: Float,
    ): Float =
        when {
            start < viewStart -> start - viewStart
            end > viewEnd -> end - viewEnd
            else -> 0f
        }

    /**
     * Scrolls every scrollable ancestor of [tag], outermost first, by just enough to bring the node
     * into that ancestor's viewport, as a Learner would to reach it. (`performScrollTo` only scrolls
     * the closest ancestor and cannot see a node its outer viewports clip away entirely.)
     */
    private fun scrolledIntoView(tag: String): SemanticsNodeInteraction {
        val scrollers = node(tag).onAncestors().filter(hasScrollAction())
        for (i in scrollers.fetchSemanticsNodes().indices.reversed()) {
            val viewport = scrollers[i].fetchSemanticsNode().boundsInRoot
            val target = node(tag).wholeBounds()
            val dx = scrollDelta(target.left, target.right, viewport.left, viewport.right)
            val dy = scrollDelta(target.top, target.bottom, viewport.top, viewport.bottom)
            if (dx != 0f || dy != 0f) scrollers[i].performSemanticsAction(SemanticsActions.ScrollBy) { it(dx, dy) }
            rule.waitForIdle()
        }
        return node(tag)
    }

    @Test
    fun `lesson twist commits through the session and drains to the virtual state like the Move key`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        val before = host.state.value
        node("cube3d").performTouchInput {
            down(0, center - Offset(50f, 0f))
            down(1, center + Offset(50f, 0f))
            moveTo(0, center - Offset(35f, 35f), delayMillis = 0)
            moveTo(1, center + Offset(35f, 35f))
            up(0)
            up(1)
        }
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        val z = CubeRotation(Axis.Z, Turn.CLOCKWISE)
        assertEquals(before.virtual.apply(z), host.state.value.virtual)
        assertEquals(before.history.done + z, host.state.value.history.done)
        assertNetMatchesSession("gesture drains to the committed virtual state")
        node("toolbar:undo").performClick()
        rule.waitUntil(5_000) {
            host.state.value.history.done
                .isEmpty()
        }
        node("moveKey:z").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        assertEquals(before.virtual.apply(z), host.state.value.virtual)
        assertNetMatchesSession("Move key and gesture agree")
    }

    @Test
    fun `lesson layer-turn drag commits through the session like the Move key`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        val before = host.state.value
        val pose = renderedPose()
        // Across the top of the front face, right to left: a U turn.
        val from = Vector3(0.0, 1.0, 1.5)

        fun offset(point: Vector3): Offset = pose.project(point).let { Offset(it.x.toFloat(), it.y.toFloat()) }
        node("cube3d").performTouchInput {
            down(offset(from))
            moveTo(offset(from + Vector3(-1.0, 0.0, 0.0)))
            up()
        }
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        val u = FaceTurn(Face.U, Turn.CLOCKWISE)
        assertEquals(before.virtual.apply(u), host.state.value.virtual)
        assertEquals(before.history.done + u, host.state.value.history.done)
        assertNetMatchesSession("drag drains to the committed virtual state")
        node("toolbar:undo").performClick()
        rule.waitUntil(5_000) {
            host.state.value.history.done
                .isEmpty()
        }
        node("moveKey:U").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        assertEquals(before.virtual.apply(u), host.state.value.virtual)
        assertNetMatchesSession("Move key and drag agree")
    }

    @Test
    fun `compact lesson drag near the silhouette edge is picked at the rendered FOV`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        val before = host.state.value
        val pose = renderedPose()
        assertEquals(34.0, pose.fovDegrees, 0.0)
        // Inside the front-bottom-left corner sticker: on the cube as drawn at 34°, off it under the default 38°.
        val from = Vector3(-1.36, -1.36, 1.0 + CubeGeometry.STICKER_LIFT)
        val start = pose.project(from)
        assertTrue(GestureInterpreter.startsOnCube(start, pose))
        assertFalse(GestureInterpreter.startsOnCube(start, pose.copy(fovDegrees = 38.0)))

        fun offset(point: Vector3): Offset = pose.project(point).let { Offset(it.x.toFloat(), it.y.toFloat()) }
        node("cube3d").performTouchInput {
            down(offset(from))
            moveTo(offset(from + Vector3(1.0, 0.0, 0.0)))
            up()
        }
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        // Along the bottom row, left to right: a D turn.
        val d = FaceTurn(Face.D, Turn.CLOCKWISE)
        assertEquals(before.history.done + d, host.state.value.history.done)
        assertEquals(before.virtual.apply(d), host.state.value.virtual)
        node("toolbar:undo").performClick()
        rule.waitUntil(5_000) {
            host.state.value.history.done
                .isEmpty()
        }
        node("moveKey:D").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        assertEquals(before.virtual.apply(d), host.state.value.virtual)
        assertNetMatchesSession("Move key and edge drag agree")
    }

    @Test
    fun `locked drag hides the teaching arrow until cancellation and physical mode blocks preview`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        val stage = node("cube3d")
        val expectedArrow = stage.fetchSemanticsNode().config[RenderedArrowKey]

        fun dragAndHold() {
            val pose = renderedPose()

            fun offset(x: Double): Offset = pose.project(Vector3(x, 1.0, 1.5)).let { Offset(it.x.toFloat(), it.y.toFloat()) }
            stage.performTouchInput {
                down(offset(0.0))
                moveTo(offset(-0.8))
            }
        }

        val before = host.state.value.history
        dragAndHold()
        val held = stage.fetchSemanticsNode().config
        assertEquals("U", held[PreviewedMoveKey].notation)
        assertEquals(null, held.getOrNull(RenderedArrowKey))
        stage.performTouchInput { cancel() }
        assertEquals(expectedArrow, stage.fetchSemanticsNode().config[RenderedArrowKey])
        assertEquals(before, host.state.value.history)

        runBlocking {
            host.dispatch { SessionEvent.ModeSwitched(dev.cubentia.application.session.CubeMode.PHYSICAL, it) }
        }
        rule.waitForIdle()
        node("moveKey:U").assertDoesNotExist()
        val physical = host.state.value
        dragAndHold()
        assertEquals(null, stage.fetchSemanticsNode().config.getOrNull(PreviewedMoveKey))
        stage.performTouchInput { up() }
        assertEquals(physical, host.state.value)
    }

    @Test
    fun `lesson view controls rotate and reset the camera without touching the session`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        val before = host.state.value
        val from = Vector3(0.0, 1.0, 1.5)
        val u = FaceTurn(Face.U, Turn.CLOCKWISE)

        fun dragU(orbit: ViewOrbit) {
            val pose = renderedPose(orbit)

            fun offset(point: Vector3): Offset = pose.project(point).let { Offset(it.x.toFloat(), it.y.toFloat()) }
            node("cube3d").performTouchInput {
                down(offset(from))
                moveTo(offset(from + Vector3(-1.0, 0.0, 0.0)))
                up()
            }
        }
        node("stage:viewRotated").assertDoesNotExist()
        node("stage:viewMenu").performClick()
        node("viewRotate:right").performClick()
        rule.waitForIdle()
        assertEquals("rotating the view changes no Cube State", before.virtual, host.state.value.virtual)
        assertEquals("rotating the view records no Move", before.history, host.state.value.history)
        // The drag lands where the rotated camera projects the top-front edge: the Lesson cube uses that orbit.
        dragU(ViewOrbit.DEFAULT.rotated(-ViewOrbit.STEP_DEGREES, 0.0))
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        assertEquals(before.virtual.apply(u), host.state.value.virtual)
        node("stage:viewRotated").assertIsEnabled().performClick()
        rule.waitForIdle()
        node("stage:viewRotated").assertDoesNotExist()
        assertEquals("resetting the view records no Move", listOf(u), host.state.value.history.done)
        dragU(ViewOrbit.DEFAULT)
        rule.waitUntil(5_000) { host.state.value.history.done.size == 2 }
        assertEquals(before.virtual.apply(u).apply(u), host.state.value.virtual)
        assertNetMatchesSession("view controls leave the cube in step with the session")
    }

    private fun renderedPose(expectedOrbit: ViewOrbit? = null): ViewPose {
        val cube = node("cube3d").fetchSemanticsNode()
        val orbit = cube.config[RenderedOrbitKey]
        expectedOrbit?.let { assertEquals(it, orbit) }
        return ViewPose(cube.size.width, cube.size.height, orbit.eye(), cube.config[RenderedFovKey])
    }

    @Test
    fun compactVirtualGuideMeFitsLargerCube() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.GUIDE_ME)
        assertCompactVirtualCubeFits()
    }

    @Test
    fun compactVirtualLetMeTryFitsLargerCubeAt200PercentFont() {
        open(whiteCrossLesson().id.value, fontScale = 2f)
        switchTo(TeachingMode.LET_ME_TRY)
        assertCompactVirtualCubeFits()
    }

    @Test
    fun compactLessonRestoresDefaultFovAndCanvasInPhysicalMode() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.GUIDE_ME)
        assertEquals(34.0, renderedPose().fovDegrees, 0.0)
        runBlocking {
            host.dispatch { SessionEvent.ModeSwitched(dev.cubentia.application.session.CubeMode.PHYSICAL, it) }
        }
        rule.waitForIdle()
        assertEquals(38.0, renderedPose().fovDegrees, 0.0)
        val canvas = node("cube3d").getUnclippedBoundsInRoot()
        assertEquals(275.dp, canvas.bottom - canvas.top)
        val stage = node("lesson:stage").getUnclippedBoundsInRoot()
        // The existing physical instruction takes space above the stage.
        assertEquals(351.dp, stage.bottom - stage.top)
        runBlocking {
            host.dispatch { SessionEvent.ModeSwitched(dev.cubentia.application.session.CubeMode.VIRTUAL, it) }
        }
        rule.waitForIdle()
        assertEquals(34.0, renderedPose().fovDegrees, 0.0)
    }

    @Test
    @Config(qualifiers = "w600dp-h960dp")
    fun mediumVirtualLessonKeepsDefaultFov() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.GUIDE_ME)
        assertEquals(38.0, renderedPose().fovDegrees, 0.0)
    }

    /** GH #558: a header grown by 200% type and the View rotated badge leaves both Move key rows whole on screen. */
    @Test
    @Config(qualifiers = "w384dp-h700dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a rotated view at 200 percent type keeps both Move key rows whole`() = assertRotatedKeys(fontScale = 2f)

    @Test
    @Config(qualifiers = "w384dp-h700dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a rotated view at 100 percent type keeps both Move key rows whole`() = assertRotatedKeys(fontScale = 1f)

    private fun assertRotatedKeys(fontScale: Float) {
        open(whiteCrossLesson().id.value, fontScale = fontScale)
        switchTo(TeachingMode.LET_ME_TRY)
        node("stage:viewMenu").performClick()
        node("viewRotate:left").performClick()
        rule.waitForIdle()
        node("stage:viewRotated").assertIsDisplayed()
        assertFullyVisible(node("moveKey:U"))
        assertFullyVisible(node("moveKey:x"))
        node("cube3d").assertHeightIsAtLeast(96.dp)
        val panel = node("lesson:panel").getUnclippedBoundsInRoot()
        assertTrue("panel $panel kept", panel.bottom - panel.top >= 144.dp)
        val grown = node("lesson:stage").getUnclippedBoundsInRoot()
        switchTo(TeachingMode.SHOW_ME)
        val shown = node("lesson:stage").getUnclippedBoundsInRoot()
        if (fontScale > 1f) assertTrue("Show me $shown returns to the base height from $grown", shown.height < grown.height)
    }

    private fun assertCompactVirtualCubeFits() {
        val stage = node("lesson:stage").getUnclippedBoundsInRoot()
        val canvas = node("cube3d").getUnclippedBoundsInRoot()
        val canvasHeightDp = (canvas.bottom - canvas.top).value
        val pose = renderedPose()
        assertEquals(360.dp, stage.bottom - stage.top)
        assertEquals(34.0, pose.fovDegrees, 0.0)

        val extent = 1.0 + CubeGeometry.STICKER_LIFT
        val axes = listOf(-extent, extent)
        val corners = axes.flatMap { x -> axes.flatMap { y -> axes.map { z -> Vector3(x, y, z) } } }
        val projected = corners.map(pose::project)
        assertTrue(projected.all { it.x in 0.0..pose.width.toDouble() && it.y in 0.0..pose.height.toDouble() })

        val sphereAngle = kotlin.math.asin(Vector3(extent, extent, extent).length() / pose.eye.length())
        assertTrue(sphereAngle < Math.toRadians(pose.fovDegrees / 2))

        val height = projected.maxOf { it.y } - projected.minOf { it.y }
        val baselineCanvasHeight = (pose.height * (canvasHeightDp - 8f) / canvasHeightDp).toInt()
        val baseline = corners.map(pose.copy(height = baselineCanvasHeight, fovDegrees = 38.0)::project)
        val baselineHeight = baseline.maxOf { it.y } - baseline.minOf { it.y }
        assertTrue("Silhouette grew from $baselineHeight to $height px", height >= baselineHeight * 1.15)
        val silhouetteDp = height * canvasHeightDp / pose.height
        assertTrue("Silhouette height was $silhouetteDp dp", silhouetteDp >= 156)

        assertCubeDoesNotOverlapControls()
        node("stage:viewMenu").performClick()
        node("viewRotate:left").performClick()
        node("stage:viewRotated").assertIsDisplayed()
        assertCubeDoesNotOverlapControls()
    }

    private fun assertCubeDoesNotOverlapControls() {
        val cube = node("cube3d").fetchSemanticsNode().boundsInRoot
        val controls =
            rule
                .onAllNodes(
                    SemanticsMatcher("stage controls") { node ->
                        val tag = node.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
                        tag.startsWith("moveKey:") || tag.startsWith("toolbar:") || tag == "stage:viewRotated" ||
                            tag == "stage:frame"
                    },
                    useUnmergedTree = true,
                ).fetchSemanticsNodes()
        assertTrue(controls.isNotEmpty())
        assertTrue(
            "the frame badge is checked",
            controls.any { it.config[SemanticsProperties.TestTag] == "stage:frame" && !it.boundsInRoot.isEmpty },
        )
        controls.forEach { control ->
            val bounds = control.boundsInRoot
            if (!bounds.isEmpty) {
                assertFalse("${control.config[SemanticsProperties.TestTag]} overlaps the cube", cube.overlaps(bounds))
            }
        }
    }

    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun stickersWith(key: SemanticsPropertyKey<Boolean>): Set<String> =
        node("cube3d")
            .fetchSemanticsNode()
            .config[RenderedStickersKey]
            .mapIndexedNotNull { index, draw ->
                val flag =
                    when (key) {
                        StickerDimmedKey -> draw.dimmed
                        StickerHighlightedKey -> draw.highlighted
                        StickerPulsingKey -> draw.pulsing
                        else -> error("Unknown sticker flag")
                    }
                if (flag) "sticker:$index" else null
            }.toSet()

    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver

    @After
    fun tearDown() {
        rule.mainClock.autoAdvance = true
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        RuntimeEnvironment.setQualifiers("w411dp-h891dp")
    }

    private fun drawnColors(): List<Color> = node("cube3d").fetchSemanticsNode().config[RenderedStickersKey].map { Color(it.fill) }

    private fun assertNetMatchesSession(step: String) {
        rule.waitForIdle()
        val expected =
            host.state.value.virtual
                .toFacelets()
                .colors
                .map { Color(StickerAppearance.of(it).fill) }
        assertEquals(step, expected, drawnColors())
    }

    private fun anyPulsing(): Boolean = stickersWith(StickerPulsingKey).isNotEmpty()

    private fun assertStepTexts(
        n: Int,
        id: String,
    ) {
        node("lesson:goal").assertTextContains("Goal $n of $id")
        node("lesson:keep").assertTextContains("Keep $n of $id")
        node("lesson:watch").assertTextContains("Watch $n of $id")
    }

    @Test
    fun `show me follows the playing Demonstration, Notice after each step's Moves`() {
        val id = twoStepLesson().id.value
        open(id)
        switchTo(TeachingMode.SHOW_ME)
        node("mode:SHOW_ME").assertIsSelected()
        node("lesson:hint").performScrollTo().assertIsNotEnabled()
        node("demonstrationPlayer").assertExists()
        assertStepTexts(1, id)
        node("lesson:notice").assertDoesNotExist()
        node("moveChip:U").assertExists()
        node("lesson:showMove").assertDoesNotExist()
        // Show me already reveals, so there is nothing for Hint to ask.
        node("lesson:hint").assertIsNotEnabled()

        rule.mainClock.autoAdvance = false
        node("playback:playPause").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        // Play emits step 1's only Move at once.
        assertStepTexts(1, id)
        node("lesson:notice").assertTextContains("Notice 1 of $id")

        rule.mainClock.advanceTimeBy(PlaybackSpeed.NORMAL.stepMillis + 100)
        assertStepTexts(2, id)
        node("moveChip:F'").assertExists()
        node("lesson:notice").assertTextContains("Notice 2 of $id")
        node("playback:counter").assertTextContains("2 / 2")
        // Playback never touches the session.
        assertEquals(host.state.value.entry, host.state.value.virtual)
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun `guide me states the step first and shows the Move only once the session reveals it`() {
        val id = whiteCrossLesson().id.value
        open(id)
        node("mode:GUIDE_ME").assertIsSelected()
        assertStepTexts(1, id)
        node("lesson:notice").assertDoesNotExist()
        node("moveChip:F'").assertDoesNotExist()
        node("lesson:hint").assertIsEnabled()
        node("lesson:next").assertIsNotEnabled()
        assertFalse(
            host.state.value.decision!!
                .reveal,
        )

        node("lesson:showMove").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .reveal
        }
        rule.waitForIdle()
        node("moveChip:F'").assertExists()
        node("lesson:showMove").assertDoesNotExist()
        // Show the Move is not a Hint: the ladder stays at rung 0 and can still be climbed.
        node("lesson:hint").assertIsEnabled().assertTextContains("Hint (0/3)")
        assertEquals(0, host.state.value.hintsUsed)
        assertEquals(host.state.value.entry, host.state.value.virtual)
    }

    private fun tapHint(rung: HintRung) {
        node("lesson:hint").performScrollTo().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { host.state.value.hintRung == rung }
        rule.waitForIdle()
    }

    @Test
    fun `each hint climbs one rung, its label and line following, and the Moves show from rung 2 in test me`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        node("lesson:hint").performScrollTo().assertTextContains("Hint (0/3)")
        node("lesson:hint:line").assertDoesNotExist()
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))

        tapHint(HintRung.CLUE)
        node("lesson:hint").assertTextContains("Hint (1/3)")
        node("lesson:hint:line").assertTextContains(
            "Find the white-green edge. Where does it belong, and which face can carry it there?",
        )
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
        node("lesson:movesHidden").assertExists()
        assertTrue("no outline at the clue", stickersWith(StickerHighlightedKey).isEmpty())

        tapHint(HintRung.TARGET)
        node("lesson:hint").assertTextContains("Hint (2/3)")
        node("lesson:hint:line").assertTextContains("The outlined piece is the one to move. The Moves are below.")
        node("moveChip:F'").assertExists()
        node("lesson:movesHidden").assertDoesNotExist()
        // Rung 2 outlines the target in violet with nothing dimmed.
        val demonstration = (Demonstration.of(whiteCrossLesson()) as DemonstrationResult.Ready).demonstration
        assertEquals(targetStickers(demonstration, 0), stickersWith(StickerHighlightedKey))
        assertTrue(stickersWith(StickerDimmedKey).isEmpty())

        val before = host.state.value
        val next = Tutor.nextMove(whiteCrossLesson(), before.entry, before.virtual)!!
        assertEquals(RenderedArrow(Notation.format(next), 1f), node("cube3d").fetchSemanticsNode().config[RenderedArrowKey])
        tapHint(HintRung.DEMONSTRATION)
        node("lesson:hint").assertTextContains("Hint (3/3)").assertIsNotEnabled()
        node("lesson:hint:line").assertTextContains("Watch this step on the cube, then try it yourself.")
        assertEquals(3, host.state.value.hintsUsed)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)
        assertEquals(RenderedArrow(Notation.format(next), 1f), node("cube3d").fetchSemanticsNode().config[RenderedArrowKey])
    }

    @Test
    fun `rung 2 on shipped lesson-02-04's setup step outlines the piece it carries in guide me`() =
        assertSetupStepRung2(TeachingMode.GUIDE_ME)

    @Test
    fun `rung 2 on shipped lesson-02-04's setup step outlines the piece it carries in test me`() =
        assertSetupStepRung2(TeachingMode.TEST_ME)

    @Test
    fun `rung 2 on shipped lesson-02-04's setup step outlines the piece it carries in let me try`() =
        assertSetupStepRung2(TeachingMode.LET_ME_TRY)

    /** Rung 2 on `lesson-02-04` step 1, whose own target is empty, still outlines the piece it carries (white-green, checked in HintLadderTest). */
    private fun assertSetupStepRung2(mode: TeachingMode) {
        open(flippedEdgeLesson.id.value)
        switchTo(mode)
        assertEquals(emptySet<Any>(), HintLadder.target(flippedEdgeLesson, 0))
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        rule.waitForIdle()
        val facelets =
            host.state.value.virtual
                .toFacelets()
        val expected =
            (0 until Facelets.SIZE)
                .filter { Piece.at(facelets, it) in HintLadder.highlight(flippedEdgeLesson, 0) }
                .map { "sticker:$it" }
                .toSet()
        assertTrue(expected.isNotEmpty())
        assertEquals(expected, stickersWith(StickerHighlightedKey))
        node("moveChip:U'").assertExists()
    }

    @Test
    fun `the rung 3 demonstration plays the step from its authored start on the net, then shows the session again`() {
        val lesson = whiteCrossLesson()
        open(lesson.id.value)
        switchTo(TeachingMode.TEST_ME)
        // Off the authored start, so the demonstration's frames differ from the session's cube.
        press("D", 1)
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        val before = host.state.value
        assertNetMatchesSession("before the demonstration")
        // Off the path at rung TARGET: no next Move, so no arrow, but the target outline stays.
        assertEquals(null, Tutor.nextMove(lesson, before.entry, before.virtual))
        assertEquals(null, node("cube3d").fetchSemanticsNode().config.getOrNull(RenderedArrowKey))
        assertTrue(stickersWith(StickerHighlightedKey).isNotEmpty())

        node("lesson:hint").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:hint").performClick()
        var played = false
        repeat(DEMO_CHECKS * 2) {
            if (!played) {
                rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
                played = drawnColors() == solvedColors
            }
        }
        assertTrue("the net never showed the step's Move played from its authored start", played)
        assertEquals(RenderedArrow("F'", 1f), node("cube3d").fetchSemanticsNode().config[RenderedArrowKey])
        assertEquals(before.virtual, host.state.value.virtual)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)

        rule.mainClock.advanceTimeBy(REORIENT_HOLD_MILLIS + REORIENT_STEP_MILLIS + 500)
        rule.mainClock.autoAdvance = true
        assertNetMatchesSession("net returns to the session after the demonstration")
        assertEquals(null, node("cube3d").fetchSemanticsNode().config.getOrNull(RenderedArrowKey))
        assertEquals(HintRung.DEMONSTRATION, host.state.value.hintRung)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)
    }

    @Test
    fun `on a later step the rung 3 demonstration plays only that step from its authored start`() {
        val demonstration = (Demonstration.of(crossLesson) as DemonstrationResult.Ready).demonstration
        open(crossLesson.id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        // Steps 1 and 2 by their authored Moves, each past its Notice; then D (away from the white face, U here), off the path, keeps step 3 shown.
        press("F2", 1)
        node("lesson:next").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.stepIndex == 1 }
        press("R2", 2)
        node("lesson:next").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.stepIndex == 2 }
        press("D", 3)
        assertEquals(2, host.state.value.stepIndex)
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        val before = host.state.value

        fun colors(state: dev.cubentia.domain.cube.CubeState) = state.toFacelets().colors.map { Color(StickerAppearance.of(it).fill) }
        val step = demonstration.steps[2]
        val start = demonstration.start.apply(demonstration.moves.take(step.firstMove))
        val end = start.apply(step.moves)
        val later = end.apply(demonstration.steps[3].moves)
        assertNotEquals(colors(before.virtual), colors(start))

        node("lesson:hint").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:hint").performClick()
        val seen = mutableListOf<List<Color>>()
        repeat(DEMO_CHECKS * 2) {
            rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
            drawnColors().let { if (seen.lastOrNull() != it) seen += it }
        }
        rule.mainClock.autoAdvance = true
        val first = seen.indexOf(colors(start))
        val last = seen.indexOf(colors(end))
        assertTrue("the net never showed step 3's authored start", first >= 0)
        assertTrue("the net never showed step 3's authored end after its start", last > first)
        assertFalse("the net showed a later step's state", colors(later) in seen)
        assertFalse("the net showed the Lesson's entry", colors(demonstration.start) in seen)
        assertNetMatchesSession("net returns to the session after the demonstration")
        assertEquals(before.virtual, host.state.value.virtual)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)
    }

    @Test
    fun `a Move during the rung 3 demonstration stops it and the net shows the post-Move session`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        node("lesson:hint").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.hintRung == HintRung.DEMONSTRATION }
        node("moveKey:R").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        rule.waitForIdle()
        assertNetMatchesSession("after a Move interrupts the demonstration")
    }

    @Test
    fun `a new Objective starts the ladder at Hint (0 of 3)`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        tapHint(HintRung.CLUE)
        node("lesson:hint").assertTextContains("Hint (1/3)")
        val session = host.state.value
        runBlocking { host.dispatch { SessionEvent.LessonStarted(session.lesson!!, session.tutorConfig!!, it) } }
        rule.waitForIdle()
        node("lesson:hint").performScrollTo().assertTextContains("Hint (0/3)").assertIsEnabled()
        node("lesson:hint:line").assertDoesNotExist()
        assertEquals(0, host.state.value.hintsUsed)
    }

    @Test
    fun `show me offers the view controls, which leave the playback and the session alone`() {
        open(crossLesson.id.value)
        switchTo(TeachingMode.SHOW_ME)
        node("playback:forward").performClick()
        rule.waitForIdle()
        node("playback:counter").assertTextContains("1 / 4")
        val before = host.state.value
        val drawn = drawnColors()
        // The cube stays inside its slot, so the controls above and below it take their own taps.
        val cube = node("cube3d").fetchSemanticsNode().boundsInRoot
        assertTrue(cube.top >= node("stage:viewMenu").fetchSemanticsNode().boundsInRoot.bottom)
        assertTrue(cube.bottom <= node("playback:playPause").fetchSemanticsNode().boundsInRoot.top)
        node("stage:viewMenu").performClick()
        node("viewRotate:left").performClick()
        rule.waitForIdle()
        node("stage:viewMenu").performClick()
        node("viewRotate:left").performClick()
        rule.waitForIdle()
        node("playback:counter").assertTextContains("1 / 4")
        assertEquals("turning the view leaves the Session alone", before, host.state.value)
        assertEquals("turning the view leaves the drawn Cube State alone", drawn, drawnColors())
        node("stage:viewRotated").performClick()
        rule.waitForIdle()
        node("stage:viewRotated").assertDoesNotExist()
        node("playback:counter").assertTextContains("1 / 4")
        assertEquals("resetting the view leaves the Session alone", before, host.state.value)
    }

    @Test
    fun `show me offers no hint to climb`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.SHOW_ME)
        node("lesson:hint").performScrollTo().assertIsNotEnabled().assertTextContains("Hint (0/3)")
        node("lesson:hint:line").assertDoesNotExist()
    }

    @Test
    fun `guide me through two steps, the path state enables Next, which moves on and hides the Move again`() {
        val id = twoStepLesson().id.value
        open(id)
        node("lesson:showMove").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.revealRequested }
        node("moveKey:U").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .advance
        }
        rule.waitForIdle()
        node("lesson:notice").assertTextContains("Notice 1 of $id")
        node("lesson:objectiveMet").assertDoesNotExist()
        node("lesson:next").performScrollTo().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { host.state.value.stepIndex == 1 }
        rule.waitForIdle()
        assertStepTexts(2, id)
        node("lesson:notice").assertDoesNotExist()
        node("lesson:showMove").assertExists()
        assertEquals(0, closed)
    }

    /** The sticker tags of the current net whose piece is in the target of [lesson]'s step [index]. */
    private fun targetStickers(
        demonstration: Demonstration,
        index: Int,
    ): Set<String> {
        val facelets =
            host.state.value.virtual
                .toFacelets()
        val target = demonstration.steps[index].focus.target
        return (0 until Facelets.SIZE).filter { Piece.at(facelets, it) in target }.map { "sticker:$it" }.toSet()
    }

    @Test
    fun `guide me emphasis follows the current step, so step 2 outlines step 2's target`() {
        val lesson = twoStepLesson()
        val demonstration = (Demonstration.of(lesson) as DemonstrationResult.Ready).demonstration
        open(lesson.id.value)
        assertEquals("step 1", targetStickers(demonstration, 0), stickersWith(StickerHighlightedKey))
        node("moveKey:U").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .advance
        }
        node("lesson:next").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.stepIndex == 1 }
        rule.waitForIdle()
        val step2 = targetStickers(demonstration, 1)
        assertTrue("step 2 has a target", step2.isNotEmpty())
        assertEquals("step 2", step2, stickersWith(StickerHighlightedKey))
    }

    @Test
    fun `committing F prime meets the Objective with a brief pulse and no auto-advance`() {
        open(whiteCrossLesson().id.value)
        node("lesson:objectiveMet").assertDoesNotExist()
        // The target (white-green edge) is outlined but not pulsing before the Objective is met.
        assertTrue(stickersWith(StickerHighlightedKey).isNotEmpty())
        assertFalse(anyPulsing())

        node("moveKey:F'").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .satisfied
        }
        // The clock steps by hand from here, so the ~600 ms pulse is seen while it runs.
        rule.mainClock.autoAdvance = false
        var pulsed = false
        repeat(PULSE_CHECKS) {
            if (!pulsed) {
                rule.mainClock.advanceTimeBy(PULSE_CHECK_MILLIS)
                pulsed = anyPulsing()
            }
        }
        assertTrue("satisfied=${host.state.value.decision} but no sticker pulsed", pulsed)
        // Only the target's stickers pulse.
        assertTrue(stickersWith(StickerHighlightedKey).containsAll(stickersWith(StickerPulsingKey)))

        rule.mainClock.advanceTimeBy(2_000)
        assertFalse(anyPulsing())
        rule.mainClock.autoAdvance = true
        node("lesson").assertExists()
        node("lesson:objectiveMet").assertTextContains("Objective met")
        node("lesson:notice").assertTextContains("Notice 1 of lesson-01-01")
        node("lesson:next").assertIsEnabled()
        assertEquals(0, closed)
        node("lesson:next").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun `next on a satisfied Lesson returns to Learn`() {
        rule.setContent {
            CubentiaTheme {
                AppShell(host = host, catalog = catalog, freeCube = FreeCubeViewModel(), showDebugToggles = false, flags = testFlags())
            }
        }
        node("learn:stage:stage-01-basics").performClick()
        node("learn:lesson:lesson-01-01").performClick()
        rule.waitUntil(5_000) {
            host.state.value.lesson
                ?.id == whiteCrossLesson().id &&
                rule.onAllNodesWithTag("lesson:panel").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        runBlocking { host.dispatch { SessionEvent.MoveCommitted(whiteCrossSolvingMove, it) } }
        rule.waitForIdle()
        node("lesson:next").performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
        node("learn").assertExists()
        node("lesson").assertDoesNotExist()
    }

    @Test
    fun `the guide me net follows the session through a Move, undo, redo and a confirmed reset`() {
        open(whiteCrossLesson().id.value)
        assertNetMatchesSession("start")
        node("moveKey:R").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        assertNetMatchesSession("R")
        node("toolbar:undo").performClick()
        rule.waitUntil(5_000) { host.state.value.history.canRedo }
        assertNetMatchesSession("undo")
        node("toolbar:redo").performClick()
        rule.waitUntil(5_000) { host.state.value.history.canUndo }
        assertNetMatchesSession("redo")
        node("toolbar:reset").performClick()
        rule.waitUntil(5_000) { host.state.value.pendingReset != null }
        node("resetConfirmation:confirm").performClick()
        rule.waitUntil(5_000) { host.state.value.pendingReset == null && !host.state.value.hasUnsavedSteps }
        assertEquals(host.state.value.entry, host.state.value.virtual)
        assertNetMatchesSession("reset")
    }

    @Test
    fun `on step 2 with nothing unsaved, reset is enabled and returns to step 1`() {
        open(twoStepLesson().id.value)
        node("moveKey:U").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .advance
        }
        rule.waitForIdle()
        node("lesson:next").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.stepIndex == 1 }
        // Undo leaves nothing unsaved (only a redo), so Reset applies without asking.
        node("toolbar:undo").performClick()
        rule.waitUntil(5_000) { !host.state.value.hasUnsavedSteps }
        rule.waitForIdle()
        node("toolbar:reset").assertIsEnabled().performClick()
        rule.waitUntil(5_000) { host.state.value.stepIndex == 0 }
        rule.waitForIdle()
        node("resetConfirmation").assertDoesNotExist()
        assertStepTexts(1, twoStepLesson().id.value)
        assertNetMatchesSession("reset")
    }

    @Test
    fun `under reduce motion the Objective is met without a pulse`() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        open(whiteCrossLesson().id.value)
        node("moveKey:F'").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .satisfied
        }
        rule.mainClock.autoAdvance = false
        repeat(PULSE_CHECKS) {
            rule.mainClock.advanceTimeBy(PULSE_CHECK_MILLIS)
            assertFalse("pulsing under reduce motion", anyPulsing())
        }
        rule.mainClock.autoAdvance = true
        node("lesson:objectiveMet").assertTextContains("Objective met")
    }

    private fun switchTo(mode: TeachingMode) {
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag("mode:${mode.name}").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        node("mode:${mode.name}").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.teachingMode == mode }
        // The host state can lead the recomposed switcher on a loaded runner.
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasTestTag("mode:${mode.name}").and(isSelected())).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
    }

    private fun press(
        key: String,
        moves: Int,
    ) {
        node("moveKey:$key").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == moves }
        rule.waitForIdle()
    }

    /** The test tags of every node now shown whose tag starts with [prefix]. */
    private fun tagsStartingWith(prefix: String): List<String> =
        rule
            .onAllNodes(
                SemanticsMatcher("tag starts with $prefix") {
                    it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) ==
                        true
                },
            ).fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    @Test
    fun `test me tells how each Move did and keeps the Moves hidden until Hint`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        node("mode:TEST_ME").assertIsSelected()
        node("lesson:feedback").assertDoesNotExist()
        node("lesson:movesHidden").assertTextContains("Hidden until you ask for a hint.")

        press("D", 1)
        node("lesson:feedback").assertTextContains("That didn't change much. Try another turn.")
        node("lesson:diagnosis").assertDoesNotExist()
        // U lifts three cross edges, but no step has kept them yet: neutral, never harmful.
        press("U", 2)
        node("lesson:feedback").assertTextContains("That didn't change much. Try another turn.")
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
        node("lesson:showMove").assertDoesNotExist()
        assertFalse(
            host.state.value.decision!!
                .reveal,
        )

        // The first Hint is a clue; the Moves wait for the second.
        tapHint(HintRung.CLUE)
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
        tapHint(HintRung.TARGET)
        assertTrue(
            host.state.value.decision!!
                .reveal,
        )
        node("moveChip:F'").assertExists()
        node("lesson:movesHidden").assertDoesNotExist()
        node("lesson:hint").assertIsEnabled().assertTextContains("Hint (2/3)")
    }

    @Test
    fun `let me try shows Goal, Keep and Watch, hides the Moves, never gives feedback and meets the Objective as Guide me does`() {
        val id = whiteCrossLesson().id.value
        open(id)
        switchTo(TeachingMode.LET_ME_TRY)
        assertStepTexts(1, id)
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
        node("lesson:showMove").assertDoesNotExist()
        node("lesson:movesHidden").assertExists()
        node("lesson:hint").assertIsEnabled()
        // No dimming or target outline outside Guide me.
        assertTrue(stickersWith(StickerHighlightedKey).isEmpty())

        press("D", 1)
        node("lesson:feedback").assertDoesNotExist()
        press("D'", 2)
        node("lesson:feedback").assertDoesNotExist()
        press("F'", 3)
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .satisfied
        }
        rule.waitForIdle()
        node("lesson:objectiveMet").assertTextContains("Objective met")
        node("lesson:notice").assertTextContains("Notice 1 of $id")
        node("lesson:next").assertIsEnabled()
        node("lesson:feedback").assertDoesNotExist()
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
    }

    @Test
    fun `test me says the taught Move is on path`() {
        open(oneLongStepLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        press("U", 1)
        node("lesson:feedback").assertTextContains("That's the move — keep going.")
        assertFalse(
            host.state.value.decision!!
                .advance,
        )
    }

    @Test
    fun `test me names a turned cube in a polite live region, with the reorient prompt, Show me how and no undo`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        press("y", 1)
        rule.waitUntil(5_000) {
            host.state.value.decision
                ?.diagnosis != null
        }
        rule.waitForIdle()
        node("lesson:diagnosis")
            .assertTextContains("Your cube is turned — hold it with yellow on the bottom, green in front.", substring = true)
        node("lesson:diagnosis").assertTextContains("Turn it back with the rotation keys.", substring = true)
        node("lesson:diagnosis").assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        node("lesson:feedback").assertDoesNotExist()

        // A turned cube offers Show me how and no Undo; tapping it shows the rotation back, never turns the cube.
        rule.onNode(hasText("Undo") and hasAnyAncestor(hasTestTag("lesson:stepCard"))).assertDoesNotExist()
        node("lesson:recovery").assertDoesNotExist()
        node("lesson:reorientMoves").assertDoesNotExist()
        val turned = host.state.value.virtual
        node("lesson:showMeHow").performScrollTo().assertTextContains("Show me how").performClick()
        rule.waitForIdle()
        node("lesson:reorientMoves").assertExists()
        node("moveChip:y'").assertExists()
        node("lesson:showMeHow").assertDoesNotExist()
        assertEquals(turned, host.state.value.virtual)
    }

    @Test
    fun `Show me how animates the Cube Rotation back on the net and leaves the session unchanged`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        press("y", 1)
        rule.waitUntil(5_000) {
            host.state.value.decision
                ?.diagnosis != null
        }
        rule.waitForIdle()
        val before = host.state.value
        val turned = before.virtual
        assertNetMatchesSession("turned cube drawn before Show me how")

        node("lesson:showMeHow").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:showMeHow").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(REORIENT_STEP_MILLIS)
        // The net shows the cube turned back to the Lesson's hold, yet the session still holds it turned.
        val back =
            turned
                .apply(CubeRotation(Axis.Y, Turn.COUNTERCLOCKWISE))
                .toFacelets()
                .colors
                .map { Color(StickerAppearance.of(it).fill) }
        assertEquals(back, drawnColors())
        assertEquals(turned, host.state.value.virtual)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)

        rule.mainClock.advanceTimeBy(REORIENT_HOLD_MILLIS + 500)
        rule.mainClock.autoAdvance = true
        // The demonstration ends on the session's own state; nothing was committed.
        assertNetMatchesSession("net returns to the session after Show me how")
        assertEquals(before, host.state.value)
    }

    @Test
    fun `a Move committed between Show me how rotations stops the demonstration and the net shows the post-Move session`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        press("y", 1)
        press("x", 2)
        rule.waitUntil(5_000) {
            host.state.value.decision
                ?.diagnosis != null
        }
        rule.waitForIdle()
        val turned = host.state.value.virtual

        node("lesson:showMeHow").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:showMeHow").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(REORIENT_STEP_MILLIS / 2)
        // Midway through the first demonstration step: its rotation is drawn; the session still holds the turned cube.
        assertNotEquals(
            turned.toFacelets().colors.map { Color(StickerAppearance.of(it).fill) },
            drawnColors(),
        )
        assertEquals(turned, host.state.value.virtual)

        // Commit F before the second demonstration rotation, then step past where it would have played.
        node("moveKey:F").performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == 3 }
        val afterMove =
            host.state.value.virtual
                .toFacelets()
                .colors
                .map { Color(StickerAppearance.of(it).fill) }
        // Where the second rotation would have been drawn, and again past the demonstration's hold.
        rule.mainClock.advanceTimeBy(REORIENT_STEP_MILLIS + Net2DRenderer.ITEM_MILLIS * 2)
        assertEquals("net shows the post-Move session, not stale demonstration cubies", afterMove, drawnColors())
        rule.mainClock.advanceTimeBy(REORIENT_HOLD_MILLIS + 500)
        assertEquals("net still shows the post-Move session after the hold", afterMove, drawnColors())
        rule.mainClock.autoAdvance = true
        assertNetMatchesSession("net still matches the session once the clock runs freely")
    }

    @Test
    fun `a drag started during Show me how stops the demonstration and previews from the session's cube`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        press("y", 1)
        press("x", 2)
        rule.waitUntil(5_000) {
            host.state.value.decision
                ?.diagnosis != null
        }
        rule.waitForIdle()
        val before = host.state.value
        val session =
            before.virtual
                .toFacelets()
                .colors
                .map { Color(StickerAppearance.of(it).fill) }

        node("lesson:showMeHow").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:showMeHow").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(REORIENT_STEP_MILLIS / 2)
        assertNotEquals("the demonstration is drawing its first rotation", session, drawnColors())

        val stage = node("cube3d")
        val pose = renderedPose()

        fun offset(x: Double): Offset = pose.project(Vector3(x, 1.0, 1.5)).let { Offset(it.x.toFloat(), it.y.toFloat()) }
        stage.performTouchInput {
            down(offset(0.0))
            moveTo(offset(-0.8))
        }
        rule.mainClock.advanceTimeByFrame()
        assertEquals("the drag drew the session's cube before its preview", session, drawnColors())
        assertNotNull(stage.fetchSemanticsNode().config.getOrNull(PreviewedMoveKey))
        // Past where the demonstration's later steps and hold would have played: it stays stopped.
        rule.mainClock.advanceTimeBy(REORIENT_STEP_MILLIS * 3 + REORIENT_HOLD_MILLIS + 500)
        assertEquals("the demonstration did not resume under the drag", session, drawnColors())
        stage.performTouchInput { cancel() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(before.history, host.state.value.history)
        assertNetMatchesSession("net matches the session after the cancelled drag")
    }

    @Test
    fun `test me says an off-path Move that helps brings the Learner closer`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.TEST_ME)
        // U lifts the three placed cross edges (nothing kept yet); U' off the path brings them back.
        press("U", 1)
        press("U'", 2)
        node("lesson:feedback").assertTextContains("That works too — you're closer.")
        node("lesson:diagnosis").assertDoesNotExist()
    }

    @Test
    fun `test me names a harmful Move calmly with its recovery prompt, and keeps the Learner's cube`() {
        val id = twoStepLesson().id.value
        open(id)
        switchTo(TeachingMode.TEST_ME)
        press("U", 1)
        node("lesson:next").performScrollTo().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { host.state.value.stepIndex == 1 }
        val before = host.state.value.virtual
        press("D", 2)
        rule.waitUntil(5_000) {
            host.state.value.decision
                ?.diagnosis != null
        }
        rule.waitForIdle()
        node("lesson:diagnosis").assertTextContains("That turn moved a piece you'd placed.", substring = true)
        node("lesson:diagnosis").assertTextContains("Undo, or try another turn.", substring = true)
        node("lesson:feedback").assertDoesNotExist()
        assertEquals(before.apply(FaceTurn(Face.D, Turn.CLOCKWISE)), host.state.value.virtual)
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
    }

    /** Commits `R` in *Test me* on `lesson-03-01`, which moves the solved cross, and waits for its Diagnosis. */
    private fun disturbCross() {
        press("R", 1)
        rule.waitUntil(5_000) {
            host.state.value.decision
                ?.diagnosis != null
        }
        rule.waitForIdle()
    }

    private fun left(tag: String): Float =
        node(tag)
            .performScrollTo()
            .fetchSemanticsNode()
            .boundsInRoot.left

    @Test
    fun `a disturbed cross offers Undo, Guide me back and Try again inline and outlines the disturbed pieces`() {
        val id = cornerLesson.id.value
        open(id)
        switchTo(TeachingMode.TEST_ME)
        disturbCross()
        node("lesson:diagnosis").assertTextContains("That turn moved the cross.", substring = true)
        node("lesson:diagnosis").assertTextContains("Undo, or let me guide you back.", substring = true)

        node("lesson:recovery").assert(hasAnyAncestor(hasTestTag("lesson:stepCard")))
        node("lesson:recovery:undo").assertTextContains("Undo").assertIsEnabled()
        node("lesson:recovery:guideMeBack").assertTextContains("Guide me back").assertIsEnabled()
        node("lesson:recovery:tryAgain").assertTextContains("Try again").assertIsEnabled()
        val lefts = listOf("lesson:recovery:undo", "lesson:recovery:guideMeBack", "lesson:recovery:tryAgain").map { left(it) }
        assertEquals("left to right: $lefts", lefts.sorted(), lefts)
        assertEquals(3, lefts.toSet().size)
        rule.onAllNodes(isDialog()).assertCountEquals(0)

        // Exactly the disturbed pieces are outlined; no sticker is recolored.
        val facelets =
            host.state.value.virtual
                .toFacelets()
        val disturbed =
            host.state.value.decision!!
                .diagnosis!!
                .disturbed
        assertTrue(disturbed.isNotEmpty())
        val expected = (0 until Facelets.SIZE).filter { Piece.at(facelets, it) in disturbed }.map { "sticker:$it" }.toSet()
        assertEquals(expected, stickersWith(StickerHighlightedKey))
        assertNetMatchesSession("the Learner's cube is drawn as it is")

        // Try again returns to the Checkpoint (the entry here) without restarting the Lesson.
        val entry = host.state.value.entry
        node("lesson:recovery:tryAgain").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.virtual == entry }
        assertNetMatchesSession("net shows the Checkpoint after Try again")
        node("lesson:recovery").assertDoesNotExist()
        assertEquals(
            id,
            host.state.value.lesson
                ?.id
                ?.value,
        )
        assertEquals(TeachingMode.TEST_ME, host.state.value.teachingMode)

        // Undo takes the harmful Move back.
        disturbCross()
        node("lesson:recovery:undo").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.history.done
                .isEmpty()
        }
        assertNetMatchesSession("net shows the entry after Undo")
        assertEquals(entry, host.state.value.virtual)
        node("lesson:recovery").assertDoesNotExist()
        assertEquals(
            id,
            host.state.value.lesson
                ?.id
                ?.value,
        )
    }

    @Test
    fun `guide me back shows the pending line, then the plan with its chip and the kept cross outlined`() {
        val release = AtomicBoolean(false)
        val held =
            PlanRecovery({ from, goal, depth, set, go ->
                while (!release.get() && go()) Thread.onSpinWait()
                RecoveryPlanner.plan(from, goal, depth, set, go)
            })
        open(cornerLesson.id.value, planRecovery = held)
        switchTo(TeachingMode.TEST_ME)
        disturbCross()
        node("lesson:recovery:guideMeBack").performScrollTo().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { host.state.value.guidedRecovery is GuidedRecovery.Planning }
        rule.waitForIdle()
        node("lesson:guidedRecovery:pending")
            .performScrollTo()
            .assertTextContains("Finding the shortest way back…")
            .assert(hasAnyAncestor(hasTestTag("lesson:stepCard")))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        node("lesson:recovery:guideMeBack").assertIsNotEnabled()

        release.set(true)
        rule.waitUntil(5_000) { host.state.value.guidedRecovery is GuidedRecovery.Planned }
        rule.waitForIdle()
        node("lesson:guidedRecovery:pending").assertDoesNotExist()
        node("lesson:guidedRecovery:plan")
            .performScrollTo()
            .assertTextContains("1 move — your cross stays", substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        rule
            .onNode(
                hasTestTag("moveChip:R'") and hasAnyAncestor(hasTestTag("lesson:guidedRecovery:plan")),
                useUnmergedTree = true,
            ).assertExists()
        node("lesson:recovery:guideMeBack").assertIsNotEnabled()
        rule.onAllNodes(isDialog()).assertCountEquals(0)

        // The cross edges the plan keeps are outlined (not the disturbed pieces); no sticker is recolored.
        val planned = (host.state.value.guidedRecovery as GuidedRecovery.Planned).pieces
        val facelets =
            host.state.value.virtual
                .toFacelets()
        val expected = (0 until Facelets.SIZE).filter { Piece.at(facelets, it) in planned }.map { "sticker:$it" }.toSet()
        assertEquals(8, expected.size)
        assertEquals(expected, stickersWith(StickerHighlightedKey))
        assertNetMatchesSession("the Learner's cube is drawn as it is")

        // The Learner turns the plan's Move; the plan line gives way to the done line (GH-506), text only,
        // with no outcome line or Diagnosis for the plan Move.
        press("R'", 2)
        rule.waitUntil(5_000) { host.state.value.guidedRecovery is GuidedRecovery.Done }
        rule.waitForIdle()
        node("lesson:guidedRecovery:plan").assertDoesNotExist()
        node("lesson:guidedRecovery:done")
            .performScrollTo()
            .assertTextEquals("Good — your cross is back.")
            .assert(hasAnyAncestor(hasTestTag("lesson:stepCard")))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        rule
            .onAllNodes(hasTestTag("moveChip:R'") and hasAnyAncestor(hasTestTag("lesson:guidedRecovery:done")), useUnmergedTree = true)
            .assertCountEquals(0)
        assertEquals(
            null,
            host.state.value.decision
                ?.diagnosis,
        )
        assertEquals(null, host.state.value.lastMoveFeedback)
        node("lesson:recovery:guideMeBack").assertDoesNotExist()
        assertEquals(host.state.value.entry, host.state.value.virtual)
    }

    @Test
    fun `a Move while the plan is pending stops the search and offers Guide me back again`() {
        val running = AtomicBoolean(false)
        val stopped = AtomicBoolean(false)
        val spinning =
            PlanRecovery({ _, _, _, _, go ->
                running.set(true)
                while (go()) Thread.onSpinWait()
                stopped.set(true)
                RecoveryPlan.Stopped
            })
        open(cornerLesson.id.value, planRecovery = spinning)
        switchTo(TeachingMode.TEST_ME)
        disturbCross()
        node("lesson:recovery:guideMeBack").performScrollTo().performClick()
        rule.waitUntil(5_000) { running.get() }
        rule.waitForIdle()
        node("lesson:guidedRecovery:pending").assertExists()

        // F disturbs another cross edge: the pending plan is cancelled well before its 3 s deadline.
        press("F", 2)
        // The bound is part of the assertion: 2.5 s after F stays under the 3 s deadline counted from the click,
        // so a search left to run out its deadline usually misses it. It is a timing bound, not proof of the cause.
        rule.waitUntil(2_500) { stopped.get() }
        rule.waitForIdle()
        assertEquals(GuidedRecovery.None, host.state.value.guidedRecovery)
        assertTrue(
            host.state.value.decision
                ?.diagnosis != null,
        )
        node("lesson:guidedRecovery:pending").assertDoesNotExist()
        node("lesson:recovery:guideMeBack").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `guide me back with no plan says to undo or start the step again`() {
        open(cornerLesson.id.value, planRecovery = PlanRecovery({ _, _, _, _, _ -> RecoveryPlan.NotFound }))
        switchTo(TeachingMode.TEST_ME)
        disturbCross()
        node("lesson:recovery:guideMeBack").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.guidedRecovery == GuidedRecovery.NotFound }
        rule.waitForIdle()
        node("lesson:guidedRecovery:notFound")
            .performScrollTo()
            .assertTextContains("I can't find a short way back. Undo, or start this step again.")
        node("lesson:recovery:guideMeBack").assertIsNotEnabled()
        rule.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test
    fun `outside Guide me the net is plain until the Objective-met pulse lights the target`() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        assertTrue(stickersWith(StickerDimmedKey).isEmpty())
        assertTrue(stickersWith(StickerHighlightedKey).isEmpty())

        node("moveKey:F'").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.decision!!
                .satisfied
        }
        rule.mainClock.autoAdvance = false
        var pulsed = false
        repeat(PULSE_CHECKS) {
            if (!pulsed) {
                rule.mainClock.advanceTimeBy(PULSE_CHECK_MILLIS)
                pulsed = anyPulsing()
                if (pulsed) {
                    assertTrue(stickersWith(StickerHighlightedKey).containsAll(stickersWith(StickerPulsingKey)))
                    assertTrue("dimmed during the pulse", stickersWith(StickerDimmedKey).isEmpty())
                }
            }
        }
        assertTrue("satisfied=${host.state.value.decision} but no sticker pulsed", pulsed)
        rule.mainClock.advanceTimeBy(2_000)
        assertFalse(anyPulsing())
        assertTrue(stickersWith(StickerHighlightedKey).isEmpty())
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun `the switcher shows only the modes it is given`() {
        open(whiteCrossLesson().id.value, modes = TeachingMode.entries - TeachingMode.TEST_ME)
        node("mode:TEST_ME").assertDoesNotExist()
        node("mode:LET_ME_TRY").assertExists()
    }

    private companion object {
        const val PULSE_CHECKS = 6
        const val PULSE_CHECK_MILLIS = 80L
        const val DEMO_CHECKS = 40
        const val DEMO_CHECK_MILLIS = 50L
        const val FRAME_MILLIS = 16
        const val SESSION_SETTLE_MILLIS = 20L
        const val SESSION_WAIT_NANOS = 5_000_000_000L
    }

    /** The solved cube's drawn colors: the whiteCross step's F' played from its authored start (SOLVED + F). */
    private val solvedColors: List<Color> =
        dev.cubentia.domain.cube.CubeState.SOLVED
            .toFacelets()
            .colors
            .map { Color(StickerAppearance.of(it).fill) }

    private val whiteCrossSolvingMove =
        FaceTurn(Face.F, Turn.COUNTERCLOCKWISE)

    /** [times] mistakes on the corner Lesson's step in Test me: R disturbs the cross, Undo takes it back. */
    private fun tripUp(times: Int) {
        repeat(times) {
            runBlocking {
                host.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.R, Turn.CLOCKWISE), it) }
                host.dispatch(SessionEvent::Undo)
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `with the flag on, two mistakes show why help changed, and back to my usual help hides the Moves again`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        node("lesson:assistance").assertDoesNotExist()
        tripUp(2)
        node("lesson:assistance").performScrollTo().assertTextContains("Showing the turn, since this step tripped you up twice.")
        node("lesson:assistance")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        node("lesson:assistance").assert(hasAnyAncestor(hasTestTag("lesson:stepCard")).not())
        node("lesson:assistance:usual").assertTextContains("Back to my usual help")
        node("lesson:assistance:beta").assertDoesNotExist()
        node("mode:TEST_ME").assertIsSelected()
        assertEquals(listOf("moveChip:R'", "moveChip:D'", "moveChip:R"), tagsStartingWith("moveChip:"))
        assertTrue("the target is outlined", stickersWith(StickerHighlightedKey).isNotEmpty())
        rule.onAllNodes(isDialog()).assertCountEquals(0)

        node("lesson:assistance:usual").performScrollTo().performClick()
        rule.waitUntil(5_000) {
            host.state.value.assistanceDismissed
                .isNotEmpty()
        }
        rule.waitForIdle()
        node("lesson:assistance").assertDoesNotExist()
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
        node("lesson:hint").performScrollTo().assertTextContains("Hint (0/3)")
        node("mode:TEST_ME").assertIsSelected()
        assertEquals(TeachingMode.TEST_ME, host.state.value.teachingMode)
    }

    @Test
    fun `with the flag off, the same mistakes leave the Hint Ladder fixed and show no Assistance line`() {
        open(cornerLesson.id.value)
        switchTo(TeachingMode.TEST_ME)
        tripUp(3)
        node("lesson:assistance").assertDoesNotExist()
        node("lesson:hint").performScrollTo().assertTextContains("Hint (0/3)")
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
    }

    @Test
    fun `with TEST_ME at BETA, the Test me segment carries a beta label that explains it when tapped`() {
        open(cornerLesson.id.value, testMe = FlagLevel.BETA)
        // Shown next to the feature name whether or not Test me is chosen (DESIGN Beta label).
        rule.onNodeWithTag("mode:TEST_ME:beta", useUnmergedTree = true).assertTextEquals("BETA")
        rule.onAllNodesWithTag("mode:SHOW_ME:beta", useUnmergedTree = true).assertCountEquals(0)
        node("mode:TEST_ME").assert(
            SemanticsMatcher("content description names the beta status") { n ->
                n.config
                    .getOrNull(SemanticsProperties.ContentDescription)
                    .orEmpty()
                    .any { it == "Test me, BETA" }
            },
        )
        node("lesson:testMe:betaNote").assertDoesNotExist()
        // Tapping the label reveals the approved copy in a polite live region at Body Medium or larger.
        rule.onNodeWithTag("mode:TEST_ME:beta", useUnmergedTree = true).performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.teachingMode == TeachingMode.TEST_ME }
        rule.waitForIdle()
        rule.onNodeWithTag("mode:TEST_ME:beta", useUnmergedTree = true).assertTextEquals("BETA")
        val note = node("lesson:testMe:betaNote")
        note.assertTextEquals("New — tell us if it feels off.")
        note.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        note.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(
            layouts
                .single()
                .layoutInput.style.fontSize.value >=
                androidx.compose.material3
                    .Typography()
                    .bodyMedium.fontSize.value,
        )
        switchTo(TeachingMode.SHOW_ME)
        node("lesson:testMe:betaNote").assertDoesNotExist()
        rule.onNodeWithTag("mode:TEST_ME:beta", useUnmergedTree = true).assertTextEquals("BETA")
    }

    @Test
    fun `with TEST_ME at GA, Test me carries no beta label`() {
        open(cornerLesson.id.value, testMe = FlagLevel.GA)
        rule.onAllNodesWithTag("mode:TEST_ME:beta", useUnmergedTree = true).assertCountEquals(0)
        switchTo(TeachingMode.TEST_ME)
        rule.onAllNodesWithTag("mode:TEST_ME:beta", useUnmergedTree = true).assertCountEquals(0)
        node("lesson:testMe:betaNote").assertDoesNotExist()
        node("mode:TEST_ME").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }

    @Test
    fun `with the flag at BETA, the Assistance line carries the beta label`() {
        open(cornerLesson.id.value, adaptiveLevel = FlagLevel.BETA)
        switchTo(TeachingMode.TEST_ME)
        node("lesson:assistance:beta").assertDoesNotExist()
        tripUp(1)
        node("lesson:assistance").performScrollTo().assertTextContains("Pointing out the piece, since this step tripped you up.")
        node("lesson:assistance:beta").assertTextEquals("BETA")
        assertTrue(host.state.value.adaptiveAssistance)
    }

    @Test
    fun `at the guide level a half turn done as two quarters guides the second quarter, not Undo`() {
        open(crossLesson.id.value, adaptiveAssistance = true, thresholds = AdaptiveThresholds(0, 0, 0, 2))
        assertEquals(AssistanceLevel.GUIDE, host.state.value.assistance)
        assertEquals(listOf("moveChip:F2"), tagsStartingWith("moveChip:"))

        runBlocking { host.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.F, Turn.CLOCKWISE), it) } }
        rule.waitForIdle()
        assertEquals(AssistanceLevel.GUIDE, host.state.value.assistance)
        assertEquals("the remaining quarter is guided", listOf("moveChip:F"), tagsStartingWith("moveChip:"))
        node("lesson:assistance").performScrollTo().assertTextContains("One turn at a time", substring = true)
        node("lesson:hint:line").performScrollTo().assertTextContains("The Moves are below.", substring = true)

        runBlocking { host.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.F, Turn.CLOCKWISE), it) } }
        rule.waitForIdle()
        assertEquals("F then F completes step 1", 0, host.state.value.noticeStep)
    }

    @Test
    fun `continued difficulty shows only the next Move's chip`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        tripUp(3)
        node("lesson:assistance").performScrollTo().assertTextContains("One turn at a time, since this step tripped you up 3 times.")
        assertEquals(listOf("moveChip:R'"), tagsStartingWith("moveChip:"))
        node("mode:TEST_ME").assertIsSelected()
    }

    @Test
    fun `escalating to guide without undoing the last mistake says to Undo back before showing one Move`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        tripUp(2)
        runBlocking { host.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.R, Turn.CLOCKWISE), it) } }
        rule.waitForIdle()
        assertEquals(AssistanceLevel.GUIDE, host.state.value.assistance)
        node("lesson:assistance")
            .performScrollTo()
            .assertTextContains("You're off the path now — Undo back to it, and I'll show one turn at a time again.")
        assertEquals("off the path, the authored step's Moves are not shown", emptyList<String>(), tagsStartingWith("moveChip:"))
        assertEquals(HintRung.TARGET, host.state.value.shownRung)
        node("lesson:hint:line").assertDoesNotExist()

        runBlocking { host.dispatch(SessionEvent::Undo) }
        rule.waitForIdle()
        node("lesson:hint:line").performScrollTo().assertTextContains("The Moves are below.", substring = true)
        node("lesson:assistance").performScrollTo().assertTextContains("One turn at a time, since this step tripped you up 3 times.")
        assertEquals(listOf("moveChip:R'"), tagsStartingWith("moveChip:"))
        node("mode:TEST_ME").assertIsSelected()
    }

    /** Two mistakes on the corner Lesson's step, dispatched without waiting for idle, so a paused clock can watch what follows. */
    private fun tripUpTwiceWithPausedClock() {
        rule.mainClock.autoAdvance = false
        runBlocking {
            repeat(2) {
                host.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.R, Turn.CLOCKWISE), it) }
                host.dispatch(SessionEvent::Undo)
            }
        }
    }

    private fun sessionColors() =
        host.state.value.virtual
            .toFacelets()
            .colors
            .map { Color(StickerAppearance.of(it).fill) }

    @Test
    fun `escalating to demonstrate plays the step on the net once with no Hint tap and changes nothing`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        val demonstration = (Demonstration.of(cornerLesson) as DemonstrationResult.Ready).demonstration
        val endColors =
            demonstration.start
                .apply(demonstration.steps[0].moves)
                .toFacelets()
                .colors
                .map { Color(StickerAppearance.of(it).fill) }
        tripUpTwiceWithPausedClock()
        val before = host.state.value
        assertEquals(AssistanceLevel.DEMONSTRATE, before.assistance)
        var played = false
        repeat(DEMO_CHECKS * 2) {
            if (!played) {
                rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
                played = drawnColors() == endColors
            }
        }
        assertTrue("the net never played the step without a Hint tap", played)
        rule.mainClock.advanceTimeBy(REORIENT_HOLD_MILLIS + REORIENT_STEP_MILLIS + 500)
        rule.mainClock.autoAdvance = true
        assertNetMatchesSession("net returns to the session after the demonstration")
        assertEquals(HintRung.NONE, host.state.value.hintRung)
        assertEquals(0, host.state.value.hintsUsed)
        assertEquals(TeachingMode.TEST_ME, host.state.value.teachingMode)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)

        // Recomposition and leaving and returning to the level do not replay it.
        switchTo(TeachingMode.SHOW_ME)
        switchTo(TeachingMode.TEST_ME)
        assertEquals(AssistanceLevel.DEMONSTRATE, host.state.value.assistance)
        rule.mainClock.autoAdvance = false
        repeat(DEMO_CHECKS) {
            rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
            assertEquals("the demonstration played again", sessionColors(), drawnColors())
        }
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun `reopening the screen after the escalation demonstration does not replay it`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        tripUpTwiceWithPausedClock()
        var running = false
        repeat(DEMO_CHECKS * 2) {
            if (!running) {
                rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
                running = drawnColors() != sessionColors()
            }
        }
        assertTrue("the escalation demonstration never started", running)
        rule.mainClock.autoAdvance = true
        rule.waitUntil(5_000) { host.state.value.demonstratedSteps == setOf(0) }
        rule.waitForIdle()

        screenShown = false
        rule.waitForIdle()
        node("lesson:panel").assertDoesNotExist()
        rule.mainClock.autoAdvance = false
        screenShown = true
        var frames = 0
        while (rule.onAllNodesWithTag("cube3d").fetchSemanticsNodes().isEmpty() && frames++ < 20) rule.mainClock.advanceTimeByFrame()
        assertEquals(AssistanceLevel.DEMONSTRATE, host.state.value.assistance)
        repeat(DEMO_CHECKS * 2) {
            rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
            assertEquals("the demonstration played again", sessionColors(), drawnColors())
        }
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun `a Move during the escalation demonstration stops it and the net shows the post-Move session`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        tripUpTwiceWithPausedClock()
        var running = false
        repeat(DEMO_CHECKS * 2) {
            if (!running) {
                rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
                running = drawnColors() != sessionColors()
            }
        }
        assertTrue("the escalation demonstration never started", running)
        // Scroll while the clock runs: a paused clock never ends the scroll.
        rule.mainClock.autoAdvance = true
        node("moveKey:L").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.history.done.size == 1 }
        assertNetMatchesSession("after a Move interrupts the demonstration")
        assertEquals(TeachingMode.TEST_ME, host.state.value.teachingMode)
    }

    @Test
    fun `repeated success reduces the Hint Ladder to two rungs`() {
        open(crossLesson.id.value, adaptiveAssistance = true)
        runBlocking {
            host.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.F, Turn.HALF), it) }
            host.dispatch(SessionEvent::StepAdvanced)
            host.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.R, Turn.HALF), it) }
            host.dispatch(SessionEvent::StepAdvanced)
        }
        rule.waitForIdle()
        node("lesson:assistance").performScrollTo().assertTextContains("Fewer hints now — you've got this step.")
        node("lesson:hint").performScrollTo().assertTextContains("Hint (0/2)").assertIsEnabled()
        tapHint(HintRung.CLUE)
        node("lesson:hint").assertTextContains("Hint (1/2)")
        tapHint(HintRung.TARGET)
        node("lesson:hint").assertTextContains("Hint (2/2)").assertIsNotEnabled()
        node("mode:GUIDE_ME").assertIsSelected()
    }

    @Test
    fun `learner summary follows committed Moves in all learner modes`() {
        open(cornerLesson.id.value)
        listOf(TeachingMode.GUIDE_ME, TeachingMode.TEST_ME, TeachingMode.LET_ME_TRY).forEach { mode ->
            switchTo(mode)

            fun assertSummary() {
                val state = host.state.value.virtual
                val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
                val strings =
                    dev.cubentia.app.content
                        .ContentStrings(bundle.strings)
                val expected =
                    dev.cubentia.domain.predicate.CubeSummary
                        .of(state, cornerLesson.completion)
                        .joinToString("; ") { strings.resolve(it) }
                assertEquals(listOf(expected), node("cube3d").fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
            }
            assertSummary()
            val revision = host.state.value.revision
            node("moveKey:F").performClick()
            rule.waitUntil(5_000) { host.state.value.revision > revision }
            rule.waitForIdle()
            assertSummary()
        }
    }

    @Test
    fun `platform traversal follows learner stage order in every learner mode on a wide screen`() {
        RuntimeEnvironment.setQualifiers("w1200dp-h1600dp")
        assertLearnerTraversal()
    }

    @Test
    fun `platform traversal follows learner stage order in every learner mode on a compact screen`() {
        // Tall enough that the scrolling panel shows whole; TalkBack only walks nodes on screen.
        RuntimeEnvironment.setQualifiers("w400dp-h2400dp")
        assertLearnerTraversal()
    }

    @Test
    fun `the corner lesson cube reads its Objective progress in words`() {
        open(cornerLesson.id.value)
        switchTo(TeachingMode.TEST_ME)

        fun spoken() = node("cube3d").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertEquals("White cross solved; 3 of 4 first-layer corners placed", spoken())
        // L D L' takes the front-left white corner out of its slot and keeps the cross.
        press("L", 1)
        press("D", 2)
        press("L'", 3)
        assertEquals("White cross solved; 2 of 4 first-layer corners placed", spoken())
    }

    @Test
    fun `the rung 3 demonstration's held frame reads the shown cube's Objective progress, then the session's again`() {
        val demonstration = (Demonstration.of(cornerLesson) as DemonstrationResult.Ready).demonstration
        open(cornerLesson.id.value)
        switchTo(TeachingMode.TEST_ME)

        fun spoken() = node("cube3d").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        // L D L' takes the front-left white corner out of its slot, so the session's cube differs from the shown one.
        press("L", 1)
        press("D", 2)
        press("L'", 3)
        val session = spoken()
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        val step = demonstration.steps[host.state.value.stepIndex]
        val end = demonstration.start.apply(demonstration.moves.take(step.firstMove)).apply(step.moves)
        val strings = (catalog.state.value as CatalogState.Ready).strings
        val expected =
            dev.cubentia.domain.predicate.CubeSummary
                .of(end, cornerLesson.completion)
                .joinToString("; ") { strings.resolve(it) }
        assertNotEquals(session, expected)

        node("lesson:hint").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:hint").performClick()
        val endColors = end.toFacelets().colors.map { Color(StickerAppearance.of(it).fill) }
        var held = false
        repeat(DEMO_CHECKS * 2) {
            if (!held) {
                rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
                held = drawnColors() == endColors
            }
        }
        assertTrue("the net never held the step's end", held)
        // Summary, Read faces and Solved all describe the presented cube at the held frame.
        rule.mainClock.advanceTimeBy(REORIENT_STEP_MILLIS)
        assertEquals(endColors, drawnColors())
        assertEquals(expected, spoken())

        rule.mainClock.advanceTimeBy(REORIENT_HOLD_MILLIS + REORIENT_STEP_MILLIS + 500)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertNetMatchesSession("net returns to the session after the demonstration")
        assertEquals(session, spoken())
    }

    @Test
    fun `Show me reads the shown Demonstration state's Objective progress`() {
        open(cornerLesson.id.value)
        switchTo(TeachingMode.SHOW_ME)

        fun spoken() = node("cube3d").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertEquals("White cross solved; 3 of 4 first-layer corners placed", spoken())
        node("playback:end").performClick()
        rule.waitForIdle()
        assertEquals("White cross solved; First-layer corners solved", spoken())
    }

    @Test
    fun `Show me mid-turn the arrow, emphasis, Move label and summary describe one presented frame`() {
        val demonstration = (Demonstration.of(cornerLesson) as DemonstrationResult.Ready).demonstration
        val moves = demonstration.moves
        val states = moves.runningFold(demonstration.start) { state, move -> state.apply(move) }
        assertEquals("the drawn colors identify the state", states.size, states.map(::colorsOf).distinct().size)
        open(cornerLesson.id.value)
        switchTo(TeachingMode.SHOW_ME)
        rule.mainClock.autoAdvance = false
        // The first turn is presenting before the transport runs ahead to the end.
        node("playback:forward").performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        repeat(moves.size - 1) { node("playback:forward").performClick() }

        var behindTheTransport = false
        repeat(moves.size * PresentationQueue.TURN_MILLIS / FRAME_MILLIS + 4) {
            rule.mainClock.advanceTimeByFrame()
            node("playback:counter").assertTextEquals("${moves.size} / ${moves.size}")
            val drawn = states.indexOfFirst { colorsOf(it) == drawnColors() }
            assertTrue("the cube drew a state off the Demonstration", drawn >= 0)
            val arrow = node("cube3d").fetchSemanticsNode().config[RenderedArrowKey].notation
            node("playback:move").assertTextEquals(arrow)
            // The presented turn starts from the drawn state, or has just ended on it.
            val turn = listOf(drawn, drawn - 1).firstOrNull { moves.getOrNull(it)?.let(Notation::format) == arrow }
            assertNotNull("arrow $arrow is not a turn at drawn state $drawn", turn)
            val focus = demonstration.steps[demonstration.stepIndexAt(turn!!)].focus
            val facelets = states[drawn].toFacelets()

            fun stickersWhose(matches: (Piece) -> Boolean) =
                (0 until Facelets.SIZE).filter { Piece.at(facelets, it)?.let(matches) == true }.map { "sticker:$it" }.toSet()
            assertEquals(stickersWhose { it in focus.target }, stickersWith(StickerHighlightedKey))
            assertEquals(stickersWhose { it !in focus.lit && it !in focus.target }, stickersWith(StickerDimmedKey))
            assertEquals(summaryOf(states[drawn]), spokenCube())
            if (turn < moves.lastIndex && summaryOf(states[drawn]) != summaryOf(states.last())) behindTheTransport = true
        }
        assertTrue("never sampled the renderer behind the transport", behindTheTransport)
        assertEquals(colorsOf(states.last()), drawnColors())
        rule.mainClock.autoAdvance = true
    }

    // GH #557: with turns queued, the Show me step card describes the step the cube is turning, not the transport's.
    @Test
    fun `Show me step card follows the presented turn while the transport runs ahead`() {
        val id = twoStepLesson().id.value
        open(id)
        switchTo(TeachingMode.SHOW_ME)
        rule.mainClock.autoAdvance = false
        // Step 1's Move is turning when the transport runs on to step 2's.
        node("playback:forward").performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        node("playback:forward").performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        node("playback:counter").assertTextContains("2 / 2")
        assertStepTexts(1, id)
        node("lesson:notice").assertTextContains("Notice 1 of $id")
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertStepTexts(2, id)
        node("lesson:notice").assertTextContains("Notice 2 of $id")
    }

    @Test
    fun `Show me holds a step's Notice until the cube starts the step's last Move`() {
        val id = oneLongStepLesson().id.value
        open(id)
        switchTo(TeachingMode.SHOW_ME)
        rule.mainClock.autoAdvance = false
        node("playback:forward").performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        node("playback:forward").performClick()
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        node("playback:counter").assertTextContains("2 / 2")
        node("lesson:notice").assertDoesNotExist()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        node("lesson:notice").assertTextContains("Notice 1 of $id")
    }

    @Test
    fun `a Learner Move's summary describes the drawn cube until its turn has finished`() {
        open(cornerLesson.id.value)
        switchTo(TeachingMode.TEST_ME)
        node("moveKey:L").performScrollTo()
        rule.waitForIdle()
        val before = host.state.value
        rule.mainClock.autoAdvance = false
        node("moveKey:L").performSemanticsAction(SemanticsActions.OnClick)
        awaitSessionWithoutFrames { it.revision > before.revision }

        var turning = false
        repeat(PresentationQueue.TURN_MILLIS / FRAME_MILLIS + 6) {
            rule.mainClock.advanceTimeByFrame()
            val committed = host.state.value
            val drawn = listOf(before.virtual, committed.virtual).first { colorsOf(it) == drawnColors() }
            assertEquals(summaryOf(drawn), spokenCube())
            if (committed.revision > before.revision && drawn == before.virtual) turning = true
        }
        rule.mainClock.autoAdvance = true
        assertTrue("never sampled the committed Move still turning", turning)
        assertNotEquals(summaryOf(before.virtual), summaryOf(host.state.value.virtual))
        assertNetMatchesSession("the turn finished")
        assertEquals(summaryOf(host.state.value.virtual), spokenCube())
    }

    @Test
    fun `a demonstration turn's arrow and summary describe the drawn cube`() {
        val demonstration = (Demonstration.of(cornerLesson) as DemonstrationResult.Ready).demonstration
        open(cornerLesson.id.value)
        switchTo(TeachingMode.TEST_ME)
        press("L", 1)
        press("D", 2)
        press("L'", 3)
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        val session = host.state.value.virtual
        val step = demonstration.steps[host.state.value.stepIndex]
        val start = demonstration.start.apply(demonstration.moves.take(step.firstMove))
        val states = step.moves.runningFold(start) { state, move -> state.apply(move) }

        node("lesson:hint").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:hint").performClick()
        var midTurn = false
        // Each Move turns from its drawn state and is still pointed at once drawn there, until the next is shown.
        val expected =
            step.moves.flatMapIndexed { index, move ->
                listOf(index to Notation.format(move), index + 1 to Notation.format(move))
            }
        // Each distinct (drawn step state, arrow) pair, in the order sampled.
        val pointed = mutableListOf<Pair<Int, String?>>()
        val millis = step.moves.size * REORIENT_STEP_MILLIS + REORIENT_HOLD_MILLIS
        repeat((millis / FRAME_MILLIS).toInt() + 20) {
            rule.mainClock.advanceTimeByFrame()
            val drawn = (listOf(session) + states).first { colorsOf(it) == drawnColors() }
            assertEquals(summaryOf(drawn), spokenCube())
            val arrow =
                node("cube3d")
                    .fetchSemanticsNode()
                    .config
                    .getOrNull(RenderedArrowKey)
                    ?.notation
            val turn = states.indexOf(drawn)
            // Until the net snaps back to the session, every frame's arrow is checked below.
            if (turn >= 0 && pointed.size < expected.size) {
                if (pointed.lastOrNull() != turn to arrow) pointed += turn to arrow
            }
            if (turn in step.moves.indices && arrow == Notation.format(step.moves[turn]) &&
                summaryOf(drawn) != summaryOf(states[turn + 1])
            ) {
                midTurn = true
            }
        }
        rule.mainClock.autoAdvance = true
        assertEquals(expected, pointed)
        assertTrue("never sampled a demonstration turn that changes the summary", midTurn)
        assertNetMatchesSession("net returns to the session after the demonstration")
        assertEquals(summaryOf(session), spokenCube())
    }

    @Test
    fun `a demonstration starting while a Learner Move is turning points at that turn first, then at its own Moves`() {
        val demonstration = (Demonstration.of(cornerLesson) as DemonstrationResult.Ready).demonstration
        open(cornerLesson.id.value)
        switchTo(TeachingMode.TEST_ME)
        press("L", 1)
        press("D", 2)
        press("L'", 3)
        tapHint(HintRung.CLUE)
        tapHint(HintRung.TARGET)
        val step = demonstration.steps[host.state.value.stepIndex]
        val demonstrated = step.moves.map(Notation::format)
        val key = listOf("U", "D", "F", "B").first { it !in demonstrated }
        node("moveKey:$key").performScrollTo()
        rule.waitForIdle()
        val before = host.state.value
        rule.mainClock.autoAdvance = false
        // The semantics actions, so neither tap needs a frame or a scroll while the turn is presenting.
        node("moveKey:$key").performSemanticsAction(SemanticsActions.OnClick)
        awaitSessionWithoutFrames { it.history.done.size == before.history.done.size + 1 }
        // Two frames: the renderer picks the committed Move up and starts turning it.
        repeat(2) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("its turn is still presenting", colorsOf(before.virtual), drawnColors())

        node("lesson:hint").performSemanticsAction(SemanticsActions.OnClick)
        awaitSessionWithoutFrames { it.hintRung == HintRung.DEMONSTRATION }
        val pointed = mutableListOf<String?>()
        val millis = step.moves.size * REORIENT_STEP_MILLIS + REORIENT_HOLD_MILLIS
        repeat((millis / FRAME_MILLIS).toInt() + 20) {
            rule.mainClock.advanceTimeByFrame()
            val arrow =
                node("cube3d")
                    .fetchSemanticsNode()
                    .config
                    .getOrNull(RenderedArrowKey)
                    ?.notation
            // Off the authored path there is no hint arrow, so the first arrow is the demonstration's.
            if (pointed.isEmpty() && arrow != null) assertEquals("still the Learner's turn", colorsOf(before.virtual), drawnColors())
            if (pointed.lastOrNull() != arrow) pointed += arrow
        }
        val expected =
            (listOf(key) + demonstrated).fold(emptyList<String>()) { all, next ->
                if (all.lastOrNull() ==
                    next
                ) {
                    all
                } else {
                    all + next
                }
            }
        assertEquals(expected, pointed.take(expected.size))
        rule.mainClock.autoAdvance = true
    }

    /**
     * Waits in wall time, the frame clock stopped, for the session (reduced off the main thread) to
     * meet [condition], then runs what resumes on the main thread.
     */
    private fun awaitSessionWithoutFrames(condition: (SessionState) -> Boolean) {
        val deadline = System.nanoTime() + SESSION_WAIT_NANOS
        do {
            assertTrue("the session never got there", System.nanoTime() < deadline)
            rule.waitForIdle()
            Thread.sleep(SESSION_SETTLE_MILLIS)
        } while (!condition(host.state.value))
        Thread.sleep(SESSION_SETTLE_MILLIS)
        rule.waitForIdle()
    }

    private fun colorsOf(state: dev.cubentia.domain.cube.CubeState): List<Color> =
        state.toFacelets().colors.map { Color(StickerAppearance.of(it).fill) }

    private fun spokenCube(): String = node("cube3d").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()

    /** What the corner lesson's cube reads for [state]. */
    private fun summaryOf(state: dev.cubentia.domain.cube.CubeState): String {
        val strings = (catalog.state.value as CatalogState.Ready).strings
        return dev.cubentia.domain.predicate.CubeSummary
            .of(state, cornerLesson.completion)
            .joinToString("; ") { strings.resolve(it) }
    }

    @Test
    fun `Show me offers Read faces on the cube and the Lesson stage's frame label`() {
        open(cornerLesson.id.value)
        switchTo(TeachingMode.SHOW_ME)
        val cube = node("cube3d").fetchSemanticsNode().config
        assertEquals("Read faces", cube[androidx.compose.ui.semantics.SemanticsActions.CustomActions].single().label)
        val frame = node("stage:frame").fetchSemanticsNode().config
        node("stage:frame").assertTextEquals("VIRTUAL")
        assertEquals(LiveRegionMode.Polite, frame[SemanticsProperties.LiveRegion])
        val certainty =
            when (
                host.state.value.decision!!
                    .certainty
            ) {
                Certainty.VERIFIED -> "Verified"
                Certainty.LIKELY -> "Likely"
                Certainty.UNKNOWN -> "Unknown"
            }
        assertEquals(certainty, frame[SemanticsProperties.StateDescription])
    }

    @Test
    fun `platform traversal follows Show me stage order on a wide screen`() {
        RuntimeEnvironment.setQualifiers("w1200dp-h1600dp")
        assertStageTraversal(listOf(TeachingMode.SHOW_ME))
    }

    @Test
    fun `platform traversal follows Show me stage order on a compact screen`() {
        // Tall enough that the scrolling panel shows whole; TalkBack only walks nodes on screen.
        RuntimeEnvironment.setQualifiers("w400dp-h2400dp")
        assertStageTraversal(listOf(TeachingMode.SHOW_ME))
    }

    private fun assertLearnerTraversal() =
        assertStageTraversal(listOf(TeachingMode.GUIDE_ME, TeachingMode.TEST_ME, TeachingMode.LET_ME_TRY))

    /**
     * Walks Compose's platform traversal chain (what TalkBack follows) in each of [modes] and checks
     * frame label → cube → Move key bar → stage toolbar → lesson panel → Teaching Mode switcher; Show me
     * has the playback controls where the Move key bar is and its view controls in the toolbar's place.
     */
    private fun assertStageTraversal(modes: List<TeachingMode>) {
        val app =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<Application>()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(android.accessibilityservice.AccessibilityServiceInfo()))
        }
        open(cornerLesson.id.value)
        modes.forEach { mode ->
            switchTo(mode)
            val showMe = mode == TeachingMode.SHOW_ME
            val frame = node("stage:frame").fetchSemanticsNode().id
            val cube = node("cube3d").fetchSemanticsNode().id
            val move = node(if (showMe) "playback:playPause" else "moveKey:U").fetchSemanticsNode().id
            val undo = node(if (showMe) "stage:viewMenu" else "toolbar:undo").fetchSemanticsNode().id
            val objective = node("lesson:objective").fetchSemanticsNode().id
            val hint = node("lesson:hint").fetchSemanticsNode().id
            val next = node("lesson:next").fetchSemanticsNode().id
            val modeOption = node("mode:SHOW_ME").fetchSemanticsNode().id

            fun walkFrom(start: Int): List<Int> =
                rule.runOnIdle {
                    val provider = accessibilityHost.accessibilityNodeProvider!!
                    val key = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
                    val result = mutableListOf<Int>()
                    var id = start
                    while (id != -1 && id !in result) {
                        result += id
                        val info = provider.createAccessibilityNodeInfo(id) ?: break
                        provider.addExtraDataToAccessibilityNodeInfo(id, info, key, null)
                        id = info.extras.getInt(key, -1)
                    }
                    result
                }
            val chain = walkFrom(frame)
            assertEquals("$mode: the cube follows the frame label directly: $chain", cube, chain.getOrNull(1))
            listOf(cube to move, move to undo, undo to objective, objective to hint, hint to next, next to modeOption)
                .forEach { (before, after) ->
                    assertTrue(
                        "$mode traversal $before before $after: $chain",
                        before in chain && after in chain && chain.indexOf(before) < chain.indexOf(after),
                    )
                }
            node("stage:viewMenu").performClick()
            node("viewRotate:left").performClick()
            rule.waitForIdle()
            val badge = node("stage:viewRotated").fetchSemanticsNode().id
            val rotatedChain = walkFrom(frame)
            assertEquals("$mode: the rotated badge follows the frame label directly: $rotatedChain", badge, rotatedChain.getOrNull(1))
            assertEquals("$mode: the cube follows the rotated badge: $rotatedChain", cube, rotatedChain.getOrNull(2))
            node("stage:viewRotated").performClick()
            rule.waitForIdle()
        }
    }

    private fun openFromShell(adaptive: Boolean) {
        rule.setContent {
            CubentiaTheme {
                AppShell(
                    host = host,
                    catalog = catalog,
                    freeCube = FreeCubeViewModel(),
                    showDebugToggles = false,
                    flags = testFlags(adaptive = adaptive),
                )
            }
        }
        node("learn:stage:stage-01-basics").performClick()
        node("learn:lesson:lesson-01-01").performClick()
        rule.waitUntil(5_000) {
            host.state.value.lesson
                ?.id == whiteCrossLesson().id &&
                rule.onAllNodesWithTag("lesson:panel").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
    }

    @Test
    fun `the shell starts a Lesson with adaptive assistance when its flag is on`() {
        openFromShell(adaptive = true)
        assertTrue(host.state.value.adaptiveAssistance)
    }

    @Test
    fun `the shell starts a Lesson without adaptive assistance when its flag is off`() {
        openFromShell(adaptive = false)
        assertFalse(host.state.value.adaptiveAssistance)
    }

    @Test
    fun `one mistake outlines exactly the step's target with no Move chips`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        tripUp(1)
        assertEquals(HintRung.NONE, host.state.value.hintRung)
        node("lesson:assistance").performScrollTo().assertTextContains("Pointing out the piece, since this step tripped you up.")
        val facelets =
            host.state.value.virtual
                .toFacelets()
        val expected =
            (0 until Facelets.SIZE)
                .filter { Piece.at(facelets, it) in HintLadder.highlight(cornerLesson, 0) }
                .map { "sticker:$it" }
                .toSet()
        assertTrue(expected.isNotEmpty())
        assertEquals(expected, stickersWith(StickerHighlightedKey))
        assertEquals(emptyList<String>(), tagsStartingWith("moveChip:"))
    }

    @Test
    fun `one Hint from the demonstrate floor plays the step on the net, then shows the session again`() {
        open(cornerLesson.id.value, adaptiveAssistance = true)
        switchTo(TeachingMode.TEST_ME)
        tripUp(2)
        val before = host.state.value
        assertEquals(HintRung.NONE, before.hintRung)
        assertEquals(HintRung.TARGET, before.shownRung)
        assertNetMatchesSession("before the demonstration")

        val demonstration = (Demonstration.of(cornerLesson) as DemonstrationResult.Ready).demonstration
        val end = demonstration.start.apply(demonstration.steps[0].moves)
        val endColors = end.toFacelets().colors.map { Color(StickerAppearance.of(it).fill) }
        // Scroll while the clock runs: the Assistance line pushes Hint below the fold, and a paused clock never ends the scroll.
        node("lesson:hint").performScrollTo()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        node("lesson:hint").performClick()
        var played = false
        repeat(DEMO_CHECKS * 2) {
            if (!played) {
                rule.mainClock.advanceTimeBy(DEMO_CHECK_MILLIS)
                played = drawnColors() == endColors
            }
        }
        assertTrue("the net never showed the step played from its authored start", played)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)

        rule.mainClock.advanceTimeBy(REORIENT_HOLD_MILLIS + REORIENT_STEP_MILLIS + 500)
        rule.mainClock.autoAdvance = true
        assertNetMatchesSession("net returns to the session after the demonstration")
        assertEquals(HintRung.DEMONSTRATION, host.state.value.hintRung)
        assertEquals(1, host.state.value.hintsUsed)
        assertEquals(before.revision, host.state.value.revision)
        assertEquals(before.history, host.state.value.history)
    }

    @Test
    fun `completing lesson-06-03 for the first time displays the first solve milestone overlay`() {
        val shipped = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val ready = CatalogState.Ready(shipped)
        val entry = ready.lessons.single { it.lesson.id.value == "lesson-06-03" }
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            CubentiaTheme {
                LessonScreen(
                    host = host,
                    entry = entry,
                    strings = ready.strings,
                    modes = TeachingMode.entries,
                    onClose = { closed++ },
                    onPracticeNewScramble = { practiceNewScrambleClicked++ },
                )
            }
        }
        rule.waitUntil(5_000) {
            host.state.value.lesson
                ?.id
                ?.value == "lesson-06-03"
        }
        rule.waitForIdle()

        node("milestone:overlay").assertDoesNotExist()

        val lesson = entry.lesson
        // Step 1: D L D' R' D L' D' R
        val step1Moves = (Notation.parse(lesson.steps[0].moves) as dev.cubentia.domain.cube.NotationResult.Parsed).moves
        step1Moves.forEach { move ->
            runBlocking { host.dispatch { SessionEvent.MoveCommitted(move, it) } }
        }
        runBlocking { host.dispatch(SessionEvent::StepAdvanced) }

        // Step 2: L D' L D L D L D' L' D' L2
        val step2Moves = (Notation.parse(lesson.steps[1].moves) as dev.cubentia.domain.cube.NotationResult.Parsed).moves
        step2Moves.forEach { move ->
            runBlocking { host.dispatch { SessionEvent.MoveCommitted(move, it) } }
        }
        rule.waitForIdle()

        assertTrue(
            host.state.value.decision
                ?.satisfied == true,
        )
        node("milestone:overlay").assertExists()
        node("milestone:burst").assertExists()
        node("milestone:headline").assertExists()

        node("milestone:practice").performClick()
        assertEquals(1, practiceNewScrambleClicked)
    }

    @Test
    fun `completing lesson-06-03 when already completed suppresses the first solve milestone overlay`() {
        val progressRepo =
            object : ProgressRepository {
                override suspend fun all(): ProgressLoad =
                    ProgressLoad.Found(
                        listOf(ProgressEvent.LessonCompleted(LessonId("lesson-06-03"))),
                    )

                override suspend fun append(records: List<ProgressRecord>): ProgressSave = ProgressSave.Saved
            }
        val replayHost =
            SessionHost(
                clock = TickingClock(),
                confined = Dispatchers.Main.immediate,
                progress = progressRepo,
            )
        val shipped = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        runBlocking { replayHost.restore(shipped) }
        val ready = CatalogState.Ready(shipped)
        val entry = ready.lessons.single { it.lesson.id.value == "lesson-06-03" }
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            CubentiaTheme {
                LessonScreen(
                    host = replayHost,
                    entry = entry,
                    strings = ready.strings,
                    modes = TeachingMode.entries,
                    onClose = { closed++ },
                    onPracticeNewScramble = { practiceNewScrambleClicked++ },
                )
            }
        }
        rule.waitUntil(5_000) {
            replayHost.state.value.lesson
                ?.id
                ?.value == "lesson-06-03"
        }
        rule.waitForIdle()

        node("milestone:overlay").assertDoesNotExist()

        val lesson = entry.lesson
        // Step 1: D L D' R' D L' D' R
        val step1Moves = (Notation.parse(lesson.steps[0].moves) as dev.cubentia.domain.cube.NotationResult.Parsed).moves
        step1Moves.forEach { move ->
            runBlocking { replayHost.dispatch { SessionEvent.MoveCommitted(move, it) } }
        }
        runBlocking { replayHost.dispatch(SessionEvent::StepAdvanced) }

        // Step 2: L D' L D L D L D' L' D' L2
        val step2Moves = (Notation.parse(lesson.steps[1].moves) as dev.cubentia.domain.cube.NotationResult.Parsed).moves
        step2Moves.forEach { move ->
            runBlocking { replayHost.dispatch { SessionEvent.MoveCommitted(move, it) } }
        }
        rule.waitForIdle()

        assertTrue(
            replayHost.state.value.decision
                ?.satisfied == true,
        )
        node("milestone:overlay").assertDoesNotExist()
    }

    @Test
    fun `completing an attempt meeting stage mastery condition displays the stage mastery milestone overlay`() {
        val attemptRepo =
            object : AttemptRepository {
                override suspend fun all(): dev.cubentia.application.port.AttemptLoad =
                    dev.cubentia.application.port.AttemptLoad.Found(
                        listOf(
                            AttemptRecord(
                                attemptId = "att-1",
                                sessionId = "s-1",
                                revision = 1L,
                                event = dev.cubentia.application.session.AttemptEvent.ENDED,
                                objectiveId = "practice-stage-02-first-cross",
                                outcome = AttemptOutcome.COMPLETED,
                                errors = 0,
                                hints = 0,
                                assistanceLevel = AssistanceLevel.REDUCED,
                                at = Instant.fromEpochMilliseconds(100),
                            ),
                        ),
                    )
            }
        val masteryHost =
            SessionHost(
                clock = TickingClock(),
                confined = Dispatchers.Main.immediate,
                attempts = attemptRepo,
            )
        val shipped = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        runBlocking { masteryHost.restore(shipped) }
        val ready = CatalogState.Ready(shipped)
        val stage2 = ready.bundle.stages.first { it.id == StageId("stage-02-first-cross") }
        val lastLesson = stage2.lessons.last()
        val entry = ready.lessons.single { it.lesson.id == lastLesson.id }
        var nextStageOffered: StageId? = null
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            CubentiaTheme {
                LessonScreen(
                    host = masteryHost,
                    entry = entry,
                    strings = ready.strings,
                    modes = TeachingMode.entries,
                    onClose = { closed++ },
                    stages = ready.bundle.stages,
                    onNextStage = { nextStageOffered = it },
                )
            }
        }
        rule.waitUntil(5_000) {
            masteryHost.state.value.lesson
                ?.id == lastLesson.id
        }
        rule.waitForIdle()
        node("milestone:overlay").assertDoesNotExist()

        // Complete the lesson's steps
        lastLesson.steps.forEachIndexed { index, step ->
            val moves = (Notation.parse(step.moves) as dev.cubentia.domain.cube.NotationResult.Parsed).moves
            moves.forEach { move ->
                runBlocking { masteryHost.dispatch { SessionEvent.MoveCommitted(move, it) } }
            }
            if (index < lastLesson.steps.size - 1) {
                runBlocking { masteryHost.dispatch(SessionEvent::StepAdvanced) }
            }
        }
        rule.waitForIdle()

        assertTrue(
            masteryHost.state.value.decision
                ?.satisfied == true,
        )
        node("milestone:overlay").assertExists()
        node("milestone:burst").assertExists()
        node("milestone:headline").assertExists().assertTextContains("First cross mastered.")
        node("milestone:nextStage").assertExists().assertTextContains("First-layer corners").performClick()
        assertEquals(StageId("stage-03-first-layer-corners"), nextStageOffered)
    }

    @Test
    fun `completing an attempt on an already-mastered stage suppresses the stage mastery milestone overlay`() {
        val attemptRepo =
            object : AttemptRepository {
                override suspend fun all(): dev.cubentia.application.port.AttemptLoad =
                    dev.cubentia.application.port.AttemptLoad.Found(
                        listOf(
                            AttemptRecord(
                                attemptId = "att-1",
                                sessionId = "s-1",
                                revision = 1L,
                                event = dev.cubentia.application.session.AttemptEvent.ENDED,
                                objectiveId = "practice-stage-02-first-cross",
                                outcome = AttemptOutcome.COMPLETED,
                                errors = 0,
                                hints = 0,
                                assistanceLevel = AssistanceLevel.REDUCED,
                                at = Instant.fromEpochMilliseconds(100),
                            ),
                            AttemptRecord(
                                attemptId = "att-2",
                                sessionId = "s-2",
                                revision = 2L,
                                event = dev.cubentia.application.session.AttemptEvent.ENDED,
                                objectiveId = "practice-stage-02-first-cross",
                                outcome = AttemptOutcome.COMPLETED,
                                errors = 0,
                                hints = 0,
                                assistanceLevel = AssistanceLevel.REDUCED,
                                at = Instant.fromEpochMilliseconds(200),
                            ),
                        ),
                    )
            }
        val masteryHost =
            SessionHost(
                clock = TickingClock(),
                confined = Dispatchers.Main.immediate,
                attempts = attemptRepo,
            )
        val shipped = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        runBlocking { masteryHost.restore(shipped) }
        val ready = CatalogState.Ready(shipped)
        val stage2 = ready.bundle.stages.first { it.id == StageId("stage-02-first-cross") }
        val lastLesson = stage2.lessons.last()
        val entry = ready.lessons.single { it.lesson.id == lastLesson.id }
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            CubentiaTheme {
                LessonScreen(
                    host = masteryHost,
                    entry = entry,
                    strings = ready.strings,
                    modes = TeachingMode.entries,
                    onClose = {},
                    stages = ready.bundle.stages,
                )
            }
        }
        rule.waitUntil(5_000) {
            masteryHost.state.value.lesson
                ?.id == lastLesson.id
        }
        rule.waitForIdle()
        node("milestone:overlay").assertDoesNotExist()

        // Complete the lesson's steps
        lastLesson.steps.forEachIndexed { index, step ->
            val moves = (Notation.parse(step.moves) as dev.cubentia.domain.cube.NotationResult.Parsed).moves
            moves.forEach { move ->
                runBlocking { masteryHost.dispatch { SessionEvent.MoveCommitted(move, it) } }
            }
            if (index < lastLesson.steps.size - 1) {
                runBlocking { masteryHost.dispatch(SessionEvent::StepAdvanced) }
            }
        }
        rule.waitForIdle()

        assertTrue(
            masteryHost.state.value.decision
                ?.satisfied == true,
        )
        node("milestone:overlay").assertDoesNotExist()
    }

    @Test
    fun `completing a practice scramble meeting stage mastery condition displays the milestone overlay`() {
        val attemptRepo =
            object : AttemptRepository {
                override suspend fun all(): dev.cubentia.application.port.AttemptLoad =
                    dev.cubentia.application.port.AttemptLoad.Found(
                        listOf(
                            AttemptRecord(
                                attemptId = "att-1",
                                sessionId = "s-1",
                                revision = 1L,
                                event = dev.cubentia.application.session.AttemptEvent.ENDED,
                                objectiveId = "practice-stage-02-first-cross",
                                outcome = AttemptOutcome.COMPLETED,
                                errors = 0,
                                hints = 0,
                                assistanceLevel = AssistanceLevel.REDUCED,
                                at = Instant.fromEpochMilliseconds(100),
                            ),
                        ),
                    )
            }
        val practiceHost =
            SessionHost(
                clock = TickingClock(),
                confined = Dispatchers.Main.immediate,
                attempts = attemptRepo,
            )
        val shipped = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        runBlocking { practiceHost.restore(shipped) }
        val ready = CatalogState.Ready(shipped)
        val stage2 = ready.bundle.stages.first { it.id == StagePractice.STAGE_2_ID }
        val seededRandom =
            object : dev.cubentia.application.port.RandomSource {
                private val rnd = java.util.Random(42)

                override fun nextInt(until: Int): Int = rnd.nextInt(until)
            }
        val stagePractice = StagePractice(seededRandom)
        val practiceLesson = stagePractice.practiceLesson(StagePractice.STAGE_2_ID)
        val oneMoveAway = CubeState.SOLVED.apply(FaceTurn(Face.F, Turn.COUNTERCLOCKWISE))
        val customLesson =
            practiceLesson.copy(
                entryState = FaceletString.encode(oneMoveAway.toFacelets()),
            )
        val entry = CatalogEntry(customLesson, stage2, shipped.tutorConfig)
        var nextStageOffered: StageId? = null
        rule.setContent {
            accessibilityHost = androidx.compose.ui.platform.LocalView.current
            CubentiaTheme {
                LessonScreen(
                    host = practiceHost,
                    entry = entry,
                    strings = ready.strings,
                    modes = emptyList(),
                    onClose = {},
                    stages = ready.bundle.stages,
                    onNextStage = { nextStageOffered = it },
                    isPractice = true,
                )
            }
        }
        rule.waitUntil(5_000) {
            practiceHost.state.value.kind == SessionKind.PRACTICE
        }
        rule.waitForIdle()
        node("milestone:overlay").assertDoesNotExist()

        // Solve the scramble with F move
        runBlocking {
            practiceHost.dispatch { SessionEvent.MoveCommitted(FaceTurn(Face.F, Turn.CLOCKWISE), it) }
        }
        rule.waitForIdle()

        assertTrue(practiceHost.state.value.objectiveMet)
        node("milestone:overlay").assertExists()
        node("milestone:burst").assertExists()
        node("milestone:headline").assertExists().assertTextContains("First cross mastered.")
        node("milestone:nextStage").assertExists().performClick()
        assertEquals(StageId("stage-03-first-layer-corners"), nextStageOffered)
    }

    @Test
    @Config(qualifiers = "w600dp-h960dp")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun tabletLessonKeepsWholeWordsAtNormalType() {
        open(whiteCrossLesson().id.value)
        rule.assertNoMidWordBreaks()
        val first = rule.onNodeWithTag("mode:SHOW_ME").fetchSemanticsNode().boundsInRoot
        val last = rule.onNodeWithTag("mode:LET_ME_TRY").fetchSemanticsNode().boundsInRoot
        assertTrue(last.top > first.top)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp", fontScale = 2.0f)
    fun rotatedBadgeWrapsInsideCompactLessonStageAt200PercentFont() {
        open(whiteCrossLesson().id.value)
        switchTo(TeachingMode.LET_ME_TRY)
        node("stage:viewMenu").performClick()
        node("viewRotate:left").performClick()
        rule.waitForIdle()
        val stageBounds = node("lesson:stageScroll").getUnclippedBoundsInRoot()
        val badgeBounds = node("stage:viewRotated").getUnclippedBoundsInRoot()
        assertTrue(badgeBounds.left >= stageBounds.left && badgeBounds.right <= stageBounds.right)
    }
}
