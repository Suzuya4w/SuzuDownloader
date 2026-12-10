package com.suzu.downloader.data.backup

import android.content.Context
import android.net.Uri
import com.suzu.downloader.R
import com.suzu.downloader.data.local.AppDatabase
import com.suzu.downloader.data.local.entity.DownloadHistoryEntity
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.data.repository.MusicRadioRepository
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.YouTubeScraper
import com.suzu.downloader.ui.util.AppStrings
import kotlinx.coroutines.Dispatchers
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

    fun buildSuggestedFileName(singlePlaylistName: String? = null, isLikedOnly: Boolean = false): String {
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
        return "${prefix}_${stamp}.json"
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
            val payload = parseBackupJson(raw)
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
}
