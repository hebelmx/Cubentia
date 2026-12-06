package dev.cubentia.app.ui.components

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.sp

private val SMALLEST_TAB_LABEL = 8.sp

/**
 * A navigation bar label on one line: it keeps the bar's type and shrinks only when the word does not fit its tab, as
 * "Library" at 320 dp and 200% font (GH #558).
 */
@Composable
internal fun TabLabel(text: String) {
    Text(
        text = text,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(minFontSize = SMALLEST_TAB_LABEL, maxFontSize = LocalTextStyle.current.fontSize),
    )
}
