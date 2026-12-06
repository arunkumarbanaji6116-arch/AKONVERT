package com.ak.akonvert.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ak.akonvert.domain.model.AppSettings
import com.ak.akonvert.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "akonvert_settings"
)

class SettingsDataStore(private val context: Context) {

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        AppSettings(
            themeMode = ThemeMode.fromName(prefs[KEY_THEME_MODE]),
            playSplashAnimation = prefs[KEY_PLAY_SPLASH] ?: true,
            amoledPureBlack = prefs[KEY_AMOLED_BLACK] ?: false,
            keepOriginalFiles = prefs[KEY_KEEP_ORIGINALS] ?: true,
            showEngineStatusBadges = prefs[KEY_SHOW_BADGES] ?: true,
            lastUpdateCheckMillis = prefs[KEY_LAST_UPDATE_CHECK]
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setPlaySplashAnimation(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_PLAY_SPLASH] = enabled }
    }

    suspend fun setAmoledPureBlack(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_AMOLED_BLACK] = enabled }
    }

    suspend fun setKeepOriginalFiles(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_KEEP_ORIGINALS] = enabled }
    }

    suspend fun setShowEngineStatusBadges(enabled: Boolean) {
        context.settingsDataStore.edit { it[KEY_SHOW_BADGES] = enabled }
    }

    suspend fun setLastUpdateCheckMillis(timestampMillis: Long) {
        context.settingsDataStore.edit { it[KEY_LAST_UPDATE_CHECK] = timestampMillis }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_PLAY_SPLASH = booleanPreferencesKey("play_splash_animation")
        private val KEY_AMOLED_BLACK = booleanPreferencesKey("amoled_pure_black")
        private val KEY_KEEP_ORIGINALS = booleanPreferencesKey("keep_original_files")
        private val KEY_SHOW_BADGES = booleanPreferencesKey("show_engine_badges")
        private val KEY_LAST_UPDATE_CHECK = longPreferencesKey("last_update_check_millis")
    }
}
