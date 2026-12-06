package com.ak.akonvert.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.ak.akonvert.domain.model.HomeDashboardState
import com.ak.akonvert.domain.usecase.GetHomeDashboardUseCase
import com.ak.akonvert.filemanager.LocalFileManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(
    getHomeDashboardUseCase: GetHomeDashboardUseCase,
    private val localFileManager: LocalFileManager
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")

    val uiState: StateFlow<HomeDashboardState> = getHomeDashboardUseCase(
        queryFlow = searchQuery,
        localFilesFlow = localFileManager.workspaceFiles
    ).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeDashboardState(isLoading = true)
    )

    init {
        refreshWorkspace()
    }

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun refreshWorkspace() {
        viewModelScope.launch {
            localFileManager.refreshWorkspaceFiles()
        }
    }

    class Factory(
        private val getHomeDashboardUseCase: GetHomeDashboardUseCase,
        private val localFileManager: LocalFileManager
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return HomeViewModel(getHomeDashboardUseCase, localFileManager) as T
        }
    }
}
