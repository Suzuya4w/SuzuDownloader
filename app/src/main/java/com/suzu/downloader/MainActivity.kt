package com.suzu.downloader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.model.DownloadHistoryItem
import com.suzu.downloader.ui.screens.HomeScreen
import com.suzu.downloader.ui.screens.HomeUiEvent
import com.suzu.downloader.ui.screens.HomeViewModel
import com.suzu.downloader.ui.screens.SettingsScreen
import com.suzu.downloader.ui.screens.SettingsUiEvent
import com.suzu.downloader.ui.screens.SettingsViewModel
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme
import com.suzu.downloader.service.StandbyService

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
fun MainApp(
    homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
    settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val context = LocalContext.current
    var currentScreen by remember { mutableStateOf(Screen.HOME) }

    val homeUiState by homeViewModel.uiState.collectAsState()
    val settingsUiState by settingsViewModel.uiState.collectAsState()

    // Handle one-shot events from HomeViewModel
    LaunchedEffect(homeViewModel) {
        homeViewModel.uiEvent.collect { event ->
            when (event) {
                is HomeUiEvent.ShowToast -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
                is HomeUiEvent.OpenMedia -> {
                    openMediaItem(context, event.item)
                }
            }
        }
    }

    // Handle one-shot events from SettingsViewModel
    LaunchedEffect(settingsViewModel) {
        settingsViewModel.uiEvent.collect { event ->
            when (event) {
                is SettingsUiEvent.ShowToast -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Mengaktifkan atau menonaktifkan StandbyService sesuai preferensi pengguna
    LaunchedEffect(settingsUiState.standbyNotificationEnabled) {
        if (settingsUiState.standbyNotificationEnabled) {
            StandbyService.start(context)
        } else {
            StandbyService.stop(context)
        }
    }

    val isDark = when (settingsUiState.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    SuzuDownloaderTheme(darkTheme = isDark) {
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = {
                if (targetState == Screen.SETTINGS) {
                    (slideInHorizontally(
                        initialOffsetX = { fullWidth -> fullWidth },
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                    ) + fadeIn(animationSpec = tween(300)))
                        .togetherWith(
                            slideOutHorizontally(
                                targetOffsetX = { fullWidth -> -fullWidth / 4 },
                                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                            ) + fadeOut(animationSpec = tween(200)),
                        )
                } else {
                    (slideInHorizontally(
                        initialOffsetX = { fullWidth -> -fullWidth / 4 },
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                    ) + fadeIn(animationSpec = tween(300)))
                        .togetherWith(
                            slideOutHorizontally(
                                targetOffsetX = { fullWidth -> fullWidth },
                                animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                            ) + fadeOut(animationSpec = tween(200)),
                        )
                }
            },
            label = "ScreenTransition",
        ) { screen ->
            when (screen) {
                Screen.HOME -> {
                    HomeScreen(
                        uiState = homeUiState,
                        onNavigateToSettings = { currentScreen = Screen.SETTINGS },
                        onDownloadUrl = homeViewModel::downloadUrl,
                        onHistoryItemClick = homeViewModel::onHistoryItemClick,
                    )
                }

                Screen.SETTINGS -> {
                    BackHandler {
                        currentScreen = Screen.HOME
                    }

                    SettingsScreen(
                        standbyNotificationEnabled = settingsUiState.standbyNotificationEnabled,
                        currentTheme = settingsUiState.themeMode,
                        onNavigateBack = { currentScreen = Screen.HOME },
                        onStandbyNotificationToggle = settingsViewModel::setStandbyNotificationEnabled,
                        onThemeSelected = settingsViewModel::setThemeMode,
                        onClearHistoryConfirmed = settingsViewModel::clearAllHistory,
                    )
                }
            }
        }
    }
}

private fun openMediaItem(context: Context, item: DownloadHistoryItem) {
    val uriString = item.mediaUri
    if (!uriString.isNullOrBlank()) {
        try {
            val uri = Uri.parse(uriString)
            val mimeType = if (item.isVideo) "video/*" else "image/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "Membuka: ${item.fileName}", Toast.LENGTH_SHORT).show()
        }
    } else {
        Toast.makeText(context, "Membuka: ${item.fileName}", Toast.LENGTH_SHORT).show()
    }
}
