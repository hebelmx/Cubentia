package dev.cubentia.app.ui.scan

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalHaptics
import dev.cubentia.app.preferences.LocalReduceMotionOverride
import dev.cubentia.app.render.Net2DRenderer
import dev.cubentia.app.render.STICKER_GAP_FRACTION
import dev.cubentia.app.render.StickerColorKey
import dev.cubentia.app.ui.a11y.assertClickablesAtLeast48dp
import dev.cubentia.app.ui.a11y.assertNoMidWordBreaks
import dev.cubentia.app.ui.a11y.assertNoTextOverflow
import dev.cubentia.app.ui.a11y.fontScale200
import dev.cubentia.app.ui.editor.FACE_FADE_MS
import dev.cubentia.app.ui.editor.FACE_HOLD_MS
import dev.cubentia.app.ui.editor.SelectedRing
import dev.cubentia.app.ui.editor.StickerBlankEdgeKey
import dev.cubentia.app.ui.editor.StickerCueScalesKey
import dev.cubentia.app.ui.editor.StickerInvalidKey
import dev.cubentia.app.ui.editor.StickerOutlineColorKey
import dev.cubentia.app.ui.editor.StickerProblemFocusedKey
import dev.cubentia.app.ui.editor.StickerProblemTagShape
import dev.cubentia.app.ui.editor.StickerProblemTagShapeKey
import dev.cubentia.app.ui.editor.StickerProblemsKey
import dev.cubentia.app.ui.editor.StickerPulsingKey
import dev.cubentia.app.ui.editor.StickerSelectedRingKey
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.CubentiaTokens
import dev.cubentia.app.ui.theme.DarkTokens
import dev.cubentia.app.ui.theme.LightTokens
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.recognition.CalibrationCenters
import dev.cubentia.domain.recognition.Lab
import dev.cubentia.domain.recognition.ScanResult
import dev.cubentia.domain.recognition.ScanReview
import dev.cubentia.domain.recognition.StickerConfidence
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
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.pow
import androidx.compose.ui.graphics.Color as ComposeColor
import dev.cubentia.domain.text.Text as ContentText

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w640dp-h960dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScanReviewScreenTest {
    @get:Rule val rule = createComposeRule()
    private val strings = ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)
    private var review by mutableStateOf(
        ScanReview.from(
            ScanResult.Full(
                CubeState.SOLVED.toFacelets(),
                List(54) {
                    if (it == 7 || it == 20) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT
                },
            ),
        ),
    )
    private var accepted: CubeState? = null
    private lateinit var backDispatcher: OnBackPressedDispatcher
    private var closed = false
    private var enterColors: (() -> Unit)? = null
    private var retake: ((Set<Face>) -> Unit)? = null
    private var back: (() -> Unit)? = null
    private var calibrate: (() -> Unit)? = null
    private var coachPending by mutableStateOf(false)
    private var coachDismissed = 0
    private var ticks = 0
    private val haptics =
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                ticks++
            }
        }

    private fun launch(
        large: Boolean = false,
        reduceMotion: Boolean = false,
        hapticsOn: Boolean = true,
        edited: Boolean = false,
        darkTheme: Boolean? = null,
    ) {
        rule.setContent {
            backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            CompositionLocalProvider(
                LocalReduceMotionOverride provides reduceMotion,
                LocalHaptics provides hapticsOn,
                LocalHapticFeedback provides haptics,
            ) {
                CubentiaTheme(darkTheme = darkTheme ?: isSystemInDarkTheme()) {
                    if (large) fontScale200 { screen(edited) } else screen(edited)
                }
            }
        }
    }

    @androidx.compose.runtime.Composable private fun screen(edited: Boolean = false) {
        ScanReviewScreen(
            review,
            strings,
            { review = it },
            { accepted = it },
            { closed = true },
            edited = edited,
            onEnterColors = enterColors,
            onRetake = retake,
            onCalibrate = calibrate,
            onBack = back,
            coachMarkPending = coachPending,
            onCoachMarkDismissed = {
                coachPending = false
                coachDismissed++
            },
        )
    }

    @Test fun manualEntryLeavesAnUnchangedReviewDirectly() {
        var entered = false
        enterColors = { entered = true }
        launch()
        rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertTrue(entered)
        assertFalse(closed)
    }

    @Test fun manualEntryAsksBeforeDiscardingStickerEdits() {
        var entered = false
        enterColors = { entered = true }
        launch()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:cancel").performClick()
        assertFalse(entered)
        assertEquals(Color.WHITE, review.stickers[7])
        rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:confirm").performClick()
        assertTrue(entered)
        assertFalse(closed)
    }

    @Test fun reviewWithoutSolveOfferDoesNotAddManualEntry() {
        launch()
        rule.onNodeWithTag("review:enterColors").assertDoesNotExist()
    }

    @Test fun `blank selected stickers paint with auto advance and accept only after validation`() {
        launch()
        rule.onNodeWithTag("sticker:7").assertIsSelected()
        assertNotEquals(
            rule.onNodeWithTag("sticker:0").fetchSemanticsNode().config[StickerColorKey],
            rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[StickerColorKey],
        )
        assertEquals("Color needed", rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        rule.onNodeWithTag("review:accept").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("sticker:20").assertIsSelected()
        rule.onNodeWithTag("swatch:GREEN").performClick()
        rule
            .onNodeWithTag("review:accept")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(CubeState.SOLVED, accepted)
        // The Learner changed stickers, so Close asks first.
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:confirm").performClick()
        assertEquals(true, closed)
    }

    @Test fun `two touches correct a selected sticker and two whites identify their positions`() {
        review = ScanReview(CubeState.SOLVED.toFacelets().colors, null)
        launch()
        rule.onNodeWithTag("sticker:9").performClick()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:problem:0").performScrollTo().assertTextEquals("This corner shows two whites.")
        assertEquals(true, rule.onNodeWithTag("sticker:8").fetchSemanticsNode().config[StickerInvalidKey])
        assertEquals(true, rule.onNodeWithTag("sticker:9").fetchSemanticsNode().config[StickerInvalidKey])
        assertEquals(true, rule.onNodeWithTag("sticker:20").fetchSemanticsNode().config[StickerInvalidKey])
        rule.onNodeWithTag("review:accept").performScrollTo().assertIsNotEnabled()
        assertNull(accepted)
        rule.onNodeWithTag("swatch:RED").performScrollTo().performClick()
        rule.onNodeWithTag("review:accept").performScrollTo().assertIsEnabled()
    }

    @Test fun `numbered problem links its whole piece and names conflicting stickers for TalkBack`() {
        review =
            ScanReview(
                CubeState.SOLVED
                    .toFacelets()
                    .colors
                    .toMutableList()
                    .also { it[9] = Color.WHITE },
                null,
            )
        launch()
        assertProblemTag("review:problem:0:tag", "1", focused = true)
        assertProblemTag("sticker:8:tag", "1", focused = true)
        assertProblemTag("sticker:9:tag", "1", focused = true)
        assertProblemTag("sticker:20:tag", "1", focused = true, shape = StickerProblemTagShape.ROUNDED_SQUARE)
        for (index in listOf(8, 9, 20)) {
            val sticker = rule.onNodeWithTag("sticker:$index").fetchSemanticsNode().config
            assertTrue(sticker[StickerInvalidKey])
            assertEquals(listOf(1), sticker[StickerProblemsKey])
            val state = if (index == 20) "Part of problem 1" else "Conflicting sticker in problem 1"
            assertEquals(state, sticker[SemanticsProperties.StateDescription])
        }
        val line = rule.onNodeWithTag("review:problem:0").fetchSemanticsNode().config
        assertEquals(
            listOf(
                "Problem 1: This corner shows two whites. Its piece: Up face, position 9; Right face, position 1; " +
                    "Front face, position 3. Conflicting stickers: Up face, position 9; Right face, position 1.",
            ),
            line[SemanticsProperties.ContentDescription],
        )
        assertEquals("Select it on the net", line[SemanticsActions.OnClick].label)
        val global = rule.onNodeWithTag("review:problem:1").fetchSemanticsNode().config
        assertNull(global.getOrNull(SemanticsActions.OnClick))
        rule.onAllNodesWithTag("review:problem:1:tag", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun `tapping a numbered problem focuses its tags and painting restores the first focus`() {
        val colors =
            CubeState.SOLVED.toFacelets().colors.toMutableList().also {
                it[9] = Color.WHITE
                it[18] = Color.WHITE
            }
        review = ScanReview(colors, null)
        launch(reduceMotion = true)
        val firstTag = rule.onNodeWithTag("sticker:8:tag", useUnmergedTree = true)
        assertTagFill(CubeTokens.stickerHighlight, firstTag.captureToImage().toPixelMap())
        rule
            .onNodeWithTag("review:problem:1")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        assertEquals(6, review.selected)
        rule.onNodeWithTag("sticker:6").assertIsSelected()
        assertProblemTag("review:problem:1:tag", "2", focused = true)
        assertProblemTag("sticker:6:tag", "2", focused = true)
        assertProblemTag("review:problem:0:tag", "1", focused = false)
        assertProblemTag("sticker:8:tag", "1", focused = false)
        assertTagFill(CubeTokens.cubieBody, firstTag.captureToImage().toPixelMap())
        rule.onNodeWithTag("swatch:RED").performScrollTo().performClick()
        rule.onNodeWithTag("review:problem:0").assertIsSelected()
        assertProblemTag("sticker:8:tag", "1", focused = true)
    }

    @Test fun `a conflicting sticker announces both problems and shows the focused number`() {
        val colors =
            CubeState.SOLVED.toFacelets().colors.toMutableList().also {
                it[9] = Color.WHITE
                it[20] = Color.YELLOW
            }
        review = ScanReview(colors, null)
        launch()
        val sticker = rule.onNodeWithTag("sticker:8").fetchSemanticsNode().config
        assertEquals(listOf(1, 2), sticker[StickerProblemsKey])
        assertEquals("Conflicting sticker in problems 1, 2", sticker[SemanticsProperties.StateDescription])
        assertProblemTag("sticker:8:tag", "1", focused = true)
        // Sticker 20 conflicts only in problem 2, so problem 2 keeps a visible number while problem 1 is focused.
        val mixed = rule.onNodeWithTag("sticker:20").fetchSemanticsNode().config
        assertEquals(listOf(1, 2), mixed[StickerProblemsKey])
        assertEquals("Conflicting sticker in problem 2. Part of problem 1", mixed[SemanticsProperties.StateDescription])
        assertProblemTag("sticker:20:tag", "2", focused = false)
        rule.onNodeWithTag("review:problem:1").performScrollTo().performClick()
        assertProblemTag("sticker:8:tag", "2", focused = true)
        assertProblemTag("sticker:20:tag", "2", focused = true)
    }

    @Test
    @Config(qualifiers = "w360dp-h240dp")
    fun `in a window shorter than the net a linked line scrolls the selected row into view`() {
        review =
            ScanReview(
                CubeState.SOLVED
                    .toFacelets()
                    .colors
                    .toMutableList()
                    .also { it[9] = Color.WHITE },
                27,
            )
        launch()
        rule.onNodeWithTag("review:problem:0").performScrollTo().performClick()
        rule.waitForIdle()
        // Sticker 8 sits on the bottom row of the Up face; no further scroll call is made.
        rule.onNodeWithTag("sticker:8").assertIsDisplayed().assertIsSelected()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `a linked line switches the compact net to its first conflicting face`() {
        review =
            ScanReview(
                CubeState.SOLVED
                    .toFacelets()
                    .colors
                    .toMutableList()
                    .also { it[9] = Color.WHITE },
                27,
            )
        launch()
        rule.onNodeWithTag("sticker:27").assertIsSelected()
        rule.onNodeWithTag("review:problem:0").performScrollTo().performClick()
        rule
            .onNodeWithTag("sticker:8")
            .assertIsDisplayed()
            .assertIsSelected()
        assertEquals(8, review.selected)
        for (face in 0..2) {
            val tab = rule.onNodeWithTag("editor:face:$face").fetchSemanticsNode().config
            assertEquals("Has pieces to check", tab[SemanticsProperties.StateDescription])
        }
        rule.onNodeWithTag("editor:face:0").assertIsSelected()
    }

    @Test fun `validator impossible corners link every sticker and list each position once`() {
        val colors =
            CubeState.SOLVED.toFacelets().colors.toMutableList().also {
                it[9] = Color.ORANGE
                it[36] = Color.RED
            }
        review = ScanReview(colors, null)
        launch()
        val line = rule.onNodeWithTag("review:problem:0")
        assertProblemTag("review:problem:0:tag", "1", focused = true)
        for (index in listOf(0, 8, 9, 20, 36, 47)) {
            val sticker = rule.onNodeWithTag("sticker:$index").fetchSemanticsNode().config
            assertEquals(listOf(1), sticker[StickerProblemsKey])
            assertProblemTag("sticker:$index:tag", "1", focused = true)
        }
        val description = line.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertTrue(description.startsWith("Problem 1: "))
        assertTrue(
            description.endsWith(
                "Stickers: Up face, position 1; Up face, position 9; Right face, position 1; " +
                    "Front face, position 3; Left face, position 1; Back face, position 3.",
            ),
        )
        assertEquals(1, Regex("Up face, position 1").findAll(description).count())
        line.performScrollTo().performClick()
        assertEquals(0, review.selected)
        rule.onNodeWithTag("sticker:0").assertIsDisplayed().assertIsSelected()
    }

    // #174: wrong color counts point at the likely misread stickers.

    private val labs =
        mapOf(
            Color.WHITE to Lab(90.0, 0.0, 0.0),
            Color.YELLOW to Lab(85.0, -5.0, 80.0),
            Color.GREEN to Lab(55.0, -60.0, 40.0),
            Color.BLUE to Lab(40.0, 10.0, -50.0),
            Color.RED to Lab(45.0, 65.0, 45.0),
            Color.ORANGE to Lab(65.0, 45.0, 65.0),
        )

    /** Solved with the L-B edge read yellow (39) and red (50): 10 yellow, 8 orange, 10 red, 8 blue; no piece conflict. */
    private val miscounted =
        CubeState.SOLVED.toFacelets().colors.toMutableList().also {
            it[39] = Color.YELLOW
            it[50] = Color.RED
        }

    private fun suspectReview(): ScanReview {
        val measured =
            miscounted.mapIndexed { index, color ->
                when (index) {
                    // A yellow that measures close to orange.
                    39 -> Lab(70.0, 30.0, 70.0)

                    // A red that measures close to blue.
                    50 -> Lab(42.0, 20.0, -30.0)

                    else -> labs.getValue(color)
                }
            }
        return ScanReview.from(
            ScanResult.Full(Facelets(miscounted), List(54) { StickerConfidence.CONFIDENT }, measured),
            CalibrationCenters(labs),
        )
    }

    @Test fun `wrong counts with scan evidence number the line, outline the suspects and suggest the top one`() {
        review = suspectReview()
        // #323: margins 50 ≈ -65.1 (blue), 39 ≈ -22.8 (orange); exact reds (≈ 34.6 to orange) do not qualify.
        assertEquals(listOf(50, 39), review.suspects.map { it.index })
        launch()
        rule.onNodeWithTag("review:problem:0").performScrollTo().assertIsSelected()
        assertEquals(
            "msg.validation.wrong-color-counts",
            review.problems
                .single()
                .reason.key,
        )
        assertProblemTag("review:problem:0:tag", "1", focused = true)
        for (index in listOf(50, 39)) {
            val sticker = rule.onNodeWithTag("sticker:$index").fetchSemanticsNode().config
            assertTrue(sticker[StickerInvalidKey])
            assertEquals(listOf(1), sticker[StickerProblemsKey])
        }
        assertEquals(setOf(39, 50), review.outlined)
        rule.onNodeWithTag("sticker:50").assertIsSelected()
        val suggestion = rule.onNodeWithTag("review:suggestion")
        suggestion.assertTextEquals("This sticker may be blue — check it.")
        assertEquals(LiveRegionMode.Polite, suggestion.fetchSemanticsNode().config[SemanticsProperties.LiveRegion])
    }

    @Test fun `a top suspect that also leads a piece problem opens on the counts line`() {
        // Solved with R's sticker 9 read white: corner 8-9-20 shows two whites (problem 1, positions 8 and 9) and
        // whites are over by one. Sticker 8 measures close to red, so it is the top suspect and leads both problems.
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .toMutableList()
                .also { it[9] = Color.WHITE }
        review =
            ScanReview.from(
                ScanResult.Full(
                    Facelets(colors),
                    List(54) { StickerConfidence.CONFIDENT },
                    colors.mapIndexed { index, color -> if (index == 8) Lab(55.0, 50.0, 40.0) else labs.getValue(color) },
                ),
                CalibrationCenters(labs),
            )
        assertEquals(8, review.selected)
        assertEquals(listOf(8, 9), review.problems[0].positions)
        val counts = review.problems.indexOfFirst { it.reason.key == "msg.validation.wrong-color-counts" }
        assertEquals(8, review.problems[counts].positions.first())
        launch()
        rule.onNodeWithTag("review:problem:$counts").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("review:problem:0").performScrollTo().assertIsNotSelected()
    }

    @Test fun `the suggestion follows the selected suspect and disappears on any other sticker`() {
        review = suspectReview()
        launch()
        rule.onNodeWithTag("sticker:39").performClick()
        rule.onNodeWithTag("review:suggestion").assertTextEquals("This sticker may be orange — check it.")
        rule.onNodeWithTag("sticker:50").performClick()
        rule.onNodeWithTag("review:suggestion").assertTextEquals("This sticker may be blue — check it.")
        // An exact red is no longer a suspect (#323), so it gets no suggestion.
        rule.onNodeWithTag("sticker:9").performClick()
        rule.onNodeWithTag("review:suggestion").assertDoesNotExist()
        rule.onNodeWithTag("sticker:0").performClick()
        rule.onNodeWithTag("review:suggestion").assertDoesNotExist()
    }

    @Test fun `wrong counts with no close candidate stay a plain line while the piece problem is still outlined`() {
        // #323: solved with R's sticker 9 read white, every sticker measuring exactly its color: whites over, reds short,
        // and each white's margin to red is ΔE(W, R) ≈ 91 > 20, so nothing is suggested. Corner 8-9-20 has two whites.
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .toMutableList()
                .also { it[9] = Color.WHITE }
        review =
            ScanReview.from(
                ScanResult.Full(Facelets(colors), List(54) { StickerConfidence.CONFIDENT }, colors.map(labs::getValue)),
                CalibrationCenters(labs),
            )
        assertTrue(review.suspects.isEmpty())
        val counts = review.problems.indexOfFirst { it.reason.key == "msg.validation.wrong-color-counts" }
        assertTrue(counts >= 0)
        launch()
        val line = rule.onNodeWithTag("review:problem:$counts").performScrollTo()
        line.assertTextEquals("Each color should appear on exactly nine stickers. Check the colors you entered.")
        assertTrue(
            line
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.ContentDescription)
                .orEmpty()
                .none { "Likely misreads" in it },
        )
        assertNull(line.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
        rule.onAllNodesWithTag("review:problem:$counts:tag", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithTag("review:suggestion").assertDoesNotExist()
        for (index in listOf(8, 9)) {
            val sticker = rule.onNodeWithTag("sticker:$index").fetchSemanticsNode().config
            assertTrue(sticker[StickerInvalidKey])
            assertEquals(listOf(1), sticker[StickerProblemsKey])
        }
    }

    @Test fun `wrong counts without scan evidence stay a plain line with nothing outlined`() {
        review = ScanReview(miscounted, 39)
        launch()
        val line = rule.onNodeWithTag("review:problem:0").performScrollTo()
        assertNull(line.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick))
        rule.onAllNodesWithTag("review:problem:0:tag", useUnmergedTree = true).assertCountEquals(0)
        assertTrue(review.outlined.isEmpty())
        assertNull(
            rule
                .onNodeWithTag("sticker:39")
                .fetchSemanticsNode()
                .config
                .getOrNull(StickerProblemsKey),
        )
        rule.onNodeWithTag("review:suggestion").assertDoesNotExist()
    }

    @Test fun `right counts with impossible corners open on problem 1's first conflicting sticker`() {
        val colors =
            CubeState.SOLVED.toFacelets().colors.toMutableList().also {
                it[9] = Color.ORANGE
                it[36] = Color.RED
            }
        review = ScanReview.from(ScanResult.Full(Facelets(colors), List(54) { StickerConfidence.CONFIDENT }))
        assertEquals(0, review.selected)
        launch()
        rule.onNodeWithTag("sticker:0").assertIsSelected()
        rule.onNodeWithTag("review:problem:0").performScrollTo().assertIsSelected()
        assertProblemTag("review:problem:0:tag", "1", focused = true)
        assertProblemTag("sticker:0:tag", "1", focused = true)
        rule.onNodeWithTag("review:suggestion").assertDoesNotExist()
    }

    private fun assertTagFill(
        expected: androidx.compose.ui.graphics.Color,
        pixels: androidx.compose.ui.graphics.PixelMap,
    ) {
        assertEquals(expected, pixels[pixels.width / 4, pixels.height / 2])
    }

    private fun assertProblemTag(
        tag: String,
        number: String,
        focused: Boolean,
        shape: StickerProblemTagShape = StickerProblemTagShape.CIRCLE,
    ) {
        val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
        assertEquals(focused, node.fetchSemanticsNode().config[StickerProblemFocusedKey])
        assertEquals(shape, node.fetchSemanticsNode().config[StickerProblemTagShapeKey])
        node.onChildren().filterToOne(hasText(number)).assertTextEquals(number)
    }

    @Test
    @Config(qualifiers = "w600dp-h960dp")
    fun `review at 200 percent has no broken words overflow or undersized controls`() {
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .toMutableList<Color?>()
                .also { it[9] = Color.WHITE }
        // Blanks, the selected-sticker line and a problem line all render at 200%.
        colors[7] = null
        colors[30] = null
        review = ScanReview(colors, 7)
        launch(large = true)
        rule.onNodeWithTag("review:problem:0").performScrollTo().assertTextEquals("This corner shows two whites.")
        rule.onNodeWithTag("review:selected").assertTextEquals("Selected: Up face, position 8, needs a color")
        rule.assertNoMidWordBreaks()
        rule.assertNoTextOverflow("scan review at 200 percent")
        rule.assertClickablesAtLeast48dp("scan review")
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        assertEquals(true, closed)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `compact review shows one face and auto advance reveals the next blank face`() {
        launch()
        rule.onAllNodesWithTag("sticker:7").assertCountEquals(1)
        rule.onAllNodesWithTag("sticker:20").assertCountEquals(0)
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        settleTransition()
        rule.onNodeWithTag("sticker:20").assertIsSelected()
        rule.onAllNodesWithTag("sticker:7").assertCountEquals(0)
        rule.onNodeWithTag("swatch:GREEN").performScrollTo().performClick()
        rule.onNodeWithTag("review:accept").performScrollTo().assertIsEnabled()
    }

    /** Waits out the hold and cross-fade a paint starts when auto-advance changes the shown face (GH #546). */
    private fun settleTransition() {
        rule.mainClock.advanceTimeBy(FACE_HOLD_MS + FACE_FADE_MS + 100)
        rule.waitForIdle()
    }

    private fun shows(tag: String): Boolean = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** Stops the clock, then sets the selected sticker [swatch]'s color and lets the first frames run. */
    private fun paintWithTheClockStopped(swatch: String) {
        rule.onNodeWithTag(swatch).performScrollTo()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag(swatch).performClick()
        rule.mainClock.advanceTimeBy(100)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `filling a face's last blank holds it, says it is done and ignores taps until the next face fades in (GH #546)`() {
        launch()
        paintWithTheClockStopped("swatch:WHITE")
        assertEquals(20, review.selected)
        assertTrue(shows("sticker:7"))
        assertFalse(shows("sticker:20"))
        rule.onNodeWithTag("editor:face:0").assertIsSelected()
        rule.onNodeWithTag("sticker:7:cue", useUnmergedTree = true).assertExists()
        val line = rule.onNodeWithTag("review:faceDone").fetchSemanticsNode().config
        assertEquals("Up done ✓ → Front", line[SemanticsProperties.Text].joinToString { it.text })
        assertEquals(listOf("Up face done. Front face next."), line[SemanticsProperties.ContentDescription])
        assertEquals(LiveRegionMode.Polite, line[SemanticsProperties.LiveRegion])
        rule.onNodeWithTag("swatch:GREEN").performClick()
        rule.onNodeWithTag("sticker:0").performClick()
        rule.mainClock.advanceTimeBy(50)
        assertNull(review.stickers[20])
        assertEquals(20, review.selected)
        assertEquals(1, ticks)
        rule.mainClock.advanceTimeBy(FACE_HOLD_MS - 150 + FACE_FADE_MS / 2L)
        assertTrue(shows("faceTransition:outgoing"))
        assertTrue(shows("sticker:20"))
        rule.mainClock.advanceTimeBy(FACE_FADE_MS.toLong())
        assertFalse(shows("faceTransition:outgoing"))
        assertFalse(shows("sticker:7"))
        rule.onNodeWithTag("editor:face:2").assertIsSelected()
        rule.mainClock.autoAdvance = true
        rule.onNodeWithTag("swatch:GREEN").performScrollTo().performClick()
        assertEquals(Color.GREEN, review.stickers[20])
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `the face-done line sits between the net and the palette and takes no room`() {
        launch()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo()
        val net = rule.onNodeWithTag("reviewNet").getUnclippedBoundsInRoot()
        val gap = rule.onNodeWithTag("swatch:WHITE").getUnclippedBoundsInRoot().top - net.bottom
        paintWithTheClockStopped("swatch:WHITE")
        val line = rule.onNodeWithTag("review:faceDone").getUnclippedBoundsInRoot()
        val held = rule.onNodeWithTag("reviewNet", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val palette = rule.onNodeWithTag("swatch:WHITE").getUnclippedBoundsInRoot()
        assertEquals(gap.value, (palette.top - held.bottom).value, 0.5f)
        assertTrue("line below the net", line.top >= held.bottom)
        assertTrue("line above the palette", line.bottom <= palette.top)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `under reduce motion the review's next face replaces the held one with no cross-fade`() {
        launch(reduceMotion = true)
        paintWithTheClockStopped("swatch:WHITE")
        rule.mainClock.advanceTimeBy(FACE_HOLD_MS - 200)
        assertTrue(shows("sticker:7"))
        repeat(20) {
            rule.mainClock.advanceTimeByFrame()
            assertFalse(shows("faceTransition:outgoing"))
        }
        assertTrue(shows("sticker:20"))
        assertFalse(shows("sticker:7"))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `auto-advance leaving a face that still has blanks holds it with no done line`() {
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .mapIndexed { i, color -> color.takeUnless { i in setOf(1, 7, 20) } }
        review = ScanReview(colors, 7, checkFirst = setOf(7, 20))
        launch()
        paintWithTheClockStopped("swatch:WHITE")
        assertEquals(20, review.selected)
        assertTrue(shows("sticker:7"))
        assertFalse(shows("review:faceDone"))
        rule.mainClock.advanceTimeBy(FACE_HOLD_MS + FACE_FADE_MS)
        assertTrue(shows("sticker:20"))
        assertFalse(shows("review:faceDone"))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `a face tab during the hold switches at once`() {
        launch()
        paintWithTheClockStopped("swatch:WHITE")
        // The face the transition leads to, so only ending it shows that face at once. A semantics click: scrolling to a
        // node needs the clock running.
        rule.onNodeWithTag("editor:face:2").performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(50)
        assertTrue(shows("sticker:20"))
        assertFalse(shows("sticker:7"))
        assertFalse(shows("faceTransition:outgoing"))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `locking a paint color during the review's hold ends the transition`() {
        launch()
        paintWithTheClockStopped("swatch:WHITE")
        assertTrue(shows("sticker:7"))
        rule.onNodeWithTag("swatch:RED").performSemanticsAction(SemanticsActions.OnLongClick)
        rule.mainClock.advanceTimeBy(50)
        assertTrue(shows("sticker:20"))
        assertFalse(shows("sticker:7"))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `a suspect fix that moves to another face holds it with no done line`() {
        review = suspectReview()
        assertEquals(50, review.selected)
        launch()
        paintWithTheClockStopped("swatch:BLUE")
        assertEquals(39, review.selected)
        assertTrue(shows("sticker:50"))
        assertFalse(shows("review:faceDone"))
        rule.mainClock.advanceTimeBy(FACE_HOLD_MS + FACE_FADE_MS)
        assertTrue(shows("sticker:39"))
        assertFalse(shows("review:faceDone"))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `at 200 percent the face-done line stays clear of the coach mark and moves nothing`() {
        coachPending = true
        launch(large = true)
        rule.onNodeWithTag("swatch:WHITE").performScrollTo()

        fun netToCoach() =
            rule.onNodeWithTag("review:coach").getUnclippedBoundsInRoot().top -
                rule.onNodeWithTag("reviewNet", useUnmergedTree = true).getUnclippedBoundsInRoot().bottom

        val before = netToCoach()
        paintWithTheClockStopped("swatch:WHITE")
        val line = rule.onNodeWithTag("review:faceDone").getUnclippedBoundsInRoot()
        val coach = rule.onNodeWithTag("review:coach").getUnclippedBoundsInRoot()
        val held = rule.onNodeWithTag("reviewNet", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("line taller than the gap", line.bottom - line.top > 16.dp)
        assertTrue("line below the net", line.top >= held.bottom)
        assertTrue("line above the coach mark", line.bottom <= coach.top)
        assertEquals(before.value, netToCoach().value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `a problem line during the hold switches at once`() {
        // The Front-Right edge shows green twice (first conflicting sticker on Right, the face the transition leads to);
        // U8 and R2 are blank.
        val colors: List<Color?> =
            CubeState.SOLVED.toFacelets().colors.mapIndexed { i, color ->
                when (i) {
                    7, 10 -> null
                    12 -> Color.GREEN
                    else -> color
                }
            }
        review = ScanReview(colors, 7)
        launch()
        paintWithTheClockStopped("swatch:WHITE")
        assertEquals(10, review.selected)
        assertTrue(shows("sticker:7"))
        rule.onNodeWithTag("review:problem:0").performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(50)
        assertEquals(12, review.selected)
        assertTrue(shows("sticker:12"))
        assertFalse(shows("sticker:7"))
    }

    @Test fun `the full net has no hold, so the next sticker takes the next tap at once`() {
        launch()
        paintWithTheClockStopped("swatch:WHITE")
        rule.onNodeWithTag("swatch:GREEN").performClick()
        rule.mainClock.advanceTimeBy(50)
        assertEquals(Color.GREEN, review.stickers[20])
        assertFalse(shows("review:faceDone"))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `switching faces never lets the palette paint a hidden sticker`() {
        launch()
        rule.onNodeWithTag("review:selected").assertTextEquals("Selected: Up face, position 8, needs a color")
        // A face with a blank moves the selection to that blank, and the change is announced.
        rule.onNodeWithTag("editor:face:2").performClick()
        rule.onNodeWithTag("sticker:20").assertIsSelected()
        rule.onNodeWithTag("review:selected").assertTextEquals("Selected: Front face, position 3, needs a color")
        // A face with nothing to correct is shown with nothing selected, so the palette paints nothing (GH #545).
        rule.onNodeWithTag("editor:face:3").performClick()
        rule.onNodeWithTag("sticker:27").assertIsNotSelected()
        assertNull(review.selected)
        rule.onNodeWithTag("review:selected").assertDoesNotExist()
        val before = review.stickers
        rule.onNodeWithTag("swatch:RED").performScrollTo().performClick()
        assertEquals(before, review.stickers)
    }

    @Test fun `the selected sticker pulses`() {
        launch()
        assertEquals(true, rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[StickerPulsingKey])
    }

    @Test fun `under reduce motion the selected ring is static`() {
        launch(reduceMotion = true)
        rule.onNodeWithTag("sticker:7").assertIsSelected()
        assertEquals(false, rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[StickerPulsingKey])
        // Still the dashed ring, never a solid outline (PO 2026-11-16).
        assertEquals(
            DASHED_ACCENT_RING.copy(color = LightTokens.accent),
            rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[StickerSelectedRingKey],
        )
    }

    @Test fun `the selected ring is a thick dashed accent ring, distinct from an invalid piece's solid outline (PO 2026-11-16)`() {
        review = ScanReview(CubeState.SOLVED.toFacelets().colors, null)
        launch()
        rule.onNodeWithTag("sticker:9").performClick()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        // Sticker 9 is both invalid and selected: a solid sticker-highlight outline plus the dashed accent ring.
        val both = rule.onNodeWithTag("sticker:9").fetchSemanticsNode().config
        assertEquals(true, both[StickerInvalidKey])
        assertEquals(CubeTokens.stickerHighlight, both[StickerOutlineColorKey])
        assertEquals(DASHED_ACCENT_RING.copy(color = LightTokens.accent), both[StickerSelectedRingKey])
        // Another sticker of the invalid piece carries only the solid outline, no dashed ring.
        val outlinedOnly =
            review.outlined.first { it != 9 }.let { rule.onNodeWithTag("sticker:$it").fetchSemanticsNode().config }
        assertEquals(CubeTokens.stickerHighlight, outlinedOnly[StickerOutlineColorKey])
        assertFalse(outlinedOnly.contains(StickerSelectedRingKey))
    }

    @Test fun `in the dark theme, where accent equals sticker-highlight, the selected ring stays dashed`() {
        rule.setContent {
            CompositionLocalProvider(LocalReduceMotionOverride provides true) {
                CubentiaTheme(darkTheme = true) { screen() }
            }
        }
        val ring = rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[StickerSelectedRingKey]
        assertEquals(DarkTokens.accent, ring.color)
        assertEquals(DASHED_ACCENT_RING.width, ring.width)
        assertEquals(DASHED_ACCENT_RING.dash, ring.dash)
    }

    @Test fun `setting a color plays the update cue, ticks and announces the sticker`() {
        launch()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(50)
        rule.onNodeWithTag("sticker:7:cue", useUnmergedTree = true).assertExists()
        val sticker = rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config
        assertEquals(true, sticker[StickerCueScalesKey])
        assertTrue(sticker.getOrNull(SemanticsProperties.Text).orEmpty().none { '✓' in it.text })
        assertTrue(sticker.getOrNull(SemanticsProperties.ContentDescription).orEmpty().none { '✓' in it })
        assertEquals(1, ticks)
        rule.onNodeWithTag("review:updated").assertTextEquals("Up face, position 8: white")
        assertEquals(
            LiveRegionMode.Polite,
            rule.onNodeWithTag("review:updated").fetchSemanticsNode().config[SemanticsProperties.LiveRegion],
        )
        rule.onNodeWithTag("review:selected").assertTextEquals("Selected: Front face, position 3, needs a color")
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag("sticker:7:cue", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun `under reduce motion the update cue shows only its check and haptics follow the setting`() {
        launch(reduceMotion = true, hapticsOn = false)
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(50)
        rule.onNodeWithTag("sticker:7:cue", useUnmergedTree = true).assertExists()
        assertEquals(false, rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[StickerCueScalesKey])
        assertEquals(0, ticks)
    }

    @Test fun `the instruction line follows blanks, then problems, then a valid read`() {
        launch()
        rule.onNodeWithTag("review:instruction").assertTextEquals("2 stickers need a color. Tap the flashing one, then its color.")
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:instruction").assertTextEquals("1 sticker needs a color. Tap the flashing one, then its color.")
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule
            .onNodeWithTag("review:instruction")
            .assertTextEquals("This corner shows two whites. Check the outlined piece.")
        rule.onNodeWithTag("sticker:20").performClick()
        rule.onNodeWithTag("swatch:GREEN").performScrollTo().performClick()
        rule.onNodeWithTag("review:instruction").assertTextEquals("All set. Compare with your cube, then Accept.")
    }

    @Test fun `a valid scan that needed no fixes says everything was read (PO 2026-11-16)`() {
        review = ScanReview(CubeState.SOLVED.toFacelets().colors, null)
        launch()
        rule.onNodeWithTag("review:instruction").assertTextEquals("Everything was read. Compare with your cube, then Accept.")
    }

    @Test fun `the coach mark shows until one tap dismisses it, which records it as seen (PO 2026-11-16)`() {
        coachPending = true
        launch()
        rule.onNodeWithTag("review:coach").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("review:coach").assertTextEquals("Tap it, then the color you see on your cube")
        assertEquals(0, coachDismissed)
        rule.onNodeWithTag("review:coach").performClick()
        rule.onNodeWithTag("review:coach").assertDoesNotExist()
        assertEquals(1, coachDismissed)
    }

    @Test fun `a review closed without dismissing the coach mark shows it again next time`() {
        coachPending = true
        var open by mutableStateOf(true)
        rule.setContent { CubentiaTheme { if (open) screen() } }
        rule.onNodeWithTag("review:coach").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        assertTrue(closed)
        assertEquals(0, coachDismissed)
        assertTrue(coachPending)
        // The next review: a fresh screen with the record still pending.
        open = false
        rule.waitForIdle()
        open = true
        rule.onNodeWithTag("review:coach").performScrollTo().assertIsDisplayed()
    }

    @Test fun `filling every blank hides the coach mark without recording dismissal`() {
        coachPending = true
        launch()
        rule.onNodeWithTag("review:coach").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("swatch:GREEN").performScrollTo().performClick()
        assertTrue(review.blanks.isEmpty())
        rule.onNodeWithTag("review:coach").assertDoesNotExist()
        assertEquals(0, coachDismissed)
        assertTrue(coachPending)
    }

    @Test fun `the coach mark is not shown when nothing needs a color`() {
        coachPending = true
        review = ScanReview(CubeState.SOLVED.toFacelets().colors, null)
        launch()
        rule.onNodeWithTag("review:coach").assertDoesNotExist()
        assertEquals(0, coachDismissed)
    }

    @Test fun `an invalid piece is outlined in sticker-highlight, never status-invalid red`() {
        review = ScanReview(CubeState.SOLVED.toFacelets().colors, null)
        launch()
        rule.onNodeWithTag("sticker:9").performClick()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        val outline = rule.onNodeWithTag("sticker:9").fetchSemanticsNode().config[StickerOutlineColorKey]
        assertEquals(CubeTokens.stickerHighlight, outline)
        assertNotEquals(LightTokens.statusInvalid, outline)
    }

    @Test fun `a blank sticker is a dark well with a sticker-highlight edge and a silent question mark`() {
        launch()
        val blank = rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config
        assertEquals(DarkTokens.surfaceStage, blank[StickerColorKey])
        assertEquals(CubeTokens.stickerHighlight, blank[StickerBlankEdgeKey])
        assertEquals(listOf("Blank sticker, up face, position 8"), blank[SemanticsProperties.ContentDescription])
        assertEquals("Color needed", blank[SemanticsProperties.StateDescription])
        val label = rule.onNodeWithTag("sticker:7:blank", useUnmergedTree = true).fetchSemanticsNode().config
        assertNull(label.getOrNull(SemanticsProperties.Text))
        assertNull(label.getOrNull(SemanticsProperties.ContentDescription))
        rule.onAllNodesWithText("?", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun `blank labels fit their stickers in the full net at 200 percent`() {
        launch(large = true)
        rule.onAllNodesWithTag("sticker:53").assertCountEquals(1)
        assertBlankLabelsSizedLikeGlyphs(Net2DRenderer.NET_COLUMNS, "full scan review net at 200 percent")
    }

    @Test
    @Config(qualifiers = "w608dp-h960dp")
    fun `blank labels fit their stickers in the smallest full net at 200 percent`() {
        launch(large = true)
        rule.onAllNodesWithTag("sticker:53").assertCountEquals(1)
        assertBlankLabelsSizedLikeGlyphs(Net2DRenderer.NET_COLUMNS, "608 dp scan review net at 200 percent")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `blank labels fit their stickers in the compact one-face view at 200 percent`() {
        launch(large = true)
        rule.onAllNodesWithTag("sticker:53").assertCountEquals(0)
        assertBlankLabelsSizedLikeGlyphs(3, "compact scan review at 200 percent")
    }

    /** Each shown blank's "?" is sized like StickerGlyph from its [columns]-wide net's cell and stays inside its sticker. */
    private fun assertBlankLabelsSizedLikeGlyphs(
        columns: Int,
        screen: String,
    ) {
        rule.assertNoTextOverflow(screen)
        val net = rule.onNodeWithTag("reviewNet").fetchSemanticsNode()
        val cellDp = net.size.width / net.layoutInfo.density.density / columns
        // Sized like StickerGlyph: 55% of the cell in dp (at least 16dp, at most the sticker), never scaled by font size.
        val expectedDp = (cellDp * 0.55f).coerceIn(16f, cellDp * (1f - 2f * STICKER_GAP_FRACTION))
        val shown = review.blanks.filter { rule.onAllNodesWithTag("sticker:$it").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("$screen shows a blank", shown.isNotEmpty())
        shown.forEach { index ->
            val sticker = rule.onNodeWithTag("sticker:$index", useUnmergedTree = true)
            val cell = sticker.fetchSemanticsNode()
            val label = rule.onNodeWithTag("sticker:$index:blank", useUnmergedTree = true).fetchSemanticsNode()
            val cellBounds = Rect(cell.positionInRoot, cell.size.toSize())
            val labelBounds = Rect(label.positionInRoot, label.size.toSize())
            val layouts = mutableListOf<TextLayoutResult>()
            label.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            assertEquals(
                "$screen: blank label $index text",
                "?",
                layouts
                    .single()
                    .layoutInput.text.text,
            )
            val labelDp =
                with(label.layoutInfo.density) {
                    layouts
                        .single()
                        .layoutInput.style.fontSize
                        .toDp()
                        .value
                }
            assertEquals("$screen: blank label $index font size in dp", expectedDp, labelDp, 0.5f)
            assertTrue(
                "$screen: blank label $labelBounds exceeds sticker $index at $cellBounds",
                labelBounds.left >= cellBounds.left && labelBounds.top >= cellBounds.top &&
                    labelBounds.right <= cellBounds.right && labelBounds.bottom <= cellBounds.bottom,
            )
        }
    }

    @Test fun `secondary buttons draw ink-primary on surface-base in the light theme`() =
        assertSecondaryButtonsLegible(darkTheme = false, tokens = LightTokens)

    // Robolectric's window is light, so before #261 the dark-theme labels sat on it at about 1.2:1.
    @Test fun `secondary buttons draw ink-primary on surface-base in the dark theme on a light window`() =
        assertSecondaryButtonsLegible(darkTheme = true, tokens = DarkTokens)

    // GH #501: the calibration offer and retake mode's *Cancel* are the same secondary button.

    @Test fun `the calibration offer and retake Cancel draw as secondary buttons in the light theme`() =
        assertOfferAndCancelLegible(darkTheme = false, tokens = LightTokens)

    @Test fun `the calibration offer and retake Cancel draw as secondary buttons in the dark theme`() =
        assertOfferAndCancelLegible(darkTheme = true, tokens = DarkTokens)

    private fun assertOfferAndCancelLegible(
        darkTheme: Boolean,
        tokens: CubentiaTokens,
    ) {
        calibrate = {}
        retake = {}
        launch(darkTheme = darkTheme)
        assertLabelOnSurface("review:calibrate:offer", tokens)
        assertSecondaryBorder("review:calibrate:offer", tokens)
        rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
        assertLabelOnSurface("review:retake:cancel", tokens)
        assertSecondaryBorder("review:retake:cancel", tokens)
        // Starting the retake leaves the screen in retake mode with Cancel disabled.
        rule.onNodeWithTag("reviewNet:face:1").performClick()
        rule.onNodeWithTag("review:retake:start").performClick()
        rule.onNodeWithTag("review:retake:cancel").assertIsNotEnabled()
        assertBorder("review:retake:cancel", tokens.hairline, "hairline")
    }

    /** The middle of the left edge is the button's border: `ink-secondary` (PO 2026-12-03, GH #508). */
    private fun assertSecondaryBorder(
        tag: String,
        tokens: CubentiaTokens,
    ) = assertBorder(tag, tokens.inkSecondary, "ink-secondary")

    private fun assertBorder(
        tag: String,
        expected: ComposeColor,
        token: String,
    ) {
        val pixels =
            rule
                .onNodeWithTag(tag)
                .performScrollTo()
                .captureToImage()
                .toPixelMap()
        val edge = pixels[0, pixels.height / 2]
        val channels = listOf(edge.red - expected.red, edge.green - expected.green, edge.blue - expected.blue)
        assertTrue("$tag border $edge is not $token $expected", channels.all { abs(it) <= INK_TOLERANCE })
    }

    @Test fun `close stays enabled and ink-primary after an edit and while painting`() {
        launch(darkTheme = true)
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:close").performScrollTo().assertIsEnabled()
        assertLabelOnSurface("review:close", DarkTokens)
        longPress("swatch:RED")
        assertPainting("red")
        rule.onNodeWithTag("review:close").performScrollTo().assertIsEnabled()
        assertLabelOnSurface("review:close", DarkTokens)
    }

    @Test fun `in the dark theme the title and instruction are legible in review and retake mode`() {
        retake = {}
        launch(darkTheme = true)
        val title = strings.resolve(ContentText("msg.scan.review-title"))
        assertTextLegible(rule.onNodeWithText(title), "review title")
        assertTextLegible(rule.onNodeWithTag("review:instruction"), "review instruction")
        rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
        assertTextLegible(rule.onNodeWithText(title), "retake title")
        assertTextLegible(rule.onNodeWithTag("review:instruction"), "retake hint")
    }

    private fun assertSecondaryButtonsLegible(
        darkTheme: Boolean,
        tokens: CubentiaTokens,
    ) {
        enterColors = {}
        retake = {}
        launch(darkTheme = darkTheme)
        listOf("review:close", "review:retakeFaces", "review:enterColors").forEach { assertLabelOnSurface(it, tokens) }
    }

    /** The pixel just inside the left border is the button's background; the highest-contrast pixel is its label ink. */
    private fun assertLabelOnSurface(
        tag: String,
        tokens: CubentiaTokens,
    ) {
        val node = rule.onNodeWithTag(tag).performScrollTo()
        val inset = with(node.fetchSemanticsNode().layoutInfo.density) { 4.dp.roundToPx() }
        val pixels = node.captureToImage().toPixelMap()
        val background = pixels[inset, pixels.height / 2]
        assertEquals("$tag background", tokens.surfaceBase, background)
        val ink = highestContrast(pixels, background)
        val ratio = contrast(ink, background)
        assertTrue("$tag label contrast %.2f < 4.5".format(ratio), ratio >= 4.5)
        val expected = tokens.inkPrimary
        val channels = listOf(ink.red - expected.red, ink.green - expected.green, ink.blue - expected.blue)
        assertTrue("$tag label ink $ink is not ink-primary $expected", channels.all { abs(it) <= INK_TOLERANCE })
    }

    /** The screen's top-left corner lies in its padding, so it is surely background: it must be dark surface-base. */
    private fun assertTextLegible(
        node: SemanticsNodeInteraction,
        what: String,
    ) {
        val background = rule.onNodeWithTag("review:screen").captureToImage().toPixelMap()[2, 2]
        assertEquals("$what background", DarkTokens.surfaceBase, background)
        val ink = highestContrast(node.performScrollTo().captureToImage().toPixelMap(), background)
        val ratio = contrast(ink, background)
        assertTrue("$what contrast %.2f < 4.5".format(ratio), ratio >= 4.5)
    }

    private fun highestContrast(
        pixels: PixelMap,
        background: ComposeColor,
    ): ComposeColor {
        var ink = background
        for (x in 0 until pixels.width) {
            for (y in 0 until pixels.height) {
                val pixel = pixels[x, y]
                if (contrast(pixel, background) > contrast(ink, background)) ink = pixel
            }
        }
        return ink
    }

    private fun contrast(
        a: ComposeColor,
        b: ComposeColor,
    ): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    /** WCAG relative luminance, as in ThemeTokensTest. */
    private fun luminance(color: ComposeColor): Double {
        fun channel(c: Float): Double = if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }

    @Test fun `close is enabled and closes at once when nothing was changed`() {
        launch()
        rule
            .onNodeWithTag("review:close")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(true, closed)
    }

    @Test fun `close asks to discard after a change and cancel keeps the review`() {
        launch()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertExists()
        rule.onNodeWithText("Discard this scan?").assertExists()
        rule.onNodeWithTag("review:discard:cancel").performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(false, closed)
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:confirm").performClick()
        assertEquals(true, closed)
    }

    @Test fun `close after a change asks and Discard calls onDiscard, while close with no change keeps the scan`() {
        var discarded = 0
        var kept = 0
        rule.setContent {
            CubentiaTheme {
                ScanReviewScreen(
                    review,
                    strings,
                    { review = it },
                    {},
                    { kept++ },
                    onDiscard = { discarded++ },
                )
            }
        }
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(1 to 0, kept to discarded)
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:cancel").performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(1 to 0, kept to discarded)
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:confirm").performClick()
        assertEquals(1 to 1, kept to discarded)
    }

    @Test fun `Back after a change discards through onDiscard`() {
        var discarded = false
        rule.setContent {
            backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            CubentiaTheme { ScanReviewScreen(review, strings, { review = it }, {}, { closed = true }, onDiscard = { discarded = true }) }
        }
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard:confirm").performClick()
        assertTrue(discarded)
        assertFalse(closed)
    }

    @Test fun `manual entry that keeps the fixes never asks, even after a change`() {
        var entered: List<Color?>? = null
        rule.setContent {
            CubentiaTheme {
                ScanReviewScreen(
                    review,
                    strings,
                    { review = it },
                    {},
                    { closed = true },
                    onEnterColors = { entered = review.stickers },
                    enterColorsAsks = false,
                )
            }
        }
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:enterColors").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(Color.WHITE, entered?.get(7))
        assertFalse(closed)
    }

    @Test fun `a review already edited before it is shown still asks before discarding`() {
        rule.setContent { CubentiaTheme { ScanReviewScreen(review, strings, {}, {}, { closed = true }, edited = true) } }
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertExists()
        assertEquals(false, closed)
    }

    @Test fun `Back after painting asks before discarding and cancel keeps the review`() {
        launch()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard").assertExists()
        assertFalse(closed)
        rule.onNodeWithTag("review:discard:cancel").performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertFalse(closed)
        assertEquals(Color.WHITE, review.stickers[7])
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard:confirm").performClick()
        assertTrue(closed)
    }

    @Test fun `Back asks when the review was already edited before it was shown`() {
        launch(edited = true)
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard").assertExists()
        assertFalse(closed)
    }

    @Test fun `an unedited review does not intercept Back`() {
        launch()
        rule.runOnIdle { assertFalse(backDispatcher.hasEnabledCallbacks()) }
        assertFalse(closed)
    }

    // Story 10.32, Review and Correct: the early review's Back and Close.

    @Test fun `with onBack, Back leaves an unchanged review at once with no question`() {
        var backs = 0
        back = { backs++ }
        launch()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(1, backs)
        assertFalse(closed)
    }

    @Test fun `with onBack, Back leaves a changed review at once with no question`() {
        var backs = 0
        back = { backs++ }
        launch()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        assertEquals(Color.WHITE, review.stickers[7])
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(1, backs)
        assertFalse(closed)
    }

    @Test fun `with onBack, an already edited review still leaves by Back with no question`() {
        var backs = 0
        back = { backs++ }
        launch(edited = true)
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(1, backs)
    }

    @Test fun `with onBack, Close always asks, Cancel keeps the review and Discard calls onDiscard`() {
        var backs = 0
        var discarded = 0
        var kept = 0
        rule.setContent {
            backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            CubentiaTheme {
                ScanReviewScreen(review, strings, { review = it }, {}, { kept++ }, onDiscard = { discarded++ }, onBack = { backs++ })
            }
        }
        // Nothing was changed, and Close still asks.
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertExists()
        rule.onNodeWithText("Discard this scan?").assertExists()
        // The open question keeps Back to itself (the dialog closes on Back): the screen offers no Back of its own.
        rule.runOnIdle { assertFalse(backDispatcher.hasEnabledCallbacks()) }
        rule.onNodeWithTag("review:discard:cancel").performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertEquals(Triple(0, 0, 0), Triple(kept, discarded, backs))
        // After a change it asks as well; Cancel keeps the work, Discard ends through onDiscard, never onClose.
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:cancel").performClick()
        assertEquals(Color.WHITE, review.stickers[7])
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard:confirm").performClick()
        assertEquals(Triple(0, 1, 0), Triple(kept, discarded, backs))
    }

    @Test fun `with onBack, Back in retake mode only leaves retake mode`() {
        var backs = 0
        back = { backs++ }
        retake = {}
        launch()
        rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
        rule.onNodeWithTag("review:retake:start").assertExists()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:retake:start").assertDoesNotExist()
        rule.onNodeWithTag("review:accept").assertExists()
        assertEquals(0, backs)
        rule.runOnIdle { backDispatcher.onBackPressed() }
        assertEquals(1, backs)
        assertFalse(closed)
    }

    @Test fun calibrationOfferRequiresConfirmation() {
        var calls = 0
        val strings = ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)
        val review = ScanReview(List(54) { null }, 0)
        rule.setContent { CubentiaTheme { ScanReviewScreen(review, strings, {}, {}, {}, onCalibrate = { calls++ }) } }
        rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
        assertEquals(0, calls)
        rule.onNodeWithTag("review:calibrate:cancel").performClick()
        assertEquals(0, calls)
        rule.onNodeWithTag("review:calibrate:offer").performScrollTo().performClick()
        rule.onNodeWithTag("review:calibrate:confirm").performClick()
        assertEquals(1, calls)
    }

    // Story 10.16: retake faces from the review.

    private var retaken: Set<Face>? = null
    private var retakeStarts = 0

    private fun launchRetake(
        large: Boolean = false,
        edited: Boolean = false,
    ) {
        retake = {
            retakeStarts++
            retaken = it
        }
        enterColors = {}
        launch(large = large, edited = edited)
        rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
    }

    private fun faceDescription(index: Int) =
        rule
            .onNodeWithTag("reviewNet:face:$index")
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
            .single()

    @Test fun `without onRetake there is no Retake faces button`() {
        launch()
        rule.onNodeWithTag("review:close").assertExists()
        rule.onNodeWithTag("review:retakeFaces").assertDoesNotExist()
    }

    @Test fun `Retake faces sits directly after Close`() {
        retake = {}
        enterColors = {}
        launch()
        val close = rule.onNodeWithTag("review:close").performScrollTo().getUnclippedBoundsInRoot()
        val retakeButton = rule.onNodeWithTag("review:retakeFaces").assertTextEquals("Retake faces").getUnclippedBoundsInRoot()
        val enter = rule.onNodeWithTag("review:enterColors").getUnclippedBoundsInRoot()
        assertTrue(close.bottom <= retakeButton.top)
        assertTrue(retakeButton.bottom <= enter.top)
    }

    @Test fun `retake mode shows only the net, the hint, Retake N faces and Cancel`() {
        // A review with a problem line, a suspect suggestion and a calibration offer, and a color just set.
        val labs =
            mapOf(
                Color.GREEN to Lab(55.0, -60.0, 40.0),
                Color.RED to Lab(45.0, 65.0, 45.0),
                Color.BLUE to Lab(40.0, 10.0, -50.0),
                Color.ORANGE to Lab(65.0, 45.0, 65.0),
                Color.WHITE to Lab(90.0, 0.0, 0.0),
                Color.YELLOW to Lab(85.0, -5.0, 80.0),
            )
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .toMutableList()
                .also { it[38] = Color.YELLOW }
        review =
            ScanReview.from(
                ScanResult.Full(
                    Facelets(colors),
                    List(54) { StickerConfidence.CONFIDENT },
                    colors.mapIndexed { i, color -> if (i == 38) Lab(77.0, 15.0, 74.0) else labs.getValue(color) },
                ),
                CalibrationCenters(labs),
            )
        calibrate = {}
        retake = { retaken = it }
        enterColors = {}
        launch()
        rule.onNodeWithTag("sticker:0").performClick()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        val hidden =
            listOf(
                "review:accept",
                "review:close",
                "review:enterColors",
                "review:retakeFaces",
                "review:calibrate",
                "review:selected",
                "review:suggestion",
                "review:updated",
                "review:problem:0",
                "swatch:WHITE",
            )
        hidden.forEach { rule.onNodeWithTag(it).assertExists() }
        rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
        rule.onNodeWithTag("review:instruction").assertTextEquals("Tap each face to scan again.")
        rule
            .onNodeWithText(
                strings.resolve(
                    dev.cubentia.domain.text
                        .Text("msg.scan.review-title"),
                ),
            ).assertExists()
        (hidden + listOf("review:coach", "editor:face:0")).forEach { rule.onNodeWithTag(it).assertDoesNotExist() }
        rule.onNodeWithTag("review:retake:start").assertIsNotEnabled()
        rule.onNodeWithTag("review:retake:cancel").assertTextEquals("Cancel")
    }

    private fun assertFaceSelected(
        index: Int,
        selected: Boolean,
    ) = assertEquals(selected, faceDescription(index).endsWith(", selected for retake"))

    @Test fun `tapping faces toggles them with an outline, a check badge and their announcement`() {
        launchRetake()
        val before = review
        // Stickers are silent and inert: only the face targets are announced.
        listOf(7, 20).forEach { index ->
            val config = rule.onNodeWithTag("sticker:$index", useUnmergedTree = true).fetchSemanticsNode().config
            assertNull(config.getOrNull(SemanticsProperties.ContentDescription))
            assertNull(config.getOrNull(SemanticsProperties.Selected))
            assertNull(config.getOrNull(StickerPulsingKey))
            assertNull(config.getOrNull(StickerBlankEdgeKey))
            assertNull(config.getOrNull(SemanticsActions.OnClick))
        }
        assertEquals("Green face", faceDescription(2))
        assertNull(
            rule
                .onNodeWithTag("reviewNet:face:2")
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.Selected),
        )
        rule.onNodeWithTag("reviewNet:face:2:check", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("reviewNet:face:2").performClick()
        assertEquals("Green face, selected for retake", faceDescription(2))
        assertNull(
            rule
                .onNodeWithTag("reviewNet:face:2")
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.Selected),
        )
        rule.onNodeWithTag("reviewNet:face:2:check", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("review:retake:start").assertIsEnabled().assertTextEquals("Retake 1 face")
        rule.onNodeWithTag("reviewNet:face:1").performClick()
        rule.onNodeWithTag("review:retake:start").assertTextEquals("Retake 2 faces")
        rule.onNodeWithTag("reviewNet:face:1").performClick()
        assertEquals("Red face", faceDescription(1))
        // A tap on a sticker toggles its face and edits nothing.
        rule.onNodeWithTag("sticker:7", useUnmergedTree = true).performClick()
        assertFaceSelected(0, true)
        assertEquals(before, review)
        rule.onNodeWithTag("review:retake:start").performClick()
        assertEquals(setOf(Face.U, Face.F), retaken)
        assertEquals(1, retakeStarts)
        // Starting a retake stays in retake mode, inert, until the screen leaves the review: no review control flashes.
        rule.onNodeWithTag("review:accept").assertDoesNotExist()
        rule.onNodeWithTag("review:retakeFaces").assertDoesNotExist()
        rule.onNodeWithTag("review:retake:start").assertIsNotEnabled().assertTextEquals("Retake 2 faces")
        rule.onNodeWithTag("review:retake:cancel").assertIsNotEnabled()
        rule.onNodeWithTag("review:retake:start").performClick()
        rule.onNodeWithTag("reviewNet:face:3").performClick()
        assertEquals(1, retakeStarts)
        assertFaceSelected(3, false)
    }

    @Test fun `Cancel leaves retake mode with the selection cleared and the review unchanged`() {
        launchRetake(edited = true)
        val before = review
        rule.onNodeWithTag("reviewNet:face:3").performClick()
        rule.onNodeWithTag("review:retake:cancel").performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        rule.onNodeWithTag("review:accept").assertExists()
        assertEquals(before, review)
        assertNull(retaken)
        rule.onNodeWithTag("review:retakeFaces").performScrollTo().performClick()
        rule.onNodeWithTag("review:retake:start").assertIsNotEnabled()
        assertFaceSelected(3, false)
    }

    @Test fun `system Back in retake mode is Cancel, with no discard dialog`() {
        launchRetake(edited = true)
        rule.onNodeWithTag("reviewNet:face:4").performClick()
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        rule.onNodeWithTag("review:accept").assertExists()
        assertFalse(closed)
        assertNull(retaken)
        // Back in review, Back asks before discarding again.
        rule.runOnIdle { backDispatcher.onBackPressed() }
        rule.onNodeWithTag("review:discard").assertExists()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `retake mode shows the full net on a compact phone`() {
        launchRetake()
        (0 until 6).forEach { rule.onNodeWithTag("reviewNet:face:$it").assertIsDisplayed() }
        rule.onAllNodesWithTag("sticker:7").assertCountEquals(1)
        rule.onAllNodesWithTag("sticker:20").assertCountEquals(1)
        rule.onNodeWithTag("reviewNet:face:5").performClick()
        rule.onNodeWithTag("review:retake:start").performScrollTo().performClick()
        assertEquals(setOf(Face.B), retaken)
    }

    @Test
    @Config(qualifiers = "w600dp-h960dp")
    fun `retake mode at 200 percent has no broken words overflow or undersized controls`() {
        launchRetake(large = true)
        rule.onNodeWithTag("reviewNet:face:0").performClick()
        rule.onNodeWithTag("reviewNet:face:1").performClick()
        rule.onNodeWithTag("review:retake:start").performScrollTo().assertTextEquals("Retake 2 faces")
        rule.assertNoMidWordBreaks()
        rule.assertNoTextOverflow("retake mode at 200 percent")
        rule.assertClickablesAtLeast48dp("retake mode")
    }

    // ai-b4: copy, focus and layout polish (#199, #174).

    @Test fun `a global first problem with nothing outlined reads as the problem alone`() {
        review = ScanReview(miscounted, 39)
        launch()
        rule
            .onNodeWithTag("review:instruction")
            .assertTextEquals("Each color should appear on exactly nine stickers. Check the colors you entered.")
        rule
            .onNodeWithTag("review:problem:0")
            .performScrollTo()
            .assertTextEquals("Each color should appear on exactly nine stickers. Check the colors you entered.")
    }

    @Test fun `wrong counts with suspects read a scan reason and name the likely misreads best first`() {
        review = suspectReview()
        launch()
        val reason = "Each color should appear on exactly nine stickers. The camera may have misread a sticker."
        assertEquals(2, review.suspects.size)
        rule.onNodeWithTag("review:instruction").assertTextEquals("$reason Check the outlined stickers.")
        val line = rule.onNodeWithTag("review:problem:0").performScrollTo()
        line.assertTextEquals(reason)
        assertEquals(
            "Problem 1: $reason Likely misreads, most likely first: " +
                "Back face, position 6; Left face, position 4.",
            line.fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single(),
        )
    }

    @Test fun `wrong counts with exactly one suspect point at the outlined sticker`() {
        // Only the yellow at 39 measures close to another color (orange).
        val measured =
            miscounted.mapIndexed { index, color -> if (index == 39) Lab(70.0, 30.0, 70.0) else labs.getValue(color) }
        review =
            ScanReview.from(
                ScanResult.Full(Facelets(miscounted), List(54) { StickerConfidence.CONFIDENT }, measured),
                CalibrationCenters(labs),
            )
        assertEquals(listOf(39), review.suspects.map { it.index })
        launch()
        rule
            .onNodeWithTag("review:instruction")
            .assertTextEquals(
                "Each color should appear on exactly nine stickers. The camera may have misread a sticker. Check the outlined sticker.",
            )
    }

    @Test fun `painting the last blank that leaves the counts off focuses the counts line led by the top suspect`() {
        // As in the top-suspect fixture, but R's sticker 9 is unread: painting it white leaves a corner with two whites
        // (problem 1) and whites over by one, and the top suspect 8 leads the counts line.
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .toMutableList()
                .also { it[9] = Color.WHITE }
        review =
            ScanReview.from(
                ScanResult.Full(
                    Facelets(colors),
                    List(54) { if (it == 9) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT },
                    colors.mapIndexed { index, color -> if (index == 8) Lab(55.0, 50.0, 40.0) else labs.getValue(color) },
                ),
                CalibrationCenters(labs),
            )
        assertEquals(listOf(9), review.blanks)
        launch()
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(8, review.selected)
        assertEquals(listOf(8, 9), review.problems[0].positions)
        val counts = review.problems.indexOfFirst { it.reason.key == "msg.validation.wrong-color-counts" }
        assertTrue(counts > 0)
        rule.onNodeWithTag("review:problem:$counts").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("review:problem:0").performScrollTo().assertIsNotSelected()
    }

    @Test fun `a problem line's tap target is the conflicting sticker to correct first, else its piece's first`() {
        val reason =
            dev.cubentia.domain.text
                .Text("msg.validation.parity")
        val solved: List<dev.cubentia.domain.cube.Color?> = CubeState.SOLVED.toFacelets().colors
        assertEquals(
            3,
            problemTapTarget(
                dev.cubentia.domain.cube
                    .ReviewProblem(reason, emptyList(), piece = listOf(3, 5)),
                solved,
            ),
        )
        assertEquals(
            5,
            problemTapTarget(
                dev.cubentia.domain.cube
                    .ReviewProblem(reason, listOf(5), piece = listOf(3, 5)),
                solved,
            ),
        )
        // Sticker 12 repainted white: ten white, so the white one of the pair is the target.
        assertEquals(
            12,
            problemTapTarget(
                dev.cubentia.domain.cube
                    .ReviewProblem(reason, listOf(14, 12), piece = listOf(14, 12)),
                solved.toMutableList().also { it[12] = Color.WHITE },
            ),
        )
    }

    @Test fun `tapping a problem line selects its sticker of the color on more than nine (#545)`() {
        val cube =
            CubeState.SOLVED.apply(
                (
                    dev.cubentia.domain.cube.Notation
                        .parse("R U F' L2 D") as dev.cubentia.domain.cube.NotationResult.Parsed
                ).moves,
            )
        review =
            ScanReview(
                cube
                    .toFacelets()
                    .colors
                    .toMutableList()
                    .also { it[23] = Color.WHITE },
                0,
            )
        launch()
        rule.onNodeWithTag("review:problem:0").performScrollTo().performClick()
        assertEquals(23, review.selected)
    }

    @Test fun `on the smallest full-net cell a problem tag and the glyph never overlap`() {
        val cell = 48.dp
        rule.setContent {
            CubentiaTheme {
                dev.cubentia.app.ui.editor.StickerReviewNet(
                    style =
                        dev.cubentia.app.render
                            .RenderStyle(colorBlindGlyphs = true),
                    selected = null,
                    invalid = setOf(8),
                    onStickerClick = {},
                    unresolved = CubeState.SOLVED.toFacelets().colors,
                    strings = strings,
                    problemMarks =
                        mapOf(
                            8 to
                                dev.cubentia.app.ui.editor
                                    .StickerProblemMark(listOf(1), listOf(1), 1),
                        ),
                    modifier =
                        androidx.compose.ui.Modifier.size(
                            cell * Net2DRenderer.NET_COLUMNS,
                            cell * Net2DRenderer.NET_ROWS,
                        ),
                )
            }
        }
        val tag = rule.onNodeWithTag("sticker:8:tag", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val glyph = rule.onNodeWithTag("sticker:8:glyph", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("glyph $glyph overlaps tag $tag", glyph.left >= tag.right || glyph.top >= tag.bottom)
        assertTrue("glyph size ${glyphSize("sticker:8:glyph")}", glyphSize("sticker:8:glyph") >= 16f)
        // Without a mark the glyph stays centered at its old size (55% of the cell).
        val sticker = rule.onNodeWithTag("sticker:0").getUnclippedBoundsInRoot()
        val plain = rule.onNodeWithTag("sticker:0:glyph", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(((sticker.left + sticker.right) / 2).value, ((plain.left + plain.right) / 2).value, 0.5f)
        assertEquals(((sticker.top + sticker.bottom) / 2).value, ((plain.top + plain.bottom) / 2).value, 0.5f)
        assertEquals(cell.value * 0.55f, glyphSize("sticker:0:glyph"), 0.5f)
    }

    // #249: paint mode (long-press a color, then tap stickers).

    /** The paint announcement [action] made, read while it is still in the live region (null if it made none). */
    private var lastAnnouncement: String? = null

    private fun announcing(action: () -> Unit) {
        rule.mainClock.autoAdvance = false
        action()
        rule.mainClock.advanceTimeBy(100)
        val node = rule.onNodeWithTag("paint:announce", useUnmergedTree = true).fetchSemanticsNode()
        lastAnnouncement = node.config.getOrNull(SemanticsProperties.ContentDescription)?.single()
        if (lastAnnouncement != null) assertEquals(LiveRegionMode.Polite, node.config[SemanticsProperties.LiveRegion])
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    private fun longPress(
        tag: String,
        resetTicks: Boolean = true,
    ) {
        announcing { rule.onNodeWithTag(tag).performScrollTo().performTouchInput { longClick() } }
        // Only the update cue's ticks are counted, not the long-press feedback.
        if (resetTicks) ticks = 0
    }

    private fun tapToStop(tag: String) = announcing { rule.onNodeWithTag(tag).performScrollTo().performClick() }

    private fun customAction(
        tag: String,
        label: String,
    ) {
        val actions =
            rule
                .onNodeWithTag(tag)
                .performScrollTo()
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
        val action = actions.single { it.label == label }
        announcing {
            rule.runOnIdle {
                action.action()
                androidx.compose.runtime.snapshots.Snapshot
                    .sendApplyNotifications()
            }
        }
    }

    private fun announcement(): String? = lastAnnouncement

    private fun assertPainting(color: String) {
        rule.onNodeWithTag("swatch:${color.uppercase()}").assertIsSelected()
        rule.onNodeWithTag("swatch:${color.uppercase()}:check", useUnmergedTree = true).assertExists()
        rule
            .onNodeWithTag("review:instruction")
            .assertTextEquals("Painting $color. Tap stickers to set them. Tap $color again to stop.")
        assertEquals("Painting $color", announcement())
    }

    private fun assertNotPainting() {
        Color.entries.forEach { color ->
            rule.onNodeWithTag("swatch:${color.name}").assertIsNotSelected()
            rule.onNodeWithTag("swatch:${color.name}:check", useUnmergedTree = true).assertDoesNotExist()
        }
        assertEquals("Painting off", announcement())
    }

    @Test fun `a long-press locks a color with its outline, check, instruction and announcement and pauses the selection`() {
        launch()
        rule.onNodeWithTag("paint:announce").assertExists()
        longPress("swatch:RED")
        assertPainting("red")
        assertEquals(
            listOf("Stop painting"),
            rule
                .onNodeWithTag("swatch:RED")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .map { it.label },
        )
        rule.onNodeWithTag("swatch:WHITE").assertIsNotSelected()
        rule.onNodeWithTag("swatch:WHITE:check", useUnmergedTree = true).assertDoesNotExist()
        // The net shows no selected ring or pulse, and the selected-sticker line is hidden.
        rule.onNodeWithTag("sticker:7").assertIsNotSelected()
        assertFalse(
            rule
                .onNodeWithTag("sticker:7")
                .fetchSemanticsNode()
                .config
                .getOrNull(StickerPulsingKey) == true,
        )
        rule.onNodeWithTag("review:selected").assertDoesNotExist()
        assertEquals(7, review.selected)
    }

    @Test fun `the Lock this color action starts paint mode without a long-press`() {
        launch()
        assertEquals(
            listOf("Lock this color"),
            rule
                .onNodeWithTag("swatch:GREEN")
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
                .map { it.label },
        )
        customAction("swatch:GREEN", "Lock this color")
        assertPainting("green")
    }

    @Test fun `each paint-mode tap sets the locked color with the cue and a tick and keeps the selection`() {
        launch()
        longPress("swatch:RED")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("sticker:0").performClick()
        rule.mainClock.advanceTimeBy(50)
        rule.onNodeWithTag("sticker:0:cue", useUnmergedTree = true).assertExists()
        assertEquals(1, ticks)
        rule.onNodeWithTag("review:updated").assertTextEquals("Up face, position 1: red")
        rule.mainClock.autoAdvance = true
        rule.onNodeWithTag("sticker:1").performClick()
        rule.waitForIdle()
        assertEquals(Color.RED, review.stickers[0])
        assertEquals(Color.RED, review.stickers[1])
        assertEquals(7, review.selected)
        assertEquals(2, ticks)
        rule.onNodeWithTag("review:selected").assertDoesNotExist()
        // A paint-mode change still asks before Close discards it.
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertExists()
    }

    @Test fun `a paint-mode stroke keeps the stickers to check first, so the selection still goes to the next of them`() {
        // Blank: 2, 7 (U), 12 (R) and 20 (F); 7 and 20 are to be checked first (Story 10.32, Review and Correct).
        val blank = setOf(2, 7, 12, 20)
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .mapIndexed { i, color -> color.takeUnless { i in blank } }
        review = ScanReview(colors, 7, checkFirst = setOf(7, 20))
        launch()
        longPress("swatch:WHITE")
        rule.onNodeWithTag("sticker:2").performClick()
        rule.waitForIdle()
        assertEquals(Color.WHITE, review.stickers[2])
        assertEquals(7, review.selected)
        assertEquals(setOf(7, 20), review.checkFirst)
        tapToStop("swatch:WHITE")
        assertNotPainting()
        // Setting the selected sticker moves on to the other sticker to check, not to the nearer blank 12.
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        assertEquals(Color.WHITE, review.stickers[7])
        assertEquals(20, review.selected)
        assertEquals(setOf(7, 20), review.checkFirst)
    }

    @Test fun `a whole face is fixed with one long-press and a tap per sticker, the center tap ignored`() {
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .mapIndexed { i, color -> if (i < 9 && i != 4) null else color }
        review = ScanReview(colors, 0)
        launch()
        rule.onNodeWithTag("review:accept").performScrollTo().assertIsNotEnabled()
        longPress("swatch:WHITE")
        (0 until 9).forEach { rule.onNodeWithTag("sticker:$it").performClick() }
        rule.waitForIdle()
        assertEquals(CubeState.SOLVED.toFacelets().colors, review.stickers)
        assertEquals(8, ticks)
        rule.onNodeWithTag("review:accept").performScrollTo().assertIsEnabled()
    }

    @Test fun `painting a sticker its own color still plays the cue and a tick`() {
        launch()
        longPress("swatch:RED")
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("sticker:9").performClick()
        rule.mainClock.advanceTimeBy(50)
        rule.onNodeWithTag("sticker:9:cue", useUnmergedTree = true).assertExists()
        assertEquals(1, ticks)
        assertEquals(Color.RED, review.stickers[9])
    }

    @Test fun `a plain tap on the locked color ends paint mode and plain taps behave as before`() {
        launch()
        val instruction = "2 stickers need a color. Tap the flashing one, then its color."
        rule.onNodeWithTag("review:instruction").assertTextEquals(instruction)
        longPress("swatch:RED")
        tapToStop("swatch:RED")
        assertNotPainting()
        rule.onNodeWithTag("review:instruction").assertTextEquals(instruction)
        rule.onNodeWithTag("sticker:7").assertIsSelected()
        assertEquals(true, rule.onNodeWithTag("sticker:7").fetchSemanticsNode().config[StickerPulsingKey])
        rule.onNodeWithTag("review:selected").assertTextEquals("Selected: Up face, position 8, needs a color")
        assertNull(review.stickers[7])
        rule.onNodeWithTag("swatch:WHITE").performScrollTo().performClick()
        assertEquals(Color.WHITE, review.stickers[7])
        rule.onNodeWithTag("sticker:20").assertIsSelected()
    }

    @Test fun `a long-press or Stop painting on the locked color ends paint mode`() {
        launch()
        longPress("swatch:RED")
        longPress("swatch:RED")
        assertNotPainting()
        rule.onNodeWithTag("sticker:7").assertIsSelected()
        customAction("swatch:RED", "Lock this color")
        assertPainting("red")
        customAction("swatch:RED", "Stop painting")
        assertNotPainting()
        rule.onNodeWithTag("review:selected").assertExists()
    }

    @Test fun `a plain tap on another color only ends paint mode`() {
        launch()
        longPress("swatch:RED")
        tapToStop("swatch:BLUE")
        assertNotPainting()
        assertNull(review.stickers[7])
        assertEquals(0, ticks)
        rule.onNodeWithTag("swatch:BLUE").performScrollTo().performClick()
        assertEquals(Color.BLUE, review.stickers[7])
    }

    @Test fun `a long-press on another color switches the lock`() {
        launch()
        longPress("swatch:RED")
        longPress("swatch:BLUE")
        assertPainting("blue")
        rule.onNodeWithTag("swatch:RED").assertIsNotSelected()
        rule.onNodeWithTag("sticker:0").performClick()
        assertEquals(Color.BLUE, review.stickers[0])
    }

    @Test fun `Retake faces ends paint mode, announced in retake mode, and Cancel returns not painting`() {
        retake = {}
        launch()
        longPress("swatch:RED")
        tapToStop("review:retakeFaces")
        rule.onNodeWithTag("review:instruction").assertTextEquals("Tap each face to scan again.")
        assertEquals("Painting off", announcement())
        rule.onNodeWithTag("review:retake:cancel").performClick()
        assertNotPainting()
        rule.onNodeWithTag("review:instruction").assertTextEquals("2 stickers need a color. Tap the flashing one, then its color.")
        rule.onNodeWithTag("sticker:7").assertIsSelected()
    }

    @Test fun `paint mode survives recreation`() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides haptics) {
                CubentiaTheme { screen() }
            }
        }
        longPress("swatch:ORANGE")
        assertPainting("orange")
        restoration.emulateSavedInstanceStateRestore()
        rule.waitForIdle()
        assertPainting("orange")
        // The restored screen does not speak the old announcement again.
        assertNull(
            rule
                .onNodeWithTag("paint:announce", useUnmergedTree = true)
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsProperties.ContentDescription),
        )
        rule.onNodeWithTag("sticker:0").performClick()
        assertEquals(Color.ORANGE, review.stickers[0])
    }

    @Test fun `a same-color paint-mode tap is no change, so Close closes without asking`() {
        launch()
        longPress("swatch:RED")
        rule.onNodeWithTag("sticker:9").performClick()
        rule.waitForIdle()
        assertEquals(1, ticks)
        rule.onNodeWithTag("review:close").performScrollTo().performClick()
        rule.onNodeWithTag("review:discard").assertDoesNotExist()
        assertTrue(closed)
    }

    @Test fun `painting the paused selected sticker itself moves the selection on as a plain paint does`() {
        launch()
        longPress("swatch:WHITE")
        rule.onNodeWithTag("sticker:7").performClick()
        rule.waitForIdle()
        assertEquals(Color.WHITE, review.stickers[7])
        assertEquals(20, review.selected)
        tapToStop("swatch:WHITE")
        rule.onNodeWithTag("sticker:20").assertIsSelected()
        rule.onNodeWithTag("review:selected").assertTextEquals("Selected: Front face, position 3, needs a color")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun `in compact paint mode painting the paused selected sticker keeps the shown face`() {
        launch()
        longPress("swatch:WHITE")
        rule.onNodeWithTag("sticker:7").performClick()
        rule.waitForIdle()
        assertEquals(Color.WHITE, review.stickers[7])
        assertEquals(20, review.selected)
        // The selection moved on to the Front face, but the shown face stays the Up face while painting.
        rule.onNodeWithTag("editor:face:0").assertIsSelected()
        rule.onAllNodesWithTag("sticker:7").assertCountEquals(1)
        rule.onAllNodesWithTag("sticker:20").assertCountEquals(0)
    }

    @Test fun `with haptics off a paint-mode tap gives no tick`() {
        launch(hapticsOn = false)
        longPress("swatch:RED", resetTicks = false)
        rule.onNodeWithTag("sticker:0").performClick()
        rule.waitForIdle()
        assertEquals(Color.RED, review.stickers[0])
        assertEquals(0, ticks)
    }

    @Test fun `the announcer speaks each event for a moment, then leaves the live region`() {
        launch()
        val announcer = { rule.onNodeWithTag("paint:announce", useUnmergedTree = true).fetchSemanticsNode().config }
        assertNull(announcer().getOrNull(SemanticsProperties.ContentDescription))
        rule.mainClock.autoAdvance = false
        rule.onNodeWithTag("swatch:RED").performScrollTo().performTouchInput { longClick() }
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf("Painting red"), announcer()[SemanticsProperties.ContentDescription])
        assertEquals(LiveRegionMode.Polite, announcer()[SemanticsProperties.LiveRegion])
        rule.mainClock.advanceTimeBy(2_000)
        assertNull(announcer().getOrNull(SemanticsProperties.ContentDescription))
        assertNull(announcer().getOrNull(SemanticsProperties.LiveRegion))
        rule.onNodeWithTag("swatch:RED").performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(100)
        assertEquals(listOf("Painting off"), announcer()[SemanticsProperties.ContentDescription])
        rule.mainClock.autoAdvance = true
    }

    @Test fun `paint mode on a scan with evidence drops the painted Labs and focuses the counts line`() {
        // R's sticker 9 is unread and sticker 8 measures off: painting 9 white leaves whites over by one, led by 8.
        val colors =
            CubeState.SOLVED
                .toFacelets()
                .colors
                .toMutableList()
                .also { it[9] = Color.WHITE }
        review =
            ScanReview.from(
                ScanResult.Full(
                    Facelets(colors),
                    List(54) { if (it == 9) StickerConfidence.UNCERTAIN else StickerConfidence.CONFIDENT },
                    colors.mapIndexed { index, color -> if (index == 8) Lab(55.0, 50.0, 40.0) else labs.getValue(color) },
                ),
                CalibrationCenters(labs),
            )
        launch()
        longPress("swatch:WHITE")
        rule.onNodeWithTag("sticker:9").performClick()
        rule.waitForIdle()
        assertTrue(review.blanks.isEmpty())
        assertNull(review.evidence?.labs?.get(9))
        val counts = review.problems.indexOfFirst { it.reason.key == "msg.validation.wrong-color-counts" }
        assertTrue(counts >= 0)
        rule.onNodeWithTag("review:problem:$counts").performScrollTo().assertIsSelected()
        // Painting the suspect 8 drops its Lab too, so no suggestion names it any more.
        assertTrue(review.suspects.any { it.index == 8 })
        rule.onNodeWithTag("sticker:8").performClick()
        rule.waitForIdle()
        assertNull(review.evidence?.labs?.get(8))
        assertTrue(review.suspects.none { it.index == 8 })
        tapToStop("swatch:WHITE")
        rule.onNodeWithTag("sticker:8").performClick()
        rule.onNodeWithTag("review:suggestion").assertDoesNotExist()
    }

    /** The glyph's font size in dp (its line height equals it). */
    private fun glyphSize(tag: String): Float {
        val node = rule.onNodeWithTag(tag, useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val density = node.fetchSemanticsNode().layoutInfo.density
        return with(density) {
            layouts
                .single()
                .layoutInput.style.fontSize
                .toDp()
                .value
        }
    }
}

/** Per-channel tolerance (about 8/255) between a label's darkest-or-lightest pixel and its ink token. */
private const val INK_TOLERANCE = 0.03f

/** The selected ring: 5dp in all (3dp accent dashes edged by 1dp cubie-body), 8dp dashes. */
private val DASHED_ACCENT_RING = SelectedRing(LightTokens.accent, 5.dp, 8.dp)
