package com.navai.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = AccessibleYellow,
    onPrimary = OnAccessibleYellow,
    primaryContainer = DarkSurfaceVariant,
    onPrimaryContainer = AccessibleYellow,
    secondary = AccessibleCyan,
    onSecondary = OnAccessibleCyan,
    secondaryContainer = DarkSurfaceVariant,
    onSecondaryContainer = AccessibleCyan,
    tertiary = AccessibleGreen,
    onTertiary = OnAccessibleGreen,
    background = DarkBackground,
    onBackground = HighContrastTextPrimary,
    surface = DarkSurface,
    onSurface = HighContrastTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = HighContrastTextSecondary,
    error = AccessibleRed,
    onError = OnAccessibleRed,
    outline = HighContrastBorder
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF003882),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E3FF),
    onPrimaryContainer = Color(0xFF001B3E),
    secondary = Color(0xFF005AC1),
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFF006C4C),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFF5F7FA),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE2E7F0),
    onSurfaceVariant = Color(0xFF1E293B),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    outline = Color(0xFF475569)
)

@Composable
fun NavAITheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // Default to DarkColorScheme for maximum accessibility and contrast for visual impairment
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
