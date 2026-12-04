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
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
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
import dev.cubentia.domain.appearance.StickerAppearance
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
            OutlinedButton(
                actions.onClose,
                Modifier
                    .align(
                        Alignment.TopStart,
                    ).padding(4.dp)
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp))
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
    // A portrait window (GH #415, PO 2026-11-28) reads cue, count, net, then the actions; side by side the panel keeps
    // net, count, cue. TalkBack follows the same top-to-bottom order.
    val cue: @Composable () -> Unit = {
        Text(strings.resolve(state.cueText), Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("quickScan:cue"))
    }
    val count: @Composable () -> Unit = {
        Text(strings.resolve(ContinuousQuickScanFlow.countText(state.count)), Modifier.testTag("quickScan:count"))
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
    val resetButton: @Composable (Modifier) -> Unit = { place ->
        val reset = strings.resolve(ContentText("btn.quick-scan.reset"))
        if (state.snapshot?.twistDetected == true) {
            Button(actions.onReset, place.testTag("quickScan:reset"), enabled = actionsEnabled) { Text(reset) }
        } else {
            OutlinedButton(actions.onReset, place.testTag("quickScan:reset"), enabled = actionsEnabled) { Text(reset) }
        }
    }
    val faceByFaceButton: @Composable (Modifier) -> Unit = { place ->
        OutlinedButton(actions.onFaceByFace, place.testTag("quickScan:faceByFace"), enabled = actionsEnabled) {
            Text(strings.resolve(ContentText("btn.quick-scan.face-by-face")))
        }
    }
    // *Review and Correct* (Q8): shown or gone at once, with no animation or announcement; never the emphasised
    // action. Hidden, it still takes its place (not drawn, not tappable, and no node for TalkBack), so no other
    // action moves under a finger when it appears or goes. On a short panel (a phone in landscape, or a portrait
    // window under 480 dp tall) it shares the last row, so the net keeps a readable cell.
    val offered = state.reviewAndCorrectOffered() && actionsEnabled
    val reviewAndCorrect: @Composable (Modifier) -> Unit = { place ->
        OutlinedButton(
            actions.onReviewAndCorrect,
            if (offered) place.testTag("quickScan:reviewAndCorrect") else place.alpha(0f).clearAndSetSemantics { },
            enabled = offered,
        ) {
            Text(strings.resolve(ContentText("btn.quick-scan.review-and-correct")))
        }
    }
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
                SidePanel(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp), { ContinuousNet(state, it) }) {
                    count()
                    cue()
                    actionRows(short)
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

/**
 * The side-by-side panel: [below] (count, cue, actions) at its own height against the bottom, [net] in what is left
 * above it. GH #499: where [below] is taller than the panel (a phone in landscape at a large font under a long cue) the
 * panel scrolls, so no action is squeezed or its label cut off.
 */
@Composable
private fun SidePanel(
    modifier: Modifier,
    net: @Composable (Modifier) -> Unit,
    below: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val panel = constraints.maxHeight
        Layout(
            contents = listOf({ net(Modifier) }, { Column(horizontalAlignment = Alignment.CenterHorizontally, content = below) }),
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("quickScan:panel"),
        ) { (netPane, belowPane), constraints ->
            val width = constraints.maxWidth
            val placedBelow = belowPane.map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
            val netHeight = (panel - placedBelow.sumOf { it.height }).coerceAtLeast(0)
            val placedNet = netPane.map { it.measure(Constraints.fixed(width, netHeight)) }
            layout(width, netHeight + placedBelow.sumOf { it.height }) {
                var y = 0
                (placedNet + placedBelow).forEach {
                    it.place(0, y)
                    y += it.height
                }
            }
        }
    }
}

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
