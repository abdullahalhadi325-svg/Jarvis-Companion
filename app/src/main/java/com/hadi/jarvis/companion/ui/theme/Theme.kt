package com.hadi.jarvis.companion.ui.theme

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

@Immutable
data class JarvisAppearanceState(
    val accentIntensity: Float = 1.0f,
    val glassOpacity: Float = 0.58f,
    val motionEnabled: Boolean = true,
    val reducedMotionBySystem: Boolean = false,
) {
    val effectiveMotion: Boolean get() = motionEnabled && !reducedMotionBySystem
    val effectiveGoldAlpha: Float get() = (accentIntensity.coerceIn(0.4f, 1.2f))
    val effectiveGlassAlpha: Float get() = glassOpacity.coerceIn(0.28f, 0.92f)
}

val LocalJarvisAppearance = staticCompositionLocalOf { JarvisAppearanceState() }

private fun buildColorScheme(accentIntensity: Float) = darkColorScheme(
    primary = JarvisColors.AccentGold.copy(
        alpha = (0.72f + 0.28f * accentIntensity.coerceIn(0.4f, 1.0f)).coerceIn(0.7f, 1f),
    ),
    onPrimary = JarvisColors.OnAccent,
    primaryContainer = JarvisColors.AccentGoldDim,
    onPrimaryContainer = JarvisColors.AccentGoldSoft,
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
    appearance: JarvisAppearanceState = JarvisAppearanceState(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val systemReduced = remember(context) { isSystemReducedMotion(context) }
    val resolved = remember(appearance, systemReduced) {
        appearance.copy(reducedMotionBySystem = systemReduced)
    }
    val scheme = remember(resolved.accentIntensity) {
        buildColorScheme(resolved.accentIntensity)
    }
    CompositionLocalProvider(LocalJarvisAppearance provides resolved) {
        MaterialTheme(
            colorScheme = scheme,
            typography = JarvisTypography,
            shapes = JarvisShapes,
            content = content,
        )
    }
}

private fun isSystemReducedMotion(context: Context): Boolean {
    val powerSave = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    }.getOrDefault(false)
    val animatorOff = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
    return powerSave || animatorOff
}
