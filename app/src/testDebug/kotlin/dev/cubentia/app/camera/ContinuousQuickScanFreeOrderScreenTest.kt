package dev.cubentia.app.camera

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalRenderStyle
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.DarkTokens
import dev.cubentia.domain.appearance.StickerAppearance
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.roundToInt
import dev.cubentia.domain.cube.Color as CubeColor

/**
 * Story 10.40: the Quick Scan screen for a free-order scan: six side tiles in the net's place, "Sides seen: N/6", the
 * new cues and no *Review and Correct*. A mapper state shows the screen of Story 10.32, whose own tests are unchanged.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContinuousQuickScanFreeOrderScreenTest {
    @get:Rule val rule = createComposeRule()
    private val strings = ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)
    private val glyphs = mutableStateOf(false)
    private val state = mutableStateOf(ContinuousQuickScanFlow(freeOrder = true))
    private val taps = mutableListOf<String>()

    private fun show(flow: ContinuousQuickScanFlow = state.value) {
        state.value = flow
        rule.setContent {
            CompositionLocalProvider(LocalRenderStyle provides RenderStyle(colorBlindGlyphs = glyphs.value)) {
                CubentiaTheme {
                    GuidedScanScreen(
                        GuidedScanPhase.Continuous,
                        strings,
                        GuidedScanActions(
                            onReset = { taps += "reset" },
                            onFaceByFace = { taps += "guided" },
                            onEnterColors = { taps += "editor" },
                            onReviewAndCorrect = { taps += "review" },
                        ),
                        continuous = state.value,
                    )
                }
            }
        }
    }

    private fun after(vararg frames: ContinuousFrame) =
        frames.foldIndexed(ContinuousQuickScanFlow(freeOrder = true)) { i, flow, frame ->
            flow.next(
                frame,
                i * 1000L,
            )
        }

    @Test fun aNewFreeOrderScanShowsSixEmptyTilesNoSideSeenAndBringIntoView() {
        show()
        rule.onNodeWithTag("quickScan:tiles").assertIsDisplayed()
        rule.onNodeWithTag("quickScan:net").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 0/6")
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Bring the cube into view.")
        for (tile in 0 until FREE_TILES) assertColor("tile $tile is empty", DarkTokens.surfaceStage, fill(tile, 4))
    }

    @Test fun sidesSeenFillTheirTilesAndTheCountAndCueFollowWithNoReviewAndCorrect() {
        show(after(testFreeFrame(1), testFreeFrame(2), testFreeFrame(4)))
        rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 4/6")
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Turn the cube to show every side (4 of 6 seen).")
        // TalkBack is told each count increase with the line's own words.
        rule.onNodeWithTag("quickScan:announcement").assertContentDescriptionEquals("Sides seen: 4/6")
        for (tile in 0 until 4) {
            val centre = CubeColor.entries[tile]
            assertColor("tile $tile centre", Color(StickerAppearance.of(centre).fill), fill(tile, 4))
            assertColor("tile $tile corner", Color(StickerAppearance.of(CubeColor.WHITE).fill), fill(tile, 0))
        }
        for (tile in 4 until FREE_TILES) assertColor("tile $tile is empty", DarkTokens.surfaceStage, fill(tile, 4))
        // *Review and Correct* keeps its place in the layout but is never offered; the other actions are as ever.
        rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
        rule.onNodeWithText("Review and Correct").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:reset").assertIsEnabled().performClick()
        rule.onNodeWithTag("quickScan:faceByFace").assertIsEnabled().performClick()
        rule.onNodeWithTag("scanEnterColors").assertIsEnabled().performClick()
        assertEquals(listOf("reset", "guided", "editor"), taps)
    }

    @Test fun theColourBlindGlyphIsDrawnOnSeenTilesOnlyWhenSwitchedOn() {
        show(after(testFreeFrame(2)))
        val seen = StickerAppearance.of(CubeColor.entries[1])
        val plain = middle(1, 4).map { it.toArgb() }.distinct()
        assertEquals("no glyph while switched off", listOf(fill(1, 4).toArgb()), plain)
        rule.runOnIdle { glyphs.value = true }
        val ink = Color(seen.glyphInk)
        assertTrue("glyph ink on a seen tile", middle(1, 4).any { close(it, ink) })
        assertEquals("no glyph on an empty tile", listOf(DarkTokens.surfaceStage.toArgb()), middle(5, 4).map { it.toArgb() }.distinct())
    }

    @Test fun theCueLineShowsEachFreeOrderCue() {
        show(after(testFreeFrame(6)))
        rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 6/6")
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Tilt the cube so two sides show at once.")
        rule.runOnIdle { state.value = state.value.next(testFreeFrame(6, glareShare = 0.8), 2000) }
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Tilt the cube away from the light.")
        rule.runOnIdle { state.value = state.value.next(testFreeFrame(6), ContinuousQuickScanFlow.STILL_UNSURE_MS + 1) }
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("Still not sure. Tap Reset, or scan face by face.")
        rule.runOnIdle { state.value = state.value.next(testFreeFrame(6, accepted = CubeState.SOLVED), 40_000) }
        rule.onNodeWithTag("quickScan:cue").assertTextEquals("All 54 stickers verified.")
        rule.onNodeWithTag("quickScan:reviewAndCorrect").assertDoesNotExist()
    }

    /** As with the mapper: a cue is announced once it has stood a while, and never right after a count increase. */
    @Test fun talkBackIsToldTheCueAndTheCompletion() {
        rule.mainClock.autoAdvance = false
        show(after(testFreeFrame(3)))
        val announcer = { rule.onNodeWithTag("quickScan:cueAnnouncement") }
        announcer().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        rule.mainClock.advanceTimeBy(CueAnnouncer.STABLE_MS + 100)
        announcer().assertContentDescriptionEquals("Turn the cube to show every side (3 of 6 seen).")
        rule.runOnIdle { state.value = state.value.next(testFreeFrame(6, accepted = CubeState.SOLVED), 9000) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithTag("quickScan:announcement").assertContentDescriptionEquals("Sides seen: 6/6")
        rule.mainClock.advanceTimeBy(CueAnnouncer.QUIET_AFTER_COUNT_MS)
        announcer().assertContentDescriptionEquals("All 54 stickers verified.")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun sideBySideTheTilesTakeTheNetsPlaceInThePanel() {
        show(after(testFreeFrame(3)))
        val panel = rule.onNodeWithTag("quickScan:panel").fetchSemanticsNode().boundsInRoot
        val tiles = rule.onNodeWithTag("quickScan:tiles").fetchSemanticsNode().boundsInRoot
        val count = rule.onNodeWithTag("quickScan:count").fetchSemanticsNode().boundsInRoot
        assertTrue(tiles.left >= panel.left && tiles.right <= panel.right && tiles.bottom <= count.top)
        rule.onNodeWithTag("quickScan:net").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides seen: 3/6")
        assertColor("first tile centre", Color(StickerAppearance.of(CubeColor.entries[0]).fill), fill(0, 4))
    }

    @Test fun aMapperStateStillShowsTheNetAndSidesMapped() {
        show(ContinuousQuickScanFlow(snapshot = testSnapshot(testHandoff(Face.entries.take(2)), ContinuousScanCue.TiltAdjacent)))
        rule.onNodeWithTag("quickScan:net").assertIsDisplayed()
        rule.onNodeWithTag("quickScan:tiles").assertDoesNotExist()
        rule.onNodeWithTag("quickScan:count").assertTextEquals("Sides mapped: 2/6")
    }

    @Test fun theTilesSitThreeByTwoOrSixInARowWhicheverGivesTheLargerCell() {
        // A wide, low slot (a phone in portrait): six in a row.
        assertEquals(6 to 387.dp / 20.5f, freeTileLayout(387.dp, 72.dp).let { it.first to it.second })
        // A squarer slot (the side panel): three by two, capped at the net's largest cell.
        assertEquals(3, freeTileLayout(300.dp, 160.dp).first)
        assertEquals(24.dp, freeTileLayout(600.dp, 400.dp).second)
        for ((w, h) in listOf(387 to 72, 300 to 160, 100 to 400, 600 to 40)) {
            val (columns, cell) = freeTileLayout(w.dp, h.dp)
            val rows = FREE_TILES / columns
            assertTrue("$w×$h wide", cell * (columns * 3.5f - 0.5f) <= w.dp + 0.01.dp)
            assertTrue("$w×$h high", cell * (rows * 3.5f - 0.5f) <= h.dp + 0.01.dp)
        }
    }

    /** The pixels of cell [index] of tile [tile], from the tiles as drawn (they clear their semantics, like the net). */
    private fun cell(
        tile: Int,
        index: Int,
    ): Triple<androidx.compose.ui.graphics.PixelMap, Pair<Float, Float>, Float> {
        rule.waitForIdle()
        val image = rule.onNodeWithTag("quickScan:tiles").captureToImage()
        val density = rule.density
        val (columns, cellDp) = with(density) { freeTileLayout(image.width.toDp(), image.height.toDp()) }
        val side = with(density) { cellDp.toPx() }
        assertTrue("tile cell too small: $side px", side >= with(density) { 8.dp.toPx() })
        val rows = FREE_TILES / columns
        val pitch = side * 3.5f
        val left = (image.width - (pitch * columns - side * 0.5f)) / 2 + pitch * (tile % columns) + side * (index % 3)
        val top = (image.height - (pitch * rows - side * 0.5f)) / 2 + pitch * (tile / columns) + side * (index / 3)
        return Triple(image.toPixelMap(), left to top, side)
    }

    /** Inside the sticker, clear of the glyph and the rounded corner. */
    private fun fill(
        tile: Int,
        index: Int,
    ): Color {
        val (pixels, origin, side) = cell(tile, index)
        return pixels[(origin.first + side * 0.5f).roundToInt(), (origin.second + side * 0.84f).roundToInt()]
    }

    private fun middle(
        tile: Int,
        index: Int,
    ): List<Color> {
        val (pixels, origin, side) = cell(tile, index)
        return (30..70).flatMap { x ->
            (30..70).map { y -> pixels[(origin.first + side * x / 100f).roundToInt(), (origin.second + side * y / 100f).roundToInt()] }
        }
    }

    private fun close(
        a: Color,
        b: Color,
    ) = abs(a.red - b.red) < TOLERANCE && abs(a.green - b.green) < TOLERANCE && abs(a.blue - b.blue) < TOLERANCE

    private fun assertColor(
        message: String,
        expected: Color,
        actual: Color,
    ) = assertTrue(
        "$message: expected ${expected.toArgb().toUInt().toString(16)}, got ${actual.toArgb().toUInt().toString(16)}",
        close(expected, actual),
    )

    private companion object {
        const val TOLERANCE = 0.02f
    }
}
