package dev.cubentia.app.ui.playback

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The announcer's test tag where no screen needs its own. */
internal const val PLAYBACK_ANNOUNCER_TAG = "playback:announce"

/** The announcer's empty time before it holds a note: over Compose's 100 ms accessibility event interval. */
private const val ANNOUNCE_GAP_MS = 150L

/** How long a MoveNote stays in the announcer, as a paint-mode announcement does. */
private const val ANNOUNCE_MS = 1_500L

/** What makes the [MoveNoteAnnouncer] speak: a Move submitted, a position reached, or another note. */
private data class Announced(
    val revision: Long,
    val position: Int,
    val note: String?,
)

/**
 * Announces the MoveNote of a playback's current Move: a visually empty polite live region that its owner places
 * outside the scrolling transport pane, after it, because TalkBack says nothing for a live region scrolled out of view
 * (#507, GH #559). [playback] identifies the playback: a new one is silent on entry. When a Move is then submitted
 * ([revision]), or the [position] or the [note] changes, it empties, holds the note after [ANNOUNCE_GAP_MS] for
 * [ANNOUNCE_MS], and empties again, so the same note twice in a row is spoken twice and a quiet announcer is never a
 * swipe stop.
 */
@Composable
internal fun MoveNoteAnnouncer(
    playback: Any,
    revision: Long,
    position: Int,
    note: String?,
    tag: String = PLAYBACK_ANNOUNCER_TAG,
) {
    val shown = Announced(revision, position, note)
    var entry by remember(playback) { mutableStateOf<Announced?>(shown) }
    var announced by remember(playback) { mutableStateOf<String?>(null) }
    LaunchedEffect(playback, shown) {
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
                Modifier.clearAndSetSemantics { testTag = tag }
            } else {
                Modifier.semantics {
                    testTag = tag
                    liveRegion = LiveRegionMode.Polite
                    contentDescription = text
                }
            },
        ),
    )
}
