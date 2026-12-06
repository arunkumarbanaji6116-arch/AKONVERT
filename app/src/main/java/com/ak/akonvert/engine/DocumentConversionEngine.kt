package com.ak.akonvert.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.filemanager.StorageCheckResult
import com.ak.akonvert.utils.FormatUtils
import com.ak.akonvert.utils.MimeTypeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.coroutines.coroutineContext

/**
 * Pure-Kotlin deterministic markup & text transforms (testable on JVM without Android framework).
 */
object DocumentTransform {

    fun transformText(
        content: String,
        sourceFormat: String,
        targetFormat: String,
        title: String = "AKONVERT Document"
    ): String {
        val src = sourceFormat.uppercase(Locale.US)
        val dst = targetFormat.uppercase(Locale.US)
        if (src == dst) return content

        return when (dst) {
            "HTML" -> when (src) {
                "MD" -> markdownToHtml(content, title)
                "CSV" -> csvToHtml(content, title)
                else -> plainTextToHtml(content, title)
            }
            "TXT" -> when (src) {
                "HTML" -> htmlToPlainText(content)
                "MD" -> markdownToPlainText(content)
                else -> content
            }
            "MD" -> when (src) {
                "HTML" -> htmlToPlainText(content)
                else -> content.replace("\r\n", "\n")
            }
            else -> content
        }
    }

    fun markdownToHtml(markdown: String, title: String): String {
        val lines = markdown.replace("\r\n", "\n").lines()
        val body = StringBuilder()
        var inList = false

        fun closeList() {
            if (inList) {
                body.append("</ul>\n")
                inList = false
            }
        }

        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            when {
                line.isBlank() -> closeList()
                line.startsWith("### ") -> {
                    closeList()
                    body.append("<h3>").append(inlineMarkdown(line.drop(4))).append("</h3>\n")
                }
                line.startsWith("## ") -> {
                    closeList()
                    body.append("<h2>").append(inlineMarkdown(line.drop(3))).append("</h2>\n")
                }
                line.startsWith("# ") -> {
                    closeList()
                    body.append("<h1>").append(inlineMarkdown(line.drop(2))).append("</h1>\n")
                }
                line.startsWith("- ") || line.startsWith("* ") -> {
                    if (!inList) {
                        body.append("<ul>\n")
                        inList = true
                    }
                    body.append("  <li>").append(inlineMarkdown(line.drop(2))).append("</li>\n")
                }
                else -> {
                    closeList()
                    body.append("<p>").append(inlineMarkdown(line)).append("</p>\n")
                }
            }
        }
        closeList()
        return wrapHtmlDocument(title, body.toString())
    }

    fun csvToHtml(csv: String, title: String): String {
        val rows = csv.replace("\r\n", "\n").lines().filter { it.isNotBlank() }
        val table = StringBuilder("<table>\n")
        rows.forEachIndexed { idx, row ->
            val cells = parseCsvRow(row)
            val tag = if (idx == 0) "th" else "td"
            table.append("  <tr>")
            cells.forEach { cell ->
                table.append("<$tag>").append(escapeHtml(cell)).append("</$tag>")
            }
            table.append("</tr>\n")
        }
        table.append("</table>\n")
        return wrapHtmlDocument(title, table.toString())
    }

    fun plainTextToHtml(text: String, title: String): String {
        val escaped = escapeHtml(text.replace("\r\n", "\n"))
        return wrapHtmlDocument(title, "<pre>$escaped</pre>\n")
    }

    fun htmlToPlainText(html: String): String {
        return html
            .replace(Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</(p|div|h[1-6]|li|tr)>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    fun markdownToPlainText(md: String): String {
        return md.replace("\r\n", "\n")
            .replace(Regex("^#{1,6}\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("\\*\\*(.+?)\\*\\*"), "$1")
            .replace(Regex("__(.+?)__"), "$1")
            .replace(Regex("\\*(.+?)\\*"), "$1")
            .replace(Regex("`([^`]+)`"), "$1")
            .trim()
    }

    private fun inlineMarkdown(line: String): String {
        var out = escapeHtml(line)
        out = out.replace(Regex("`([^`]+)`"), "<code>$1</code>")
        out = out.replace(Regex("\\*\\*(.+?)\\*\\*"), "<strong>$1</strong>")
        out = out.replace(Regex("\\*(.+?)\\*"), "<em>$1</em>")
        return out
    }

    private fun parseCsvRow(row: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < row.length) {
            val ch = row[i]
            when {
                ch == '"' && inQuotes && i + 1 < row.length && row[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result += current.toString()
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        result += current.toString()
        return result
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun wrapHtmlDocument(title: String, body: String): String = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1" />
          <title>${escapeHtml(title)}</title>
          <style>
            body { font-family: system-ui, sans-serif; max-width: 780px; margin: 2rem auto; padding: 0 1rem; line-height: 1.6; color: #1a1a24; }
            pre, code { background: #f3f2f8; padding: 0.15rem 0.35rem; border-radius: 4px; overflow-x: auto; }
            pre { padding: 1rem; white-space: pre-wrap; }
            table { border-collapse: collapse; width: 100%; }
            th, td { border: 1px solid #d4d1e3; padding: 8px 10px; text-align: left; }
            th { background: #eeebf9; }
          </style>
        </head>
        <body>
        $body
        </body>
        </html>
    """.trimIndent()
}

class DocumentConversionEngine(
    private val context: Context,
    private val fileManager: LocalFileManager
) : ConversionEngine {

    override val category: ToolCategory = ToolCategory.DOCUMENT
    override val engineName: String = "Local Document & Word Engine"
    override val isAvailableLocally: Boolean = true
    override val supportedInputFormats: Set<String> = setOf("DOCX", "DOC", "TXT", "MD", "HTML", "CSV")
    override val supportedOutputFormats: Set<String> = setOf("PDF", "HTML", "TXT", "MD")

    override fun inspectCapability(inputFormat: String, targetFormat: String): EngineCapabilityReport {
        val fmt = inputFormat.uppercase(Locale.US)
        val note = when (fmt) {
            "DOCX" -> "OOXML Word (.docx) ready locally: preserves headings, bold/italic/underline, colors, lists, tables, page breaks, and embedded images."
            "DOC" -> "Legacy Word (.doc) ready locally: supports Word 97-2003 binary, RTF, HTML, or OOXML .doc containers; encrypted .doc files are rejected."
            else -> "Ready to transform $inputFormat to $targetFormat locally without network calls."
        }
        return EngineCapabilityReport(
            category = category,
            isEngineImplemented = true,
            summary = note
        )
    }

    override suspend fun execute(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        onProgress(ConversionProgress.Preparing("Reading ${request.sourceFileName}..."))
        try {
            val uri = Uri.parse(request.sourceUriString)
            val knownBytes = fileManager.queryUriSizeBytes(uri) ?: -1L
            val storageCheck = fileManager.checkStorageForOperation(
                knownInputBytes = knownBytes,
                operationLabel = "converting ${request.sourceFileName}",
                multiplier = 2.0
            )
            if (storageCheck is StorageCheckResult.Insufficient) {
                return@withContext ConversionResult.Failure(storageCheck.message)
            }

            val srcExt = request.sourceFormat.uppercase(Locale.US)
            if (request.toolId == "doc_word_pdf" || srcExt == "DOCX" || srcExt == "DOC") {
                return@withContext convertWordToPdf(uri, knownBytes, request, onProgress)
            }

            if (knownBytes > MAX_TEXT_DOCUMENT_BYTES) {
                return@withContext ConversionResult.Failure(
                    "Text document (${FormatUtils.formatBytes(knownBytes)}) exceeds the ${FormatUtils.formatBytes(MAX_TEXT_DOCUMENT_BYTES)} safety limit."
                )
            }

            val rawText = context.contentResolver.openInputStream(uri)?.use { stream ->
                val baos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val read = stream.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_TEXT_DOCUMENT_BYTES) {
                        return@withContext ConversionResult.Failure(
                            "Text document exceeds the ${FormatUtils.formatBytes(MAX_TEXT_DOCUMENT_BYTES)} safety limit."
                        )
                    }
                    baos.write(buf, 0, read)
                }
                baos.toByteArray().toString(StandardCharsets.UTF_8)
            } ?: return@withContext ConversionResult.Failure("Unable to read selected text document.")

            val targetExt = request.targetFormat.uppercase(Locale.US)
            onProgress(ConversionProgress.Running(0.5f, "Converting to $targetExt..."))

            if (targetExt == "PDF") {
                val printable = when (srcExt) {
                    "HTML" -> DocumentTransform.htmlToPlainText(rawText)
                    "MD" -> DocumentTransform.markdownToPlainText(rawText)
                    else -> rawText
                }
                val outFile = fileManager.resolveUniqueOutputFile(request.sourceFileName, "pdf")
                var tempFile: File? = fileManager.createTempOutputFile("doc_txt_", ".pdf")
                val pages = try {
                    renderTextToPdf(printable, tempFile!!).also {
                        fileManager.finalizeTempOutput(tempFile!!, outFile)
                        tempFile = null
                    }
                } finally {
                    fileManager.cleanupTempFile(tempFile)
                }
                fileManager.refreshWorkspaceFiles()
                return@withContext ConversionResult.Success(
                    outputUriString = fileManager.buildFileProviderUri(outFile).toString(),
                    outputFileName = outFile.name,
                    outputSizeBytes = outFile.length(),
                    mimeType = "application/pdf",
                    detailNote = "$pages A4 PDF page(s) generated"
                )
            }

            val transformed = DocumentTransform.transformText(
                content = rawText,
                sourceFormat = request.sourceFormat,
                targetFormat = targetExt,
                title = request.sourceFileName.substringBeforeLast('.')
            )
            val extLower = targetExt.lowercase(Locale.US)
            val outFile = fileManager.resolveUniqueOutputFile(request.sourceFileName, extLower)
            var tempText: File? = fileManager.createTempOutputFile("doc_", ".$extLower")
            try {
                tempText!!.writeText(transformed, StandardCharsets.UTF_8)
                fileManager.finalizeTempOutput(tempText!!, outFile)
                tempText = null
            } finally {
                fileManager.cleanupTempFile(tempText)
            }
            fileManager.refreshWorkspaceFiles()

            ConversionResult.Success(
                outputUriString = fileManager.buildFileProviderUri(outFile).toString(),
                outputFileName = outFile.name,
                outputSizeBytes = outFile.length(),
                mimeType = MimeTypeUtils.mimeTypeForExtension(extLower),
                detailNote = "${transformed.length} characters written"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ConversionResult.Failure(t.message ?: "Document conversion failed.")
        }
    }

    private fun renderTextToPdf(text: String, outFile: java.io.File): Int {
        val pageWidth = 595
        val pageHeight = 842
        val margin = 44
        val contentWidth = pageWidth - margin * 2
        val maxContentHeight = pageHeight - margin * 2

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A1A24")
            textSize = 11.5f
        }

        val fullLayout = StaticLayout.Builder
            .obtain(text.ifBlank { "(Empty document)" }, 0, text.ifBlank { "(Empty document)" }.length, textPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(3f, 1.15f)
            .build()

        val document = PdfDocument()
        var lineIndex = 0
        var pageNumber = 0

        try {
            while (lineIndex < fullLayout.lineCount) {
                pageNumber++
                val startTop = fullLayout.getLineTop(lineIndex)
                var endLine = lineIndex
                while (endLine < fullLayout.lineCount &&
                    fullLayout.getLineBottom(endLine) - startTop <= maxContentHeight
                ) {
                    endLine++
                }
                if (endLine == lineIndex) endLine = lineIndex + 1

                val charStart = fullLayout.getLineStart(lineIndex)
                val charEnd = fullLayout.getLineEnd(endLine - 1)
                val pageSlice = fullLayout.text.subSequence(charStart, charEnd)

                val pageLayout = StaticLayout.Builder
                    .obtain(pageSlice, 0, pageSlice.length, textPaint, contentWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(3f, 1.15f)
                    .build()

                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                val page = document.startPage(pageInfo)
                page.canvas.drawColor(Color.WHITE)
                page.canvas.save()
                page.canvas.translate(margin.toFloat(), margin.toFloat())
                pageLayout.draw(page.canvas)
                page.canvas.restore()
                document.finishPage(page)

                lineIndex = endLine
            }

            FileOutputStream(outFile).use { document.writeTo(it) }
            return pageNumber.coerceAtLeast(1)
        } finally {
            document.close()
        }
    }

    private suspend fun convertWordToPdf(
        uri: Uri,
        knownBytes: Long,
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        onProgress(ConversionProgress.Running(0.2f, "Parsing Word structure (${request.sourceFileName})..."))
        val parsed = context.contentResolver.openInputStream(uri)?.use { stream ->
            WordDocumentParser.parse(
                inputStream = stream,
                fileName = request.sourceFileName,
                knownSizeBytes = knownBytes
            )
        } ?: return ConversionResult.Failure("Unable to open selected Word file.")

        onProgress(ConversionProgress.Running(0.45f, "Rendering ${parsed.sourceFormatLabel} pages to A4 PDF..."))
        val outFile = fileManager.resolveUniqueOutputFile(request.sourceFileName, "pdf")
        var tempFile: File? = fileManager.createTempOutputFile("word_", ".pdf")
        val pageCount = try {
            renderWordBlocksToPdf(parsed, tempFile!!, onProgress).also {
                fileManager.finalizeTempOutput(tempFile!!, outFile)
                tempFile = null
            }
        } finally {
            fileManager.cleanupTempFile(tempFile)
        }
        fileManager.refreshWorkspaceFiles()

        val summaryNote = buildString {
            append("${parsed.sourceFormatLabel} • $pageCount A4 page(s)")
            parsed.warningNote?.let { append(" • $it") }
        }
        return ConversionResult.Success(
            outputUriString = fileManager.buildFileProviderUri(outFile).toString(),
            outputFileName = outFile.name,
            outputSizeBytes = outFile.length(),
            mimeType = "application/pdf",
            detailNote = summaryNote
        )
    }

    private suspend fun renderWordBlocksToPdf(
        parsed: ParsedWordDocument,
        outFile: java.io.File,
        onProgress: (ConversionProgress) -> Unit
    ): Int {
        val pageWidth = 595
        val pageHeight = 842
        val marginX = 46f
        val marginTop = 48f
        val marginBottom = 46f
        val contentWidth = (pageWidth - marginX * 2).toInt()
        val maxY = pageHeight - marginBottom

        val basePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            textSize = 11f
            typeface = Typeface.SANS_SERIF
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.8f
            style = Paint.Style.STROKE
        }
        val headerBgPaint = Paint().apply {
            color = Color.parseColor("#EFF6FF")
            style = Paint.Style.FILL
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 9f
            textAlign = Paint.Align.CENTER
        }

        val document = PdfDocument()
        var pageNumber = 0
        var currentPage: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var cursorY = marginTop

        fun startNewPage() {
            currentPage?.let { prev ->
                canvas?.drawText("Page $pageNumber", pageWidth / 2f, pageHeight - 22f, footerPaint)
                document.finishPage(prev)
            }
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            currentPage = document.startPage(info)
            canvas = currentPage!!.canvas.apply {
                drawColor(Color.WHITE)
            }
            cursorY = marginTop
        }

        fun ensureSpace(neededHeight: Float) {
            if (currentPage == null) {
                startNewPage()
            } else if (cursorY + neededHeight > maxY && cursorY > marginTop + 8f) {
                startNewPage()
            }
        }

        try {
            startNewPage()
            val totalBlocks = parsed.blocks.size.coerceAtLeast(1)

            parsed.blocks.forEachIndexed { idx, block ->
                coroutineContext.ensureActive()
                if (idx % 6 == 0) {
                    val frac = 0.45f + 0.50f * (idx.toFloat() / totalBlocks.toFloat())
                    onProgress(ConversionProgress.Running(frac, "Laying out block ${idx + 1} of $totalBlocks..."))
                }

                when (block) {
                    is WordPageBreak -> {
                        if (cursorY > marginTop + 4f) {
                            startNewPage()
                        }
                    }

                    is WordParagraph -> {
                        val spannable = buildParagraphSpannable(block)
                        if (spannable.isEmpty()) {
                            ensureSpace(10f)
                            cursorY += 10f
                        } else {
                            val layoutAlign = when (block.alignment) {
                                WordAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                                WordAlignment.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                                WordAlignment.LEFT, WordAlignment.JUSTIFY -> Layout.Alignment.ALIGN_NORMAL
                            }
                            val indentPx = if (block.listMarker != null) 10 else 0
                            val fullLayout = StaticLayout.Builder
                                .obtain(spannable, 0, spannable.length, basePaint, (contentWidth - indentPx).coerceAtLeast(100))
                                .setAlignment(layoutAlign)
                                .setLineSpacing(2.5f, 1.18f)
                                .build()

                            var lineIdx = 0
                            while (lineIdx < fullLayout.lineCount) {
                                val availableH = (maxY - cursorY).coerceAtLeast(0f)
                                if (availableH < 18f) {
                                    startNewPage()
                                    continue
                                }
                                val startTop = fullLayout.getLineTop(lineIdx)
                                var endLine = lineIdx
                                while (endLine < fullLayout.lineCount &&
                                    fullLayout.getLineBottom(endLine) - startTop <= availableH
                                ) {
                                    endLine++
                                }
                                if (endLine == lineIdx) endLine = lineIdx + 1

                                val startChar = fullLayout.getLineStart(lineIdx)
                                val endChar = fullLayout.getLineEnd(endLine - 1)
                                val slice = spannable.subSequence(startChar, endChar)
                                val sliceLayout = StaticLayout.Builder
                                    .obtain(slice, 0, slice.length, basePaint, (contentWidth - indentPx).coerceAtLeast(100))
                                    .setAlignment(layoutAlign)
                                    .setLineSpacing(2.5f, 1.18f)
                                    .build()

                                val c = canvas!!
                                c.save()
                                c.translate(marginX + indentPx, cursorY)
                                sliceLayout.draw(c)
                                c.restore()

                                cursorY += sliceLayout.height.toFloat()
                                lineIdx = endLine
                                if (lineIdx < fullLayout.lineCount) {
                                    startNewPage()
                                }
                            }
                            cursorY += block.spaceAfterPt
                        }
                    }

                    is WordTable -> {
                        val cellPaint = TextPaint(basePaint).apply { textSize = 9.5f }
                        block.rows.forEachIndexed { rowIdx, row ->
                            val colCount = row.size.coerceAtLeast(1)
                            val colWidth = contentWidth / colCount.toFloat()
                            val cellLayouts = row.map { cellText ->
                                StaticLayout.Builder
                                    .obtain(cellText.ifBlank { " " }, 0, cellText.ifBlank { " " }.length, cellPaint, (colWidth - 10f).toInt().coerceAtLeast(24))
                                    .setLineSpacing(1.5f, 1.1f)
                                    .build()
                            }
                            val rowHeight = (cellLayouts.maxOfOrNull { it.height } ?: 14) + 10f
                            ensureSpace(rowHeight)
                            val c = canvas!!
                            if (rowIdx == 0) {
                                c.drawRect(marginX, cursorY, marginX + contentWidth, cursorY + rowHeight, headerBgPaint)
                            }
                            cellLayouts.forEachIndexed { colIdx, cellLayout ->
                                val x = marginX + colIdx * colWidth
                                c.drawRect(x, cursorY, x + colWidth, cursorY + rowHeight, borderPaint)
                                c.save()
                                c.translate(x + 5f, cursorY + 5f)
                                cellLayout.draw(c)
                                c.restore()
                            }
                            cursorY += rowHeight
                        }
                        cursorY += 8f
                    }

                    is WordImage -> {
                        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(block.bytes, 0, block.bytes.size, boundsOpts)
                        if (boundsOpts.outWidth > 0 && boundsOpts.outHeight > 0) {
                            var sample = 1
                            while (boundsOpts.outWidth / sample > 1200 || boundsOpts.outHeight / sample > 1200) {
                                sample *= 2
                            }
                            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                            val bmp = BitmapFactory.decodeByteArray(block.bytes, 0, block.bytes.size, decodeOpts)
                            if (bmp != null) {
                                try {
                                    val maxDrawW = contentWidth.toFloat()
                                    val maxDrawH = (maxY - marginTop) * 0.65f
                                    val scale = minOf(maxDrawW / bmp.width, maxDrawH / bmp.height, 1f)
                                    val drawW = (bmp.width * scale).coerceAtLeast(12f)
                                    val drawH = (bmp.height * scale).coerceAtLeast(12f)
                                    ensureSpace(drawH + 8f)
                                    val left = marginX + (contentWidth - drawW) / 2f
                                    val dest = Rect(
                                        left.toInt(),
                                        cursorY.toInt(),
                                        (left + drawW).toInt(),
                                        (cursorY + drawH).toInt()
                                    )
                                    canvas!!.drawBitmap(bmp, null, dest, null)
                                    cursorY += drawH + 8f
                                } finally {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                }
            }

            currentPage?.let { lastPage ->
                canvas?.drawText("Page $pageNumber", pageWidth / 2f, pageHeight - 22f, footerPaint)
                document.finishPage(lastPage)
                currentPage = null
            }

            FileOutputStream(outFile).use { document.writeTo(it) }
            return pageNumber.coerceAtLeast(1)
        } finally {
            currentPage?.let { runCatching { document.finishPage(it) } }
            document.close()
        }
    }

    private fun buildParagraphSpannable(paragraph: WordParagraph): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        val defaultSizeSp = when (paragraph.style) {
            WordParagraphStyle.TITLE -> 20f
            WordParagraphStyle.SUBTITLE -> 13.5f
            WordParagraphStyle.HEADING_1 -> 16.5f
            WordParagraphStyle.HEADING_2 -> 14f
            WordParagraphStyle.HEADING_3 -> 12.2f
            WordParagraphStyle.NORMAL -> 11f
        }
        val styleForcesBold = paragraph.style != WordParagraphStyle.NORMAL &&
            paragraph.style != WordParagraphStyle.SUBTITLE

        if (!paragraph.listMarker.isNullOrEmpty()) {
            val start = sb.length
            sb.append(paragraph.listMarker)
            sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(AbsoluteSizeSpan(defaultSizeSp.toInt(), false), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        paragraph.runs.forEach { run ->
            val start = sb.length
            sb.append(run.text)
            val end = sb.length
            if (end > start) {
                val isBold = run.bold || styleForcesBold
                val styleFlag = when {
                    isBold && run.italic -> Typeface.BOLD_ITALIC
                    isBold -> Typeface.BOLD
                    run.italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                if (styleFlag != Typeface.NORMAL) {
                    sb.setSpan(StyleSpan(styleFlag), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (run.underline) {
                    sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                if (run.strikeThrough) {
                    sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                val sizePt = (run.fontSizeSp ?: defaultSizeSp).coerceIn(7f, 40f).toInt()
                sb.setSpan(AbsoluteSizeSpan(sizePt, false), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                run.colorRgbHex?.let { hex ->
                    runCatching { Color.parseColor("#$hex") }.getOrNull()?.let { colorInt ->
                        sb.setSpan(ForegroundColorSpan(colorInt), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
            }
        }
        return sb
    }

    companion object {
        private const val MAX_TEXT_DOCUMENT_BYTES: Long = 15L * 1024L * 1024L
    }
}
