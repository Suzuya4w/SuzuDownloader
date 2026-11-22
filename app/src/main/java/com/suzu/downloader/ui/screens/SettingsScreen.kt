package com.suzu.downloader.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.suzu.downloader.BuildConfig
import com.suzu.downloader.R
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.network.UpdateInfo
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme

@Composable
fun AppThemeMode.getLabel(): String = when (this) {
    AppThemeMode.SYSTEM -> stringResource(R.string.theme_system)
    AppThemeMode.LIGHT -> stringResource(R.string.theme_light)
    AppThemeMode.DARK -> stringResource(R.string.theme_dark)
}

@Composable
fun AppLanguage.getLabel(): String = when (this) {
    AppLanguage.SYSTEM -> stringResource(R.string.language_system)
    AppLanguage.ENGLISH -> stringResource(R.string.language_en)
    AppLanguage.INDONESIAN -> stringResource(R.string.language_id)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    standbyNotificationEnabled: Boolean = true,
    downloadOnlyWifi: Boolean = false,
    currentTheme: AppThemeMode = AppThemeMode.SYSTEM,
    currentLanguage: AppLanguage = AppLanguage.SYSTEM,
    customDownloadFolderUri: String? = null,
    customDownloadFolderLabel: String? = null,
    isCheckingUpdate: Boolean = false,
    updateInfo: UpdateInfo? = null,
    onNavigateBack: () -> Unit = {},
    onStandbyNotificationToggle: (Boolean) -> Unit = {},
    onDownloadOnlyWifiToggle: (Boolean) -> Unit = {},
    onRequestSelectFolder: () -> Unit = {},
    onResetCustomFolder: () -> Unit = {},
    onThemeSelected: (AppThemeMode) -> Unit = {},
    onLanguageSelected: (AppLanguage) -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    onDismissUpdateDialog: () -> Unit = {},
    onOpenUpdateUrl: (String) -> Unit = {},
    stagingCacheBytes: Long = 0L,
    onClearStagingCache: () -> Unit = {},
    onScanAndRestoreDownloads: () -> Unit = {},
    onClearAllHistory: () -> Unit = {},
    isInstagramLoggedIn: Boolean = false,
    onInstagramLoginClick: () -> Unit = {},
    onImportCookiesClick: () -> Unit = {},
    onInstagramLogoutClick: () -> Unit = {},
) {
    var showThemeDialog by remember { mutableStateOf(value = false) }
    var showLanguageDialog by remember { mutableStateOf(value = false) }
    var showClearHistoryDialog by remember { mutableStateOf(value = false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cancel),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Section 1: Background Service (Section 7.2)
            item {
                SectionHeader(title = stringResource(R.string.section_background_service))
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.standby_notification))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.standby_notification_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = standbyNotificationEnabled,
                            onCheckedChange = onStandbyNotificationToggle,
                        )
                    },
                    modifier = Modifier.clickable {
                        onStandbyNotificationToggle(!standbyNotificationEnabled)
                    },
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }

            // Section: Network & Data
            item {
                SectionHeader(title = stringResource(R.string.section_network))
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.download_wifi_only))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.download_wifi_only_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Wifi,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = downloadOnlyWifi,
                            onCheckedChange = onDownloadOnlyWifiToggle,
                        )
                    },
                    modifier = Modifier.clickable {
                        onDownloadOnlyWifiToggle(!downloadOnlyWifi)
                    },
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }

            // Section 2: Storage Preferences (Section 7.2)
            item {
                SectionHeader(title = stringResource(R.string.section_storage))
            }
            item {
                val hasCustomFolder = !customDownloadFolderLabel.isNullOrBlank()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.custom_storage_title))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                text = if (hasCustomFolder) {
                                    stringResource(R.string.custom_storage_custom_prefix) + " " + customDownloadFolderLabel
                                } else {
                                    stringResource(R.string.custom_storage_default)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (hasCustomFolder) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (hasCustomFolder) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.scoped_storage_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (hasCustomFolder) {
                                IconButton(onClick = onResetCustomFolder) {
                                    Icon(
                                        imageVector = Icons.Outlined.RestartAlt,
                                        contentDescription = stringResource(R.string.action_reset_folder),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                            IconButton(onClick = onRequestSelectFolder) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = stringResource(R.string.action_select_folder),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    },
                    modifier = Modifier.clickable {
                        onRequestSelectFolder()
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.storage_location))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                text = stringResource(R.string.storage_location_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_video),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_image),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_audio),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "• " + stringResource(R.string.storage_location_other),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }

            // Section 3: Theme (Section 7.2)
            item {
                SectionHeader(title = stringResource(R.string.section_appearance))
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.theme_title))
                    },
                    supportingContent = {
                        Text(currentTheme.getLabel())
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.DarkMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showThemeDialog = true
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.language_title))
                    },
                    supportingContent = {
                        Text(currentLanguage.getLabel())
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showLanguageDialog = true
                    },
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }

            // Section: Akun & Sesi Privat (Cookies)
            item {
                SectionHeader(title = stringResource(R.string.section_accounts))
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.account_instagram))
                    },
                    supportingContent = {
                        val status = if (isInstagramLoggedIn) {
                            stringResource(R.string.account_instagram_connected)
                        } else {
                            stringResource(R.string.account_instagram_not_connected)
                        }
                        Text(status)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = if (isInstagramLoggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        if (isInstagramLoggedIn) {
                            TextButton(
                                onClick = onInstagramLogoutClick,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Text(stringResource(R.string.action_logout))
                            }
                        } else {
                            Row {
                                FilledTonalButton(
                                    onClick = onInstagramLoginClick,
                                    modifier = Modifier.padding(end = 4.dp),
                                ) {
                                    Text(stringResource(R.string.action_login_web))
                                }
                                TextButton(
                                    onClick = onImportCookiesClick,
                                ) {
                                    Text(stringResource(R.string.action_import_cookies))
                                }
                            }
                        }
                    },
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }

            // Section 4: Data Management (Cache & History)
            item {
                SectionHeader(title = stringResource(R.string.section_data))
            }
            item {
                val formattedCache = DownloadFormatUtils.formatBytes(stagingCacheBytes)
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.clear_cache))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.clear_cache_desc, formattedCache))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(
                            onClick = onClearStagingCache,
                            enabled = stagingCacheBytes > 0L,
                        ) {
                            Text(stringResource(R.string.clear))
                        }
                    },
                    modifier = Modifier.clickable(enabled = stagingCacheBytes > 0L) {
                        onClearStagingCache()
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.restore_downloads))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.restore_downloads_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(
                            onClick = onScanAndRestoreDownloads,
                        ) {
                            Text(stringResource(R.string.scan))
                        }
                    },
                    modifier = Modifier.clickable {
                        onScanAndRestoreDownloads()
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(
                            text = stringResource(R.string.clear_history),
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    supportingContent = {
                        Text(stringResource(R.string.clear_history_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.DeleteForever,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    modifier = Modifier.clickable {
                        showClearHistoryDialog = true
                    },
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }

            // Section 5: About & In-App Updates (Roadmap Fitur C)
            item {
                SectionHeader(title = stringResource(R.string.section_about))
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.app_version))
                    },
                    supportingContent = {
                        Text("v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(
                            onClick = onCheckForUpdates,
                            enabled = !isCheckingUpdate,
                        ) {
                            if (isCheckingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(stringResource(R.string.check_updates))
                            }
                        }
                    },
                )
            }

            item { HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }
    }

    // Dialog Pembaruan Tersedia (Update Dialog)
    if (updateInfo != null) {
        AlertDialog(
            onDismissRequest = onDismissUpdateDialog,
            title = {
                Text("${stringResource(R.string.update_available_title)} (${updateInfo.latestVersion})")
            },
            text = {
                Text(updateInfo.releaseNotes)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onOpenUpdateUrl(updateInfo.downloadUrl)
                        onDismissUpdateDialog()
                    },
                ) {
                    Text(stringResource(R.string.download_apk))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissUpdateDialog) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }

    // Dialog Pemilihan Tema
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text(stringResource(R.string.theme_title)) },
            text = {
                Column {
                    AppThemeMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onThemeSelected(mode)
                                    showThemeDialog = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = (currentTheme == mode),
                                onClick = {
                                    onThemeSelected(mode)
                                    showThemeDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = mode.getLabel(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Dialog Pemilihan Bahasa (Language Dialog)
    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.language_title)) },
            text = {
                Column {
                    AppLanguage.entries.forEach { lang ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onLanguageSelected(lang)
                                    showLanguageDialog = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = (currentLanguage == lang),
                                onClick = {
                                    onLanguageSelected(lang)
                                    showLanguageDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = lang.getLabel(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    // Dialog Konfirmasi Hapus Semua Riwayat
    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text(stringResource(R.string.clear_history_dialog_title)) },
            text = { Text(stringResource(R.string.clear_history_dialog_msg)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearAllHistory()
                        showClearHistoryDialog = false
                    },
                ) {
                    Text(
                        text = stringResource(R.string.clear_history),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Preview(showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    SuzuDownloaderTheme {
        SettingsScreen()
    }
}
