package com.suzu.downloader.data.backup

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import com.suzu.downloader.R
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.ui.util.AppStrings
import com.suzu.downloader.util.StoragePermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pengelola ekspor & impor khusus koleksi Playlist Musik & Lagu Disukai (JSON).
 *
 * Fitur utama:
 * - Mendukung ekspor 1 playlist tertentu, Lagu Disukai saja, maupun seluruh koleksi musik.
 * - Mendukung impor format `suzu_music_playlists_backup`, `suzu_music_radio.json` mentah,
 *   maupun amplop Full Backup v2 (`suzu_full_backup`).
 * - Smart Merge (menggabungkan tanpa menimpa data lama) & opsi Replace.
 * - Smart Re-link `localUri`: memverifikasi URI lokal di perangkat tujuan; jika mati, otomatis
 *   mencocokkan ulang dengan riwayat unduhan lokal atau mengosongkan `localUri` agar fallback ke streaming.
 */
object MusicPlaylistBackupManager {

    const val BACKUP_FORMAT_ID = "suzu_music_playlists_backup"
    const val BACKUP_VERSION = 1
    const val AUTO_BACKUP_FILE_NAME = "suzu_music_playlists_auto.json"
    private const val AUTO_BACKUP_RELATIVE_SUBDIR = "Download/SuzuDownloader"
    private const val TAG = "MusicPlaylistBackup"

    private val autoBackupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val autoRestoreMutex = Mutex()
    @Volatile
    private var pendingAutoBackupJob: Job? = null
    @Volatile
    private var ownedAutoBackupMediaUri: Uri? = null

    data class AutoBackupSnapshot(
        val payload: MusicBackupPayload,
        val exportedAtMs: Long,
        val locationLabel: String,
    )

    sealed class ParsedImportFile {
        data class Structured(val payload: MusicBackupPayload) : ParsedImportFile()
        data class PlainTextTracklist(
            val suggestedPlaylistName: String,
            val rawText: String,
            val queryCount: Int,
        ) : ParsedImportFile()
    }

    data class MusicBackupPayload(
        val savedPlaylists: List<SavedMusicPlaylist> = emptyList(),
        val likedSongs: List<AudioQueueItem> = emptyList(),
        val likedSeeds: List<String> = emptyList(),
        val dislikedArtists: Set<String> = emptySet(),
        val radioMood: RadioMood? = null,
        val isSinglePlaylistExport: Boolean = false,
        val includesLikedSongs: Boolean = false,
    ) {
        val totalPlaylistTracks: Int
            get() = savedPlaylists.sumOf { it.items.size }

        val isEmpty: Boolean
            get() = savedPlaylists.isEmpty() && likedSongs.isEmpty() && likedSeeds.isEmpty() && dislikedArtists.isEmpty()
    }

    data class MusicImportSummary(
        val playlistsImported: Int,
        val tracksAdded: Int,
        val likedSongsAdded: Int,
        val relinkedLocalTracks: Int,
    )

    fun buildSuggestedFileName(
        singlePlaylistName: String? = null,
        isLikedOnly: Boolean = false,
        extension: String = "json",
    ): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val prefix = when {
            !singlePlaylistName.isNullOrBlank() -> {
                val safe = singlePlaylistName
                    .replace(Regex("[^A-Za-z0-9_\\- ]"), "")
                    .trim()
                    .replace(Regex("\\s+"), "_")
                    .take(36)
                    .ifBlank { "playlist" }
                "suzu_playlist_${safe}"
            }
            isLikedOnly -> "suzu_liked_songs"
            else -> "suzu_music_playlists"
        }
        return "${prefix}_${stamp}.${extension.trimStart('.')}"
    }

    /**
     * Menghasilkan teks standar Extended M3U (`.m3u8`) yang kompatibel dengan
     * VLC, Poweramp, Symfonium, serta fitur impor Suzu.
     */
    fun buildM3u8Content(
        playlistName: String,
        items: List<AudioQueueItem>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("#EXTM3U")
        val cleanHeaderName = playlistName.replace(Regex("[\\r\\n]+"), " ").trim()
        if (cleanHeaderName.isNotBlank()) {
            sb.appendLine("#PLAYLIST:$cleanHeaderName")
        }
        for (item in items) {
            val target = item.sourceUrl.trim().ifBlank { item.localUri?.trim().orEmpty() }
            if (target.isBlank()) continue
            val duration = item.durationSec?.takeIf { it > 0 } ?: -1
            val label = formatTrackLineLabel(item).replace(Regex("[\\r\\n]+"), " ")
            sb.appendLine("#EXTINF:$duration,$label")
            sb.appendLine(target)
        }
        return sb.toString()
    }

    /**
     * Mengurai isi berkas `.m3u` / `.m3u8` menjadi [MusicBackupPayload] (1 playlist).
     */
    internal fun parseM3u8Content(
        rawText: String,
        fallbackPlaylistName: String = "Imported Playlist",
    ): MusicBackupPayload {
        val lines = rawText.removePrefix("\uFEFF").lines()
        var playlistName = fallbackPlaylistName.trim().ifBlank { "Imported Playlist" }
        var pendingDuration: Int? = null
        var pendingTitle: String? = null
        val parsedItems = mutableListOf<AudioQueueItem>()

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank()) continue

            if (line.startsWith("#PLAYLIST:", ignoreCase = true)) {
                val extracted = line.substringAfter(':').trim()
                if (extracted.isNotBlank()) playlistName = extracted
                continue
            }

            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val body = line.substringAfter(':')
                val commaIdx = body.indexOf(',')
                if (commaIdx >= 0) {
                    val durPart = body.substring(0, commaIdx).trim().substringBefore(' ')
                    pendingDuration = durPart.toIntOrNull()?.takeIf { it > 0 }
                    pendingTitle = body.substring(commaIdx + 1).trim().takeIf { it.isNotBlank() }
                } else {
                    pendingDuration = body.trim().toIntOrNull()?.takeIf { it > 0 }
                    pendingTitle = null
                }
                continue
            }

            if (line.startsWith("#")) continue

            val rawLabel = pendingTitle ?: deriveTitleFromLocation(line)
            val seed = SmartRadioEngine.parseSeedText(rawLabel)
            val cleanArtist = seed.artist.trim()
            val cleanTitle = seed.title.trim().ifBlank { rawLabel }
            val isLocalScheme = line.startsWith("content://", ignoreCase = true) ||
                line.startsWith("file://", ignoreCase = true)

            parsedItems.add(
                AudioQueueItem(
                    title = cleanTitle,
                    artist = cleanArtist,
                    sourceUrl = line,
                    localUri = if (isLocalScheme) line else null,
                    durationSec = pendingDuration,
                )
            )
            pendingDuration = null
            pendingTitle = null
        }

        if (parsedItems.isEmpty()) {
            return MusicBackupPayload(isSinglePlaylistExport = true, includesLikedSongs = false)
        }

        return MusicBackupPayload(
            savedPlaylists = listOf(
                SavedMusicPlaylist(
                    name = playlistName,
                    items = parsedItems,
                )
            ),
            isSinglePlaylistExport = true,
            includesLikedSongs = false,
        )
    }

    /**
     * Format teks rapi untuk dibagikan via Android Share Sheet (WhatsApp, Telegram, Catatan).
     */
    fun buildShareText(
        playlistName: String,
        items: List<AudioQueueItem>,
    ): String {
        val sb = StringBuilder()
        sb.appendLine("🎵 $playlistName (${items.size})")
        sb.appendLine()
        items.forEachIndexed { idx, item ->
            val label = formatTrackLineLabel(item)
            sb.appendLine("${idx + 1}. $label")
            val url = item.sourceUrl.trim()
            if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                sb.appendLine("   $url")
            }
        }
        return sb.toString().trimEnd()
    }

    /**
     * Format teks ringkas 1 baris per lagu (`1. Artis - Judul`), langsung kompatibel dengan
     * fitur Bulk Import Smart Radio dan mudah dibaca di catatan/chat.
     */
    fun buildCopyTracklistText(items: List<AudioQueueItem>): String {
        return items.mapIndexed { idx, item ->
            "${idx + 1}. ${formatTrackLineLabel(item)}"
        }.joinToString("\n")
    }

    private fun formatTrackLineLabel(item: AudioQueueItem): String {
        val artist = item.artist.trim()
        val title = item.title.trim()
        return when {
            artist.isBlank() -> title
            title.isBlank() -> artist
            title.startsWith(artist, ignoreCase = true) -> title
            else -> "$artist - $title"
        }
    }

    private fun deriveTitleFromLocation(location: String): String {
        val withoutQuery = location.substringBefore('?').substringBefore('#')
        val lastSeg = withoutQuery.substringAfterLast('/').substringAfterLast('\\')
        val decoded = try {
            Uri.decode(lastSeg)
        } catch (_: Exception) {
            lastSeg
        }
        return decoded.substringBeforeLast('.').ifBlank { location }
    }

    internal fun buildBackupJson(
        playlists: List<SavedMusicPlaylist>,
        likedSongs: List<AudioQueueItem> = emptyList(),
        likedSeeds: List<String> = emptyList(),
        dislikedArtists: Set<String> = emptySet(),
        radioMood: RadioMood? = null,
        isSinglePlaylistExport: Boolean = false,
        includesLikedSongs: Boolean = false,
        exportedAt: Long = System.currentTimeMillis(),
    ): JSONObject {
        return JSONObject().apply {
            put("format", BACKUP_FORMAT_ID)
            put("version", BACKUP_VERSION)
            put("exportedAt", exportedAt)
            put("isSinglePlaylistExport", isSinglePlaylistExport)
            put("includesLikedSongs", includesLikedSongs)
            put(
                "savedPlaylists",
                JSONArray().apply {
                    playlists.forEach { pl ->
                        put(
                            JSONObject().apply {
                                put("id", pl.id)
                                put("name", pl.name)
                                put("createdAt", pl.createdAt)
                                put("items", MusicRadioRepository.serializeAudioQueueItems(pl.items))
                            }
                        )
                    }
                }
            )
            if (includesLikedSongs || likedSongs.isNotEmpty()) {
                put("likedSongs", MusicRadioRepository.serializeAudioQueueItems(likedSongs))
            }
            if (likedSeeds.isNotEmpty()) {
                put("likedSeeds", JSONArray(likedSeeds))
            }
            if (dislikedArtists.isNotEmpty()) {
                put("dislikedArtists", JSONArray(dislikedArtists.toList()))
            }
            radioMood?.let { put("radioMood", it.name) }
        }
    }

    internal fun parseBackupJson(rawJson: String): MusicBackupPayload {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{")) {
            AppStrings.get(R.string.music_backup_invalid_format, "Invalid playlist backup file format.")
        }
        val root = JSONObject(trimmed)
        // Mendukung impor langsung dari Full Backup v2 (`suzu_full_backup`) maupun file khusus playlist
        val sourceObj = if (root.optString("format") == "suzu_full_backup") {
            root.optJSONObject("musicRadio")
                ?: throw IllegalArgumentException(
                    AppStrings.get(R.string.music_backup_empty_file, "No playlists or liked songs found in this backup file.")
                )
        } else {
            root
        }
        return parsePayloadFromJsonObject(sourceObj)
    }

    internal fun parsePayloadFromJsonObject(root: JSONObject): MusicBackupPayload {
        val playlistsArr = root.optJSONArray("savedPlaylists") ?: JSONArray()
        val playlists = mutableListOf<SavedMusicPlaylist>()
        for (i in 0 until playlistsArr.length()) {
            val pObj = playlistsArr.optJSONObject(i) ?: continue
            val pName = pObj.optString("name").trim()
            if (pName.isBlank()) continue
            val items = MusicRadioRepository.parseAudioQueueItems(pObj.optJSONArray("items"))
            if (items.isEmpty()) continue
            playlists.add(
                SavedMusicPlaylist(
                    id = pObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    name = pName,
                    createdAt = pObj.optLong("createdAt", System.currentTimeMillis()),
                    items = items,
                )
            )
        }

        // Juga dukung format tunggal `{ "playlist": { ... } }` jika suatu saat dibuat manual
        if (playlists.isEmpty() && root.has("playlist")) {
            val pObj = root.optJSONObject("playlist")
            if (pObj != null) {
                val pName = pObj.optString("name").trim()
                val items = MusicRadioRepository.parseAudioQueueItems(pObj.optJSONArray("items"))
                if (pName.isNotBlank() && items.isNotEmpty()) {
                    playlists.add(
                        SavedMusicPlaylist(
                            id = pObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            name = pName,
                            createdAt = pObj.optLong("createdAt", System.currentTimeMillis()),
                            items = items,
                        )
                    )
                }
            }
        }

        val likedSongs = MusicRadioRepository.parseAudioQueueItems(root.optJSONArray("likedSongs"))

        val likedSeeds = mutableListOf<String>()
        val seedsArr = root.optJSONArray("likedSeeds")
        if (seedsArr != null) {
            for (i in 0 until seedsArr.length()) {
                val s = seedsArr.optString(i).trim()
                if (s.isNotBlank()) likedSeeds.add(s)
            }
        }

        val dislikedArtists = linkedSetOf<String>()
        val dislikedArr = root.optJSONArray("dislikedArtists")
        if (dislikedArr != null) {
            for (i in 0 until dislikedArr.length()) {
                val a = dislikedArr.optString(i).trim()
                if (a.isNotBlank()) dislikedArtists.add(a)
            }
        }

        val moodName = root.optString("radioMood").trim()
        val radioMood = if (moodName.isNotBlank()) {
            RadioMood.entries.firstOrNull { it.name == moodName }
        } else null

        val hasLikedKey = root.has("likedSongs") || root.optBoolean("includesLikedSongs", false)
        val isSingle = root.optBoolean("isSinglePlaylistExport", false)

        return MusicBackupPayload(
            savedPlaylists = playlists,
            likedSongs = likedSongs,
            likedSeeds = likedSeeds,
            dislikedArtists = dislikedArtists,
            radioMood = radioMood,
            isSinglePlaylistExport = isSingle,
            includesLikedSongs = hasLikedKey,
        )
    }

    /**
     * Memverifikasi & mencocokkan ulang `localUri` untuk seluruh lagu di [payload]
     * terhadap riwayat unduhan lokal di perangkat tujuan.
     *
     * - URI lokal yang masih dapat diakses dipertahankan.
     * - URI lokal yang mati/kosong dicocokkan ulang ke [localHistory] (via URL, videoId, atau artis+judul).
     * - Jika tetap tidak ditemukan di perangkat, `localUri` dibersihkan menjadi `null`
     *   agar pemutar otomatis beralih ke streaming dari `sourceUrl`.
     */
    internal fun relinkPayloadLocalUris(
        payload: MusicBackupPayload,
        localHistory: List<DownloadHistoryEntity>,
        isUriReachable: (String) -> Boolean,
    ): Pair<MusicBackupPayload, Int> {
        val reachableCache = HashMap<String, Boolean>()
        fun checkReachable(uri: String): Boolean {
            return reachableCache.getOrPut(uri) { isUriReachable(uri) }
        }

        val validAudioHistory = localHistory.filter { entity ->
            entity.status == "COMPLETED" &&
                entity.mediaUri.isNotBlank() &&
                !entity.isVault &&
                checkReachable(entity.mediaUri)
        }

        var relinkedCount = 0

        fun relinkTrack(track: AudioQueueItem): AudioQueueItem {
            val currentLocal = track.localUri?.takeIf { it.isNotBlank() }
            if (currentLocal != null && checkReachable(currentLocal)) {
                return track
            }
            val matchedUri = findMatchingLocalUri(track, validAudioHistory)
            if (matchedUri != null) {
                relinkedCount++
                return track.copy(localUri = matchedUri)
            }
            // Bersihkan URI mati dari perangkat lama agar fallback bersih ke streaming sourceUrl
            return if (currentLocal != null) track.copy(localUri = null) else track
        }

        val relinkedPlaylists = payload.savedPlaylists.map { pl ->
            pl.copy(items = pl.items.map(::relinkTrack))
        }
        val relinkedLiked = payload.likedSongs.map(::relinkTrack)

        return payload.copy(
            savedPlaylists = relinkedPlaylists,
            likedSongs = relinkedLiked,
        ) to relinkedCount
    }

    private fun findMatchingLocalUri(
        track: AudioQueueItem,
        validHistory: List<DownloadHistoryEntity>,
    ): String? {
        if (validHistory.isEmpty()) return null
        val trackUrl = track.sourceUrl.trim()
        val trackVid = YouTubeScraper.extractVideoId(trackUrl)

        // 1. Cocokkan langsung lewat URL sumber atau YouTube videoId
        for (entity in validHistory) {
            val histUrl = entity.sourceUrl?.trim().orEmpty()
            if (histUrl.isNotBlank()) {
                if (trackUrl.isNotBlank() && histUrl.equals(trackUrl, ignoreCase = true)) {
                    return entity.mediaUri
                }
                if (trackVid != null && YouTubeScraper.extractVideoId(histUrl) == trackVid) {
                    return entity.mediaUri
                }
            }
        }

        // 2. Cocokkan lewat nama artis + judul ternormalisasi terhadap nama file lokal
        val (normArtist, normTitle) = SmartRadioEngine.normalizeForDedupe(track.artist, track.title)
        if (normTitle.length < 3) return null
        for (entity in validHistory) {
            val isAudioCandidate = entity.isAudioOnly || !entity.isVideo
            if (!isAudioCandidate) continue
            val stem = entity.fileName.substringBeforeLast('.')
            val parsed = SmartRadioEngine.parseSeedText(stem)
            val (histArtist, histTitle) = SmartRadioEngine.normalizeForDedupe(parsed.artist, parsed.title)
            if (histTitle.isNotBlank() && histTitle == normTitle) {
                if (normArtist.isBlank() || histArtist.isBlank() || histArtist == normArtist) {
                    return entity.mediaUri
                }
            }
            val flatName = SmartRadioEngine.normalizeText(stem).lowercase(Locale.ROOT)
            if (normArtist.isNotBlank() && flatName.contains(normArtist) && flatName.contains(normTitle)) {
                return entity.mediaUri
            }
        }
        return null
    }

    internal fun isAndroidUriReachable(context: Context, uriString: String): Boolean {
        if (uriString.isBlank()) return false
        return try {
            val parsed = Uri.parse(uriString)
            when (parsed.scheme?.lowercase(Locale.ROOT)) {
                "file" -> parsed.path?.let { File(it).exists() } == true
                "content" -> context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { true } ?: false
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun exportAllMusicToJson(
        context: Context,
        destinationUri: Uri,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            MusicRadioRepository.init(context)
            val playlists = MusicRadioRepository.savedPlaylists.value
            val liked = MusicRadioRepository.likedSongs.value
            val seeds = MusicRadioRepository.likedSeeds.value
            val disliked = MusicRadioRepository.dislikedArtists.value
            val mood = MusicRadioRepository.radioMood.value

            val json = buildBackupJson(
                playlists = playlists,
                likedSongs = liked,
                likedSeeds = seeds,
                dislikedArtists = disliked,
                radioMood = mood,
                isSinglePlaylistExport = false,
                includesLikedSongs = true,
            )
            writeJsonToUri(context, destinationUri, json.toString(2))
            Result.success(playlists.size + if (liked.isNotEmpty()) 1 else 0)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportSinglePlaylistToJson(
        context: Context,
        destinationUri: Uri,
        playlist: SavedMusicPlaylist,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val json = buildBackupJson(
                playlists = listOf(playlist),
                isSinglePlaylistExport = true,
                includesLikedSongs = false,
            )
            writeJsonToUri(context, destinationUri, json.toString(2))
            Result.success(playlist.items.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportLikedSongsToJson(
        context: Context,
        destinationUri: Uri,
        likedSongs: List<AudioQueueItem>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val json = buildBackupJson(
                playlists = emptyList(),
                likedSongs = likedSongs,
                isSinglePlaylistExport = false,
                includesLikedSongs = true,
            )
            writeJsonToUri(context, destinationUri, json.toString(2))
            Result.success(likedSongs.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun exportPlaylistToM3u8(
        context: Context,
        destinationUri: Uri,
        playlistName: String,
        items: List<AudioQueueItem>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val content = buildM3u8Content(playlistName, items)
            writeJsonToUri(context, destinationUri, content)
            Result.success(items.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Mendeteksi otomatis jenis berkas impor:
     * 1. JSON (`{...}`) -> `ParsedImportFile.Structured`
     * 2. Extended/Plain M3U (`.m3u`/`.m3u8` atau mengandung `#EXTM3U`/`#EXTINF`/`#PLAYLIST`) -> `ParsedImportFile.Structured`
     * 3. Daftar teks lagu (`.txt`, mis. `1. Artis - Judul` atau campuran URL) -> `ParsedImportFile.PlainTextTracklist`
     */
    internal fun classifyAndParseImportText(
        rawText: String,
        fileName: String? = null,
    ): ParsedImportFile {
        val trimmed = rawText.removePrefix("\uFEFF").trim()
        val fallbackName = fileName
            ?.substringBeforeLast('.')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Imported Playlist"

        if (trimmed.startsWith("{")) {
            val payload = parseBackupJson(trimmed)
            if (payload.isEmpty) {
                throw IllegalArgumentException(
                    AppStrings.get(R.string.music_backup_empty_file, "No playlists or liked songs found in this backup file.")
                )
            }
            return ParsedImportFile.Structured(payload)
        }

        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotBlank() }
        val hasM3uDirectives = lines.any {
            it.startsWith("#EXTM3U", ignoreCase = true) ||
                it.startsWith("#EXTINF:", ignoreCase = true) ||
                it.startsWith("#PLAYLIST:", ignoreCase = true)
        }
        val nonCommentLines = lines.filterNot { it.startsWith("#") }
        val allLinesAreUris = nonCommentLines.isNotEmpty() && nonCommentLines.all { line ->
            line.startsWith("http://", ignoreCase = true) ||
                line.startsWith("https://", ignoreCase = true) ||
                line.startsWith("content://", ignoreCase = true) ||
                line.startsWith("file://", ignoreCase = true)
        }

        if (hasM3uDirectives || ((ext == "m3u" || ext == "m3u8") && allLinesAreUris)) {
            val payload = parseM3u8Content(trimmed, fallbackPlaylistName = fallbackName)
            if (payload.isEmpty) {
                throw IllegalArgumentException(
                    AppStrings.get(R.string.music_backup_empty_file, "No playlists or liked songs found in this backup file.")
                )
            }
            return ParsedImportFile.Structured(payload)
        }

        // Bersihkan header dekoratif seperti "🎵 Nama Playlist (5)" jika berasal dari fitur Share Text
        val firstLine = lines.firstOrNull().orEmpty()
        val cleanedLines = if (firstLine.startsWith("🎵")) {
            lines.drop(1)
        } else {
            lines
        }
        val extractedHeaderName = if (firstLine.startsWith("🎵")) {
            firstLine.removePrefix("🎵").trim().replace(Regex("\\s*\\(\\d+\\)\\s*$"), "").trim()
                .takeIf { it.isNotBlank() }
        } else null
        val effectiveName = extractedHeaderName ?: fallbackName

        // Jika teks berasal dari Share Text (baris judul diikuti baris URL), ambil URL-nya saja agar tidak dobel
        val deduplicatedText = buildString {
            var i = 0
            while (i < cleanedLines.size) {
                val cur = cleanedLines[i]
                val next = cleanedLines.getOrNull(i + 1)
                val curIsUrl = cur.startsWith("http://", ignoreCase = true) || cur.startsWith("https://", ignoreCase = true)
                val nextIsUrl = next != null && (next.startsWith("http://", ignoreCase = true) || next.startsWith("https://", ignoreCase = true))
                if (!curIsUrl && nextIsUrl) {
                    appendLine(next)
                    i += 2
                } else {
                    appendLine(cur)
                    i += 1
                }
            }
        }.trim()

        val queries = SmartRadioEngine.parseBulkInput(deduplicatedText)
        if (queries.isEmpty()) {
            throw IllegalArgumentException(
                AppStrings.get(R.string.music_backup_empty_file, "No playlists or liked songs found in this backup file.")
            )
        }
        return ParsedImportFile.PlainTextTracklist(
            suggestedPlaylistName = effectiveName,
            rawText = deduplicatedText,
            queryCount = queries.size,
        )
    }

    suspend fun readAndClassifyImportUri(
        context: Context,
        sourceUri: Uri,
    ): Result<ParsedImportFile> = withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            } ?: return@withContext Result.failure(
                Exception(AppStrings.get(R.string.err_backup_open_input, "Failed to open InputStream from %s", sourceUri.toString()))
            )
            val fileName = resolveDisplayName(context, sourceUri)
            Result.success(classifyAndParseImportText(raw, fileName))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun readAndParseBackupUri(
        context: Context,
        sourceUri: Uri,
    ): Result<MusicBackupPayload> = withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            } ?: return@withContext Result.failure(
                Exception(AppStrings.get(R.string.err_backup_open_input, "Failed to open InputStream from %s", sourceUri.toString()))
            )
            val trimmed = raw.removePrefix("\uFEFF").trim()
            val payload = if (trimmed.startsWith("{")) {
                parseBackupJson(trimmed)
            } else {
                val fileName = resolveDisplayName(context, sourceUri)
                val fallbackName = fileName
                    ?.substringBeforeLast('.')
                    ?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Imported Playlist"
                parseM3u8Content(trimmed, fallbackPlaylistName = fallbackName)
            }
            if (payload.isEmpty) {
                return@withContext Result.failure(
                    IllegalArgumentException(
                        AppStrings.get(R.string.music_backup_empty_file, "No playlists or liked songs found in this backup file.")
                    )
                )
            }
            Result.success(payload)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        } ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    suspend fun applyImportedPayload(
        context: Context,
        payload: MusicBackupPayload,
        mergeExisting: Boolean,
        localHistoryOverride: List<DownloadHistoryEntity>? = null,
    ): Result<MusicImportSummary> = withContext(Dispatchers.IO) {
        try {
            val appContext = context.applicationContext
            MusicRadioRepository.init(appContext)
            val localHistory = localHistoryOverride ?: try {
                AppDatabase.getInstance(appContext).downloadHistoryDao().getAllHistoryList()
            } catch (_: Exception) {
                emptyList()
            }

            val (relinkedPayload, relinkedCount) = relinkPayloadLocalUris(
                payload = payload,
                localHistory = localHistory,
                isUriReachable = { uriStr -> isAndroidUriReachable(appContext, uriStr) },
            )

            val stats = MusicRadioRepository.importMusicData(
                incomingPlaylists = relinkedPayload.savedPlaylists,
                incomingLikedSongs = relinkedPayload.likedSongs,
                incomingLikedSeeds = relinkedPayload.likedSeeds,
                incomingDislikedArtists = relinkedPayload.dislikedArtists,
                incomingRadioMood = relinkedPayload.radioMood,
                mergeExisting = mergeExisting,
                replaceLikedSongsWhenNotMerging = relinkedPayload.includesLikedSongs,
            )

            Result.success(
                MusicImportSummary(
                    playlistsImported = stats.playlistsImported,
                    tracksAdded = stats.tracksAdded,
                    likedSongsAdded = stats.likedSongsAdded,
                    relinkedLocalTracks = relinkedCount,
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun writeJsonToUri(context: Context, destinationUri: Uri, content: String) {
        context.contentResolver.openOutputStream(destinationUri)?.use { outputStream ->
            OutputStreamWriter(outputStream, Charsets.UTF_8).use { writer ->
                writer.write(content)
                writer.flush()
            }
        } ?: throw Exception(
            AppStrings.get(R.string.err_backup_open_output, "Failed to open OutputStream for %s", destinationUri.toString())
        )
    }

    /**
     * Memilih snapshot auto-backup terbaru & valid dari daftar pasangan `(locationLabel, rawJson)`.
     * Mengabaikan file korup atau backup kosong.
     */
    internal fun selectLatestAutoBackupCandidate(
        candidates: List<Pair<String, String>>,
    ): AutoBackupSnapshot? {
        var best: AutoBackupSnapshot? = null
        for ((location, raw) in candidates) {
            val trimmed = raw.removePrefix("\uFEFF").trim()
            if (!trimmed.startsWith("{")) continue
            try {
                val root = JSONObject(trimmed)
                val payload = parseBackupJson(trimmed)
                if (payload.savedPlaylists.isEmpty() && payload.likedSongs.isEmpty()) continue
                val exportedAt = root.optLong("exportedAt", 0L)
                if (best == null || exportedAt >= best.exportedAtMs) {
                    best = AutoBackupSnapshot(
                        payload = payload,
                        exportedAtMs = exportedAt,
                        locationLabel = location,
                    )
                }
            } catch (_: Exception) {
            }
        }
        return best
    }

    /**
     * Menjadwalkan pembaruan snapshot auto-backup dengan debounce 400ms di background
     * agar drag-reorder atau perubahan beruntun hanya menulis 1 kali ke penyimpanan publik.
     */
    fun scheduleAutoBackup(context: Context) {
        val appContext = context.applicationContext ?: return
        if (!UserPreferencesRepository.isMusicPlaylistAutoBackupEnabledSync(appContext)) return
        pendingAutoBackupJob?.cancel()
        pendingAutoBackupJob = autoBackupScope.launch {
            delay(400L)
            writeAutoBackupSnapshotNow(appContext)
        }
    }

    /**
     * Menulis snapshot auto-backup playlist & lagu disukai ke penyimpanan publik
     * (`Download/SuzuDownloader/suzu_music_playlists_auto.json`) dan folder SAF kustom jika aktif.
     * Tidak pernah menimpa snapshot jika koleksi musik kosong.
     */
    suspend fun writeAutoBackupSnapshotNow(context: Context): Result<AutoBackupSnapshot> = withContext(Dispatchers.IO) {
        try {
            val appContext = context.applicationContext
            MusicRadioRepository.init(appContext)
            val playlists = MusicRadioRepository.savedPlaylists.value
            val liked = MusicRadioRepository.likedSongs.value
            if (playlists.isEmpty() && liked.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        AppStrings.get(R.string.music_backup_export_empty, "No playlists or liked songs to export")
                    )
                )
            }

            val exportedAt = System.currentTimeMillis()
            val jsonObj = buildBackupJson(
                playlists = playlists,
                likedSongs = liked,
                likedSeeds = MusicRadioRepository.likedSeeds.value,
                dislikedArtists = MusicRadioRepository.dislikedArtists.value,
                radioMood = MusicRadioRepository.radioMood.value,
                isSinglePlaylistExport = false,
                includesLikedSongs = true,
                exportedAt = exportedAt,
            )
            val jsonText = jsonObj.toString(2)

            var writtenLocation: String? = null

            // 1. Jika folder kustom SAF aktif, tulis juga snapshot ke sana
            val customSafTree = UserPreferencesRepository.getCustomDownloadFolderUriSync(appContext)
            if (!customSafTree.isNullOrBlank()) {
                if (writeAutoBackupToSaf(appContext, customSafTree, jsonText)) {
                    writtenLocation = "SAF/$AUTO_BACKUP_FILE_NAME"
                }
            }

            // 2. Tulis ke penyimpanan publik Download/SuzuDownloader:
            //    - Jika izin All Files Access aktif di Android 11+, tulis langsung ke file kanonik agar tidak
            //      menumpuk salinan `(1).json`, `(2).json` akibat perbedaan UID MediaStore pasca install ulang.
            //    - Jika belum aktif di Android 10+, gunakan MediaStore.Downloads.
            val publicWritten = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && StoragePermissionHelper.hasAllFilesAccess()) {
                writeAutoBackupToLegacyPublic(jsonText) || writeAutoBackupToMediaStoreDownloads(appContext, jsonText)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                writeAutoBackupToMediaStoreDownloads(appContext, jsonText)
            } else {
                writeAutoBackupToLegacyPublic(jsonText)
            }
            if (publicWritten && writtenLocation == null) {
                writtenLocation = "$AUTO_BACKUP_RELATIVE_SUBDIR/$AUTO_BACKUP_FILE_NAME"
            }

            val finalLocation = writtenLocation
                ?: return@withContext Result.failure(
                    Exception(AppStrings.get(R.string.music_auto_backup_write_failed, "Failed to write auto-backup snapshot"))
                )

            UserPreferencesRepository.saveMusicPlaylistAutoBackupTsSync(appContext, exportedAt)
            val payload = parsePayloadFromJsonObject(jsonObj)
            Result.success(AutoBackupSnapshot(payload = payload, exportedAtMs = exportedAt, locationLabel = finalLocation))
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis auto-backup playlist: ${e.message}")
            Result.failure(e)
        }
    }

    internal fun matchesAutoBackupFileName(fileName: String): Boolean {
        val clean = fileName.trim()
        return clean.startsWith("suzu_music_playlists_auto", ignoreCase = true) &&
            clean.endsWith(".json", ignoreCase = true)
    }

    internal fun shouldAutoRestoreOnStartup(
        autoRestoreEnabled: Boolean,
        alreadyAttempted: Boolean,
        explicitlyCleared: Boolean,
        localPlaylistsEmpty: Boolean,
        localLikedEmpty: Boolean,
        lastAutoBackupTs: Long,
    ): Boolean {
        if (!autoRestoreEnabled) return false
        if (alreadyAttempted) return false
        if (explicitlyCleared) return false
        if (!localPlaylistsEmpty || !localLikedEmpty) return false
        if (lastAutoBackupTs > 0L) return false
        return true
    }

    /**
     * Memulihkan otomatis koleksi playlist & lagu disukai dari snapshot auto-backup
     * hanya pada instalasi bersih (koleksi musik masih kosong dan belum pernah dihapus sengaja)
     * ketika opsi Auto-Restore aktif.
     * Aman dipanggil ulang setelah pengguna memberi izin storage / All Files Access / folder SAF.
     */
    suspend fun autoRestoreOnFreshInstallIfEnabled(context: Context): MusicImportSummary? = withContext(Dispatchers.IO) {
        autoRestoreMutex.withLock {
            val appContext = context.applicationContext
            MusicRadioRepository.init(appContext)
            val shouldRun = shouldAutoRestoreOnStartup(
                autoRestoreEnabled = UserPreferencesRepository.isMusicPlaylistAutoRestoreEnabledSync(appContext),
                alreadyAttempted = UserPreferencesRepository.isMusicPlaylistAutoRestoreDoneSync(appContext),
                explicitlyCleared = UserPreferencesRepository.isMusicCollectionExplicitlyClearedSync(appContext),
                localPlaylistsEmpty = MusicRadioRepository.savedPlaylists.value.isEmpty(),
                localLikedEmpty = MusicRadioRepository.likedSongs.value.isEmpty(),
                lastAutoBackupTs = UserPreferencesRepository.getMusicPlaylistAutoBackupTsSync(appContext),
            )
            if (!shouldRun) return@withLock null

            val snap = findLatestAutoBackupSnapshot(appContext) ?: return@withLock null
            if (snap.payload.savedPlaylists.isEmpty() && snap.payload.likedSongs.isEmpty()) {
                return@withLock null
            }

            val res = applyImportedPayload(
                context = appContext,
                payload = snap.payload,
                mergeExisting = true,
            )
            val summary = res.getOrNull()
            if (summary != null) {
                UserPreferencesRepository.markMusicPlaylistAutoRestoreDoneSync(appContext, true)
                Log.i(
                    TAG,
                    "Auto-restore playlist berhasil: ${summary.playlistsImported} playlist, ${summary.likedSongsAdded} lagu disukai",
                )
            }
            summary
        }
    }

    /**
     * Memindai penyimpanan publik (`Download/SuzuDownloader`) dan folder SAF kustom untuk menemukan
     * snapshot auto-backup playlist musik terbaru yang masih tersimpan (aman pasca uninstall-reinstall).
     */
    suspend fun findLatestAutoBackupSnapshot(context: Context): AutoBackupSnapshot? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val candidates = mutableListOf<Pair<String, String>>()

        // 1. Folder SAF kustom pengguna (jika dikonfigurasi)
        val customSafTree = UserPreferencesRepository.getCustomDownloadFolderUriSync(appContext)
        if (!customSafTree.isNullOrBlank()) {
            readAutoBackupFromSaf(appContext, customSafTree)?.let { raw ->
                candidates.add("SAF/$AUTO_BACKUP_FILE_NAME" to raw)
            }
        }

        // 2. MediaStore.Downloads (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            readAutoBackupsFromMediaStoreDownloads(appContext).forEach { raw ->
                candidates.add("$AUTO_BACKUP_RELATIVE_SUBDIR/$AUTO_BACKUP_FILE_NAME" to raw)
            }
        }

        // 3. Akses file langsung Download/SuzuDownloader (Android 8–9, atau Android 11+ dengan All Files Access)
        //    Memindai semua varian `suzu_music_playlists_auto*.json` termasuk `(1).json`, `(2).json` agar selalu
        //    memilih snapshot dengan `exportedAt` paling baru.
        readAutoBackupsFromLegacyPublic().forEach { (fileName, raw) ->
            candidates.add("$AUTO_BACKUP_RELATIVE_SUBDIR/$fileName" to raw)
        }

        selectLatestAutoBackupCandidate(candidates)
    }

    private fun writeAutoBackupToSaf(context: Context, treeUriString: String, jsonText: String): Boolean {
        return try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var existingFileUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        if (cursor.getString(nameCol).equals(AUTO_BACKUP_FILE_NAME, ignoreCase = true)) {
                            existingFileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idCol))
                            break
                        }
                    }
                }
            }

            val targetUri = existingFileUri ?: run {
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                DocumentsContract.createDocument(resolver, parentDocUri, "application/json", AUTO_BACKUP_FILE_NAME)
            } ?: return false

            resolver.openOutputStream(targetUri, "wt")?.use { out ->
                OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                    writer.write(jsonText)
                    writer.flush()
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis auto-backup playlist ke SAF: ${e.message}")
            false
        }
    }

    private fun readAutoBackupFromSaf(context: Context, treeUriString: String): String? {
        return try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var targetUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        if (cursor.getString(nameCol).equals(AUTO_BACKUP_FILE_NAME, ignoreCase = true)) {
                            targetUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(idCol))
                            break
                        }
                    }
                }
            }

            targetUri?.let { uri ->
                resolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeAutoBackupToMediaStoreDownloads(context: Context, jsonText: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

            var targetUri = ownedAutoBackupMediaUri
            if (targetUri == null) {
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                val args = arrayOf("%$AUTO_BACKUP_RELATIVE_SUBDIR%", "suzu_music_playlists_auto%.json")
                resolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID),
                    selection,
                    args,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                        if (idCol != -1) {
                            targetUri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                        }
                    }
                }
            }

            if (targetUri != null) {
                try {
                    resolver.openOutputStream(targetUri!!, "wt")?.use { out ->
                        OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                            writer.write(jsonText)
                            writer.flush()
                        }
                    }
                    ownedAutoBackupMediaUri = targetUri
                    return true
                } catch (_: Exception) {
                    // File lama dimiliki UID instalasi sebelumnya -> buat entri baru milik app sekarang
                    ownedAutoBackupMediaUri = null
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, AUTO_BACKUP_FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, AUTO_BACKUP_RELATIVE_SUBDIR)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(collection, values) ?: return false
            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                        writer.write(jsonText)
                        writer.flush()
                    }
                }
                resolver.update(
                    insertedUri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
                ownedAutoBackupMediaUri = insertedUri
                true
            } catch (_: Exception) {
                try {
                    resolver.delete(insertedUri, null, null)
                } catch (_: Exception) {
                }
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis auto-backup playlist ke MediaStore.Downloads: ${e.message}")
            false
        }
    }

    private fun readAutoBackupsFromMediaStoreDownloads(context: Context): List<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val results = mutableListOf<String>()
        try {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$AUTO_BACKUP_RELATIVE_SUBDIR%", "suzu_music_playlists_auto%.json")
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                selection,
                args,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                while (cursor.moveToNext()) {
                    if (idCol == -1) continue
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                    try {
                        resolver.openInputStream(uri)?.use { input ->
                            val text = input.bufferedReader(Charsets.UTF_8).readText()
                            if (text.isNotBlank()) {
                                results.add(text)
                                if (ownedAutoBackupMediaUri == null) {
                                    ownedAutoBackupMediaUri = uri
                                }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
        return results
    }

    @Suppress("DEPRECATION")
    private fun writeAutoBackupToLegacyPublic(jsonText: String): Boolean {
        return try {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SuzuDownloader",
            )
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, AUTO_BACKUP_FILE_NAME)
            val tmp = File(dir, "$AUTO_BACKUP_FILE_NAME.tmp")
            tmp.writeText(jsonText, Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun readAutoBackupsFromLegacyPublic(): List<Pair<String, String>> {
        val results = mutableListOf<Pair<String, String>>()
        try {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "SuzuDownloader",
            )
            if (!dir.exists() || !dir.isDirectory) return emptyList()
            val files = dir.listFiles() ?: arrayOf(File(dir, AUTO_BACKUP_FILE_NAME))
            for (file in files) {
                if (!file.isFile || !matchesAutoBackupFileName(file.name)) continue
                try {
                    if (file.canRead() && file.length() > 0L) {
                        val content = file.readText(Charsets.UTF_8)
                        if (content.isNotBlank()) {
                            results.add(file.name to content)
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
        return results
    }
}
