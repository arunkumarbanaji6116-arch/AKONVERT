package com.ak.akonvert.ui.screens.tools

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.engine.ConversionProgress
import com.ak.akonvert.engine.ConversionResult
import com.ak.akonvert.ui.components.FilePreviewDialog
import com.ak.akonvert.ui.components.FormatChip
import com.ak.akonvert.ui.components.LiquidGlassBanner
import com.ak.akonvert.ui.components.LiquidGlassCard
import com.ak.akonvert.ui.components.LiquidGlassPill
import com.ak.akonvert.ui.components.PreviewTarget
import com.ak.akonvert.ui.components.icon
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.utils.FormatUtils
import com.ak.akonvert.utils.MimeTypeUtils
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolDetailScreen(
    toolId: String,
    viewModel: ToolsViewModel,
    onBack: () -> Unit,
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

    LaunchedEffect(toolId) {
        viewModel.openTool(toolId)
    }

    previewTarget?.let { target ->
        FilePreviewDialog(
            target = target,
            onDismiss = { previewTarget = null }
        )
    }

    val tool = state.selectedTool
    val singleOnlyTools = setOf("pdf_split", "pdf_organize", "archive_extract")
    val supportsMultiple = tool != null && tool.id !in singleOnlyTools

    val singlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.inspectPickedFiles(listOf(uri))
        }
    }

    val multiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.inspectPickedFiles(uris)
        }
    }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            viewModel.exportResultToUri(uri)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = spacing.screenHorizontal,
            end = spacing.screenHorizontal,
            top = spacing.lg,
            bottom = spacing.section
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.lg)
    ) {
        item(key = "top_bar") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm)
            ) {
                LiquidGlassPill(
                    accent = colorScheme.primary,
                    onClick = onBack,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = appColors.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Back", style = typography.fileMetadata, color = appColors.textPrimary)
                }
                Text(
                    text = tool?.name ?: "Tool workspace",
                    style = typography.sectionHeading,
                    color = appColors.textPrimary
                )
            }
        }

        if (tool != null) {
            item(key = "tool_overview") {
                val accent = appColors.accentFor(tool.category)
                LiquidGlassCard(accentTint = accent) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.md)
                    ) {
                        Icon(
                            imageVector = tool.category.icon(),
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(spacing.iconSmall)
                        )
                        Text(
                            text = tool.category.title,
                            style = typography.cardTitle,
                            color = accent
                        )
                    }
                    Text(
                        text = tool.description,
                        style = typography.body,
                        color = appColors.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        tool.inputFormats.forEach { fmt ->
                            FormatChip(label = fmt, accent = accent)
                        }
                        if (supportsMultiple && tool.id !in ToolsViewModel.COMBINING_TOOLS) {
                            FormatChip(label = "Batch supported", accent = appColors.cyanAccent)
                        }
                    }
                }
            }

            item(key = "file_picker") {
                LiquidGlassCard {
                    Text(
                        text = if (supportsMultiple) "1. Select local file(s)" else "1. Select local file",
                        style = typography.cardTitle,
                        color = appColors.textPrimary
                    )
                    OutlinedButton(
                        onClick = {
                            val filter = MimeTypeUtils.mimeFilterForTool(tool.id, tool.category.id)
                            if (supportsMultiple) {
                                multiPicker.launch(filter)
                            } else {
                                singlePicker.launch(filter)
                            }
                        },
                        enabled = !state.isConverting,
                        shape = shapes.button,
                        border = BorderStroke(1.dp, appColors.glassBorderTop.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = spacing.buttonHeight)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileOpen,
                            contentDescription = null,
                            modifier = Modifier.size(spacing.iconSmall)
                        )
                        Spacer(modifier = Modifier.size(spacing.sm))
                        Text(
                            text = when {
                                state.inspectedFiles.isEmpty() && supportsMultiple -> "Choose file(s) from device"
                                state.inspectedFiles.isEmpty() -> "Choose file from device"
                                supportsMultiple -> "Change selected files (${state.inspectedFiles.size})"
                                else -> "Change selected file"
                            },
                            style = typography.button
                        )
                    }

                    if (state.inspectedFiles.isNotEmpty()) {
                        LiquidGlassBanner(modifier = Modifier.fillMaxWidth()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.inspectedFiles.forEach { file ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = file.name,
                                                style = typography.cardTitle,
                                                color = appColors.textPrimary
                                            )
                                            Text(
                                                text = "${file.extension} • ${FormatUtils.formatBytes(file.sizeBytes)}",
                                                style = typography.fileMetadata,
                                                color = colorScheme.primary
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                previewTarget = PreviewTarget(
                                                    uriString = file.uriString,
                                                    fileName = file.name,
                                                    extension = file.extension,
                                                    mimeType = file.mimeType,
                                                    sizeBytes = file.sizeBytes
                                                )
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Preview,
                                                contentDescription = "Preview input",
                                                tint = appColors.cyanAccent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (tool.id == "pdf_organize" && state.organizerPages.isNotEmpty()) {
                item(key = "pdf_page_organizer") {
                    LiquidGlassCard(accentTint = appColors.cyanAccent) {
                        Text(
                            text = "Page order & rotation (${state.organizerPages.size} pages)",
                            style = typography.cardTitle,
                            color = appColors.textPrimary
                        )
                        state.organizerPages.forEachIndexed { idx, page ->
                            LiquidGlassBanner(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.md)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 48.dp, height = 64.dp)
                                            .clip(shapes.iconContainer)
                                            .background(Color.White)
                                            .border(1.dp, appColors.border, shapes.iconContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val bmp = page.thumbnail
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Page ${page.originalPageNumber}",
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Text(
                                                text = "${page.originalPageNumber}",
                                                style = typography.fileMetadata,
                                                color = Color.Black
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Slot ${idx + 1} (Original #${page.originalPageNumber})",
                                            style = typography.fileMetadata,
                                            color = appColors.textPrimary
                                        )
                                        Text(
                                            text = "Rotation: ${page.rotationDegrees}°",
                                            style = typography.secondary,
                                            color = appColors.cyanAccent
                                        )
                                    }
                                    IconButton(onClick = { viewModel.rotateOrganizerPage(idx) }) {
                                        Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = "Rotate +90", tint = colorScheme.primary)
                                    }
                                    IconButton(
                                        onClick = { viewModel.moveOrganizerPage(idx, -1) },
                                        enabled = idx > 0
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                                    }
                                    IconButton(
                                        onClick = { viewModel.moveOrganizerPage(idx, +1) },
                                        enabled = idx < state.organizerPages.lastIndex
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                                    }
                                    IconButton(
                                        onClick = { viewModel.removeOrganizerPage(idx) },
                                        enabled = state.organizerPages.size > 1
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove page", tint = appColors.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "target_format") {
                LiquidGlassCard {
                    Text(
                        text = "2. Output format & options",
                        style = typography.cardTitle,
                        color = appColors.textPrimary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(spacing.sm)
                    ) {
                        tool.outputFormats.forEach { format ->
                            val selected = state.selectedTargetFormat == format
                            LiquidGlassPill(
                                accent = colorScheme.primary,
                                selected = selected,
                                onClick = { if (!state.isConverting) viewModel.selectTargetFormat(format) }
                            ) {
                                Text(
                                    text = format,
                                    style = typography.fileMetadata,
                                    color = if (selected) appColors.textPrimary else appColors.textSecondary
                                )
                            }
                        }
                    }

                    if (tool.id == "pdf_split") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Page range (optional, e.g. 1-3, 5 or leave blank for all)",
                                style = typography.fileMetadata,
                                color = appColors.textSecondary
                            )
                            OutlinedTextField(
                                value = state.pageRangeSpec,
                                onValueChange = viewModel::setPageRangeSpec,
                                singleLine = true,
                                enabled = !state.isConverting,
                                placeholder = {
                                    Text("ALL pages", style = typography.body, color = appColors.textMuted)
                                },
                                shape = shapes.input,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = colorScheme.primary,
                                    unfocusedBorderColor = appColors.border
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    if ((tool.category == ToolCategory.IMAGE && state.selectedTargetFormat != "PNG") ||
                        tool.id == "pdf_compress"
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Compression quality: ${state.quality}%",
                                style = typography.fileMetadata,
                                color = appColors.textSecondary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(spacing.sm)
                            ) {
                                listOf(50 to "Compact (50%)", 75 to "Balanced (75%)", 92 to "High (92%)").forEach { (q, lbl) ->
                                    LiquidGlassPill(
                                        accent = appColors.cyanAccent,
                                        selected = state.quality in (q - 4)..(q + 4),
                                        onClick = { if (!state.isConverting) viewModel.setQuality(q) }
                                    ) {
                                        Text(lbl, style = typography.secondary, color = appColors.textPrimary)
                                    }
                                }
                            }
                            Slider(
                                value = state.quality.toFloat(),
                                onValueChange = { viewModel.setQuality(it.roundToInt()) },
                                valueRange = 35f..100f,
                                enabled = !state.isConverting,
                                colors = SliderDefaults.colors(
                                    thumbColor = colorScheme.primary,
                                    activeTrackColor = colorScheme.primary,
                                    inactiveTrackColor = appColors.border
                                )
                            )
                        }
                    }

                    if (tool.id == "image_resize") {
                        Text(
                            text = "Max dimension",
                            style = typography.fileMetadata,
                            color = appColors.textSecondary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(spacing.sm)
                        ) {
                            listOf(
                                1920 to "1920px",
                                1600 to "1600px",
                                1080 to "1080px",
                                720 to "720px"
                            ).forEach { (px, label) ->
                                val selected = state.maxDimensionPx == px
                                LiquidGlassPill(
                                    accent = colorScheme.primary,
                                    selected = selected,
                                    onClick = { viewModel.setMaxDimension(px) }
                                ) {
                                    Text(
                                        text = label,
                                        style = typography.fileMetadata,
                                        color = if (selected) appColors.textPrimary else appColors.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "execute_section") {
                LiquidGlassCard {
                    Text(
                        text = "3. Convert locally",
                        style = typography.cardTitle,
                        color = appColors.textPrimary
                    )
                    state.capabilityReport?.let { report ->
                        Text(
                            text = report.summary,
                            style = typography.secondary,
                            color = appColors.textSecondary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                    ) {
                        Button(
                            onClick = viewModel::runConversion,
                            enabled = state.inspectedFiles.isNotEmpty() && !state.isConverting,
                            shape = shapes.button,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = spacing.buttonHeight),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colorScheme.primary,
                                contentColor = colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(spacing.iconSmall)
                            )
                            Spacer(modifier = Modifier.size(spacing.sm))
                            Text(
                                text = when {
                                    state.isConverting -> "Processing queue..."
                                    state.inspectedFiles.size > 1 && tool.id !in ToolsViewModel.COMBINING_TOOLS ->
                                        "Convert ${state.inspectedFiles.size} files"
                                    else -> "Convert now"
                                },
                                style = typography.button
                            )
                        }
                        if (state.isConverting) {
                            OutlinedButton(
                                onClick = viewModel::cancelActiveJobs,
                                shape = shapes.button,
                                border = BorderStroke(1.dp, appColors.error.copy(alpha = 0.6f)),
                                modifier = Modifier.heightIn(min = spacing.buttonHeight)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = appColors.error)
                            }
                        }
                    }

                    if (state.isConverting) {
                        when (val p = state.progress) {
                            is ConversionProgress.Preparing -> {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colorScheme.primary,
                                    trackColor = appColors.border
                                )
                                Text(p.label, style = typography.secondary, color = colorScheme.primary)
                            }
                            is ConversionProgress.Running -> {
                                LinearProgressIndicator(
                                    progress = { p.fraction.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colorScheme.primary,
                                    trackColor = appColors.border
                                )
                                Text(p.step, style = typography.secondary, color = appColors.cyanAccent)
                            }
                            else -> Unit
                        }
                    }

                    when (val result = state.lastConversionResult) {
                        is ConversionResult.Success -> {
                            LiquidGlassBanner(
                                modifier = Modifier.fillMaxWidth(),
                                tintColor = appColors.success,
                                borderColor = appColors.success.copy(alpha = 0.45f),
                                contentPadding = PaddingValues(spacing.lg)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = appColors.success,
                                            modifier = Modifier.size(spacing.iconSmall)
                                        )
                                        Text(
                                            text = "Conversion complete",
                                            style = typography.cardTitle,
                                            color = appColors.success
                                        )
                                    }
                                    Text(
                                        text = result.outputFileName,
                                        style = typography.cardTitle,
                                        color = appColors.textPrimary
                                    )
                                    Text(
                                        text = buildString {
                                            append(FormatUtils.formatBytes(result.outputSizeBytes))
                                            result.detailNote?.let { append(" • $it") }
                                        },
                                        style = typography.fileMetadata,
                                        color = appColors.textSecondary
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                previewTarget = PreviewTarget(
                                                    uriString = result.outputUriString,
                                                    fileName = result.outputFileName,
                                                    extension = MimeTypeUtils.extensionFromName(result.outputFileName),
                                                    mimeType = result.mimeType,
                                                    sizeBytes = result.outputSizeBytes
                                                )
                                            },
                                            shape = shapes.button,
                                            border = BorderStroke(1.dp, appColors.cyanAccent.copy(alpha = 0.55f)),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = spacing.buttonHeight)
                                        ) {
                                            Icon(Icons.Rounded.Preview, contentDescription = null, tint = appColors.cyanAccent, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text("Preview", style = typography.fileMetadata, color = appColors.cyanAccent)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val open = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(android.net.Uri.parse(result.outputUriString), result.mimeType)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                runCatching {
                                                    context.startActivity(Intent.createChooser(open, "Open ${result.outputFileName}"))
                                                }
                                            },
                                            shape = shapes.button,
                                            border = BorderStroke(1.dp, appColors.border),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = spacing.buttonHeight)
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text("Open", style = typography.fileMetadata)
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                val share = viewModel.buildShareIntent(result)
                                                context.startActivity(
                                                    Intent.createChooser(share, "Share ${result.outputFileName}")
                                                )
                                            },
                                            shape = shapes.button,
                                            border = BorderStroke(1.dp, appColors.border),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = spacing.buttonHeight)
                                        ) {
                                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text("Share", style = typography.fileMetadata)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                exportDocumentLauncher.launch(result.outputFileName)
                                            },
                                            shape = shapes.button,
                                            border = BorderStroke(1.dp, appColors.border),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = spacing.buttonHeight)
                                        ) {
                                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text("Save", style = typography.fileMetadata)
                                        }
                                    }

                                    state.exportMessage?.let { msg ->
                                        Text(
                                            text = msg,
                                            style = typography.fileMetadata,
                                            color = appColors.success
                                        )
                                    }
                                }
                            }
                        }

                        is ConversionResult.Failure -> {
                            LiquidGlassBanner(
                                modifier = Modifier.fillMaxWidth(),
                                tintColor = appColors.error,
                                borderColor = appColors.error.copy(alpha = 0.45f),
                                contentPadding = PaddingValues(spacing.lg)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.md)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = appColors.error,
                                        modifier = Modifier.size(spacing.iconSmall)
                                    )
                                    Text(
                                        text = result.errorMessage,
                                        style = typography.body,
                                        color = appColors.error
                                    )
                                }
                            }
                        }

                        is ConversionResult.NotImplementedYet -> {
                            Text(
                                text = "${result.engineName}: ${result.reason}",
                                style = typography.secondary,
                                color = colorScheme.secondary
                            )
                        }

                        null -> Unit
                    }
                }
            }
        }
    }
}
