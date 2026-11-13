package com.smartgarage.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Teal700,
    onPrimary = Color_White,
    primaryContainer = Teal200,
    onPrimaryContainer = Color_DarkText,
    secondary = Amber400,
    onSecondary = Color_DarkText,
    background = LightBg,
    onBackground = Color_DarkText,
    surface = LightSurface,
    onSurface = Color_DarkText,
    surfaceVariant = LightSurfaceVariant,
    error = Danger,
)

private val DarkColors = darkColorScheme(
    primary = Teal500,
    onPrimary = Color_DarkText,
    primaryContainer = Teal700,
    onPrimaryContainer = Teal200,
    secondary = Amber400,
    onSecondary = Color_DarkText,
    background = DarkBg,
    onBackground = Color_LightText,
    surface = DarkSurface,
    onSurface = Color_LightText,
    surfaceVariant = DarkSurfaceVariant,
    error = Danger,
)

@Composable
fun SmartGarageTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content,
    )
}
