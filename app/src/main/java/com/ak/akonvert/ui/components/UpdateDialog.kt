package com.ak.akonvert.ui.components

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.ak.akonvert.ui.theme.AkonvertTheme
import com.ak.akonvert.update.model.UpdateUiState
import com.ak.akonvert.utils.FormatUtils

@Composable
fun UpdateDialog(
    uiState: UpdateUiState,
    installedVersionName: String,
    installedVersionCode: Long,
    onUpdateNow: () -> Unit,
    onRetryInstall: () -> Unit,
    onCancelOrLater: () -> Unit,
    buildUnknownSourcesIntent: () -> Intent,
    onPermissionReturned: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    val appColors = AkonvertTheme.colors
    val spacing = AkonvertTheme.spacing
    val shapes = AkonvertTheme.shapes
    val typography = AkonvertTheme.typography

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onPermissionReturned()
    }

    val isRequired = when (uiState) {
        is UpdateUiState.Available -> uiState.isRequired
        is UpdateUiState.Downloading -> uiState.isRequired
        is UpdateUiState.Verifying -> uiState.isRequired
        is UpdateUiState.AwaitingInstallPermission -> uiState.isRequired
        is UpdateUiState.ReadyToInstall -> uiState.isRequired
        is UpdateUiState.Error -> uiState.isRequired
        else -> false
    }

    val updateInfo = when (uiState) {
        is UpdateUiState.Available -> uiState.updateInfo
        is UpdateUiState.Downloading -> uiState.updateInfo
        is UpdateUiState.Verifying -> uiState.updateInfo
        is UpdateUiState.AwaitingInstallPermission -> uiState.updateInfo
        is UpdateUiState.ReadyToInstall -> uiState.updateInfo
        is UpdateUiState.Error -> uiState.updateInfo
        else -> null
    } ?: return

    AlertDialog(
        onDismissRequest = {
            if (!isRequired && uiState !is UpdateUiState.Downloading && uiState !is UpdateUiState.Verifying) {
                onCancelOrLater()
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = !isRequired,
            dismissOnClickOutside = !isRequired
        ),
        containerColor = appColors.glassSurfaceElevated,
        shape = shapes.card,
        icon = {
            AkLogoMark(size = 52.dp)
        },
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.xs)
            ) {
                Text(
                    text = "AKONVERT update available",
                    style = typography.sectionHeading,
                    color = appColors.textPrimary
                )
                if (isRequired) {
                    Text(
                        text = "Required security or compatibility update",
                        style = typography.fileMetadata,
                        color = appColors.error
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.md)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.banner)
                        .background(appColors.surfaceElevated)
                        .border(1.dp, appColors.border, shapes.banner)
                        .padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs)
                ) {
                    Text(
                        text = "New version: v${updateInfo.latestVersion} (${updateInfo.latestVersionCode})",
                        style = typography.cardTitle,
                        color = colorScheme.primary
                    )
                    Text(
                        text = "Current version: v$installedVersionName ($installedVersionCode)",
                        style = typography.fileMetadata,
                        color = appColors.textSecondary
                    )
                    if (updateInfo.assetSizeBytes > 0L) {
                        Text(
                            text = "Package size: ${FormatUtils.formatBytes(updateInfo.assetSizeBytes)}",
                            style = typography.secondary,
                            color = appColors.textMuted
                        )
                    }
                }

                Text(
                    text = "Release notes",
                    style = typography.cardTitle,
                    color = appColors.textPrimary
                )
                Text(
                    text = updateInfo.releaseNotes,
                    style = typography.body,
                    color = appColors.textSecondary,
                    modifier = Modifier.heightIn(max = 160.dp)
                )

                when (uiState) {
                    is UpdateUiState.Downloading -> {
                        val progress = uiState.progressFraction
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth(),
                                color = colorScheme.primary,
                                trackColor = appColors.border
                            )
                            Text(
                                text = "Downloading ${(progress * 100).toInt()}% • ${FormatUtils.formatBytes(uiState.downloadedBytes)} / ${FormatUtils.formatBytes(uiState.totalBytes)}",
                                style = typography.fileMetadata,
                                color = colorScheme.primary
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = colorScheme.primary,
                                trackColor = appColors.border
                            )
                            Text(
                                text = "Downloading ${FormatUtils.formatBytes(uiState.downloadedBytes)}...",
                                style = typography.fileMetadata,
                                color = colorScheme.primary
                            )
                        }
                    }

                    is UpdateUiState.Verifying -> {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colorScheme.primary,
                            trackColor = appColors.border
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = colorScheme.primary,
                                modifier = Modifier.size(spacing.iconSmall)
                            )
                            Text(
                                text = "Verifying package ID, version, and release certificate...",
                                style = typography.secondary,
                                color = appColors.textSecondary
                            )
                        }
                    }

                    is UpdateUiState.AwaitingInstallPermission -> {
                        Text(
                            text = "Allow AKONVERT to install app updates in Android Settings to continue.",
                            style = typography.body,
                            color = appColors.textSecondary
                        )
                    }

                    is UpdateUiState.Error -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.banner)
                                .background(appColors.errorContainer)
                                .padding(spacing.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = appColors.error,
                                modifier = Modifier.size(spacing.iconSmall)
                            )
                            Text(
                                text = uiState.message,
                                style = typography.secondary,
                                color = appColors.error
                            )
                        }
                    }

                    else -> Unit
                }
            }
        },
        confirmButton = {
            when (uiState) {
                is UpdateUiState.Available, is UpdateUiState.Error -> {
                    Button(
                        onClick = onUpdateNow,
                        shape = shapes.button,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = colorScheme.onPrimary
                        ),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Text(
                            text = if (uiState is UpdateUiState.Error) "Retry update" else "Update Now",
                            style = typography.button
                        )
                    }
                }

                is UpdateUiState.AwaitingInstallPermission -> {
                    Button(
                        onClick = { permissionLauncher.launch(buildUnknownSourcesIntent()) },
                        shape = shapes.button,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = colorScheme.onPrimary
                        ),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Text("Allow installs", style = typography.button)
                    }
                }

                is UpdateUiState.ReadyToInstall -> {
                    Button(
                        onClick = onRetryInstall,
                        shape = shapes.button,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colorScheme.primary,
                            contentColor = colorScheme.onPrimary
                        ),
                        modifier = Modifier.heightIn(min = 44.dp)
                    ) {
                        Text("Install now", style = typography.button)
                    }
                }

                else -> Unit
            }
        },
        dismissButton = {
            when (uiState) {
                is UpdateUiState.Downloading -> {
                    OutlinedButton(
                        onClick = onCancelOrLater,
                        shape = shapes.button,
                        border = BorderStroke(1.dp, appColors.border)
                    ) {
                        Text("Cancel", style = typography.button, color = appColors.textPrimary)
                    }
                }
                else -> {
                    if (!isRequired) {
                        TextButton(onClick = onCancelOrLater) {
                            Text("Later", style = typography.button, color = appColors.textSecondary)
                        }
                    }
                }
            }
        }
    )
}
