package com.ak.akonvert.data.repository

import com.ak.akonvert.data.local.SettingsDataStore
import com.ak.akonvert.domain.model.AppSettings
import com.ak.akonvert.domain.model.ThemeMode
import com.ak.akonvert.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

class SettingsRepositoryImpl(
    private val dataStore: SettingsDataStore
) : SettingsRepository {

    override fun observeSettings(): Flow<AppSettings> = dataStore.settingsFlow

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.setThemeMode(mode)
    }

    override suspend fun setPlaySplashAnimation(enabled: Boolean) {
        dataStore.setPlaySplashAnimation(enabled)
    }

    override suspend fun setAmoledPureBlack(enabled: Boolean) {
        dataStore.setAmoledPureBlack(enabled)
    }

    override suspend fun setKeepOriginalFiles(enabled: Boolean) {
        dataStore.setKeepOriginalFiles(enabled)
    }

    override suspend fun setShowEngineStatusBadges(enabled: Boolean) {
        dataStore.setShowEngineStatusBadges(enabled)
    }

    override suspend fun setLastUpdateCheckMillis(timestampMillis: Long) {
        dataStore.setLastUpdateCheckMillis(timestampMillis)
    }
}
