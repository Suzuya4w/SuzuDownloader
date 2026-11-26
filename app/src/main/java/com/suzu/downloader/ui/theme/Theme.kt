package com.suzu.downloader.ui.theme

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.suzu.downloader.SuzuApplication
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppThemeMode
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.ui.util.LocaleHelper
import com.suzu.downloader.ui.viewer.MediaViewerHelper
import com.suzu.downloader.ui.viewer.findActivity

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40

    /* Other default colors to override
    background = Color(0xFFFFFBFE),
    surface = Color(0xFFFFFBFE),
    onPrimary = Color.White,
    onSecondary = Color.White,
    onTertiary = Color.White,
    onBackground = Color(0xFF1C1B1F),
    onSurface = Color(0xFF1C1B1F),
    */
)

@Composable
fun SuzuDownloaderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}

/**
 * Wrapper tema dan lokalisasi untuk Activity sekunder (BrowserActivity, LoginActivity, MediaViewerActivity)
 * agar tetap sinkron dengan preferensi [AppThemeMode] dan [com.suzu.downloader.data.model.AppLanguage] pengguna.
 */
@Composable
fun SuzuActivityTheme(
    syncSystemBars: Boolean = true,
    overrideThemeMode: AppThemeMode? = null,
    overrideAppLanguage: AppLanguage? = null,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val initialThemeMode = remember(context, overrideThemeMode) {
        overrideThemeMode ?: UserPreferencesRepository.getThemeModeSync(context)
    }
    val initialLanguage = remember(context, overrideAppLanguage) {
        overrideAppLanguage ?: UserPreferencesRepository.getAppLanguageSync(context)
    }
    val prefsRepo = remember(context) {
        (context.applicationContext as? SuzuApplication)?.containerOrNull?.userPreferencesRepository
    }

    val themeMode by if (overrideThemeMode != null) {
        remember(overrideThemeMode) { androidx.compose.runtime.mutableStateOf(overrideThemeMode) }
    } else if (prefsRepo != null) {
        prefsRepo.themeMode.collectAsState(initial = initialThemeMode)
    } else {
        remember(initialThemeMode) { androidx.compose.runtime.mutableStateOf(initialThemeMode) }
    }
    val appLanguage by if (overrideAppLanguage != null) {
        remember(overrideAppLanguage) { androidx.compose.runtime.mutableStateOf(overrideAppLanguage) }
    } else if (prefsRepo != null) {
        prefsRepo.appLanguage.collectAsState(initial = initialLanguage)
    } else {
        remember(initialLanguage) { androidx.compose.runtime.mutableStateOf(initialLanguage) }
    }

    val isDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val currentLocale = remember(appLanguage) { LocaleHelper.getLocale(appLanguage) }
    val currentConfig = LocalConfiguration.current
    val localizedConfiguration = remember(currentConfig, currentLocale) {
        Configuration(currentConfig).apply {
            setLocale(currentLocale)
            setLayoutDirection(currentLocale)
        }
    }
    val localizedContext = remember(context, currentLocale) {
        LocaleHelper.createLocalizedContextWrapper(context, currentLocale)
    }

    CompositionLocalProvider(
        LocalConfiguration provides localizedConfiguration,
        LocalContext provides localizedContext,
    ) {
        SuzuDownloaderTheme(darkTheme = isDark) {
            if (syncSystemBars) {
                val view = LocalView.current
                val backgroundColor = MaterialTheme.colorScheme.background
                if (!view.isInEditMode) {
                    val activity = context.findActivity()
                    SideEffect {
                        (view.context as? Activity)?.window?.decorView?.setBackgroundColor(
                            backgroundColor.toArgb()
                        )
                    }
                    LaunchedEffect(activity, isDark) {
                        if (activity != null) {
                            MediaViewerHelper.applyImmersiveSystemBars(
                                activity = activity,
                                immersive = false,
                                lightSystemIconsWhenShown = !isDark,
                            )
                        }
                    }
                }
            }
            content()
        }
    }
}