package dev.cubentia.app.ui.editor

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.appearance.StickerAppearance
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Facelets
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The editor's cue-ring and tab-dot colors read back from drawn pixels (GH #502): the update-cue dot's 1.5dp ring is the
 * sticker's glyph ink on every fill, and a face tab's warning dot is `sticker-highlight` (never red) in both themes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w900dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ManualCubeEditorColorPixelTest {
    @get:Rule val rule = createComposeRule()

    private val facelets = CubeState.SOLVED.toFacelets()

    @Test
    fun `the update-cue ring is drawn in each sticker color's glyph ink`() {
        var density = 0f
        var cue by mutableStateOf<StickerCue?>(null)
        rule.setContent {
            density = LocalDensity.current.density
            CubentiaTheme {
                StickerReviewNet(
                    facelets = facelets,
                    style = RenderStyle(colorBlindGlyphs = false),
                    selected = null,
                    invalid = emptySet(),
                    onStickerClick = {},
                    modifier = Modifier.size(600.dp),
                    cue = cue,
                )
            }
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        // One sticker on each face, so each of the six colors carries the cue once.
        listOf(0, 9, 18, 27, 36, 45).forEachIndexed { serial, index ->
            cue = StickerCue(index, serial + 1)
            val tag = "sticker:$index:cue"
            var frames = 0
            while (rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                assertTrue("$tag shows", frames++ < MAX_FRAMES)
                rule.mainClock.advanceTimeByFrame()
            }
            val net = rule.onNodeWithTag("reviewNet")
            val origin = net.fetchSemanticsNode().boundsInRoot
            val dot =
                rule
                    .onNodeWithTag(tag, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .translate(-origin.left, -origin.top)
            val pixels = net.captureToImage().toPixelMap()
            val x = dot.center.x.toInt()
            val y = dot.center.y.toInt()
            val inset = RING_SAMPLE_DP * density
            val ink = Color(StickerAppearance.of(facelets.colors[index]).glyphInk)
            listOf(
                x to (dot.top + inset).toInt(),
                x to (dot.bottom - inset).toInt(),
                (dot.left + inset).toInt() to y,
                (dot.right - inset).toInt() to y,
            ).forEach { (px, py) -> pixels.assertColor("${facelets.colors[index]} ring", px, py, ink) }
        }
    }

    @Test
    fun `a face tab's warning dot is drawn in sticker-highlight in light theme`() = assertTabDot(dark = false)

    @Test
    fun `a face tab's warning dot is drawn in sticker-highlight in dark theme`() = assertTabDot(dark = true)

    private fun assertTabDot(dark: Boolean) {
        val strings =
            ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)
        // The UF edge's Up sticker is overwritten with Front's green: a green/green edge (and wrong counts), so the Up and
        // Front tabs carry the dot.
        val entry = Facelets(facelets.colors.toMutableList().also { it[7] = facelets.colors[19] })
        rule.setContent {
            CubentiaTheme(darkTheme = dark) { ManualCubeEditor(strings = strings, onAccept = {}, initial = entry) }
        }
        rule.onNodeWithTag("editor:face:0").performScrollTo()
        listOf(0, 2).forEach { face ->
            val pixels =
                rule.onNodeWithTag("editor:face:$face:dot", useUnmergedTree = true).captureToImage().toPixelMap()
            val x = pixels.width / 2
            val y = pixels.height / 2
            val reach = pixels.width / 4
            listOf(x to y, x - reach to y, x + reach to y, x to y - reach, x to y + reach).forEach { (px, py) ->
                pixels.assertColor("face $face dot", px, py, CubeTokens.stickerHighlight)
            }
        }
    }

    private fun PixelMap.assertColor(
        what: String,
        x: Int,
        y: Int,
        expected: Color,
    ) {
        val actual = this[x, y]
        val off = maxOf(abs(actual.red - expected.red), abs(actual.green - expected.green), abs(actual.blue - expected.blue))
        assertTrue("$what at ($x, $y): expected $expected, drew $actual", off <= TOLERANCE)
    }

    private companion object {
        /** The middle of the 1.5dp ring. */
        const val RING_SAMPLE_DP = 0.75f
        const val MAX_FRAMES = 10
        const val TOLERANCE = 3f / 255f
    }
}
