package com.ak.akonvert.filemanager

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.utils.MimeTypeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Manages real local files inside AKONVERT's sandboxed output workspace and inspects
 * user-selected URIs via Android's Storage Access Framework without overwriting existing files.
 */
class LocalFileManager(
    private val context: Context,
    val cacheOwnership: CacheOwnershipCoordinator = CacheOwnershipCoordinator(
        pendingUpdateMarkerFile = File(context.filesDir, PENDING_UPDATE_MARKER_FILE)
    )
) : WorkspaceFileGateway {

    val outputDirectory: File
        get() = File(context.filesDir, OUTPUT_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    private val _workspaceFiles = MutableStateFlow<List<LocalFileItem>>(emptyList())
    override val workspaceFiles: Flow<List<LocalFileItem>> = _workspaceFiles.asStateFlow()

    override suspend fun refreshWorkspaceFiles() = withContext(Dispatchers.IO) {
        val items = outputDirectory.walkTopDown()
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }
            .map { file -> file.toLocalFileItem() }
            .toList()
        _workspaceFiles.value = items
    }

    suspend fun inspectUri(uri: Uri): LocalFileItem? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "selected_file"
        var sizeBytes = 0L

        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.let { displayName = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

        val extension = MimeTypeUtils.extensionFromName(displayName)
        val mimeType = resolver.getType(uri) ?: MimeTypeUtils.mimeTypeForExtension(extension)

        LocalFileItem(
            id = uri.toString(),
            name = displayName,
            extension = extension,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            lastModifiedMillis = System.currentTimeMillis(),
            uriString = uri.toString(),
            isAppOutput = false
        )
    }

    /**
     * Queries a URI's byte size from ContentProvider metadata or ParcelFileDescriptor.statSize
     * without reading the stream contents into memory.
     */
    fun queryUriSizeBytes(uri: Uri): Long? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val file = uri.path?.let { File(it) }
            if (file != null && file.exists() && file.isFile) {
                return file.length()
            }
        }
        val resolver = context.contentResolver
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        val size = cursor.getLong(idx)
                        if (size >= 0L) return size
                    }
                }
            }
        }
        return runCatching {
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                val stat = pfd.statSize
                if (stat >= 0L) stat else null
            }
        }.getOrNull()
    }

    fun availableOutputSpaceBytes(): Long {
        return runCatching {
            StatFs(outputDirectory.absolutePath).availableBytes
        }.getOrDefault(-1L)
    }

    fun checkStorageForOperation(
        knownInputBytes: Long,
        operationLabel: String,
        multiplier: Double = 1.5,
        minimumBytes: Long = StoragePreflight.MIN_CONVERSION_ESTIMATE_BYTES
    ): StorageCheckResult {
        val required = StoragePreflight.estimateRequiredBytes(
            knownInputBytes = knownInputBytes,
            multiplier = multiplier,
            minimumBytes = minimumBytes
        )
        return StoragePreflight.checkAvailableSpace(
            availableBytes = availableOutputSpaceBytes(),
            requiredBytes = required,
            operationLabel = operationLabel
        )
    }

    fun createTempOutputFile(prefix: String = "akonvert_tmp_", suffix: String = ".tmp"): File {
        val tempDir = File(context.cacheDir, WORK_TMP_DIR)
        return cacheOwnership.createAndProtectWorkTemp(
            tempDir = tempDir,
            prefix = prefix,
            suffix = suffix
        )
    }

    fun finalizeTempOutput(tempFile: File, finalDestination: File): File {
        require(tempFile.exists()) { "Temporary output file missing before finalization." }
        finalDestination.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        val stagingPart = File(finalDestination.parentFile, ".${finalDestination.name}.part")
        try {
            if (tempFile.renameTo(finalDestination)) {
                return finalDestination
            }
            tempFile.inputStream().use { input ->
                FileOutputStream(stagingPart).use { output ->
                    input.copyTo(output)
                }
            }
            if (!stagingPart.renameTo(finalDestination)) {
                throw IllegalStateException("Failed to finalize output file ${finalDestination.name}.")
            }
            return finalDestination
        } catch (t: Throwable) {
            stagingPart.delete()
            throw t
        } finally {
            cacheOwnership.unregisterActiveWorkTemp(tempFile)
            if (tempFile.exists()) tempFile.delete()
        }
    }

    fun cleanupTempFile(tempFile: File?) {
        if (tempFile == null) return
        cacheOwnership.unregisterActiveWorkTemp(tempFile)
        runCatching {
            val tempRoot = File(context.cacheDir, WORK_TMP_DIR).canonicalFile
            val targetCanonical = tempFile.canonicalFile
            if (targetCanonical.path.startsWith(tempRoot.path + File.separator) && targetCanonical.exists()) {
                targetCanonical.delete()
            }
        }
    }

    /**
     * Copies a user-selected document into AKONVERT's local workspace using a collision-safe
     * filename via temporary staging so existing user files are never overwritten or left partial.
     */
    override suspend fun importIntoWorkspace(uri: Uri): LocalFileItem? = withContext(Dispatchers.IO) {
        val metadata = inspectUri(uri) ?: return@withContext null
        val knownSize = if (metadata.sizeBytes > 0L) metadata.sizeBytes else (queryUriSizeBytes(uri) ?: -1L)
        if (checkStorageForOperation(knownSize, "importing ${metadata.name}", multiplier = 1.1) is StorageCheckResult.Insufficient) {
            return@withContext null
        }

        val targetFile = resolveUniqueFile(metadata.name)
        val tempFile = createTempOutputFile("import_", ".tmp")
        try {
            val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false
            if (!copied) {
                cleanupTempFile(tempFile)
                return@withContext null
            }
            finalizeTempOutput(tempFile, targetFile)
            refreshWorkspaceFiles()
            targetFile.toLocalFileItem()
        } catch (_: Throwable) {
            cleanupTempFile(tempFile)
            if (targetFile.exists() && targetFile.length() == 0L) {
                targetFile.delete()
            }
            null
        }
    }

    fun resolveUniqueOutputFile(sourceFileName: String, targetExtension: String): File {
        val cleanExt = targetExtension.lowercase().trimStart('.')
        val dotIdx = sourceFileName.lastIndexOf('.')
        val baseName = if (dotIdx > 0) sourceFileName.substring(0, dotIdx) else sourceFileName
        val candidateName = if (cleanExt.isBlank()) baseName else "$baseName.$cleanExt"
        return resolveUniqueFile(candidateName)
    }

    fun resolveUniqueFile(requestedName: String, parentDir: File = outputDirectory): File {
        if (!parentDir.exists()) parentDir.mkdirs()
        val sanitized = requestedName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        var candidate = File(parentDir, sanitized)
        if (!candidate.exists()) return candidate

        val dotIndex = sanitized.lastIndexOf('.')
        val base = if (dotIndex > 0) sanitized.substring(0, dotIndex) else sanitized
        val ext = if (dotIndex > 0) sanitized.substring(dotIndex) else ""

        var counter = 1
        while (candidate.exists()) {
            candidate = File(parentDir, "${base}_($counter)$ext")
            counter++
        }
        return candidate
    }

    fun resolveUniqueSubdirectory(baseName: String): File {
        val sanitized = baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "extracted" }
        var candidate = File(outputDirectory, sanitized)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(outputDirectory, "${sanitized}_($counter)")
            counter++
        }
        candidate.mkdirs()
        return candidate
    }

    fun buildFileProviderUri(file: File): Uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )

    override suspend fun exportUriToDestination(sourceUri: Uri, destinationUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                        input.copyTo(output)
                    } ?: return@withContext false
                } ?: return@withContext false
                true
            }.getOrDefault(false)
        }

    suspend fun deleteWorkspaceFile(fileItem: LocalFileItem): Boolean =
        deleteFile(fileItem) is FileDeleteResult.Success

    override suspend fun deleteFile(fileItem: LocalFileItem): FileDeleteResult =
        withContext(Dispatchers.IO) {
            val parsedUri = runCatching { Uri.parse(fileItem.uriString) }.getOrNull()

            if (fileItem.isAppOutput ||
                fileItem.id.startsWith("/") ||
                fileItem.id.contains(File.separatorChar) ||
                parsedUri?.scheme == ContentResolver.SCHEME_FILE
            ) {
                val target = if (parsedUri?.scheme == ContentResolver.SCHEME_FILE && !parsedUri.path.isNullOrBlank()) {
                    File(parsedUri.path!!)
                } else {
                    File(fileItem.id)
                }
                return@withContext deleteInternalWorkspaceFile(target, fileItem.name)
            }

            if (parsedUri?.scheme == ContentResolver.SCHEME_CONTENT) {
                if (parsedUri.authority == "${context.packageName}.fileprovider") {
                    val segments = parsedUri.pathSegments
                    if (segments.size >= 2 && segments[0] == FILE_PROVIDER_OUTPUTS_ROOT) {
                        val relPath = segments.drop(1).joinToString(File.separator)
                        return@withContext deleteInternalWorkspaceFile(File(outputDirectory, relPath), fileItem.name)
                    }
                    return@withContext FileDeleteResult.Failure(
                        "Cannot delete unsupported internal URI for ${fileItem.name}."
                    )
                }
                return@withContext deleteSafContentFile(parsedUri, fileItem.name)
            }

            FileDeleteResult.Failure("Unsupported file location for ${fileItem.name}.")
        }

    private suspend fun deleteInternalWorkspaceFile(target: File, displayName: String): FileDeleteResult {
        val rootCanonical = outputDirectory.canonicalFile
        val targetCanonical = target.canonicalFile
        val inWorkspace = targetCanonical != rootCanonical &&
            targetCanonical.path.startsWith(rootCanonical.path + File.separator)
        if (!inWorkspace) {
            return FileDeleteResult.Failure("Refused to delete outside AKONVERT workspace: $displayName.")
        }
        if (!targetCanonical.exists()) {
            return FileDeleteResult.Failure("$displayName was not found.")
        }
        if (!targetCanonical.isFile) {
            return FileDeleteResult.Failure("Folders cannot be deleted with single-file delete.")
        }

        val deleted = runCatching { targetCanonical.delete() }.getOrDefault(false)
        if (!deleted || targetCanonical.exists()) {
            return FileDeleteResult.Failure("Could not delete $displayName.")
        }

        refreshWorkspaceFiles()
        return FileDeleteResult.Success(displayName)
    }

    private suspend fun deleteSafContentFile(uri: Uri, displayName: String): FileDeleteResult {
        val resolver = context.contentResolver
        if (DocumentsContract.isDocumentUri(context, uri)) {
            val checkError = inspectDocumentDeletionEligibility(resolver, uri, displayName)
            if (checkError != null) return FileDeleteResult.Failure(checkError)

            return try {
                val deleted = DocumentsContract.deleteDocument(resolver, uri)
                if (deleted) {
                    refreshWorkspaceFiles()
                    FileDeleteResult.Success(displayName)
                } else {
                    FileDeleteResult.Failure("Storage provider refused to delete $displayName.")
                }
            } catch (_: SecurityException) {
                FileDeleteResult.Failure("Permission denied to delete $displayName.")
            } catch (_: UnsupportedOperationException) {
                FileDeleteResult.Failure("Storage provider does not support deleting $displayName.")
            } catch (t: Throwable) {
                FileDeleteResult.Failure(t.message ?: "Failed to delete $displayName.")
            }
        }

        return try {
            val rows = resolver.delete(uri, null, null)
            if (rows > 0) {
                refreshWorkspaceFiles()
                FileDeleteResult.Success(displayName)
            } else {
                FileDeleteResult.Failure("Could not delete $displayName.")
            }
        } catch (_: SecurityException) {
            FileDeleteResult.Failure("Permission denied to delete $displayName.")
        } catch (_: UnsupportedOperationException) {
            FileDeleteResult.Failure("This file location does not support deletion.")
        } catch (t: Throwable) {
            FileDeleteResult.Failure(t.message ?: "Failed to delete $displayName.")
        }
    }

    private fun inspectDocumentDeletionEligibility(
        resolver: ContentResolver,
        uri: Uri,
        displayName: String
    ): String? {
        return runCatching {
            resolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS),
                null,
                null,
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                if (mimeIdx >= 0 && cursor.getString(mimeIdx) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return@use "Folders cannot be deleted with single-file delete."
                }
                val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) {
                    val flags = cursor.getInt(flagsIdx)
                    if ((flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE) == 0) {
                        return@use "Storage provider does not permit deleting $displayName."
                    }
                }
                null
            }
        }.getOrNull()
    }

    /**
     * Stages shared URIs from external apps into private cache storage immediately while transient
     * grant permissions are active, returning local FileProvider-backed items ready for conversion.
     */
    suspend fun stageSharedInputs(
        uris: List<Uri>,
        sharedTextFallback: String? = null
    ): List<LocalFileItem> = withContext(Dispatchers.IO) {
        val sharedDir = File(context.cacheDir, SHARED_IMPORTS_DIR)
        cacheOwnership.withSharedStagingLease(sharedDir) { registerStaged ->
            val staged = mutableListOf<LocalFileItem>()
            uris.forEachIndexed { idx, uri ->
                runCatching {
                    val meta = inspectUri(uri) ?: return@runCatching
                    val cleanName = if (meta.name.isBlank() || meta.name == "selected_file") {
                        val ext = MimeTypeUtils.extensionFromName(meta.name).takeIf { it != "FILE" }?.lowercase() ?: "bin"
                        "shared_file_${idx + 1}.$ext"
                    } else {
                        meta.name
                    }
                    val dest = resolveUniqueFile(cleanName, sharedDir)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@runCatching
                    val ext = MimeTypeUtils.extensionFromName(dest.name)
                    val mime = meta.mimeType.takeIf { it != "application/octet-stream" }
                        ?: MimeTypeUtils.mimeTypeForExtension(ext)
                    staged += LocalFileItem(
                        id = dest.absolutePath,
                        name = dest.name,
                        extension = ext,
                        mimeType = mime,
                        sizeBytes = dest.length(),
                        lastModifiedMillis = dest.lastModified(),
                        uriString = buildFileProviderUri(dest).toString(),
                        isAppOutput = false
                    )
                }
            }

            if (staged.isEmpty() && !sharedTextFallback.isNullOrBlank()) {
                val trimmed = sharedTextFallback.trim()
                val ext = if (trimmed.startsWith("<html", ignoreCase = true) || trimmed.startsWith("<!doctype", ignoreCase = true)) {
                    "html"
                } else {
                    "txt"
                }
                val dest = resolveUniqueFile("shared_text.$ext", sharedDir)
                dest.writeText(sharedTextFallback, Charsets.UTF_8)
                staged += LocalFileItem(
                    id = dest.absolutePath,
                    name = dest.name,
                    extension = ext.uppercase(),
                    mimeType = MimeTypeUtils.mimeTypeForExtension(ext),
                    sizeBytes = dest.length(),
                    lastModifiedMillis = dest.lastModified(),
                    uriString = buildFileProviderUri(dest).toString(),
                    isAppOutput = false
                )
            }

            registerStaged(staged.map { it.id })
            staged
        }
    }

    fun setActiveSharedImports(paths: Collection<String>) {
        cacheOwnership.setActiveSharedImports(paths)
    }

    fun clearActiveSharedImports() {
        cacheOwnership.clearActiveSharedImports()
    }

    suspend fun calculateCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        CacheCleaner.calculateManagedCacheBytes(context.cacheDir)
    }

    suspend fun calculateWorkspaceSizeBytes(): Long = withContext(Dispatchers.IO) {
        directorySize(outputDirectory)
    }

    suspend fun resolveOutputDirectoryPath(): String = withContext(Dispatchers.IO) {
        outputDirectory.absolutePath
    }

    suspend fun clearAppCacheSafe(): CacheClearResult = withContext(Dispatchers.IO) {
        CacheCleaner.clearManagedCaches(
            cacheRoot = context.cacheDir,
            ownership = cacheOwnership
        )
    }

    suspend fun clearAppCache(): Long = clearAppCacheSafe().remainingBytes

    suspend fun readTextPreview(uriString: String, maxChars: Int = 24_000): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(uriString))?.use { stream ->
                    val bytes = stream.readNBytes(64 * 1024)
                    val decoded = String(bytes, Charsets.UTF_8)
                    if (decoded.length > maxChars) {
                        decoded.take(maxChars) + "\n\n... (preview truncated)"
                    } else {
                        decoded
                    }
                }
            }.getOrNull()
        }

    fun createOpenViewIntentForUri(uriString: String, mimeType: String): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uriString), mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun getOutputDirectoryPath(): String = outputDirectory.absolutePath

    override fun createShareIntent(fileItem: LocalFileItem): Intent? {
        val uri = if (fileItem.isAppOutput) {
            val file = File(fileItem.id)
            if (!file.exists()) return null
            buildFileProviderUri(file)
        } else {
            Uri.parse(fileItem.uriString)
        }

        return Intent(Intent.ACTION_SEND).apply {
            type = fileItem.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun createShareIntentForUri(uriString: String, mimeType: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriString))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun File.toLocalFileItem(): LocalFileItem {
        val ext = MimeTypeUtils.extensionFromName(name)
        val uri = buildFileProviderUri(this)
        val relative = runCatching {
            relativeTo(outputDirectory).path.replace('\\', '/')
        }.getOrDefault(name)
        return LocalFileItem(
            id = absolutePath,
            name = relative,
            extension = ext,
            mimeType = MimeTypeUtils.mimeTypeForExtension(ext),
            sizeBytes = length(),
            lastModifiedMillis = lastModified(),
            uriString = uri.toString(),
            isAppOutput = true
        )
    }

    private fun directorySize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    companion object {
        private const val OUTPUT_DIR_NAME = "akonvert_outputs"
        private const val SHARED_IMPORTS_DIR = "shared_imports"
        private const val WORK_TMP_DIR = "work_tmp"
        private const val FILE_PROVIDER_OUTPUTS_ROOT = "akonvert_outputs"
        const val PENDING_UPDATE_MARKER_FILE = "pending_update_apk.marker"
    }
}
