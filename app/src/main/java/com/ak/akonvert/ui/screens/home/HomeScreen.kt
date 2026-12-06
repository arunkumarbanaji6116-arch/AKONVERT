package com.ak.akonvert.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.ui.components.AkonvertBrandHeader
import com.ak.akonvert.ui.components.EmptyStateCard
import com.ak.akonvert.ui.components.LiquidGlassBanner
import com.ak.akonvert.ui.components.LiquidGlassCard
import com.ak.akonvert.ui.components.RecentConversionRow
import com.ak.akonvert.ui.components.SearchBarField
import com.ak.akonvert.ui.components.SectionHeader
import com.ak.akonvert.ui.components.ToolCategoryCard
import com.ak.akonvert.ui.components.icon
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.utils.FormatUtils
import com.ak.akonvert.utils.GreetingUtils

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onCategoryClick: (ToolCategory) -> Unit,
    onToolClick: (ConversionTool) -> Unit,
    onOpenMyFiles: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenTools: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val greeting = remember { GreetingUtils.greetingForTime() }
    val spacing = AkonvertTheme.spacing

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 720.dp) 3 else 2
        val categoryRows = remember(state.categories, columns) {
            state.categories.chunked(columns)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                top = spacing.lg,
                bottom = spacing.floatingBottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.lg)
        ) {
            item(key = "header") {
                AkonvertBrandHeader(
                    greeting = greeting,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item(key = "search") {
                SearchBarField(
                    query = state.searchQuery,
                    onQueryChange = viewModel::onSearchQueryChanged
                )
            }

            item(key = "workspace_banner") {
                WorkspaceStatusBanner(
                    fileCount = state.localOutputCount,
                    totalBytes = state.localOutputBytes,
                    onClick = onOpenMyFiles
                )
            }

            item(key = "tools_header") {
                Spacer(modifier = Modifier.height(spacing.xs))
                SectionHeader(
                    title = "Conversion suites",
                    actionLabel = "All tools",
                    onActionClick = onOpenTools,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (state.categories.isEmpty()) {
                item(key = "no_category_match") {
                    EmptyStateCard(
                        title = "No matching tools",
                        subtitle = "Try searching for PNG, PDF, MP4, MP3, Markdown, or ZIP.",
                        icon = Icons.Rounded.SearchOff
                    )
                }
            } else {
                items(
                    items = categoryRows,
                    key = { row -> row.joinToString("_") { it.id } }
                ) { rowItems ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(spacing.md)
                    ) {
                        rowItems.forEach { category ->
                            ToolCategoryCard(
                                category = category,
                                onClick = { onCategoryClick(category) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(columns - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            if (state.searchQuery.isNotBlank() && state.matchingTools.isNotEmpty()) {
                item(key = "matching_tools_header") {
                    Spacer(modifier = Modifier.height(spacing.xs))
                    SectionHeader(
                        title = "Matching actions (${state.matchingTools.size})",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                items(
                    items = state.matchingTools,
                    key = { "tool_${it.id}" }
                ) { tool ->
                    QuickToolMatchRow(
                        tool = tool,
                        onClick = { onToolClick(tool) }
                    )
                }
            }

            if (state.searchQuery.isNotBlank() && state.matchingFiles.isNotEmpty()) {
                item(key = "matching_files_header") {
                    Spacer(modifier = Modifier.height(spacing.xs))
                    SectionHeader(
                        title = "Matching local files (${state.matchingFiles.size})",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                items(
                    items = state.matchingFiles,
                    key = { "file_${it.id}" }
                ) { file ->
                    QuickFileMatchRow(
                        file = file,
                        onClick = onOpenMyFiles
                    )
                }
            }

            item(key = "recent_header") {
                Spacer(modifier = Modifier.height(spacing.xs))
                SectionHeader(
                    title = "Recent conversions",
                    actionLabel = if (state.recentConversions.isNotEmpty()) "See all" else null,
                    onActionClick = onOpenHistory,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (state.recentConversions.isEmpty()) {
                item(key = "recent_empty") {
                    EmptyStateCard(
                        title = "No recent conversions yet",
                        subtitle = "Select any conversion suite above to inspect and convert a local file.",
                        icon = Icons.Rounded.History
                    )
                }
            } else {
                items(
                    items = state.recentConversions,
                    key = { "recent_${it.id}" }
                ) { record ->
                    RecentConversionRow(record = record)
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(spacing.sm))
            }
        }
    }
}

@Composable
private fun WorkspaceStatusBanner(
    fileCount: Int,
    totalBytes: Long,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val typography = AkonvertTheme.typography

    LiquidGlassBanner(
        modifier = Modifier.fillMaxWidth(),
        tintColor = appColors.cyanAccent,
        contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = appColors.cyanAccent,
                modifier = Modifier.size(spacing.iconSmall)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Local AKONVERT workspace",
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = if (fileCount == 0) {
                        "No imported or output files yet • Tap to open My Files"
                    } else {
                        "$fileCount local file(s) • ${FormatUtils.formatBytes(totalBytes)}"
                    },
                    style = typography.secondary,
                    color = appColors.textSecondary
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Open My Files",
                tint = appColors.textMuted,
                modifier = Modifier.size(spacing.iconSmall)
            )
        }
    }
}

@Composable
private fun QuickToolMatchRow(
    tool: ConversionTool,
    onClick: () -> Unit
) {
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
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
            Icon(
                imageVector = tool.category.icon(),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(spacing.iconSmall)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tool.name,
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = "${tool.category.title} • ${tool.outputFormats.joinToString(", ")}",
                    style = typography.secondary,
                    color = appColors.textSecondary
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = appColors.textMuted,
                modifier = Modifier.size(spacing.iconSmall)
            )
        }
    }
}

@Composable
private fun QuickFileMatchRow(
    file: LocalFileItem,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val typography = AkonvertTheme.typography

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentTint = colorScheme.primary,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = colorScheme.primary,
                modifier = Modifier.size(spacing.iconSmall)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = "${file.extension} • ${FormatUtils.formatBytes(file.sizeBytes)}",
                    style = typography.fileMetadata,
                    color = appColors.textSecondary
                )
            }
        }
    }
}
