package com.suzu.downloader.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.ui.components.DownloadHistoryCard
import com.suzu.downloader.ui.components.EmptyHistoryState
import com.suzu.downloader.ui.components.UrlInputSection
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    uiState: HomeUiState = HomeUiState.Empty,
    onNavigateToSettings: () -> Unit = {},
    onDownloadUrl: (String) -> Unit = {},
    onHistoryItemClick: (DownloadHistoryItem) -> Unit = {},
) {
    var urlText by remember { mutableStateOf("") }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = stringResource(R.string.settings),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Header: Input URL / SearchBar membulat (Fallback input manual)
            UrlInputSection(
                urlText = urlText,
                onUrlChange = { urlText = it },
                onDownloadClick = { url ->
                    onDownloadUrl(url)
                    urlText = ""
                },
            )

            // Content Area: 2-kolom LazyVerticalGrid / Empty State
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
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(
                                items = uiState.history,
                                key = { it.id },
                            ) { item ->
                                DownloadHistoryCard(
                                    item = item,
                                    onClick = { onHistoryItemClick(item) },
                                )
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
