package com.ak.akonvert.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.utils.FormatUtils

@Composable
fun RecentConversionRow(
    record: ConversionRecord,
    modifier: Modifier = Modifier
) {
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    val accent = appColors.accentFor(record.category)
    val statusColor = when (record.status) {
        ConversionStatus.COMPLETED -> appColors.success
        ConversionStatus.FAILED -> appColors.error
        ConversionStatus.CANCELLED -> appColors.textMuted
    }

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        accentTint = accent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(shapes.iconContainer)
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.34f), shapes.iconContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = record.category.icon(),
                    contentDescription = record.category.title,
                    tint = accent,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }

            Spacer(modifier = Modifier.width(spacing.md))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.targetFileName,
                    style = typography.cardTitle,
                    color = appColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${record.sourceFormat} -> ${record.targetFormat} • ${FormatUtils.formatBytes(record.outputSizeBytes)}",
                    style = typography.fileMetadata,
                    color = appColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = FormatUtils.formatTimestamp(record.timestampMillis),
                    style = typography.secondary,
                    color = appColors.textMuted
                )
            }

            Spacer(modifier = Modifier.width(spacing.sm))

            Icon(
                imageVector = if (record.status == ConversionStatus.COMPLETED) {
                    Icons.Rounded.CheckCircle
                } else {
                    Icons.Rounded.ErrorOutline
                },
                contentDescription = record.status.name,
                tint = statusColor,
                modifier = Modifier.size(spacing.iconSmall)
            )
        }
    }
}

@Composable
fun EmptyStateCard(
    title: String,
    subtitle: String,
    icon: ImageVector = Icons.Rounded.History,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    LiquidGlassCard(
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(shapes.iconContainer)
                    .background(colorScheme.primaryContainer)
                    .border(1.dp, colorScheme.primary.copy(alpha = 0.30f), shapes.iconContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = subtitle,
                    style = typography.secondary,
                    color = appColors.textSecondary
                )
            }
        }
    }
}
