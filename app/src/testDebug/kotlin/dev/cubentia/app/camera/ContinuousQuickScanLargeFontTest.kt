package dev.cubentia.app.camera

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.CaptureQuality
import dev.cubentia.domain.recognition.Coaching
import dev.cubentia.domain.recognition.FaceSample
import dev.cubentia.domain.recognition.GuidedScanPlan
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Continuous viewfinder and controls fit without scrolling. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-port", fontScale = 2.0f)
class ContinuousQuickScanLargeFontTest {
    @get:Rule val rule = createComposeRule()

    private val strings = ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)

    @Test fun phoneAtDoubleFont() = fits()

    /**
     * The medium width class in portrait (the Lenovo; AD-17, GH #415): stacked like a phone, the preview on top at full
     * width and never taller than wide, the four actions stacked below.
     */
    @Test
    @Config(qualifiers = "w600dp-h960dp-port", fontScale = 2.0f)
    fun tabletAtDoubleFont() = fits(pairedLastRow = false)

    /** GH #415: a squarish portrait window (height = width) stacks too, with a camera pane no taller than wide. */
    @Test
    @Config(qualifiers = "w800dp-h800dp", fontScale = 1f)
    fun squarishPortraitWindow() = fits(pairedLastRow = false)

    /** GH #415: a narrow portrait window (300×1000 dp, taller than any phone) stacks with a pane no taller than wide. */
    @Test
    @Config(qualifiers = "w300dp-h1000dp-port", fontScale = 1f)
    fun narrowPortraitWindow() = fits(pairedLastRow = false)

    /**
     * GH #415: the stacked pane's height rule. Ordinary phones keep 0.34 × the window height; no portrait window, however
     * narrow or square, gets a pane taller than wide.
     */
    @Test fun stackedCameraHeightIsNeverTallAndPhonesKeepTheirShare() {
        assertEquals(891f * 0.34f, quickScanCameraHeight(411.dp, 891.dp).value, 0.01f)
        assertEquals(640f * 0.34f, quickScanCameraHeight(360.dp, 640.dp).value, 0.01f)
        assertEquals(300f, quickScanCameraHeight(300.dp, 1000.dp).value, 0.01f)
        for ((w, h) in listOf(300 to 1000, 360 to 640, 411 to 891, 599 to 960, 600 to 960, 800 to 800, 800 to 1280, 1000 to 1000)) {
            assertTrue("$w×$h", quickScanCameraHeight(w.dp, h.dp) <= w.dp)
        }
    }

    /**
     * GH #415: a small near-square portrait window (300×300 dp, below the named fit sizes): the preview gets wider (down
     * to the height that keeps *Close* and the torch at their touch size) and the actions pair up in two rows, so the cue,
     * count and every action stay on the screen, unclipped, at their touch height. The net may hide there (PO 2026-11-28).
     */
    @Test
    @Config(qualifiers = "w300dp-h300dp", fontScale = 1f)
    fun smallSquarePortraitWindow() = fits(pairedLastRow = true, netShown = false)

    /**
     * GH #415 (PO 2026-11-28): the preview's height never depends on the cue shown. In a height-constrained portrait
     * window a wrapped mapper cue replaced by the shorter framing cue (and back) leaves the preview's bounds unchanged,
     * so a stationary cube never makes the framing cue oscillate. Native graphics, so the text really wraps.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h640dp-port", fontScale = 2.0f)
    fun theFramingCueNeverMovesThePreview() = theCueNeverMovesThePreview()

    /** The same at 300×300 dp, where the actions pair up. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w300dp-h300dp", fontScale = 1f)
    fun theFramingCueNeverMovesThePreviewInASmallWindow() = theCueNeverMovesThePreview()

    private fun theCueNeverMovesThePreview() {
        val wrapped = dev.cubentia.domain.recognition.continuous.ContinuousScanCue.KeepTurningRealign
        val handoff = testHandoff(Face.entries.take(3))
        val state = mutableStateOf(ContinuousQuickScanFlow(snapshot = testSnapshot(handoff, wrapped)))
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state.value, cornerTorch = false)
            }
        }

        fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val cue = bounds("quickScan:cue")
        val camera = bounds("scanViewfinder")
        rule.onNodeWithTag("quickScan:cue").assertTextEquals(strings.resolve(wrapped.toText()))
        rule.runOnIdle { state.value = state.value.copy(framingShown = true) }
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Move the cube into the frame.")
        assertTrue("the framing cue is shorter than the wrapped cue", bounds("quickScan:cue").height < cue.height)
        assertEquals(camera, bounds("scanViewfinder"))
        rule.runOnIdle { state.value = state.value.copy(framingShown = false) }
        rule.onNodeWithTag("quickScan:cue").assertTextEquals(strings.resolve(wrapped.toText()))
        assertEquals(camera, bounds("scanViewfinder"))
    }

    /**
     * GH #407: "Move the cube closer." displays cleanly on the cue line at 200% font without moving the preview or
     * clipping any control.
     */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w360dp-h640dp-port", fontScale = 2.0f)
    fun moveCloserCueDisplaysAtDoubleFontWithoutMovingPreviewOrClippingControls() {
        val wrapped = dev.cubentia.domain.recognition.continuous.ContinuousScanCue.KeepTurningRealign
        val handoff = testHandoff(Face.entries.take(3))
        val state = mutableStateOf(ContinuousQuickScanFlow(snapshot = testSnapshot(handoff, wrapped)))
        rule.setContent {
            CubentiaTheme {
                GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state.value, cornerTorch = false)
            }
        }

        fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val camera = bounds("scanViewfinder")
        rule.runOnIdle { state.value = state.value.copy(moveCloserShown = true) }
        val cueNode =
            rule
                .onNodeWithTag("quickScan:cue")
                .assertIsDisplayed()
                .assertTextEquals("Move the cube closer.")
                .fetchSemanticsNode()
        assertEquals(LiveRegionMode.Polite, cueNode.config[SemanticsProperties.LiveRegion])
        val cueBounds = cueNode.boundsInRoot
        assertTrue(
            "cue $cueBounds (size ${cueNode.size}), root $root",
            root.contains(cueBounds.topLeft) &&
                cueBounds.right <= root.right &&
                cueBounds.bottom <= root.bottom &&
                cueBounds.width >= cueNode.size.width - 0.5f &&
                cueBounds.height >= cueNode.size.height - 0.5f,
        )
        assertEquals(camera, bounds("scanViewfinder"))
        for (tag in listOf(
            "quickScan:count",
            "quickScan:reset",
            "quickScan:faceByFace",
            "scanEnterColors",
            "scanClose",
            "quickScan:torch",
        )) {
            val node = rule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
            val b = node.boundsInRoot
            assertTrue(
                "$tag $b (size ${node.size}), root $root",
                root.contains(b.topLeft) && b.right <= root.right && b.bottom <= root.bottom &&
                    b.width >= node.size.width - 0.5f && b.height >= node.size.height - 0.5f,
            )
        }
        rule.runOnIdle { state.value = state.value.copy(moveCloserShown = false) }
        rule.onNodeWithTag("quickScan:cue").assertTextEquals(strings.resolve(wrapped.toText()))
        assertEquals(camera, bounds("scanViewfinder"))
    }

    /** Just under the medium width class a portrait window still stacks the preview above the panel. */
    @Test
    @Config(qualifiers = "w599dp-h960dp-port", fontScale = 2.0f)
    fun portraitJustUnderTheMediumWidthAtDoubleFont() = fits(pairedLastRow = false)

    @Test
    @Config(qualifiers = "w360dp-h640dp-port", fontScale = 1f)
    fun compactPhone() = fits()

    /** GH #415 fit matrix: the compact phone at 200% font keeps every control on the screen, unclipped. */
    @Test
    @Config(qualifiers = "w360dp-h640dp-port", fontScale = 2.0f)
    fun compactPhoneAtDoubleFont() = fits()

    /** GH #415 fit matrix: the narrow portrait window (300×1000 dp) at 200% font. */
    @Test
    @Config(qualifiers = "w300dp-h1000dp-port", fontScale = 2.0f)
    fun narrowPortraitWindowAtDoubleFont() = fits(pairedLastRow = false)

    /** GH #415 fit matrix: the squarish window (800×800 dp) at 200% font. */
    @Test
    @Config(qualifiers = "w800dp-h800dp", fontScale = 2.0f)
    fun squarishPortraitWindowAtDoubleFont() = fits(pairedLastRow = false)

    @Test
    @Config(qualifiers = "w960dp-h600dp-land")
    fun landscapeTablet() = fits(twoPane = true)

    /** A landscape phone (narrower than 600 dp tall): preview left, panel right, as in every landscape window. */
    @Test
    @Config(qualifiers = "w640dp-h360dp-land", fontScale = 1f)
    fun landscapePhone() = fits(twoPane = true, pairedLastRow = true)

    /** GH #499: the compact landscape phone at 200% font: every button can be reached and shows its whole label. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w640dp-h360dp-land", fontScale = 2.0f)
    fun landscapePhoneAtDoubleFont() = everyButtonIsReachableWhole()

    /** GH #499: the reference phone's landscape window (Galaxy S24 FE, 832x384 dp) at 200% font. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w832dp-h384dp-land", fontScale = 2.0f)
    fun wideLandscapePhoneAtDoubleFont() = everyButtonIsReachableWhole()

    /** GH #499: the same phone's window inside its system bars, as its emulator gives it. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w767dp-h332dp-land-450dpi", fontScale = 2.0f)
    fun wideLandscapePhoneInsideItsBarsAtDoubleFont() = everyButtonIsReachableWhole()

    /**
     * Under every cue, the framing cues included, with every action offered: *Close* and the torch are on the preview, and each action, scrolled
     * to where the panel does not fit (GH #499), is wholly shown at its touch height with no part of its label cut off.
     */
    private fun everyButtonIsReachableWhole() {
        var touch = 0f
        val handoff = testHandoff(Face.entries)
        val cues =
            listOf(
                ContinuousScanCue.BringIntoView,
                ContinuousScanCue.TiltAdjacent,
                ContinuousScanCue.KeepTurningRealign,
                ContinuousScanCue.TiltAwayLight,
                ContinuousScanCue.LayerTwistDetected,
                ContinuousScanCue.TurnRemaining(3),
                ContinuousScanCue.TiltAwayLightRemaining(3),
                ContinuousScanCue.ResolveConflict(Face.F),
                ContinuousScanCue.TiltRemainingStickers(23),
            )
        val mapper =
            cues.map { ContinuousQuickScanFlow(snapshot = testSnapshot(handoff, it)) } +
                ContinuousQuickScanFlow(snapshot = testSnapshot(handoff, ContinuousScanCue.AllVerified))
        val tilting = ContinuousQuickScanFlow(snapshot = testSnapshot(handoff, ContinuousScanCue.TiltAdjacent))
        val states = mapper + tilting.copy(framingShown = true) + tilting.copy(moveCloserShown = true)
        val state = mutableStateOf(states.first())
        rule.setContent {
            touch = with(LocalDensity.current) { 48.dp.toPx() }
            CubentiaTheme {
                GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state.value, cornerTorch = true)
            }
        }
        val labels =
            mapOf(
                "quickScan:reset" to "Reset",
                "quickScan:faceByFace" to "Scan face by face",
                "quickScan:reviewAndCorrect" to "Review and Correct",
                "scanEnterColors" to "Enter colors instead",
            )

        fun assertWhole(tag: String) {
            val node = rule.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode()
            val bounds = node.boundsInRoot
            assertTrue(
                "$tag visible $bounds, measured ${node.size}",
                bounds.width >= node.size.width - 0.5f && bounds.height >= node.size.height - 0.5f && bounds.height >= touch - 0.5f,
            )
        }
        for (shown in states) {
            rule.runOnIdle { state.value = shown }
            val cue = strings.resolve(shown.cueText)
            rule.onNodeWithTag("quickScan:cue").assertTextEquals(cue)
            assertWhole("scanClose")
            assertWhole("quickScan:torch")
            // A completed scan offers no *Review and Correct*: its Review opens by itself.
            val offered = labels.filterKeys { it != "quickScan:reviewAndCorrect" || shown.reviewAndCorrectOffered() }
            for ((tag, label) in offered) {
                rule.onNodeWithTag(tag).performScrollTo()
                assertWhole(tag)
                val layouts = mutableListOf<TextLayoutResult>()
                rule
                    .onNode(hasText(label) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue("$tag label cut off under $cue", !layouts.single().didOverflowHeight)
            }
        }
    }

    /** Exactly at the 480 dp switch the panel is not short yet: the four actions stay stacked. */
    @Test
    @Config(qualifiers = "w800dp-h480dp-land", fontScale = 1f)
    fun landscapeAtTheShortPanelSwitch() = fits(twoPane = true, pairedLastRow = false)

    /**
     * [twoPane]: whether the panel sits right of the preview (any landscape window) or below it (any portrait window,
     * GH #415; then the preview is never taller than wide). [pairedLastRow]: whether *Review and Correct* shares the last row with
     * *Enter colors instead* (the short landscape panel) or sits above it (every other layout); null leaves the
     * arrangement unchecked. [netShown]: false only where the window leaves the net no room (GH #415, 300×300 dp).
     */
    private fun fits(
        twoPane: Boolean = false,
        pairedLastRow: Boolean? = null,
        netShown: Boolean = true,
    ) {
        var touch = 0f
        val twist = dev.cubentia.domain.recognition.continuous.ContinuousScanCue.LayerTwistDetected
        val state = mutableStateOf(ContinuousQuickScanFlow(snapshot = testSnapshot(testHandoff(Face.entries), twist)))
        rule.setContent {
            touch = with(LocalDensity.current) { 48.dp.toPx() }
            CubentiaTheme {
                GuidedScanScreen(
                    GuidedScanPhase.Continuous,
                    strings,
                    GuidedScanActions(),
                    continuous = state.value,
                    cornerTorch = false,
                )
            }
        }
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val camera =
            rule
                .onNodeWithTag("scanViewfinder")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        // Six sides under a latched twist: *Review and Correct* is on the screen too, the fullest panel there is.
        val buttons = listOf("quickScan:reset", "quickScan:faceByFace", "quickScan:reviewAndCorrect", "scanEnterColors")
        val tags = listOf("quickScan:count", "quickScan:cue") + listOfNotNull("quickScan:net".takeIf { netShown }) + buttons
        // The net's cells never shrink to nothing: its cell is the smaller of a twelfth of its width and a ninth of its height.
        val net = rule.onNodeWithTag("quickScan:net").fetchSemanticsNode().boundsInRoot
        if (netShown) assertTrue("net cell in $net (8 dp = ${touch / 6} px)", minOf(net.width / 12, net.height / 9) >= touch / 6 - 0.5f)
        for (tag in tags + listOf("scanClose", "quickScan:torch")) {
            val node =
                rule
                    .onNodeWithTag(tag)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
            val bounds = node.boundsInRoot
            assertTrue(
                "$tag $bounds, root $root",
                root.contains(bounds.topLeft) && bounds.right <= root.right && bounds.bottom <= root.bottom && bounds.height > 0f,
            )
            // Visible (clipped) bounds equal the measured size: no control is partly cut off by its parent.
            assertTrue(
                "$tag visible $bounds, measured ${node.size}",
                bounds.width >= node.size.width - 0.5f && bounds.height >= node.size.height - 0.5f,
            )
            if (tag in
                tags
            ) {
                assertTrue("$tag $bounds, camera $camera", if (twoPane) bounds.left >= camera.right else bounds.top >= camera.bottom)
            }
            if (tag in buttons + listOf("scanClose", "quickScan:torch")) {
                assertTrue("$tag touch height", bounds.height >= touch - 0.5f)
            }
        }

        fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        // The preview takes the whole first pane, and *Close* and the torch on it never overlap, however narrow the pane.
        assertTrue("camera $camera, root $root", if (twoPane) camera.height == root.height else camera.width == root.width)
        if (!twoPane) {
            assertEquals(root.top, camera.top)
            assertTrue("stacked camera $camera is never tall", camera.height <= camera.width)
        }
        // Top to bottom: in any portrait window (GH #415, PO 2026-11-28) cue, count, net, then the actions; side by side
        // the panel keeps net, count, cue above the actions.
        val order =
            if (twoPane) {
                listOf("quickScan:net", "quickScan:count", "quickScan:cue", "quickScan:reset")
            } else {
                listOf("quickScan:cue", "quickScan:count", "quickScan:net", "quickScan:reset")
            }.filter { netShown || it != "quickScan:net" }
        order.zipWithNext().forEach { (above, below) ->
            assertTrue("$above ${bounds(above)} above $below ${bounds(below)}", bounds(above).bottom <= bounds(below).top + 0.5f)
        }
        assertTrue(
            "scanClose ${bounds("scanClose")}, torch ${bounds("quickScan:torch")}",
            bounds("scanClose").right <= bounds("quickScan:torch").left,
        )
        // Hidden (six sides, but only the six centres set), *Review and Correct* keeps its place: nothing else in the
        // panel moves when it goes or comes back, so every layout here fits the same way with and without it.
        val others = tags - "quickScan:reviewAndCorrect"
        val shown = others.associateWith(::bounds)
        rule.runOnIdle {
            state.value =
                ContinuousQuickScanFlow(snapshot = testSnapshot(testHandoff(Face.entries, centresOnly = true), twist))
        }
        rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
        assertEquals(shown, others.associateWith(::bounds))
        rule.runOnIdle { state.value = ContinuousQuickScanFlow(snapshot = testSnapshot(testHandoff(Face.entries), twist)) }
        rule.onNodeWithTag("quickScan:reviewAndCorrect").assertIsDisplayed()
        assertEquals(shown, others.associateWith(::bounds))
        if (pairedLastRow == null) return

        val faceByFace = bounds("quickScan:faceByFace")
        val review = bounds("quickScan:reviewAndCorrect")
        val enterColors = bounds("scanEnterColors")
        val where = "faceByFace $faceByFace, reviewAndCorrect $review, enterColors $enterColors"
        assertTrue(where, review.top >= faceByFace.bottom && enterColors.top >= faceByFace.bottom)
        if (pairedLastRow) {
            // One row: *Review and Correct* on the left, *Enter colors instead* on the right, not overlapping.
            assertTrue(where, review.top < enterColors.bottom && enterColors.top < review.bottom)
            assertTrue(where, review.right <= enterColors.left && review.width > 0f && enterColors.width > 0f)
        } else {
            assertTrue(where, enterColors.top >= review.bottom)
            assertTrue(where, review.left == faceByFace.left && review.right == faceByFace.right)
        }
    }

    /** GH #390: the detector-unavailable card on the Lenovo at 200% font: *Close*, the message and both actions, unclipped. */
    @Test
    @Config(qualifiers = "w600dp-h960dp-port", fontScale = 2.0f)
    fun theDetectorUnavailableCardFitsOnTheTabletAtDoubleFont() {
        rule.setContent {
            CubentiaTheme { GuidedScanScreen(GuidedScanPhase.QuickScanUnavailable, strings, GuidedScanActions()) }
        }
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val message = "Quick Scan isn't available right now. You can scan face by face or enter your cube's colors by hand."
        val parts =
            listOf(
                "Close" to rule.onNodeWithTag("scanClose"),
                "message" to rule.onNodeWithText(message),
                "Scan face by face" to rule.onNodeWithText("Scan face by face"),
                "Enter colors instead" to rule.onNodeWithTag("scanEnterColors"),
            ).map { (name, node) ->
                val shown = node.assertIsDisplayed().fetchSemanticsNode()
                val bounds = shown.boundsInRoot
                assertTrue(
                    "$name $bounds (size ${shown.size}), root $root",
                    bounds.left >= root.left && bounds.top >= root.top && bounds.right <= root.right && bounds.bottom <= root.bottom &&
                        bounds.width >= shown.size.width - 0.5f && bounds.height >= shown.size.height - 0.5f && bounds.height > 0f,
                )
                name to bounds
            }
        // Top to bottom in the card pattern's order, nothing overlapping.
        parts.zipWithNext { (above, upper), (below, lower) ->
            assertTrue("$above $upper, $below $lower", lower.top >= upper.bottom)
        }
    }

    /** GH #499: the same card on a landscape phone at 200% font: *Close* and both actions reached and shown whole. */
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w767dp-h332dp-land-450dpi", fontScale = 2.0f)
    fun theDetectorUnavailableCardsButtonsAreReachableOnALandscapePhoneAtDoubleFont() {
        var touch = 0f
        rule.setContent {
            touch = with(LocalDensity.current) { 48.dp.toPx() }
            CubentiaTheme { GuidedScanScreen(GuidedScanPhase.QuickScanUnavailable, strings, GuidedScanActions()) }
        }
        val buttons =
            listOf(
                rule.onNodeWithTag("scanClose") to false,
                rule.onNodeWithText("Scan face by face") to true,
                rule.onNodeWithTag("scanEnterColors") to true,
            )
        for ((button, inCard) in buttons) {
            if (inCard) button.performScrollTo()
            val node = button.assertIsDisplayed().fetchSemanticsNode()
            val bounds = node.boundsInRoot
            assertTrue(
                "visible $bounds, measured ${node.size}",
                bounds.width >= node.size.width - 0.5f && bounds.height >= node.size.height - 0.5f && bounds.height >= touch - 0.5f,
            )
        }
    }

    @Test
    fun theHandOverViewfinderFitsWithoutScrollingAtTwoHundredPercentFont() {
        val kept =
            listOf(Face.U, Face.F, Face.R).map {
                FaceSample(
                    face = it,
                    orientationDegrees = 0,
                    stickers = List(9) { Lab(50.0, 0.0, 0.0) },
                    quality = CaptureQuality.ACCEPTABLE,
                )
            }
        val step = GuidedScanPlan.steps.first { it.face == Face.B }
        assertFits(
            GuidedScanPhase.Viewfinder(step = step, total = 3, kept = kept, handOver = true),
            listOf("scanCapture", "scanEnterColors"),
        )
    }

    private fun assertFits(
        phase: GuidedScanPhase,
        tags: List<String>,
        cornerTorch: Boolean? = null,
    ) {
        var minTouch = 0f
        rule.setContent {
            minTouch = with(LocalDensity.current) { 48.dp.toPx() }
            CubentiaTheme { GuidedScanScreen(phase, strings, GuidedScanActions(), offerEnterColors = true, cornerTorch = cornerTorch) }
        }
        val camera = rule.onNodeWithTag("scanViewfinder").fetchSemanticsNode().boundsInRoot
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        tags.forEach { tag ->
            rule.onNodeWithTag(tag).assertIsDisplayed()
            val bounds = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            // Fully on screen below the viewfinder, at least 48 dp tall: nothing clipped.
            assertTrue(
                "$tag at $bounds in $screen (48 dp = $minTouch px)",
                bounds.top >= camera.bottom && bounds.bottom <= screen.bottom && bounds.height >= minTouch - 0.5f,
            )
        }
    }
}
