package dev.cubentia.app.ui.lesson

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.LessonId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The saved milestone state of a Lesson across recreation and across a change of its inputs. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LessonMilestoneRestorationTest {
    @get:Rule val rule = createComposeRule()

    private val restoration = StateRestorationTester(rule)
    private val bundle = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle
    private var lesson by mutableStateOf(
        bundle.stages
            .first()
            .lessons
            .first(),
    )
    private lateinit var milestone: LessonMilestoneState

    @Before
    fun compose() {
        restoration.setContent { milestone = rememberLessonMilestoneState(lesson) }
    }

    private fun change(block: () -> Unit) {
        rule.runOnIdle(block)
        rule.waitForIdle()
    }

    private fun recreate() {
        val before = milestone
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertNotSame(before, milestone)
    }

    private fun reachEveryValue() {
        change {
            milestone.initialCompleted = true
            milestone.initialMastered = false
            milestone.initialTwoLookMastered = true
            milestone.dismissed = true
        }
    }

    private fun assertValues(
        completed: Boolean?,
        mastered: Boolean?,
        twoLookMastered: Boolean?,
        dismissed: Boolean,
    ) {
        rule.runOnIdle {
            assertEquals(completed, milestone.initialCompleted)
            assertEquals(mastered, milestone.initialMastered)
            assertEquals(twoLookMastered, milestone.initialTwoLookMastered)
            assertEquals(dismissed, milestone.dismissed)
        }
    }

    @Test
    fun `every saved milestone value survives recreation`() {
        // Across the two patterns every pair of values differs once, so none can be restored into another's place.
        change {
            milestone.initialCompleted = true
            milestone.initialMastered = false
            milestone.initialTwoLookMastered = false
            milestone.dismissed = true
        }

        recreate()

        assertValues(completed = true, mastered = false, twoLookMastered = false, dismissed = true)
        change {
            milestone.initialCompleted = false
            milestone.initialMastered = true
        }

        recreate()

        assertValues(completed = false, mastered = true, twoLookMastered = false, dismissed = true)
    }

    @Test
    fun `the holder is the same while its saved states are`() {
        val before = milestone

        reachEveryValue()
        change { lesson = lesson.copy(demonstration = "") }

        rule.runOnIdle { assertSame(before, milestone) }
    }

    @Test
    fun `another Lesson id resets every saved milestone value`() {
        reachEveryValue()

        change { lesson = lesson.copy(id = LessonId("other-lesson")) }

        assertValues(completed = null, mastered = null, twoLookMastered = null, dismissed = false)
    }

    @Test
    fun `another entry state resets only the 2-look baseline and the dismissal`() {
        reachEveryValue()

        change { lesson = lesson.copy(entryState = "${lesson.entryState} R") }

        assertValues(completed = true, mastered = false, twoLookMastered = null, dismissed = false)
        // The kept values are still the saved ones.
        recreate()
        assertValues(completed = true, mastered = false, twoLookMastered = null, dismissed = false)
    }
}
