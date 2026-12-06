package com.ak.akonvert.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.ui.screens.tools.SharedConversionPrompt
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.utils.FormatUtils

@Composable
fun ShareToConvertDialog(
    prompt: SharedConversionPrompt,
    onSelectTool: (ConversionTool) -> Unit,
    onDismiss: () -> Unit
) {
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography
    val colorScheme = MaterialTheme.colorScheme

    val summarySubtitle = if (prompt.files.size == 1) {
        val file = prompt.files.first()
        "${file.name} (${FormatUtils.formatBytes(file.sizeBytes)})"
    } else {
        val totalBytes = prompt.files.sumOf { it.sizeBytes }
        "${prompt.files.size} files (${FormatUtils.formatBytes(totalBytes)})"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.glassSurfaceElevated,
        shape = shapes.card,
        icon = { AkLogoMark(size = 48.dp) },
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.xs)
            ) {
                Text(
                    text = "Convert with AKONVERT",
                    style = typography.sectionHeading,
                    color = appColors.textPrimary
                )
                Text(
                    text = summarySubtitle,
                    style = typography.fileMetadata,
                    color = appColors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                Text(
                    text = "Choose a conversion tool",
                    style = typography.fileMetadata,
                    color = appColors.textSecondary
                )
                prompt.recommendedTools.forEach { tool ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.banner)
                            .background(appColors.surfaceElevated)
                            .border(1.dp, appColors.border, shapes.banner)
                            .clickable { onSelectTool(tool) }
                            .padding(spacing.md),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tool.name,
                                style = typography.cardTitle,
                                color = appColors.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = tool.outputFormats.joinToString(" · "),
                                style = typography.fileMetadata,
                                color = colorScheme.primary
                            )
                        }
                        Text(
                            text = tool.description,
                            style = typography.body,
                            color = appColors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = appColors.textSecondary)
            }
        }
    )
}
