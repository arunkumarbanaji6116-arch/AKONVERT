package com.ak.akonvert.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ak.akonvert.BuildConfig
import com.ak.akonvert.domain.model.ThemeMode
import com.ak.akonvert.ui.components.AkLogoMark
import com.ak.akonvert.ui.components.LiquidGlassBanner
import com.ak.akonvert.ui.components.LiquidGlassCard
import com.ak.akonvert.ui.components.LiquidGlassPill
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.update.UpdateViewModel
import com.ak.akonvert.update.model.UpdateUiState
import com.ak.akonvert.utils.FormatUtils

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    updateViewModel: UpdateViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by updateViewModel.uiState.collectAsStateWithLifecycle()
    val latestKnownInfo by updateViewModel.latestKnownInfo.collectAsStateWithLifecycle()
    val installedVersion = updateViewModel.installedVersion
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    LaunchedEffect(Unit) {
        viewModel.refreshStorageMetrics()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = spacing.screenHorizontal,
            end = spacing.screenHorizontal,
            top = spacing.lg,
            bottom = spacing.floatingBottomClearance
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        item(key = "settings_title") {
            Column {
                Text(
                    text = "Settings",
                    style = typography.screenTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = "Appearance, local storage, GitHub updates, and app info.",
                    style = typography.body,
                    color = appColors.textSecondary
                )
            }
        }

        item(key = "appearance_card") {
            SettingsCard(title = "Appearance") {
                Text(
                    text = "App theme",
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(spacing.sm)
                ) {
                    listOf(
                        ThemeMode.DARK to "Dark",
                        ThemeMode.LIGHT to "Light",
                        ThemeMode.SYSTEM to "System"
                    ).forEach { (mode, label) ->
                        val selected = state.settings.themeMode == mode
                        LiquidGlassPill(
                            accent = colorScheme.primary,
                            selected = selected,
                            onClick = { viewModel.setThemeMode(mode) }
                        ) {
                            Text(
                                text = label,
                                style = typography.fileMetadata,
                                color = if (selected) appColors.textPrimary else appColors.textSecondary
                            )
                        }
                    }
                }

                SettingToggleRow(
                    title = "Play intro animation",
                    subtitle = "Show the animated AKONVERT intro at startup",
                    checked = state.settings.playSplashAnimation,
                    onCheckedChange = viewModel::setPlaySplashAnimation
                )

                if (appColors.isDark) {
                    SettingToggleRow(
                        title = "Pure black (AMOLED) surface",
                        subtitle = "Use pure black background surface in dark mode",
                        checked = state.settings.amoledPureBlack,
                        onCheckedChange = viewModel::setAmoledPureBlack
                    )
                }
            }
        }

        item(key = "files_and_storage") {
            SettingsCard(title = "Files & Storage") {
                SettingToggleRow(
                    title = "Preserve original files",
                    subtitle = "Never overwrite source user files during conversions",
                    checked = state.settings.keepOriginalFiles,
                    onCheckedChange = viewModel::setKeepOriginalFiles
                )
                LiquidGlassBanner(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Workspace outputs: ${FormatUtils.formatBytes(state.workspaceSizeBytes)}",
                            style = typography.fileMetadata,
                            color = appColors.textPrimary
                        )
                        Text(
                            text = "App cache: ${FormatUtils.formatBytes(state.cacheSizeBytes)}",
                            style = typography.fileMetadata,
                            color = appColors.cyanAccent
                        )
                        Text(
                            text = state.outputDirectoryPath,
                            style = typography.secondary,
                            color = appColors.textMuted
                        )
                    }
                }
                OutlinedButton(
                    onClick = viewModel::clearAppCache,
                    shape = shapes.button,
                    border = BorderStroke(1.dp, appColors.glassBorderTop.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = spacing.buttonHeight)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(spacing.iconSmall)
                    )
                    Spacer(modifier = Modifier.size(spacing.sm))
                    Text(
                        text = "Clear app cache (${FormatUtils.formatBytes(state.cacheSizeBytes)})",
                        style = typography.button
                    )
                }
                state.cacheClearMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = typography.secondary,
                        color = if (msg.contains("failed", ignoreCase = true)) {
                            appColors.error
                        } else {
                            appColors.textSecondary
                        }
                    )
                }
            }
        }

        item(key = "app_updates_card") {
            SettingsCard(title = "App Updates") {
                val lastCheckedText = state.settings.lastUpdateCheckMillis?.let {
                    FormatUtils.formatTimestamp(it)
                } ?: "Not checked yet"

                val statusText = when (val u = updateState) {
                    is UpdateUiState.Idle -> {
                        val known = latestKnownInfo
                        if (known != null && known.latestVersionCode > installedVersion.versionCode) {
                            "Update available: v${known.latestVersion} (Build ${known.latestVersionCode})"
                        } else if (known != null) {
                            "Up to date (v${installedVersion.versionName})"
                        } else {
                            "GitHub Releases ready (arunkumarbanaji6116-arch/AKONVERT)"
                        }
                    }
                    is UpdateUiState.Checking -> "Checking GitHub Releases..."
                    is UpdateUiState.Available ->
                        "Update available: v${u.updateInfo.latestVersion} (Build ${u.updateInfo.latestVersionCode})"
                    is UpdateUiState.Downloading -> "Downloading update..."
                    is UpdateUiState.Verifying -> "Verifying update package..."
                    is UpdateUiState.AwaitingInstallPermission -> "Waiting for Android install permission"
                    is UpdateUiState.ReadyToInstall -> "Ready to install v${u.updateInfo.latestVersion}"
                    is UpdateUiState.UpToDate ->
                        "Up to date (v${u.installedVersionName})"
                    is UpdateUiState.Error -> u.message
                }

                val statusColor = when (updateState) {
                    is UpdateUiState.UpToDate -> appColors.success
                    is UpdateUiState.Error -> appColors.error
                    is UpdateUiState.Available,
                    is UpdateUiState.Downloading,
                    is UpdateUiState.Verifying,
                    is UpdateUiState.ReadyToInstall -> appColors.cyanAccent
                    else -> appColors.textSecondary
                }

                LiquidGlassBanner(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                        Text(
                            text = "Installed version: v${installedVersion.versionName} (Build ${installedVersion.versionCode})",
                            style = typography.fileMetadata,
                            color = appColors.textPrimary
                        )
                        Text(
                            text = "Last checked: $lastCheckedText",
                            style = typography.secondary,
                            color = appColors.textSecondary
                        )
                        Text(
                            text = "Status: $statusText",
                            style = typography.fileMetadata,
                            color = statusColor
                        )
                    }
                }

                val isBusy = updateState is UpdateUiState.Checking ||
                    updateState is UpdateUiState.Downloading ||
                    updateState is UpdateUiState.Verifying

                OutlinedButton(
                    onClick = {
                        if (updateState is UpdateUiState.Available) {
                            updateViewModel.openAvailableUpdateDialog()
                        } else {
                            updateViewModel.checkManually()
                        }
                    },
                    enabled = !isBusy,
                    shape = shapes.button,
                    border = BorderStroke(1.dp, appColors.glassBorderTop.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = spacing.buttonHeight)
                ) {
                    if (updateState is UpdateUiState.Checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(spacing.iconSmall),
                            strokeWidth = 2.dp,
                            color = colorScheme.primary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            modifier = Modifier.size(spacing.iconSmall)
                        )
                    }
                    Spacer(modifier = Modifier.size(spacing.sm))
                    Text(
                        text = when (updateState) {
                            is UpdateUiState.Checking -> "Checking for updates..."
                            is UpdateUiState.Available -> "View update (v${(updateState as UpdateUiState.Available).updateInfo.latestVersion})"
                            is UpdateUiState.Error -> "Retry update check"
                            else -> "Check for updates"
                        },
                        style = typography.button
                    )
                }
            }
        }

        item(key = "about_card") {
            SettingsCard(title = "About AKONVERT") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.md)
                ) {
                    AkLogoMark(size = 46.dp)
                    Column {
                        Text(
                            text = "AKONVERT v${installedVersion.versionName}",
                            style = typography.cardTitle,
                            color = appColors.textPrimary
                        )
                        Text(
                            text = "Convert. Transform. Simplify.",
                            style = typography.secondary,
                            color = appColors.cyanAccent
                        )
                    }
                }
                Text(
                    text = "Package: ${BuildConfig.APPLICATION_ID} • Build ${installedVersion.versionCode}",
                    style = typography.fileMetadata,
                    color = appColors.textSecondary
                )
                Text(
                    text = "100% local conversion architecture • Zero ads • Zero cloud trackers.",
                    style = typography.secondary,
                    color = appColors.textSecondary
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = AkonvertTheme.typography.sectionHeading,
            color = colorScheme.primary
        )
        content()
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val typography = AkonvertTheme.typography

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = typography.cardTitle,
                color = appColors.textPrimary
            )
            Text(
                text = subtitle,
                style = typography.secondary,
                color = appColors.textSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colorScheme.onPrimary,
                checkedTrackColor = colorScheme.primary,
                uncheckedThumbColor = appColors.textSecondary,
                uncheckedTrackColor = appColors.surfaceElevated,
                uncheckedBorderColor = appColors.border
            )
        )
    }
}
