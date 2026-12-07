package dev.cubentia.app.ui.solve

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.PreferenceProvider
import dev.cubentia.app.preferences.PreferenceStore
import dev.cubentia.app.solver.SolverLoad
import dev.cubentia.app.solver.SolverSource
import dev.cubentia.app.ui.a11y.assertNoMidWordBreaks
import dev.cubentia.app.ui.freecube.FreeCubeScreen
import dev.cubentia.app.ui.freecube.FreeCubeViewModel
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Notation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** GH-519: the Solve tab's free cube in a short landscape window, and the stacked layout everywhere else. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = LANDSCAPE_PHONE)
class SolveLandscapeLayoutTest {
    @get:Rule val rule = createComposeRule()

    private val strings = (ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.let { ContentStrings(it.strings) }
    private val freeCube = FreeCubeViewModel()
    private val flow =
        SolveFlowViewModel(
            object : SolverSource {
                override val isReady = true

                override suspend fun load(onGenerating: () -> Unit): SolverLoad = throw AssertionError("The layout never loads the solver")
            },
        )
    private var scans = 0
    private var quickScans = 0
    private var window by mutableStateOf<DpSize?>(null)
    private lateinit var host: android.view.View

    /** A window size applied only when the content is next created, as a rotation that recreates the activity does. */
    private var recreatedWindow: DpSize? = null

    private fun show(
        pausesLesson: Boolean = false,
        withQuickScan: Boolean = true,
        setContent: (@Composable () -> Unit) -> Unit = { rule.setContent(it) },
    ) {
        setContent {
            host = androidx.compose.ui.platform.LocalView.current
            CubentiaTheme {
                PreferenceProvider(PreferenceStore()) {
                    Box((recreatedWindow ?: window)?.let { Modifier.size(it) } ?: Modifier.fillMaxSize()) {
                        SolveScreen(
                            flow,
                            strings,
                            freeCube,
                            showDebugToggles = false,
                            pausesLesson = pausesLesson,
                            onSolved = { _, _ -> },
                            onLearn = {},
                            modifier = Modifier.fillMaxSize(),
                            onScan = { scans++ },
                            scanBeta = false,
                            onQuickScan = if (withQuickScan) ({ quickScans++ }) else null,
                            quickScanBeta = withQuickScan,
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun node(tag: String) = rule.onNodeWithTag(tag)

    private fun bounds(tag: String): DpRect = node(tag).getUnclippedBoundsInRoot()

    private val DpRect.tall: Dp get() = bottom - top

    private fun assertSideBySide(minCanvas: Dp) {
        val stage = bounds("freeCube:stage")
        val pane = bounds("freeCube:pane")
        assertTrue("stage $stage left of pane $pane", stage.right <= pane.left)
        val canvas = bounds("cube3d")
        assertTrue("canvas ${canvas.tall} < $minCanvas", canvas.tall >= minCanvas)
    }

    private fun assertStacked() {
        node("freeCube:pane").assertDoesNotExist()
        val stage = bounds("freeCube:stage")
        assertTrue("header above the stage", bounds("solve:enterColors").bottom <= stage.top)
        assertTrue("stage above the keys", stage.bottom <= bounds("moveKey:U").top)
    }

    private fun assertReachable(tag: String) {
        scrollPaneTo(tag)
        node(tag).performScrollTo().assertIsDisplayed()
        val target = bounds(tag)
        val pane = bounds("freeCube:pane")
        assertTrue("$tag $target inside the pane $pane", target.left >= pane.left && target.right <= pane.right)
        assertTrue("$tag $target inside the pane $pane", target.top >= pane.top && target.bottom <= pane.bottom)
    }

    /** Scrolls the controls pane to [tag]: [performScrollTo] moves only a Move key's own sideways row. */
    private fun scrollPaneTo(tag: String) {
        val by = bounds(tag).top - bounds("freeCube:pane").top
        node("freeCube:pane").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, with(rule.density) { by.toPx() }) }
        rule.waitForIdle()
    }

    /** Scrolls the narrow short window's whole page down to the Move keys. */
    private fun scrollPageToKeys() {
        node("freeCube:page").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        rule.waitForIdle()
    }

    private fun assertTouchTarget(tag: String) {
        val target = bounds(tag)
        assertTrue("$tag $target is under 48dp", target.tall >= 48.dp && target.right - target.left >= 48.dp)
    }

    private fun assertEverythingReachableAndUsable() {
        listOf("solve:scan", "solve:quickScan", "solve:enterColors", "moveKey:U", "moveKey:x", "freeCube:haptics").forEach {
            assertReachable(it)
            assertTouchTarget(it)
        }
        assertReachable("solve:quickScan:betaNote")
        node("solve:scan").performScrollTo().performClick()
        node("solve:quickScan").performScrollTo().performClick()
        assertEquals(1 to 1, scans to quickScans)
        // The last key of a row is reached by scrolling the row sideways.
        scrollPaneTo("moveKey:B2")
        node("moveKey:B2").performScrollTo().assertIsDisplayed()
        scrollPaneTo("moveKey:U")
        node("moveKey:U").performScrollTo().performClick()
        assertNotEquals(CubeState.SOLVED, freeCube.history.state)
        node("freeCube:haptics").performScrollTo().performClick()
        node("freeCube:haptics").assertIsOff()
        node("solve:enterColors").performScrollTo().performClick()
        node("editor:accept").assertExists()
    }

    @Test fun `a landscape phone shows the stage beside the controls`() {
        show()
        assertSideBySide(minCanvas = 160.dp)
        assertEverythingReachableAndUsable()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE, fontScale = 2.0f)
    fun `a landscape phone at 200 percent font keeps the canvas and reaches every control`() {
        show()
        assertSideBySide(minCanvas = 150.dp)
        assertEverythingReachableAndUsable()
    }

    /** The content area the Galaxy S24 FE emulator leaves beside the rail and inside the system bars. */
    @Test
    @Config(qualifiers = "w704dp-h328dp-land", fontScale = 2.0f)
    fun `the S24 FE content area keeps the canvas at 200 percent font`() {
        show()
        assertSideBySide(minCanvas = 150.dp)
        assertEverythingReachableAndUsable()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE, fontScale = 2.0f)
    // Real text metrics: the default Robolectric ones are so narrow that both buttons fit one row.
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `without Quick Scan the two header buttons wrap in the side pane`() {
        show(withQuickScan = false)
        node("solve:quickScan").assertDoesNotExist()
        listOf("solve:scan", "solve:enterColors").forEach {
            assertReachable(it)
            assertTouchTarget(it)
        }
        node("solve:scan").performScrollTo()
        val scan = bounds("solve:scan")
        val enter = bounds("solve:enterColors")
        assertTrue("Enter colors $enter wraps below Scan $scan", enter.top >= scan.bottom + 4.dp && enter.left == scan.left)
    }

    @Test
    @Config(qualifiers = "w1333dp-h800dp-land")
    fun `a landscape Lenovo TB128XU sized window stays stacked`() {
        show()
        assertStacked()
    }

    @Test
    @Config(qualifiers = "w800dp-h1333dp")
    fun `a portrait Lenovo TB128XU sized window stays stacked`() {
        show()
        assertStacked()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `a portrait phone stays stacked`() {
        show()
        assertStacked()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun `a landscape tablet stays stacked`() {
        show()
        assertStacked()
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun `a portrait tablet stays stacked`() {
        show()
        assertStacked()
    }

    /** A portrait split screen is wider than tall but too narrow for two panes. */
    @Test
    @Config(qualifiers = "w411dp-h400dp-land")
    fun `a narrow short window stays stacked`() {
        show()
        assertStacked()
        // The stage takes the window's height; the Move keys are one scroll away.
        assertTrue("canvas ${bounds("cube3d").tall}", bounds("cube3d").tall >= 150.dp)
        scrollPageToKeys()
        node("moveKey:U").assertIsDisplayed()
        assertTouchTarget("moveKey:U")
    }

    /** GH #558: the two-pane thresholds, 440 dp of width and under 480 dp of height. */
    @Test
    @Config(qualifiers = "w439dp-h360dp-land", fontScale = 2.0f)
    fun `one dp under the two-pane width stays stacked with a readable cube`() {
        show()
        assertStacked()
        assertTrue("canvas ${bounds("cube3d").tall}", bounds("cube3d").tall >= 150.dp)
        scrollPageToKeys()
        node("moveKey:U").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w440dp-h360dp-land", fontScale = 2.0f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the narrowest two-pane window keeps the cube, the toolbar and whole words`() {
        show()
        assertSideBySide(minCanvas = 150.dp)
        listOf("toolbar:undo", "toolbar:redo", "toolbar:reset", "stage:viewMenu").forEach {
            val button = bounds(it)
            assertTrue("$it $button narrower than 48dp", button.right - button.left >= 48.dp)
            assertTrue("$it $button outside the stage", button.right <= bounds("freeCube:stage").right)
        }
        rule.assertNoMidWordBreaks(hasAnyAncestor(hasTestTag("freeCube:pane")))
        assertEverythingReachableAndUsable()
    }

    @Test
    @Config(qualifiers = "w519dp-h360dp-land")
    fun `a window under the former 520 dp threshold shows the stage beside the controls`() {
        show()
        assertSideBySide(minCanvas = 160.dp)
    }

    @Test
    @Config(qualifiers = "w520dp-h360dp-land")
    fun `a window 520 dp wide shows the stage beside the controls`() {
        show()
        assertSideBySide(minCanvas = 160.dp)
    }

    @Test
    @Config(qualifiers = "w700dp-h479dp-land")
    fun `one dp under the compact height lays the panes side by side`() {
        show()
        assertSideBySide(minCanvas = 160.dp)
    }

    @Test
    @Config(qualifiers = "w700dp-h480dp-land")
    fun `at the compact height the window stays stacked`() {
        show()
        assertStacked()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE, fontScale = 2.0f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `wrapped header buttons keep a gap at 200 percent font`() {
        show()
        node("solve:scan").performScrollTo()
        val buttons = listOf("solve:scan", "solve:quickScan", "solve:enterColors").map(::bounds)
        val rows = buttons.map { it.top }.distinct()
        assertTrue("the buttons wrap: $buttons", rows.size > 1)
        buttons.forEachIndexed { i, a ->
            buttons.drop(i + 1).forEach { b ->
                val apart = b.top - a.bottom >= 4.dp || b.left - a.right >= 4.dp || a.left - b.right >= 4.dp
                assertTrue("buttons touch: $a $b", apart)
            }
        }
    }

    /** GH #558: the content area of a 320 dp phone at 200% font, where the header used to leave no cube at all. */
    @Test
    @Config(qualifiers = "w320dp-h590dp", fontScale = 2.0f)
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a narrow portrait window at 200 percent font keeps a cube and reaches the header`() {
        show(pausesLesson = true)
        assertStacked()
        val canvas = bounds("cube3d")
        assertTrue("canvas ${canvas.tall}", canvas.tall >= 60.dp)
        node("solve:pauseNote").performScrollTo().assertIsDisplayed()
        node("solve:scan").performScrollTo().assertIsDisplayed()
    }

    @Test fun `the paused Lesson note is in the controls pane`() {
        show(pausesLesson = true)
        assertReachable("solve:pauseNote")
    }

    @Test fun `the free cube without a header lays out side by side`() {
        rule.setContent {
            CubentiaTheme { PreferenceProvider(PreferenceStore()) { FreeCubeScreen(freeCube, showDebugToggles = false) } }
        }
        assertSideBySide(minCanvas = 160.dp)
        node("solve:enterColors").assertDoesNotExist()
        assertReachable("moveKey:U")
        assertReachable("freeCube:haptics")
    }

    @Test
    @Config(qualifiers = "w891dp-h891dp")
    fun `resizing between the layouts keeps the cube and the opened keys`() {
        window = DpSize(411.dp, 800.dp)
        show()
        node("moveKey:more").performScrollTo().performClick()
        node("moveKey:U").performScrollTo().performClick()
        val turned = freeCube.history.state
        listOf(DpSize(750.dp, 360.dp), DpSize(411.dp, 800.dp), DpSize(750.dp, 360.dp)).forEach {
            window = it
            rule.waitForIdle()
            node("cube3d").assertIsDisplayed()
            node("moveKey:r").assertExists()
        }
        assertSideBySide(minCanvas = 160.dp)
        assertEquals(turned, freeCube.history.state)
        assertEquals(turned.toFacelets(), freeCube.renderer.renderedFacelets())
    }

    @Test
    @Config(qualifiers = "w891dp-h891dp")
    fun `the opened keys are restored into the other layout`() {
        val restoration = StateRestorationTester(rule)
        window = DpSize(411.dp, 800.dp)
        show(setContent = { restoration.setContent(it) })
        node("moveKey:more").performScrollTo().performClick()
        node("moveKey:r").assertExists()
        node("freeCube:pane").assertDoesNotExist()

        recreatedWindow = DpSize(750.dp, 360.dp)
        restoration.emulateSavedInstanceStateRestore()
        node("freeCube:pane").assertExists()
        node("moveKey:r").assertExists()

        recreatedWindow = DpSize(411.dp, 800.dp)
        restoration.emulateSavedInstanceStateRestore()
        node("freeCube:pane").assertDoesNotExist()
        node("moveKey:r").assertExists()
    }

    @Test fun `TalkBack reads the header, then the stage, then the Move keys`() {
        show(pausesLesson = true)
        assertTraversalOrder()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `TalkBack reads a portrait phone in the same order`() {
        show(pausesLesson = true)
        assertTraversalOrder()
    }

    /** Walks the platform traversal chain, which TalkBack follows. */
    private fun assertTraversalOrder() {
        val app =
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<Application>()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.view.accessibility.AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(android.accessibilityservice.AccessibilityServiceInfo()))
        }
        val order =
            listOf("solve:scan", "solve:quickScan", "solve:enterColors", "solve:quickScan:betaNote", "solve:pauseNote") +
                listOf("stage:frame", "cube3d", "toolbar:undo") +
                listOf(
                    "moveKey:${Notation.format(
                        dev.cubentia.app.ui.freecube.MoveKeys.face
                            .first(),
                    )}",
                    "freeCube:haptics",
                )
        val ids = order.map { node(it).fetchSemanticsNode().id }
        val chain =
            rule.runOnIdle {
                val provider = checkNotNull(host.accessibilityNodeProvider)
                val key = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
                val seen = mutableListOf<Int>()
                var id = ids.first()
                while (id != -1 && id !in seen) {
                    seen += id
                    val info = provider.createAccessibilityNodeInfo(id) ?: break
                    provider.addExtraDataToAccessibilityNodeInfo(id, info, key, null)
                    id = info.extras.getInt(key, -1)
                }
                seen
            }
        val positions = ids.map { chain.indexOf(it) }
        assertTrue("$order not in traversal order: $positions in $chain", positions.all { it >= 0 } && positions == positions.sorted())
    }
}

private const val LANDSCAPE_PHONE = "w750dp-h360dp-land"
