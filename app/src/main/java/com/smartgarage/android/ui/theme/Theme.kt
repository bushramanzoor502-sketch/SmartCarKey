package com.smartgarage.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val Colors = darkColorScheme(
    primary = G.Amber,
    onPrimary = G.OnAmber,
    primaryContainer = G.Raised,
    onPrimaryContainer = G.Amber,
    secondary = G.Amber,
    onSecondary = G.OnAmber,
    background = G.Bg,
    onBackground = G.Text,
    surface = G.Bg,
    onSurface = G.Text,
    surfaceVariant = G.Surface,
    onSurfaceVariant = G.Muted,
    surfaceContainer = G.Surface,
    surfaceContainerHigh = G.Raised,
    surfaceContainerHighest = G.Raised,
    outline = G.Line,
    outlineVariant = G.Line,
    error = G.Red,
)

/** Dark-only by design (the reference UI has no light variant). */
@Composable
fun SmartGarageTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = AppTypography, content = content)
}
