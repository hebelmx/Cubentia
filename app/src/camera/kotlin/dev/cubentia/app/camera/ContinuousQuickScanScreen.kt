package dev.cubentia.app.camera

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalHaptics
import dev.cubentia.app.preferences.LocalRenderStyle
import dev.cubentia.app.render.StickerGlyph
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.DarkTokens
import dev.cubentia.app.ui.theme.SecondaryButton
import dev.cubentia.domain.appearance.StickerAppearance
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.recognition.continuous.ContinuousScanSnapshot
import dev.cubentia.domain.recognition.continuous.FaceSlot
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import dev.cubentia.domain.text.Text as ContentText

/** GH #409: the debug overlay's detector peaks (filled dots sized by score); distinct from the outline highlight. */
internal val DEBUG_PEAK_COLOR = Color(0xFF00E5FF)

/** GH #409: the debug overlay's lattice cells (inlier filled, no peak a ring). */
internal val DEBUG_LATTICE_COLOR = Color(0xFFFFEA00)

/** Below this height (the compact window height class, AD-17) the two-pane panel pairs *Review and Correct* with *Enter colors instead*. */
private val SHORT_PANEL_HEIGHT = WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND.dp

@Composable
internal fun ContinuousQuickScanScreen(
    state: ContinuousQuickScanFlow,
    strings: ContentStrings,
    actions: GuidedScanActions,
    torch: Boolean?,
    preview: @Composable () -> Unit,
    /**
     * Story 10.34: the debug Quick Scan session recording's controls (Rec, indicator, notice, sheet), drawn inside the
     * camera area; null in every non-debuggable build, so no Rec node exists there.
     */
    sessionOverlay: (@Composable BoxScope.() -> Unit)? = null,
    /** Story 10.34: false during the session recording's baseline run (Reset, Scan face by face, Review and Correct, Enter colors instead). */
    actionsEnabled: Boolean = true,
) {
    val highlight = CubentiaTheme.tokens.stickerHighlight
    val camera: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.testTag("scanViewfinder")) {
            preview()
            // GH #415: outlines may reach past the visible preview; drawing stays inside the camera pane.
            Canvas(Modifier.fillMaxSize().clipToBounds()) {
                state.outlines.values.forEach { outline ->
                    val path = Path()
                    outline.corners.forEachIndexed { i, corner ->
                        val x = corner.x.toFloat() * size.width
                        val y = corner.y.toFloat() * size.height
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    drawPath(path, highlight, style = Stroke(2.dp.toPx()))
                }
                state.debugOverlay?.let { debug ->
                    // GH #409 (debug only): the fitted lattices, then the detector peaks over them.
                    val cell = 4.dp.toPx()
                    debug.lattices.forEach { lattice ->
                        lattice.centers.forEachIndexed { i, c ->
                            if (!c.x.inView() || !c.y.inView()) return@forEachIndexed
                            val at = Offset(c.x.toFloat() * size.width, c.y.toFloat() * size.height)
                            if (lattice.inliers.getOrElse(i) { false }) {
                                drawCircle(DEBUG_LATTICE_COLOR, cell, at)
                            } else {
                                drawCircle(DEBUG_LATTICE_COLOR, cell, at, style = Stroke(1.5.dp.toPx()))
                            }
                        }
                    }
                    debug.peaks.forEach { peak ->
                        if (!peak.viewX.inView() || !peak.viewY.inView()) return@forEach
                        val radius = (1.5f + 2.5f * peak.score.coerceIn(0f, 1f)).dp.toPx()
                        drawCircle(DEBUG_PEAK_COLOR, radius, Offset(peak.viewX.toFloat() * size.width, peak.viewY.toFloat() * size.height))
                    }
                }
            }
            state.debugOverlay?.let { debug ->
                // Numbers and fixed words only (AD-13); above the session recording's Rec control in the same corner.
                debug.counts?.let { counts ->
                    Text(
                        counts,
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 4.dp, bottom = 56.dp)
                            .background(Color.Black.copy(alpha = 0.6f))
                            .padding(horizontal = 4.dp)
                            .testTag("quickScan:debugCounts"),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                debug.thumbnail?.let { thumbnail -> ModelInputThumbnailView(thumbnail, Modifier.align(Alignment.BottomEnd).padding(4.dp)) }
            }
            SecondaryButton(
                actions.onClose,
                Modifier
                    .align(
                        Alignment.TopStart,
                    ).padding(4.dp)
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
                    .testTag("scanClose"),
            ) {
                Text(strings.resolve(ContentText("btn.scan.close")))
            }
            if (torch !=
                null
            ) {
                TorchButton(TorchControl(torch, strings, actions.onToggleTorch), Modifier.align(Alignment.TopEnd).padding(4.dp))
            }
            sessionOverlay?.invoke(this)
        }
    }
    // GH #499: what TalkBack is told of the cue line, paced (see [CueAnnouncer]); the line itself changes at once.
    var announcer by remember { mutableStateOf(CueAnnouncer()) }
    val cueText = state.cueText
    val sides = state.count
    val complete = state.snapshot is ContinuousScanSnapshot.Complete
    LaunchedEffect(cueText, sides, complete) {
        // Frame times follow the Compose clock, which tests drive.
        var now = withFrameMillis { it }
        announcer = announcer.observe(cueText, sides, complete, now)
        while (true) {
            val due = announcer.dueMs ?: break
            delay(due - now)
            now = withFrameMillis { it }
            announcer = announcer.at(now)
        }
    }
    // A portrait window (GH #415, PO 2026-11-28) reads cue, count, net, then the actions; side by side the panel keeps
    // net, count, cue. TalkBack follows the same top-to-bottom order.
    // GH #499: [PanelLook] is null for the normal look, and set only by a landscape panel too short for it.
    val styledCue: @Composable (PanelLook?) -> Unit = { look ->
        val spoken = announcer.announced?.let(strings::resolve)
        Box {
            Text(
                strings.resolve(state.cueText),
                Modifier.semantics { if (spoken != null) hideFromAccessibility() }.testTag("quickScan:cue"),
                style = look?.body ?: LocalTextStyle.current,
            )
            // GH #499: the paced cue node, taking no room of its own. A live region from the start, as the count's
            // announcer below is. Compose drops from the accessibility tree a node covered by one drawn above it, so until
            // there is a cue to say it is only a dot in the line's corner and the line is what TalkBack reads; once
            // described it covers the line and is read in its place.
            Spacer(
                Modifier
                    .then(if (spoken == null) Modifier.size(1.dp) else Modifier.matchParentSize())
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        if (spoken != null) contentDescription = spoken
                    }.testTag("quickScan:cueAnnouncement"),
            )
        }
    }
    val styledCount: @Composable (PanelLook?) -> Unit = { look ->
        Text(
            strings.resolve(ContinuousQuickScanFlow.countText(state.count)),
            Modifier.testTag("quickScan:count"),
            style = look?.body ?: LocalTextStyle.current,
        )
        // One node for the whole scan: TalkBack speaks a live region when a node it knows changes, and Compose sends
        // no such event for a node that was just added. Described only while it is the count shown: after the count
        // fell, a swipe never reads the old number.
        val label =
            state.announcement?.takeIf { it.count == state.count }?.let {
                strings.resolve(
                    ContinuousQuickScanFlow.countText(it.count),
                )
            }
        Spacer(
            Modifier
                .size(1.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    if (label != null) contentDescription = label
                }.testTag("quickScan:announcement"),
        )
    }
    val cue: @Composable () -> Unit = { styledCue(null) }
    val count: @Composable () -> Unit = { styledCount(null) }
    val label: @Composable (String, PanelLook?) -> Unit = { key, look ->
        Text(
            strings.resolve(ContentText(key)),
            style = look?.label ?: LocalTextStyle.current,
            textAlign = if (look == null) null else TextAlign.Center,
        )
    }
    val styledReset: @Composable (Modifier, PanelLook?) -> Unit = { place, look ->
        val padding = look?.padding
        if (state.snapshot?.twistDetected == true) {
            Button(
                actions.onReset,
                place.testTag("quickScan:reset"),
                enabled = actionsEnabled,
                shape = look?.shape ?: MaterialTheme.shapes.medium,
                contentPadding = padding ?: ButtonDefaults.ContentPadding,
            ) { label("btn.quick-scan.reset", look) }
        } else {
            SecondaryButton(
                actions.onReset,
                place.testTag("quickScan:reset"),
                enabled = actionsEnabled,
                shape = look?.shape ?: MaterialTheme.shapes.medium,
                contentPadding = padding ?: ButtonDefaults.ContentPadding,
            ) { label("btn.quick-scan.reset", look) }
        }
    }
    val styledFaceByFace: @Composable (Modifier, PanelLook?) -> Unit = { place, look ->
        SecondaryButton(
            actions.onFaceByFace,
            place.testTag("quickScan:faceByFace"),
            enabled = actionsEnabled,
            shape = look?.shape ?: MaterialTheme.shapes.medium,
            contentPadding = look?.padding ?: ButtonDefaults.ContentPadding,
        ) { label("btn.quick-scan.face-by-face", look) }
    }
    val resetButton: @Composable (Modifier) -> Unit = { styledReset(it, null) }
    val faceByFaceButton: @Composable (Modifier) -> Unit = { styledFaceByFace(it, null) }
    // *Review and Correct* (Q8): shown or gone at once, with no animation or announcement; never the emphasised
    // action. Hidden, it still takes its place (not drawn, not tappable, and no node for TalkBack), so no other
    // action moves under a finger when it appears or goes. On a short panel (a phone in landscape, or a portrait
    // window under 480 dp tall) it shares the last row, so the net keeps a readable cell.
    val offered = state.reviewAndCorrectOffered() && actionsEnabled
    val styledReview: @Composable (Modifier, PanelLook?) -> Unit = { place, look ->
        SecondaryButton(
            actions.onReviewAndCorrect,
            if (offered) place.testTag("quickScan:reviewAndCorrect") else place.alpha(0f).clearAndSetSemantics { },
            enabled = offered,
            shape = look?.shape ?: MaterialTheme.shapes.medium,
            contentPadding = look?.padding ?: ButtonDefaults.ContentPadding,
        ) { label("btn.quick-scan.review-and-correct", look) }
    }
    val reviewAndCorrect: @Composable (Modifier) -> Unit = { styledReview(it, null) }
    val actionRows: @Composable (Boolean) -> Unit = { short ->
        resetButton(Modifier.fillMaxWidth())
        faceByFaceButton(Modifier.fillMaxWidth())
        if (short) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The minimum touch height, which *Enter colors instead* beside it sets for itself too.
                reviewAndCorrect(Modifier.weight(1f).heightIn(min = 48.dp))
                Box(Modifier.weight(1f)) { EnterColorsButton(strings, actions.onEnterColors, enabled = actionsEnabled) }
            }
        } else {
            reviewAndCorrect(Modifier.fillMaxWidth())
            EnterColorsButton(strings, actions.onEnterColors, enabled = actionsEnabled)
        }
    }
    // GH #415: portrait or landscape is read from the window itself, before safe-area insets reduce the content area.
    val window = LocalWindowInfo.current.containerDpSize
    BoxWithConstraints(Modifier.fillMaxSize().testTag("quickScan:continuous")) {
        val short = maxHeight < SHORT_PANEL_HEIGHT
        // AD-17, GH #415: Quick Scan's own rule (not the Guided viewfinder's scanTwoPane): side by side only in landscape.
        if (quickScanSideBySide(window.width, window.height)) {
            Row(Modifier.fillMaxSize()) {
                camera(Modifier.weight(1f).fillMaxHeight())
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().testTag("quickScan:panel")) {
                    val arrangement = rememberSidePanelArrangement(strings, constraints.maxWidth, constraints.maxHeight, short)
                    val look = (arrangement as? SidePanelArrangement.Compact)?.look
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = if (look == null) PANEL_PADDING else COMPACT_PANEL_PADDING),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ContinuousNet(state, Modifier.weight(1f).fillMaxWidth())
                        styledCount(look)
                        styledCue(look)
                        when (arrangement) {
                            SidePanelArrangement.Normal -> {
                                actionRows(short)
                            }

                            is SidePanelArrangement.Compact -> {
                                ButtonPair(
                                    arrangement.resetWidth,
                                    { styledReset(it, look) },
                                    { styledFaceByFace(it, look) },
                                )
                                Spacer(Modifier.height(COMPACT_ROW_GAP))
                                ButtonPair(
                                    arrangement.reviewWidth,
                                    { styledReview(it, look) },
                                    { place ->
                                        EnterColorsButton(
                                            strings,
                                            actions.onEnterColors,
                                            place,
                                            enabled = actionsEnabled,
                                            look = look,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val preferred = quickScanCameraHeight(maxWidth, maxHeight)
            // GH #415 (PO 2026-11-28): the cue line keeps the height of the tallest cue it can show at this width and
            // font size, so the preview's height (and what the framing cue counts as visible) never depends on the
            // cue shown: a stationary cube never makes the cue oscillate.
            val cueMeasurer = rememberTextMeasurer()
            val cueStyle = LocalTextStyle.current
            val cueTexts = remember(strings) { ContinuousQuickScanFlow.allCueTexts().map(strings::resolve).distinct() }
            // GH #415 (SCP 2026-11-28 quickscan-square-window): the cue, count and actions are measured first; the
            // preview keeps its share only while a readable net still fits below it, else it gets wider (shallower),
            // down to the height that keeps *Close* and the torch at their touch size.
            Layout(
                contents =
                    listOf(
                        { camera(Modifier) },
                        { Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.TopCenter) { cue() } },
                        { Column(Modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) { count() } },
                        { ContinuousNet(state, Modifier.padding(horizontal = 12.dp)) },
                        {
                            StackedActions(
                                short,
                                Modifier.padding(horizontal = 12.dp),
                                resetButton,
                                faceByFaceButton,
                                { reviewAndCorrect(it.heightIn(min = 48.dp)) },
                                { Box(it) { EnterColorsButton(strings, actions.onEnterColors, enabled = actionsEnabled) } },
                            )
                        },
                    ),
                modifier = Modifier.fillMaxSize(),
            ) { (cameraPane, cuePane, countPane, net, actionPane), constraints ->
                val width = constraints.maxWidth
                val loose = Constraints(minWidth = width, maxWidth = width)
                val textWidth = (width - 24.dp.roundToPx()).coerceAtLeast(0)
                val cueHeight =
                    cueTexts.maxOfOrNull { cueMeasurer.measure(it, cueStyle, constraints = Constraints(maxWidth = textWidth)).size.height }
                        ?: 0
                val topPlaced =
                    cuePane.map { it.measure(Constraints(minWidth = width, maxWidth = width, minHeight = cueHeight)) } +
                        countPane.map { it.measure(loose) }
                val top = topPlaced.sumOf { it.height }
                // The actions get the height left below the cue, the count and the preview's least height; they keep
                // one per row while a readable net still fits too, else they pair up (the net may then shrink or go).
                val actionRoom = (constraints.maxHeight - top - STACKED_CAMERA_MIN_HEIGHT.roundToPx()).coerceAtLeast(0)
                val actionPlaced = actionPane.map { it.measure(loose.copy(maxHeight = actionRoom)) }
                val room = (constraints.maxHeight - top - actionPlaced.sumOf { it.height }).coerceAtLeast(0)
                val cameraHeight =
                    minOf(preferred.roundToPx(), maxOf(room - STACKED_NET_MIN_HEIGHT.roundToPx(), STACKED_CAMERA_MIN_HEIGHT.roundToPx()))
                val netHeight = (room - cameraHeight).coerceAtLeast(0)
                val cameraPlaced = cameraPane.map { it.measure(Constraints.fixed(width, cameraHeight)) }
                val netPlaced = net.map { it.measure(Constraints.fixed(width, netHeight)) }
                layout(width, constraints.maxHeight) {
                    var y = 0
                    (cameraPlaced + topPlaced + netPlaced + actionPlaced).forEach {
                        it.place(0, y)
                        y += it.height
                    }
                }
            }
        }
    }
}

/** GH #499: the smaller text and tighter buttons of a landscape panel too short for the normal look. */
internal data class PanelLook(
    val body: TextStyle,
    val label: TextStyle,
    val padding: PaddingValues = PaddingValues(horizontal = COMPACT_BUTTON_HORIZONTAL, vertical = COMPACT_BUTTON_VERTICAL),
    /** Not the pill: a label near a pill's rounded ends would cross its outline. */
    val shape: Shape,
)

/** GH #499: how the side-by-side panel sets its count, cue and actions. */
private sealed interface SidePanelArrangement {
    /** Reset, *Scan face by face* and the rest as in every window that has room for them. */
    data object Normal : SidePanelArrangement

    /**
     * Two rows of two: Reset ([resetWidth]) beside *Scan face by face*, *Review and Correct* ([reviewWidth]) beside
     * *Enter colors instead*, the right one of each taking the rest of the row.
     */
    data class Compact(
        val look: PanelLook,
        val resetWidth: Dp,
        val reviewWidth: Dp,
    ) : SidePanelArrangement
}

/**
 * GH #499: the arrangement of a [width]×[height] px side-by-side panel (a scan screen never scrolls): [Normal][SidePanelArrangement.Normal]
 * while the count, the tallest cue the line can ever show and the actions fit, else the compact one at the normal text
 * size, else the compact one in the next smaller text roles. It is chosen from the tallest cue and every action, offered
 * or not, so no button moves when the cue changes.
 */
@Composable
private fun rememberSidePanelArrangement(
    strings: ContentStrings,
    width: Int,
    height: Int,
    short: Boolean,
): SidePanelArrangement {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val base = LocalTextStyle.current
    val type = MaterialTheme.typography
    val shapes = MaterialTheme.shapes
    return remember(strings, width, height, short, measurer, density, base, type, shapes) {
        with(density) {
            val cues = ContinuousQuickScanFlow.allCueTexts().map(strings::resolve).distinct()
            val count = strings.resolve(ContinuousQuickScanFlow.countText(Face.entries.size))
            val (reset, faceByFace, review, enterColors) =
                listOf(
                    "btn.quick-scan.reset",
                    "btn.quick-scan.face-by-face",
                    "btn.quick-scan.review-and-correct",
                    "btn.scan.enter-colors-instead",
                ).map { strings.resolve(ContentText(it)) }

            fun textHeight(
                text: String,
                style: TextStyle,
                maxWidth: Int,
            ) = measurer.measure(text, style, constraints = Constraints(maxWidth = maxWidth.coerceAtLeast(0))).size.height

            fun head(
                body: TextStyle,
                maxWidth: Int,
            ) = textHeight(count, body, maxWidth) + 1.dp.roundToPx() + cues.maxOf { textHeight(it, body, maxWidth) }

            fun buttonHeight(
                text: String,
                style: TextStyle,
                buttonWidth: Int,
                horizontal: Dp,
                vertical: Dp,
            ) = maxOf(48.dp.roundToPx(), textHeight(text, style, buttonWidth - 2 * horizontal.roundToPx()) + 2 * vertical.roundToPx())

            val normalWidth = width - 2 * PANEL_PADDING.roundToPx()
            val half = (normalWidth - NORMAL_BUTTON_GAP.roundToPx()) / 2
            val normalLabel = base.merge(type.labelLarge)

            fun normal(
                text: String,
                buttonWidth: Int,
            ) = buttonHeight(text, normalLabel, buttonWidth, NORMAL_BUTTON_HORIZONTAL, NORMAL_BUTTON_VERTICAL)

            val lastRows =
                if (short) {
                    maxOf(normal(review, half), normal(enterColors, half))
                } else {
                    normal(review, normalWidth) + normal(enterColors, normalWidth)
                }
            if (head(base, normalWidth) + normal(reset, normalWidth) + normal(faceByFace, normalWidth) + lastRows <= height) {
                return@remember SidePanelArrangement.Normal
            }
            val compactWidth = width - 2 * COMPACT_PANEL_PADDING.roundToPx()
            val total = compactWidth - COMPACT_BUTTON_GAP.roundToPx()
            val looks =
                listOf(
                    PanelLook(base, base.merge(type.labelLarge), shape = shapes.medium),
                    PanelLook(base.merge(type.bodyMedium), base.merge(type.labelMedium), shape = shapes.medium),
                )

            /** The width of [left] in a row with [right] that gives the lowest row, nearest to equal halves, and that height. */
            fun split(
                left: String,
                right: String,
                style: TextStyle,
            ): Pair<Int, Int> {
                fun least(text: String) =
                    maxOf(
                        48.dp.roundToPx(),
                        text.split(' ').maxOf { measurer.measure(it, style).size.width } + 2 * COMPACT_BUTTON_HORIZONTAL.roundToPx() + 1,
                    )

                fun rowHeight(leftWidth: Int) =
                    maxOf(
                        buttonHeight(left, style, leftWidth, COMPACT_BUTTON_HORIZONTAL, COMPACT_BUTTON_VERTICAL),
                        buttonHeight(right, style, total - leftWidth, COMPACT_BUTTON_HORIZONTAL, COMPACT_BUTTON_VERTICAL),
                    )
                val from = least(left)
                val to = total - least(right)
                if (to < from) return total / 2 to rowHeight(total / 2)
                return (from..to step 2.dp.roundToPx().coerceAtLeast(1))
                    .map { it to rowHeight(it) }
                    .minWith(compareBy<Pair<Int, Int>> { it.second }.thenBy { kotlin.math.abs(it.first - total / 2) })
            }

            var chosen: SidePanelArrangement.Compact? = null
            for (look in looks) {
                val first = split(reset, faceByFace, look.label)
                val second = split(review, enterColors, look.label)
                chosen = SidePanelArrangement.Compact(look, first.first.toDp(), second.first.toDp())
                if (head(look.body, compactWidth) + first.second + COMPACT_ROW_GAP.roundToPx() + second.second <= height) break
            }
            checkNotNull(chosen)
        }
    }
}

/** GH #499: one row of the compact panel: [left] at [leftWidth], [right] in the rest, both at the touch height. */
@Composable
private fun ButtonPair(
    leftWidth: Dp,
    left: @Composable (Modifier) -> Unit,
    right: @Composable (Modifier) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(COMPACT_BUTTON_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        left(Modifier.width(leftWidth).heightIn(min = 48.dp))
        right(Modifier.weight(1f).heightIn(min = 48.dp))
    }
}

private val PANEL_PADDING = 12.dp
private val NORMAL_BUTTON_GAP = 8.dp
private val COMPACT_PANEL_PADDING = 4.dp
private val COMPACT_BUTTON_GAP = 4.dp
private val COMPACT_ROW_GAP = 4.dp
private val COMPACT_BUTTON_HORIZONTAL = 4.dp
private val COMPACT_BUTTON_VERTICAL = 4.dp

/** M3's own button content padding ([ButtonDefaults.ContentPadding]). */
private val NORMAL_BUTTON_HORIZONTAL = 24.dp
private val NORMAL_BUTTON_VERTICAL = 8.dp

/** GH #499: below this cell a net is an unreadable speck, so it is not drawn. */
private val NET_LEAST_CELL = 4.dp

/**
 * GH #415: a portrait window's actions, [reset], [faceByFace], [reviewAndCorrect], [enterColors] top to bottom (the last
 * two share a row when [short]) while that leaves a readable net ([STACKED_NET_MIN_HEIGHT]) in the height it is given;
 * else the compact arrangement pairs them in two rows (reset beside face by face, review beside enter colors), each
 * still at its touch height.
 */
@Composable
private fun StackedActions(
    short: Boolean,
    modifier: Modifier,
    reset: @Composable (Modifier) -> Unit,
    faceByFace: @Composable (Modifier) -> Unit,
    reviewAndCorrect: @Composable (Modifier) -> Unit,
    enterColors: @Composable (Modifier) -> Unit,
) {
    Layout(
        content = {
            reset(Modifier)
            faceByFace(Modifier)
            reviewAndCorrect(Modifier)
            enterColors(Modifier)
        },
        modifier = modifier,
    ) { buttons, constraints ->
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val half = ((width - gap) / 2).coerceAtLeast(0)
        val stacked = if (short) listOf(listOf(0), listOf(1), listOf(2, 3)) else listOf(listOf(0), listOf(1), listOf(2), listOf(3))
        val cellWidth = { row: List<Int> -> if (row.size == 1) width else half }
        val height = { rows: List<List<Int>> -> rows.sumOf { row -> row.maxOf { buttons[it].minIntrinsicHeight(cellWidth(row)) } } }
        val rows =
            if (height(stacked) + STACKED_NET_MIN_HEIGHT.roundToPx() <=
                constraints.maxHeight
            ) {
                stacked
            } else {
                listOf(listOf(0, 1), listOf(2, 3))
            }
        val placed = rows.map { row -> row.map { buttons[it].measure(Constraints(minWidth = cellWidth(row), maxWidth = cellWidth(row))) } }
        val total = placed.sumOf { row -> row.maxOf { it.height } }
        layout(width, total.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            var y = 0
            placed.forEach { row ->
                val rowHeight = row.maxOf { it.height }
                row.forEachIndexed { i, button -> button.place(i * (half + gap), y + (rowHeight - button.height) / 2) }
                y += rowHeight
            }
        }
    }
}

/** GH #415: the stacked net's least height, a readable 8 dp cell (9 rows), kept before the preview takes its share. */
private val STACKED_NET_MIN_HEIGHT = 72.dp

/** GH #415: the stacked preview's least height: *Close* and the torch at 48 dp with their 4 dp padding. */
private val STACKED_CAMERA_MIN_HEIGHT = 56.dp

/** Whether a view fraction lies on the visible preview. */
private fun Double.inView() = this in 0.0..1.0

/** GH #415: the stacked camera pane's height on a phone (below 600 dp wide), a share of the window height (unchanged). */
private const val PHONE_CAMERA_HEIGHT_FRACTION = 0.34f

/** GH #415: from 600 dp wide in portrait the camera pane is at most this share of its width (4:3, never tall)… */
private const val CAMERA_WIDTH_FRACTION = 0.75f

/** …and at most this share of the window height (the Guided viewfinder's VIEWFINDER_HEIGHT_FRACTION). */
private const val TABLET_CAMERA_HEIGHT_FRACTION = 0.45f

/**
 * AD-17, GH #415 (SCP 2026-11-27 quickscan-framing-crop): the continuous Quick Scan sits side by side (camera left,
 * panel right) only in a landscape window (wider than tall); in any portrait window (height ≥ width), tablets included,
 * it stacks like a phone. The Guided viewfinder and calibration keep [scanTwoPane].
 */
internal fun quickScanSideBySide(
    width: Dp,
    height: Dp,
): Boolean = width > height

/**
 * GH #415: the stacked camera pane's height in a [width]×[height] portrait window: 0.34 × the height on a phone (below
 * 600 dp wide), else min(0.75 × width, 0.45 × height), so it is never taller than 4:3 wide. A phone pane is capped at
 * its width, so a very narrow window (taller than about 2.9:1, no ordinary phone) never gets a tall pane either.
 */
internal fun quickScanCameraHeight(
    width: Dp,
    height: Dp,
): Dp =
    if (width < WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND.dp) {
        minOf(height * PHONE_CAMERA_HEIGHT_FRACTION, width)
    } else {
        minOf(width * CAMERA_WIDTH_FRACTION, height * TABLET_CAMERA_HEIGHT_FRACTION)
    }

/** GH #414: the thumbnail's side on screen. */
private val DEBUG_INPUT_SIDE = 96.dp

/**
 * GH #414 (debug only): the exact model input, drawn unsmoothed (nearest neighbour) so aliasing shows, its peaks as
 * dots, and its info line above it. Numbers and fixed words only (AD-13).
 */
@Composable
private fun ModelInputThumbnailView(
    thumbnail: ModelInputThumbnail,
    modifier: Modifier,
) {
    val image =
        remember(thumbnail) {
            Bitmap.createBitmap(thumbnail.pixels, thumbnail.size, thumbnail.size, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    Column(modifier, horizontalAlignment = Alignment.End) {
        Text(
            thumbnail.info,
            Modifier
                .background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 4.dp)
                .testTag("quickScan:debugInputInfo"),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
        Canvas(Modifier.size(DEBUG_INPUT_SIDE).testTag("quickScan:debugInput")) {
            val side = size.width.toInt()
            drawImage(image, dstSize = IntSize(side, side), filterQuality = FilterQuality.None)
            val scale = size.width / thumbnail.size
            val radius = 1.5.dp.toPx()
            thumbnail.peaks.forEach { p -> drawCircle(DEBUG_PEAK_COLOR, radius, Offset(p.x.toFloat() * scale, p.y.toFloat() * scale)) }
        }
    }
}

/**
 * The haptic of a Quick Scan [pulse] on Android [sdk]: a light tick, a confirm and a reject. `Confirm` and `Reject` do
 * nothing below API 30 (the app's minSdk is 29), where a long-press pulse stands in for both, played
 * [hapticPlays] times.
 */
internal fun hapticFor(
    pulse: ContinuousQuickScanFlow.Pulse,
    sdk: Int = Build.VERSION.SDK_INT,
): HapticFeedbackType =
    when (pulse) {
        ContinuousQuickScanFlow.Pulse.Tick -> {
            HapticFeedbackType.KeyboardTap
        }

        ContinuousQuickScanFlow.Pulse.Confirm -> {
            if (sdk >=
                Build.VERSION_CODES.R
            ) {
                HapticFeedbackType.Confirm
            } else {
                HapticFeedbackType.LongPress
            }
        }

        ContinuousQuickScanFlow.Pulse.Reject -> {
            if (sdk >=
                Build.VERSION_CODES.R
            ) {
                HapticFeedbackType.Reject
            } else {
                HapticFeedbackType.LongPress
            }
        }
    }

/** GH #499: below API 30 a reject is two long presses, so it never feels like the completion's one. */
internal fun hapticPlays(
    pulse: ContinuousQuickScanFlow.Pulse,
    sdk: Int = Build.VERSION.SDK_INT,
): Int = if (pulse == ContinuousQuickScanFlow.Pulse.Reject && sdk < Build.VERSION_CODES.R) 2 else 1

/** GH #499: the pause between the two long presses of a reject below API 30. */
internal const val REJECT_REPEAT_GAP_MS = 150L

/** Plays each of [pulses], [hapticPlays] times each, and only while the app's haptics setting ([LocalHaptics]) is on. */
@Composable
internal fun ContinuousQuickScanHaptics(
    pulses: ReceiveChannel<ContinuousQuickScanFlow.Pulse>,
    sdk: Int = Build.VERSION.SDK_INT,
) {
    val feedback = LocalHapticFeedback.current
    val enabled by rememberUpdatedState(LocalHaptics.current)
    LaunchedEffect(pulses, feedback) {
        for (pulse in pulses) {
            repeat(hapticPlays(pulse, sdk)) { play ->
                if (play > 0) delay(REJECT_REPEAT_GAP_MS)
                if (enabled) feedback.performHapticFeedback(hapticFor(pulse, sdk))
            }
        }
    }
}

@Composable
private fun ContinuousNet(
    state: ContinuousQuickScanFlow,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.testTag("quickScan:net").clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        val cell = minOf(maxWidth / 12, maxHeight / 9, 24.dp)
        if (cell < NET_LEAST_CELL) return@BoxWithConstraints
        val glyphs = LocalRenderStyle.current.colorBlindGlyphs
        Box(Modifier.size(cell * 12, cell * 9)) {
            for ((face, position) in NET_POSITION) {
                for (index in 0 until 9) {
                    val color =
                        state.snapshot
                            ?.net
                            ?.get(face)
                            ?.get(index)
                    val appearance = color?.let(StickerAppearance::of)
                    val shape = RoundedCornerShape(2.dp)
                    val conflict = FaceSlot(face, index) in state.snapshot?.conflictedSlots.orEmpty()
                    Box(
                        Modifier
                            .offset(cell * (position.first * 3 + index % 3), cell * (position.second * 3 + index / 3))
                            .size(cell)
                            .padding(0.5.dp)
                            .background(appearance?.let { Color(it.fill) } ?: DarkTokens.surfaceStage, shape)
                            .then(if (conflict) Modifier.border(2.dp, CubentiaTheme.tokens.stickerHighlight, shape) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (appearance != null && glyphs) StickerGlyph(appearance, cell)
                    }
                }
            }
        }
    }
}
