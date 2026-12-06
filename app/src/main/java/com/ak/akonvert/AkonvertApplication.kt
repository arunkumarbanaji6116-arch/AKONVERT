package com.ak.akonvert

import android.app.Application
import android.content.Context
import com.ak.akonvert.data.local.HistoryDatabaseHelper
import com.ak.akonvert.data.local.SettingsDataStore
import com.ak.akonvert.data.repository.ConversionHistoryRepositoryImpl
import com.ak.akonvert.data.repository.SettingsRepositoryImpl
import com.ak.akonvert.data.repository.ToolCatalogRepositoryImpl
import com.ak.akonvert.domain.repository.ConversionHistoryRepository
import com.ak.akonvert.domain.repository.SettingsRepository
import com.ak.akonvert.domain.repository.ToolCatalogRepository
import com.ak.akonvert.domain.usecase.GetHomeDashboardUseCase
import com.ak.akonvert.domain.usecase.MatchToolsForSharedFilesUseCase
import com.ak.akonvert.domain.usecase.SearchToolsAndFilesUseCase
import com.ak.akonvert.engine.ArchiveConversionEngine
import com.ak.akonvert.engine.AudioConversionEngine
import com.ak.akonvert.engine.ConversionQueueManager
import com.ak.akonvert.engine.DocumentConversionEngine
import com.ak.akonvert.engine.EngineRegistry
import com.ak.akonvert.engine.ImageConversionEngine
import com.ak.akonvert.engine.PdfConversionEngine
import com.ak.akonvert.engine.VideoConversionEngine
import com.ak.akonvert.filemanager.CacheOwnershipCoordinator
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.update.ApkDownloadManager
import com.ak.akonvert.update.ApkInstaller
import com.ak.akonvert.update.ApkSecurityVerifier
import com.ak.akonvert.update.GitHubReleaseService
import com.ak.akonvert.update.GitHubReleaseServiceImpl
import com.ak.akonvert.update.UpdateChecker
import com.ak.akonvert.update.UpdateConfig
import com.ak.akonvert.update.UpdateRepository
import com.ak.akonvert.update.UpdateRepositoryImpl

/**
 * Lightweight application-scoped dependency container for MVVM ViewModels, repositories,
 * local conversion engines, job queue, and GitHub Releases update components.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val historyDatabaseHelper by lazy { HistoryDatabaseHelper(appContext) }
    private val settingsDataStore by lazy { SettingsDataStore(appContext) }

    val toolCatalogRepository: ToolCatalogRepository by lazy {
        ToolCatalogRepositoryImpl()
    }

    val historyRepository: ConversionHistoryRepository by lazy {
        ConversionHistoryRepositoryImpl(historyDatabaseHelper)
    }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepositoryImpl(settingsDataStore)
    }

    val cacheOwnershipCoordinator: CacheOwnershipCoordinator by lazy {
        CacheOwnershipCoordinator(
            pendingUpdateMarkerFile = java.io.File(
                appContext.filesDir,
                LocalFileManager.PENDING_UPDATE_MARKER_FILE
            )
        )
    }

    val localFileManager: LocalFileManager by lazy {
        LocalFileManager(appContext, cacheOwnershipCoordinator)
    }

    val pdfConversionEngine: PdfConversionEngine by lazy {
        PdfConversionEngine(appContext, localFileManager)
    }

    val engineRegistry: EngineRegistry by lazy {
        val audioEngine = AudioConversionEngine(appContext, localFileManager)
        EngineRegistry(
            engines = listOf(
                ImageConversionEngine(appContext, localFileManager),
                pdfConversionEngine,
                VideoConversionEngine(appContext, localFileManager, audioEngine),
                audioEngine,
                DocumentConversionEngine(appContext, localFileManager),
                ArchiveConversionEngine(appContext, localFileManager)
            )
        )
    }

    val conversionQueueManager: ConversionQueueManager by lazy {
        ConversionQueueManager(
            engineRegistry = engineRegistry,
            historyRepository = historyRepository
        )
    }

    val searchToolsAndFilesUseCase: SearchToolsAndFilesUseCase by lazy {
        SearchToolsAndFilesUseCase(toolCatalogRepository)
    }

    val matchToolsForSharedFilesUseCase: MatchToolsForSharedFilesUseCase by lazy {
        MatchToolsForSharedFilesUseCase(toolCatalogRepository)
    }

    val getHomeDashboardUseCase: GetHomeDashboardUseCase by lazy {
        GetHomeDashboardUseCase(
            historyRepository = historyRepository,
            searchUseCase = searchToolsAndFilesUseCase
        )
    }

    val gitHubReleaseService: GitHubReleaseService by lazy {
        GitHubReleaseServiceImpl()
    }

    val updateRepository: UpdateRepository by lazy {
        UpdateRepositoryImpl(gitHubReleaseService)
    }

    val updateChecker: UpdateChecker by lazy {
        UpdateChecker(
            updateRepository = updateRepository,
            installedVersionProvider = { UpdateConfig.getInstalledVersion(appContext) }
        )
    }

    val apkDownloadManager: ApkDownloadManager by lazy {
        ApkDownloadManager(appContext, cacheOwnership = cacheOwnershipCoordinator)
    }

    val apkSecurityVerifier: ApkSecurityVerifier by lazy {
        ApkSecurityVerifier(appContext)
    }

    val apkInstaller: ApkInstaller by lazy {
        ApkInstaller(appContext)
    }

    fun installedVersion() = UpdateConfig.getInstalledVersion(appContext)
}

class AkonvertApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
