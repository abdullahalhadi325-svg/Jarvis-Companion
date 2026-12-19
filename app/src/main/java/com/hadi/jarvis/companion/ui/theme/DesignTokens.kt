package com.hadi.jarvis.companion.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hadi.jarvis.companion.R

object JarvisColors {
    // Near-black obsidian base
    val Background = Color(0xFF0A0A0B)
    val BackgroundDeep = Color(0xFF060607)
    val Surface = Color(0xFF121316)
    val SurfaceContainer = Color(0xFF191B20)
    val SurfaceElevated = Color(0xFF23262E)

    // Translucent liquid-glass surface bases
    val GlassBase = Color(0xFF1B1D23)
    val GlassBorder = Color(0x28FFFFFF)
    val GlassBorderStrong = Color(0x3DFFFFFF)
    val GlassHighlight = Color(0x1CFFFFFF)
    val GlassBar = Color(0xFF101115)

    // Subtle dark aurora stops (faint, never oily/red)
    val AuroraSlate = Color(0xFF151926)
    val AuroraCharcoal = Color(0xFF0D0E12)
    val AuroraGoldTint = Color(0x1EF2B544)

    val Outline = Color(0xFF2A2D36)
    val OutlineStrong = Color(0xFF424652)

    // Orb-matched warm gold accent (preserved verbatim)
    val AccentGold = Color(0xFFF2B544)
    val AccentGoldSoft = Color(0xFFDFC17F)
    val AccentGoldDim = Color(0x33F2B544)
    val OnAccent = Color(0xFF0A0A0B)

    // Clean semantic status tones (restrained, not neon/lime)
    val StatusActive = Color(0xFFF2B544)
    val StatusSafe = Color(0xFF6BBF9B)
    val StatusWarning = Color(0xFFE5A445)
    val StatusInfo = Color(0xFF8AA8D6)

    val TextPrimary = Color(0xFFF8F8FA)
    val TextSecondary = Color(0xFF9EA2AE)
    val TextMuted = Color(0xFF727684)

    val Error = Color(0xFFEB5757)
    val OnError = Color(0xFFFFFFFF)
}

object JarvisSpacing {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 32.dp
    val xxl = 48.dp
}

object JarvisRadius {
    val sm = 10.dp
    val md = 16.dp
    val lg = 22.dp
    val xl = 26.dp
    val pill = 28.dp
}

val JarvisShapes = Shapes(
    small = RoundedCornerShape(JarvisRadius.sm),
    medium = RoundedCornerShape(JarvisRadius.md),
    large = RoundedCornerShape(JarvisRadius.lg),
    extraLarge = RoundedCornerShape(JarvisRadius.xl),
)

val DisplayFontFamily = FontFamily(
    Font(R.font.outfit, FontWeight.Normal),
    Font(R.font.outfit, FontWeight.Medium),
    Font(R.font.outfit, FontWeight.SemiBold),
    Font(R.font.outfit, FontWeight.Bold),
)

val BodyFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
)

val JarvisTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.6).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = DisplayFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.1.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.1.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.25.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = BodyFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp,
    ),
)
