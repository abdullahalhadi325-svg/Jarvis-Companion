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
    // Clean minimal dark base (ChatGPT/Gemini style — zero glass, zero blur)
    val Background = Color(0xFF0E0F12)
    val BackgroundDeep = Color(0xFF0B0C0F)
    val Surface = Color(0xFF17191E)
    val SurfaceContainer = Color(0xFF1C1F26)
    val SurfaceElevated = Color(0xFF22262E)

    // Solid surface aliases (legacy symbol names retained for compatibility)
    val GlassBase = Color(0xFF17191E)
    val GlassBorder = Color(0xFF262A33)
    val GlassBorderStrong = Color(0xFF333845)
    val GlassHighlight = Color(0xFF20242C)
    val GlassBar = Color(0xFF121419)

    // Flat slate aliases (no aurora blobs)
    val AuroraSlate = Color(0xFF0E0F12)
    val AuroraCharcoal = Color(0xFF0E0F12)
    val AuroraGoldTint = Color(0x14F2B544)

    val Outline = Color(0xFF262A33)
    val OutlineStrong = Color(0xFF353B48)

    // Orb-matched warm gold accent (preserved verbatim)
    val AccentGold = Color(0xFFF2B544)
    val AccentGoldSoft = Color(0xFFDFC17F)
    val AccentGoldDim = Color(0x26F2B544)
    val OnAccent = Color(0xFF0E0F12)

    // Restrained semantic status tones
    val StatusActive = Color(0xFFF2B544)
    val StatusSafe = Color(0xFF5FB892)
    val StatusWarning = Color(0xFFE5A445)
    val StatusInfo = Color(0xFF8AA8D6)

    val TextPrimary = Color(0xFFF5F6F8)
    val TextSecondary = Color(0xFFA0A5B2)
    val TextMuted = Color(0xFF6F7583)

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
