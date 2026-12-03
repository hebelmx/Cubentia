package dev.cubentia.app.camera

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalRenderStyle
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.DarkTokens
import dev.cubentia.domain.appearance.StickerAppearance
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.continuous.ContinuousScanCue
import dev.cubentia.domain.recognition.continuous.FaceSlot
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

/** Story 10.32, GH #497: what the live net draws per sticker. It clears its semantics, so the pixels are read. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ContinuousQuickScanNetDrawingTest {
    @get:Rule val rule = createComposeRule()
    private val strings = ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)
    private val conflicted = FaceSlot(Face.F, 0)
    private val glyphs = mutableStateOf(false)

    /** One drawn sticker: its pixels and the cell's top left corner and side in them. */
    private inner class Sticker(
        private val pixels: PixelMap,
        private val left: Float,
        private val top: Float,
        private val side: Float,
    ) {
        private fun at(
            x: Float,
            y: Float,
        ) = pixels[(left + x).roundToInt(), (top + y).roundToInt()]

        /** Inside the sticker, clear of the glyph, the rounded corner and the conflict outline. */
        val fill get() = at(side * 0.5f, side * 0.84f)

        /** The middle of the left edge, where only the conflict outline differs from the fill. */
        val edge get() = at(with(rule.density) { 1.5.dp.toPx() }, side * 0.5f)

        val middle: List<Color>
            get() =
                (30..70).flatMap { x -> (30..70).map { y -> at(side * x / 100f, side * y / 100f) } }
    }

    private fun draw(): (FaceSlot) -> Sticker {
        val handoff = testHandoff(listOf(Face.U, Face.F))
        val snapshot = testSnapshot(handoff, ContinuousScanCue.TiltAdjacent, conflicts = listOf(conflicted))
        val state = ContinuousQuickScanFlow(snapshot = snapshot)
        rule.setContent {
            CompositionLocalProvider(LocalRenderStyle provides RenderStyle(colorBlindGlyphs = glyphs.value)) {
                CubentiaTheme { GuidedScanScreen(GuidedScanPhase.Continuous, strings, GuidedScanActions(), continuous = state) }
            }
        }
        return ::sticker
    }

    private fun sticker(slot: FaceSlot): Sticker {
        rule.waitForIdle()
        val image = rule.onNodeWithTag("quickScan:net").captureToImage()
        val max = with(rule.density) { 24.dp.toPx() }
        val side = minOf(image.width / 12f, image.height / 9f, max)
        // Below this the outline would reach the fill sample.
        assertTrue("net cell too small: $side px", side >= with(rule.density) { 20.dp.toPx() })
        val (column, row) = NET_POSITION.getValue(slot.face)
        return Sticker(
            image.toPixelMap(),
            (image.width - side * 12) / 2 + side * (column * 3 + slot.cellIndex % 3),
            (image.height - side * 9) / 2 + side * (row * 3 + slot.cellIndex / 3),
            side,
        )
    }

    private fun assertColor(
        message: String,
        expected: Color,
        actual: Color,
    ) {
        val close =
            abs(expected.red - actual.red) < TOLERANCE &&
                abs(expected.green - actual.green) < TOLERANCE &&
                abs(expected.blue - actual.blue) < TOLERANCE
        assertTrue("$message: expected ${expected.toArgb().toUInt().toString(16)}, got ${actual.toArgb().toUInt().toString(16)}", close)
    }

    private fun appearance(color: CubeColor) = StickerAppearance.of(color)

    @Test fun readStickersAreFilledWithTheirColourAndUnreadOnesWithTheStage() {
        val sticker = draw()
        assertColor("F centre", Color(appearance(CubeColor.GREEN).fill), sticker(FaceSlot(Face.F, 4)).fill)
        assertColor("U centre", Color(appearance(CubeColor.WHITE).fill), sticker(FaceSlot(Face.U, 4)).fill)
        assertColor("R is unread", DarkTokens.surfaceStage, sticker(FaceSlot(Face.R, 4)).fill)
    }

    @Test fun theColourBlindGlyphIsDrawnOnReadStickersOnlyWhenSwitchedOn() {
        val sticker = draw()
        val green = appearance(CubeColor.GREEN)
        val read = FaceSlot(Face.F, 4)
        val unread = FaceSlot(Face.R, 4)
        val plain = sticker(read).middle.map { it.toArgb() }.distinct()
        assertEquals("no glyph while switched off", listOf(sticker(read).fill.toArgb()), plain)

        rule.runOnIdle { glyphs.value = true }
        val ink = Color(green.glyphInk)
        assertTrue(
            "glyph ink on a read sticker",
            sticker(read).middle.any {
                abs(it.red - ink.red) < TOLERANCE && abs(it.green - ink.green) < TOLERANCE && abs(it.blue - ink.blue) < TOLERANCE
            },
        )
        assertColor("the fill stays under the glyph", Color(green.fill), sticker(read).fill)
        assertEquals(
            "no glyph on an unread sticker",
            1,
            sticker(unread)
                .middle
                .map { it.toArgb() }
                .distinct()
                .size,
        )
    }

    @Test fun onlyAConflictedStickerIsOutlined() {
        val sticker = draw()
        val fill = Color(appearance(CubeColor.GREEN).fill)
        assertColor("outline of the conflicted sticker", CubeTokens.stickerHighlight, sticker(conflicted).edge)
        assertColor("the conflicted sticker keeps its fill", fill, sticker(conflicted).fill)
        assertColor("no outline beside it", fill, sticker(FaceSlot(Face.F, 4)).edge)
    }

    private companion object {
        const val TOLERANCE = 0.03f
    }
}
