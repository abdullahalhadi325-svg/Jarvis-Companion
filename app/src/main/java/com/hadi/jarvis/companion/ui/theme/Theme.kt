package com.hadi.jarvis.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val JarvisColorScheme = darkColorScheme(
    primary = JarvisColors.AccentGold,
    onPrimary = JarvisColors.OnAccent,
    secondary = JarvisColors.SurfaceElevated,
    onSecondary = JarvisColors.TextPrimary,
    background = JarvisColors.Background,
    onBackground = JarvisColors.TextPrimary,
    surface = JarvisColors.Surface,
    onSurface = JarvisColors.TextPrimary,
    surfaceVariant = JarvisColors.SurfaceContainer,
    onSurfaceVariant = JarvisColors.TextSecondary,
    outline = JarvisColors.Outline,
    outlineVariant = JarvisColors.OutlineStrong,
    error = JarvisColors.Error,
    onError = JarvisColors.OnError,
)

@Composable
fun JarvisCompanionTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content,
    )
}
