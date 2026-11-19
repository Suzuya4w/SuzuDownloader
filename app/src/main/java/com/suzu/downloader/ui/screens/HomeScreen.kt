package com.suzu.downloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.ui.components.DateGroupHeader
import com.suzu.downloader.ui.components.DownloadHistoryCard
import com.suzu.downloader.ui.components.EmptyHistoryState
import com.suzu.downloader.ui.components.UrlInputSection
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import com.suzu.downloader.ui.util.DateFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    uiState: HomeUiState = HomeUiState.Empty,
    onNavigateToSettings: () -> Unit = {},
    onDownloadUrl: (String) -> Unit = {},
    onHistoryItemClick: (DownloadHistoryItem) -> Unit = {},
    onDeleteItemClick: (DownloadHistoryItem, Boolean) -> Unit = { _, _ -> },
) {
    var urlText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var selectedPlatform by remember { mutableStateOf<SupportedPlatform?>(null) }
    var itemToDelete by remember { mutableStateOf<DownloadHistoryItem?>(null) }

    if (itemToDelete != null) {
        val item = itemToDelete!!
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text(stringResource(R.string.delete_dialog_title)) },
            text = {
                Column {
                    Text(
                        text = item.fileName,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.delete_dialog_msg),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteItemClick(item, true)
                        itemToDelete = null
                    }
                ) {
                    Text(stringResource(R.string.delete_history_and_file), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { itemToDelete = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                    TextButton(
                        onClick = {
                            onDeleteItemClick(item, false)
                            itemToDelete = null
                        }
                    ) {
                        Text(stringResource(R.string.delete_history_only))
                    }
                }
            }
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (isSearchActive) {
                TopAppBar(
                    title = {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.search_history_hint),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                isSearchActive = false
                                searchQuery = ""
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Close Search",
                            )
                        }
                    },
                    actions = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.clear),
                                )
                            }
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name)) },
                    actions = {
                        IconButton(onClick = { isSearchActive = true }) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(R.string.search_history_hint),
                            )
                        }
                        IconButton(onClick = onNavigateToSettings) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.settings),
                            )
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Header: Input URL / Download Section
            UrlInputSection(
                urlText = urlText,
                onUrlChange = { urlText = it },
                onDownloadClick = { url ->
                    onDownloadUrl(url)
                    urlText = ""
                },
            )

            // Category Filter Chips
            val platformFilters = listOf(
                null to stringResource(R.string.category_all),
                SupportedPlatform.INSTAGRAM to "Instagram",
                SupportedPlatform.FACEBOOK to "Facebook",
                SupportedPlatform.TIKTOK to "TikTok",
                SupportedPlatform.X to "X",
                SupportedPlatform.DIRECT_LINK to "Direct",
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            ) {
                items(platformFilters) { (platform, label) ->
                    val isSelected = selectedPlatform == platform
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedPlatform = platform },
                        label = { Text(label) },
                        leadingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else null,
                    )
                }
            }

            // Content Area: 2-kolom LazyVerticalGrid dengan Grouping Tanggal
            when (uiState) {
                is HomeUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is HomeUiState.Empty -> {
                    EmptyHistoryState(
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                is HomeUiState.Success -> {
                    if (uiState.history.isEmpty()) {
                        EmptyHistoryState(
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val filteredHistory = remember(uiState.history, selectedPlatform, searchQuery) {
                            uiState.history.filter { item ->
                                val matchesPlatform = selectedPlatform == null || item.platform == selectedPlatform
                                val matchesSearch = searchQuery.isBlank() ||
                                    item.fileName.contains(searchQuery.trim(), ignoreCase = true)
                                matchesPlatform && matchesSearch
                            }
                        }

                        if (filteredHistory.isEmpty()) {
                            // Empty state jika hasil search / filter kosong
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 32.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.SearchOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    modifier = Modifier.size(64.dp),
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = stringResource(R.string.no_search_results),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.no_search_results_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                TextButton(
                                    onClick = {
                                        selectedPlatform = null
                                        searchQuery = ""
                                    },
                                ) {
                                    Text(stringResource(R.string.reset_filters))
                                }
                            }
                        } else {
                            val groupedHistory = remember(filteredHistory) {
                                filteredHistory.groupBy { item ->
                                    DateFormatter.getDateGroupHeader(item.timestamp)
                                }
                            }

                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                groupedHistory.forEach { (dateGroup, itemsInGroup) ->
                                    item(
                                        key = "header_$dateGroup",
                                        span = { GridItemSpan(maxLineSpan) },
                                    ) {
                                        DateGroupHeader(
                                            title = dateGroup,
                                            count = itemsInGroup.size,
                                        )
                                    }

                                    items(
                                        items = itemsInGroup,
                                        key = { it.id },
                                    ) { item ->
                                        DownloadHistoryCard(
                                            item = item,
                                            onClick = { onHistoryItemClick(item) },
                                            onDeleteClick = { itemToDelete = item },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenEmptyPreview() {
    SuzuDownloaderTheme {
        HomeScreen(
            uiState = HomeUiState.Empty,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenSuccessPreview() {
    val sampleList = listOf(
        DownloadHistoryItem(
            id = 1L,
            fileName = "Suzu_IG_reel_102.mp4",
            platform = SupportedPlatform.INSTAGRAM,
            thumbnailUri = null,
            isVideo = true,
            timestamp = System.currentTimeMillis() - 120_000,
        ),
        DownloadHistoryItem(
            id = 2L,
            fileName = "Suzu_TikTok_dance_99.mp4",
            platform = SupportedPlatform.TIKTOK,
            thumbnailUri = null,
            isVideo = true,
            timestamp = System.currentTimeMillis() - 3_600_000,
        ),
        DownloadHistoryItem(
            id = 3L,
            fileName = "Suzu_X_post_42.jpg",
            platform = SupportedPlatform.X,
            thumbnailUri = null,
            isVideo = false,
            timestamp = System.currentTimeMillis() - 86_400_000,
        ),
    )

    SuzuDownloaderTheme {
        HomeScreen(
            uiState = HomeUiState.Success(sampleList),
        )
    }
}
