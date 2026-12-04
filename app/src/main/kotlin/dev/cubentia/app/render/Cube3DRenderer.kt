package dev.cubentia.app.render

import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import android.view.View
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.cubentia.app.R
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.render.gl.CubeGlRenderer
import dev.cubentia.app.render.gl.CubeMesh
import dev.cubentia.app.render.gl.CubieModel
import dev.cubentia.app.render.gl.GlSnapshot
import dev.cubentia.app.render.gl.GlyphAtlas
import dev.cubentia.app.render.gl.PresentationQueue
import dev.cubentia.app.render.gl.StickerDraw
import dev.cubentia.app.ui.editor.colorName
import dev.cubentia.app.ui.freecube.movePlainName
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.input.DragPreview
import dev.cubentia.domain.input.FaceLabel
import dev.cubentia.domain.input.FaceLabels
import dev.cubentia.domain.input.MoveIntent
import dev.cubentia.domain.input.Vector3
import dev.cubentia.domain.input.ViewOrbit
import dev.cubentia.domain.input.ViewPose
import dev.cubentia.domain.text.Text
import kotlinx.coroutines.channels.Channel
import kotlin.math.abs

val RenderedStickersKey = SemanticsPropertyKey<List<StickerDraw>>("RenderedStickers")

data class RenderedArrow(
    val notation: String,
    val progress: Float,
)

val RenderedArrowKey = SemanticsPropertyKey<RenderedArrow>("RenderedArrow")

data class PreviewedMove(
    val notation: String,
    val degrees: Double,
)

val PreviewedMoveKey = SemanticsPropertyKey<PreviewedMove>("PreviewedMove")

val RenderedOrbitKey = SemanticsPropertyKey<ViewOrbit>("RenderedOrbit")

val RenderedFovKey = SemanticsPropertyKey<Double>("RenderedFov")

val RenderedFaceLabelsKey = SemanticsPropertyKey<List<Face>>("RenderedFaceLabels")

/** Main-thread adapter. Compose owns presentation; GL only draws published snapshots. */
class Cube3DRenderer(
    initial: Facelets = CubeState.SOLVED.toFacelets(),
) : CubeRenderer {
    var orbit by mutableStateOf(ViewOrbit.DEFAULT)
        private set

    var fovDegrees by mutableStateOf(38.0)

    internal fun pose(
        width: Int,
        height: Int,
        eye: Vector3 = orbit.eye(),
    ) = ViewPose(width, height, eye, fovDegrees)

    val isViewRotated: Boolean
        get() = !orbit.isHome()

    private class ResetRun(
        val from: ViewOrbit,
    )

    private var resetFrom by mutableStateOf<ResetRun?>(null)
    private var latestReduceMotion = false

    fun rotateView(
        yaw: Double,
        pitch: Double,
    ) {
        cancelViewReset()
        orbit = orbit.rotated(yaw, pitch)
    }

    fun dragView(
        dx: Double,
        dy: Double,
        sidePx: Double,
    ) {
        cancelViewReset()
        orbit = orbit.dragged(dx, dy, sidePx)
    }

    internal fun dragViewFrom(
        base: ViewOrbit,
        dx: Double,
        dy: Double,
        sidePx: Double,
    ) {
        cancelViewReset()
        orbit = base.dragged(dx, dy, sidePx)
    }

    fun resetView() {
        if (orbit.isHome()) {
            cancelViewReset()
            orbit = ViewOrbit.DEFAULT
            return
        }
        if (publishNow == null || latestReduceMotion) {
            cancelViewReset()
            orbit = ViewOrbit.DEFAULT
        } else {
            resetFrom = ResetRun(orbit)
        }
    }

    fun cancelViewReset() {
        resetFrom = null
    }

    private val model = CubieModel(initial)
    private val queue = PresentationQueue(model)
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** The one presented-frame source: the drawn cube and the turn being presented. */
    var presentedFrame by mutableStateOf(PresentedFrame(initial, null))
        private set

    /** The presented item's Move (the inverse during Undo or Step Back); null once the queue is idle. */
    val presentedMove: Move? get() = presentedFrame.move

    /** The presented item's [PresentationItem.revision]; null once the queue is idle. */
    val presentedRevision: Long? get() = presentedFrame.revision

    /**
     * The oldest revision [presentedRevision] may still report: the presented item's, else the
     * oldest item not yet finished; null once idle. Every earlier item has drained (FIFO).
     */
    val oldestLiveRevision: Long? get() = presentedFrame.revision ?: queue.oldestRevision
    private var meshVersion = 0
    private var builtColors = -1
    private var builtStyle: RenderStyle? = null
    private var vertices = floatArrayOf()
    private val counts = CubeMesh.vertexCounts(model)
    private var geometryRevision by mutableIntStateOf(0)
    private var gl: CubeGlRenderer? = null

    /** Publishes the model to the composed [Content]; null while it is not composed. */
    private var publishNow: (() -> Unit)? = null
    val drawnFrames: Long get() = gl?.drawnFrames?.get() ?: 0

    /** The GL snapshot last published; null before [Content] first composes. */
    internal val glSnapshot: GlSnapshot? get() = gl?.snapshot

    /** The camera eye last handed to the GL renderer; null before [Content] first composes. */
    internal val glEye: Vector3? get() = gl?.eye

    /** The FOV last handed to the GL renderer; null before [Content] first composes. */
    internal val glFovDegrees: Double? get() = gl?.fovDegrees

    /** The presented turn traced as an async `Cube3D.turn` section (Story 12.2); null when none is open. */
    private var tracedTurn: PresentationItem.Animate? = null
    private var tracedCookie = 0
    private var tracedVisible = false
    private var nextCookie = 0

    /**
     * Opens or closes the `Cube3D.turn` async section as the queue's active item changes, and marks
     * the first publish that draws the turn partway (`Cube3D.turnVisible`). Called after each
     * snapshot is handed to GL, so any GL frame starting after a marker draws at least that snapshot.
     */
    private fun traceTurn() {
        val active = queue.active
        if (active !== tracedTurn) {
            endTracedTurn()
            if (active != null) {
                tracedTurn = active
                tracedCookie = ++nextCookie
                tracedVisible = false
                Trace.beginAsyncSection(TURN_SECTION, tracedCookie)
            }
        }
        if (tracedTurn != null && !tracedVisible && model.showsTurnProgress) {
            tracedVisible = true
            Trace.beginSection(TURN_VISIBLE_SECTION)
            Trace.endSection()
        }
    }

    /** Closes the open `Cube3D.turn` section, if any; every opened section is closed exactly once. */
    private fun endTracedTurn() {
        if (tracedTurn == null) return
        Trace.endAsyncSection(TURN_SECTION, tracedCookie)
        tracedTurn = null
    }

    override fun submit(items: List<PresentationItem>) {
        queue.submit(items)
        wake.trySend(Unit)
    }

    override fun renderedFacelets(): Facelets = presentedFrame.facelets

    /** Discards everything outstanding and draws [target] at once, without waiting for a frame. */
    fun snapNow(target: Facelets) {
        clearPreview()
        queue.snapNow(target)
        presentedFrame = PresentedFrame(model.facelets(), null)
        publishNow?.invoke()
        endTracedTurn()
    }

    private var preview by mutableStateOf<DragPreview?>(null)
    private var finger by mutableStateOf(Offset.Zero)
    private var ghost: DragPreview.Active? = null
    private var cancelFrom by mutableStateOf<DragPreview.Active?>(null)
    private var heldUntil by mutableStateOf<Long?>(null)
    private var announcement by mutableStateOf<DragPreview?>(null)

    internal fun clearAnnouncement() {
        announcement = null
    }

    internal fun announceCancelled() {
        announcement = DragPreview.CancelZone
    }

    fun beginDrag() {
        clearPreview()
        queue.finishAll()
        endTracedTurn()
        presentedFrame = PresentedFrame(model.facelets(), null)
        publishNow?.invoke()
    }

    fun showPreview(
        next: DragPreview?,
        position: Offset,
        reduceMotion: Boolean = false,
    ) {
        val previous = preview
        preview = next
        finger = position
        when (next) {
            is DragPreview.Active -> {
                if ((previous as? DragPreview.Active)?.move != next.move) announcement = next
                cancelFrom = null
                if (reduceMotion) {
                    ghost = null
                    model.clearGhost()
                } else {
                    ghost = next
                    model.setGhost(next.move, next.degrees.toFloat())
                }
                publishNow?.invoke()
            }

            DragPreview.CancelZone -> {
                announcement = null
                if (previous is DragPreview.Active) cancelPreview(animated = true)
            }

            null -> {
                if (previous != null) cancelPreview(animated = false)
            }
        }
    }

    fun holdForCommit() {
        preview = null
        cancelFrom = null
        if (ghost != null) {
            heldUntil = SystemClock.uptimeMillis() + HOLD_TIMEOUT_MILLIS
            model.hideGhostHighlight()
            publishNow?.invoke()
        }
    }

    internal fun endDrag() {
        if (heldUntil == null) cancelPreview(animated = false)
    }

    fun cancelPreview(animated: Boolean) {
        if (animated) {
            cancelFrom = ghost
        } else if (clearPreview()) {
            publishNow?.invoke()
        }
    }

    private fun clearPreview(): Boolean {
        val hadGhost = ghost != null
        preview = null
        cancelFrom = null
        heldUntil = null
        ghost = null
        model.clearGhost()
        return hadGhost
    }

    @Composable
    fun Content(
        style: RenderStyle,
        modifier: Modifier = Modifier,
        onMoveIntent: ((MoveIntent) -> Unit)? = null,
        emphasis: NetEmphasis? = null,
        arrow: Move? = null,
        reduceMotion: Boolean = false,
        summary: String? = null,
        freeViewRotation: Boolean = false,
        onDragStart: (() -> Unit)? = null,
        viewGestures: Boolean = onMoveIntent != null || freeViewRotation,
        strings: ContentStrings? = null,
    ) {
        val latestStyle by rememberUpdatedState(style)
        SideEffect {
            queue.animationSpeed = style.animationSpeed
            latestReduceMotion = reduceMotion
        }
        val latestEmphasis by rememberUpdatedState(emphasis)
        val density by rememberUpdatedState(LocalDensity.current.density)
        val arrowProgress by rememberArrowProgress(arrow, reduceMotion)
        val stage =
            CubentiaTheme.tokens.surfaceStage
                .toArgb()
                .toLong() and 0xFFFFFFFFL
        val context = LocalContext.current
        val owner = LocalLifecycleOwner.current
        val renderer =
            remember {
                CubeGlRenderer(
                    GlyphAtlas.create(context),
                    context.resources
                        .openRawResource(R.raw.cube_vertex)
                        .bufferedReader()
                        .use { it.readText() },
                    context.resources
                        .openRawResource(R.raw.cube_fragment)
                        .bufferedReader()
                        .use { it.readText() },
                ).also { gl = it }
            }
        val view =
            remember {
                GLSurfaceView(context).apply {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                    // The surface has no accessible content; the wrapping Compose node speaks for it.
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            }

        fun publish() {
            val matrices = FloatArray(27 * 16)
            repeat(27) { model.modelMatrix(it, matrices, it * 16) }
            if (builtColors != model.colorVersion || builtStyle != latestStyle) {
                vertices = CubeMesh.vertices(model, latestStyle)
                builtColors = model.colorVersion
                builtStyle = latestStyle
                meshVersion++
            }
            renderer.snapshot =
                GlSnapshot(
                    matrices,
                    vertices,
                    counts,
                    meshVersion,
                    CubeMesh.emphasisFlags(model, latestEmphasis),
                    latestEmphasis?.pulse?.coerceIn(0f, 1f) ?: 0f,
                    density,
                )
            geometryRevision++
            presentedFrame = PresentedFrame(model.facelets(), queue.active ?: presentedFrame.turn?.takeIf { queue.isBusy })
            traceTurn()
            view.requestRender()
        }
        DisposableEffect(this, view) {
            publishNow = { publish() }
            onDispose {
                publishNow = null
                // A held ghost loses its timeout with the stage; never bring a stale pose back on return.
                clearPreview()
                endTracedTurn()
            }
        }
        val easing = cancelFrom
        LaunchedEffect(easing) {
            if (easing != null) {
                val duration = (style.animationSpeed.scale(TURN_MILLIS.toLong()) * abs(easing.degrees) / 90).toInt()
                animate(easing.degrees.toFloat(), 0f, animationSpec = tween(duration, easing = LinearEasing)) { value, _ ->
                    if (cancelFrom == easing) {
                        ghost = easing.copy(degrees = value.toDouble())
                        model.setGhost(easing.move, value)
                        publish()
                    }
                }
            }
        }
        val resetRun = resetFrom
        LaunchedEffect(resetRun) {
            val run = resetRun ?: return@LaunchedEffect
            try {
                animate(0f, 1f, animationSpec = tween(RESET_MILLIS, easing = FastOutSlowInEasing)) { value, _ ->
                    if (resetFrom === run) {
                        orbit = run.from.towards(ViewOrbit.DEFAULT, value.toDouble())
                    }
                }
            } finally {
                if (resetFrom === run) {
                    orbit = ViewOrbit.DEFAULT
                    resetFrom = null
                }
            }
        }
        val deadline = heldUntil
        DisposableEffect(deadline) {
            val handler = Handler(Looper.getMainLooper())
            val expire =
                Runnable {
                    if (heldUntil == deadline) cancelPreview(animated = false)
                }
            if (deadline != null) handler.postAtTime(expire, deadline)
            onDispose { handler.removeCallbacks(expire) }
        }
        renderer.eye = orbit.eye()
        renderer.fovDegrees = fovDegrees
        LaunchedEffect(orbit, fovDegrees) { view.requestRender() }
        renderer.background = stage
        LaunchedEffect(style, stage, emphasis, density) { wake.trySend(Unit) }
        LaunchedEffect(this, view) {
            publish()
            try {
                while (true) {
                    if (!queue.isBusy) {
                        wake.receive()
                        publish()
                    }
                    while (queue.isBusy) {
                        withFrameNanos {
                            if (preview != null) {
                                // A prior session dispatch can reach the queue after the new drag starts.
                                queue.finishAll()
                                ghost?.let { model.setGhost(it.move, it.degrees.toFloat()) }
                            } else {
                                if (queue.active == null) {
                                    val deadlineAtFrame = heldUntil
                                    if (deadlineAtFrame == null || SystemClock.uptimeMillis() >= deadlineAtFrame) model.clearGhost()
                                    heldUntil = null
                                    ghost = null
                                }
                                queue.onFrame(it)
                            }
                            publish()
                        }
                    }
                }
            } finally {
                queue.finishCurrent()
                publish()
            }
        }
        DisposableEffect(owner, view) {
            val observer =
                LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> view.onResume()
                        Lifecycle.Event.ON_PAUSE -> view.onPause()
                        else -> Unit
                    }
                }
            owner.lifecycle.addObserver(observer)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onResume()
            onDispose {
                owner.lifecycle.removeObserver(observer)
                view.onPause()
            }
        }
        // Track model updates so semantics always describe committed geometry.
        geometryRevision
        val stickers = CubeMesh.stickerDraws(model, style, emphasis)
        val drawn = presentedFrame.facelets
        // The fallback frame description and face reading both follow the drawn geometry.
        val description =
            stringResource(
                R.string.cube_description,
                stringResource(colorName(drawn.colors[U_CENTER])),
                stringResource(colorName(drawn.colors[F_CENTER])),
            )
        var facesMode by remember(drawn) { mutableStateOf(false) }
        val faceNames =
            listOf(
                R.string.editor_face_u,
                R.string.editor_face_r,
                R.string.editor_face_f,
                R.string.editor_face_d,
                R.string.editor_face_l,
                R.string.editor_face_b,
            )
        val faces =
            if (facesMode) {
                drawn.colors
                    .chunked(PER_FACE)
                    .mapIndexed { index, colors ->
                        val names = colors.map { stringResource(colorName(it)).lowercase(java.util.Locale.ROOT) }
                        stringResource(R.string.cube_face_colors, stringResource(faceNames[index]), names.joinToString(", "))
                    }.joinToString(" ")
            } else {
                ""
            }
        val actionLabel = stringResource(if (facesMode) R.string.cube_read_summary else R.string.cube_read_faces)
        val state = stringResource(if (isSolved(drawn)) R.string.cube_state_solved else R.string.cube_state_unsolved)
        // Semantics on an AndroidView's own node never reach TalkBack (the interop view replaces it),
        // so a plain Compose node wraps the surface and is the single focusable leaf that speaks for it.
        val teachingArrow = arrow.takeIf { preview == null }
        val activePreview = preview as? DragPreview.Active
        val overlayMove = activePreview?.move ?: teachingArrow
        val overlayProgress = if (activePreview != null) 1f else arrowProgress
        val gesture = if (viewGestures) cubeGestureInput(this, onMoveIntent, onDragStart, freeViewRotation, reduceMotion) else Modifier
        val rotated = isViewRotated
        var wasRotated by remember(this) { mutableStateOf(rotated) }
        var viewNoticeKey by remember(this) { mutableStateOf<String?>(null) }
        SideEffect {
            if (rotated != wasRotated) {
                wasRotated = rotated
                viewNoticeKey = if (rotated) VIEW_ROTATED_KEY else VIEW_RESET_KEY
            }
        }
        val labelGlyphs = rememberFaceLabelGlyphs()
        val labelGapPx = with(LocalDensity.current) { FACE_LABEL_GAP.toPx().toDouble() }
        BoxWithConstraints(modifier) {
            val stageW = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
            val stageH = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
            val faceLabels =
                if (rotated && stageW > 0 && stageH > 0) {
                    FaceLabels.place(
                        pose(stageW, stageH),
                        labelGlyphs.boxWidth.toDouble(),
                        labelGlyphs.boxHeight.toDouble(),
                        labelGapPx,
                    )
                } else {
                    emptyList()
                }
            Box(
                modifier =
                    Modifier.fillMaxSize().testTag("cube3d").clearAndSetSemantics {
                        this[RenderedStickersKey] = stickers
                        this[RenderedOrbitKey] = orbit
                        this[RenderedFovKey] = fovDegrees
                        if (rotated) this[RenderedFaceLabelsKey] = faceLabels.map { it.face }
                        if (teachingArrow != null) this[RenderedArrowKey] = RenderedArrow(Notation.format(teachingArrow), arrowProgress)
                        if (activePreview != null) {
                            this[PreviewedMoveKey] =
                                PreviewedMove(Notation.format(activePreview.move), activePreview.degrees)
                        }
                        contentDescription = if (facesMode) faces else summary ?: description
                        customActions =
                            listOf(
                                CustomAccessibilityAction(actionLabel) {
                                    facesMode = !facesMode
                                    true
                                },
                            )
                        if (facesMode) liveRegion = LiveRegionMode.Polite
                        stateDescription = state
                    },
            ) {
                AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
                if (overlayMove != null) {
                    MoveArrowOverlay(
                        move = overlayMove,
                        progress = overlayProgress,
                        ghost = activePreview != null,
                        pose = { width, height -> pose(width, height) },
                        // A drag preview's label follows the finger; the teaching arrow's follows its tip.
                        labelAnchor = { tip -> if (activePreview != null) finger else tip },
                    )
                }
                FaceLabelOverlay(
                    orbit = orbit,
                    modifier = Modifier.matchParentSize(),
                    glyphs = labelGlyphs,
                    labels = faceLabels,
                    pose = { width, height -> pose(width, height) },
                )
                if (viewGestures) Box(Modifier.matchParentSize().then(gesture))
            }
            if (onMoveIntent != null) {
                val message =
                    when (val notice = announcement) {
                        is DragPreview.Active -> movePlainName(notice.move)
                        DragPreview.CancelZone -> strings?.resolve(Text(TURN_CANCELLED_KEY))?.takeIf { it != TURN_CANCELLED_KEY }.orEmpty()
                        null -> ""
                    }
                Box(
                    Modifier.size(1.dp).testTag("cube3d:announcement").semantics {
                        liveRegion = LiveRegionMode.Polite
                        if (message.isNotEmpty()) text = AnnotatedString(message)
                    },
                )
            }
            val viewMessage =
                viewNoticeKey
                    ?.let { key -> strings?.resolve(Text(key))?.takeIf { it != key } }
                    .orEmpty()
            Box(
                Modifier.size(1.dp).testTag("cube3d:viewAnnouncement").semantics {
                    liveRegion = LiveRegionMode.Polite
                    // Keep the invisible announcement leaf after the stage controls in traversal order.
                    traversalIndex = 100f
                    if (viewMessage.isNotEmpty()) text = AnnotatedString(viewMessage)
                },
            )
        }
    }

    companion object {
        private const val PER_FACE = 9
        private const val U_CENTER = 4
        private const val F_CENTER = 2 * PER_FACE + 4

        /** True when every face shows one color, in any orientation. */
        internal fun isSolved(facelets: Facelets): Boolean = facelets.colors.chunked(PER_FACE).all { face -> face.all { it == face[0] } }

        const val HOLD_TIMEOUT_MILLIS = 500L

        /** Content key of the cancellation announcement; with no content loaded it stays silent instead of reading the key. */
        internal const val TURN_CANCELLED_KEY = "msg.gesture.turn-cancelled"

        /** Async trace section from a turn becoming active until it finishes (Story 12.2, `GlFrameMetric`). */
        const val TURN_SECTION = "Cube3D.turn"

        /** Instant-like section at the first publish that draws the active turn partway. */
        const val TURN_VISIBLE_SECTION = "Cube3D.turnVisible"

        const val TURN_MILLIS = PresentationQueue.TURN_MILLIS
        const val FAST_FORWARD_AFTER = PresentationQueue.FAST_FORWARD_AFTER
        const val FAST_FORWARD_DIVISOR = PresentationQueue.FAST_FORWARD_DIVISOR
        const val RESET_MILLIS = 200
        internal const val VIEW_ROTATED_KEY = "msg.view.rotated"
        internal const val VIEW_RESET_KEY = "msg.view.reset"
    }
}

internal val FACE_LABEL_GAP = 6.dp

internal class FaceLabelGlyphs(
    val layouts: Map<Face, TextLayoutResult>,
    val boxWidth: Int,
    val boxHeight: Int,
)

@Composable
internal fun rememberFaceLabelGlyphs(): FaceLabelGlyphs {
    val measurer = rememberTextMeasurer()
    val style = CubentiaTheme.textStyles.notation.copy(color = CubentiaTheme.tokens.inkSecondary)
    val layouts = Face.entries.associateWith { face -> measurer.measure(face.name, style) }
    val boxWidth = layouts.values.maxOf { it.size.width }
    val boxHeight = layouts.values.maxOf { it.size.height }
    return FaceLabelGlyphs(layouts, boxWidth, boxHeight)
}

@Composable
internal fun FaceLabelOverlay(
    orbit: ViewOrbit,
    modifier: Modifier = Modifier,
    glyphs: FaceLabelGlyphs = rememberFaceLabelGlyphs(),
    labels: List<FaceLabel>? = null,
    pose: (Int, Int) -> ViewPose = { width, height -> ViewPose(width, height, orbit.eye()) },
) {
    if (orbit.isHome()) return
    Canvas(modifier) {
        val placed =
            labels
                ?: FaceLabels.place(
                    pose(size.width.toInt(), size.height.toInt()),
                    glyphs.boxWidth.toDouble(),
                    glyphs.boxHeight.toDouble(),
                    FACE_LABEL_GAP.toPx().toDouble(),
                )
        for (label in placed) {
            val layout = glyphs.layouts.getValue(label.face)
            val dx = (glyphs.boxWidth - layout.size.width) / 2f
            val dy = (glyphs.boxHeight - layout.size.height) / 2f
            drawText(layout, topLeft = Offset(label.left.toFloat() + dx, label.top.toFloat() + dy))
        }
    }
}
