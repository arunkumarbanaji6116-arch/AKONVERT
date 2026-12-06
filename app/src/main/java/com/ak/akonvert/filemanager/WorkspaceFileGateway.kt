package com.ak.akonvert.filemanager

import android.content.Intent
import android.net.Uri
import com.ak.akonvert.domain.model.LocalFileItem
import kotlinx.coroutines.flow.Flow

/**
 * Explicit outcome for single-file deletion attempts across workspace and SAF-backed files.
 */
sealed interface FileDeleteResult {
    data class Success(val fileName: String) : FileDeleteResult
    data class Failure(val reason: String) : FileDeleteResult
}

/**
 * Abstraction over local workspace and SAF file operations for MyFilesViewModel and tests.
 */
interface WorkspaceFileGateway {
    val workspaceFiles: Flow<List<LocalFileItem>>
    suspend fun refreshWorkspaceFiles()
    suspend fun importIntoWorkspace(uri: Uri): LocalFileItem?
    suspend fun exportUriToDestination(sourceUri: Uri, destinationUri: Uri): Boolean
    suspend fun deleteFile(fileItem: LocalFileItem): FileDeleteResult
    fun createShareIntent(fileItem: LocalFileItem): Intent?
}
