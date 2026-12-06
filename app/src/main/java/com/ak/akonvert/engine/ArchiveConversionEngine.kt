package com.ak.akonvert.engine

import android.content.Context
import android.net.Uri
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.filemanager.StorageCheckResult
import com.ak.akonvert.utils.FormatUtils
import com.ak.akonvert.utils.MimeTypeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Thrown when an archive exceeds documented entry count, size, or compression ratio limits.
 */
class ArchiveLimitException(message: String) : IllegalArgumentException(message)

/**
 * Configurable safety bounds for local archive extraction to guard against Zip bombs and DoS inputs.
 */
data class ArchiveExtractionLimits(
    val maxTotalExtractedBytes: Long = DEFAULT_MAX_TOTAL_EXTRACTED_BYTES,
    val maxEntryCount: Int = DEFAULT_MAX_ENTRY_COUNT,
    val maxSingleEntryBytes: Long = DEFAULT_MAX_SINGLE_ENTRY_BYTES,
    val maxCompressionRatio: Double = DEFAULT_MAX_COMPRESSION_RATIO
) {
    companion object {
        const val DEFAULT_MAX_TOTAL_EXTRACTED_BYTES: Long = 100L * 1024L * 1024L
        const val DEFAULT_MAX_ENTRY_COUNT: Int = 500
        const val DEFAULT_MAX_SINGLE_ENTRY_BYTES: Long = 50L * 1024L * 1024L
        const val DEFAULT_MAX_COMPRESSION_RATIO: Double = 100.0
    }
}

/**
 * Pure-Kotlin/Java archive utilities (ZIP, POSIX USTAR TAR, TAR.GZ) using bounded streaming I/O,
 * Zip-Slip path traversal blocking, and Zip-bomb extraction limits.
 */
object ArchiveCodec {

    private const val STREAM_BUFFER_BYTES = 8 * 1024
    private const val RATIO_CHECK_MIN_ENTRY_BYTES = 1L * 1024L * 1024L

    data class ArchiveInputEntry(
        val name: String,
        val sizeBytes: Long,
        val openStream: () -> InputStream
    )

    fun createZip(entries: List<ArchiveInputEntry>, outputStream: OutputStream) {
        ZipOutputStream(BufferedOutputStream(outputStream, STREAM_BUFFER_BYTES)).use { zos ->
            val usedNames = mutableSetOf<String>()
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            for (entry in entries) {
                val safeName = deduplicateName(sanitizeEntryName(entry.name), usedNames)
                zos.putNextEntry(ZipEntry(safeName))
                entry.openStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()
            }
        }
    }

    /**
     * Streams entries into a POSIX USTAR TAR archive using an 8 KB buffer (never buffering
     * entire payloads via readBytes). When [ArchiveInputEntry.sizeBytes] is unknown (< 0),
     * spools cleanly via a temporary file inside [tempDir] to resolve exact USTAR header length.
     */
    fun createTar(
        entries: List<ArchiveInputEntry>,
        outputStream: OutputStream,
        tempDir: File? = null
    ) {
        BufferedOutputStream(outputStream, STREAM_BUFFER_BYTES).use { bos ->
            val usedNames = mutableSetOf<String>()
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            for (entry in entries) {
                val safeName = deduplicateName(sanitizeEntryName(entry.name), usedNames)
                if (entry.sizeBytes >= 0L) {
                    writeTarEntryStreamed(
                        bos = bos,
                        entryName = safeName,
                        declaredSize = entry.sizeBytes,
                        streamProvider = entry.openStream,
                        buffer = buffer
                    )
                } else {
                    val spool = File.createTempFile("tar_spool_", ".tmp", tempDir)
                    try {
                        var spooledSize = 0L
                        entry.openStream().use { input ->
                            FileOutputStream(spool).use { out ->
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    out.write(buffer, 0, read)
                                    spooledSize += read
                                }
                            }
                        }
                        writeTarEntryStreamed(
                            bos = bos,
                            entryName = safeName,
                            declaredSize = spooledSize,
                            streamProvider = { spool.inputStream() },
                            buffer = buffer
                        )
                    } finally {
                        spool.delete()
                    }
                }
            }
            // Standard TAR end-of-archive marker: two 512-byte zero blocks
            bos.write(ByteArray(1024))
        }
    }

    private fun writeTarEntryStreamed(
        bos: BufferedOutputStream,
        entryName: String,
        declaredSize: Long,
        streamProvider: () -> InputStream,
        buffer: ByteArray
    ) {
        val header = buildTarHeader(entryName, declaredSize)
        bos.write(header)
        var written = 0L
        streamProvider().use { input ->
            while (written < declaredSize) {
                val toRead = minOf(buffer.size.toLong(), declaredSize - written).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read < 0) break
                bos.write(buffer, 0, read)
                written += read
            }
        }
        while (written < declaredSize) {
            bos.write(0)
            written++
        }
        val remainder = (declaredSize % 512L).toInt()
        if (remainder != 0) {
            bos.write(ByteArray(512 - remainder))
        }
    }

    fun createTarGz(
        entries: List<ArchiveInputEntry>,
        outputStream: OutputStream,
        tempDir: File? = null
    ) {
        GZIPOutputStream(BufferedOutputStream(outputStream, STREAM_BUFFER_BYTES)).use { gzip ->
            createTar(entries, gzip, tempDir)
        }
    }

    fun extractZip(
        inputStream: InputStream,
        targetDir: File,
        limits: ArchiveExtractionLimits = ArchiveExtractionLimits()
    ): List<File> {
        val targetDirCreated = !targetDir.exists() && targetDir.mkdirs()
        val extracted = mutableListOf<File>()
        val createdDirs = linkedSetOf<File>()
        var entryCount = 0
        var totalExtractedBytes = 0L

        try {
            val countingStream = CountingInputStream(BufferedInputStream(inputStream, STREAM_BUFFER_BYTES))
            ZipInputStream(countingStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val entryStartCompressedBytes = countingStream.bytesRead
                    entryCount++
                    if (entryCount > limits.maxEntryCount) {
                        throw ArchiveLimitException(
                            "Archive exceeds maximum entry limit (${limits.maxEntryCount} files)."
                        )
                    }
                    val outFile = safeResolveEntry(targetDir, entry.name)
                    if (entry.isDirectory) {
                        ensureDirectoriesTracked(outFile, targetDir, createdDirs)
                    } else {
                        if (entry.size > limits.maxSingleEntryBytes) {
                            throw ArchiveLimitException(
                                "Entry '${entry.name}' exceeds single-file limit (${FormatUtils.formatBytes(limits.maxSingleEntryBytes)})."
                            )
                        }
                        if (outFile.exists() && outFile !in extracted) {
                            throw IllegalStateException("Refusing to overwrite existing file '${outFile.name}'.")
                        }
                        outFile.parentFile?.let { parent ->
                            ensureDirectoriesTracked(parent, targetDir, createdDirs)
                        }
                        extracted += outFile
                        val headerCompressed = entry.compressedSize
                        val written = FileOutputStream(outFile).use { out ->
                            copyStreamBounded(
                                input = zis,
                                output = out,
                                entryName = entry.name,
                                maxEntryBytes = limits.maxSingleEntryBytes,
                                currentTotalBytes = totalExtractedBytes,
                                maxTotalBytes = limits.maxTotalExtractedBytes,
                                compressedBytesProvider = {
                                    val streamed = (countingStream.bytesRead - entryStartCompressedBytes).coerceAtLeast(1L)
                                    if (headerCompressed > 0L) minOf(headerCompressed, streamed + 512L) else streamed
                                },
                                maxCompressionRatio = limits.maxCompressionRatio
                            )
                        }
                        totalExtractedBytes += written
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            return extracted
        } catch (t: Throwable) {
            cleanupPartialExtraction(extracted, createdDirs, targetDir, targetDirCreated)
            throw t
        }
    }

    fun extractTar(
        inputStream: InputStream,
        targetDir: File,
        limits: ArchiveExtractionLimits = ArchiveExtractionLimits()
    ): List<File> {
        val targetDirCreated = !targetDir.exists() && targetDir.mkdirs()
        val extracted = mutableListOf<File>()
        val createdDirs = linkedSetOf<File>()
        val bis = BufferedInputStream(inputStream, STREAM_BUFFER_BYTES)
        val header = ByteArray(512)
        var entryCount = 0
        var totalExtractedBytes = 0L

        try {
            while (true) {
                val read = readFully(bis, header)
                if (read in 1 until 512) {
                    throw java.io.EOFException("Malformed or truncated TAR header.")
                }
                if (read == 0 || header.all { it == 0.toByte() }) break

                val name = parseTarString(header, 0, 100)
                val prefix = parseTarString(header, 345, 155)
                val fullName = if (prefix.isNotEmpty()) "$prefix/$name" else name
                val size = parseTarOctal(header, 124, 12)
                val typeFlag = header[156].toInt().toChar()

                if (fullName.isNotBlank()) {
                    entryCount++
                    if (entryCount > limits.maxEntryCount) {
                        throw ArchiveLimitException(
                            "Archive exceeds maximum entry limit (${limits.maxEntryCount} files)."
                        )
                    }
                    if (size < 0L || size > limits.maxSingleEntryBytes) {
                        throw ArchiveLimitException(
                            "Entry '$fullName' exceeds single-file limit (${FormatUtils.formatBytes(limits.maxSingleEntryBytes)})."
                        )
                    }
                    if (totalExtractedBytes + size > limits.maxTotalExtractedBytes) {
                        throw ArchiveLimitException(
                            "Archive exceeds maximum total extracted size (${FormatUtils.formatBytes(limits.maxTotalExtractedBytes)})."
                        )
                    }

                    val outFile = safeResolveEntry(targetDir, fullName)
                    if (typeFlag == '5') {
                        ensureDirectoriesTracked(outFile, targetDir, createdDirs)
                    } else if (typeFlag == '0' || typeFlag == '\u0000') {
                        if (outFile.exists() && outFile !in extracted) {
                            throw IllegalStateException("Refusing to overwrite existing file '${outFile.name}'.")
                        }
                        outFile.parentFile?.let { parent ->
                            ensureDirectoriesTracked(parent, targetDir, createdDirs)
                        }
                        extracted += outFile
                        FileOutputStream(outFile).use { out ->
                            copyExact(bis, out, size)
                        }
                        totalExtractedBytes += size
                    } else {
                        skipExact(bis, size)
                    }
                } else {
                    if (size > limits.maxSingleEntryBytes) {
                        throw ArchiveLimitException(
                            "Anonymous TAR entry exceeds single-file limit (${FormatUtils.formatBytes(limits.maxSingleEntryBytes)})."
                        )
                    }
                    skipExact(bis, size)
                }

                val remainder = (size % 512L).toInt()
                if (remainder != 0) {
                    skipExact(bis, (512 - remainder).toLong())
                }
            }
            return extracted
        } catch (t: Throwable) {
            cleanupPartialExtraction(extracted, createdDirs, targetDir, targetDirCreated)
            throw t
        }
    }

    fun extractGzip(
        inputStream: InputStream,
        sourceFileName: String,
        targetDir: File,
        limits: ArchiveExtractionLimits = ArchiveExtractionLimits()
    ): List<File> {
        val targetDirCreated = !targetDir.exists() && targetDir.mkdirs()
        val lower = sourceFileName.lowercase(Locale.US)
        val extracted = mutableListOf<File>()
        val createdDirs = linkedSetOf<File>()
        try {
            GZIPInputStream(BufferedInputStream(inputStream, STREAM_BUFFER_BYTES)).use { gzip ->
                if (lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
                    return extractTar(gzip, targetDir, limits)
                }
                // Peek first 512 bytes to detect tar inside .gz
                val peek = ByteArray(512)
                val firstRead = readFully(gzip, peek)
                if (firstRead == 512 && isUstarMagic(peek)) {
                    val combined = java.io.SequenceInputStream(
                        java.io.ByteArrayInputStream(peek),
                        gzip
                    )
                    return extractTar(combined, targetDir, limits)
                }
                val innerName = sourceFileName.removeSuffix(".gz").ifBlank { "extracted_file" }
                val outFile = safeResolveEntry(targetDir, innerName)
                if (outFile.exists()) {
                    throw IllegalStateException("Refusing to overwrite existing file '${outFile.name}'.")
                }
                outFile.parentFile?.let { parent ->
                    ensureDirectoriesTracked(parent, targetDir, createdDirs)
                }
                val singleCap = minOf(limits.maxSingleEntryBytes, limits.maxTotalExtractedBytes)
                extracted += outFile
                FileOutputStream(outFile).use { out ->
                    var total = 0L
                    if (firstRead > 0) {
                        if (firstRead > singleCap) {
                            throw ArchiveLimitException(
                                "GZIP output exceeds safety limit (${FormatUtils.formatBytes(singleCap)})."
                            )
                        }
                        out.write(peek, 0, firstRead)
                        total += firstRead
                    }
                    copyStreamBounded(
                        input = gzip,
                        output = out,
                        entryName = innerName,
                        maxEntryBytes = singleCap,
                        currentTotalBytes = total,
                        maxTotalBytes = limits.maxTotalExtractedBytes,
                        compressedBytesProvider = { -1L },
                        maxCompressionRatio = limits.maxCompressionRatio
                    )
                }
                return extracted
            }
        } catch (t: Throwable) {
            cleanupPartialExtraction(extracted, createdDirs, targetDir, targetDirCreated)
            throw t
        }
    }

    private fun copyStreamBounded(
        input: InputStream,
        output: OutputStream,
        entryName: String,
        maxEntryBytes: Long,
        currentTotalBytes: Long,
        maxTotalBytes: Long,
        compressedBytesProvider: () -> Long,
        maxCompressionRatio: Double
    ): Long {
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var entryBytes = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            entryBytes += read
            if (entryBytes > maxEntryBytes) {
                throw ArchiveLimitException(
                    "Entry '$entryName' exceeds maximum single-file extraction limit (${FormatUtils.formatBytes(maxEntryBytes)})."
                )
            }
            if (currentTotalBytes + entryBytes > maxTotalBytes) {
                throw ArchiveLimitException(
                    "Archive extraction exceeds total safety limit (${FormatUtils.formatBytes(maxTotalBytes)})."
                )
            }
            val compressedBytes = compressedBytesProvider()
            if (compressedBytes > 0L && entryBytes >= RATIO_CHECK_MIN_ENTRY_BYTES) {
                val ratio = entryBytes.toDouble() / compressedBytes.toDouble()
                if (ratio > maxCompressionRatio) {
                    throw ArchiveLimitException(
                        "Entry '$entryName' exceeds safe compression ratio (${maxCompressionRatio.toInt()}x) — potential Zip bomb."
                    )
                }
            }
            output.write(buffer, 0, read)
        }
        return entryBytes
    }

    private class CountingInputStream(delegate: InputStream) : FilterInputStream(delegate) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }
    }

    /**
     * Walks directory hierarchy inside [targetRoot] down to [dir] creating one level at a time,
     * recording only directories newly created by this extraction for exact rollback.
     */
    private fun ensureDirectoriesTracked(
        dir: File,
        targetRoot: File,
        createdDirs: MutableSet<File>
    ) {
        val rootCanonical = targetRoot.canonicalFile
        val dirCanonical = dir.canonicalFile
        if (dirCanonical == rootCanonical) return

        val stack = ArrayDeque<File>()
        var cursor: File? = dirCanonical
        while (cursor != null && cursor != rootCanonical) {
            stack.addFirst(cursor)
            cursor = cursor.parentFile
        }
        while (stack.isNotEmpty()) {
            val segment = stack.removeFirst()
            if (!segment.exists() && segment.mkdir()) {
                createdDirs += segment
            }
        }
    }

    private fun cleanupPartialExtraction(
        extracted: List<File>,
        createdDirs: Collection<File>,
        targetDir: File,
        targetDirCreated: Boolean
    ) {
        extracted.distinct().forEach { file ->
            runCatching { if (file.exists() && file.isFile) file.delete() }
        }
        createdDirs
            .sortedByDescending { it.path.length }
            .forEach { dir ->
                runCatching {
                    if (dir.exists() && dir.isDirectory && dir.listFiles()?.isEmpty() == true) {
                        dir.delete()
                    }
                }
            }
        if (targetDirCreated) {
            runCatching {
                if (targetDir.exists() && targetDir.isDirectory && targetDir.listFiles()?.isEmpty() == true) {
                    targetDir.delete()
                }
            }
        }
    }

    internal fun safeResolveEntry(targetDir: File, entryName: String): File {
        val cleanName = entryName.replace('\\', '/').trimStart('/')
        val resolved = File(targetDir, cleanName)
        val targetCanonical = targetDir.canonicalPath
        val resolvedCanonical = resolved.canonicalPath
        if (resolvedCanonical != targetCanonical &&
            !resolvedCanonical.startsWith(targetCanonical + File.separator)
        ) {
            throw SecurityException("Blocked unsafe archive path traversal: $entryName")
        }
        return resolved
    }

    private fun buildTarHeader(name: String, size: Long): ByteArray {
        val header = ByteArray(512)
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))

        writeOctal(header, 100, 8, 0b110100100L) // 0644
        writeOctal(header, 108, 8, 0L)
        writeOctal(header, 116, 8, 0L)
        writeOctal(header, 124, 12, size)
        writeOctal(header, 136, 12, System.currentTimeMillis() / 1000L)

        for (i in 148 until 156) header[i] = ' '.code.toByte()
        header[156] = '0'.code.toByte()

        val ustar = "ustar\u0000".toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(ustar, 0, header, 257, ustar.size)
        header[263] = '0'.code.toByte()
        header[264] = '0'.code.toByte()

        var checksum = 0L
        for (b in header) checksum += (b.toInt() and 0xFF)
        val chkStr = String.format(Locale.US, "%06o\u0000 ", checksum)
        System.arraycopy(chkStr.toByteArray(StandardCharsets.US_ASCII), 0, header, 148, 8)
        return header
    }

    private fun writeOctal(buffer: ByteArray, offset: Int, length: Int, value: Long) {
        val oct = java.lang.Long.toOctalString(value).padStart(length - 1, '0')
        val bytes = oct.takeLast(length - 1).toByteArray(StandardCharsets.US_ASCII)
        System.arraycopy(bytes, 0, buffer, offset, bytes.size)
        buffer[offset + length - 1] = 0
    }

    private fun parseTarString(buf: ByteArray, offset: Int, len: Int): String {
        var end = offset
        val limit = offset + len
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, StandardCharsets.UTF_8).trim()
    }

    private fun parseTarOctal(buf: ByteArray, offset: Int, len: Int): Long {
        val str = parseTarString(buf, offset, len).trim()
        return if (str.isEmpty()) 0L else str.toLongOrNull(8) ?: 0L
    }

    private fun isUstarMagic(header: ByteArray): Boolean {
        val magic = String(header, 257, 5, StandardCharsets.US_ASCII)
        return magic == "ustar"
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun copyExact(input: InputStream, output: OutputStream, count: Long) {
        val buf = ByteArray(STREAM_BUFFER_BYTES)
        var remaining = count
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) throw java.io.EOFException("Unexpected end of TAR archive entry.")
            output.write(buf, 0, n)
            remaining -= n
        }
    }

    private fun skipExact(input: InputStream, count: Long) {
        val buf = ByteArray(4096)
        var remaining = count
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) break
            remaining -= n
        }
    }

    private fun sanitizeEntryName(name: String): String =
        name.replace('\\', '/').substringAfterLast('/').ifBlank { "file" }

    private fun deduplicateName(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (true) {
            val candidate = "${base}_($counter)$ext"
            if (used.add(candidate)) return candidate
            counter++
        }
    }
}

class ArchiveConversionEngine(
    private val context: Context,
    private val fileManager: LocalFileManager
) : ConversionEngine {

    override val category: ToolCategory = ToolCategory.ARCHIVE
    override val engineName: String = "Local Archive Engine"
    override val isAvailableLocally: Boolean = true
    override val supportedInputFormats: Set<String> = setOf("ANY", "ZIP", "TAR", "GZ", "TGZ")
    override val supportedOutputFormats: Set<String> = setOf("ZIP", "TAR", "GZ", "FOLDER")

    override fun inspectCapability(inputFormat: String, targetFormat: String): EngineCapabilityReport {
        return EngineCapabilityReport(
            category = category,
            isEngineImplemented = true,
            summary = "Ready to create/extract $targetFormat archives locally with streaming I/O and Zip-bomb/Zip-Slip protection."
        )
    }

    override suspend fun execute(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult = withContext(Dispatchers.IO) {
        try {
            when (request.toolId) {
                "archive_create" -> createArchive(request, onProgress)
                "archive_extract" -> extractArchive(request, onProgress)
                else -> ConversionResult.Failure("Unknown archive action: ${request.toolId}")
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ConversionResult.Failure(t.message ?: "Archive operation failed.")
        }
    }

    private suspend fun createArchive(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val uris = request.allSourceUriStrings
        val inputSizes = uris.map { uriStr ->
            fileManager.queryUriSizeBytes(Uri.parse(uriStr)) ?: -1L
        }
        val knownTotalBytes = inputSizes.filter { it >= 0L }.sum()
        val storageCheck = fileManager.checkStorageForOperation(
            knownInputBytes = if (knownTotalBytes > 0L) knownTotalBytes else -1L,
            operationLabel = "creating archive",
            multiplier = 1.2
        )
        if (storageCheck is StorageCheckResult.Insufficient) {
            return ConversionResult.Failure(storageCheck.message)
        }

        val entries = uris.mapIndexed { idx, uriStr ->
            coroutineContext.ensureActive()
            val uri = Uri.parse(uriStr)
            val fallbackName = if (idx == 0) request.sourceFileName else "file_${idx + 1}"
            val name = request.additionalSourceNames.getOrNull(idx - 1)
                ?: fileManager.inspectUri(uri)?.name
                ?: fallbackName
            ArchiveCodec.ArchiveInputEntry(
                name = name,
                sizeBytes = inputSizes[idx],
                openStream = {
                    context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Cannot open $name")
                }
            )
        }

        val target = request.targetFormat.uppercase(Locale.US)
        val baseName = if (uris.size > 1) "archive_${uris.size}_files" else request.sourceFileName
        val ext = when (target) {
            "ZIP" -> "zip"
            "TAR" -> "tar"
            "GZ" -> "tar.gz"
            else -> return ConversionResult.Failure("Unsupported archive format: $target")
        }

        onProgress(ConversionProgress.Running(0.5f, "Compressing ${entries.size} file(s) into $target..."))
        val outFile = fileManager.resolveUniqueOutputFile(baseName, ext)
        var tempFile: File? = fileManager.createTempOutputFile("arch_", ".$ext")
        val workTmpDir = tempFile?.parentFile

        try {
            coroutineContext.ensureActive()
            val activeTemp = tempFile!!
            FileOutputStream(activeTemp).use { fos ->
                when (target) {
                    "ZIP" -> ArchiveCodec.createZip(entries, fos)
                    "TAR" -> ArchiveCodec.createTar(entries, fos, tempDir = workTmpDir)
                    "GZ" -> ArchiveCodec.createTarGz(entries, fos, tempDir = workTmpDir)
                }
            }
            fileManager.finalizeTempOutput(activeTemp, outFile)
            tempFile = null
        } finally {
            fileManager.cleanupTempFile(tempFile)
        }

        fileManager.refreshWorkspaceFiles()
        return ConversionResult.Success(
            outputUriString = fileManager.buildFileProviderUri(outFile).toString(),
            outputFileName = outFile.name,
            outputSizeBytes = outFile.length(),
            mimeType = MimeTypeUtils.mimeTypeForExtension(ext.substringAfterLast('.')),
            detailNote = "Packed ${entries.size} file(s)"
        )
    }

    private suspend fun extractArchive(
        request: ConversionRequest,
        onProgress: (ConversionProgress) -> Unit
    ): ConversionResult {
        val uri = Uri.parse(request.sourceUriString)
        val knownBytes = fileManager.queryUriSizeBytes(uri) ?: -1L
        val storageCheck = fileManager.checkStorageForOperation(
            knownInputBytes = knownBytes,
            operationLabel = "extracting ${request.sourceFileName}",
            multiplier = 3.0
        )
        if (storageCheck is StorageCheckResult.Insufficient) {
            return ConversionResult.Failure(storageCheck.message)
        }

        val ext = request.sourceFormat.uppercase(Locale.US)
        val folderName = request.sourceFileName.substringBeforeLast('.').ifBlank { "extracted" }
        val targetDir = fileManager.resolveUniqueSubdirectory(folderName)

        onProgress(ConversionProgress.Running(0.5f, "Unpacking ${request.sourceFileName}..."))
        val extractedFiles = try {
            coroutineContext.ensureActive()
            context.contentResolver.openInputStream(uri)?.use { stream ->
                when {
                    ext == "ZIP" -> ArchiveCodec.extractZip(stream, targetDir)
                    ext == "TAR" -> ArchiveCodec.extractTar(stream, targetDir)
                    ext == "GZ" || ext == "TGZ" || request.sourceFileName.lowercase(Locale.US).endsWith(".tar.gz") ->
                        ArchiveCodec.extractGzip(stream, request.sourceFileName, targetDir)
                    else -> {
                        if (targetDir.exists() && targetDir.listFiles()?.isEmpty() == true) {
                            targetDir.delete()
                        }
                        return ConversionResult.Failure("Unsupported archive type: $ext. Expected ZIP, TAR, or GZ.")
                    }
                }
            } ?: run {
                if (targetDir.exists() && targetDir.listFiles()?.isEmpty() == true) {
                    targetDir.delete()
                }
                return ConversionResult.Failure("Could not open archive stream.")
            }
        } catch (t: Throwable) {
            // ArchiveCodec rolls back only newly created files & subdirs; delete targetDir only if empty.
            if (targetDir.exists() && targetDir.listFiles()?.isEmpty() == true) {
                targetDir.delete()
            }
            throw t
        }

        if (extractedFiles.isEmpty()) {
            if (targetDir.exists() && targetDir.listFiles()?.isEmpty() == true) {
                targetDir.delete()
            }
            return ConversionResult.Failure("Archive contained no extractable files.")
        }

        fileManager.refreshWorkspaceFiles()
        val first = extractedFiles.first()
        val firstExt = MimeTypeUtils.extensionFromName(first.name).lowercase(Locale.US)
        return ConversionResult.Success(
            outputUriString = fileManager.buildFileProviderUri(first).toString(),
            outputFileName = "${targetDir.name}/${first.name}",
            outputSizeBytes = extractedFiles.sumOf { it.length() },
            mimeType = MimeTypeUtils.mimeTypeForExtension(firstExt),
            detailNote = "Extracted ${extractedFiles.size} file(s) into ${targetDir.name}/ (check My Files)"
        )
    }
}
