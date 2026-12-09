package dev.cubentia.app.render

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import dev.cubentia.app.ui.theme.PlexSans
import dev.cubentia.domain.appearance.StickerAppearance
import kotlin.math.max
import kotlin.math.min

/** The gap around each sticker inside its cell, as a fraction of the cell. */
internal const val STICKER_GAP_FRACTION = 0.04f
private const val GLYPH_FRACTION = 0.55f
private const val MIN_GLYPH_DP = 16f

/**
 * The color-blind glyph of [appearance] (AD-17) for a sticker drawn in a [cell] with the
 * [STICKER_GAP_FRACTION] gap. Sized in dp so font scaling never shrinks it below legibility (≥ 16dp,
 * weight 600), but never larger than the sticker, so it cannot spill onto its neighbours.
 *
 * Decorative only (GH #507): its semantics are cleared, so TalkBack never reads the letter or merges it into a
 * parent's description; the sticker or swatch says its colour itself. A [modifier] may still add a test tag, and the
 * text layout stays exposed (TalkBack does not read it) so overflow checks still see the glyph.
 */
@Composable
internal fun StickerGlyph(
    appearance: StickerAppearance,
    cell: Dp,
    modifier: Modifier = Modifier,
    maxSize: Dp = Dp.Unspecified,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val layout = remember { arrayOfNulls<TextLayoutResult>(1) }
    // Remembered, so a recomposition does not hand the node new semantics or a new layout callback.
    val silent =
        remember(layout) { Modifier.clearAndSetSemantics { getTextLayoutResult { results -> layout[0]?.let(results::add) == true } } }
    val record: (TextLayoutResult) -> Unit =
        remember(onTextLayout) {
            {
                layout[0] = it
                onTextLayout(it)
            }
        }
    StickerLabel(appearance.glyph.toString(), Color(appearance.glyphInk), cell, modifier.then(silent), maxSize, record)
}

/** A [maxSize] (the room left beside a problem tag) caps the size further, below the floor only when the room is smaller. */
@Composable
internal fun StickerLabel(
    text: String,
    color: Color,
    cell: Dp,
    modifier: Modifier = Modifier,
    maxSize: Dp = Dp.Unspecified,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val inner = cell.value * (1f - 2f * STICKER_GAP_FRACTION)
    val room = if (maxSize.isSpecified) min(inner, maxSize.value) else inner
    val glyphDp = min(max(MIN_GLYPH_DP, cell.value * GLYPH_FRACTION), room)
    // dp → sp through the density, so a nonlinear font scale cannot resize it either.
    val fontSize = with(LocalDensity.current) { glyphDp.dp.toSp() }
    Text(
        text = text,
        color = color,
        modifier = modifier,
        fontFamily = PlexSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = fontSize,
        lineHeight = fontSize,
        softWrap = false,
        onTextLayout = onTextLayout,
    )
}
