package dev.cubentia.app.render

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.cubentia.domain.appearance.StickerAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import dev.cubentia.domain.cube.Color as CubeColor

/** GH #507: the color-blind glyph is drawn only, wherever it sits; TalkBack reads the parent's own description. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class StickerGlyphSemanticsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `no glyph letter is exposed, alone or merged into a described parent`() {
        rule.setContent {
            Box {
                // A bare sticker (scan prompt swatch, 2D net, recognition diagram) and a merged, described one (editor swatch).
                Box(Modifier.size(48.dp).testTag("bare")) { StickerGlyph(StickerAppearance.of(CubeColor.WHITE), 48.dp) }
                Box(
                    Modifier
                        .size(48.dp)
                        .testTag("merged")
                        .semantics(mergeDescendants = true) { contentDescription = "Yellow" },
                ) {
                    StickerGlyph(StickerAppearance.of(CubeColor.YELLOW), 48.dp, Modifier.testTag("merged:glyph"))
                }
            }
        }
        CubeColor.entries.map { StickerAppearance.of(it).glyph.toString() }.forEach {
            rule.onAllNodesWithText(it, useUnmergedTree = true).assertCountEquals(0)
            rule.onAllNodesWithText(it, substring = true).assertCountEquals(0)
        }
        assertFalse(SemanticsProperties.Text in rule.onNodeWithTag("bare", useUnmergedTree = true).fetchSemanticsNode().config)
        val merged = rule.onNodeWithTag("merged").fetchSemanticsNode().config
        assertEquals(listOf("Yellow"), merged[SemanticsProperties.ContentDescription])
        assertFalse(SemanticsProperties.Text in merged)
        // The caller's tag survives, and the text layout stays reachable for overflow checks.
        val glyph = rule.onNodeWithTag("merged:glyph", useUnmergedTree = true).fetchSemanticsNode().config
        assertFalse(SemanticsProperties.Text in glyph)
        assertTrue(SemanticsActions.GetTextLayoutResult in glyph)
    }
}
