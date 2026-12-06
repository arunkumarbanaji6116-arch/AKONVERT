package com.ak.akonvert.domain.repository

import com.ak.akonvert.domain.model.AppSettings
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionTool
import com.ak.akonvert.domain.model.ThemeMode
import com.ak.akonvert.domain.model.ToolCategory
import kotlinx.coroutines.flow.Flow

interface ToolCatalogRepository {
    fun getCategories(): List<ToolCategory>
    fun getAllTools(): List<ConversionTool>
    fun getToolsByCategory(category: ToolCategory): List<ConversionTool>
    fun getToolById(toolId: String): ConversionTool?
}

interface ConversionHistoryRepository {
    fun observeHistory(): Flow<List<ConversionRecord>>
    fun observeRecent(limit: Int = 5): Flow<List<ConversionRecord>>
    suspend fun insertRecord(record: ConversionRecord): Long
    suspend fun deleteRecord(id: Long)
    suspend fun clearHistory()
}

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setPlaySplashAnimation(enabled: Boolean)
    suspend fun setAmoledPureBlack(enabled: Boolean)
    suspend fun setKeepOriginalFiles(enabled: Boolean)
    suspend fun setShowEngineStatusBadges(enabled: Boolean)
    suspend fun setLastUpdateCheckMillis(timestampMillis: Long)
}
