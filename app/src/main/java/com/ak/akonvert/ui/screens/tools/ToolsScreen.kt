package com.ak.akonvert.ui.screens.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.engine.QueueJobState
import com.ak.akonvert.ui.components.FormatChip
import com.ak.akonvert.ui.components.LiquidGlassCard
import com.ak.akonvert.ui.components.LiquidGlassPill
import com.ak.akonvert.ui.components.icon
import com.ak.akonvert.ui.theme.AkonvertTheme

@Composable
fun ToolsScreen(
    viewModel: ToolsViewModel,
    initialCategoryId: String?,
    onToolSelected: (ConversionTool) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val queueJobs by viewModel.queueJobs.collectAsStateWithLifecycle()
    val activeQueue = queueJobs.filter { it.state == QueueJobState.QUEUED || it.state == QueueJobState.RUNNING }

    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val typography = AkonvertTheme.typography

    LaunchedEffect(initialCategoryId) {
        if (initialCategoryId != null) {
            viewModel.selectCategory(ToolCategory.fromId(initialCategoryId))
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = spacing.screenHorizontal,
            end = spacing.screenHorizontal,
            top = spacing.lg,
            bottom = spacing.floatingBottomClearance
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        item(key = "tools_title") {
            Column {
                Text(
                    text = "Tools",
                    style = typography.screenTitle,
                    color = appColors.textPrimary
                )
                Spacer(modifier = Modifier.height(spacing.xs))
                Text(
                    text = "Local-first converters, Word-to-PDF, PDF organizer, and batch queue.",
                    style = typography.body,
                    color = appColors.textSecondary
                )
            }
        }

        if (activeQueue.isNotEmpty()) {
            item(key = "active_queue_card") {
                LiquidGlassCard(
                    elevated = true,
                    accentTint = appColors.cyanAccent
                ) {
                    Text(
                        text = "Active queue (${activeQueue.size} running/pending)",
                        style = typography.cardTitle,
                        color = appColors.cyanAccent
                    )
                    activeQueue.take(3).forEach { job ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${job.toolName} • ${job.fileName}",
                                    style = typography.fileMetadata,
                                    color = appColors.textPrimary
                                )
                                Text(
                                    text = job.statusText,
                                    style = typography.secondary,
                                    color = appColors.textSecondary
                                )
                                if (job.state == QueueJobState.RUNNING) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { job.progressFraction.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = colorScheme.primary,
                                        trackColor = appColors.border
                                    )
                                }
                            }
                            IconButton(onClick = { viewModel.cancelQueueJob(job.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Cancel job",
                                    tint = appColors.error
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "category_chips") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                item(key = "all_chip") {
                    LiquidGlassPill(
                        accent = colorScheme.primary,
                        selected = state.selectedCategory == null,
                        onClick = { viewModel.selectCategory(null) }
                    ) {
                        Text(
                            text = "All",
                            style = typography.fileMetadata,
                            color = if (state.selectedCategory == null) appColors.textPrimary else appColors.textSecondary
                        )
                    }
                }
                items(ToolCategory.entries, key = { it.id }) { category ->
                    val selected = state.selectedCategory == category
                    val accent = appColors.accentFor(category)
                    LiquidGlassPill(
                        accent = accent,
                        selected = selected,
                        onClick = { viewModel.selectCategory(category) }
                    ) {
                        Text(
                            text = category.title
                                .removeSuffix(" converter")
                                .removeSuffix(" tools"),
                            style = typography.fileMetadata,
                            color = if (selected) appColors.textPrimary else appColors.textSecondary
                        )
                    }
                }
            }
        }

        items(state.tools, key = { it.id }) { tool ->
            ToolActionCard(
                tool = tool,
                onClick = { onToolSelected(tool) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolActionCard(
    tool: ConversionTool,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography
    val accent = appColors.accentFor(tool.category)

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentTint = accent,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md)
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
                    imageVector = tool.category.icon(),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tool.name,
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = tool.category.title,
                    style = typography.fileMetadata,
                    color = accent
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Open tool",
                tint = appColors.textMuted,
                modifier = Modifier.size(spacing.iconSmall)
            )
        }

        Text(
            text = tool.description,
            style = typography.secondary,
            color = appColors.textSecondary
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tool.outputFormats.forEach { fmt ->
                FormatChip(label = "-> $fmt", accent = colorScheme.primary)
            }
        }
    }
}
