package com.suzu.downloader.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.ElectricBolt
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.BuildConfig
import com.suzu.downloader.R
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppProxyType
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import com.suzu.downloader.data.network.UpdateInfo
import com.suzu.downloader.downloader.BandwidthLimiter
import com.suzu.downloader.downloader.DownloadFormatUtils
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import java.util.Locale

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
    autoDetectClipboardEnabled: Boolean = true,
    downloadOnlyWifi: Boolean = false,
    maxConcurrentDownloads: Int = 2,
    downloadThreads: Int = 4,
    currentTheme: AppThemeMode = AppThemeMode.SYSTEM,
    currentLanguage: AppLanguage = AppLanguage.SYSTEM,
    customDownloadFolderUri: String? = null,
    customDownloadFolderLabel: String? = null,
    isCheckingUpdate: Boolean = false,
    updateInfo: UpdateInfo? = null,
    onNavigateBack: () -> Unit = {},
    onStandbyNotificationToggle: (Boolean) -> Unit = {},
    onAutoDetectClipboardToggle: (Boolean) -> Unit = {},
    onDownloadOnlyWifiToggle: (Boolean) -> Unit = {},
    onMaxConcurrentSelected: (Int) -> Unit = {},
    onDownloadThreadsSelected: (Int) -> Unit = {},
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
    networkConfig: NetworkConfig = NetworkConfig(),
    onUpdateNetworkConfig: (NetworkConfig) -> Unit = {},
    onSpeedLimitSelected: (Long) -> Unit = {},
    groupByPlatform: Boolean = false,
    onGroupByPlatformToggle: (Boolean) -> Unit = {},
    fileNameTemplate: String = com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE,
    onFileNameTemplateSelected: (String) -> Unit = {},
    experimentalDualNetwork: Boolean = false,
    onExperimentalDualNetworkToggle: (Boolean) -> Unit = {},
    isUpdatingAdblock: Boolean = false,
    lastAdblockUpdateTimestamp: Long = 0L,
    onUpdateAdblockFilters: () -> Unit = {},
    playerSkipDurationMs: Long = 10000L,
    onPlayerSkipDurationChange: (Long) -> Unit = {},
    onBackupHistory: () -> Unit = {},
    onRestoreHistory: () -> Unit = {},
) {
    var showThemeDialog by remember { mutableStateOf(value = false) }
    var showLanguageDialog by remember { mutableStateOf(value = false) }
    var showClearHistoryDialog by remember { mutableStateOf(value = false) }
    var showDohDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var showSpeedLimitDialog by remember { mutableStateOf(false) }
    var showMaxConcurrentDialog by remember { mutableStateOf(false) }
    var showDownloadThreadsDialog by remember { mutableStateOf(false) }
    var showFileNamingDialog by remember { mutableStateOf(false) }
    var showSkipDurationDialog by remember { mutableStateOf(false) }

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
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.setting_auto_detect_clipboard))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.setting_auto_detect_clipboard_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = autoDetectClipboardEnabled,
                            onCheckedChange = onAutoDetectClipboardToggle,
                        )
                    },
                    modifier = Modifier.clickable {
                        onAutoDetectClipboardToggle(!autoDetectClipboardEnabled)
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
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.max_concurrent_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.max_concurrent_desc, maxConcurrentDownloads))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Layers,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showMaxConcurrentDialog = true
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.download_threads_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.download_threads_desc, downloadThreads))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showDownloadThreadsDialog = true
                    },
                )
            }
            item {
                val dohCustomLabel = stringResource(R.string.doh_custom_label)
                val dohLabel = when (networkConfig.dohMode) {
                    DohMode.CUSTOM -> networkConfig.customDohUrl.ifBlank { dohCustomLabel }
                    else -> networkConfig.dohMode.displayName
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.doh_title))
                    },
                    supportingContent = {
                        Text(dohLabel)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Dns,
                            contentDescription = null,
                            tint = if (networkConfig.dohMode != DohMode.SYSTEM) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.clickable {
                        showDohDialog = true
                    },
                )
            }
            item {
                val proxyLabel = when (networkConfig.proxyType) {
                    AppProxyType.NONE -> networkConfig.proxyType.displayName
                    else -> "${networkConfig.proxyType.displayName} (${networkConfig.proxyHost}:${networkConfig.proxyPort})"
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.proxy_title))
                    },
                    supportingContent = {
                        Text(proxyLabel)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.VpnLock,
                            contentDescription = null,
                            tint = if (networkConfig.proxyType != AppProxyType.NONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.clickable {
                        showProxyDialog = true
                    },
                )
            }
            item {
                val speedLabel = if (networkConfig.speedLimitBytesPerSec <= 0L) {
                    stringResource(R.string.speed_unlimited)
                } else {
                    "${DownloadFormatUtils.formatBytes(networkConfig.speedLimitBytesPerSec)}/s"
                }
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.speed_limiter_title))
                    },
                    supportingContent = {
                        Text(speedLabel)
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Speed,
                            contentDescription = null,
                            tint = if (networkConfig.speedLimitBytesPerSec > 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    modifier = Modifier.clickable {
                        showSpeedLimitDialog = true
                    },
                )
            }
            item {
                val dualNetworkDisabled = downloadOnlyWifi
                ListItem(
                    headlineContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Akselerasi Dual Jaringan")
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = MaterialTheme.shapes.extraSmall,
                            ) {
                                Text(
                                    text = "Eksperimental",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    },
                    supportingContent = {
                        Text(
                            text = if (dualNetworkDisabled) {
                                "Dinonaktifkan karena opsi 'Hanya Unduh via Wi-Fi' sedang aktif."
                            } else {
                                "Mengunduh segmen file direct secara paralel via Wi-Fi & Seluler 4G/5G. Menggunakan kuota data dan baterai lebih intensif."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.ElectricBolt,
                            contentDescription = null,
                            tint = if (experimentalDualNetwork && !dualNetworkDisabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = experimentalDualNetwork && !dualNetworkDisabled,
                            onCheckedChange = onExperimentalDualNetworkToggle,
                            enabled = !dualNetworkDisabled,
                        )
                    },
                    modifier = Modifier.clickable(enabled = !dualNetworkDisabled) {
                        onExperimentalDualNetworkToggle(!experimentalDualNetwork)
                    },
                )
            }

            item {
                val lastUpdatedText = if (lastAdblockUpdateTimestamp > 0L) {
                    val formattedDate = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(lastAdblockUpdateTimestamp))
                    stringResource(R.string.adblock_filter_last_updated, formattedDate)
                } else {
                    stringResource(R.string.adblock_filter_never_updated)
                }

                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.adblock_filter_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.adblock_filter_desc, lastUpdatedText))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        if (isUpdatingAdblock) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            FilledTonalButton(
                                onClick = onUpdateAdblockFilters,
                            ) {
                                Text(stringResource(R.string.adblock_filter_update_btn))
                            }
                        }
                    },
                    modifier = Modifier.clickable(enabled = !isUpdatingAdblock) {
                        onUpdateAdblockFilters()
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
                        Text(stringResource(R.string.group_by_platform_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.group_by_platform_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.CreateNewFolder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        Switch(
                            checked = groupByPlatform,
                            onCheckedChange = onGroupByPlatformToggle,
                        )
                    },
                    modifier = Modifier.clickable {
                        onGroupByPlatformToggle(!groupByPlatform)
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.file_naming_title))
                    },
                    supportingContent = {
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            Text(
                                text = fileNameTemplate,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = stringResource(R.string.file_naming_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            )
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.DriveFileRenameOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showFileNamingDialog = true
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

            // Section: Pemutar Media
            item {
                SectionHeader(title = stringResource(R.string.section_media_player))
            }
            item {
                val skipSec = (playerSkipDurationMs / 1000).toInt()
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.player_skip_duration_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.player_skip_seconds_format, skipSec))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Default.FastForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.clickable {
                        showSkipDurationDialog = true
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
                        Column(modifier = Modifier.padding(top = 4.dp)) {
                            val status = if (isInstagramLoggedIn) {
                                stringResource(R.string.account_instagram_connected)
                            } else {
                                stringResource(R.string.account_instagram_not_connected)
                            }
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            if (isInstagramLoggedIn) {
                                TextButton(
                                    onClick = onInstagramLogoutClick,
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                ) {
                                    Text(stringResource(R.string.action_logout))
                                }
                            } else {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FilledTonalButton(
                                        onClick = onInstagramLoginClick,
                                    ) {
                                        Text(stringResource(R.string.action_login_web))
                                    }
                                    OutlinedButton(
                                        onClick = onImportCookiesClick,
                                    ) {
                                        Text(stringResource(R.string.action_import_cookies))
                                    }
                                }
                            }
                        }
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = if (isInstagramLoggedIn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                        Text(stringResource(R.string.backup_history_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.backup_history_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Backup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(onClick = onBackupHistory) {
                            Text(stringResource(R.string.action_save))
                        }
                    },
                    modifier = Modifier.clickable { onBackupHistory() },
                )
            }
            item {
                ListItem(
                    headlineContent = {
                        Text(stringResource(R.string.restore_history_title))
                    },
                    supportingContent = {
                        Text(stringResource(R.string.restore_history_desc))
                    },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Outlined.Restore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    trailingContent = {
                        FilledTonalButton(onClick = onRestoreHistory) {
                            Text(stringResource(R.string.scan))
                        }
                    },
                    modifier = Modifier.clickable { onRestoreHistory() },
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

    if (showSkipDurationDialog) {
        val standardOptions = listOf(5000L, 10000L, 15000L, 30000L)
        val isCustomSelected = playerSkipDurationMs !in standardOptions
        var showCustomInput by remember { mutableStateOf(isCustomSelected) }
        var customInputText by remember {
            mutableStateOf(if (isCustomSelected) (playerSkipDurationMs / 1000).toString() else "")
        }

        AlertDialog(
            onDismissRequest = { showSkipDurationDialog = false },
            title = { Text(stringResource(R.string.player_skip_duration_dialog_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    standardOptions.forEach { durationMs ->
                        val sec = (durationMs / 1000).toInt()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPlayerSkipDurationChange(durationMs)
                                    showSkipDurationDialog = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = (playerSkipDurationMs == durationMs && !showCustomInput),
                                onClick = {
                                    onPlayerSkipDurationChange(durationMs)
                                    showSkipDurationDialog = false
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.player_skip_seconds_format, sec),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }

                    // Opsi Kustom
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showCustomInput = true
                                if (customInputText.isEmpty()) {
                                    customInputText = (playerSkipDurationMs / 1000).toString()
                                }
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(
                            selected = isCustomSelected || showCustomInput,
                            onClick = {
                                showCustomInput = true
                                if (customInputText.isEmpty()) {
                                    customInputText = (playerSkipDurationMs / 1000).toString()
                                }
                            },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isCustomSelected && !showCustomInput) {
                                "${stringResource(R.string.player_skip_custom)} (${playerSkipDurationMs / 1000}s)"
                            } else {
                                stringResource(R.string.player_skip_custom)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }

                    if (showCustomInput) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = customInputText,
                                onValueChange = { newText ->
                                    if (newText.all { it.isDigit() } && newText.length <= 4) {
                                        customInputText = newText
                                    }
                                },
                                label = { Text(stringResource(R.string.player_skip_custom_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val sec = customInputText.toLongOrNull() ?: 10L
                                    val validSec = sec.coerceIn(1L, 300L)
                                    onPlayerSkipDurationChange(validSec * 1000L)
                                    showSkipDurationDialog = false
                                },
                                enabled = customInputText.isNotBlank() && (customInputText.toLongOrNull() ?: 0L) > 0,
                            ) {
                                Text(stringResource(R.string.apply))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSkipDurationDialog = false }) {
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

    // Dialog DNS-over-HTTPS (DoH)
    if (showDohDialog) {
        var selectedMode by remember { mutableStateOf(networkConfig.dohMode) }
        var customUrlInput by remember { mutableStateOf(networkConfig.customDohUrl) }

        AlertDialog(
            onDismissRequest = { showDohDialog = false },
            title = { Text(stringResource(R.string.doh_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.doh_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    DohMode.entries.forEach { mode ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedMode = mode }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = selectedMode == mode,
                                onClick = { selectedMode = mode },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val modeLabel = if (mode == DohMode.CUSTOM) stringResource(R.string.doh_custom_label) else mode.displayName
                            Text(text = modeLabel, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (selectedMode == DohMode.CUSTOM) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = customUrlInput,
                            onValueChange = { customUrlInput = it },
                            label = { Text(stringResource(R.string.doh_custom_label)) },
                            placeholder = { Text(stringResource(R.string.custom_doh_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateNetworkConfig(
                            networkConfig.copy(
                                dohMode = selectedMode,
                                customDohUrl = customUrlInput.trim(),
                            )
                        )
                        showDohDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDohDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Dialog Konfigurasi Proxy (HTTP / SOCKS5 / Tor / Orbot)
    if (showProxyDialog) {
        var selectedType by remember { mutableStateOf(networkConfig.proxyType) }
        var hostInput by remember { mutableStateOf(networkConfig.proxyHost) }
        var portInput by remember { mutableStateOf(networkConfig.proxyPort.toString()) }
        var authEnabled by remember { mutableStateOf(networkConfig.proxyAuthEnabled) }
        var usernameInput by remember { mutableStateOf(networkConfig.proxyUsername) }
        var passwordInput by remember { mutableStateOf(networkConfig.proxyPassword) }

        AlertDialog(
            onDismissRequest = { showProxyDialog = false },
            title = { Text(stringResource(R.string.proxy_title)) },
            text = {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    item {
                        Text(
                            text = stringResource(R.string.proxy_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    item {
                        AppProxyType.entries.forEach { type ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedType = type }
                                    .padding(vertical = 4.dp),
                            ) {
                                RadioButton(
                                    selected = selectedType == type,
                                    onClick = { selectedType = type },
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = type.displayName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        FilledTonalButton(
                            onClick = {
                                selectedType = AppProxyType.SOCKS5
                                hostInput = "127.0.0.1"
                                portInput = "9050"
                                authEnabled = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.proxy_preset_orbot), style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    if (selectedType != AppProxyType.NONE) {
                        item {
                            OutlinedTextField(
                                value = hostInput,
                                onValueChange = { hostInput = it },
                                label = { Text(stringResource(R.string.proxy_host_label)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text(stringResource(R.string.proxy_port_label)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { authEnabled = !authEnabled },
                            ) {
                                Checkbox(checked = authEnabled, onCheckedChange = { authEnabled = it })
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(text = stringResource(R.string.proxy_auth_label), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (authEnabled) {
                            item {
                                Spacer(modifier = Modifier.height(4.dp))
                                OutlinedTextField(
                                    value = usernameInput,
                                    onValueChange = { usernameInput = it },
                                    label = { Text(stringResource(R.string.proxy_username_label)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = passwordInput,
                                    onValueChange = { passwordInput = it },
                                    label = { Text(stringResource(R.string.proxy_password_label)) },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val portNum = portInput.toIntOrNull() ?: 9050
                        onUpdateNetworkConfig(
                            networkConfig.copy(
                                proxyType = selectedType,
                                proxyHost = hostInput.trim().ifBlank { "127.0.0.1" },
                                proxyPort = portNum,
                                proxyAuthEnabled = authEnabled,
                                proxyUsername = usernameInput.trim(),
                                proxyPassword = passwordInput,
                            )
                        )
                        showProxyDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showProxyDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Dialog Speed Limiter
    if (showSpeedLimitDialog) {
        val speedPresets = listOf(
            0L to stringResource(R.string.speed_unlimited),
            BandwidthLimiter.LIMIT_512_KB to "512 KB/s",
            BandwidthLimiter.LIMIT_1_MB to "1 MB/s",
            BandwidthLimiter.LIMIT_2_MB to "2 MB/s",
            BandwidthLimiter.LIMIT_5_MB to "5 MB/s",
            BandwidthLimiter.LIMIT_10_MB to "10 MB/s",
        )
        val initialIsPreset = speedPresets.any { it.first == networkConfig.speedLimitBytesPerSec }
        var isCustomMode by remember { mutableStateOf(!initialIsPreset && networkConfig.speedLimitBytesPerSec > 0L) }
        var selectedSpeed by remember { mutableStateOf(networkConfig.speedLimitBytesPerSec) }

        var customInputValue by remember {
            mutableStateOf(
                if (!initialIsPreset && networkConfig.speedLimitBytesPerSec > 0L) {
                    val bytes = networkConfig.speedLimitBytesPerSec
                    if (bytes % (1024L * 1024L) == 0L) {
                        (bytes / (1024L * 1024L)).toString()
                    } else if (bytes >= 1024L * 1024L) {
                        String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))
                    } else {
                        (bytes / 1024L).toString()
                    }
                } else ""
            )
        }
        var customUnitMb by remember {
            mutableStateOf(
                if (!initialIsPreset && networkConfig.speedLimitBytesPerSec > 0L) {
                    networkConfig.speedLimitBytesPerSec >= 1024L * 1024L
                } else true
            )
        }

        AlertDialog(
            onDismissRequest = { showSpeedLimitDialog = false },
            title = { Text(stringResource(R.string.speed_limiter_title)) },
            text = {
                Column {
                    Text(
                        text = stringResource(R.string.speed_limiter_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    speedPresets.forEach { (bytes, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    isCustomMode = false
                                    selectedSpeed = bytes
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = !isCustomMode && selectedSpeed == bytes,
                                onClick = {
                                    isCustomMode = false
                                    selectedSpeed = bytes
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    // Opsi Kustom
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isCustomMode = true }
                            .padding(vertical = 4.dp),
                    ) {
                        RadioButton(
                            selected = isCustomMode,
                            onClick = { isCustomMode = true },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.speed_custom), style = MaterialTheme.typography.bodyMedium)
                    }

                    if (isCustomMode) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 32.dp),
                        ) {
                            OutlinedTextField(
                                value = customInputValue,
                                onValueChange = { input ->
                                    customInputValue = input.filter { it.isDigit() || it == '.' }
                                },
                                label = { Text(stringResource(R.string.speed_custom_label)) },
                                placeholder = { Text(stringResource(R.string.speed_custom_hint)) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                trailingIcon = {
                                    Text(
                                        text = if (customUnitMb) "MB/s" else "KB/s",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(end = 12.dp),
                                    )
                                },
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.speed_unit_label),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                FilterChip(
                                    selected = !customUnitMb,
                                    onClick = { customUnitMb = false },
                                    label = { Text(stringResource(R.string.speed_unit_kb)) },
                                )
                                FilterChip(
                                    selected = customUnitMb,
                                    onClick = { customUnitMb = true },
                                    label = { Text(stringResource(R.string.speed_unit_mb)) },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                val isCustomValid = if (isCustomMode) {
                    val num = customInputValue.toDoubleOrNull()
                    num != null && num > 0.0
                } else true

                TextButton(
                    enabled = isCustomValid,
                    onClick = {
                        val finalSpeedBytes = if (isCustomMode) {
                            val num = customInputValue.toDoubleOrNull() ?: 0.0
                            val multiplier = if (customUnitMb) 1024L * 1024L else 1024L
                            (num * multiplier).toLong().coerceAtLeast(1024L)
                        } else {
                            selectedSpeed
                        }
                        onSpeedLimitSelected(finalSpeedBytes)
                        showSpeedLimitDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSpeedLimitDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Dialog Batas Unduhan Simultan (Max Concurrent Downloads)
    if (showMaxConcurrentDialog) {
        val options = listOf(
            1 to R.string.max_concurrent_option_1,
            2 to R.string.max_concurrent_option_2,
            3 to R.string.max_concurrent_option_3,
            4 to R.string.max_concurrent_option_4,
            5 to R.string.max_concurrent_option_5,
        )
        var selectedConcurrent by remember { mutableStateOf(maxConcurrentDownloads) }

        AlertDialog(
            onDismissRequest = { showMaxConcurrentDialog = false },
            title = { Text(stringResource(R.string.max_concurrent_dialog_title)) },
            text = {
                Column {
                    options.forEach { (count, stringRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedConcurrent = count }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = selectedConcurrent == count,
                                onClick = { selectedConcurrent = count },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(stringRes),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onMaxConcurrentSelected(selectedConcurrent)
                        showMaxConcurrentDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMaxConcurrentDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Dialog Pilihan Jumlah Koneksi Jalur Unduhan (Download Threads)
    if (showDownloadThreadsDialog) {
        val threadOptions = listOf(
            Triple(1, R.string.threads_option_1_title, R.string.threads_option_1_desc),
            Triple(4, R.string.threads_option_4_title, R.string.threads_option_4_desc),
            Triple(8, R.string.threads_option_8_title, R.string.threads_option_8_desc),
            Triple(16, R.string.threads_option_16_title, R.string.threads_option_16_desc),
        )
        var selectedThreads by remember { mutableStateOf(downloadThreads) }

        AlertDialog(
            onDismissRequest = { showDownloadThreadsDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.download_threads_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    threadOptions.forEach { (count, titleRes, descRes) ->
                        val isSelected = selectedThreads == count
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedThreads = count }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedThreads = count },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(titleRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(descRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDownloadThreadsSelected(selectedThreads)
                        showDownloadThreadsDialog = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDownloadThreadsDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Dialog Pemilihan Pola Penamaan Berkas
    if (showFileNamingDialog) {
        FileNamingDialog(
            currentTemplate = fileNameTemplate,
            onDismiss = { showFileNamingDialog = false },
            onConfirm = { selectedTemplate ->
                onFileNameTemplateSelected(selectedTemplate)
                showFileNamingDialog = false
            },
        )
    }
}

@Composable
private fun FileNamingDialog(
    currentTemplate: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var selectedTemplate by remember { mutableStateOf(currentTemplate) }
    var isCustom by remember {
        mutableStateOf(!com.suzu.downloader.util.FileNameFormatter.AVAILABLE_PRESETS.contains(currentTemplate))
    }

    val presets = listOf(
        com.suzu.downloader.util.FileNameFormatter.DEFAULT_TEMPLATE to stringResource(R.string.file_naming_preset_default),
        com.suzu.downloader.util.FileNameFormatter.PRESET_CLEAN to stringResource(R.string.file_naming_preset_clean),
        com.suzu.downloader.util.FileNameFormatter.PRESET_PLATFORM_TITLE to stringResource(R.string.file_naming_preset_platform_title),
        com.suzu.downloader.util.FileNameFormatter.PRESET_AUTHOR_TITLE to stringResource(R.string.file_naming_preset_author_title),
        com.suzu.downloader.util.FileNameFormatter.PRESET_TITLE_QUALITY to stringResource(R.string.file_naming_preset_title_quality),
        com.suzu.downloader.util.FileNameFormatter.PRESET_DETAILED to stringResource(R.string.file_naming_preset_detailed),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.file_naming_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                presets.forEach { (preset, label) ->
                    val isSelected = !isCustom && selectedTemplate == preset
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                isCustom = false
                                selectedTemplate = preset
                            }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = {
                                isCustom = false
                                selectedTemplate = preset
                            },
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Opsi Pola Kustom
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { isCustom = true }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = isCustom,
                        onClick = { isCustom = true },
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.file_naming_preset_custom),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCustom) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCustom) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (isCustom) {
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedTextField(
                        value = selectedTemplate,
                        onValueChange = { selectedTemplate = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.file_naming_custom_hint), fontSize = 12.sp) },
                        singleLine = true,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.file_naming_tokens_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(10.dp))

                // Live Preview
                Text(
                    text = stringResource(R.string.file_naming_live_preview),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(4.dp))

                val samplePreview = com.suzu.downloader.util.FileNameFormatter.format(
                    template = selectedTemplate,
                    title = "Lofi Hip Hop Beat",
                    platform = "YouTube",
                    author = "LofiGirl",
                    quality = "1080p",
                    ext = "mp4",
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = samplePreview,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(selectedTemplate) },
            ) {
                Text(text = stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(android.R.string.cancel))
            }
        },
    )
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
