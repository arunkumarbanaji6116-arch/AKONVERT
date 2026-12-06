package com.ak.akonvert.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ak.akonvert.R
import com.ak.akonvert.ui.theme.AkonvertTheme

/**
 * Official AKONVERT brand logo rendered from drawable resource inside a sleek Liquid Glass frame.
 */
@Composable
fun AkLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val tileShape = RoundedCornerShape(size * 0.24f)

    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = 8.dp,
                shape = tileShape,
                ambientColor = colorScheme.primary.copy(alpha = 0.28f),
                spotColor = appColors.cyanAccent.copy(alpha = 0.24f)
            )
            .clip(tileShape)
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        appColors.cyanAccent.copy(alpha = 0.72f),
                        colorScheme.primary.copy(alpha = 0.55f)
                    )
                ),
                shape = tileShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.akonvert_logo),
            contentDescription = "AKONVERT logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
fun AkonvertBrandHeader(
    greeting: String,
    modifier: Modifier = Modifier
) {
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val typography = AkonvertTheme.typography

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            AkLogoMark(size = 50.dp)
            Spacer(modifier = Modifier.width(spacing.md))
            Column {
                Text(
                    text = greeting,
                    style = typography.fileMetadata,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "AKONVERT",
                    style = typography.screenTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = "Convert. Transform. Simplify.",
                    style = typography.secondary,
                    color = appColors.textSecondary
                )
            }
        }
        Spacer(modifier = Modifier.width(spacing.sm))
        LocalOnlyBadge()
    }
}

@Composable
fun LocalOnlyBadge(modifier: Modifier = Modifier) {
    val appColors = AkonvertTheme.colors

    LiquidGlassPill(
        modifier = modifier,
        accent = appColors.cyanAccent,
        selected = true
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = "On-device processing",
            tint = appColors.cyanAccent,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = "On-device",
            style = AkonvertTheme.typography.fileMetadata,
            color = appColors.textPrimary
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = AkonvertTheme.typography.sectionHeading,
            color = AkonvertTheme.colors.textPrimary
        )
        if (actionLabel != null && onActionClick != null) {
            TextButton(onClick = onActionClick) {
                Text(
                    text = actionLabel,
                    style = AkonvertTheme.typography.button,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
