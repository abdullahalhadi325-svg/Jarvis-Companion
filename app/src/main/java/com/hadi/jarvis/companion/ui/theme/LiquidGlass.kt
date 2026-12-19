package com.hadi.jarvis.companion.ui.theme

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Clean flat dark backdrop (no aurora blobs, no blur shaders).
 */
@Composable
fun JarvisBackdrop(
    modifier: Modifier = Modifier,
    goldGlowCenterYFraction: Float = 0.24f,
    goldGlowStrength: Float = 1.0f,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(JarvisColors.Background),
        content = content,
    )
}

/**
 * No-op blur modifier (liquid glass blur removed intentionally for minimal flat UI).
 */
fun Modifier.optionalGlassBlur(radiusDp: Float = 0f): Modifier = this

/**
 * Subtle tactile press-scale animation that honors reduced-motion and battery saver.
 */
fun Modifier.pressScale(interactionSource: MutableInteractionSource): Modifier = composed {
    val appearance = LocalJarvisAppearance.current
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && appearance.effectiveMotion) 0.98f else 1f,
        animationSpec = spring(stiffness = 750f, dampingRatio = 0.8f),
        label = "press_scale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Clean solid dark surface card with subtle 1dp border. Zero blur, zero translucency, zero liquid glass.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(JarvisRadius.md),
    accentBorder: Boolean = false,
    errorBorder: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(JarvisSpacing.md),
    content: @Composable ColumnScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val borderColor = when {
        errorBorder -> JarvisColors.Error.copy(alpha = 0.7f)
        accentBorder -> JarvisColors.AccentGold.copy(alpha = 0.5f)
        else -> JarvisColors.Outline
    }

    val clickableModifier = if (onClick != null) {
        Modifier
            .pressScale(interactionSource)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(color = JarvisColors.AccentGold.copy(alpha = 0.14f)),
                onClick = onClick,
            )
    } else {
        Modifier.clip(shape)
    }

    Surface(
        modifier = modifier.then(clickableModifier),
        shape = shape,
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            content = content,
        )
    }
}

@Composable
fun GlassPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    accent: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor = when {
        !enabled -> JarvisColors.SurfaceContainer
        accent -> JarvisColors.AccentGold
        danger -> JarvisColors.Error.copy(alpha = 0.16f)
        selected -> JarvisColors.AccentGoldDim
        else -> JarvisColors.SurfaceElevated
    }
    val contentColor = when {
        !enabled -> JarvisColors.TextMuted
        accent -> JarvisColors.OnAccent
        danger -> JarvisColors.Error
        selected -> JarvisColors.AccentGold
        else -> JarvisColors.TextPrimary
    }
    val borderColor = when {
        !enabled -> JarvisColors.Outline
        accent -> Color.Transparent
        danger -> JarvisColors.Error.copy(alpha = 0.45f)
        selected -> JarvisColors.AccentGold.copy(alpha = 0.5f)
        else -> JarvisColors.OutlineStrong
    }

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(interactionSource)
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .border(1.dp, borderColor, CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(
                    color = if (accent) Color.Black.copy(alpha = 0.15f) else JarvisColors.AccentGold.copy(alpha = 0.22f),
                ),
                onClick = onClick,
            )
            .padding(horizontal = JarvisSpacing.md, vertical = JarvisSpacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(JarvisSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun GlassStatusChip(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    dotColor: Color? = null,
    accent: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val bgColor = if (accent) {
        JarvisColors.AccentGoldDim
    } else {
        JarvisColors.SurfaceElevated
    }
    val borderColor = if (accent) {
        JarvisColors.AccentGold.copy(alpha = 0.48f)
    } else {
        JarvisColors.OutlineStrong
    }
    val textColor = if (accent) JarvisColors.AccentGoldSoft else JarvisColors.TextPrimary
    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (accent) JarvisColors.AccentGold else JarvisColors.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Box(
            modifier = modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = bgColor,
                border = BorderStroke(1.dp, borderColor),
            ) {
                content()
            }
        }
    } else {
        Surface(
            modifier = modifier,
            shape = CircleShape,
            color = bgColor,
            border = BorderStroke(1.dp, borderColor),
        ) {
            content()
        }
    }
}

@Composable
fun GlassSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    onTrailingClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = JarvisSpacing.xs, bottom = JarvisSpacing.xxs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = JarvisColors.TextSecondary,
        )
        if (trailing != null && onTrailingClick != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onTrailingClick)
                    .padding(horizontal = JarvisSpacing.xs),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.AccentGold,
                )
            }
        } else if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.AccentGoldSoft,
            )
        }
    }
}

@Composable
fun GlassEmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionTestTag: String? = null,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(JarvisSpacing.lg),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(JarvisSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(JarvisColors.AccentGoldDim)
                    .border(1.dp, JarvisColors.AccentGold.copy(alpha = 0.3f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = JarvisColors.AccentGold,
                    modifier = Modifier.size(26.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = JarvisColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = JarvisColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(JarvisSpacing.xxs))
                GlassPillButton(
                    label = actionLabel,
                    onClick = onAction,
                    accent = true,
                    modifier = if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier,
                )
            }
        }
    }
}

@Composable
fun AnimatedProgressRing(
    progress: Float?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    strokeWidth: Dp = 4.dp,
    color: Color = JarvisColors.AccentGold,
    trackColor: Color = JarvisColors.OutlineStrong,
    centerContent: @Composable BoxScope.() -> Unit = {},
) {
    val appearance = LocalJarvisAppearance.current
    val animatedProgress by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = if (appearance.effectiveMotion) 320 else 0),
        label = "ring_progress",
    )
    val spinAngle = if (progress == null && appearance.effectiveMotion) {
        val inf = rememberInfiniteTransition(label = "ring_spin")
        val a by inf.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
            label = "ring_angle",
        )
        a
    } else {
        0f
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (progress != null) {
                drawArc(
                    color = color,
                    startAngle = -90f,
                    sweepAngle = 360f * animatedProgress,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            } else {
                drawArc(
                    color = color,
                    startAngle = spinAngle - 90f,
                    sweepAngle = 92f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        centerContent()
    }
}

@Composable
fun GlassShimmerBar(
    modifier: Modifier = Modifier,
    height: Dp = 14.dp,
) {
    val appearance = LocalJarvisAppearance.current
    val shift = if (appearance.effectiveMotion) {
        val inf = rememberInfiniteTransition(label = "shimmer")
        val x by inf.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart),
            label = "shimmer_x",
        )
        x
    } else {
        0.5f
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(JarvisRadius.sm))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        JarvisColors.SurfaceElevated.copy(alpha = 0.35f),
                        JarvisColors.GlassHighlight,
                        JarvisColors.SurfaceElevated.copy(alpha = 0.35f),
                    ),
                    start = Offset(shift * 600f - 200f, 0f),
                    end = Offset(shift * 600f + 200f, 0f),
                ),
            ),
    )
}

@Composable
fun GlassBadge(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = JarvisColors.AccentGold,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.38f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
}

@Composable
fun GlassIconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = JarvisColors.AccentGold,
    size: Dp = 40.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = 0.13f))
            .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}
