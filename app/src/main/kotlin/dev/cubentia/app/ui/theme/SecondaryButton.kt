package dev.cubentia.app.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * The border color of a secondary button (DESIGN.md `button-secondary`): `ink-secondary`, at least 3:1 on every
 * surface of both themes (PO 2026-12-03, GH #508); a disabled button keeps the faint `hairline`.
 */
fun secondaryBorderColor(
    tokens: CubentiaTokens,
    enabled: Boolean,
): Color = if (enabled) tokens.inkSecondary else tokens.hairline

/** The secondary (outlined) button; every outlined button of the shipped main and camera sources is this one. */
@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        colors = colors,
        border = BorderStroke(1.dp, secondaryBorderColor(CubentiaTheme.tokens, enabled)),
        contentPadding = contentPadding,
        content = content,
    )
}
