package com.ak.akonvert

import android.content.Intent
import android.net.Uri
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.filemanager.FileDeleteResult
import com.ak.akonvert.filemanager.WorkspaceFileGateway
import com.ak.akonvert.ui.screens.files.FileSnackbarKind
import com.ak.akonvert.ui.screens.files.FileSnackbarMessage
import com.ak.akonvert.ui.screens.files.MyFilesViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyFilesViewModelTest {

    private fun sampleItem(
        name: String,
        ext: String = "PDF",
        sizeBytes: Long = 2048L,
        isAppOutput: Boolean = true,
        id: String = "/workspace/$name",
        uri: String = "content://com.ak.akonvert.fileprovider/akonvert_outputs/$name"
    ) = LocalFileItem(
        id = id,
        name = name,
        extension = ext,
        mimeType = "application/octet-stream",
        sizeBytes = sizeBytes,
        lastModifiedMillis = 1_000L,
        uriString = uri,
        isAppOutput = isAppOutput
    )

    @Test
    fun requestDeleteOpensConfirmationWithoutDeletingFile() {
        val fileA = sampleItem("report.pdf")
        val fileB = sampleItem("keep.png", ext = "PNG")
        val gateway = FakeWorkspaceFileGateway(listOf(fileA, fileB))
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val vm = MyFilesViewModel(gateway, scope)

            vm.requestDelete(fileA)

            assertEquals(fileA, vm.uiState.value.pendingDeleteFile)
            assertEquals(0, gateway.deleteCallCount)
            assertEquals(2, vm.uiState.value.files.size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancelDeleteClosesDialogWithoutDeletingOrModifyingFiles() {
        val fileA = sampleItem("report.pdf")
        val fileB = sampleItem("keep.png", ext = "PNG")
        val gateway = FakeWorkspaceFileGateway(listOf(fileA, fileB))
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val snackbars = mutableListOf<FileSnackbarMessage>()
        val collectJob = scope.launch { vmCollect(null) }
        collectJob.cancel()

        try {
            val vm = MyFilesViewModel(gateway, scope)
            scope.launch { vm.snackbarEvents.collect { snackbars += it } }

            vm.requestDelete(fileA)
            assertEquals(fileA, vm.uiState.value.pendingDeleteFile)

            vm.cancelDelete()

            assertNull(vm.uiState.value.pendingDeleteFile)
            assertEquals(0, gateway.deleteCallCount)
            assertEquals(listOf(fileA, fileB), vm.uiState.value.files)
            assertTrue(snackbars.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun confirmDeleteRemovesOnlySelectedFileAndRefreshesListWithSuccessSnackbar() {
        val fileA = sampleItem("report.pdf", sizeBytes = 4096L)
        val fileB = sampleItem("keep.png", ext = "PNG", sizeBytes = 8192L)
        val gateway = FakeWorkspaceFileGateway(listOf(fileA, fileB))
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val snackbars = mutableListOf<FileSnackbarMessage>()

        try {
            val vm = MyFilesViewModel(gateway, scope)
            scope.launch { vm.snackbarEvents.collect { snackbars += it } }

            vm.requestDelete(fileA)
            vm.confirmDelete()

            assertNull(vm.uiState.value.pendingDeleteFile)
            assertFalse(vm.uiState.value.isDeleting)
            assertEquals(1, gateway.deleteCallCount)
            assertEquals(listOf(fileA.id), gateway.deletedIds)
            assertEquals(listOf(fileB), vm.uiState.value.files)
            assertEquals(1, vm.uiState.value.totalFileCount)
            assertEquals(8192L, vm.uiState.value.totalWorkspaceBytes)
            assertEquals(1, snackbars.size)
            assertEquals(FileSnackbarKind.SUCCESS, snackbars.first().kind)
            assertTrue(snackbars.first().text.contains("report.pdf"))
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun failedDeletionEmitsErrorSnackbarAndDoesNotRemoveFileFromList() {
        val fileA = sampleItem("locked.pdf")
        val fileB = sampleItem("other.pdf")
        val gateway = FakeWorkspaceFileGateway(
            initialFiles = listOf(fileA, fileB),
            forcedFailureReason = "Permission denied to delete locked.pdf."
        )
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val snackbars = mutableListOf<FileSnackbarMessage>()

        try {
            val vm = MyFilesViewModel(gateway, scope)
            scope.launch { vm.snackbarEvents.collect { snackbars += it } }

            vm.requestDelete(fileA)
            vm.confirmDelete()

            assertNull(vm.uiState.value.pendingDeleteFile)
            assertFalse(vm.uiState.value.isDeleting)
            assertEquals(1, gateway.deleteCallCount)
            assertEquals(listOf(fileA, fileB), vm.uiState.value.files)
            assertEquals(1, snackbars.size)
            assertEquals(FileSnackbarKind.ERROR, snackbars.first().kind)
            assertEquals("Permission denied to delete locked.pdf.", snackbars.first().text)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun repeatedConfirmDeleteIsBlockedWhileDeletionIsInFlight() = runBlocking {
        val fileA = sampleItem("video.mp4", ext = "MP4")
        val gate = CompletableDeferred<Unit>()
        val gateway = FakeWorkspaceFileGateway(listOf(fileA), deleteGate = gate)
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

        try {
            val vm = MyFilesViewModel(gateway, scope)
            vm.requestDelete(fileA)

            vm.confirmDelete()
            assertTrue(vm.uiState.value.isDeleting)

            // Rapid repeated taps / requests while in progress must be ignored
            vm.confirmDelete()
            vm.requestDelete(fileA)
            assertEquals(1, gateway.deleteCallCount)

            gate.complete(Unit)
            assertFalse(vm.uiState.value.isDeleting)
            assertTrue(vm.uiState.value.files.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun safBackedFileDeletionReportsSuccessThroughSameFlow() {
        val safFile = sampleItem(
            name = "external.docx",
            ext = "DOCX",
            isAppOutput = false,
            id = "content://com.android.externalstorage.documents/document/primary%3Adocs%2Fexternal.docx",
            uri = "content://com.android.externalstorage.documents/document/primary%3Adocs%2Fexternal.docx"
        )
        val gateway = FakeWorkspaceFileGateway(listOf(safFile))
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        val snackbars = mutableListOf<FileSnackbarMessage>()

        try {
            val vm = MyFilesViewModel(gateway, scope)
            scope.launch { vm.snackbarEvents.collect { snackbars += it } }

            vm.requestDelete(safFile)
            vm.confirmDelete()

            assertEquals(listOf(safFile.id), gateway.deletedIds)
            assertEquals(FileSnackbarKind.SUCCESS, snackbars.single().kind)
        } finally {
            scope.cancel()
        }
    }

    private suspend fun vmCollect(unit: Unit?) {
        if (unit != null) return
    }

    private class FakeWorkspaceFileGateway(
        initialFiles: List<LocalFileItem>,
        private val forcedFailureReason: String? = null,
        private val deleteGate: CompletableDeferred<Unit>? = null
    ) : WorkspaceFileGateway {
        private val backing = MutableStateFlow(initialFiles)
        override val workspaceFiles: Flow<List<LocalFileItem>> = backing.asStateFlow()

        var deleteCallCount = 0
        val deletedIds = mutableListOf<String>()

        override suspend fun refreshWorkspaceFiles() = Unit

        override suspend fun importIntoWorkspace(uri: Uri): LocalFileItem? = null

        override suspend fun exportUriToDestination(sourceUri: Uri, destinationUri: Uri): Boolean = false

        override suspend fun deleteFile(fileItem: LocalFileItem): FileDeleteResult {
            deleteCallCount++
            deleteGate?.await()
            if (forcedFailureReason != null) {
                return FileDeleteResult.Failure(forcedFailureReason)
            }
            deletedIds += fileItem.id
            backing.value = backing.value.filterNot { it.id == fileItem.id }
            return FileDeleteResult.Success(fileItem.name)
        }

        override fun createShareIntent(fileItem: LocalFileItem): Intent? = null
    }
}
