package com.ak.akonvert.ui.screens.files

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.ui.components.EmptyStateCard
import com.ak.akonvert.ui.components.FilePreviewDialog
import com.ak.akonvert.ui.components.LiquidGlassBanner
import com.ak.akonvert.ui.components.LiquidGlassCard
import com.ak.akonvert.ui.components.LiquidGlassPill
import com.ak.akonvert.ui.components.PreviewTarget
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.utils.FormatUtils

@Composable
fun MyFilesScreen(
    viewModel: MyFilesViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    var previewTarget by remember { mutableStateOf<PreviewTarget?>(null) }
    var pendingExportItem by remember { mutableStateOf<LocalFileItem?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    var lastSnackbarKind by remember { mutableStateOf(FileSnackbarKind.SUCCESS) }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { event ->
            lastSnackbarKind = event.kind
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = event.text,
                duration = SnackbarDuration.Short
            )
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importFile(uri)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val item = pendingExportItem
        pendingExportItem = null
        if (uri != null && item != null) {
            viewModel.exportFile(item, uri)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    previewTarget?.let { target ->
        FilePreviewDialog(
            target = target,
            onDismiss = { previewTarget = null }
        )
    }

    state.pendingDeleteFile?.let { pendingFile ->
        DeleteFileConfirmationDialog(
            file = pendingFile,
            isDeleting = state.isDeleting,
            onCancel = viewModel::cancelDelete,
            onConfirmDelete = viewModel::confirmDelete
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = spacing.screenHorizontal,
                end = spacing.screenHorizontal,
                top = spacing.lg,
                bottom = spacing.floatingBottomClearance
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            item(key = "files_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "My Files",
                            style = typography.screenTitle,
                            color = appColors.textPrimary
                        )
                        Text(
                            text = "Collision-safe local AKONVERT workspace.",
                            style = typography.body,
                            color = appColors.textSecondary
                        )
                    }
                    FilledTonalButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        shape = shapes.button,
                        modifier = Modifier.heightIn(min = 44.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colorScheme.primaryContainer,
                            contentColor = colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(spacing.iconSmall)
                        )
                        Spacer(modifier = Modifier.size(spacing.xs))
                        Text("Import", style = typography.button)
                    }
                }
            }

            item(key = "workspace_storage_summary") {
                LiquidGlassBanner(
                    modifier = Modifier.fillMaxWidth(),
                    tintColor = appColors.cyanAccent
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.md)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = appColors.cyanAccent,
                            modifier = Modifier.size(spacing.iconSmall)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${state.totalFileCount} file(s) in workspace",
                                style = typography.fileMetadata,
                                color = appColors.textPrimary
                            )
                            Text(
                                text = "Used space: ${FormatUtils.formatBytes(state.totalWorkspaceBytes)} • Tap any file to preview",
                                style = typography.secondary,
                                color = appColors.textSecondary
                            )
                        }
                    }
                }
            }

            item(key = "files_filter_chips") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    items(FileFilterCategory.entries, key = { it.name }) { category ->
                        val selected = state.selectedFilter == category
                        LiquidGlassPill(
                            accent = colorScheme.primary,
                            selected = selected,
                            onClick = { viewModel.setFilter(category) }
                        ) {
                            Text(
                                text = category.label,
                                style = typography.fileMetadata,
                                color = if (selected) appColors.textPrimary else appColors.textSecondary
                            )
                        }
                    }
                }
            }

            state.statusMessage?.let { message ->
                item(key = "status_banner") {
                    LiquidGlassBanner(
                        modifier = Modifier.fillMaxWidth(),
                        tintColor = colorScheme.primary
                    ) {
                        Text(
                            text = message,
                            style = typography.secondary,
                            color = appColors.textPrimary
                        )
                    }
                }
            }

            if (state.files.isEmpty()) {
                item(key = "files_empty") {
                    EmptyStateCard(
                        title = if (state.totalFileCount == 0) {
                            "Workspace is empty"
                        } else {
                            "No files match ${state.selectedFilter.label}"
                        },
                        subtitle = if (state.totalFileCount == 0) {
                            "Tap Import to copy a local file safely into AKONVERT without overwriting your original."
                        } else {
                            "Select All to view every file stored in your local workspace."
                        },
                        icon = Icons.Rounded.FolderOpen
                    )
                }
            } else {
                items(state.files, key = { it.id }) { file ->
                    LocalFileRow(
                        file = file,
                        deleteEnabled = !state.isDeleting,
                        onPreview = {
                            previewTarget = PreviewTarget(
                                uriString = file.uriString,
                                fileName = file.name,
                                extension = file.extension,
                                mimeType = file.mimeType,
                                sizeBytes = file.sizeBytes
                            )
                        },
                        onSaveCopy = {
                            pendingExportItem = file
                            exportLauncher.launch(file.name.substringAfterLast('/'))
                        },
                        onShare = {
                            viewModel.buildShareIntent(file)?.let { shareIntent ->
                                context.startActivity(Intent.createChooser(shareIntent, "Share ${file.name}"))
                            }
                        },
                        onDelete = { viewModel.requestDelete(file) }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = spacing.screenHorizontal, vertical = spacing.md)
                .padding(bottom = spacing.floatingBottomClearance)
        ) { snackbarData ->
            val accent = if (lastSnackbarKind == FileSnackbarKind.SUCCESS) {
                appColors.success
            } else {
                appColors.error
            }
            Surface(
                shape = shapes.banner,
                color = appColors.glassSurfaceElevated,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md, vertical = spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                ) {
                    Icon(
                        imageVector = if (lastSnackbarKind == FileSnackbarKind.SUCCESS) {
                            Icons.Rounded.CheckCircleOutline
                        } else {
                            Icons.Rounded.ErrorOutline
                        },
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(spacing.iconSmall)
                    )
                    Text(
                        text = snackbarData.visuals.message,
                        style = typography.fileMetadata,
                        color = appColors.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeleteFileConfirmationDialog(
    file: LocalFileItem,
    isDeleting: Boolean,
    onCancel: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    AlertDialog(
        onDismissRequest = { if (!isDeleting) onCancel() },
        properties = DialogProperties(
            dismissOnBackPress = !isDeleting,
            dismissOnClickOutside = !isDeleting
        ),
        containerColor = appColors.glassSurfaceElevated,
        shape = shapes.card,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(shapes.iconContainer)
                    .background(appColors.errorContainer)
                    .border(1.dp, appColors.error.copy(alpha = 0.45f), shapes.iconContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = appColors.error,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        title = {
            Text(
                text = "Delete file permanently?",
                style = typography.sectionHeading,
                color = appColors.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.banner)
                        .background(appColors.surfaceElevated)
                        .border(1.dp, appColors.border, shapes.banner)
                        .padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs)
                ) {
                    Text(
                        text = file.name,
                        style = typography.cardTitle,
                        color = appColors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaText = if (file.sizeBytes >= 0L) {
                        "${file.extension} • ${FormatUtils.formatBytes(file.sizeBytes)}"
                    } else {
                        file.extension
                    }
                    Text(
                        text = metaText,
                        style = typography.fileMetadata,
                        color = appColors.cyanAccent
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.banner)
                        .background(appColors.errorContainer.copy(alpha = 0.55f))
                        .border(1.dp, appColors.error.copy(alpha = 0.35f), shapes.banner)
                        .padding(spacing.md)
                ) {
                    Text(
                        text = "This action permanently deletes only this selected file and cannot be undone.",
                        style = typography.body,
                        color = appColors.textPrimary
                    )
                }
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                enabled = !isDeleting,
                shape = shapes.button,
                border = BorderStroke(1.dp, appColors.glassBorderTop.copy(alpha = 0.45f)),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = "Cancel",
                    style = typography.button,
                    color = colorScheme.primary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmDelete,
                enabled = !isDeleting,
                shape = shapes.button,
                colors = ButtonDefaults.buttonColors(
                    containerColor = appColors.error,
                    contentColor = colorScheme.onError
                ),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (isDeleting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = colorScheme.onError
                    )
                    Spacer(modifier = Modifier.size(spacing.xs))
                    Text("Deleting...", style = typography.button)
                } else {
                    Text("Delete", style = typography.button)
                }
            }
        }
    )
}

@Composable
private fun LocalFileRow(
    file: LocalFileItem,
    deleteEnabled: Boolean,
    onPreview: () -> Unit,
    onSaveCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentTint = colorScheme.primary,
        onClick = onPreview
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(shapes.iconContainer)
                    .background(colorScheme.primaryContainer)
                    .border(1.dp, colorScheme.primary.copy(alpha = 0.30f), shapes.iconContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.InsertDriveFile,
                    contentDescription = null,
                    tint = colorScheme.primary,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = typography.cardTitle,
                    color = appColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${file.extension} • ${FormatUtils.formatBytes(file.sizeBytes)}",
                    style = typography.fileMetadata,
                    color = appColors.textSecondary
                )
                Text(
                    text = FormatUtils.formatTimestamp(file.lastModifiedMillis),
                    style = typography.secondary,
                    color = appColors.textMuted
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            IconButton(
                onClick = onPreview,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Preview,
                    contentDescription = "Preview ${file.name}",
                    tint = appColors.cyanAccent,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }
            IconButton(
                onClick = onSaveCopy,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Save ${file.name}",
                    tint = colorScheme.primary,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }
            IconButton(
                onClick = onShare,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Share ${file.name}",
                    tint = colorScheme.primary,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }
            IconButton(
                onClick = onDelete,
                enabled = deleteEnabled,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete ${file.name}",
                    tint = if (deleteEnabled) appColors.error else appColors.textMuted,
                    modifier = Modifier.size(spacing.iconSmall)
                )
            }
        }
    }
}
