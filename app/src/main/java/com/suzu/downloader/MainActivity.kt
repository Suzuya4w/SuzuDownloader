package com.suzu.downloader

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.ui.screens.AppThemeMode
import com.suzu.downloader.ui.screens.HomeScreen
import com.suzu.downloader.ui.screens.HomeUiState
import com.suzu.downloader.ui.screens.SettingsScreen
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme

enum class Screen {
    HOME,
    SETTINGS,
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MainApp()
        }
    }
}

@Composable
fun MainApp() {
    val context = LocalContext.current
    var currentScreen by remember { mutableStateOf(Screen.HOME) }
    var currentThemeMode by remember { mutableStateOf(AppThemeMode.SYSTEM) }
    var standbyNotificationEnabled by remember { mutableStateOf(value = true) }

    // Contoh riwayat awal untuk showcase UI (nanti dihubungkan ke Room database)
    var historyItems by remember {
        mutableStateOf(
            listOf(
                DownloadHistoryItem(
                    id = 1L,
                    fileName = "Suzu_IG_Reel_1.mp4",
                    platform = SupportedPlatform.INSTAGRAM,
                    thumbnailUri = null,
                    isVideo = true,
                    timestamp = System.currentTimeMillis() - 180_000,
                ),
                DownloadHistoryItem(
                    id = 2L,
                    fileName = "Suzu_TikTok_Dance.mp4",
                    platform = SupportedPlatform.TIKTOK,
                    thumbnailUri = null,
                    isVideo = true,
                    timestamp = System.currentTimeMillis() - 3_600_000,
                ),
                DownloadHistoryItem(
                    id = 3L,
                    fileName = "Suzu_X_Photo.jpg",
                    platform = SupportedPlatform.X,
                    thumbnailUri = null,
                    isVideo = false,
                    timestamp = System.currentTimeMillis() - 86_400_000,
                ),
            ),
        )
    }

    val isDark = when (currentThemeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    SuzuDownloaderTheme(darkTheme = isDark) {
        when (currentScreen) {
            Screen.HOME -> {
                val uiState = if (historyItems.isEmpty()) {
                    HomeUiState.Empty
                } else {
                    HomeUiState.Success(historyItems)
                }

                HomeScreen(
                    uiState = uiState,
                    onNavigateToSettings = { currentScreen = Screen.SETTINGS },
                    onDownloadUrl = { url ->
                        Toast.makeText(context, "Memproses: $url", Toast.LENGTH_SHORT).show()
                    },
                    onHistoryItemClick = { historyItem ->
                        Toast.makeText(context, "Membuka: ${historyItem.fileName}", Toast.LENGTH_SHORT).show()
                    },
                )
            }

            Screen.SETTINGS -> {
                BackHandler {
                    currentScreen = Screen.HOME
                }

                val clearedMsg = stringResource(R.string.history_cleared)
                SettingsScreen(
                    standbyNotificationEnabled = standbyNotificationEnabled,
                    currentTheme = currentThemeMode,
                    onNavigateBack = { currentScreen = Screen.HOME },
                    onStandbyNotificationToggle = { standbyNotificationEnabled = it },
                    onThemeSelected = { currentThemeMode = it },
                    onClearHistoryConfirmed = {
                        historyItems = emptyList()
                        Toast.makeText(context, clearedMsg, Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}
