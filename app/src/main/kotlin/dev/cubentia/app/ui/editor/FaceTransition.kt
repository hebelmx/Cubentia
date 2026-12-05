package dev.cubentia.app.ui.editor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.ui.lesson.rememberReduceMotion
import dev.cubentia.app.ui.theme.CubentiaTheme
import kotlinx.coroutines.delay
import dev.cubentia.domain.text.Text as ContentText

/** How long the face auto-advance is leaving stays shown (GH #546). */
internal const val FACE_HOLD_MS = 700L

/** How long the cross-fade to the next face takes, after the hold. */
internal const val FACE_FADE_MS = 300

/** How long the face-done line shows. */
private const val FACE_DONE_MS = 1_500L

/** One auto-advance from face [from] to face [to] (URFDLB indices) still being shown. */
private class FaceStep(
    val from: Int,
    val to: Int,
) {
    var fading by mutableStateOf(false)
    val fade = Animatable(0f)
}

/**
 * The one-face view's transition when auto-advance changes the shown face (GH #546), shared by Scan review and the
 * Manual Cube Editor. The screen's selection and face move on at once; only the displayed face lags: [from] stays shown
 * for [FACE_HOLD_MS], then cross-fades to [to] in [FACE_FADE_MS] (under reduce motion it swaps after the hold). While it
 * [running]s the screen ignores palette and sticker taps. Not persisted, so a recreated screen shows the next face.
 *
 * Every query takes the screen's current face: a step that no longer leads there counts for nothing.
 */
@Stable
internal class FaceTransition {
    private var step: FaceStep? by mutableStateOf(null)

    /** Holds face [from] before showing face [to]; nothing happens when they are the same face. */
    fun start(
        from: Int,
        to: Int,
    ) {
        if (from != to) step = FaceStep(from, to)
    }

    /** Ends any transition at once (a face tab, a problem line or paint mode). */
    fun cancel() {
        step = null
    }

    /** Whether the transition to [face] is still being shown. */
    fun running(face: Int): Boolean = step?.to == face

    /** The face to display while the screen is on [face]: the one being left until the cross-fade starts. */
    fun shown(face: Int): Int = step?.takeIf { it.to == face && !it.fading }?.from ?: face

    /** The face fading out over [face]; null outside the cross-fade. */
    fun outgoing(face: Int): Int? = step?.takeIf { it.to == face && it.fading }?.from

    /** The opacity of the face fading out over [face]; 0 outside the cross-fade. */
    fun outgoingAlpha(face: Int): Float = step?.takeIf { it.to == face && it.fading }?.let { 1f - it.fade.value } ?: 0f

    /** Plays each step as it starts: the hold, then the cross-fade unless [reduceMotion]. */
    @Composable
    fun Play(reduceMotion: Boolean) {
        val playing = step
        LaunchedEffect(playing) {
            if (playing == null) return@LaunchedEffect
            delay(FACE_HOLD_MS)
            if (!reduceMotion) {
                playing.fading = true
                playing.fade.animateTo(1f, tween(FACE_FADE_MS))
            }
            if (step === playing) step = null
        }
    }
}

/**
 * The one-face view's box while the screen is on [face]: draws [content] for the face [transition] displays and, during
 * the cross-fade, the face being left fading out over it (`outgoing`, which must take no taps and play no cue; TalkBack
 * skips it). The face underneath stays opaque, so the two blend without letting the page show through.
 * [content] is the same composition before, during and after a transition, so the net keeps the cues it has played.
 */
@Composable
internal fun FaceTransitionBox(
    transition: FaceTransition,
    face: Int,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(face: Int, outgoing: Boolean) -> Unit,
) {
    transition.Play(rememberReduceMotion())
    Box(modifier) {
        Box(Modifier.matchParentSize()) {
            content(transition.shown(face), false)
        }
        transition.outgoing(face)?.let { leaving ->
            key(leaving) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { alpha = transition.outgoingAlpha(face) }
                        .clearAndSetSemantics { testTag = "faceTransition:outgoing" },
                ) {
                    content(leaving, true)
                }
            }
        }
    }
}

/**
 * The face-done line ("Front done ✓ → Right", tagged [tag]) for about 1.5 s per [event], in a slot whose height is
 * always kept so the layout never moves; a polite live region that TalkBack reads as "Front face done. Right face next."
 */
@Composable
internal fun FaceDoneLine(
    event: FaceDone?,
    faceNames: List<String>,
    strings: ContentStrings,
    tag: String,
) {
    var shown by remember { mutableStateOf<FaceDone?>(null) }
    LaunchedEffect(event) {
        if (event == null) return@LaunchedEffect
        shown = event
        delay(FACE_DONE_MS)
        shown = null
    }
    val done = shown
    val args = done?.let { mapOf("face" to faceNames[it.face], "next" to faceNames[it.next]) }
    // The slot always holds one line of text (blank while hidden), so showing the line never moves the layout.
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            if (args == null) " " else strings.resolve(ContentText("msg.editor.face-done", args)),
            color = CubentiaTheme.tokens.inkSecondary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            modifier =
                if (args == null) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    val spoken = strings.resolve(ContentText("msg.editor.face-done-spoken", args))
                    Modifier.testTag(tag).semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = spoken
                    }
                },
        )
    }
}
