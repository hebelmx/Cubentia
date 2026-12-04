package dev.cubentia.app.ui.lesson

import android.app.Application
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.TickingClock
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.application.port.ProgressLoad
import dev.cubentia.application.port.ProgressRecord
import dev.cubentia.application.port.ProgressRepository
import dev.cubentia.application.port.ProgressSave
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.usecase.CompleteLesson
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.cube.NotationResult
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.TeachingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** The first-solve milestone on the Lesson screen across recreation. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp")
class LessonMilestoneScreenRestorationTest {
    @get:Rule val rule = createComposeRule()

    private val restoration = StateRestorationTester(rule)

    /** Records the completion, so a recreated screen would read it as already reached if its baseline were not restored. */
    private val progressLog =
        object : ProgressRepository {
            private val records = CopyOnWriteArrayList<ProgressRecord>()

            override suspend fun all(): ProgressLoad = ProgressLoad.Found(records.map { it.event })

            override suspend fun append(records: List<ProgressRecord>): ProgressSave {
                this.records.addAll(records)
                return ProgressSave.Saved
            }
        }
    private val host =
        SessionHost(
            TickingClock(),
            Dispatchers.Default.limitedParallelism(1),
            progress = progressLog,
            completeLesson = CompleteLesson(progressLog),
        )
    private var closed = 0
    private var practiceNewScrambleClicked = 0

    @Test
    fun `the first solve milestone survives recreation until Continue dismisses it`() {
        val shipped = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
        val ready = CatalogState.Ready(shipped)
        val entry = ready.lessons.single { it.lesson.id.value == "lesson-06-03" }
        runBlocking { host.restore(shipped) }
        restoration.setContent {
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
                ?.id == entry.lesson.id
        }
        rule.waitForIdle()
        node("milestone:overlay").assertDoesNotExist()

        entry.lesson.steps.forEachIndexed { index, step ->
            if (index > 0) runBlocking { host.dispatch(SessionEvent::StepAdvanced) }
            (Notation.parse(step.moves) as NotationResult.Parsed).moves.forEach { move ->
                runBlocking { host.dispatch { SessionEvent.MoveCommitted(move, it) } }
            }
        }
        rule.waitForIdle()
        node("milestone:overlay").assertExists()
        assertTrue(host.progressEvents.value.any { it is ProgressEvent.LessonCompleted && it.lessonId == entry.lesson.id })

        recreate()

        node("milestone:overlay").assertExists()

        node("milestone:continue").performClick()
        rule.waitForIdle()
        assertEquals(1, closed)
        assertEquals(0, practiceNewScrambleClicked)
        node("milestone:overlay").assertDoesNotExist()

        recreate()

        node("milestone:overlay").assertDoesNotExist()
        assertEquals(1, closed)
        assertEquals(0, practiceNewScrambleClicked)
    }

    private fun recreate() {
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
    }

    private fun node(tag: String) = rule.onNodeWithTag(tag)
}
