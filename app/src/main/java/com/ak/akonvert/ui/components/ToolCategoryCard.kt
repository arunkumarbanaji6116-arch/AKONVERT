package com.ak.akonvert.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.ui.theme.AkonvertTheme

fun ToolCategory.icon(): ImageVector = when (this) {
    ToolCategory.IMAGE -> Icons.Rounded.Image
    ToolCategory.PDF -> Icons.Rounded.PictureAsPdf
    ToolCategory.VIDEO -> Icons.Rounded.Videocam
    ToolCategory.AUDIO -> Icons.Rounded.Audiotrack
    ToolCategory.DOCUMENT -> Icons.Rounded.Description
    ToolCategory.ARCHIVE -> Icons.Rounded.FolderZip
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolCategoryCard(
    category: ToolCategory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography
    val accent = appColors.accentFor(category)

    LiquidGlassCard(
        modifier = modifier
            .fillMaxWidth()
            .fillMaxHeight(),
        accentTint = accent,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(shapes.iconContainer)
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.36f), shapes.iconContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = category.icon(),
                    contentDescription = category.title,
                    tint = accent,
                    modifier = Modifier.size(spacing.iconLarge)
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = appColors.textSecondary,
                modifier = Modifier.size(spacing.iconSmall)
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Text(
                text = category.title,
                style = typography.cardTitle,
                color = appColors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = category.subtitle,
                style = typography.secondary,
                color = appColors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            category.primaryFormats.forEach { format ->
                FormatChip(label = format, accent = accent)
            }
        }
    }
}

@Composable
fun FormatChip(
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(AkonvertTheme.shapes.chip)
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.28f), AkonvertTheme.shapes.chip)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            style = AkonvertTheme.typography.fileMetadata,
            color = accent
        )
    }
}
