package com.ak.akonvert.ui.components

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ak.akonvert.ui.theme.AkonvertTheme

/**
 * Full-screen atmospheric backdrop supplying layered Electric Blue and Cyan depth
 * beneath translucent Liquid Glass surfaces.
 */
@Composable
fun LiquidGlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colorScheme.background)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(appColors.ambientGlowPrimary, Color.Transparent),
                    center = Offset(w * 0.16f, h * 0.12f),
                    radius = w * 0.78f
                ),
                center = Offset(w * 0.16f, h * 0.12f),
                radius = w * 0.78f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(appColors.ambientGlowSecondary, Color.Transparent),
                    center = Offset(w * 0.88f, h * 0.36f),
                    radius = w * 0.68f
                ),
                center = Offset(w * 0.88f, h * 0.36f),
                radius = w * 0.68f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(appColors.ambientGlowPrimary.copy(alpha = appColors.ambientGlowPrimary.alpha * 0.65f), Color.Transparent),
                    center = Offset(w * 0.35f, h * 0.88f),
                    radius = w * 0.72f
                ),
                center = Offset(w * 0.35f, h * 0.88f),
                radius = w * 0.72f
            )
        }
        content()
    }
}

/**
 * Translucent Apple Liquid Glass card with soft reflection, specular rim border,
 * optional Android 12+ blur layer, and tactile spring press scale when clickable.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = AkonvertTheme.shapes.card,
    elevated: Boolean = false,
    accentTint: Color? = null,
    contentPadding: Dp = AkonvertTheme.spacing.lg,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val appColors = AkonvertTheme.colors
    val colorScheme = MaterialTheme.colorScheme
    val spacing = AkonvertTheme.spacing

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (onClick != null && isPressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "glassCardScale"
    )

    val baseFill = if (elevated) appColors.glassSurfaceElevated else appColors.glassSurface
    val fillBrush = remember(baseFill, appColors.glassHighlight, accentTint) {
        Brush.verticalGradient(
            colors = listOf(
                baseFill.copy(alpha = (baseFill.alpha + 0.08f).coerceAtMost(0.95f)),
                accentTint?.copy(alpha = 0.08f)?.let { tint -> baseFill } ?: baseFill
            )
        )
    }
    val specularBrush = remember(appColors.glassBorderTop, appColors.glassBorderBottom, accentTint) {
        Brush.linearGradient(
            colors = listOf(
                appColors.glassBorderTop,
                accentTint?.copy(alpha = 0.38f) ?: colorScheme.primary.copy(alpha = 0.22f),
                appColors.glassBorderBottom
            )
        )
    }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(18.dp)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (appColors.isDark) 10.dp else 6.dp,
                shape = shape,
                ambientColor = colorScheme.primary.copy(alpha = 0.16f),
                spotColor = appColors.cyanAccent.copy(alpha = 0.14f)
            )
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        // Frosted backdrop film kept separate from foreground text so typography remains sharp.
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(blurModifier)
                .background(fillBrush)
        )

        // Subtle inner top specular reflection highlight
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to appColors.glassHighlight.copy(alpha = if (appColors.isDark) 0.12f else 0.45f),
                        0.32f to Color.Transparent,
                        1f to (accentTint ?: colorScheme.primary).copy(alpha = 0.04f)
                    )
                )
                .border(width = 1.dp, brush = specularBrush, shape = shape)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.md),
            content = content
        )
    }
}

/**
 * Compact nested Liquid Glass banner for summaries, queues, and inline states.
 */
@Composable
fun LiquidGlassBanner(
    modifier: Modifier = Modifier,
    shape: Shape = AkonvertTheme.shapes.banner,
    tintColor: Color = MaterialTheme.colorScheme.primary,
    borderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(AkonvertTheme.spacing.md),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val appColors = AkonvertTheme.colors
    val effectiveBorder = borderColor ?: appColors.glassBorderTop.copy(alpha = 0.42f)

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        appColors.glassSurfaceElevated,
                        tintColor.copy(alpha = if (appColors.isDark) 0.10f else 0.08f)
                    )
                )
            )
            .border(1.dp, effectiveBorder, shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * Compact pill row styled with Liquid Glass specular highlight.
 */
@Composable
fun LiquidGlassPill(
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
    content: @Composable RowScope.() -> Unit
) {
    val appColors = AkonvertTheme.colors
    val shape = AkonvertTheme.shapes.chip
    val fillColor = if (selected) {
        accent.copy(alpha = if (appColors.isDark) 0.24f else 0.16f)
    } else {
        appColors.glassSurfaceElevated
    }
    val borderColor = if (selected) {
        accent.copy(alpha = 0.65f)
    } else {
        appColors.glassBorderTop.copy(alpha = 0.35f)
    }

    Row(
        modifier = modifier
            .clip(shape)
            .background(fillColor)
            .border(1.dp, borderColor, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content
    )
}
