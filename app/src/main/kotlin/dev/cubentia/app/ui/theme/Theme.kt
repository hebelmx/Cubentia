package dev.cubentia.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import dev.cubentia.application.preference.ThemeChoice

/** Maps DESIGN.md chrome and status tokens onto the M3 [ColorScheme] slots. */
fun colorSchemeOf(
    tokens: CubentiaTokens,
    dark: Boolean,
): ColorScheme {
    val scheme = if (dark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        background = tokens.surfaceBase,
        onBackground = tokens.inkPrimary,
        surface = tokens.surfaceRaised,
        onSurface = tokens.inkPrimary,
        surfaceContainerHighest = tokens.surfaceStage,
        onSurfaceVariant = tokens.inkSecondary,
        outline = tokens.hairline,
        outlineVariant = tokens.hairline,
        primary = tokens.accent,
        onPrimary = tokens.onAccent,
        error = tokens.statusInvalid,
    )
}

/** The Cubentia Material3 theme; light and dark follow the system. */
@Composable
fun CubentiaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val tokens = if (darkTheme) DarkTokens else LightTokens
    CompositionLocalProvider(
        LocalCubentiaTokens provides tokens,
        LocalCubentiaTextStyles provides CubentiaExtraTextStyles,
    ) {
        MaterialTheme(
            colorScheme = colorSchemeOf(tokens, darkTheme),
            typography = CubentiaTypography,
            shapes = CubentiaShapes,
            content = content,
        )
    }
}

/** Whether [choice] draws the dark theme: [ThemeChoice.SYSTEM] follows [systemDark] (UX-DR30). */
fun isDarkTheme(
    choice: ThemeChoice,
    systemDark: Boolean,
): Boolean =
    when (choice) {
        ThemeChoice.SYSTEM -> systemDark
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }

/** Accessors for the tokens M3 has no slot for. */
object CubentiaTheme {
    val tokens: CubentiaTokens
        @Composable @ReadOnlyComposable
        get() = LocalCubentiaTokens.current

    val textStyles: CubentiaTextStyles
        @Composable @ReadOnlyComposable
        get() = LocalCubentiaTextStyles.current
}
