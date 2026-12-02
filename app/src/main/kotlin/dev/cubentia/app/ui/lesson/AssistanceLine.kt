package dev.cubentia.app.ui.lesson

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.ui.beta.BetaLabel
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.Spacing
import dev.cubentia.application.session.SessionState
import dev.cubentia.domain.content.TextKey
import dev.cubentia.domain.tutor.AdaptivePolicy
import dev.cubentia.domain.tutor.AssistanceLevel

/**
 * The Assistance line, already resolved: why help changed ([text]), the *Back to my usual help* [label],
 * and the [beta] label shown while the `ADAPTIVE_ASSISTANCE` flag is BETA (AD-18), else null.
 */
internal data class AssistanceContent(
    val text: String,
    val label: String,
    val beta: String? = null,
)

/**
 * The session's Assistance line ([AdaptivePolicy.line] for its level and the shown step's mistakes), resolved; null at the usual level.
 * At the guide level [offPath] (the cube is off the authored path, so there is no next Move to show) says to Undo back instead.
 * [beta] (the `ADAPTIVE_ASSISTANCE` flag is BETA) adds the beta label.
 */
internal fun assistanceContent(
    session: SessionState,
    strings: ContentStrings,
    offPath: Boolean = false,
    beta: Boolean = false,
): AssistanceContent? =
    AdaptivePolicy.line(session.assistance, session.stepMistakes[session.stepIndex] ?: 0)?.let {
        val text = if (offPath && session.assistance == AssistanceLevel.GUIDE) strings.resolve(GUIDE_OFF_PATH) else strings.resolve(it)
        AssistanceContent(text, strings.resolve(USUAL_HELP_LABEL), if (beta) strings.resolve(BETA_LABEL) else null)
    }

/**
 * The Assistance line (FR-13, UX-DR10): one `meta` line under the step card saying why the help
 * changed, in a polite live region, with *Back to my usual help* as a text button. No dialog and no
 * red; it never switches the Teaching Mode. It decides nothing: the session's level is resolved by the caller.
 * A beta flag adds a small outlined beta label before the line (AD-18).
 */
@Composable
internal fun AssistanceLine(
    content: AssistanceContent,
    onUsualHelp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = CubentiaTheme.tokens
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Spacing.s1)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s1)) {
            content.beta?.let { beta ->
                BetaLabel(
                    text = beta,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.inkSecondary,
                    modifier = Modifier.testTag("lesson:assistance:beta"),
                )
            }
            Text(
                text = content.text,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.inkSecondary,
                modifier = Modifier.testTag("lesson:assistance").semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        TextButton(
            onClick = onUsualHelp,
            modifier = Modifier.heightIn(min = Spacing.touchMin).testTag("lesson:assistance:usual"),
        ) {
            Text(content.label, color = tokens.accent)
        }
    }
}

/** The Assistance line's *Back to my usual help* label (content text, AD-6). */
internal val USUAL_HELP_LABEL = TextKey("msg.assistance.usual-help")

/** The beta label on a feature whose flag is BETA (content text, AD-6, AD-18). */
internal val BETA_LABEL = TextKey("msg.feature.beta")

/** The guide level's line off the authored path: Undo back to it before one-Move guidance resumes (content text, AD-6). */
internal val GUIDE_OFF_PATH = TextKey("msg.assistance.guide-off-path")
