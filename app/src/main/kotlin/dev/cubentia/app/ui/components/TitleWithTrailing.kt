package dev.cubentia.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * A title with an optional trailing item. The item sits beside the title, vertically centred, while the
 * title's longest word (its min intrinsic width) fits in the room left; otherwise it moves below, so large
 * text never breaks a title inside a word (GH #494). The title gets all the width that is left to it.
 */
@Composable
internal fun TitleWithTrailing(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
    trailing: (@Composable () -> Unit)? = null,
) {
    Layout(
        content = {
            Box(propagateMinConstraints = true) { title() }
            if (trailing != null) Box { trailing() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = spacing.roundToPx()
        val loose = Constraints(maxWidth = width)
        val item = measurables.getOrNull(1)?.measure(loose)
        val room = if (item == null) width else width - gap - item.width
        val beside = item == null || measurables[0].minIntrinsicWidth(Constraints.Infinity) <= room
        val titleWidth = if (beside) room else width
        val head = measurables[0].measure(Constraints(minWidth = titleWidth, maxWidth = titleWidth))
        val content =
            when {
                item == null -> head.height
                beside -> max(head.height, item.height)
                else -> head.height + gap + item.height
            }
        val height = constraints.constrainHeight(content)
        layout(width, height) {
            if (beside) {
                head.placeRelative(0, (height - head.height) / 2)
                item?.placeRelative(titleWidth + gap, (height - item.height) / 2)
            } else {
                head.placeRelative(0, 0)
                item.placeRelative(0, head.height + gap)
            }
        }
    }
}

/**
 * Makes a title [Text]'s min intrinsic width cover its longest space-separated word in [style]. The text's
 * own value splits a compound such as "First-layer" at its hyphen, where the unhyphenated layout does not,
 * so [TitleWithTrailing] would leave the title less room than the compound needs.
 */
@Composable
internal fun Modifier.wholeWords(
    text: String,
    style: TextStyle,
): Modifier {
    val measurer = rememberTextMeasurer()
    val merged = LocalTextStyle.current.merge(style)
    val longest =
        remember(measurer, text, merged) {
            text.split(' ').maxOf { measurer.measure(it, merged, softWrap = false).size.width }
        }
    return then(MinIntrinsicWidthAtLeast(longest))
}

private data class MinIntrinsicWidthAtLeast(
    val width: Int,
) : LayoutModifier {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ): Int = max(width, measurable.minIntrinsicWidth(height))
}
