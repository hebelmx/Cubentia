package dev.cubentia.app.ui.shell

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.DialogProperties
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.content.LessonCatalog
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.ui.placement.PlacementFlowViewModel
import dev.cubentia.domain.text.Text as ContentText

/**
 * Says that a passed skip-ahead check could not be saved (GH #556), over whatever the shell shows: *Try again* writes the
 * pass again, *Discard result* (or Back) gives it up. A tap outside never closes it.
 */
@Composable
internal fun SkipCheckSaveFailedDialog(
    host: SessionHost,
    catalog: LessonCatalog,
    placementFlow: PlacementFlowViewModel,
) {
    val unsaved by placementFlow.unsavedCheckPass.collectAsState()
    val content by catalog.state.collectAsState()
    val ready = content as? CatalogState.Ready ?: return
    if (unsaved.isEmpty()) return

    fun text(key: String) = ready.strings.resolve(ContentText(key))
    AlertDialog(
        onDismissRequest = placementFlow::dismissUnsavedCheckPass,
        properties = DialogProperties(dismissOnClickOutside = false),
        modifier = Modifier.testTag("skipCheck:saveFailed"),
        text = { Text(text("msg.skip-check.save-failed")) },
        confirmButton = {
            TextButton(
                onClick = { placementFlow.retryCheckPass { host.retryCheckPass(ready.bundle, it) } },
                modifier = Modifier.testTag("skipCheck:retry"),
            ) {
                Text(text("btn.skip-check.retry"))
            }
        },
        dismissButton = {
            TextButton(onClick = placementFlow::dismissUnsavedCheckPass, modifier = Modifier.testTag("skipCheck:dismiss")) {
                Text(text("btn.skip-check.dismiss"))
            }
        },
    )
}
