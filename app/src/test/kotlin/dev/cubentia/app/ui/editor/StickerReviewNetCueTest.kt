package dev.cubentia.app.ui.editor

import android.app.Application
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.cube.CubeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The update cue and the color-blind glyph of a review net sticker (12.18 pass 3). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w900dp-h891dp")
class StickerReviewNetCueTest {
    @get:Rule val rule = createComposeRule()

    private var cue by mutableStateOf<StickerCue?>(null)

    private fun show(style: RenderStyle = RenderStyle()) {
        rule.setContent {
            CubentiaTheme {
                StickerReviewNet(
                    facelets = CubeState.SOLVED.toFacelets(),
                    style = style,
                    selected = null,
                    invalid = emptySet(),
                    onStickerClick = {},
                    editable = { it != CENTRE },
                    cue = cue,
                    modifier = Modifier.size(600.dp),
                )
            }
        }
    }

    private fun checks() = rule.onAllNodesWithTag("sticker:0:cue", useUnmergedTree = true).fetchSemanticsNodes().size

    @Test fun `a cue cleared mid-fade leaves no half-faded check`() {
        show()
        rule.mainClock.autoAdvance = false
        rule.runOnIdle { cue = StickerCue(0, 1) }
        var frames = 0
        while (checks() == 0 && frames++ < 20) rule.mainClock.advanceTimeByFrame()
        assertEquals(1, checks())

        rule.runOnIdle { cue = null }
        // Well past the fade: without the reset the cancelled check would stay for good.
        rule.mainClock.advanceTimeBy(2_000)

        assertEquals(0, checks())
    }

    @Test fun `a color-blind glyph is drawn but never spoken, on the centre too`() {
        show(RenderStyle(colorBlindGlyphs = true))
        listOf(0, CENTRE).forEach { index ->
            val glyph = rule.onNodeWithTag("sticker:$index:glyph", useUnmergedTree = true).fetchSemanticsNode()
            assertFalse(SemanticsProperties.Text in glyph.config)
            val sticker = rule.onNodeWithTag("sticker:$index", useUnmergedTree = true).fetchSemanticsNode()
            val description = sticker.config[SemanticsProperties.ContentDescription].single()
            assertEquals("White sticker, up face, position ${index + 1}", description)
        }
    }

    private companion object {
        const val CENTRE = 4
    }
}
