package dev.cubentia.app.ui.shell

import android.app.Application
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.cubentia.app.content.LessonCatalog
import dev.cubentia.app.preferences.PreferenceStore
import dev.cubentia.app.random.KotlinRandomSource
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.TickingClock
import dev.cubentia.app.session.testFlags
import dev.cubentia.app.ui.freecube.FreeCubeViewModel
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.application.port.AttemptLoad
import dev.cubentia.application.port.AttemptRepository
import dev.cubentia.application.port.ProgressLoad
import dev.cubentia.application.port.ProgressRecord
import dev.cubentia.application.port.ProgressRepository
import dev.cubentia.application.port.ProgressSave
import dev.cubentia.application.session.AttemptEvent
import dev.cubentia.application.session.AttemptOutcome
import dev.cubentia.application.session.AttemptRecord
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.usecase.StagePractice
import dev.cubentia.application.usecase.TwoLookPractice
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.FaceletString
import dev.cubentia.domain.content.Lesson
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.FaceTurn
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.cube.Turn
import dev.cubentia.domain.tutor.AssistanceLevel
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.TwoLookMastery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random
import kotlin.time.Instant

/** The mastery milestone's actions inside a practice session, as the shell wires them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class AppShellPracticeMilestoneTest {
    @get:Rule val rule = createComposeRule()

    private val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
    private val preferences = PreferenceStore()

    @Test fun `a mastered last-layer practice deals a new practice from its milestone`() {
        val authored = bundle.twoLookStages.first().lessons[1]
        val events =
            bundle.stages.map { ProgressEvent.StageSkippedByCheck(it.id, Instant.fromEpochMilliseconds(0)) } +
                bundle.twoLookStages.flatMap { it.lessons }.map { ProgressEvent.LessonCompleted(it.id) }
        val host = host(events, TwoLookMastery.PRACTICE_ID.value)
        val live = TwoLookPractice.lessonAt(authored.entryState)
        val algorithms = bundle.algorithms.map { moves(it.notation) }
        runBlocking {
            host.restore(bundle)
            host.dispatch { SessionEvent.PracticeStarted(live, bundle.tutorConfig, it, twoLookAlgorithms = algorithms) }
        }
        show(host)
        waitForTag("learn:continue")
        rule.onNodeWithTag("learn:continue").performScrollTo().performClick()
        waitForTag("lesson:goal")

        commit(host, moves(authored.demonstration))
        waitForTag("milestone:practice")
        rule.onNodeWithTag("milestone:practice").performClick()

        rule.waitUntil(5_000) {
            host.state.value.lesson
                ?.entryState
                .let { it != null && it != live.entryState }
        }
        rule.waitForIdle()
        val session = host.state.value
        assertEquals(SessionKind.PRACTICE, session.kind)
        assertEquals(TwoLookMastery.PRACTICE_ID, session.lesson?.id)
        assertNotEquals(live.entryState, session.lesson?.entryState)
        assertTrue(session.history.done.isEmpty())
        assertFalse(session.objectiveMet)
    }

    @Test fun `a mastered Stage practice moves to the next Stage from its milestone`() {
        val stageId = StageId("stage-02-first-cross")
        val events =
            listOf(ProgressEvent.StageUnlocked(stageId, Instant.fromEpochMilliseconds(0))) +
                bundle.stages
                    .take(2)
                    .flatMap { it.lessons }
                    .map { ProgressEvent.LessonCompleted(it.id) }
        val host = host(events, "practice-${stageId.value}")
        val oneTurnPractice =
            object : StagePractice(KotlinRandomSource(Random(1))) {
                override fun practiceLesson(stageId: StageId): Lesson {
                    val scrambled = CubeState.SOLVED.apply(FaceTurn(Face.F, Turn.COUNTERCLOCKWISE))
                    return super.practiceLesson(stageId).copy(entryState = FaceletString.encode(scrambled.toFacelets()))
                }
            }
        runBlocking { host.restore(bundle) }
        show(host, oneTurnPractice)
        waitForTag("learn:stage:${stageId.value}")
        rule.onNodeWithTag("learn:stage:${stageId.value}").performScrollTo().performClick()
        rule.onNodeWithTag("stageDetail:practice").performScrollTo().performClick()
        rule.waitUntil(5_000) { host.state.value.kind == SessionKind.PRACTICE }
        waitForTag("lesson:goal")

        commit(host, listOf(FaceTurn(Face.F, Turn.CLOCKWISE)))
        waitForTag("milestone:nextStage")
        rule.onNodeWithTag("milestone:nextStage").performClick()

        rule.waitUntil(5_000) { host.state.value.kind == null }
        rule.waitForIdle()
        assertNull(host.state.value.lesson)
        rule.onNodeWithTag("stageDetail:title").assertTextContains("First-layer corners")
    }

    /** A host over [events] and one earlier completed attempt at [objectiveId], so the next one masters it. */
    private fun host(
        events: List<ProgressEvent>,
        objectiveId: String,
    ): SessionHost {
        val prior =
            AttemptRecord(
                "prior",
                "prior",
                0L,
                AttemptEvent.ENDED,
                objectiveId,
                AttemptOutcome.COMPLETED,
                0,
                0,
                AssistanceLevel.REDUCED,
                Instant.fromEpochMilliseconds(0),
            )
        val attempts =
            object : AttemptRepository {
                override suspend fun all(): AttemptLoad = AttemptLoad.Found(listOf(prior))
            }
        val progress =
            object : ProgressRepository {
                override suspend fun all(): ProgressLoad = ProgressLoad.Found(events, events.map { ProgressRecord("prior", 0L, it) })

                override suspend fun append(records: List<ProgressRecord>): ProgressSave = ProgressSave.Saved
            }
        return SessionHost(
            clock = TickingClock(),
            confined = Dispatchers.Main.immediate,
            preferences = preferences,
            attempts = attempts,
            progress = progress,
        )
    }

    private fun show(
        host: SessionHost,
        stagePractice: StagePractice = StagePractice(KotlinRandomSource(Random(1))),
    ) {
        val catalog = LessonCatalog.of(ContentLoadResult.Loaded(bundle))
        rule.setContent {
            CubentiaTheme {
                AppShell(
                    host,
                    catalog,
                    FreeCubeViewModel(),
                    false,
                    testFlags(),
                    preferenceStore = preferences,
                    stagePractice = stagePractice,
                )
            }
        }
    }

    private fun moves(notation: String): List<Move> = (Notation.parse(notation) as NotationResult.Parsed).moves

    private fun commit(
        host: SessionHost,
        moves: List<Move>,
    ) {
        runBlocking { moves.forEach { move -> host.dispatch { SessionEvent.MoveCommitted(move, it) } } }
        rule.waitForIdle()
    }

    private fun waitForTag(tag: String) {
        rule.waitUntil(5_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }
}
