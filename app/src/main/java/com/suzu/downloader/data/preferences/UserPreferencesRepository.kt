package com.suzu.downloader.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.suzu.downloader.data.model.AppLanguage
import com.suzu.downloader.data.model.AppThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class HistoryViewMode {
    GRID,
    LIST,
}

enum class HistorySortMode {
    NEWEST,
    OLDEST,
    NAME_ASC,
    NAME_DESC,
    SIZE_DESC,
    SIZE_ASC,
    STATUS_ACTIVE_FIRST,
    STATUS_COMPLETED_FIRST,
}

class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
    private val context: Context? = null,
) {
    companion object {
        private const val PREFS_NAME = "suzu_user_preferences"
        private const val KEY_APP_LANG = "app_language"
        private const val KEY_DOWNLOAD_ONLY_WIFI = "download_only_wifi"
        private const val KEY_CUSTOM_DOWNLOAD_FOLDER = "custom_download_folder_uri"
        private const val KEY_INITIAL_STORAGE_SCAN_DONE = "initial_storage_scan_done"
        private const val KEY_HISTORY_CLEARED = "history_explicitly_cleared"

        fun isHistoryExplicitlyClearedSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_HISTORY_CLEARED, false)
            } catch (_: Exception) {
                false
            }
        }

        fun setHistoryExplicitlyClearedSync(context: Context, cleared: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_HISTORY_CLEARED, cleared).apply()
            } catch (_: Exception) {}
        }

        fun hasCompletedInitialScanSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_INITIAL_STORAGE_SCAN_DONE, false)
            } catch (_: Exception) {
                false
            }
        }

        fun setInitialScanDoneSync(context: Context, done: Boolean = true) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_INITIAL_STORAGE_SCAN_DONE, done).apply()
            } catch (_: Exception) {}
        }

        fun getAppLanguageSync(context: Context): AppLanguage {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val code = prefs.getString(KEY_APP_LANG, null)
                AppLanguage.fromCode(code)
            } catch (_: Exception) {
                AppLanguage.SYSTEM
            }
        }

        fun saveAppLanguageSync(context: Context, language: AppLanguage) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putString(KEY_APP_LANG, language.code).commit()
            } catch (_: Exception) {}
        }

        fun getDownloadOnlyWifiSync(context: Context): Boolean {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getBoolean(KEY_DOWNLOAD_ONLY_WIFI, false)
            } catch (_: Exception) {
                false
            }
        }

        fun saveDownloadOnlyWifiSync(context: Context, enabled: Boolean) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().putBoolean(KEY_DOWNLOAD_ONLY_WIFI, enabled).apply()
            } catch (_: Exception) {}
        }

        fun getCustomDownloadFolderUriSync(context: Context): String? {
            return try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.getString(KEY_CUSTOM_DOWNLOAD_FOLDER, null)?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }

        fun saveCustomDownloadFolderUriSync(context: Context, uriString: String?) {
            try {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                if (uriString.isNullOrBlank()) {
                    prefs.edit().remove(KEY_CUSTOM_DOWNLOAD_FOLDER).apply()
                } else {
                    prefs.edit().putString(KEY_CUSTOM_DOWNLOAD_FOLDER, uriString).apply()
                }
            } catch (_: Exception) {}
        }

        /**
         * Menerjemahkan URI pohon dokumen (tree URI) SAF ke label path yang ramah dibaca pengguna.
         */
        fun getReadablePathFromTreeUri(treeUriString: String?): String? {
            if (treeUriString.isNullOrBlank()) return null
            return try {
                val uri = android.net.Uri.parse(treeUriString)
                val docId = android.provider.DocumentsContract.getTreeDocumentId(uri)
                if (docId.startsWith("primary:")) {
                    "Internal: /" + docId.removePrefix("primary:")
                } else if (docId.contains(":")) {
                    val parts = docId.split(":", limit = 2)
                    "SD Card (${parts[0]}): /${parts.getOrElse(1) { "" }}"
                } else {
                    docId
                }
            } catch (_: Exception) {
                // Fallback cerdas saat DocumentsContract tidak termock (seperti di local JVM Unit Test)
                try {
                    val decoded = java.net.URLDecoder.decode(treeUriString, "UTF-8")
                    val rawTarget = decoded.substringAfter("/tree/").substringBefore('?')
                    if (rawTarget.startsWith("primary:")) {
                        "Internal: /" + rawTarget.removePrefix("primary:")
                    } else if (rawTarget.contains(":")) {
                        val parts = rawTarget.split(":", limit = 2)
                        "SD Card (${parts[0]}): /${parts.getOrElse(1) { "" }}"
                    } else {
                        rawTarget.ifBlank { treeUriString }
                    }
                } catch (_: Exception) {
                    treeUriString
                }
            }
        }
    }

    private object PreferencesKeys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val STANDBY_NOTIFICATION = booleanPreferencesKey("standby_notification")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val HISTORY_VIEW_MODE = stringPreferencesKey("history_view_mode")
        val HISTORY_SORT_MODE = stringPreferencesKey("history_sort_mode")
        val DOWNLOAD_ONLY_WIFI = booleanPreferencesKey("download_only_wifi")
        val CUSTOM_DOWNLOAD_FOLDER_URI = stringPreferencesKey("custom_download_folder_uri")
    }

    val themeMode: Flow<AppThemeMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val modeName = preferences[PreferencesKeys.THEME_MODE] ?: AppThemeMode.SYSTEM.name
            try {
                AppThemeMode.valueOf(modeName)
            } catch (e: IllegalArgumentException) {
                AppThemeMode.SYSTEM
            }
        }

    val standbyNotificationEnabled: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.STANDBY_NOTIFICATION] ?: true
        }

    val appLanguage: Flow<AppLanguage> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val langCode = preferences[PreferencesKeys.APP_LANGUAGE]
                ?: context?.let { getAppLanguageSync(it).code }
            AppLanguage.fromCode(langCode)
        }

    val historyViewMode: Flow<HistoryViewMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val modeName = preferences[PreferencesKeys.HISTORY_VIEW_MODE] ?: HistoryViewMode.GRID.name
            try {
                HistoryViewMode.valueOf(modeName)
            } catch (_: Exception) {
                HistoryViewMode.GRID
            }
        }

    val historySortMode: Flow<HistorySortMode> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            val modeName = preferences[PreferencesKeys.HISTORY_SORT_MODE] ?: HistorySortMode.NEWEST.name
            try {
                HistorySortMode.valueOf(modeName)
            } catch (_: Exception) {
                HistorySortMode.NEWEST
            }
        }

    val downloadOnlyWifi: Flow<Boolean> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.DOWNLOAD_ONLY_WIFI] ?: false
        }

    val customDownloadFolderUri: Flow<String?> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            preferences[PreferencesKeys.CUSTOM_DOWNLOAD_FOLDER_URI]
                ?: context?.let { getCustomDownloadFolderUriSync(it) }
        }

    suspend fun setCustomDownloadFolderUri(uriString: String?) {
        context?.let { saveCustomDownloadFolderUriSync(it, uriString) }
        dataStore.edit { preferences ->
            if (uriString.isNullOrBlank()) {
                preferences.remove(PreferencesKeys.CUSTOM_DOWNLOAD_FOLDER_URI)
            } else {
                preferences[PreferencesKeys.CUSTOM_DOWNLOAD_FOLDER_URI] = uriString
            }
        }
    }

    suspend fun setDownloadOnlyWifi(enabled: Boolean) {
        context?.let { saveDownloadOnlyWifiSync(it, enabled) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DOWNLOAD_ONLY_WIFI] = enabled
        }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.THEME_MODE] = mode.name
        }
    }

    suspend fun setAppLanguage(language: AppLanguage) {
        context?.let { saveAppLanguageSync(it, language) }
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.APP_LANGUAGE] = language.code
        }
    }

    suspend fun setStandbyNotificationEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.STANDBY_NOTIFICATION] = enabled
        }
    }

    suspend fun setHistoryViewMode(mode: HistoryViewMode) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.HISTORY_VIEW_MODE] = mode.name
        }
    }

    suspend fun setHistorySortMode(mode: HistorySortMode) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.HISTORY_SORT_MODE] = mode.name
        }
    }
}
