package com.ak.akonvert.ui.screens.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.engine.QueueJobState
import com.ak.akonvert.ui.components.EmptyStateCard
import com.ak.akonvert.ui.components.LiquidGlassBanner
import com.ak.akonvert.ui.components.LiquidGlassCard
import com.ak.akonvert.ui.components.LiquidGlassPill
import com.ak.akonvert.ui.components.RecentConversionRow
import com.ak.akonvert.ui.theme.AkonvertTheme

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showClearDialog by remember { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            containerColor = appColors.glassSurfaceElevated,
            shape = shapes.card,
            title = {
                Text(
                    text = "Clear conversion history?",
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
            },
            text = {
                Text(
                    text = "This removes conversion log entries from local SQLite history without deleting your output files.",
                    style = typography.body,
                    color = appColors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllHistory()
                        showClearDialog = false
                    }
                ) {
                    Text("Clear", style = typography.button, color = appColors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("Cancel", style = typography.button, color = colorScheme.primary)
                }
            }
        )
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
        item(key = "history_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "History & Queue",
                        style = typography.screenTitle,
                        color = appColors.textPrimary
                    )
                    Text(
                        text = "Live conversion queue & local device conversion log.",
                        style = typography.body,
                        color = appColors.textSecondary
                    )
                }
                if (state.records.isNotEmpty()) {
                    IconButton(onClick = { showClearDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Clear history",
                            tint = appColors.error
                        )
                    }
                }
            }
        }

        if (state.queueJobs.isNotEmpty()) {
            item(key = "queue_section") {
                LiquidGlassCard(
                    elevated = true,
                    accentTint = appColors.cyanAccent
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Conversion queue (${state.queueJobs.size})",
                            style = typography.cardTitle,
                            color = appColors.cyanAccent
                        )
                        if (state.queueJobs.any {
                                it.state != QueueJobState.QUEUED && it.state != QueueJobState.RUNNING
                            }
                        ) {
                            TextButton(onClick = viewModel::clearFinishedQueueJobs) {
                                Text("Clear finished", style = typography.fileMetadata, color = colorScheme.primary)
                            }
                        }
                    }

                    state.queueJobs.take(8).forEach { job ->
                        val tint = when (job.state) {
                            QueueJobState.COMPLETED -> appColors.success
                            QueueJobState.FAILED -> appColors.error
                            QueueJobState.CANCELLED -> appColors.textMuted
                            QueueJobState.RUNNING -> colorScheme.primary
                            QueueJobState.QUEUED -> appColors.cyanAccent
                        }
                        LiquidGlassBanner(
                            modifier = Modifier.fillMaxWidth(),
                            tintColor = tint,
                            borderColor = tint.copy(alpha = 0.35f)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${job.toolName} • ${job.fileName}",
                                            style = typography.fileMetadata,
                                            color = appColors.textPrimary
                                        )
                                        Text(
                                            text = "${job.state.name} • ${job.statusText}",
                                            style = typography.secondary,
                                            color = tint
                                        )
                                    }
                                    if (job.state == QueueJobState.QUEUED || job.state == QueueJobState.RUNNING) {
                                        IconButton(onClick = { viewModel.cancelQueueJob(job.id) }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Cancel",
                                                tint = appColors.error
                                            )
                                        }
                                    }
                                }
                                if (job.state == QueueJobState.RUNNING) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    LinearProgressIndicator(
                                        progress = { job.progressFraction.coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = colorScheme.primary,
                                        trackColor = appColors.border
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "history_filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                item(key = "filter_all") {
                    LiquidGlassPill(
                        accent = colorScheme.primary,
                        selected = state.filter == null,
                        onClick = { viewModel.setFilter(null) }
                    ) {
                        Text(
                            text = "All",
                            style = typography.fileMetadata,
                            color = if (state.filter == null) appColors.textPrimary else appColors.textSecondary
                        )
                    }
                }
                items(
                    listOf(ConversionStatus.COMPLETED, ConversionStatus.FAILED, ConversionStatus.CANCELLED),
                    key = { it.name }
                ) { status ->
                    val selected = state.filter == status
                    val accent = when (status) {
                        ConversionStatus.COMPLETED -> appColors.success
                        ConversionStatus.FAILED -> appColors.error
                        ConversionStatus.CANCELLED -> appColors.textSecondary
                    }
                    LiquidGlassPill(
                        accent = accent,
                        selected = selected,
                        onClick = { viewModel.setFilter(status) }
                    ) {
                        Text(
                            text = status.name.lowercase().replaceFirstChar { it.uppercase() },
                            style = typography.fileMetadata,
                            color = if (selected) appColors.textPrimary else appColors.textSecondary
                        )
                    }
                }
            }
        }

        if (state.records.isEmpty()) {
            item(key = "history_empty") {
                EmptyStateCard(
                    title = "No conversion history",
                    subtitle = "Your completed, failed, and cancelled local conversion jobs appear here.",
                    icon = Icons.Rounded.History
                )
            }
        } else {
            items(state.records, key = { it.id }) { record ->
                RecentConversionRow(record = record)
            }
        }
    }
}
