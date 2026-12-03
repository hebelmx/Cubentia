package dev.cubentia.app.ui.editor

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.appearance.StickerAppearance
import dev.cubentia.domain.cube.CubeState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * The invalid-piece outline read back from drawn pixels (#504): a 3dp `sticker-highlight` ring (never red, by the
 * cube-highlight rule) with a 1dp `cubie-body` inner stroke on invalid stickers only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w900dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickerReviewNetOutlinePixelTest {
    @get:Rule val rule = createComposeRule()

    private val facelets = CubeState.SOLVED.toFacelets()

    /** One sticker on each face, so the ring is checked on all six fills. */
    private val invalid = setOf(8, 9, 20, 29, 38, 47)

    @Test fun `only invalid stickers draw the outline ring in light theme`() = assertRings(dark = false)

    @Test fun `only invalid stickers draw the outline ring in dark theme`() = assertRings(dark = true)

    private fun assertRings(dark: Boolean) {
        var density = 0f
        rule.setContent {
            density = LocalDensity.current.density
            CubentiaTheme(darkTheme = dark) {
                StickerReviewNet(
                    facelets = facelets,
                    style = RenderStyle(colorBlindGlyphs = false),
                    selected = null,
                    invalid = invalid,
                    onStickerClick = {},
                    modifier = Modifier.size(600.dp),
                    // Not clickable, so each sticker node's bounds are the drawn sticker, without its gap padding.
                    editable = { false },
                )
            }
        }
        rule.waitForIdle()
        val net = rule.onNodeWithTag("reviewNet")
        val origin = net.fetchSemanticsNode().boundsInRoot
        val pixels = net.captureToImage().toPixelMap()
        for (index in 0 until facelets.colors.size) {
            val bounds =
                rule
                    .onNodeWithTag("sticker:$index")
                    .fetchSemanticsNode()
                    .boundsInRoot
                    .translate(-origin.left, -origin.top)
            val fill = Color(StickerAppearance.of(facelets.colors[index]).fill)

            /** The pixels [inset] dp inside the middle of each of the sticker's four edges. */
            fun edges(inset: Float): List<Pair<Int, Int>> {
                val d = inset * density
                val x = bounds.center.x.toInt()
                val y = bounds.center.y.toInt()
                return listOf(
                    x to (bounds.top + d).toInt(),
                    x to (bounds.bottom - d).toInt(),
                    (bounds.left + d).toInt() to y,
                    (bounds.right - d).toInt() to y,
                )
            }
            val outlined = index in invalid
            RING_SAMPLES_DP.forEach { pixels.assertColor(index, edges(it), if (outlined) CubeTokens.stickerHighlight else fill) }
            pixels.assertColor(index, edges(INNER_SAMPLE_DP), if (outlined) CubeTokens.cubieBody else fill)
            pixels.assertColor(index, edges(FILL_SAMPLE_DP), fill)
        }
    }

    private fun PixelMap.assertColor(
        sticker: Int,
        points: List<Pair<Int, Int>>,
        expected: Color,
    ) = points.forEach { (x, y) ->
        val actual = this[x, y]
        val off = maxOf(abs(actual.red - expected.red), abs(actual.green - expected.green), abs(actual.blue - expected.blue))
        assertTrue("sticker $sticker at ($x, $y): expected $expected, drew $actual", off <= TOLERANCE)
    }

    private companion object {
        /** Samples across the 3dp ring, clear of its anti-aliased edges. */
        val RING_SAMPLES_DP = listOf(0.7f, 1.5f, 2.3f)
        const val INNER_SAMPLE_DP = 3.5f
        const val FILL_SAMPLE_DP = 6f
        const val TOLERANCE = 3f / 255f
    }
}
