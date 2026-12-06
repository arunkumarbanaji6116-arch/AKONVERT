package com.ak.akonvert.ui.screens.files

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.filemanager.FileDeleteResult
import com.ak.akonvert.filemanager.WorkspaceFileGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class FileFilterCategory(val label: String) {
    ALL("All"),
    PDF("PDF"),
    IMAGES("Images"),
    DOCS("Docs"),
    MEDIA("Media"),
    ARCHIVES("Archives")
}

enum class FileSnackbarKind {
    SUCCESS,
    ERROR
}

data class FileSnackbarMessage(
    val id: Long = System.nanoTime(),
    val text: String,
    val kind: FileSnackbarKind
)

data class MyFilesUiState(
    val files: List<LocalFileItem> = emptyList(),
    val selectedFilter: FileFilterCategory = FileFilterCategory.ALL,
    val totalWorkspaceBytes: Long = 0L,
    val totalFileCount: Int = 0,
    val pendingDeleteFile: LocalFileItem? = null,
    val deletingFileId: String? = null,
    val statusMessage: String? = null
) {
    val isDeleting: Boolean get() = deletingFileId != null
}

class MyFilesViewModel(
    private val fileGateway: WorkspaceFileGateway,
    coroutineScope: CoroutineScope? = null
) : ViewModel() {

    private val scope: CoroutineScope = coroutineScope ?: viewModelScope
    private val messageFlow = MutableStateFlow<String?>(null)
    private val filterFlow = MutableStateFlow(FileFilterCategory.ALL)
    private val pendingDeleteFileFlow = MutableStateFlow<LocalFileItem?>(null)
    private val deletingFileIdFlow = MutableStateFlow<String?>(null)
    private val deleteInProgress = AtomicBoolean(false)

    private val _snackbarEvents = MutableSharedFlow<FileSnackbarMessage>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<FileSnackbarMessage> = _snackbarEvents.asSharedFlow()

    val uiState: StateFlow<MyFilesUiState> = combine(
        fileGateway.workspaceFiles,
        filterFlow,
        pendingDeleteFileFlow,
        deletingFileIdFlow,
        messageFlow
    ) { files, filter, pendingDelete, deletingId, message ->
        val filtered = when (filter) {
            FileFilterCategory.ALL -> files
            FileFilterCategory.PDF -> files.filter { it.extension.equals("PDF", ignoreCase = true) }
            FileFilterCategory.IMAGES -> files.filter {
                it.extension.uppercase() in setOf("PNG", "JPG", "JPEG", "WEBP", "HEIC", "BMP")
            }
            FileFilterCategory.DOCS -> files.filter {
                it.extension.uppercase() in setOf("DOCX", "DOC", "TXT", "MD", "HTML", "CSV")
            }
            FileFilterCategory.MEDIA -> files.filter {
                it.extension.uppercase() in setOf(
                    "MP4", "WEBM", "MOV", "MKV", "3GP",
                    "MP3", "M4A", "WAV", "AAC", "OGG", "FLAC"
                )
            }
            FileFilterCategory.ARCHIVES -> files.filter {
                it.extension.uppercase() in setOf("ZIP", "TAR", "GZ")
            }
        }
        MyFilesUiState(
            files = filtered,
            selectedFilter = filter,
            totalWorkspaceBytes = files.sumOf { it.sizeBytes },
            totalFileCount = files.size,
            pendingDeleteFile = pendingDelete,
            deletingFileId = deletingId,
            statusMessage = message
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = MyFilesUiState()
    )

    init {
        refresh()
    }

    fun setFilter(filter: FileFilterCategory) {
        filterFlow.value = filter
    }

    fun refresh() {
        scope.launch {
            fileGateway.refreshWorkspaceFiles()
        }
    }

    fun importFile(uri: Uri) {
        scope.launch {
            val imported = fileGateway.importIntoWorkspace(uri)
            val msg = if (imported != null) {
                "Imported ${imported.name} safely into local workspace."
            } else {
                "Unable to read the selected file."
            }
            messageFlow.value = msg
            _snackbarEvents.tryEmit(
                FileSnackbarMessage(
                    text = msg,
                    kind = if (imported != null) FileSnackbarKind.SUCCESS else FileSnackbarKind.ERROR
                )
            )
        }
    }

    fun exportFile(item: LocalFileItem, destinationUri: Uri) {
        scope.launch {
            val ok = fileGateway.exportUriToDestination(
                sourceUri = Uri.parse(item.uriString),
                destinationUri = destinationUri
            )
            val msg = if (ok) {
                "Saved ${item.name} to chosen device folder."
            } else {
                "Failed to save ${item.name}."
            }
            messageFlow.value = msg
            _snackbarEvents.tryEmit(
                FileSnackbarMessage(
                    text = msg,
                    kind = if (ok) FileSnackbarKind.SUCCESS else FileSnackbarKind.ERROR
                )
            )
        }
    }

    /**
     * Opens the delete confirmation prompt without deleting the file immediately.
     */
    fun requestDelete(fileItem: LocalFileItem) {
        if (deleteInProgress.get()) return
        pendingDeleteFileFlow.value = fileItem
    }

    /**
     * Dismisses the confirmation dialog without modifying files or history.
     */
    fun cancelDelete() {
        if (deleteInProgress.get()) return
        pendingDeleteFileFlow.value = null
    }

    /**
     * Executes single-file deletion after explicit user confirmation while blocking duplicate triggers.
     */
    fun confirmDelete() {
        val target = pendingDeleteFileFlow.value ?: return
        if (!deleteInProgress.compareAndSet(false, true)) return

        deletingFileIdFlow.value = target.id
        scope.launch {
            try {
                when (val result = fileGateway.deleteFile(target)) {
                    is FileDeleteResult.Success -> {
                        pendingDeleteFileFlow.value = null
                        val msg = "Deleted ${target.name}."
                        messageFlow.value = msg
                        _snackbarEvents.tryEmit(
                            FileSnackbarMessage(
                                text = msg,
                                kind = FileSnackbarKind.SUCCESS
                            )
                        )
                    }
                    is FileDeleteResult.Failure -> {
                        pendingDeleteFileFlow.value = null
                        messageFlow.value = result.reason
                        _snackbarEvents.tryEmit(
                            FileSnackbarMessage(
                                text = result.reason,
                                kind = FileSnackbarKind.ERROR
                            )
                        )
                    }
                }
            } catch (t: Throwable) {
                pendingDeleteFileFlow.value = null
                val errorText = t.message ?: "Failed to delete ${target.name}."
                messageFlow.value = errorText
                _snackbarEvents.tryEmit(
                    FileSnackbarMessage(
                        text = errorText,
                        kind = FileSnackbarKind.ERROR
                    )
                )
            } finally {
                deletingFileIdFlow.value = null
                deleteInProgress.set(false)
            }
        }
    }

    fun buildShareIntent(item: LocalFileItem): Intent? =
        fileGateway.createShareIntent(item)

    fun dismissMessage() {
        messageFlow.value = null
    }

    class Factory(
        private val localFileManager: WorkspaceFileGateway
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MyFilesViewModel(localFileManager) as T
        }
    }
}
