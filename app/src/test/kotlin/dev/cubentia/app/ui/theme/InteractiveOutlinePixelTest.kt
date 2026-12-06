package dev.cubentia.app.ui.theme

import android.app.Application
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.ui.editor.FaceSelector
import dev.cubentia.app.ui.editor.Swatch
import dev.cubentia.app.ui.freecube.MoveKeyBar
import dev.cubentia.app.ui.lesson.TeachingModeSwitcher
import dev.cubentia.app.ui.library.LibraryChip
import dev.cubentia.app.ui.solve.SolutionStyle
import dev.cubentia.app.ui.solve.SolutionStyleChips
import dev.cubentia.app.ui.solve.SolutionStyleState
import dev.cubentia.domain.content.ContentLoadResult
import dev.cubentia.domain.content.ContentLoader
import dev.cubentia.domain.content.ContentSource
import dev.cubentia.domain.tutor.TeachingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import dev.cubentia.domain.cube.Color as CubeColor

/** GH #558: the drawn control outlines read back from pixels; each is the 3:1 `ink-secondary`, not `hairline`. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InteractiveOutlinePixelTest {
    @get:Rule val rule = createComposeRule()

    private val strings = ContentStrings((ContentLoader.load(ContentSource.SHIPPED) as ContentLoadResult.Loaded).bundle.strings)

    @Test fun `a Move key outline is ink-secondary`() = assertOutline("moveKey:U") { MoveKeyBar(onMove = {}, onShowName = {}) }

    @Test fun `the Teaching Mode switcher outline is ink-secondary`() =
        assertOutline("lesson:modeSwitcher") { TeachingModeSwitcher(TeachingMode.entries, TeachingMode.GUIDE_ME, {}) }

    @Test fun `an unselected Solution style chip outline is ink-secondary`() =
        assertOutline("solutionStyle:TWO_LOOK") {
            SolutionStyleChips(
                SolutionStyleState(selected = SolutionStyle.BEGINNER),
                null,
                locked = false,
                strings = strings,
                onChoose = {},
            )
        }

    @Test fun `a Library filter chip outline is ink-secondary`() = assertOutline("chip") { LibraryChip("OLL", false, "chip", {}) }

    @Test fun `a secondary button outline is ink-secondary`() =
        assertOutline("button") {
            SecondaryButton(onClick = {}, modifier = Modifier.testTag("button")) {}
        }

    @Test fun `an unselected face tab outline is ink-secondary`() =
        assertOutline("editor:face:1") { FaceSelector(current = 0, withProblems = emptySet(), onSelect = {}) }

    @Test fun `an unlocked palette swatch outline is ink-secondary`() =
        assertOutline("swatch:WHITE") { Swatch(CubeColor.WHITE, RenderStyle(), onClick = {}) }

    @Test fun `a selected Library filter chip keeps the ink-secondary outline`() =
        assertOutline("chip") {
            LibraryChip("OLL", true, "chip", {})
        }

    @Test fun `a locked Solution style chip keeps the faint hairline`() =
        assertOutline("solutionStyle:TWO_LOOK", LightTokens.hairline) {
            SolutionStyleChips(SolutionStyleState(selected = SolutionStyle.BEGINNER), null, locked = true, strings = strings, onChoose = {})
        }

    /** The corner of an 8dp `md` radius is drawn where a pill would leave the page showing. */
    @Test fun `a secondary button has the md radius, not a pill`() {
        rule.setContent { CubentiaTheme(darkTheme = false) { SecondaryButton(onClick = {}, modifier = Modifier.testTag("button")) {} } }
        rule.waitForIdle()
        val pixels = rule.onNodeWithTag("button").captureToImage().toPixelMap()
        val density = rule.density.density
        // The visual button is 40dp tall, centred in its 48dp touch height; 9dp along its top edge is past an 8dp corner.
        val x = (9 * density).toInt()
        val top = ((pixels.height / density - 40f) / 2 * density).toInt()
        assertTrue((top - 1..top + EDGE_PX).any { pixels[x, it.coerceAtLeast(0)].near(LightTokens.inkSecondary) })
    }

    @Test fun `a secondary button's text is ink-primary`() {
        var content = Color.Unspecified
        rule.setContent {
            CubentiaTheme(darkTheme = false) { SecondaryButton(onClick = {}) { content = LocalContentColor.current } }
        }
        rule.waitForIdle()
        assertEquals(LightTokens.inkPrimary, content)
    }

    /** The middle of the node's left edge, or of the drawn chip inside it, holds an `ink-secondary` pixel. */
    private fun assertOutline(
        tag: String,
        expected: Color = LightTokens.inkSecondary,
        content: @Composable () -> Unit,
    ) {
        rule.setContent { CubentiaTheme(darkTheme = false) { content() } }
        rule.waitForIdle()
        val pixels = rule.onNodeWithTag(tag).captureToImage().toPixelMap()
        val row = pixels.height / 2
        assertTrue("$tag: no $expected outline at its left edge", (0 until EDGE_PX).any { pixels[it, row].near(expected) })
    }

    private fun Color.near(expected: Color) =
        maxOf(abs(red - expected.red), abs(green - expected.green), abs(blue - expected.blue)) <= 4f / 255f

    private companion object {
        const val EDGE_PX = 4
    }
}
