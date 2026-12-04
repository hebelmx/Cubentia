package dev.cubentia.app.ui.playback

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.cubentia.app.R
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalPreferenceStore
import dev.cubentia.app.render.CubeRenderer
import dev.cubentia.app.render.PresentationItem
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.Spacing
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.playback.MovePicture
import dev.cubentia.domain.playback.PlaybackController
import dev.cubentia.domain.playback.PlaybackItem
import dev.cubentia.domain.playback.PlaybackSpeed
import dev.cubentia.domain.playback.PlaybackUpdate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the shared [PlaybackTransport] reads and drives (AD-20): one player over a Move list. */
@Stable
interface PlaybackTransportState {
    /** Moves played so far (0..[size]). */
    val position: Int

    /** Number of Moves. */
    val size: Int

    val isPlaying: Boolean

    val atEnd: Boolean

    val speed: PlaybackSpeed

    val moves: List<Move>

    val currentIndex: Int?

    /** The Move last played, or the first Move before any has played; null with no Moves. */
    val currentMove: Move?

    fun togglePlay()

    fun stepForward()

    fun stepBack()

    fun replay()

    fun seekToEnd()

    fun setSpeed(speed: PlaybackSpeed)

    /** Lets [elapsedMillis] of frame time pass. */
    fun advance(elapsedMillis: Long)
}

/**
 * The pure [PlaybackController] over [moves] from [start] driving a [renderer] (AD-20). Ephemeral:
 * it never touches the session and is never checkpointed. Use from the main thread. The owner
 * supplies [renderer], which must already show [start]. An owner that asks [moveIndexOf] supplies
 * [oldestLiveRevision]: the oldest revision the renderer may still present, or null once it is idle;
 * without it no mapping is kept.
 */
@Stable
class NetPlayback(
    start: CubeState,
    moves: List<Move>,
    reduceMotion: Boolean,
    renderer: CubeRenderer,
    private val oldestLiveRevision: (() -> Long?)? = null,
) : PlaybackTransportState {
    private var controller by mutableStateOf(PlaybackController.of(start, moves, reduceMotion))

    var renderer by mutableStateOf(renderer)
        private set

    fun replaceRenderer(build: (Facelets) -> CubeRenderer) {
        renderer = build(controller.state.toFacelets())
        animatedIndex.clear()
    }

    /**
     * Increases with every submitted item, as [PresentationItem.revision] requires. Snapshot state, so an owner can
     * tell a Move submitted again from no change (Restart after the first Move ends where it began).
     */
    internal var revision by mutableLongStateOf(0L)
        private set

    /**
     * The index in [moves] of each Animate item's Move, by its revision, for items the renderer may
     * still present; drained items are discarded on the next submit.
     */
    private val animatedIndex = HashMap<Long, Int>()

    /** How many revisions [moveIndexOf] still maps. */
    internal val mappedRevisions: Int get() = animatedIndex.size

    /** The Moves played. */
    override val moves: List<Move> get() = controller.moves

    override val position: Int get() = controller.position

    override val size: Int get() = controller.size

    override val isPlaying: Boolean get() = controller.isPlaying

    override val atEnd: Boolean get() = controller.atEnd

    override val speed: PlaybackSpeed get() = controller.speed

    /** The index of [currentMove]: the Move last played, or the first before any has played. */
    val focusIndex: Int get() = max(position - 1, 0)

    override val currentIndex: Int? get() = focusIndex.takeIf { moves.isNotEmpty() }

    override val currentMove: Move? get() = controller.moves.getOrNull(focusIndex)

    fun play() = apply(controller.play())

    fun pause() = apply(controller.pause())

    override fun togglePlay() = if (isPlaying) pause() else play()

    override fun stepForward() = apply(controller.stepForward())

    override fun stepBack() = apply(controller.stepBack())

    override fun replay() = apply(controller.replay())

    override fun seekToEnd() = apply(controller.seek(size))

    fun scrubTo(fraction: Double) = apply(controller.scrubTo(fraction))

    /**
     * [scrubTo] that does not queue: everything outstanding is abandoned and [show] receives the
     * snapped boundary, for a renderer able to replace what it is presenting.
     */
    fun scrubNow(
        fraction: Double,
        show: (Facelets) -> Unit,
    ) {
        if (size == 0) return
        controller = controller.scrubTo(fraction).controller
        animatedIndex.clear()
        show(controller.state.toFacelets())
    }

    override fun setSpeed(speed: PlaybackSpeed) = apply(controller.withSpeed(speed))

    override fun advance(elapsedMillis: Long) = apply(controller.advance(elapsedMillis))

    /**
     * The index in [moves] of the Move the item submitted with [revision] animates: the Move played
     * forward, or the undone Move on Step Back; null for a Snap or an unknown revision.
     */
    fun moveIndexOf(revision: Long): Int? = animatedIndex[revision]

    private fun apply(update: PlaybackUpdate) {
        var from = controller.position
        controller = update.controller
        if (update.items.isEmpty()) return
        val live = oldestLiveRevision?.invoke()
        if (live == null) animatedIndex.clear() else animatedIndex.keys.removeIf { it < live }
        renderer.submit(
            update.items.map { item ->
                val presentation = item.toPresentation(++revision)
                if (oldestLiveRevision != null && item is PlaybackItem.Animate) {
                    animatedIndex[revision] = if (item.position > from) item.position - 1 else item.position
                }
                from = item.position
                presentation
            },
        )
    }

    private fun PlaybackItem.toPresentation(revision: Long): PresentationItem =
        when (this) {
            is PlaybackItem.Animate -> PresentationItem.Animate(move, revision, target.toFacelets())
            is PlaybackItem.Snap -> PresentationItem.Snap(revision, target.toFacelets())
        }
}

/** Drives [state] from frame time while it plays, one Move per step at its speed. */
@Composable
fun PlaybackFrameLoop(state: PlaybackTransportState) {
    LaunchedEffect(state, state.isPlaying) {
        if (!state.isPlaying) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (state.isPlaying) {
            withFrameMillis { now ->
                state.advance(frameDelta(now, last, state.speed))
                last = now
            }
        }
    }
}

/**
 * The one playback transport (AD-20, UX-DR14): |◀ ◀ ▶/❚❚ ▶ ▶|, the speed choice, the step counter
 * and the current Move, with the optional [note] (already resolved) under the Move and the optional [segment] label
 * (the current segment's Stage or Case name, already resolved) above the counter. The note is a polite live region unless
 * [announceNote] is false, for an owner that announces it itself.
 */
@Composable
fun PlaybackTransport(
    state: PlaybackTransportState,
    strings: ContentStrings,
    modifier: Modifier = Modifier,
    note: String? = null,
    onScrub: ((Double) -> Unit)? = null,
    prominentCounter: Boolean = false,
    segment: String? = null,
    announceNote: Boolean = true,
) {
    val tokens = CubentiaTheme.tokens
    val styles = CubentiaTheme.textStyles
    val any = state.size > 0
    val preferences by LocalPreferenceStore.current.preferences.collectAsState()
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.s2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TransportButton("playback:restart", R.string.playback_restart, R.string.playback_restart_description, any, state::replay)
            TransportButton(
                "playback:back",
                R.string.playback_step_back,
                R.string.playback_step_back_description,
                state.position > 0,
                state::stepBack,
            )
            if (state.isPlaying) {
                TransportButton("playback:playPause", R.string.playback_pause, R.string.playback_pause_description, any, state::togglePlay)
            } else {
                TransportButton("playback:playPause", R.string.playback_play, R.string.playback_play_description, any, state::togglePlay)
            }
            TransportButton(
                "playback:forward",
                R.string.playback_step_forward,
                R.string.playback_step_forward_description,
                any && !state.atEnd,
                state::stepForward,
            )
            TransportButton(
                "playback:end",
                R.string.playback_end,
                R.string.playback_end_description,
                any && !state.atEnd,
                state::seekToEnd,
            )
        }
        val speedDescription = stringResource(R.string.playback_speed_description)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.selectableGroup().semantics { contentDescription = speedDescription },
        ) {
            SPEED_LABELS.forEach { (speed, label) ->
                val selected = state.speed == speed
                TextButton(
                    onClick = { state.setSpeed(speed) },
                    enabled = any,
                    modifier =
                        Modifier
                            .heightIn(min = Spacing.touchMin)
                            .testTag("playback:speed:${speed.name}")
                            .semantics {
                                this.selected = selected
                                role = Role.RadioButton
                            },
                ) {
                    Text(stringResource(label), color = if (selected) tokens.accent else tokens.inkSecondary)
                }
            }
        }
        segment?.let { PlaybackSegmentLabel(it) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s4)) {
            Text(
                stringResource(R.string.playback_counter, state.position, state.size),
                style = if (prominentCounter) styles.notation.copy(fontFeatureSettings = "tnum") else styles.data,
                color = if (prominentCounter) tokens.inkPrimary else tokens.inkSecondary,
                modifier = Modifier.testTag("playback:counter"),
            )
            PlaybackMoveLabel(state.currentMove, preferences.movePictures)
        }
        note?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.inkSecondary,
                // A live region, announced when it changes, unless [announceNote] is false: then the owner announces the
                // note itself, as the Lesson Demonstration does from outside its scrolling pane (#507).
                modifier =
                    Modifier
                        .padding(
                            horizontal = Spacing.s4,
                        ).testTag("playback:note")
                        .then(if (announceNote) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
            )
        }
        MoveStrip(
            state.moves,
            state.currentIndex,
            preferences.movePictures,
            strings,
            onSelect = onScrub?.let { seek -> { index -> seek((index + 1).toDouble() / state.size) } },
        )
        if (onScrub != null && any) {
            val description = stringResource(R.string.playback_scrub_description)
            val counter = stringResource(R.string.playback_counter, state.position, state.size)
            Slider(
                value = state.position.toFloat(),
                onValueChange = { value ->
                    val boundary = value.roundToInt().coerceIn(0, state.size)
                    if (boundary != state.position || state.isPlaying) onScrub(boundary.toDouble() / state.size)
                },
                valueRange = 0f..state.size.toFloat(),
                steps = state.size - 1,
                colors =
                    SliderDefaults.colors(
                        thumbColor = tokens.inkPrimary,
                        activeTrackColor = tokens.inkSecondary,
                        inactiveTrackColor = tokens.hairline,
                    ),
                modifier =
                    Modifier.testTag("playback:scrub").semantics {
                        contentDescription = description
                        stateDescription = counter
                    },
            )
        }
    }
}

/** In a Column with a weighted cube stage, let the controls scroll before they crowd out the cube. */
@Composable
internal fun Modifier.playbackControlsScroll(): Modifier =
    layout { measurable, constraints ->
        val stageHeight = minOf(96.dp.roundToPx(), constraints.maxHeight / 3)
        val pane = measurable.measure(constraints.copy(maxHeight = constraints.maxHeight - stageHeight))
        layout(pane.width, pane.height) { pane.placeRelative(0, 0) }
    }.verticalScroll(rememberScrollState())

/** The current segment's Stage or Case name (AD-20), shown above the Move counter. */
@Composable
internal fun PlaybackSegmentLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = CubentiaTheme.tokens.inkSecondary,
        modifier =
            Modifier
                .padding(horizontal = Spacing.s4)
                .testTag("playback:segment")
                .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
internal fun PlaybackMoveLabel(
    move: Move?,
    pictures: Boolean,
) {
    val style = CubentiaTheme.textStyles.notation
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s2),
    ) {
        if (pictures && move != null) {
            val height = with(LocalDensity.current) { style.fontSize.toDp() }
            MovePictureView(remember(move) { MovePicture.of(move) }, Modifier.size(height * 1.25f, height).testTag("playback:picture"))
        }
        Text(
            move?.let(Notation::format).orEmpty(),
            style = style,
            color = CubentiaTheme.tokens.inkPrimary,
            modifier = Modifier.testTag("playback:move"),
        )
    }
}

@Composable
private fun TransportButton(
    tag: String,
    @StringRes glyph: Int,
    @StringRes description: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val spoken = stringResource(description)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier =
            Modifier
                .heightIn(min = Spacing.touchMin)
                .testTag(tag)
                .semantics { contentDescription = spoken },
    ) {
        Text(stringResource(glyph), color = if (enabled) CubentiaTheme.tokens.inkPrimary else CubentiaTheme.tokens.inkDisabled)
    }
}

/**
 * The time a frame lets pass: [now] − [last], capped at one Move's step, so a stalled frame
 * (backgrounded app, jank) never emits a burst of Moves.
 */
internal fun frameDelta(
    now: Long,
    last: Long,
    speed: PlaybackSpeed,
): Long = min(now - last, speed.stepMillis)

/** Width over height of the 12 × 9 cross net. */
const val NET_ASPECT: Float = 12f / 9f

private val SPEED_LABELS =
    listOf(
        PlaybackSpeed.HALF to R.string.playback_speed_half,
        PlaybackSpeed.NORMAL to R.string.playback_speed_normal,
        PlaybackSpeed.DOUBLE to R.string.playback_speed_double,
    )
