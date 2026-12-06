package com.ak.akonvert.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.utils.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

data class PreviewTarget(
    val uriString: String,
    val fileName: String,
    val extension: String,
    val mimeType: String,
    val sizeBytes: Long
)

/**
 * Native in-app Liquid Glass preview dialog for Images, multi-page PDFs (via PdfRenderer),
 * Text/Code/Markup documents, and Audio/Video (via Media3 ExoPlayer).
 */
@Composable
fun FilePreviewDialog(
    target: PreviewTarget,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    val extUpper = target.extension.uppercase()
    val isImage = extUpper in setOf("PNG", "JPG", "JPEG", "WEBP", "HEIC", "BMP")
    val isPdf = extUpper == "PDF"
    val isText = extUpper in setOf("TXT", "MD", "HTML", "CSV", "JSON", "XML", "LOG")
    val isMedia = extUpper in setOf("MP4", "WEBM", "MOV", "MKV", "3GP", "MP3", "M4A", "WAV", "AAC", "OGG", "FLAC")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.lg, vertical = spacing.section),
            elevated = true
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = target.fileName,
                        style = typography.cardTitle,
                        color = appColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${extUpper} • ${FormatUtils.formatBytes(target.sizeBytes)}",
                        style = typography.fileMetadata,
                        color = appColors.cyanAccent
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close preview",
                        tint = appColors.textSecondary
                    )
                }
            }

            when {
                isImage -> ImagePreviewBody(uriString = target.uriString)
                isPdf -> PdfPreviewBody(uriString = target.uriString)
                isText -> TextPreviewBody(uriString = target.uriString)
                isMedia -> MediaPreviewBody(uriString = target.uriString, isAudioOnly = extUpper in setOf("MP3", "M4A", "WAV", "AAC", "OGG", "FLAC"))
                else -> {
                    LiquidGlassBanner(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "Preview for .$extUpper files is handled by an external viewer app. Use Open or Share below.",
                            style = typography.body,
                            color = appColors.textSecondary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                OutlinedButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = target.mimeType
                            putExtra(Intent.EXTRA_STREAM, Uri.parse(target.uriString))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share ${target.fileName}"))
                    },
                    shape = shapes.button,
                    border = BorderStroke(1.dp, appColors.border),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(spacing.iconSmall)
                    )
                    Spacer(modifier = Modifier.size(spacing.xs))
                    Text("Share", style = typography.button)
                }
                OutlinedButton(
                    onClick = {
                        val openIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(target.uriString), target.mimeType)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(openIntent, "Open ${target.fileName}"))
                        }
                    },
                    shape = shapes.button,
                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(spacing.iconSmall)
                    )
                    Spacer(modifier = Modifier.size(spacing.xs))
                    Text("Open", style = typography.button, color = colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun ImagePreviewBody(uriString: String) {
    val context = LocalContext.current
    val appColors = AkonvertTheme.colors
    var bitmap by remember(uriString) { mutableStateOf<Bitmap?>(null) }
    var dimensions by remember(uriString) { mutableStateOf("") }
    var failed by remember(uriString) { mutableStateOf(false) }

    LaunchedEffect(uriString) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(uriString)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val src = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        dimensions = "${info.size.width} x ${info.size.height}px"
                        val longest = max(info.size.width, info.size.height)
                        if (longest > 1440) {
                            val r = 1440f / longest.toFloat()
                            decoder.setTargetSize(
                                (info.size.width * r).roundToInt().coerceAtLeast(1),
                                (info.size.height * r).roundToInt().coerceAtLeast(1)
                            )
                        }
                    }
                } else {
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)?.also { b ->
                            dimensions = "${b.width} x ${b.height}px"
                        }
                    }
                }
            }.getOrNull()
        }
        bitmap = loaded
        failed = loaded == null
    }

    DisposableEffect(bitmap) {
        val ref = bitmap
        onDispose { ref?.recycle() }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 200.dp, max = 380.dp)
            .clip(AkonvertTheme.shapes.banner)
            .background(appColors.surfaceElevated)
            .border(1.dp, appColors.border, AkonvertTheme.shapes.banner),
        contentAlignment = Alignment.Center
    ) {
        when {
            failed -> Text("Unable to decode image preview.", style = AkonvertTheme.typography.body, color = appColors.error)
            bitmap == null -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            else -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = "Image preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 330.dp)
                            .padding(8.dp)
                    )
                    if (dimensions.isNotEmpty()) {
                        Text(
                            text = dimensions,
                            style = AkonvertTheme.typography.secondary,
                            color = appColors.textSecondary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPreviewBody(uriString: String) {
    val context = LocalContext.current
    val appColors = AkonvertTheme.colors
    var pageIndex by remember(uriString) { mutableIntStateOf(0) }
    var pageCount by remember(uriString) { mutableIntStateOf(0) }
    var pageBitmap by remember(uriString) { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember(uriString) { mutableStateOf<String?>(null) }

    LaunchedEffect(uriString, pageIndex) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = context.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
                    ?: error("Unable to open PDF.")
                pfd.use { descriptor ->
                    PdfRenderer(descriptor).use { renderer ->
                        val total = renderer.pageCount
                        if (total == 0) error("PDF has 0 pages.")
                        val clamped = pageIndex.coerceIn(0, total - 1)
                        renderer.openPage(clamped).use { page ->
                            val ratio = (1080f / max(page.width, page.height).coerceAtLeast(1)).coerceAtMost(2.5f)
                            val w = (page.width * ratio).roundToInt().coerceAtLeast(1)
                            val h = (page.height * ratio).roundToInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, Rect(0, 0, w, h), null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            total to bmp
                        }
                    }
                }
            }
        }
        result.onSuccess { (total, bmp) ->
            pageBitmap?.recycle()
            pageCount = total
            pageBitmap = bmp
            errorMsg = null
        }.onFailure { err ->
            errorMsg = err.message ?: "Unable to render PDF preview."
        }
    }

    DisposableEffect(Unit) {
        onDispose { pageBitmap?.recycle() }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AkonvertTheme.spacing.sm)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 380.dp)
                .clip(AkonvertTheme.shapes.banner)
                .background(appColors.surfaceElevated)
                .border(1.dp, appColors.border, AkonvertTheme.shapes.banner),
            contentAlignment = Alignment.Center
        ) {
            when {
                errorMsg != null -> Text(errorMsg!!, style = AkonvertTheme.typography.body, color = appColors.error)
                pageBitmap == null -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                else -> Image(
                    bitmap = pageBitmap!!.asImageBitmap(),
                    contentDescription = "PDF page ${pageIndex + 1}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 368.dp)
                        .padding(8.dp)
                )
            }
        }

        if (pageCount > 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { if (pageIndex > 0) pageIndex-- },
                    enabled = pageIndex > 0
                ) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous page")
                    Text("Prev")
                }
                Text(
                    text = "Page ${pageIndex + 1} of $pageCount",
                    style = AkonvertTheme.typography.fileMetadata,
                    color = appColors.textPrimary
                )
                TextButton(
                    onClick = { if (pageIndex + 1 < pageCount) pageIndex++ },
                    enabled = pageIndex + 1 < pageCount
                ) {
                    Text("Next")
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Next page")
                }
            }
        }
    }
}

@Composable
private fun TextPreviewBody(uriString: String) {
    val context = LocalContext.current
    val appColors = AkonvertTheme.colors
    var textContent by remember(uriString) { mutableStateOf<String?>(null) }

    LaunchedEffect(uriString) {
        textContent = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(uriString))?.use { stream ->
                    val raw = String(stream.readNBytes(48 * 1024), Charsets.UTF_8)
                    if (raw.length > 16_000) raw.take(16_000) + "\n\n... (preview truncated)" else raw
                }
            }.getOrNull() ?: "Unable to read text preview."
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp, max = 340.dp)
            .clip(AkonvertTheme.shapes.banner)
            .background(appColors.surfaceElevated)
            .border(1.dp, appColors.border, AkonvertTheme.shapes.banner)
            .verticalScroll(rememberScrollState())
            .padding(AkonvertTheme.spacing.md)
    ) {
        Text(
            text = textContent ?: "Loading...",
            style = AkonvertTheme.typography.secondary.copy(fontFamily = FontFamily.Monospace),
            color = appColors.textPrimary
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MediaPreviewBody(uriString: String, isAudioOnly: Boolean) {
    val context = LocalContext.current
    val appColors = AkonvertTheme.colors

    val player = remember(uriString) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(uriString)))
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = true
                controllerShowTimeoutMs = 0
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isAudioOnly) Modifier.height(140.dp) else Modifier.aspectRatio(16f / 9f))
            .clip(AkonvertTheme.shapes.banner)
            .background(appColors.surfaceElevated)
            .border(1.dp, appColors.border, AkonvertTheme.shapes.banner)
    )
}
