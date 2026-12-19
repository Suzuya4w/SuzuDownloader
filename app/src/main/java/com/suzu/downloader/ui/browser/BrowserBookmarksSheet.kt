package com.suzu.downloader.ui.browser

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.suzu.downloader.R
import com.suzu.downloader.data.backup.BrowserBookmarkBackupManager
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.BrowserBookmark
import com.suzu.downloader.data.repository.BrowserBookmarkRepository
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.util.StoragePermissionHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserBookmarksSheet(
    bookmarks: List<BrowserBookmark>,
    currentUrl: String,
    currentTitle: String,
    isCurrentBookmarked: Boolean,
    onToggleCurrentBookmark: () -> Unit,
    onOpenBookmark: (BrowserBookmark) -> Unit,
    onRenameBookmark: (BrowserBookmark, String) -> Unit,
    onDeleteBookmark: (BrowserBookmark) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var renamingTarget by remember { mutableStateOf<BrowserBookmark?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showBackupMenu by remember { mutableStateOf(false) }
    var isBackupBusy by remember { mutableStateOf(false) }
    var autoBackupEnabled by remember {
        mutableStateOf(UserPreferencesRepository.isBrowserBookmarkAutoBackupEnabledSync(context))
    }
    var detectedAutoBackup by remember {
        mutableStateOf<BrowserBookmarkBackupManager.AutoBackupSnapshot?>(null)
    }
    var hasAllFilesAccess by remember {
        mutableStateOf(StoragePermissionHelper.hasAllFilesAccess())
    }
    var pendingImportBookmarks by remember { mutableStateOf<List<BrowserBookmark>?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(bookmarks.size) {
        detectedAutoBackup = BrowserBookmarkBackupManager.findLatestAutoBackupSnapshot(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = StoragePermissionHelper.hasAllFilesAccess()
                hasAllFilesAccess = granted
                scope.launch {
                    if (granted) {
                        val restored = BrowserBookmarkBackupManager.autoRestoreOnFreshInstallIfEnabled(context)
                        if (restored > 0) {
                            val locCtx = LocaleHelper.getLocalizedContext(context)
                            Toast.makeText(
                                context,
                                locCtx.getString(R.string.browser_bookmark_auto_restore_success_toast, restored),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                    detectedAutoBackup = BrowserBookmarkBackupManager.findLatestAutoBackupSnapshot(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBackupBusy = true
            val res = BrowserBookmarkBackupManager.exportToUri(context, uri, asHtml = false)
            isBackupBusy = false
            val locCtx = LocaleHelper.getLocalizedContext(context)
            val msg = if (res.isSuccess) {
                locCtx.getString(R.string.browser_bookmark_export_success, res.getOrDefault(0))
            } else {
                locCtx.getString(R.string.browser_bookmark_export_failed, res.exceptionOrNull()?.localizedMessage ?: "")
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val exportHtmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/html"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBackupBusy = true
            val res = BrowserBookmarkBackupManager.exportToUri(context, uri, asHtml = true)
            isBackupBusy = false
            val locCtx = LocaleHelper.getLocalizedContext(context)
            val msg = if (res.isSuccess) {
                locCtx.getString(R.string.browser_bookmark_export_html_success, res.getOrDefault(0))
            } else {
                locCtx.getString(R.string.browser_bookmark_export_failed, res.exceptionOrNull()?.localizedMessage ?: "")
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val importBookmarksLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBackupBusy = true
            val res = BrowserBookmarkBackupManager.readImportUri(context, uri)
            isBackupBusy = false
            if (res.isSuccess) {
                val parsed = res.getOrDefault(emptyList())
                if (bookmarks.isEmpty()) {
                    val added = BrowserBookmarkRepository.replaceAllForImport(parsed, mergeExisting = true)
                    val locCtx = LocaleHelper.getLocalizedContext(context)
                    Toast.makeText(
                        context,
                        locCtx.getString(R.string.browser_bookmark_import_success, added),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    pendingImportBookmarks = parsed
                }
            } else {
                val locCtx = LocaleHelper.getLocalizedContext(context)
                Toast.makeText(
                    context,
                    locCtx.getString(
                        R.string.browser_bookmark_import_failed,
                        res.exceptionOrNull()?.localizedMessage ?: "",
                    ),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.browser_bookmarks_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    Text(
                        text = stringResource(R.string.browser_bookmarks_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (BrowserBookmarkRepository.isBookmarkableUrl(currentUrl)) {
                    FilledTonalButton(
                        onClick = onToggleCurrentBookmark,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = if (isCurrentBookmarked) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (isCurrentBookmarked) R.string.browser_bookmark_remove_current
                                else R.string.browser_bookmark_pin_current
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }

            // Bilah aksi ringkas Impor / Ekspor & Auto-Backup Bookmark
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    enabled = !isBackupBusy,
                    onClick = {
                        importBookmarksLauncher.launch(
                            arrayOf("application/json", "text/html", "text/plain", "*/*")
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.FileOpen,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.music_backup_import),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }

                Box {
                    FilledTonalButton(
                        enabled = !isBackupBusy,
                        onClick = { showBackupMenu = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.browser_bookmark_backup_menu),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }

                    DropdownMenu(
                        expanded = showBackupMenu,
                        onDismissRequest = { showBackupMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_bookmark_export_json)) },
                            leadingIcon = { Icon(Icons.Default.UploadFile, contentDescription = null) },
                            enabled = bookmarks.isNotEmpty(),
                            onClick = {
                                showBackupMenu = false
                                exportJsonLauncher.launch(BrowserBookmarkBackupManager.buildSuggestedFileName("json"))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_bookmark_export_html)) },
                            leadingIcon = { Icon(Icons.Outlined.Language, contentDescription = null) },
                            enabled = bookmarks.isNotEmpty(),
                            onClick = {
                                showBackupMenu = false
                                exportHtmlLauncher.launch(BrowserBookmarkBackupManager.buildSuggestedFileName("html"))
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.music_auto_backup_now)) },
                            leadingIcon = { Icon(Icons.Default.Backup, contentDescription = null) },
                            enabled = bookmarks.isNotEmpty(),
                            onClick = {
                                showBackupMenu = false
                                scope.launch {
                                    isBackupBusy = true
                                    val res = BrowserBookmarkBackupManager.writeAutoBackupSnapshotNow(context)
                                    isBackupBusy = false
                                    if (res.isSuccess) {
                                        detectedAutoBackup = res.getOrNull()
                                    }
                                    val locCtx = LocaleHelper.getLocalizedContext(context)
                                    Toast.makeText(
                                        context,
                                        locCtx.getString(
                                            if (res.isSuccess) R.string.browser_bookmark_auto_backup_saved
                                            else R.string.browser_bookmark_auto_backup_failed
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                        if (detectedAutoBackup != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.music_auto_backup_restore)) },
                                leadingIcon = { Icon(Icons.Default.Restore, contentDescription = null) },
                                onClick = {
                                    showBackupMenu = false
                                    val snap = detectedAutoBackup ?: return@DropdownMenuItem
                                    val added = BrowserBookmarkRepository.replaceAllForImport(
                                        snap.bookmarks,
                                        mergeExisting = true,
                                    )
                                    val locCtx = LocaleHelper.getLocalizedContext(context)
                                    Toast.makeText(
                                        context,
                                        locCtx.getString(
                                            if (added > 0) R.string.browser_bookmark_import_success
                                            else R.string.browser_bookmark_import_no_changes,
                                            added,
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.browser_bookmark_auto_backup_toggle)) },
                            trailingIcon = if (autoBackupEnabled) {
                                { Icon(Icons.Default.Check, contentDescription = null) }
                            } else null,
                            onClick = {
                                val next = !autoBackupEnabled
                                autoBackupEnabled = next
                                UserPreferencesRepository.saveBrowserBookmarkAutoBackupEnabledSync(context, next)
                                if (next && bookmarks.isNotEmpty()) {
                                    BrowserBookmarkBackupManager.scheduleAutoBackup(context)
                                }
                            },
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // Banner 1-Tap Restore jika bookmark kosong tetapi snapshot auto-backup ditemukan
            val restoreSnap = detectedAutoBackup
            if (bookmarks.isEmpty() && restoreSnap != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Restore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.browser_bookmark_auto_backup_found_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                text = stringResource(
                                    R.string.browser_bookmark_auto_backup_found_desc,
                                    restoreSnap.bookmarks.size,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                            )
                        }
                        Button(
                            enabled = !isBackupBusy,
                            onClick = {
                                val added = BrowserBookmarkRepository.replaceAllForImport(
                                    restoreSnap.bookmarks,
                                    mergeExisting = true,
                                )
                                val locCtx = LocaleHelper.getLocalizedContext(context)
                                Toast.makeText(
                                    context,
                                    locCtx.getString(R.string.browser_bookmark_import_success, added),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.music_auto_backup_restore_now),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            } else if (bookmarks.isEmpty() && StoragePermissionHelper.needsAllFilesAccessPrompt() && !hasAllFilesAccess) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Restore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.browser_bookmark_all_files_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    text = stringResource(R.string.browser_bookmark_all_files_desc),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { StoragePermissionHelper.openAllFilesAccessSettings(context) },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.music_auto_restore_grant_access),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    importBookmarksLauncher.launch(
                                        arrayOf("application/json", "text/html", "text/plain", "*/*")
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.music_auto_restore_pick_file),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }

            if (bookmarks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.BookmarkBorder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.browser_bookmarks_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(bookmarks, key = { it.id }) { item ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenBookmark(item) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Outlined.Language,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.url,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        renamingTarget = item
                                        renameText = item.title
                                    },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.browser_bookmark_rename_title),
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteBookmark(item) },
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.browser_bookmark_remove_current),
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingImportBookmarks?.let { incoming ->
        AlertDialog(
            onDismissRequest = { pendingImportBookmarks = null },
            title = { Text(stringResource(R.string.browser_bookmark_import_dialog_title)) },
            text = {
                Text(stringResource(R.string.browser_bookmark_import_dialog_desc, incoming.size))
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val total = BrowserBookmarkRepository.replaceAllForImport(incoming, mergeExisting = false)
                            pendingImportBookmarks = null
                            val locCtx = LocaleHelper.getLocalizedContext(context)
                            Toast.makeText(
                                context,
                                locCtx.getString(R.string.browser_bookmark_import_success, total),
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Text(stringResource(R.string.music_backup_import_replace))
                    }
                    Button(
                        onClick = {
                            val added = BrowserBookmarkRepository.replaceAllForImport(incoming, mergeExisting = true)
                            pendingImportBookmarks = null
                            val locCtx = LocaleHelper.getLocalizedContext(context)
                            Toast.makeText(
                                context,
                                locCtx.getString(
                                    if (added > 0) R.string.browser_bookmark_import_success
                                    else R.string.browser_bookmark_import_no_changes,
                                    added,
                                ),
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    ) {
                        Text(stringResource(R.string.music_backup_import_merge))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportBookmarks = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    renamingTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingTarget = null },
            title = { Text(stringResource(R.string.browser_bookmark_rename_title)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameBookmark(target, renameText)
                        renamingTarget = null
                    },
                    enabled = renameText.trim().isNotBlank(),
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
