package dev.cubentia.app.ui.shell

import android.app.Application
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.cubentia.app.ui.placement.PlacementFlowViewModel
import dev.cubentia.domain.content.CaseSet
import dev.cubentia.domain.content.LibraryFilter
import dev.cubentia.domain.content.StageId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The saved state of the shell's holders across recreation, composed unconditionally as the shell composes them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ShellStateRestorationTest {
    @get:Rule val rule = createComposeRule()

    private val restoration = StateRestorationTester(rule)
    private val placementFlow = PlacementFlowViewModel()
    private lateinit var nav: ShellNavState
    private lateinit var practice: ShellPracticeState
    private lateinit var entryLevel: ShellEntryLevelState
    private lateinit var placement: ShellPlacementState

    @Before
    fun compose() {
        restoration.setContent {
            placement = rememberShellPlacementState(placementFlow)
            nav = rememberShellNavState(showWelcome = true)
            practice = rememberShellPracticeState()
            entryLevel = rememberShellEntryLevelState(placementFlow)
        }
    }

    private fun change(block: () -> Unit) {
        rule.runOnIdle(block)
        rule.waitForIdle()
    }

    private fun recreate() {
        val before = nav
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertNotSame(before, nav)
    }

    @Test
    fun `every saved navigation value survives recreation`() {
        change {
            nav.tab = Tab.YOU
            nav.settings = true
            nav.welcome = true
            nav.welcomeAbandoned = true
            nav.stageAbandoned = "abandoned"
            nav.selectedStage = "selected"
            nav.openAlgorithm = "algorithm"
            nav.autoPlayAlgorithm = true
            nav.openLesson = "lesson"
            nav.libraryFilter = LibraryFilter(set = CaseSet.OLL)
            nav.twoLookLocked = true
            nav.learnScroll.dispatchRawDelta(37f)
            nav.libraryFamilyChips.dispatchRawDelta(23f)
            nav.libraryGrid.requestScrollToItem(5)
        }

        recreate()

        rule.runOnIdle {
            assertEquals(Tab.YOU, nav.tab)
            assertTrue(nav.settings)
            assertEquals(true, nav.welcome)
            assertTrue(nav.welcomeAbandoned)
            assertEquals("abandoned", nav.stageAbandoned)
            assertEquals("selected", nav.selectedStage)
            assertEquals("algorithm", nav.openAlgorithm)
            assertTrue(nav.autoPlayAlgorithm)
            assertEquals("lesson", nav.openLesson)
            assertEquals(LibraryFilter(set = CaseSet.OLL), nav.libraryFilter)
            assertTrue(nav.twoLookLocked)
            assertEquals(37, nav.learnScroll.value)
            assertEquals(23, nav.libraryFamilyChips.value)
            assertEquals(5, nav.libraryGrid.firstVisibleItemIndex)
        }
    }

    @Test
    fun `a decided Welcome is not asked again after recreation`() {
        rule.runOnIdle { assertNull(nav.welcome) }
        change { nav.welcome = false }

        recreate()

        rule.runOnIdle { assertEquals(false, nav.welcome) }
    }

    @Test
    fun `every saved practice and skip-check value survives recreation`() {
        change {
            practice.practiceAlgorithm = "algorithm"
            practice.practiceRun = 3
            practice.openPractice = "stage"
            practice.practiceEpoch = 4
            practice.twoLookScramble = "two-look"
            practice.openSkipCheck = "check"
            practice.skipCheckEpoch = 5
        }
        // Set once the new ids and epochs have dealt their empty scramble states.
        change {
            practice.practiceScramble = "practice-scramble"
            practice.skipCheckScramble = "check-scramble"
        }

        recreate()

        rule.runOnIdle {
            assertEquals("algorithm", practice.practiceAlgorithm)
            assertEquals(3, practice.practiceRun)
            assertEquals("stage", practice.openPractice)
            assertEquals(4, practice.practiceEpoch)
            assertEquals("two-look", practice.twoLookScramble)
            assertEquals("check", practice.openSkipCheck)
            assertEquals(5, practice.skipCheckEpoch)
            assertEquals("practice-scramble", practice.practiceScramble)
            assertEquals("check-scramble", practice.skipCheckScramble)
        }
    }

    @Test
    fun `the entry-level and Placement values survive recreation`() {
        change {
            entryLevel.openFromLearn()
            entryLevel.findMyPlace = true
            entryLevel.failed = true
            placement.fromLearn = true
            placement.leftIdle = true
        }

        recreate()

        rule.runOnIdle {
            assertTrue(entryLevel.fromLearn)
            assertTrue(entryLevel.findMyPlace)
            assertTrue(entryLevel.failed)
            assertTrue(placement.fromLearn)
            assertTrue(placement.leftIdle)
        }
    }

    @Test
    fun `the unsaved flags reset on recreation`() {
        change {
            practice.practiceStarting = true
            nav.scrollToTwoLook = true
        }

        recreate()

        rule.runOnIdle {
            assertFalse(practice.practiceStarting)
            assertFalse(nav.scrollToTwoLook)
        }
    }

    @Test
    fun `a generated practice scramble resets with a new epoch or id and the next one is saved`() {
        change { practice.openStagePractice(StageId("first")) }
        change { practice.practiceScramble = "one" }

        change { practice.practiceEpoch++ }
        rule.runOnIdle { assertNull(practice.practiceScramble) }

        change { practice.practiceScramble = "two" }
        change { practice.openPractice = "second" }
        rule.runOnIdle { assertNull(practice.practiceScramble) }

        change { practice.practiceScramble = "three" }
        recreate()
        rule.runOnIdle { assertEquals("three", practice.practiceScramble) }
    }

    @Test
    fun `a generated skip-check scramble resets with a new epoch or id and the next one is saved`() {
        change { practice.openCheck("first") }
        change { practice.skipCheckScramble = "one" }

        change { practice.skipCheckEpoch++ }
        rule.runOnIdle { assertNull(practice.skipCheckScramble) }

        change { practice.skipCheckScramble = "two" }
        change { practice.openSkipCheck = "second" }
        rule.runOnIdle { assertNull(practice.skipCheckScramble) }

        change { practice.skipCheckScramble = "three" }
        recreate()
        rule.runOnIdle { assertEquals("three", practice.skipCheckScramble) }
    }
}
