package com.ak.akonvert.domain.model

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM;

    companion object {
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: DARK
    }
}

/**
 * User preferences stored locally via DataStore.
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val playSplashAnimation: Boolean = true,
    val amoledPureBlack: Boolean = false,
    val keepOriginalFiles: Boolean = true,
    val showEngineStatusBadges: Boolean = true,
    val lastUpdateCheckMillis: Long? = null
)
