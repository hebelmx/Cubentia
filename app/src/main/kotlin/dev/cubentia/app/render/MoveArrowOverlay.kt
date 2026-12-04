package dev.cubentia.app.render

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.cubentia.app.ui.theme.CubeTokens
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.input.MoveArrow
import dev.cubentia.domain.input.ScreenPoint
import dev.cubentia.domain.input.ViewPose
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The Move arrow's design sizes and colours, and the screen geometry of its arc, head and label. */
internal object MoveArrowGeometry {
    const val ARROW_IN_MILLIS = 200

    /**
     * Where the arrow's notation label of [label] size goes in a [stage]: beside the [tip], [gap]
     * away on the side toward the stage's center, vertically centered on it, then clamped so the
     * whole label stays inside the stage (pinned to its top-left when larger than the stage).
     */
    internal fun arrowLabelTopLeft(
        tip: Offset,
        label: IntSize,
        stage: Size,
        gap: Float,
    ): Offset {
        val x = if (tip.x > stage.width / 2) tip.x - gap - label.width else tip.x + gap
        val y = tip.y - label.height / 2f
        return Offset(
            x.coerceIn(0f, max(0f, stage.width - label.width)),
            y.coerceIn(0f, max(0f, stage.height - label.height)),
        )
    }

    /** Width of the Move arrow's sticker-highlight shaft (DESIGN.md, Move arrow). */
    internal val ARROW_STROKE: Dp = 4.dp

    /** Width of the cubie-body casing on each side of the shaft and around the arrowhead. */
    internal val ARROW_CASING: Dp = 1.5.dp

    /** Length of the filled arrowhead along the direction of travel. */
    internal val ARROWHEAD_LENGTH: Dp = 18.dp

    /** Half-width of the filled arrowhead at its base. */
    internal val ARROWHEAD_HALF_WIDTH: Dp = 9.dp

    /** Opacity of the whole ghost Move arrow while a drag preview is active. */
    internal const val GHOST_ARROW_ALPHA = 0.6f

    /** Opaque colours of the Move arrow: [fill] for the shaft and head, [casing] around them. */
    internal data class ArrowColors(
        val fill: Color,
        val casing: Color,
    )

    /** Sticker-highlight on a cubie-body casing; the ghost arrow fades the whole arrow instead. */
    internal fun arrowColors(): ArrowColors = ArrowColors(fill = CubeTokens.stickerHighlight, casing = CubeTokens.cubieBody)

    /**
     * Corners of a filled arrowhead with its apex on [tip], pointing along the unit [direction]:
     * the apex, then the two base corners [length] back and [halfWidth] either side.
     */
    internal fun arrowhead(
        tip: Offset,
        direction: Offset,
        length: Float,
        halfWidth: Float,
    ): List<Offset> {
        val base = tip - direction * length
        val side = Offset(-direction.y, direction.x) * halfWidth
        return listOf(tip, base + side, base - side)
    }

    /**
     * The drawn part of the arc [points] at animation [progress] (0..1): the points up to the
     * animated tip, then the tip interpolated along the next segment; the last point is the tip.
     */
    internal fun arrowCut(
        points: List<Offset>,
        progress: Float,
    ): List<Offset> {
        val position = progress * points.lastIndex
        val whole = position.toInt().coerceAtMost(points.lastIndex)
        val tip =
            if (whole == points.lastIndex) {
                points.last()
            } else {
                points[whole] + (points[whole + 1] - points[whole]) * (position - whole)
            }
        return points.subList(0, whole + 1).let { if (tip == it.last()) it else it + tip }
    }

    /** The point [distance] back from the last of [points], measured along the polyline, clamped at its first point. */
    internal fun pointBack(
        points: List<Offset>,
        distance: Float,
    ): Offset = trimBack(points, distance).last()

    /**
     * [points] cut to end [distance] back from their last point, measured along the polyline;
     * just the first point when the polyline is no longer than [distance].
     */
    internal fun trimBack(
        points: List<Offset>,
        distance: Float,
    ): List<Offset> {
        var remaining = distance
        for (i in points.lastIndex downTo 1) {
            val segment = points[i] - points[i - 1]
            val length = segment.getDistance()
            if (length > 0f && length >= remaining) {
                return points.subList(0, i) + (points[i] - segment * (max(0f, remaining) / length))
            }
            remaining -= length
        }
        return points.take(1)
    }

    /** Projected curvature (sagitta over chord) below which the drawn arc would read as a straight line. */
    internal const val MIN_ARC_CURVATURE = 0.05

    /** How far, in arc radii, a degenerate arc bows out of its turn plane at its middle. */
    private const val ARC_BOW = 0.35

    /**
     * Screen points of the teaching arc for [move] seen through [pose]; the last point is the tip.
     * When the camera lies in (or nearly in) the turn plane the projected arc collapses to a line,
     * so the arc is then bowed out of its plane, as that circle looks from just off the plane, which
     * keeps it a visible curve with the same start, end and direction of travel.
     */
    internal fun arrowPoints(
        move: Move,
        pose: ViewPose,
    ): List<Offset> {
        val arc = MoveArrow.arc(move, pose.eye)
        val plain = arc.map { pose.project(it) }
        if (curvature(plain) >= MIN_ARC_CURVATURE) return plain.map { Offset(it.x.toFloat(), it.y.toFloat()) }
        val middle = arc[arc.size / 2]
        val normal = (arc.first() - middle).cross(arc.last() - middle).normalized()
        // Bow the near middle away from the camera's side of the plane, as perspective would.
        val away = if ((pose.eye - middle).dot(normal) >= 0) -1.0 else 1.0
        return arc.mapIndexed { i, point ->
            val bow = sin(Math.PI * i / arc.lastIndex) * MoveArrow.ARROW_RADIUS * ARC_BOW * away
            pose.project(point + normal * bow).let { Offset(it.x.toFloat(), it.y.toFloat()) }
        }
    }

    /** Largest distance of [points] from the chord between their ends, over the chord's length. */
    internal fun curvature(points: List<ScreenPoint>): Double {
        val dx = points.last().x - points.first().x
        val dy = points.last().y - points.first().y
        val chord = sqrt(dx * dx + dy * dy)
        if (chord == 0.0) return 0.0
        return points.maxOf { abs((it.x - points.first().x) * dy - (it.y - points.first().y) * dx) } / (chord * chord)
    }
}

/**
 * Draws the Move arrow along [points], whose last point is the tip: a sticker-highlight shaft and
 * filled arrowhead, both cased in cubie-body. A [ghost] arrow is drawn opaque into one offscreen
 * layer faded to [MoveArrowGeometry.GHOST_ARROW_ALPHA], so overlapping paths never stack alpha.
 */
internal fun DrawScope.drawMoveArrow(
    points: List<Offset>,
    ghost: Boolean,
) {
    if (points.size < 2) return
    val colors = MoveArrowGeometry.arrowColors()
    val stroke = MoveArrowGeometry.ARROW_STROKE.toPx()
    val casing = MoveArrowGeometry.ARROW_CASING.toPx()
    val headLength = MoveArrowGeometry.ARROWHEAD_LENGTH.toPx()
    val tip = points.last()
    // Head direction: the chord over the head's own arc length, else the last non-zero segment.
    val direction =
        (tip - MoveArrowGeometry.pointBack(points, headLength)).takeIf { it.getDistance() > 0f }
            ?: points.zipWithNext().lastOrNull { (a, b) -> b != a }?.let { (a, b) -> b - a }
    val unit = direction?.let { it / it.getDistance() }
    val head =
        unit?.let {
            val corners = MoveArrowGeometry.arrowhead(tip, it, headLength, MoveArrowGeometry.ARROWHEAD_HALF_WIDTH.toPx())
            Path().apply {
                moveTo(corners[0].x, corners[0].y)
                lineTo(corners[1].x, corners[1].y)
                lineTo(corners[2].x, corners[2].y)
                close()
            }
        }
    // The shaft ends inside the head, where the head is wider than the cased shaft, so the head
    // covers its end: no seam at the base and nothing past the narrow apex. The end sits on the
    // head's axis so a tightly curved arc cannot sag it out of the head's side.
    val trimmed = MoveArrowGeometry.trimBack(points, headLength / 2)
    val shaftPoints =
        if (unit != null && trimmed.size >= 2) trimmed.dropLast(1) + (tip - unit * (headLength / 2)) else trimmed
    val shaft =
        if (shaftPoints.size < 2) {
            null
        } else {
            Path().apply {
                moveTo(shaftPoints.first().x, shaftPoints.first().y)
                for (i in 1..shaftPoints.lastIndex) lineTo(shaftPoints[i].x, shaftPoints[i].y)
            }
        }
    val canvas = drawContext.canvas
    if (ghost) {
        val reach = headLength + casing
        val bounds =
            Rect(
                min(0f, points.minOf { it.x } - reach),
                min(0f, points.minOf { it.y } - reach),
                max(size.width, points.maxOf { it.x } + reach),
                max(size.height, points.maxOf { it.y } + reach),
            )
        canvas.saveLayer(bounds, Paint().apply { alpha = MoveArrowGeometry.GHOST_ARROW_ALPHA })
    }
    try {
        shaft?.let { drawPath(it, colors.casing, style = Stroke(stroke + 2 * casing)) }
        head?.let { drawPath(it, colors.casing, style = Stroke(2 * casing, join = StrokeJoin.Round)) }
        shaft?.let { drawPath(it, colors.fill, style = Stroke(stroke)) }
        head?.let { drawPath(it, colors.fill) }
    } finally {
        if (ghost) canvas.restore()
    }
}

/**
 * How far (0..1) the teaching [arrow] has drawn in: it runs from 0 again for each new [arrow], and is
 * 1 at once under [reduceMotion].
 */
@Composable
internal fun rememberArrowProgress(
    arrow: Move?,
    reduceMotion: Boolean,
): State<Float> {
    val progress = remember(arrow, reduceMotion) { mutableFloatStateOf(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(arrow, reduceMotion) {
        if (arrow != null &&
            !reduceMotion
        ) {
            animate(0f, 1f, animationSpec = tween(MoveArrowGeometry.ARROW_IN_MILLIS, easing = LinearEasing)) { value, _ ->
                progress.floatValue = value
            }
        }
    }
    return progress
}

/**
 * The Move arrow over the cube stage: the arc of [move] seen through [pose], drawn as far as
 * [progress] (0..1), with its notation label beside [labelAnchor] of the animated tip. A [ghost]
 * arrow (a drag preview) is faded, label included. [pose] and [labelAnchor] are read in the draw
 * phase only.
 */
@Composable
internal fun BoxScope.MoveArrowOverlay(
    move: Move,
    progress: Float,
    ghost: Boolean,
    pose: (Int, Int) -> ViewPose,
    labelAnchor: (tip: Offset) -> Offset,
) {
    val labelColor = MoveArrowGeometry.arrowColors().fill.copy(alpha = if (ghost) MoveArrowGeometry.GHOST_ARROW_ALPHA else 1f)
    val measurer = rememberTextMeasurer()
    val label =
        measurer.measure(
            Notation.format(move),
            CubentiaTheme.textStyles.notation.copy(color = labelColor),
        )
    Canvas(Modifier.matchParentSize()) {
        val points = MoveArrowGeometry.arrowPoints(move, pose(size.width.toInt(), size.height.toInt()))
        val cut = MoveArrowGeometry.arrowCut(points, progress)
        val tip = cut.last()
        if (progress > 0f) {
            drawMoveArrow(cut, ghost = ghost)
            drawText(
                label,
                topLeft = MoveArrowGeometry.arrowLabelTopLeft(labelAnchor(tip), label.size, size, 8.dp.toPx()),
            )
        }
    }
}
