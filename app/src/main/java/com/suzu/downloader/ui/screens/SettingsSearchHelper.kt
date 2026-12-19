package com.suzu.downloader.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.suzu.downloader.R
import java.util.Locale

/**
 * Pure-Kotlin search matching engine and bilingual keyword catalog for [SettingsScreen].
 */
object SettingsSearchMatcher {
    private val TOKEN_SPLIT_REGEX = Regex("[\\s/,+|]+")
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]+")

    val QUICK_SEARCH_SUGGESTIONS: List<String> = listOf(
        "Proxy",
        "DoH",
        "RAR",
        "PC Relay",
        "Adblock",
        "Storage",
        "Cookie",
        "SponsorBlock",
        "Backup",
        "Theme",
    )

    internal fun normalize(text: String): String {
        if (text.isBlank()) return ""
        return NON_ALNUM_REGEX.replace(text.lowercase(Locale.ROOT), " ").trim()
    }

    internal fun compact(text: String): String {
        if (text.isBlank()) return ""
        return NON_ALNUM_REGEX.replace(text.lowercase(Locale.ROOT), "")
    }

    /**
     * Returns true when [query] matches the combined [fields] using case-insensitive,
     * punctuation-tolerant multi-token AND matching.
     */
    fun matches(query: String, vararg fields: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return true

        val combinedRaw = fields.asSequence()
            .filter { it.isNotBlank() }
            .joinToString(" ")
        if (combinedRaw.isBlank()) return false

        val rawTokens = trimmed.split(TOKEN_SPLIT_REGEX).filter { it.isNotBlank() }
        val normalizedTokens = rawTokens.mapNotNull { token ->
            val norm = normalize(token)
            val comp = compact(token)
            if (norm.isEmpty() && comp.isEmpty()) null else norm to comp
        }

        if (normalizedTokens.isEmpty()) {
            return combinedRaw.lowercase(Locale.ROOT).contains(trimmed.lowercase(Locale.ROOT))
        }

        val haystackNorm = normalize(combinedRaw)
        val haystackCompact = compact(combinedRaw)

        return normalizedTokens.all { (normToken, compactToken) ->
            (normToken.isNotEmpty() && haystackNorm.contains(normToken)) ||
                (compactToken.isNotEmpty() && haystackCompact.contains(compactToken))
        }
    }
}

/**
 * Bilingual (English + Indonesian) & technical synonym keywords for each Settings item
 * so users can find settings regardless of app language or exact wording.
 */
object SettingsSearchKeywords {
    const val THEME = "theme tema dark light mode gelap terang tampilan appearance ui"
    const val LANGUAGE = "language bahasa indonesia english translate locale terjemahan"

    const val STANDBY_NOTIFICATION = "notification notifikasi standby background latar belakang service"
    const val AUTO_DETECT_CLIPBOARD = "clipboard papan klip paste salin tempel link url auto detect otomatis"
    const val BATTERY_OPTIMIZATION = "battery baterai optimization optimasi doze background power daya hemat oem"

    const val WIFI_ONLY = "wifi wi-fi data seluler cellular kuota hemat network jaringan"
    const val MAX_CONCURRENT = "concurrent simultan paralel antrean queue banyak download unduhan"
    const val DOWNLOAD_THREADS = "threads koneksi jalur multi part chunk speed cepat unduhan"
    const val DOH = "dns doh dns over https cloudflare google adguard quad9 blokir isp private"
    const val SEARCH_ENGINE = "search engine mesin pencari browser google duckduckgo bing brave yandex"
    const val PROXY = "proxy socks socks5 http https vpn tor jaringan network"
    const val SPEED_LIMIT = "speed limit batas kecepatan bandwidth throttle mb kb download"
    const val YOUTUBE_FALLBACK = "youtube yt fallback cobalt invidious instance server mirror"
    const val DUAL_NETWORK = "dual network wifi seluler cellular bonding experimental paralel gabungan"
    const val ADBLOCK_FILTERS = "adblock iklan adblocker filter easylist browser pop-up popup blokir"

    const val CUSTOM_STORAGE = "custom storage folder direktori penyimpanan simpan lokasi sdcard saf"
    const val ALL_FILES_ACCESS = "all files access izin penyimpanan storage permission manage external"
    const val GROUP_BY_PLATFORM = "group folder platform subfolder kategori pisah tiktok instagram youtube"
    const val FILE_NAMING = "file naming nama berkas template rename format pola"
    const val LIVE_PHOTO_MODE = "live photo motion photo foto bergerak gif mp4 audio musik tiktok"
    const val STORAGE_LOCATION = "storage location lokasi penyimpanan default downloads movies pictures music"

    const val PLAYER_SKIP_DURATION = "skip seek maju mundur detik double tap player video pemutar"
    const val STREAM_DATA_SAVER = "stream data saver hemat kuota buffer preload video pemutar"
    const val RAR_BUFFERING_MODE = "rar zip archive arsip pc relay companion lan wifi buffering transfer kirim"
    const val RAR_INSTANT_START = "rar mkv instant start cepat putar langsung streaming arsip"
    const val RAR_STREAM_STRATEGY = "rar stream strategy marathon preload pc fast pull episode arsip"
    const val MUSIC_DYNAMIC_ISLAND = "dynamic island musik music pill notch animasi player pemutar"
    const val MUSIC_VISUAL_PERF = "music visual performance performa animasi visualizer spectrum fps hemat"
    const val MUSIC_SPECTRUM_SYNC = "spectrum latency sync sinkronisasi equalizer visualizer bluetooth audio delay offset"
    const val VIDEO_RESUME_MODE = "resume lanjutkan tonton terakhir posisi video history pemutar"
    const val CHAPTER_MARKERS = "chapter bab penanda timeline seekbar youtube video pemutar"
    const val SPONSORBLOCK = "sponsorblock sponsor skip iklan intro outro youtube segmen otomatis"

    const val ACCOUNTS_BASE = "account akun login masuk logout keluar cookie cookies sesi session privat private"

    const val CLEAR_CACHE = "cache temp sementara bersihkan hapus ruang storage"
    const val RESTORE_DOWNLOADS = "scan pindai restore pulihkan file unduhan hilang lokal"
    const val BACKUP_HISTORY = "backup cadangkan ekspor export unified full semua data riwayat history playlist musik bookmark pengaturan settings json simpan"
    const val RESTORE_HISTORY = "restore impor import pulihkan cadangan unified full semua data riwayat history playlist musik bookmark pengaturan settings json"
    const val CLEAR_HISTORY = "clear delete hapus semua riwayat history bersihkan"

    const val APP_VERSION = "version versi update pembaruan cek apk build rilis release"
    const val ABOUT_APP = "about tentang aplikasi info github developer suzu changelog"
    const val SUPPORT_DEV = "support dukung donasi donate ko-fi kofi saweria traktir kopi github star"

    fun accountKeywords(platformId: String): String {
        val alias = when (platformId.lowercase(Locale.ROOT)) {
            "x" -> "x twitter"
            "youtube" -> "youtube yt"
            "instagram" -> "instagram ig"
            "facebook" -> "facebook fb"
            "tiktok" -> "tiktok tt"
            else -> platformId
        }
        return "$ACCOUNTS_BASE $alias"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsTopBar(
    isSearchActive: Boolean,
    searchQuery: String,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onNavigateBack: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    BackHandler(enabled = isSearchActive || searchQuery.isNotEmpty()) {
        onSearchQueryChange("")
        onSearchActiveChange(false)
        focusManager.clearFocus()
    }

    LaunchedEffect(isSearchActive) {
        if (isSearchActive) {
            focusRequester.requestFocus()
        }
    }

    TopAppBar(
        title = {
            if (isSearchActive) {
                BasicTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { focusManager.clearFocus() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    decorationBox = { innerTextField ->
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.settings_search_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    },
                )
            } else {
                Text(stringResource(R.string.settings_title))
            }
        },
        navigationIcon = {
            IconButton(
                onClick = {
                    if (isSearchActive) {
                        onSearchQueryChange("")
                        onSearchActiveChange(false)
                        focusManager.clearFocus()
                    } else {
                        onNavigateBack()
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (isSearchActive) {
                        stringResource(R.string.settings_search_close)
                    } else {
                        stringResource(R.string.cancel)
                    },
                )
            }
        },
        actions = {
            if (isSearchActive) {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.settings_search_clear),
                        )
                    }
                }
            } else {
                IconButton(onClick = { onSearchActiveChange(true) }) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.settings_search_action),
                    )
                }
            }
        },
    )
}

@Composable
internal fun SettingsQuickSearchChips(
    visible: Boolean,
    onSuggestionClick: (String) -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = SettingsSearchMatcher.QUICK_SEARCH_SUGGESTIONS,
                    key = { it },
                ) { suggestion ->
                    SuggestionChip(
                        onClick = { onSuggestionClick(suggestion) },
                        label = {
                            Text(
                                text = suggestion,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsSearchEmptyState(
    query: String,
    onResetSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.settings_search_empty_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.settings_search_empty_desc, query.trim()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(16.dp))
        FilledTonalButton(onClick = onResetSearch) {
            Text(stringResource(R.string.settings_search_reset_btn))
        }
    }
}
