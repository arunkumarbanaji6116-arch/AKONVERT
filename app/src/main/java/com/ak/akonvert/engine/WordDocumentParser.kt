package com.ak.akonvert.engine

import com.ak.akonvert.utils.FormatUtils
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

enum class WordParagraphStyle {
    NORMAL,
    TITLE,
    SUBTITLE,
    HEADING_1,
    HEADING_2,
    HEADING_3
}

enum class WordAlignment {
    LEFT,
    CENTER,
    RIGHT,
    JUSTIFY
}

data class WordRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikeThrough: Boolean = false,
    val fontSizeSp: Float? = null,
    val colorRgbHex: String? = null
)

sealed interface WordBlock

data class WordParagraph(
    val runs: List<WordRun>,
    val style: WordParagraphStyle = WordParagraphStyle.NORMAL,
    val alignment: WordAlignment = WordAlignment.LEFT,
    val listMarker: String? = null,
    val spaceAfterPt: Float = 6f
) : WordBlock

data class WordTable(
    val rows: List<List<String>>
) : WordBlock

data class WordImage(
    val bytes: ByteArray,
    val fileName: String
) : WordBlock {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is WordImage) return false
        return fileName == other.fileName && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int = 31 * fileName.hashCode() + bytes.contentHashCode()
}

data object WordPageBreak : WordBlock

data class ParsedWordDocument(
    val sourceFormatLabel: String,
    val blocks: List<WordBlock>,
    val warningNote: String? = null
)

/**
 * Pure-Kotlin + JDK XML Word (.docx / .doc) parser with strict validation and no third-party bloat.
 * Tested directly on JVM and Android runtime.
 */
object WordDocumentParser {

    /** Maximum raw Word document (.docx / .doc) input size allowed for safe in-memory parsing (25 MB). */
    const val MAX_INPUT_FILE_BYTES: Long = 25L * 1024L * 1024L
    const val MAX_ENTRY_BYTES = 20 * 1024 * 1024
    const val MAX_TOTAL_UNZIPPED_BYTES = 40 * 1024 * 1024

    fun parse(
        inputStream: InputStream,
        fileName: String,
        knownSizeBytes: Long = -1L,
        maxInputBytes: Long = MAX_INPUT_FILE_BYTES
    ): ParsedWordDocument {
        if (knownSizeBytes > maxInputBytes) {
            throw IllegalArgumentException(
                "Word document (${FormatUtils.formatBytes(knownSizeBytes)}) exceeds the ${FormatUtils.formatBytes(maxInputBytes)} safety limit."
            )
        }
        val rawBytes = readBoundedBytes(
            inputStream = inputStream,
            maxBytes = maxInputBytes,
            limitErrorMessage = "Word document exceeds the ${FormatUtils.formatBytes(maxInputBytes)} safety limit."
        )
        if (rawBytes.isEmpty()) {
            throw IllegalArgumentException("Selected Word file is empty.")
        }

        return when {
            isZipMagic(rawBytes) -> parseDocx(rawBytes, sourceLabel = "DOCX")
            isOle2Magic(rawBytes) -> parseLegacyBinaryDoc(rawBytes)
            isRtfMagic(rawBytes) -> parseRtf(rawBytes)
            isHtmlText(rawBytes) -> parseHtmlAsWord(rawBytes)
            fileName.lowercase(Locale.US).endsWith(".doc") -> {
                throw IllegalArgumentException(
                    "Unsupported .doc structure. Only standard Word 97-2003 (.doc), RTF, or .docx files are supported."
                )
            }
            else -> {
                throw IllegalArgumentException(
                    "File is not a valid Word (.docx or .doc) document."
                )
            }
        }
    }

    private fun readBoundedBytes(
        inputStream: InputStream,
        maxBytes: Long,
        limitErrorMessage: String
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = inputStream.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException(limitErrorMessage)
            }
            baos.write(buffer, 0, read)
        }
        return baos.toByteArray()
    }

    fun parseDocx(bytes: ByteArray, sourceLabel: String = "DOCX"): ParsedWordDocument {
        val entries = linkedMapOf<String, ByteArray>()
        var totalBytes = 0L

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.trimStart('/')
                if (!entry.isDirectory && isRelevantDocxEntry(name)) {
                    val remainingBudget = (MAX_TOTAL_UNZIPPED_BYTES.toLong() - totalBytes).coerceAtLeast(0L)
                    val entryCap = minOf(MAX_ENTRY_BYTES.toLong(), remainingBudget)
                    val data = readBoundedBytes(
                        inputStream = zis,
                        maxBytes = entryCap,
                        limitErrorMessage = if (entryCap < MAX_ENTRY_BYTES.toLong()) {
                            "DOCX document exceeds memory safety limit."
                        } else {
                            "DOCX entry '$name' exceeds size limit."
                        }
                    )
                    totalBytes += data.size
                    entries[name] = data
                }
                zis.closeEntry()
            }
        }

        if ("EncryptedPackage" in entries) {
            throw IllegalArgumentException("Password-protected or encrypted DOCX documents cannot be converted offline.")
        }

        val docXml = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Invalid DOCX archive: missing word/document.xml.")

        val relationships = entries["word/_rels/document.xml.rels"]?.let(::parseRelationships) ?: emptyMap()
        val numIdToOrdered = entries["word/numbering.xml"]?.let(::parseNumberingTypes) ?: emptyMap()
        val listCounters = mutableMapOf<String, Int>()

        val doc = newSecureDocumentBuilder().parse(ByteArrayInputStream(docXml))
        val body = doc.documentElement.firstChildElementByLocalName("body")
            ?: throw IllegalArgumentException("Invalid DOCX content: missing document body.")

        val blocks = mutableListOf<WordBlock>()
        var node = body.firstChild
        while (node != null) {
            if (node is Element) {
                when (localName(node)) {
                    "p" -> parseParagraphBlocks(
                        pElement = node,
                        relationships = relationships,
                        entries = entries,
                        numIdToOrdered = numIdToOrdered,
                        listCounters = listCounters,
                        out = blocks
                    )
                    "tbl" -> parseTable(node)?.let { blocks += it }
                    "sectPr" -> Unit
                }
            }
            node = node.nextSibling
        }

        if (blocks.isEmpty()) {
            blocks += WordParagraph(
                runs = listOf(WordRun(text = "(Document contains no visible text or media)")),
                style = WordParagraphStyle.NORMAL
            )
        }

        return ParsedWordDocument(
            sourceFormatLabel = sourceLabel,
            blocks = blocks
        )
    }

    private fun parseParagraphBlocks(
        pElement: Element,
        relationships: Map<String, String>,
        entries: Map<String, ByteArray>,
        numIdToOrdered: Map<String, Boolean>,
        listCounters: MutableMap<String, Int>,
        out: MutableList<WordBlock>
    ) {
        val pPr = pElement.firstChildElementByLocalName("pPr")
        val styleId = pPr?.firstChildElementByLocalName("pStyle")?.attrVal()
        val style = mapParagraphStyle(styleId)

        val alignRaw = pPr?.firstChildElementByLocalName("jc")?.attrVal()?.lowercase(Locale.US)
        val alignment = when (alignRaw) {
            "center" -> WordAlignment.CENTER
            "right", "end" -> WordAlignment.RIGHT
            "both", "distribute" -> WordAlignment.JUSTIFY
            else -> WordAlignment.LEFT
        }

        val numPr = pPr?.firstChildElementByLocalName("numPr")
        val numId = numPr?.firstChildElementByLocalName("numId")?.attrVal()
        val ilvl = numPr?.firstChildElementByLocalName("ilvl")?.attrVal()?.toIntOrNull() ?: 0
        val listMarker = if (!numId.isNullOrBlank() && numId != "0") {
            val indent = "  ".repeat(ilvl.coerceIn(0, 4))
            val isOrdered = numIdToOrdered[numId] == true
            if (isOrdered) {
                val counterKey = "$numId:$ilvl"
                val next = (listCounters[counterKey] ?: 0) + 1
                listCounters[counterKey] = next
                "$indent$next. "
            } else {
                "$indent• "
            }
        } else {
            null
        }

        val runs = mutableListOf<WordRun>()
        var hasPageBreak = false
        val pendingImages = mutableListOf<WordImage>()

        var child = pElement.firstChild
        while (child != null) {
            if (child is Element) {
                when (localName(child)) {
                    "r" -> extractRun(
                        rElement = child,
                        relationships = relationships,
                        entries = entries,
                        runsOut = runs,
                        imagesOut = pendingImages,
                        onPageBreak = { hasPageBreak = true }
                    )
                    "hyperlink" -> {
                        var hChild = child.firstChild
                        while (hChild != null) {
                            if (hChild is Element && localName(hChild) == "r") {
                                extractRun(
                                    rElement = hChild,
                                    relationships = relationships,
                                    entries = entries,
                                    runsOut = runs,
                                    imagesOut = pendingImages,
                                    onPageBreak = { hasPageBreak = true },
                                    forceUnderline = true
                                )
                            }
                            hChild = hChild.nextSibling
                        }
                    }
                }
            }
            child = child.nextSibling
        }

        if (runs.isNotEmpty() || listMarker != null) {
            out += WordParagraph(
                runs = runs,
                style = style,
                alignment = alignment,
                listMarker = listMarker,
                spaceAfterPt = when (style) {
                    WordParagraphStyle.TITLE -> 10f
                    WordParagraphStyle.SUBTITLE -> 8f
                    WordParagraphStyle.HEADING_1 -> 8f
                    WordParagraphStyle.HEADING_2 -> 6f
                    WordParagraphStyle.HEADING_3 -> 5f
                    WordParagraphStyle.NORMAL -> 5f
                }
            )
        } else if (pendingImages.isEmpty() && !hasPageBreak) {
            // Preserve intentional blank spacing paragraph cleanly
            out += WordParagraph(runs = listOf(WordRun(text = "")), spaceAfterPt = 6f)
        }

        out += pendingImages
        if (hasPageBreak) {
            out += WordPageBreak
        }
    }

    private fun extractRun(
        rElement: Element,
        relationships: Map<String, String>,
        entries: Map<String, ByteArray>,
        runsOut: MutableList<WordRun>,
        imagesOut: MutableList<WordImage>,
        onPageBreak: () -> Unit,
        forceUnderline: Boolean = false
    ) {
        val rPr = rElement.firstChildElementByLocalName("rPr")
        val bold = rPr?.firstChildElementByLocalName("b")?.isOnFlag() == true
        val italic = rPr?.firstChildElementByLocalName("i")?.isOnFlag() == true
        val underlineVal = rPr?.firstChildElementByLocalName("u")?.attrVal()
        val underline = forceUnderline || (!underlineVal.isNullOrEmpty() && underlineVal != "none")
        val strike = rPr?.firstChildElementByLocalName("strike")?.isOnFlag() == true
        val fontSizeSp = rPr?.firstChildElementByLocalName("sz")?.attrVal()?.toFloatOrNull()?.div(2f)
        val colorHex = rPr?.firstChildElementByLocalName("color")?.attrVal()
            ?.takeIf { it.length == 6 && !it.equals("auto", ignoreCase = true) }

        val sb = StringBuilder()
        fun flushText() {
            if (sb.isNotEmpty()) {
                runsOut += WordRun(
                    text = sb.toString(),
                    bold = bold,
                    italic = italic,
                    underline = underline,
                    strikeThrough = strike,
                    fontSizeSp = fontSizeSp,
                    colorRgbHex = colorHex
                )
                sb.clear()
            }
        }

        var child = rElement.firstChild
        while (child != null) {
            if (child is Element) {
                when (localName(child)) {
                    "t", "delText", "instrText" -> sb.append(child.textContent.orEmpty())
                    "tab" -> sb.append("    ")
                    "br" -> {
                        val brType = child.attrByLocalName("type")
                        if (brType.equals("page", ignoreCase = true)) {
                            flushText()
                            onPageBreak()
                        } else {
                            sb.append('\n')
                        }
                    }
                    "drawing", "pict" -> {
                        flushText()
                        collectEmbeddedImages(child, relationships, entries, imagesOut)
                    }
                }
            }
            child = child.nextSibling
        }
        flushText()
    }

    private fun collectEmbeddedImages(
        root: Element,
        relationships: Map<String, String>,
        entries: Map<String, ByteArray>,
        out: MutableList<WordImage>
    ) {
        val queue = ArrayDeque<Element>()
        queue += root
        while (queue.isNotEmpty()) {
            val el = queue.removeFirst()
            val ln = localName(el)
            if (ln == "blip" || ln == "imagedata") {
                val rId = el.attrByLocalName("embed") ?: el.attrByLocalName("id")
                val target = rId?.let { relationships[it] }
                if (!target.isNullOrBlank()) {
                    val normalizedPath = if (target.startsWith("word/")) target else "word/${target.trimStart('/')}"
                    val bytes = entries[normalizedPath] ?: entries[target.trimStart('/')]
                    if (bytes != null && bytes.isNotEmpty()) {
                        out += WordImage(bytes = bytes, fileName = normalizedPath.substringAfterLast('/'))
                    }
                }
            }
            var child = el.firstChild
            while (child != null) {
                if (child is Element) queue += child
                child = child.nextSibling
            }
        }
    }

    private fun parseTable(tbl: Element): WordTable? {
        val rows = mutableListOf<List<String>>()
        var rowNode = tbl.firstChild
        while (rowNode != null) {
            if (rowNode is Element && localName(rowNode) == "tr") {
                val cells = mutableListOf<String>()
                var cellNode = rowNode.firstChild
                while (cellNode != null) {
                    if (cellNode is Element && localName(cellNode) == "tc") {
                        cells += extractCellText(cellNode)
                    }
                    cellNode = cellNode.nextSibling
                }
                if (cells.isNotEmpty()) rows += cells
            }
            rowNode = rowNode.nextSibling
        }
        return if (rows.isEmpty()) null else WordTable(rows)
    }

    private fun extractCellText(tc: Element): String {
        val parts = mutableListOf<String>()
        var node = tc.firstChild
        while (node != null) {
            if (node is Element && localName(node) == "p") {
                val pBuf = StringBuilder()
                collectAllTextNodes(node, pBuf)
                val line = pBuf.toString().trim()
                if (line.isNotEmpty()) parts += line
            }
            node = node.nextSibling
        }
        return parts.joinToString("\n")
    }

    private fun collectAllTextNodes(element: Element, out: StringBuilder) {
        var child = element.firstChild
        while (child != null) {
            if (child is Element) {
                when (localName(child)) {
                    "t" -> out.append(child.textContent.orEmpty())
                    "tab" -> out.append(" ")
                    "br" -> out.append('\n')
                    else -> collectAllTextNodes(child, out)
                }
            }
            child = child.nextSibling
        }
    }

    private fun parseRelationships(relsXml: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        runCatching {
            val doc = newSecureDocumentBuilder().parse(ByteArrayInputStream(relsXml))
            val list = doc.getElementsByTagNameNS("*", "Relationship")
            val nodes = if (list.length > 0) list else doc.getElementsByTagName("Relationship")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as? Element ?: continue
                val id = el.getAttribute("Id")
                val target = el.getAttribute("Target")
                if (id.isNotBlank() && target.isNotBlank()) {
                    map[id] = target.removePrefix("../")
                }
            }
        }
        return map
    }

    private fun parseNumberingTypes(numberingXml: ByteArray): Map<String, Boolean> {
        val abstractOrdered = mutableMapOf<String, Boolean>()
        val numIdOrdered = mutableMapOf<String, Boolean>()
        runCatching {
            val doc = newSecureDocumentBuilder().parse(ByteArrayInputStream(numberingXml))
            val root = doc.documentElement
            var child = root.firstChild
            while (child != null) {
                if (child is Element) {
                    when (localName(child)) {
                        "abstractNum" -> {
                            val absId = child.attrByLocalName("abstractNumId")
                            val lvl = child.firstChildElementByLocalName("lvl")
                            val numFmt = lvl?.firstChildElementByLocalName("numFmt")?.attrVal()
                            if (!absId.isNullOrBlank()) {
                                abstractOrdered[absId] = numFmt != null && numFmt != "bullet"
                            }
                        }
                        "num" -> {
                            val numId = child.attrByLocalName("numId")
                            val absRef = child.firstChildElementByLocalName("abstractNumId")?.attrVal()
                            if (!numId.isNullOrBlank() && !absRef.isNullOrBlank()) {
                                numIdOrdered[numId] = abstractOrdered[absRef] == true
                            }
                        }
                    }
                }
                child = child.nextSibling
            }
        }
        return numIdOrdered
    }

    /**
     * Parses legacy Word 97-2003 OLE2 binary (.doc) documents directly via FAT sectors and WordDocument FIB/Piece Table.
     */
    internal fun parseLegacyBinaryDoc(bytes: ByteArray): ParsedWordDocument {
        if (bytes.size < 512) {
            throw IllegalArgumentException("Legacy .doc file is truncated or invalid.")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val sectorShift = buf.getShort(0x1E).toInt() and 0xFFFF
        if (sectorShift !in 9..12) {
            throw IllegalArgumentException("Unsupported OLE2 sector size in legacy .doc file.")
        }
        val sectorSize = 1 shl sectorShift
        val miniSectorShift = buf.getShort(0x20).toInt() and 0xFFFF
        val miniSectorSize = 1 shl miniSectorShift
        val firstDirSector = buf.getInt(0x30)
        val miniCutoff = buf.getInt(0x38)
        val firstMiniFatSector = buf.getInt(0x3C)
        val numMiniFatSectors = buf.getInt(0x40)
        val firstDifatSector = buf.getInt(0x44)
        val numDifatSectors = buf.getInt(0x48)

        fun sectorOffset(secId: Int): Int = (secId + 1) * sectorSize

        // Build DIFAT sector list
        val fatSectorIds = mutableListOf<Int>()
        for (i in 0 until 109) {
            val sid = buf.getInt(0x4C + i * 4)
            if (sid >= 0) fatSectorIds += sid
        }
        var curDifat = firstDifatSector
        var difatVisited = 0
        while (curDifat >= 0 && difatVisited < numDifatSectors && difatVisited < 256) {
            val base = sectorOffset(curDifat)
            if (base + sectorSize > bytes.size) break
            val entriesPerSec = (sectorSize / 4) - 1
            for (i in 0 until entriesPerSec) {
                val sid = buf.getInt(base + i * 4)
                if (sid >= 0) fatSectorIds += sid
            }
            curDifat = buf.getInt(base + entriesPerSec * 4)
            difatVisited++
        }

        val fat = IntArray(fatSectorIds.size * (sectorSize / 4)) { -1 }
        var fatCursor = 0
        for (sid in fatSectorIds) {
            val base = sectorOffset(sid)
            if (base < 0 || base + sectorSize > bytes.size) continue
            for (i in 0 until sectorSize / 4) {
                fat[fatCursor++] = buf.getInt(base + i * 4)
            }
        }

        fun readChain(startSector: Int, expectedSize: Int): ByteArray {
            if (startSector < 0) return ByteArray(0)
            val out = java.io.ByteArrayOutputStream()
            var sec = startSector
            val visited = HashSet<Int>()
            while (sec >= 0 && sec < fat.size && visited.add(sec)) {
                val off = sectorOffset(sec)
                if (off < 0 || off + sectorSize > bytes.size) break
                out.write(bytes, off, sectorSize)
                if (expectedSize > 0 && out.size() >= expectedSize) break
                sec = fat[sec]
            }
            val raw = out.toByteArray()
            return if (expectedSize in 1..raw.size) raw.copyOf(expectedSize) else raw
        }

        val dirBytes = readChain(firstDirSector, -1)
        data class OleEntry(val name: String, val type: Int, val startSec: Int, val size: Int)
        val dirEntries = mutableListOf<OleEntry>()
        val dirBuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
        var entryOff = 0
        while (entryOff + 128 <= dirBytes.size) {
            val nameLen = dirBuf.getShort(entryOff + 0x40).toInt() and 0xFFFF
            val type = dirBytes[entryOff + 0x42].toInt() and 0xFF
            val startSec = dirBuf.getInt(entryOff + 0x74)
            val size = dirBuf.getInt(entryOff + 0x78)
            val clampedLen = (nameLen - 2).coerceIn(0, 62)
            val name = if (clampedLen > 0) {
                String(dirBytes, entryOff, clampedLen, StandardCharsets.UTF_16LE)
            } else ""
            dirEntries += OleEntry(name, type, startSec, size)
            entryOff += 128
        }

        val rootEntry = dirEntries.firstOrNull { it.type == 5 }
        val miniStreamBytes = if (rootEntry != null && rootEntry.startSec >= 0) {
            readChain(rootEntry.startSec, rootEntry.size)
        } else ByteArray(0)
        val miniFatRaw = if (numMiniFatSectors > 0 && firstMiniFatSector >= 0) {
            readChain(firstMiniFatSector, numMiniFatSectors * sectorSize)
        } else ByteArray(0)
        val miniFat = IntArray(miniFatRaw.size / 4) { idx ->
            ByteBuffer.wrap(miniFatRaw, idx * 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        }

        fun readStream(entry: OleEntry): ByteArray {
            if (entry.size <= 0) return ByteArray(0)
            if (entry.type != 5 && entry.size < miniCutoff && miniStreamBytes.isNotEmpty() && miniFat.isNotEmpty()) {
                val out = java.io.ByteArrayOutputStream()
                var sec = entry.startSec
                val visited = HashSet<Int>()
                while (sec >= 0 && sec < miniFat.size && visited.add(sec)) {
                    val off = sec * miniSectorSize
                    if (off + miniSectorSize > miniStreamBytes.size) break
                    out.write(miniStreamBytes, off, miniSectorSize)
                    if (out.size() >= entry.size) break
                    sec = miniFat[sec]
                }
                val raw = out.toByteArray()
                return if (entry.size <= raw.size) raw.copyOf(entry.size) else raw
            }
            return readChain(entry.startSec, entry.size)
        }

        if (dirEntries.any { it.name.equals("EncryptedPackage", ignoreCase = true) }) {
            throw IllegalArgumentException("Password-protected or encrypted .doc files are not supported offline.")
        }

        val wordEntry = dirEntries.firstOrNull { it.name == "WordDocument" }
            ?: throw IllegalArgumentException("Legacy OLE2 file is missing the WordDocument stream.")
        val wordStream = readStream(wordEntry)
        if (wordStream.size < 0x100) {
            throw IllegalArgumentException("Corrupted WordDocument stream in legacy .doc file.")
        }

        val wBuf = ByteBuffer.wrap(wordStream).order(ByteOrder.LITTLE_ENDIAN)
        val flags = wBuf.getShort(0x0A).toInt() and 0xFFFF
        val isEncrypted = (flags and 0x0100) != 0
        if (isEncrypted) {
            throw IllegalArgumentException("Password-protected or encrypted legacy .doc files are not supported.")
        }
        val use1Table = (flags and 0x0200) != 0
        val ccpText = wBuf.getInt(0x4C)
        val fcClx = wBuf.getInt(0x1A2)
        val lcbClx = wBuf.getInt(0x1A6)

        val tableName = if (use1Table) "1Table" else "0Table"
        val tableBytes = dirEntries.firstOrNull { it.name == tableName }?.let(::readStream) ?: ByteArray(0)

        var extractedText = extractPieceTableText(wordStream, tableBytes, fcClx, lcbClx, ccpText)
        if (extractedText.isNullOrBlank()) {
            // Fallback to FIB fcMin..fcMac contiguous text span for simple pre-Word2007 files
            val fcMin = wBuf.getInt(0x18).coerceIn(0, wordStream.size)
            val fcMac = wBuf.getInt(0x1C).coerceIn(fcMin, wordStream.size)
            if (fcMac > fcMin) {
                val cp1252 = Charset.forName("windows-1252")
                extractedText = String(wordStream, fcMin, fcMac - fcMin, cp1252)
            }
        }

        val cleaned = extractedText.orEmpty()
            .replace('\u0007', '\t')
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .replace(Regex("[\\x00-\\x08\\x0B\\x0E-\\x1F]"), "")

        val blocks = mutableListOf<WordBlock>()
        cleaned.split('\u000C').forEachIndexed { pageIdx, section ->
            if (pageIdx > 0) blocks += WordPageBreak
            section.lines().forEach { line ->
                val cleanLine = line.replace('\t', ' ').trimEnd()
                if (cleanLine.isBlank()) {
                    blocks += WordParagraph(runs = listOf(WordRun("")), spaceAfterPt = 6f)
                } else {
                    blocks += WordParagraph(
                        runs = listOf(WordRun(cleanLine)),
                        style = WordParagraphStyle.NORMAL,
                        spaceAfterPt = 5f
                    )
                }
            }
        }

        if (blocks.isEmpty()) {
            throw IllegalArgumentException("No readable text content found in legacy .doc file.")
        }

        return ParsedWordDocument(
            sourceFormatLabel = "DOC (Legacy Binary)",
            blocks = blocks,
            warningNote = "Legacy .doc parsed via OLE2 text/paragraph extraction; complex floating layouts are simplified."
        )
    }

    private fun extractPieceTableText(
        wordStream: ByteArray,
        tableBytes: ByteArray,
        fcClx: Int,
        lcbClx: Int,
        ccpText: Int
    ): String? {
        if (tableBytes.isEmpty() || lcbClx <= 0 || fcClx < 0 || fcClx + lcbClx > tableBytes.size) {
            return null
        }
        val tBuf = ByteBuffer.wrap(tableBytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = fcClx
        val end = fcClx + lcbClx
        while (pos < end) {
            val clxt = tableBytes[pos].toInt() and 0xFF
            if (clxt == 1) {
                if (pos + 3 > end) return null
                val grpprlSize = tBuf.getShort(pos + 1).toInt() and 0xFFFF
                pos += 3 + grpprlSize
            } else if (clxt == 2) {
                if (pos + 5 > end) return null
                val lcb = tBuf.getInt(pos + 1)
                val pcdStart = pos + 5
                if (pcdStart + lcb > end || lcb < 4) return null
                val nPieces = (lcb - 4) / 12
                if (nPieces <= 0) return null
                val cpArray = IntArray(nPieces + 1) { i -> tBuf.getInt(pcdStart + i * 4) }
                val pcdOffset = pcdStart + (nPieces + 1) * 4
                val cp1252 = Charset.forName("windows-1252")
                val out = StringBuilder()
                for (i in 0 until nPieces) {
                    val cpStart = cpArray[i]
                    val cpEnd = cpArray[i + 1]
                    if (ccpText > 0 && cpStart >= ccpText) break
                    val charCount = ((if (ccpText > 0) minOf(cpEnd, ccpText) else cpEnd) - cpStart).coerceAtLeast(0)
                    if (charCount == 0) continue

                    val fcCompressed = tBuf.getInt(pcdOffset + i * 8 + 2)
                    val isCompressedAnsi = (fcCompressed and 0x40000000) != 0
                    val rawFc = fcCompressed and 0x3FFFFFFF
                    if (isCompressedAnsi) {
                        val byteOffset = rawFc / 2
                        val available = (wordStream.size - byteOffset).coerceAtLeast(0)
                        val take = minOf(charCount, available)
                        if (take > 0) {
                            out.append(String(wordStream, byteOffset, take, cp1252))
                        }
                    } else {
                        val availableBytes = (wordStream.size - rawFc).coerceAtLeast(0)
                        val takeBytes = minOf(charCount * 2, availableBytes and -2)
                        if (takeBytes > 0) {
                            out.append(String(wordStream, rawFc, takeBytes, StandardCharsets.UTF_16LE))
                        }
                    }
                }
                return out.toString()
            } else {
                return null
            }
        }
        return null
    }

    internal fun parseRtf(bytes: ByteArray): ParsedWordDocument {
        val raw = String(bytes, StandardCharsets.ISO_8859_1)
        val out = StringBuilder()
        var depth = 0
        var skipDepth: Int? = null
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when (ch) {
                '{' -> {
                    depth++
                    i++
                }
                '}' -> {
                    if (skipDepth == depth) skipDepth = null
                    depth = (depth - 1).coerceAtLeast(0)
                    i++
                }
                '\\' -> {
                    if (i + 1 >= raw.length) break
                    val next = raw[i + 1]
                    if (next == '\'' && i + 3 < raw.length) {
                        val hex = raw.substring(i + 2, i + 4).toIntOrNull(16)
                        if (skipDepth == null && hex != null) out.append(hex.toChar())
                        i += 4
                    } else if (next == '\\' || next == '{' || next == '}') {
                        if (skipDepth == null) out.append(next)
                        i += 2
                    } else if (next == '*') {
                        if (skipDepth == null) skipDepth = depth
                        i += 2
                    } else {
                        var j = i + 1
                        while (j < raw.length && raw[j].isLetter()) j++
                        val word = raw.substring(i + 1, j)
                        while (j < raw.length && (raw[j].isDigit() || raw[j] == '-')) j++
                        if (j < raw.length && raw[j] == ' ') j++
                        if (word in RTF_SKIP_GROUPS && skipDepth == null) {
                            skipDepth = depth
                        } else if (skipDepth == null) {
                            when (word) {
                                "par", "line" -> out.append('\n')
                                "tab" -> out.append("    ")
                                "page" -> out.append('\u000C')
                            }
                        }
                        i = j
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (skipDepth == null) out.append(ch)
                    i++
                }
            }
        }

        val blocks = out.toString()
            .lines()
            .map { it.trimEnd() }
            .map { line -> WordParagraph(runs = listOf(WordRun(line))) }
        return ParsedWordDocument(
            sourceFormatLabel = "RTF (.doc)",
            blocks = if (blocks.isEmpty()) listOf(WordParagraph(listOf(WordRun("")))) else blocks,
            warningNote = "RTF-encoded .doc extracted as clean paragraphs."
        )
    }

    private fun parseHtmlAsWord(bytes: ByteArray): ParsedWordDocument {
        val plain = DocumentTransform.htmlToPlainText(String(bytes, StandardCharsets.UTF_8))
        val blocks = plain.lines().map { WordParagraph(runs = listOf(WordRun(it))) }
        return ParsedWordDocument(
            sourceFormatLabel = "HTML (.doc)",
            blocks = if (blocks.isEmpty()) listOf(WordParagraph(listOf(WordRun("")))) else blocks,
            warningNote = "HTML-backed .doc converted to clean paragraphs."
        )
    }

    private fun isRelevantDocxEntry(name: String): Boolean {
        return name == "word/document.xml" ||
            name == "word/_rels/document.xml.rels" ||
            name == "word/numbering.xml" ||
            name == "EncryptedPackage" ||
            name.startsWith("word/media/")
    }

    private fun isZipMagic(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

    private fun isOle2Magic(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()

    private fun isRtfMagic(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, 16), StandardCharsets.US_ASCII).trimStart()
        return head.startsWith("{\\rtf", ignoreCase = true)
    }

    private fun isHtmlText(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, 256), StandardCharsets.UTF_8).trimStart()
        return head.startsWith("<html", ignoreCase = true) ||
            head.startsWith("<!doctype html", ignoreCase = true)
    }

    private fun mapParagraphStyle(styleId: String?): WordParagraphStyle {
        val norm = styleId?.lowercase(Locale.US) ?: return WordParagraphStyle.NORMAL
        return when {
            norm == "title" -> WordParagraphStyle.TITLE
            norm == "subtitle" -> WordParagraphStyle.SUBTITLE
            norm == "heading1" || norm == "heading 1" || norm == "h1" -> WordParagraphStyle.HEADING_1
            norm == "heading2" || norm == "heading 2" || norm == "h2" -> WordParagraphStyle.HEADING_2
            norm == "heading3" || norm == "heading 3" || norm == "h3" -> WordParagraphStyle.HEADING_3
            else -> WordParagraphStyle.NORMAL
        }
    }

    private fun newSecureDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newDocumentBuilder()

    private fun localName(node: Node): String = node.localName ?: node.nodeName.substringAfter(':')

    private fun Element.firstChildElementByLocalName(target: String): Element? {
        var child = firstChild
        while (child != null) {
            if (child is Element && localName(child) == target) return child
            child = child.nextSibling
        }
        return null
    }

    private fun Element.attrByLocalName(target: String): String? {
        for (i in 0 until attributes.length) {
            val attr = attributes.item(i)
            val ln = attr.localName ?: attr.nodeName.substringAfter(':')
            if (ln == target) return attr.nodeValue
        }
        return null
    }

    private fun Element.attrVal(): String? = attrByLocalName("val")

    private fun Element.isOnFlag(): Boolean {
        val raw = attrVal()?.lowercase(Locale.US) ?: return true
        return raw != "0" && raw != "false" && raw != "off"
    }

    private val RTF_SKIP_GROUPS = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "object",
        "header", "footer", "headerl", "headerr", "headerf", "footerl", "footerr", "footerf", "fldinst"
    )
}
