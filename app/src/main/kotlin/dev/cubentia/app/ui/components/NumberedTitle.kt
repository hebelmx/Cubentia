package dev.cubentia.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.max

/**
 * A number and a name ([content], in that order). The number sits beside the name, centred, while the name's longest
 * word fits in the room left; otherwise it moves above, so large text in a very narrow window never breaks the name
 * inside a word (GH #558). Give the name [wholeWords].
 */
@Composable
internal fun NumberedTitle(
    spacing: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier, remember(spacing) { NumberedTitlePolicy(spacing) })
}

private class NumberedTitlePolicy(
    private val spacing: Dp,
) : MeasurePolicy {
    override fun MeasureScope.measure(
        measurables: List<Measurable>,
        constraints: Constraints,
    ): MeasureResult {
        val (number, name) = measurables
        val gap = spacing.roundToPx()
        val head = number.measure(Constraints(maxWidth = constraints.maxWidth))
        val room = (constraints.maxWidth - head.width - gap).coerceAtLeast(0)
        val beside = name.minIntrinsicWidth(Constraints.Infinity) <= room
        val nameRoom = if (beside) room else constraints.maxWidth
        val text = name.measure(Constraints(maxWidth = nameRoom))
        val width = (if (beside) head.width + gap + text.width else max(head.width, text.width)).coerceAtLeast(constraints.minWidth)
        val height = if (beside) max(head.height, text.height) else head.height + text.height
        return layout(width, height) {
            head.placeRelative(0, if (beside) (height - head.height) / 2 else 0)
            if (beside) text.placeRelative(head.width + gap, (height - text.height) / 2) else text.placeRelative(0, head.height)
        }
    }

    /** The room that keeps the number beside the name, so a trailing item gives way first. */
    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurables: List<IntrinsicMeasurable>,
        height: Int,
    ): Int = measurables[0].maxIntrinsicWidth(height) + spacing.roundToPx() + measurables[1].minIntrinsicWidth(height)
}
