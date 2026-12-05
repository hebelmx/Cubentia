package dev.cubentia.app.ui.a11y

import android.app.Application
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.content.LessonCatalog
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.TickingClock
import dev.cubentia.app.session.testFlags
import dev.cubentia.app.ui.freecube.FreeCubeViewModel
import dev.cubentia.app.ui.library.LibraryScreen
import dev.cubentia.app.ui.shell.AppShell
import dev.cubentia.app.ui.shell.LearnScreen
import dev.cubentia.app.ui.shell.StageDetailScreen
import dev.cubentia.app.ui.shell.WindowWidthClass
import dev.cubentia.app.ui.shell.YouScreen
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.content.LibraryFilter
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.StageStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Galaxy S24 FE in portrait: 1080 px at 450 dpi, 384 dp (GH #494). */
private const val NARROW_PORTRAIT = "w384dp-h832dp-port-450dpi"

/** Well below the reference device: a small phone or a narrow split screen (GH #558). */
private const val VERY_NARROW_PORTRAIT = "w320dp-h720dp-port-450dpi"
private const val LANDSCAPE = "w832dp-h384dp-land-450dpi"

/** No word of the Stage detail headers, the Library title, the Learn top bar or the tab row breaks inside itself. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = NARROW_PORTRAIT)
class NarrowPortraitWordBreakTest {
    @get:Rule val rule = createComposeRule()

    private val loaded = ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded
    private val ready = CatalogState.Ready(loaded.bundle)
    private val allStages = loaded.bundle.stages + loaded.bundle.twoLookStages
    private var surface by mutableStateOf<@Composable () -> Unit>({})

    private fun start(largeType: Boolean) {
        val content: @Composable () -> Unit = { CubentiaTheme { surface() } }
        rule.setContent { if (largeType) fontScale200(content) else content() }
    }

    private fun show(content: @Composable () -> Unit) {
        surface = content
        rule.waitForIdle()
    }

    private fun showStage(
        index: Int,
        status: StageStatus,
    ) = show {
        key(index, status) {
            StageDetailScreen(
                stage = allStages[index],
                stageNumber = index + 1,
                status = status,
                stages = allStages,
                strings = ready.strings,
                onBack = {},
                onOpen = {},
            )
        }
    }

    private fun showLibrary(
        recognize: Boolean,
        beta: Boolean = false,
        onRecognize: () -> Unit = {},
    ) = show {
        key(recognize, beta) {
            LibraryScreen(
                ready,
                WindowWidthClass.COMPACT,
                LibraryFilter(),
                {},
                rememberLazyGridState(),
                {},
                onRecognize = onRecognize.takeIf { recognize },
                recognizeBeta = beta,
            )
        }
    }

    private fun showTwoLookLocked() = show { LearnScreen(ready, {}, showTwoLookLocked = true) }

    /** Every text inside [tag] (itself included) keeps its words whole, and nothing on screen is cut off. */
    private fun assertWholeWords(
        tag: String,
        screen: String,
    ) {
        rule.assertNoMidWordBreaks(hasTestTag(tag).or(hasAnyAncestor(hasTestTag(tag))))
        rule.assertNoTextOverflow(screen)
    }

    private fun bounds(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun assertBeside(
        title: String,
        trailing: String,
    ) {
        val t = bounds(title)
        val b = bounds(trailing)
        assertTrue("$trailing sits beside $title: $t $b", b.left >= t.right && b.top < t.bottom && b.bottom > t.top)
        assertEquals("$trailing is centred on $title: $t $b", t.center.y, b.center.y, 1f)
    }

    @Test fun `every Stage header keeps its words whole at 200 percent in every status`() {
        start(largeType = true)
        allStages.indices.forEach { index ->
            StageStatus.entries.forEach { status ->
                showStage(index, status)
                val screen = "${allStages[index].id} $status"
                assertWholeWords("stageDetail:title", screen)
                assertWholeWords("stageDetail:status", screen)
                rule.onNodeWithTag("stageDetail:status").assertIsDisplayed()
            }
        }
    }

    @Test fun `the Stage badge moves below a title that needs the room`() {
        start(largeType = true)
        showStage(0, StageStatus.IN_PROGRESS)
        val title = bounds("stageDetail:title")
        val badge = bounds("stageDetail:status")
        assertTrue("badge below title: $title $badge", badge.top >= title.bottom)
        assertEquals(title.left, badge.left, 1f)
    }

    @Test fun `the Learn and You Stage rows keep their words whole at 200 percent`() {
        start(largeType = true)
        show { LearnScreen(ready, {}) }
        loaded.bundle.stages.forEach { assertWholeWords("learn:stage:title:${it.id.value}", "Learn row ${it.id.value}") }
        show { YouScreen(onSettings = {}, catalog = ready) }
        loaded.bundle.stages.forEach { assertWholeWords("you:stage:title:${it.id.value}", "You row ${it.id.value}") }
        // The longest badges leave the titles the least room.
        val skipped = loaded.bundle.stages.map { ProgressEvent.StageSkippedByCheck(it.id) }
        show { LearnScreen(ready, {}, progressEvents = skipped) }
        loaded.bundle.stages.forEach { assertWholeWords("learn:stage:title:${it.id.value}", "skipped Learn row ${it.id.value}") }
        show { YouScreen(onSettings = {}, catalog = ready, progressEvents = skipped) }
        loaded.bundle.stages.forEach { assertWholeWords("you:stage:title:${it.id.value}", "skipped You row ${it.id.value}") }
    }

    @Test fun `the locked 2-look header keeps its words whole at 200 percent`() {
        start(largeType = true)
        showTwoLookLocked()
        assertWholeWords("learn:twoLookLocked", "2-look locked")
        rule.onNodeWithTag("learn:twoLookLocked:status").assertIsDisplayed()
    }

    @Test fun `the Library title stays on one line and Recognize case stays tappable at 200 percent`() {
        start(largeType = true)
        var taps = 0
        listOf(false, true).forEach { beta ->
            showLibrary(recognize = true, beta = beta) { taps++ }
            assertLibraryTitleOnOneLine()
            assertWholeWords("library:recognize", "Library beta=$beta")
            val title = rule.onNodeWithText("Library").fetchSemanticsNode().boundsInRoot
            val button = bounds("library:recognize")
            assertTrue("button below title: $title $button", button.top >= title.bottom)
            rule.onNodeWithTag("library:recognize").assertIsDisplayed().performClick()
        }
        assertEquals(2, taps)
    }

    @Test fun `the Library title takes the full width without a button`() {
        start(largeType = true)
        showLibrary(recognize = false)
        assertLibraryTitleOnOneLine()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val title = rule.onNodeWithText("Library").fetchSemanticsNode().boundsInRoot
        assertEquals(root.width - 2 * title.left, title.width, 1f)
    }

    private fun assertLibraryTitleOnOneLine() {
        val layouts = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText("Library")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(layouts)
        assertEquals(1, layouts.single().lineCount)
        rule.assertNoMidWordBreaks(hasText("Library"))
    }

    @Test fun `the Learn top bar and the tab row keep their words whole at 200 percent`() {
        val catalog = LessonCatalog.of(loaded)
        val host = SessionHost(TickingClock())
        runBlocking { host.restore(loaded.bundle) }
        val cube = FreeCubeViewModel()
        start(largeType = true)
        show { AppShell(host, catalog, cube, false, testFlags(false)) }
        assertWholeWords("learn:topBar", "Learn top bar")
        assertWholeWords("nav:bar", "tab row")
        listOf("learn", "solve", "library", "you").forEach { tab ->
            val layouts = mutableListOf<TextLayoutResult>()
            rule
                .onNode(
                    hasAnyAncestor(hasTestTag("nav:$tab")).and(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)),
                    useUnmergedTree = true,
                ).fetchSemanticsNode()
                .config[SemanticsActions.GetTextLayoutResult]
                .action
                ?.invoke(layouts)
            assertEquals("$tab label lines", 1, layouts.single().lineCount)
        }
    }

    @Test
    @Config(qualifiers = VERY_NARROW_PORTRAIT)
    fun `at 320 dp every Stage header keeps its words whole at 200 percent`() =
        `every Stage header keeps its words whole at 200 percent in every status`()

    @Test
    @Config(qualifiers = VERY_NARROW_PORTRAIT)
    fun `at 320 dp the Learn and You Stage rows keep their words whole at 200 percent`() =
        `the Learn and You Stage rows keep their words whole at 200 percent`()

    @Test
    @Config(qualifiers = VERY_NARROW_PORTRAIT)
    fun `at 320 dp the locked 2-look header keeps its words whole at 200 percent`() =
        `the locked 2-look header keeps its words whole at 200 percent`()

    @Test
    @Config(qualifiers = VERY_NARROW_PORTRAIT)
    fun `at 320 dp the Library title and Recognize case keep their words whole at 200 percent`() =
        `the Library title stays on one line and Recognize case stays tappable at 200 percent`()

    @Test
    @Config(qualifiers = VERY_NARROW_PORTRAIT)
    fun `at 320 dp the Learn top bar keeps its words whole at 200 percent`() {
        start(largeType = true)
        // The tab row is not asserted here: "Library" does not fit a quarter of 320 dp at 200 percent.
        show { LearnScreen(ready, {}, onFindMyPlace = {}) }
        assertWholeWords("learn:topBar", "Learn top bar")
        rule.onNodeWithTag("learn:findMyPlace").assertIsDisplayed()
    }

    @Test fun `at font 1 the trailing items stay beside their titles`() {
        start(largeType = false)
        showStage(0, StageStatus.IN_PROGRESS)
        assertBeside("stageDetail:title", "stageDetail:status")
        assertNumberBesideName()
        showLibrary(recognize = true, beta = true)
        assertRecognizeBesideTitle()
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `in landscape at 200 percent the trailing items stay beside their titles`() {
        start(largeType = true)
        showStage(0, StageStatus.IN_PROGRESS)
        assertWholeWords("stageDetail:title", "landscape Stage")
        assertBeside("stageDetail:title", "stageDetail:status")
        showLibrary(recognize = true)
        assertLibraryTitleOnOneLine()
        assertRecognizeBesideTitle()
    }

    private fun assertNumberBesideName() {
        val number = rule.onNode(hasText("1") and hasAnyAncestor(hasTestTag("stageDetail:title")), useUnmergedTree = true)
        val name =
            rule.onNode(hasText(ready.strings.resolve(allStages[0].title)) and hasAnyAncestor(hasTestTag("stageDetail:title")), true)
        val n = number.fetchSemanticsNode().boundsInRoot
        val t = name.fetchSemanticsNode().boundsInRoot
        assertTrue("number beside the name: $n $t", n.right <= t.left && n.top < t.bottom && n.bottom > t.top)
    }

    private fun assertRecognizeBesideTitle() {
        val title = rule.onNodeWithText("Library").fetchSemanticsNode().boundsInRoot
        val button = bounds("library:recognize")
        assertTrue("button beside title: $title $button", button.left >= title.right && button.top < title.bottom)
        assertEquals("button is centred on title: $title $button", title.center.y, button.center.y, 1f)
    }
}
