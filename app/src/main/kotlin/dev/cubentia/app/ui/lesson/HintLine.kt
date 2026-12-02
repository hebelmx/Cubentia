package dev.cubentia.app.ui.lesson

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.cubentia.app.render.CubeRenderer
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.toItems
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.playback.Demonstration
import dev.cubentia.domain.tutor.HintRung

/**
 * The Hint Ladder's line for the shown rung (FR-11, UX-DR9): the conceptual clue, the target line or
 * the Demonstration line, already resolved from `HintLadder.line`. Primary ink in a polite live
 * region, so each climb is announced; nothing at rung 0 ([text] null).
 */
@Composable
internal fun HintLine(
    text: String?,
    modifier: Modifier = Modifier,
) {
    if (text == null) return
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = CubentiaTheme.tokens.inkPrimary,
        modifier = modifier.testTag("lesson:hint:line").semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * The Hint button's action: dispatches `HintRequested` and draws its presentation; when that climb
 * takes the shown rung (`SessionState.shownRung`) from [HintRung.TARGET] to [HintRung.DEMONSTRATION], plays the shown step's Moves on the net from the step's authored
 * start in [demonstration] ([demonstrateOnNet]), then snaps back to the session's state. The
 * playback dispatches nothing: the session's revision and undo history stay as they are. The caller
 * runs it as a cancellable job and stops it before any other session interaction.
 */
internal suspend fun climbHintLadder(
    host: SessionHost,
    renderer: CubeRenderer,
    demonstration: Demonstration,
    reduceMotion: Boolean,
    onMove: (Move?) -> Unit = {},
    onShown: (CubeState?) -> Unit = {},
) {
    val before = host.state.value.shownRung
    val transition = host.dispatch(SessionEvent::HintRequested)
    renderer.submit(transition.presentation.toItems())
    val landed = transition.state
    if (before == HintRung.TARGET && landed.shownRung == HintRung.DEMONSTRATION) {
        demonstrateStep(host, renderer, demonstration, landed.stepIndex, reduceMotion, onMove, onShown)
    }
}

/**
 * Plays step [stepIndex]'s Moves on the net from the step's authored start in [demonstration]
 * ([demonstrateOnNet]); dispatches nothing. Used by the Hint Ladder's top rung and by adaptive
 * assistance's demonstrate level. The caller runs it as a cancellable job.
 */
internal suspend fun demonstrateStep(
    host: SessionHost,
    renderer: CubeRenderer,
    demonstration: Demonstration,
    stepIndex: Int,
    reduceMotion: Boolean,
    onMove: (Move?) -> Unit = {},
    onShown: (CubeState?) -> Unit = {},
) {
    demonstration.steps.getOrNull(stepIndex)?.let { shown ->
        val from = demonstration.start.apply(demonstration.moves.take(shown.firstMove))
        demonstrateOnNet(host, renderer, from, shown.moves, reduceMotion, onMove, onShown)
    }
}
