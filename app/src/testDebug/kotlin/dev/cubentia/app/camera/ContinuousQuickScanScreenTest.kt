package dev.cubentia.app.camera

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.Context
import android.os.Build
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.cubentia.app.camera.debugview.ContinuousDebugOverlay
import dev.cubentia.app.camera.debugview.DEBUG_LATTICE_COLOR
import dev.cubentia.app.camera.debugview.DEBUG_PEAK_COLOR
import dev.cubentia.app.camera.debugview.DebugLattice
import dev.cubentia.app.camera.debugview.DebugPeak
import dev.cubentia.app.camera.debugview.ModelInputThumbnail
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalHaptics
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.recognition.continuous.Point2D
import dev.cubentia.domain.recognition.freeface.FreeFaceCue
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w360dp-h640dp-port")
class ContinuousQuickScanScreenTest {
    @get:Rule val rule = createComposeRule()
    private val strings = ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)

    @Test fun unavailableCardAnnouncesOnFirstCompositionAndOffersBothHandOversAndClose() {
        val taps = mutableListOf<String>()
        val phase = mutableStateOf<GuidedScanPhase>(GuidedScanPhase.QuickScanUnavailable)
        val focused =
            object : WindowInfo {
                override val isWindowFocused = true
            }
        rule.setContent {
            Focused(focused) {
                GuidedScanScreen(
                    phase.value,
                    strings,
                    GuidedScanActions(
                        onClose = { taps += "close" },
                        onFaceByFace = { taps += "guided" },
                        onEnterColors = { taps += "editor" },
                    ),
                    torch = true,
                )
            }
        }
        val message = "Quick Scan isn't available right now. You can scan face by face or enter your cube's colors by hand."
        val title = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, message)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(PANE_TITLE_DELAY_MS + 100)
        rule.onNodeWithTag("quickScanUnavailable").assertIsDisplayed().assert(title)
        rule.runOnIdle { phase.value = GuidedScanPhase.Continuous }
        rule.onNodeWithTag("quickScan:continuous").assertIsDisplayed()
        rule.runOnIdle { phase.value = GuidedScanPhase.QuickScanUnavailable }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(PANE_TITLE_DELAY_MS + 100)
        rule.onNodeWithTag("quickScanUnavailable").assertIsDisplayed().assert(title)
        rule.onNodeWithText(message).assertIsDisplayed()
        rule.onNodeWithText("Scan face by face").performClick()
        rule.onNodeWithText("Enter colors instead").performClick()
        rule.onNodeWithText("Close").performClick()
        assertEquals(listOf("guided", "editor", "close"), taps)
        val absent = listOf("continuous", "count", "cue", "cueAnnouncement", "tiles", "announcement", "reset", "torch", "reviewAndCorrect")
        for (tag in absent) {
            rule.onNodeWithTag("quickScan:$tag").assertDoesNotExist()
        }
        rule.onNodeWithTag("scanViewfinder").assertDoesNotExist()
        rule.onNodeWithText("Bring the cube into view.").assertDoesNotExist()
    }

    /**
     * GH #499: on a reopen the card is the window's first content; its pane title is set only after the window has focus
     * and a short delay, so TalkBack's window announcement does not swallow it, and it is set once.
     */
    @Test fun unavailableCardSetsItsPaneTitleOnlyAWhileAfterTheWindowHasFocus() {
        val focused = mutableStateOf(false)
        val window =
            object : WindowInfo {
                override val isWindowFocused get() = focused.value
            }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalWindowInfo provides window) {
                CubentiaTheme { GuidedScanScreen(GuidedScanPhase.QuickScanUnavailable, strings, GuidedScanActions()) }
            }
        }
        val untitled = SemanticsMatcher.keyNotDefined(SemanticsProperties.PaneTitle)
        val titled = SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle)
        rule.mainClock.advanceTimeBy(PANE_TITLE_DELAY_MS * 3)
        rule.onNodeWithTag("quickScanUnavailable").assert(untitled)
        rule.runOnIdle { focused.value = true }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(PANE_TITLE_DELAY_MS - 100)
        rule.onNodeWithTag("quickScanUnavailable").assert(untitled)
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithTag("quickScanUnavailable").assert(titled)
        // A later loss and return of focus (the notification shade) keeps the same title: nothing is announced again.
        rule.runOnIdle { focused.value = false }
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithTag("quickScanUnavailable").assert(titled)
    }

    @Composable
    private fun Focused(
        window: WindowInfo,
        content: @Composable () -> Unit,
    ) = CompositionLocalProvider(LocalWindowInfo provides window) { CubentiaTheme(content = content) }

    @Test fun onlyTheCueAndIncreasingCountArePoliteLiveRegions() {
        val state = mutableStateOf(ContinuousQuickScanFlow())
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(
                    GuidedScanPhase.Continuous,
                    strings,
                    GuidedScanActions(),
                    continuous = state.value,
                )
            }
        }
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        rule
            .onNodeWithTag("quickScan:count")
            .assertTextEquals("Sides seen: 0/6")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        // GH #499: the cue line is not read itself; its paced announcer is.
        val unspoken = SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion)
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Bring the cube into view.").assert(unspoken)
        rule.onNodeWithTag("quickScan:cueAnnouncement").assert(polite)
        rule.onNodeWithTag("quickScan:torch").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:faceByFace").assertIsEnabled()
        // One node for the whole scan, empty until the first side: TalkBack is told of a change to a node it knows, and
        // of nothing about a node that has just been added.
        val announcer =
            rule
                .onNodeWithTag("quickScan:announcement")
                .assert(polite)
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .fetchSemanticsNode()
                .id

        fun assertTheSameAnnouncer() = assertEquals(announcer, rule.onNodeWithTag("quickScan:announcement").fetchSemanticsNode().id)

        fun feed(frame: ContinuousFrame) = rule.runOnIdle { state.value = state.value.next(frame, 0) }
        // Every cue the line can show while three sides are seen, the accepted cube's last.
        val outside = listOf(ContinuousOverlayQuad(listOf(Point2D(0.9, 0.2), Point2D(1.3, 0.2), Point2D(1.3, 0.6), Point2D(0.9, 0.6))))
        val frames =
            listOf(testFreeFrame(3), testFreeFrame(3, glareShare = 1.0), testFreeFrame(3, cue = FreeFaceCue.ShowTwoSides)) +
                List(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES) { testFreeFrame(3, overlays = outside) } +
                List(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES) { testFreeFrame(3, cubeSpacingPx = 8.0) } +
                List(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES) { testFreeFrame(3, facesRead = 0) } +
                testFreeFrame(3, accepted = CubeState.SOLVED)
        val shown = mutableSetOf<String>()
        for (frame in frames) {
            feed(frame)
            val cue = strings.resolve(state.value.cueText)
            shown += cue
            rule.onNodeWithTag("quickScan:cue").assertTextEquals(cue).assert(unspoken)
            rule.onNodeWithTag("quickScan:cueAnnouncement").assert(polite)
            rule
                .onNodeWithTag(
                    "quickScan:announcement",
                ).assert(polite)
                .assertContentDescriptionEquals("Sides seen: ${state.value.count}/6")
            assertTheSameAnnouncer()
        }
        assertEquals(
            setOf(
                "Turn the cube to show every side (3 of 6 seen).",
                "Tilt the cube away from the light.",
                "Tilt the cube so two sides show at once.",
                "Move the cube into the frame.",
                "Move the cube closer.",
                "Bring the cube into view.",
                "All 54 stickers verified.",
            ),
            shown,
        )
        feed(testFreeFrame(2))
        rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 2/6")
        // The count fell: nothing is announced, and the old number is no longer readable beside the visible one.
        rule
            .onNodeWithTag("quickScan:announcement")
            .assert(polite)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        assertTheSameAnnouncer()
        feed(testFreeFrame(4))
        rule.onNodeWithTag("quickScan:announcement").assert(polite).assertContentDescriptionEquals("Sides seen: 4/6")
        assertTheSameAnnouncer()
        // The next increase changes the description of that same node.
        feed(testFreeFrame(5))
        rule.onNodeWithTag("quickScan:announcement").assert(polite).assertContentDescriptionEquals("Sides seen: 5/6")
        assertTheSameAnnouncer()
        assertTrue(
            rule
                .onNodeWithTag("quickScan:tiles")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .children
                .isEmpty(),
        )
    }

    /**
     * *Review and Correct* went with the continuous mapper (Story 10.42) and its place went after it: under every state
     * of the scan it is no node of either tree, and *Reset*, *Scan face by face* and *Enter colors instead* are the only
     * actions, in that order, with no room for a fourth among them. [paired]: *Reset* sits beside *Scan face by face* and
     * *Enter colors instead* takes the row below alone at its full width; else the three are stacked, one per row.
     */
    private fun theThreeActionsLeaveNoPlaceForReviewAndCorrect(paired: Boolean) {
        val state = mutableStateOf(ContinuousQuickScanFlow())
        val taps = mutableListOf<String>()
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(
                    GuidedScanPhase.Continuous,
                    strings,
                    GuidedScanActions(
                        onClose = { taps += "close" },
                        onReset = { taps += "reset" },
                        onFaceByFace = { taps += "guided" },
                        onEnterColors = { taps += "editor" },
                    ),
                    continuous = state.value,
                )
            }
        }

        fun actions() =
            listOf("quickScan:reset", "quickScan:faceByFace", "scanEnterColors").associateWith {
                rule
                    .onNodeWithTag(it)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
            }

        // Neither the tree the tests and TalkBack read nor the unmerged one holds the action or its label.
        fun assertNoReviewAndCorrect() {
            rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
            rule.onNodeWithTag("quickScan:reviewAndCorrect", useUnmergedTree = true).assertDoesNotExist()
            rule.onNodeWithText("Review and Correct").assertDoesNotExist()
            rule.onNodeWithText("Review and Correct", useUnmergedTree = true).assertDoesNotExist()
        }
        val first = actions()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val reset = first.getValue("quickScan:reset")
        val faceByFace = first.getValue("quickScan:faceByFace")
        val enterColors = first.getValue("scanEnterColors")
        val touch = with(rule.density) { 48.dp.toPx() }
        val where = "$first in $root"
        assertNoReviewAndCorrect()
        for (action in first.values) {
            assertTrue(where, action.height >= touch - 0.5f && action.width >= touch - 0.5f)
            assertTrue(where, root.contains(action.topLeft) && action.right <= root.right && action.bottom <= root.bottom)
            assertTrue(where, first.values.none { it != action && it.overlaps(action) })
        }
        // *Enter colors instead* is the last row, alone, as wide as the rows above it, with no empty row before it.
        assertTrue(where, enterColors.top >= faceByFace.bottom && enterColors.top >= reset.bottom)
        assertTrue(where, enterColors.top - faceByFace.bottom < touch)
        assertTrue(where, enterColors.left == reset.left && enterColors.right == faceByFace.right)
        if (paired) {
            assertTrue(where, reset.top < faceByFace.bottom && faceByFace.top < reset.bottom && reset.right <= faceByFace.left)
        } else {
            assertTrue(where, faceByFace.top >= reset.bottom && faceByFace.top - reset.bottom < touch)
            assertTrue(where, faceByFace.left == reset.left && faceByFace.right == reset.right)
        }
        val frames =
            listOf(
                testFreeFrame(3),
                testFreeFrame(4),
                testFreeFrame(6),
                testFreeFrame(6, cue = FreeFaceCue.TurnToShowEverySide(6)),
                testFreeFrame(3, facesRead = 0),
                testFreeFrame(6, accepted = CubeState.SOLVED),
            )
        for (frame in frames) {
            rule.runOnIdle { state.value = state.value.next(frame, 0) }
            val under = strings.resolve(state.value.cueText)
            rule.onNodeWithTag("quickScan:cue").assertTextEquals(under)
            assertNoReviewAndCorrect()
            assertEquals("under $under", first, actions())
        }
        // A tap at the middle of each action reaches that action and no other.
        for (action in listOf(reset, faceByFace, enterColors)) {
            rule.onRoot().performTouchInput { click(action.center) }
            rule.waitForIdle()
        }
        assertEquals(listOf("reset", "guided", "editor"), taps)
    }

    @Test fun theThreeActionsAreStackedWithNoPlaceForReviewAndCorrect() = theThreeActionsLeaveNoPlaceForReviewAndCorrect(paired = false)

    /** A landscape phone's side panel has room for the three, one per row. */
    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun theThreeActionsAreStackedWithNoPlaceForReviewAndCorrectOnALandscapePhone() =
        theThreeActionsLeaveNoPlaceForReviewAndCorrect(paired = false)

    /** The shortest landscape phone at 200% font has no room for three rows: *Reset* pairs with *Scan face by face*. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w640dp-h312dp-land", fontScale = 2.0f)
    fun resetPairsWithScanFaceByFaceAndEnterColorsTakesTheLastRowOnTheShortestLandscapePhoneAtDoubleFont() =
        theThreeActionsLeaveNoPlaceForReviewAndCorrect(paired = true)

    /** The fill of the button [tag], sampled inside its left end, clear of its label. */
    private fun fill(tag: String): Color {
        val image = rule.onNodeWithTag(tag).captureToImage()
        val x = with(rule.density) { 16.dp.roundToPx() }
        return image.toPixelMap()[x, image.height / 2]
    }

    /** Story 10.42: with the mapper's twist cue gone, *Reset* is outlined like *Scan face by face* under every cue. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun resetIsNeverTheEmphasisedAction() {
        val state = mutableStateOf(ContinuousQuickScanFlow())
        rule.setContent {
            CubentiaTheme { GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state.value) }
        }
        val outlined = fill("quickScan:faceByFace")
        assertEquals(outlined, fill("quickScan:reset"))
        val frames =
            listOf(testFreeFrame(5), testFreeFrame(6), testFreeFrame(6, glareShare = 1.0), testFreeFrame(6, accepted = CubeState.SOLVED))
        for ((index, frame) in frames.withIndex()) {
            rule.runOnIdle { state.value = state.value.next(frame, index * ContinuousQuickScanFlow.STILL_UNSURE_MS) }
            rule.onNodeWithTag("quickScan:cue").assertTextEquals(strings.resolve(state.value.cueText))
            assertEquals("faceByFace under ${state.value.cueText}", outlined, fill("quickScan:faceByFace"))
            assertEquals("reset under ${state.value.cueText}", outlined, fill("quickScan:reset"))
        }
    }

    /**
     * Stacked at 600 dp in portrait (AD-17, GH #415): the preview spans the window's width on top, never taller than 4:3
     * wide, and the overlay covers exactly the preview, so an outline's view fractions land on the picture they were
     * measured on.
     */
    @Test
    @Config(qualifiers = "w600dp-h960dp-port")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun faceOutlinesStayOnThePreviewInTheStackedLayoutAtSixHundredDpPortrait() {
        val corners = listOf(Point2D(0.2, 0.25), Point2D(0.8, 0.25), Point2D(0.8, 0.75), Point2D(0.2, 0.75))
        val state = ContinuousQuickScanFlow(outlines = listOf(TrackedOutline(corners)))
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state) {
                    Box(Modifier.fillMaxSize().background(Color.Black).testTag("preview"))
                }
            }
        }
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val preview = rule.onNodeWithTag("preview").fetchSemanticsNode().boundsInRoot
        assertEquals(root.left to root.right, preview.left to preview.right)
        assertEquals(root.top, preview.top)
        assertTrue("preview $preview", preview.height <= preview.width && preview.height > 0f)
        assertEquals(preview, rule.onNodeWithTag("scanViewfinder").fetchSemanticsNode().boundsInRoot)
        assertTrue(
            rule
                .onNodeWithTag("quickScan:tiles")
                .fetchSemanticsNode()
                .boundsInRoot.top >= preview.bottom,
        )
        val pixels = rule.onNodeWithTag("scanViewfinder").captureToImage().toPixelMap()

        fun at(
            x: Double,
            y: Double,
        ) = pixels[(x * preview.width).toInt(), (y * preview.height).toInt()].toArgb()
        // The middle of each side of the outline, in fractions of the preview; nothing is drawn inside it.
        for ((x, y) in listOf(0.5 to 0.25, 0.8 to 0.5, 0.5 to 0.75, 0.2 to 0.5)) {
            assertEquals("outline at $x, $y", CubeTokens.stickerHighlight.toArgb(), at(x, y))
        }
        assertEquals(Color.Black.toArgb(), at(0.5, 0.5))
    }

    /** GH #480: with the peak points alone, the dots are drawn on the preview and no counts line or thumbnail shows. */
    @Test
    @Config(qualifiers = "w600dp-h960dp-port")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun thePeakPointsAloneDrawOnThePreviewWithNoCountsLine() {
        val debug =
            ContinuousDebugOverlay(
                peaks = listOf(DebugPeak(0.25, 0.2, 1f), DebugPeak(0.75, 0.3, 0.2f)),
                lattices = emptyList(),
                counts = null,
            )
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(
                    GuidedScanPhase.Continuous,
                    strings,
                    GuidedScanActions(),
                    continuous = ContinuousQuickScanFlow(layer = debug),
                ) {
                    Box(Modifier.fillMaxSize().background(Color.Black).testTag("preview"))
                }
            }
        }
        rule.onNodeWithTag("quickScan:debugCounts").assertDoesNotExist()
        val preview = rule.onNodeWithTag("preview").fetchSemanticsNode().boundsInRoot
        val pixels = rule.onNodeWithTag("scanViewfinder").captureToImage().toPixelMap()
        for (peak in debug.peaks) {
            assertEquals(
                "peak at ${peak.viewX}, ${peak.viewY}",
                DEBUG_PEAK_COLOR.toArgb(),
                pixels[(peak.viewX * preview.width).toInt(), (peak.viewY * preview.height).toInt()].toArgb(),
            )
        }
    }

    /**
     * GH #409, stacked at 600 dp in portrait (GH #415): the debug overlay's peak dots and lattice cells land inside the preview at
     * their view fractions (an inlier cell filled, a cell with no peak a ring), with the counts line in the camera area.
     */
    @Test
    @Config(qualifiers = "w600dp-h960dp-port")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theDebugOverlayDrawsPeaksAndLatticeCellsOnThePreviewAtSixHundredDpPortrait() {
        val cells = List(9) { i -> Point2D(0.3 + (i % 3) * 0.1, 0.55 + (i / 3) * 0.1) }
        val debug =
            ContinuousDebugOverlay(
                peaks = listOf(DebugPeak(0.25, 0.2, 1f), DebugPeak(0.75, 0.3, 0.2f)),
                lattices = listOf(DebugLattice(cells, List(9) { it != 8 })),
                counts = "peaks=2 fitted=1 sampled=1",
            )
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(
                    GuidedScanPhase.Continuous,
                    strings,
                    GuidedScanActions(),
                    continuous = ContinuousQuickScanFlow(layer = debug),
                ) {
                    Box(Modifier.fillMaxSize().background(Color.Black).testTag("preview"))
                }
            }
        }
        val preview = rule.onNodeWithTag("preview").fetchSemanticsNode().boundsInRoot
        assertEquals(preview, rule.onNodeWithTag("scanViewfinder").fetchSemanticsNode().boundsInRoot)
        rule
            .onNode(
                androidx.compose.ui.test
                    .hasTestTag("quickScan:debugCounts") and
                    androidx.compose.ui.test
                        .hasAnyAncestor(
                            androidx.compose.ui.test
                                .hasTestTag("scanViewfinder"),
                        ),
            ).assertIsDisplayed()
            .assertTextEquals("peaks=2 fitted=1 sampled=1")
        val pixels = rule.onNodeWithTag("scanViewfinder").captureToImage().toPixelMap()

        fun at(
            x: Double,
            y: Double,
        ) = pixels[(x * preview.width).toInt(), (y * preview.height).toInt()].toArgb()
        for (peak in debug.peaks) {
            assertEquals(
                "peak at ${peak.viewX}, ${peak.viewY}",
                DEBUG_PEAK_COLOR.toArgb(),
                at(peak.viewX, peak.viewY),
            )
        }
        cells.take(8).forEach { c -> assertEquals("inlier cell at ${c.x}, ${c.y}", DEBUG_LATTICE_COLOR.toArgb(), at(c.x, c.y)) }
        // The cell no peak matched is a ring: hollow at its centre, drawn on its edge.
        val ring = cells[8]
        assertEquals(Color.Black.toArgb(), at(ring.x, ring.y))
        val radius = with(rule.density) { 4.dp.toPx() }
        assertTrue(
            "ring edge drawn",
            Color.Black.toArgb() != pixels[(ring.x * preview.width + radius).toInt(), (ring.y * preview.height).toInt()].toArgb(),
        )
        // Away from every mark the preview is untouched.
        assertEquals(Color.Black.toArgb(), at(0.5, 0.45))
    }

    /** GH #409: with no overlay (toggle off, and always in release) nothing of it is drawn and it has no node. */
    @Test
    @Config(qualifiers = "w600dp-h960dp-port")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun withoutADebugOverlayNoCountsNodeOrMarkIsDrawn() {
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = ContinuousQuickScanFlow()) {
                    Box(Modifier.fillMaxSize().background(Color.Black).testTag("preview"))
                }
            }
        }
        rule.onNodeWithTag("quickScan:debugCounts").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:debugInput").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:debugInputInfo").assertDoesNotExist()
        val pixels = rule.onNodeWithTag("scanViewfinder").captureToImage().toPixelMap()
        val preview = rule.onNodeWithTag("preview").fetchSemanticsNode().boundsInRoot
        for ((x, y) in listOf(0.25 to 0.2, 0.75 to 0.3, 0.4 to 0.65, 0.5 to 0.75)) {
            assertEquals(Color.Black.toArgb(), pixels[(x * preview.width).toInt(), (y * preview.height).toInt()].toArgb())
        }
    }

    /**
     * GH #414, at 600 dp in portrait: the model-input thumbnail is drawn inside the viewfinder, unsmoothed, with
     * its peak dot at the peak's model-input position and its info line.
     */
    @Test
    @Config(qualifiers = "w600dp-h960dp-port")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theModelInputThumbnailIsDrawnInsideTheViewfinderAtSixHundredDpPortrait() {
        val size = 256
        val blue = 0xFF0000FF.toInt()
        val green = 0xFF00FF00.toInt()
        // Left half blue, right half green, the top 32 rows a black letterbox bar.
        val pixels =
            IntArray(size * size) { i ->
                if (i / size < 32) {
                    Color.Black.toArgb()
                } else if (i % size < 128) {
                    blue
                } else {
                    green
                }
            }
        val peak = Point2D(64.0, 192.0)
        val thumbnail = ModelInputThumbnail(size, pixels, listOf(peak), "input=256x192 crop=640x480 spacing=-")
        val debug = ContinuousDebugOverlay(emptyList(), emptyList(), "peaks=1 fitted=0 sampled=0", thumbnail)
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(
                    GuidedScanPhase.Continuous,
                    strings,
                    GuidedScanActions(),
                    continuous = ContinuousQuickScanFlow(layer = debug),
                ) {
                    Box(Modifier.fillMaxSize().background(Color.Black).testTag("preview"))
                }
            }
        }
        val inViewfinder = { tag: String ->
            androidx.compose.ui.test
                .hasTestTag(tag) and
                androidx.compose.ui.test
                    .hasAnyAncestor(
                        androidx.compose.ui.test
                            .hasTestTag("scanViewfinder"),
                    )
        }
        rule.onNode(inViewfinder("quickScan:debugInput")).assertIsDisplayed()
        rule.onNode(inViewfinder("quickScan:debugInputInfo")).assertIsDisplayed().assertTextEquals(thumbnail.info)
        val viewfinder = rule.onNodeWithTag("scanViewfinder").fetchSemanticsNode().boundsInRoot
        val bounds = rule.onNodeWithTag("quickScan:debugInput").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "thumbnail inside the viewfinder",
            viewfinder.contains(bounds.topLeft) &&
                viewfinder.contains(
                    bounds.bottomRight -
                        androidx.compose.ui.geometry
                            .Offset(1f, 1f),
                ),
        )
        val side = with(rule.density) { 96.dp.toPx() }
        assertEquals(side, bounds.width, 1f)
        val image = rule.onNodeWithTag("quickScan:debugInput").captureToImage().toPixelMap()

        fun at(
            mx: Double,
            my: Double,
        ) = image[(mx / size * image.width).toInt(), (my / size * image.height).toInt()].toArgb()
        assertEquals(Color.Black.toArgb(), at(100.0, 10.0))
        assertEquals(blue, at(30.0, 100.0))
        assertEquals(green, at(200.0, 100.0))
        assertEquals(green, at(200.0, 192.0))
        assertEquals("peak dot", DEBUG_PEAK_COLOR.toArgb(), at(peak.x, peak.y))
    }

    /**
     * GH #415: a square window is portrait (height >= width) and stacks, even when safe-area insets (stood in for here
     * by padding around the screen) leave a content area wider than tall.
     */
    @Test
    @Config(qualifiers = "w600dp-h600dp")
    fun aSquareWindowStacksEvenWhenInsetsLeaveAWiderContentArea() {
        rule.setContent {
            CubentiaTheme {
                Box(Modifier.padding(top = 24.dp, bottom = 48.dp)) {
                    GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = ContinuousQuickScanFlow()) {
                        Box(Modifier.fillMaxSize().testTag("preview"))
                    }
                }
            }
        }
        val content = rule.onNodeWithTag("quickScan:continuous").fetchSemanticsNode().boundsInRoot
        assertTrue("content $content", content.width > content.height)
        val viewfinder = rule.onNodeWithTag("scanViewfinder").fetchSemanticsNode().boundsInRoot
        assertEquals(content.left to content.right, viewfinder.left to viewfinder.right)
        assertTrue(
            rule
                .onNodeWithTag("quickScan:tiles")
                .fetchSemanticsNode()
                .boundsInRoot.top >= viewfinder.bottom,
        )
    }

    /** GH #499: the cue line changes at once while its announcer waits; a count increase is announced at once. */
    @Test fun theCueAnnouncerWaitsWhileTheCueLineAndTheCountDoNot() {
        val state = mutableStateOf(ContinuousQuickScanFlow())
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CubentiaTheme { GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state.value) }
        }

        fun announcer() = rule.onNodeWithTag("quickScan:cueAnnouncement")
        val undescribed = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)
        val hidden = SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility)
        rule.mainClock.advanceTimeBy(CueAnnouncer.STABLE_MS - 100)
        announcer().assert(undescribed)
        // Until the announcer is described, the line itself is readable; afterwards only the announcer is.
        rule.onNodeWithTag("quickScan:cue").assert(!hidden)
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithTag("quickScan:cue").assert(hidden)
        announcer().assertContentDescriptionEquals("Bring the cube into view.")
        val node = announcer().fetchSemanticsNode().id
        // Past the least interval, so only the count increase holds the next cue.
        rule.mainClock.advanceTimeBy(CueAnnouncer.MIN_INTERVAL_MS)
        val cue = "Turn the cube to show every side (3 of 6 seen)."
        rule.runOnIdle { state.value = state.value.next(testFreeFrame(3), 0) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(50)
        rule.onNodeWithTag("quickScan:cue").assertTextEquals(cue)
        rule.onNodeWithTag("quickScan:announcement").assertContentDescriptionEquals("Sides seen: 3/6")
        announcer().assertContentDescriptionEquals("Bring the cube into view.")
        rule.mainClock.advanceTimeBy(CueAnnouncer.QUIET_AFTER_COUNT_MS - 200)
        announcer().assertContentDescriptionEquals("Bring the cube into view.")
        rule.mainClock.advanceTimeBy(300)
        announcer().assertContentDescriptionEquals(cue)
        assertEquals(node, announcer().fetchSemanticsNode().id)
        assertEquals(
            rule.onNodeWithTag("quickScan:cue").fetchSemanticsNode().boundsInRoot,
            announcer().fetchSemanticsNode().boundsInRoot,
        )
    }

    /**
     * GH #499: what TalkBack can reach, on the platform node tree (which, unlike the Compose test tree, drops a node
     * covered by one above it): the cue line until its announcer is described, then the announcer alone. The announcer is
     * a node of that tree before it has anything to say.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // The covered-node pruning needs a real Region.
    fun theCueIsReachableOnTheAccessibilityTreeBeforeAndAfterTheFirstAnnouncement() {
        shadowOf(ApplicationProvider.getApplicationContext<Context>().getSystemService(AccessibilityManager::class.java)).apply {
            setEnabled(true)
            setTouchExplorationEnabled(true)
            setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        }
        lateinit var host: View
        rule.mainClock.autoAdvance = false
        rule.setContent {
            host = LocalView.current
            CubentiaTheme {
                GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = ContinuousQuickScanFlow())
            }
        }
        rule.mainClock.advanceTimeBy(CueAnnouncer.STABLE_MS - 200)
        val line = rule.onNodeWithTag("quickScan:cue").fetchSemanticsNode().id
        val announcer = rule.onNodeWithTag("quickScan:cueAnnouncement").fetchSemanticsNode().id
        val cue = "Bring the cube into view."

        fun Map<Int, AccessibilityNodeInfo>.reading() =
            filterValues { it.isImportantForAccessibility && it.isVisibleToUser && cue in listOf("${it.text}", "${it.contentDescription}") }
                .keys

        val before = reachableNodes(host)
        assertEquals("the line alone reads the cue: ${before.keys}", setOf(line), before.reading())
        // *Review and Correct* is gone (Story 10.42): nothing of it for TalkBack to reach.
        val labels = before.values.flatMap { listOf("${it.text}", "${it.contentDescription}") }
        assertTrue("Scan face by face is reachable: $labels", "Scan face by face" in labels)
        assertTrue("Review and Correct is not reachable: $labels", "Review and Correct" !in labels)
        val waiting = checkNotNull(before[announcer]) { "the announcer is not on the tree before its first cue: ${before.keys}" }
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, waiting.liveRegion)
        assertEquals(null, waiting.contentDescription)

        rule.mainClock.advanceTimeBy(400)
        val after = reachableNodes(host)
        assertEquals("the announcer alone reads the cue: ${after.keys}", setOf(announcer), after.reading())
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, after.getValue(announcer).liveRegion)
    }

    /** The virtual nodes TalkBack reaches by walking the platform tree from [host]. */
    private fun reachableNodes(host: View): Map<Int, AccessibilityNodeInfo> =
        rule.runOnIdle {
            val provider = checkNotNull(host.accessibilityNodeProvider)
            // getChildId is @hide; it packs (virtualId shl 32) | hostViewId.
            val childId = AccessibilityNodeInfo::class.java.getMethod("getChildId", Int::class.javaPrimitiveType)
            val found = mutableMapOf<Int, AccessibilityNodeInfo>()
            val pending = ArrayDeque(listOf(AccessibilityNodeProvider.HOST_VIEW_ID))
            while (pending.isNotEmpty()) {
                val id = pending.removeFirst()
                val info = provider.createAccessibilityNodeInfo(id) ?: continue
                found[id] = info
                repeat(info.childCount) { i ->
                    val child = ((childId.invoke(info, i) as Long) shr 32).toInt()
                    if (child != AccessibilityNodeProvider.HOST_VIEW_ID && child !in found) pending += child
                }
            }
            found
        }

    /** GH #499: the final cue of a complete scan is announced without the stable time or the least interval. */
    @Test fun theFinalCueOfACompleteScanIsAnnouncedAtOnce() {
        val state = mutableStateOf(ContinuousQuickScanFlow())

        fun feed(accepted: CubeState?) = rule.runOnIdle { state.value = state.value.next(testFreeFrame(6, accepted = accepted), 0) }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CubentiaTheme { GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state.value) }
        }
        feed(null)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(CueAnnouncer.QUIET_AFTER_COUNT_MS + 200)
        val announcer = rule.onNodeWithTag("quickScan:cueAnnouncement")
        announcer.assertContentDescriptionEquals("Tilt the cube so two sides show at once.")
        feed(CubeState.SOLVED)
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(100)
        announcer.assertContentDescriptionEquals("All 54 stickers verified.")
    }

    /** GH #415: the framing cue is the cue line's text, which TalkBack hears through the cue announcer. */
    @Test fun theFramingCueShowsOnTheCueLineAndIsAnnouncedPolitely() {
        val state = mutableStateOf(ContinuousQuickScanFlow())
        rule.setContent {
            CubentiaTheme { GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state.value) }
        }
        val mostlyOff = listOf(ContinuousOverlayQuad(listOf(Point2D(0.9, 0.2), Point2D(1.3, 0.2), Point2D(1.3, 0.6), Point2D(0.9, 0.6))))
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        repeat(ContinuousQuickScanFlow.FRAMING_CUE_FRAMES) {
            rule.runOnIdle { state.value = state.value.next(testFreeFrame(1, overlays = mostlyOff), 0) }
        }
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Move the cube into the frame.")
        rule.mainClock.advanceTimeBy(CueAnnouncer.MIN_INTERVAL_MS + CueAnnouncer.QUIET_AFTER_COUNT_MS)
        rule.onNodeWithTag("quickScan:cueAnnouncement").assert(polite).assertContentDescriptionEquals("Move the cube into the frame.")
    }

    /**
     * GH #415: an outline reaching past the preview is drawn only inside the camera pane (the Canvas is clipped), and a
     * debug peak outside the preview is not drawn.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun outlinesAndDebugMarksPastThePreviewAreClippedToTheCameraPane() {
        val corners = listOf(Point2D(0.2, 0.5), Point2D(0.8, 0.5), Point2D(0.8, 1.6), Point2D(0.2, 1.6))
        val state =
            ContinuousQuickScanFlow(
                outlines = listOf(TrackedOutline(corners)),
                layer = ContinuousDebugOverlay(listOf(DebugPeak(0.5, 1.2, 1f)), emptyList(), "peaks=1"),
            )
        rule.setContent {
            CubentiaTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state) {
                        Box(Modifier.fillMaxSize().background(Color.Black).testTag("preview"))
                    }
                }
            }
        }
        val preview = rule.onNodeWithTag("preview").fetchSemanticsNode().boundsInRoot
        val pixels = rule.onRoot().captureToImage().toPixelMap()
        val highlight = CubeTokens.stickerHighlight.toArgb()
        // Inside the pane the outline's sides are drawn …
        assertEquals(
            highlight,
            pixels[(preview.left + 0.2f * preview.width).toInt(), (preview.top + 0.75f * preview.height).toInt()].toArgb(),
        )
        // … and below the pane, where the side would continue, nothing of it is.
        for (dy in listOf(4, 12, 24)) {
            val x = (preview.left + 0.2f * preview.width).toInt()
            val y = preview.bottom.toInt() + dy
            assertTrue("outline below the pane at $x, $y", pixels[x, y].toArgb() != highlight)
        }
        val peakX = (preview.left + 0.5f * preview.width).toInt()
        val peakY = (preview.top + 1.2f * preview.height).toInt()
        assertTrue("peak below the pane", pixels[peakX, peakY].toArgb() != DEBUG_PEAK_COLOR.toArgb())
    }

    @Test fun confirmFallsBackToALongPressBelowApi30() {
        val pulses = ContinuousQuickScanFlow.Pulse.entries
        assertEquals(listOf(ContinuousQuickScanFlow.Pulse.Tick, ContinuousQuickScanFlow.Pulse.Confirm), pulses)
        assertEquals(
            listOf(HapticFeedbackType.KeyboardTap, HapticFeedbackType.Confirm),
            pulses.map { hapticFor(it, Build.VERSION_CODES.R) },
        )
        assertEquals(
            listOf(HapticFeedbackType.KeyboardTap, HapticFeedbackType.LongPress),
            pulses.map { hapticFor(it, Build.VERSION_CODES.Q) },
        )
    }

    /** Plays the pulses of two count increases, cue changes without one, and a completion with the haptics setting [enabled]. */
    private fun played(
        enabled: Boolean,
        sdk: Int,
    ): List<HapticFeedbackType> {
        val played = mutableListOf<HapticFeedbackType>()
        val haptics =
            object : HapticFeedback {
                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                    played += hapticFeedbackType
                }
            }
        val pulses = Channel<ContinuousQuickScanFlow.Pulse>(Channel.UNLIMITED)
        rule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics, LocalHaptics provides enabled) {
                ContinuousQuickScanHaptics(pulses, sdk)
            }
        }
        var state = ContinuousQuickScanFlow()
        val frames =
            listOf(
                testFreeFrame(3),
                // The same count again, under other cues: no transition, no pulse.
                testFreeFrame(3),
                testFreeFrame(3, glareShare = 1.0),
                testFreeFrame(3, facesRead = 0),
                testFreeFrame(6),
                testFreeFrame(6, cue = FreeFaceCue.TurnToShowEverySide(6)),
                testFreeFrame(6, accepted = CubeState.SOLVED),
                testFreeFrame(6, accepted = CubeState.SOLVED),
            )
        for ((index, frame) in frames.withIndex()) {
            val before = state
            state = before.next(frame, index * 1000L)
            state.pulsesSince(before).forEach { pulses.trySend(it) }
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        return played
    }

    @Test fun eachTransitionPlaysItsHapticOnce() {
        assertEquals(
            listOf(
                // 0 → 3 sides, then 3 → 6 sides.
                HapticFeedbackType.KeyboardTap,
                HapticFeedbackType.KeyboardTap,
                // All 54 verified.
                HapticFeedbackType.Confirm,
            ),
            played(enabled = true, sdk = Build.VERSION_CODES.R),
        )
    }

    @Test fun belowApi30TheConfirmPulseIsALongPress() {
        assertEquals(
            listOf(HapticFeedbackType.KeyboardTap, HapticFeedbackType.KeyboardTap, HapticFeedbackType.LongPress),
            played(enabled = true, sdk = Build.VERSION_CODES.Q),
        )
    }

    @Test fun noHapticPlaysWithTheHapticsSettingOff() {
        assertTrue(played(enabled = false, sdk = Build.VERSION_CODES.R).isEmpty())
    }

    /** Story 10.34: with no session (every non-debuggable build) there is no Rec node; a session draws in the camera area. */
    @Test fun withoutASessionOverlayThereIsNoRecControlAndWithOneItSitsInTheCameraArea() {
        val overlay = mutableStateOf<(@androidx.compose.runtime.Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)?>(null)
        val enabled = mutableStateOf(true)
        val scanning = ContinuousQuickScanFlow().next(testFreeFrame(4), 0)
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(
                    GuidedScanPhase.Continuous,
                    strings,
                    GuidedScanActions(),
                    continuous = scanning,
                    sessionOverlay = overlay.value,
                    quickScanActionsEnabled = enabled.value,
                )
            }
        }
        rule.onNodeWithTag("quickScan:continuous").assertIsDisplayed()
        rule.onNodeWithTag("quickScan:rec").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:reset").assertIsEnabled()
        rule.onNodeWithTag("quickScan:faceByFace").assertIsEnabled()
        rule.onNodeWithTag("scanEnterColors").assertIsEnabled()
        rule.runOnIdle {
            overlay.value = {
                androidx.compose.material3.Text(
                    "Rec",
                    Modifier.align(androidx.compose.ui.Alignment.BottomStart).testTag("quickScan:rec"),
                )
            }
            enabled.value = false
        }
        rule
            .onNode(
                androidx.compose.ui.test
                    .hasTestTag("quickScan:rec") and
                    androidx.compose.ui.test
                        .hasAnyAncestor(
                            androidx.compose.ui.test
                                .hasTestTag("scanViewfinder"),
                        ),
            ).assertExists()
        // The session's baseline run disables Reset, Scan face by face and Enter colors instead.
        rule.onNodeWithTag("quickScan:reset").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        rule.onNodeWithTag("quickScan:faceByFace").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        rule.onNodeWithTag("scanEnterColors").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
    }
}
