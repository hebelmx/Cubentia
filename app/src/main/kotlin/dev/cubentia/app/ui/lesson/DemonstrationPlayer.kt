package dev.cubentia.app.ui.lesson

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalRenderStyle
import dev.cubentia.app.render.Cube3DRenderer
import dev.cubentia.app.render.NetEmphasis
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.render.ViewRotatedBadge
import dev.cubentia.app.ui.freecube.ViewControls
import dev.cubentia.app.ui.playback.NetPlayback
import dev.cubentia.app.ui.playback.PlaybackFrameLoop
import dev.cubentia.app.ui.playback.PlaybackTransport
import dev.cubentia.app.ui.playback.PlaybackTransportState
import dev.cubentia.app.ui.playback.playbackControlsScroll
import dev.cubentia.app.ui.theme.Spacing
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.playback.Demonstration
import dev.cubentia.domain.playback.DemonstrationStep
import dev.cubentia.domain.playback.MoveNote
import dev.cubentia.domain.playback.PlaybackSpeed
import dev.cubentia.domain.tutor.Certainty
import kotlinx.coroutines.delay
import dev.cubentia.app.ui.playback.frameDelta as sharedFrameDelta

private const val ANNOUNCER_TAG = "demonstration:announce"

/** The announcer's empty time before it holds a note: over Compose's 100 ms accessibility event interval. */
private const val ANNOUNCE_GAP_MS = 150L

/** How long a MoveNote stays in the announcer, as a paint-mode announcement does. */
private const val ANNOUNCE_MS = 1_500L

/**
 * Ephemeral state of one [DemonstrationPlayer]: the shared [NetPlayback] over the
 * [demonstration]'s Moves and the [renderer] its items are submitted to. It never touches the
 * session (playback is not a session and is never checkpointed). Use from the main thread.
 */
@Stable
class DemonstrationPlayerState private constructor(
    val demonstration: Demonstration,
    private val playback: NetPlayback,
    val reduceMotion: Boolean,
) : PlaybackTransportState by playback {
    internal constructor(demonstration: Demonstration, reduceMotion: Boolean) :
        this(
            demonstration,
            Cube3DRenderer(demonstration.start.toFacelets()).let { renderer ->
                NetPlayback(demonstration.start, demonstration.moves, reduceMotion, renderer) { renderer.oldestLiveRevision }
            },
            reduceMotion,
        )

    /** The net the Demonstration plays on, starting at the Lesson's entry state. */
    val renderer: Cube3DRenderer get() = playback.renderer as Cube3DRenderer

    /**
     * The index of the Move being shown: the one the renderer is turning (the undone Move on Step
     * Back, the earlier Moves while rapid steps drain), else the current Move's once it is idle.
     */
    private val presentedIndex: Int
        get() = renderer.presentedRevision?.let(playback::moveIndexOf) ?: playback.focusIndex

    override val currentIndex: Int? get() = presentedIndex.takeIf { moves.isNotEmpty() }

    internal val shownMoveIndex: Int get() = presentedIndex

    /** The playback controller's current Move, which [currentMove] settles on once the renderer is idle. */
    internal val settledMove: Move? get() = playback.currentMove

    /** Changes whenever the playback submits Moves to the net, even when it ends on the same position. */
    internal val submittedRevision: Long get() = playback.revision

    /**
     * The Cube State the renderer's presented frame draws, for the cube's summary; the transport's
     * position's state should that frame not be a legal cube.
     */
    val shownState: CubeState
        get() = renderer.presentedFrame.cubeState ?: demonstration.start.apply(demonstration.moves.take(position))

    /** The step holding the Move being shown, or null when the Demonstration has no steps. */
    val focusedStep: DemonstrationStep?
        get() = demonstration.steps.getOrNull(demonstration.stepIndexAt(presentedIndex))

    /** The focused step's emphasis: its Keep, involved and target pieces lit, the target outlined. */
    val emphasis: NetEmphasis?
        get() = if (size == 0) null else focusedStep?.focus?.let { NetEmphasis(lit = it.lit, highlighted = it.target) }

    /**
     * The Move shown, by the transport's Move label as by the arrow: the one the renderer is turning
     * (its inverse on Step Back, the earlier Moves while rapid steps drain), else the controller's
     * current Move once the renderer is idle.
     */
    override val currentMove: Move? get() = renderer.presentedMove ?: playback.currentMove

    /** The Move the arrow shows: the [currentMove]. */
    val arrow: Move? get() = currentMove

    fun play() = playback.play()

    fun pause() = playback.pause()

    /** Pauses on the nearest Move boundary and shows it at once, abandoning any turn still presenting. */
    fun scrubTo(fraction: Double) = playback.scrubNow(fraction, renderer::snapNow)
}

/** The state of a [DemonstrationPlayer] for [demonstration]; new when it or [reduceMotion] changes. */
@Composable
fun rememberDemonstrationPlayerState(
    demonstration: Demonstration,
    reduceMotion: Boolean = rememberReduceMotion(),
): DemonstrationPlayerState = remember(demonstration, reduceMotion) { DemonstrationPlayerState(demonstration, reduceMotion) }

/**
 * A Demonstration (FR-6) on the 2D net: the focused step's off-step pieces dimmed, its Keep,
 * involved and target pieces and the centers lit, the target outlined; below it the shared playback transport (|◀ ◀ ▶/❚❚ ▶ ▶|), speed, the
 * step counter and the current Move. Under reduce motion the Moves step instead of animating.
 * Above the cube the shared view controls turn and reset the camera, view-only as on the lesson
 * stage: they change neither the playback position nor the session. [summary], when given, is
 * what TalkBack reads for the cube (the shown state's Objective progress), and [certainty], when
 * given, adds the Lesson stage's frame label. TalkBack then walks frame label, cube, playback
 * controls (where the Learner stage has its Move key bar), then the view controls.
 */
@Composable
fun DemonstrationPlayer(
    state: DemonstrationPlayerState,
    strings: ContentStrings,
    modifier: Modifier = Modifier,
    style: RenderStyle = LocalRenderStyle.current,
    summary: String? = null,
    certainty: Certainty? = null,
) {
    PlaybackFrameLoop(state)
    Column(
        modifier = modifier.testTag("demonstrationPlayer").semantics { isTraversalGroup = true },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.s2),
    ) {
        DemonstrationStage(state, strings, style, summary, certainty)
        // UX-DR14: the MoveNote line under the current Move, as on every shared transport.
        val note = state.currentMove?.let { strings.resolve(MoveNote.of(it)) }
        Box(
            Modifier.semantics {
                isTraversalGroup = true
                traversalIndex = 2f
            },
        ) {
            PlaybackTransport(
                state,
                strings,
                Modifier.playbackControlsScroll(),
                note = note,
                onScrub = state::scrubTo,
                announceNote = false,
            )
            // After the transport, so the pane does not cover it in the accessibility tree.
            MoveNoteAnnouncer(state, state.settledMove?.let { strings.resolve(MoveNote.of(it)) })
        }
    }
}

/** What makes the [MoveNoteAnnouncer] speak: a Move submitted, a scrubbed position, or another note. */
private data class Announced(
    val revision: Long,
    val position: Int,
    val note: String?,
)

/**
 * Announces the MoveNote of the playback's current Move, never of a Move the renderer is still turning: a visually empty polite live region outside the scrolling transport pane,
 * because TalkBack says nothing for a live region scrolled out of view (#507). It is silent on entry; when a Move is
 * then submitted, or the position or the [note] changes, it empties, holds the note after [ANNOUNCE_GAP_MS] for
 * [ANNOUNCE_MS], and empties again, so the same note twice in a row is spoken twice and a quiet announcer is never a
 * swipe stop.
 */
@Composable
private fun MoveNoteAnnouncer(
    state: DemonstrationPlayerState,
    note: String?,
) {
    val shown = Announced(state.submittedRevision, state.position, note)
    var entry by remember(state) { mutableStateOf<Announced?>(shown) }
    var announced by remember(state) { mutableStateOf<String?>(null) }
    LaunchedEffect(state, shown) {
        announced = null
        if (shown == entry) return@LaunchedEffect
        entry = null
        delay(ANNOUNCE_GAP_MS)
        announced = note
        delay(ANNOUNCE_MS)
        announced = null
    }
    val text = announced
    Box(
        Modifier.size(1.dp).then(
            if (text == null) {
                Modifier.clearAndSetSemantics { testTag = ANNOUNCER_TAG }
            } else {
                Modifier.semantics {
                    testTag = ANNOUNCER_TAG
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = text
                }
            },
        ),
    )
}

@Composable
internal fun ColumnScope.DemonstrationStage(
    state: DemonstrationPlayerState,
    strings: ContentStrings,
    style: RenderStyle,
    summary: String?,
    certainty: Certainty?,
    showFrameLabel: Boolean = certainty != null,
    freeViewRotation: Boolean = false,
) {
    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically) {
        FlowRow(
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.s2),
            modifier =
                Modifier.weight(1f).semantics {
                    isTraversalGroup = true
                    traversalIndex = 0f
                },
        ) {
            if (showFrameLabel) FrameLabel(strings, certainty)
            ViewRotatedBadge(state.renderer, strings)
        }
        Row(
            Modifier.semantics {
                isTraversalGroup = true
                traversalIndex = 3f
            },
        ) { ViewControls(state.renderer) }
    }
    // Takes what the view controls and the transport leave (as wide as it is tall, never wider
    // than its slot), so a short stage shrinks the net rather than overlapping the controls.
    state.renderer.Content(
        style,
        Modifier.weight(1f, fill = false).aspectRatio(1f).semantics {
            isTraversalGroup = true
            traversalIndex = 1f
        },
        emphasis = state.emphasis,
        arrow = state.arrow,
        reduceMotion = state.reduceMotion,
        summary = summary,
        freeViewRotation = freeViewRotation,
        strings = strings,
    )
}

/** The shared transport's frame cap ([sharedFrameDelta]), kept here for the Demonstration's tests. */
internal fun frameDelta(
    now: Long,
    last: Long,
    speed: PlaybackSpeed,
): Long = sharedFrameDelta(now, last, speed)
