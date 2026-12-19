package com.suzu.downloader.data.repository

import android.content.Context
import android.util.Log
import com.suzu.downloader.data.backup.MusicPlaylistBackupManager
import com.suzu.downloader.data.preferences.UserPreferencesRepository
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.LinkedLocalMusicFolder
import com.suzu.downloader.data.model.MusicArtistLink
import com.suzu.downloader.data.model.RadioMood
import com.suzu.downloader.data.model.SavedMusicPlaylist
import com.suzu.downloader.music.SmartRadioEngine
import com.suzu.downloader.scraper.YouTubeScraper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

/**
 * Penyimpanan persisten untuk preferensi selera musik & playlist lokal di `filesDir/suzu_music_radio.json`:
 * - `dislikedArtists`: daftar artis yang diblokir pengguna (sinyal negatif Smart Radio).
 * - `likedSeeds`: lagu-lagu yang pernah disukai / sering diputar sebagai acuan multi-seed.
 * - `savedPlaylists`: playlist tersimpan hasil racikan Smart Radio atau Bulk Import.
 */
object MusicRadioRepository {

    private const val TAG = "MusicRadioRepo"
    private const val STORAGE_FILE = "suzu_music_radio.json"

    private var appContext: Context? = null

    private val _dislikedArtists = MutableStateFlow<Set<String>>(emptySet())
    val dislikedArtists: StateFlow<Set<String>> = _dislikedArtists.asStateFlow()

    private val _likedSeeds = MutableStateFlow<List<String>>(emptyList())
    val likedSeeds: StateFlow<List<String>> = _likedSeeds.asStateFlow()

    private val _savedPlaylists = MutableStateFlow<List<SavedMusicPlaylist>>(emptyList())
    val savedPlaylists: StateFlow<List<SavedMusicPlaylist>> = _savedPlaylists.asStateFlow()

    private val _likedSongs = MutableStateFlow<List<AudioQueueItem>>(emptyList())
    val likedSongs: StateFlow<List<AudioQueueItem>> = _likedSongs.asStateFlow()

    private val _linkedLocalFolders = MutableStateFlow<List<LinkedLocalMusicFolder>>(emptyList())
    val linkedLocalFolders: StateFlow<List<LinkedLocalMusicFolder>> = _linkedLocalFolders.asStateFlow()

    private val _radioMood = MutableStateFlow(RadioMood.NORMAL)
    val radioMood: StateFlow<RadioMood> = _radioMood.asStateFlow()

    // Sinyal implisit sesi aktif (in-memory): artis yang sering di-skip cepat (< 20 dtk)
    // vs artis yang diputar penuh/berulang agar Smart Radio langsung beradaptasi.
    private val _sessionSkippedArtists = MutableStateFlow<Set<String>>(emptySet())
    val sessionSkippedArtists: StateFlow<Set<String>> = _sessionSkippedArtists.asStateFlow()

    private val _sessionCompletedArtists = MutableStateFlow<Set<String>>(emptySet())
    val sessionCompletedArtists: StateFlow<Set<String>> = _sessionCompletedArtists.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            loadFromDisk()
        }
    }

    @Synchronized
    fun reloadFromDisk(context: Context? = null) {
        if (context != null) {
            appContext = context.applicationContext
        }
        loadFromDisk()
    }

    private fun getStorageFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, STORAGE_FILE)
    }

    @Synchronized
    fun hasLocalStorageFile(): Boolean {
        val file = getStorageFile() ?: return false
        return file.exists() && file.length() > 0L
    }

    @Synchronized
    private fun loadFromDisk() {
        val file = getStorageFile() ?: return
        if (!file.exists() || file.length() == 0L) return
        try {
            val root = JSONObject(file.readText(Charsets.UTF_8))

            val dislikedArr = root.optJSONArray("dislikedArtists") ?: JSONArray()
            val disliked = linkedSetOf<String>()
            for (i in 0 until dislikedArr.length()) {
                val a = dislikedArr.optString(i).trim()
                if (a.isNotBlank()) disliked.add(a)
            }
            _dislikedArtists.value = disliked

            val likedArr = root.optJSONArray("likedSeeds") ?: JSONArray()
            val liked = mutableListOf<String>()
            for (i in 0 until likedArr.length()) {
                val s = likedArr.optString(i).trim()
                if (s.isNotBlank()) liked.add(s)
            }
            _likedSeeds.value = liked

            val playlistsArr = root.optJSONArray("savedPlaylists") ?: JSONArray()
            val playlists = mutableListOf<SavedMusicPlaylist>()
            for (i in 0 until playlistsArr.length()) {
                val pObj = playlistsArr.optJSONObject(i) ?: continue
                val pName = pObj.optString("name").trim()
                if (pName.isBlank()) continue
                val items = parseAudioQueueItems(pObj.optJSONArray("items"))
                playlists.add(
                    SavedMusicPlaylist(
                        id = pObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                        name = pName,
                        createdAt = pObj.optLong("createdAt", System.currentTimeMillis()),
                        items = items,
                    )
                )
            }
            _savedPlaylists.value = playlists

            _likedSongs.value = parseAudioQueueItems(root.optJSONArray("likedSongs"))

            val foldersArr = root.optJSONArray("linkedLocalFolders")
            if (foldersArr != null) {
                val folders = mutableListOf<LinkedLocalMusicFolder>()
                for (i in 0 until foldersArr.length()) {
                    val fObj = foldersArr.optJSONObject(i) ?: continue
                    val treeUri = fObj.optString("treeUri").trim()
                    val name = fObj.optString("displayName").trim()
                    if (treeUri.isBlank() || name.isBlank()) continue
                    folders.add(
                        LinkedLocalMusicFolder(
                            id = fObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                            treeUri = treeUri,
                            displayName = name,
                            trackCount = fObj.optInt("trackCount", 0).coerceAtLeast(0),
                            addedAt = fObj.optLong("addedAt", System.currentTimeMillis()),
                            lastSyncedAt = fObj.optLong("lastSyncedAt", System.currentTimeMillis()),
                        )
                    )
                }
                _linkedLocalFolders.value = folders
            } else {
                _linkedLocalFolders.value = emptyList()
            }

            val savedMoodName = root.optString("radioMood").trim()
            if (savedMoodName.isNotBlank()) {
                _radioMood.value = RadioMood.entries.firstOrNull { it.name == savedMoodName } ?: RadioMood.NORMAL
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat data Smart Radio: ${e.message}")
        }
    }

    internal fun parseAudioQueueItems(itemsArr: JSONArray?): List<AudioQueueItem> {
        if (itemsArr == null) return emptyList()
        val items = mutableListOf<AudioQueueItem>()
        for (j in 0 until itemsArr.length()) {
            val tObj = itemsArr.optJSONObject(j) ?: continue
            val title = tObj.optString("title").trim()
            val sourceUrl = tObj.optString("sourceUrl").trim()
            if (title.isBlank() || sourceUrl.isBlank()) continue
            val linksArr = tObj.optJSONArray("artistLinks")
            val links = if (linksArr != null) {
                (0 until linksArr.length()).mapNotNull { k ->
                    val lObj = linksArr.optJSONObject(k) ?: return@mapNotNull null
                    val lName = lObj.optString("name").trim()
                    if (lName.isBlank()) null else MusicArtistLink(
                        name = lName,
                        browseId = lObj.optString("browseId").takeIf { it.isNotBlank() },
                    )
                }
            } else emptyList()
            items.add(
                AudioQueueItem(
                    id = tObj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    title = title,
                    artist = tObj.optString("artist"),
                    sourceUrl = sourceUrl,
                    localUri = tObj.optString("localUri").takeIf { it.isNotBlank() },
                    durationSec = if (tObj.has("durationSec")) tObj.optInt("durationSec") else null,
                    thumbnailUrl = tObj.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                    reasonLabel = tObj.optString("reasonLabel"),
                    album = tObj.optString("album"),
                    albumBrowseId = tObj.optString("albumBrowseId").takeIf { it.isNotBlank() },
                    artistLinks = links,
                )
            )
        }
        return items
    }

    internal fun serializeAudioQueueItems(items: List<AudioQueueItem>): JSONArray {
        return JSONArray().apply {
            items.forEach { item ->
                put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("title", item.title)
                        put("artist", item.artist)
                        put("sourceUrl", item.sourceUrl)
                        item.localUri?.let { put("localUri", it) }
                        item.durationSec?.let { put("durationSec", it) }
                        item.thumbnailUrl?.let { put("thumbnailUrl", it) }
                        put("reasonLabel", item.reasonLabel)
                        if (item.album.isNotBlank()) put("album", item.album)
                        item.albumBrowseId?.let { put("albumBrowseId", it) }
                        if (item.artistLinks.isNotEmpty()) {
                            put(
                                "artistLinks",
                                JSONArray().apply {
                                    item.artistLinks.forEach { link ->
                                        put(
                                            JSONObject().apply {
                                                put("name", link.name)
                                                link.browseId?.let { put("browseId", it) }
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    }
                )
            }
        }
    }

    @Synchronized
    private fun saveToDisk() {
        val file = getStorageFile() ?: return
        try {
            val root = JSONObject().apply {
                put("dislikedArtists", JSONArray(_dislikedArtists.value.toList()))
                put("likedSeeds", JSONArray(_likedSeeds.value))
                put("radioMood", _radioMood.value.name)
                put("likedSongs", serializeAudioQueueItems(_likedSongs.value))
                put(
                    "savedPlaylists",
                    JSONArray().apply {
                        _savedPlaylists.value.forEach { pl ->
                            put(
                                JSONObject().apply {
                                    put("id", pl.id)
                                    put("name", pl.name)
                                    put("createdAt", pl.createdAt)
                                    put("items", serializeAudioQueueItems(pl.items))
                                }
                            )
                        }
                    }
                )
                put(
                    "linkedLocalFolders",
                    JSONArray().apply {
                        _linkedLocalFolders.value.forEach { folder ->
                            put(
                                JSONObject().apply {
                                    put("id", folder.id)
                                    put("treeUri", folder.treeUri)
                                    put("displayName", folder.displayName)
                                    put("trackCount", folder.trackCount)
                                    put("addedAt", folder.addedAt)
                                    put("lastSyncedAt", folder.lastSyncedAt)
                                }
                            )
                        }
                    }
                )
            }

            val tmpFile = File(file.parentFile, "$STORAGE_FILE.tmp")
            FileOutputStream(tmpFile).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(root.toString(2))
                    writer.flush()
                }
            }
            if (tmpFile.exists()) {
                if (file.exists()) file.delete()
                tmpFile.renameTo(file)
            }
            val ctx = appContext
            if (ctx != null && (_savedPlaylists.value.isNotEmpty() || _likedSongs.value.isNotEmpty())) {
                MusicPlaylistBackupManager.scheduleAutoBackup(ctx)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menyimpan data Smart Radio: ${e.message}")
        }
    }

    @Synchronized
    fun blockArtist(artist: String) {
        val clean = artist.trim()
        if (clean.isBlank()) return
        if (_dislikedArtists.value.any { it.equals(clean, ignoreCase = true) }) return
        _dislikedArtists.value = _dislikedArtists.value + clean
        saveToDisk()
    }

    @Synchronized
    fun unblockArtist(artist: String) {
        val updated = _dislikedArtists.value.filterNot { it.equals(artist, ignoreCase = true) }.toSet()
        if (updated.size != _dislikedArtists.value.size) {
            _dislikedArtists.value = updated
            saveToDisk()
        }
    }

    @Synchronized
    fun recordLikedSeed(seedText: String, persist: Boolean = true) {
        val clean = seedText.trim()
        if (clean.isBlank()) return
        val withoutDup = _likedSeeds.value.filterNot { it.equals(clean, ignoreCase = true) }
        _likedSeeds.value = (listOf(clean) + withoutDup).take(30)
        if (persist) saveToDisk()
    }

    @Synchronized
    fun savePlaylist(name: String, items: List<AudioQueueItem>): SavedMusicPlaylist? {
        val cleanName = name.trim()
        if (cleanName.isBlank() || items.isEmpty()) return null
        val playlist = SavedMusicPlaylist(
            name = cleanName,
            items = items,
        )
        _savedPlaylists.value = listOf(playlist) + _savedPlaylists.value
        appContext?.let { UserPreferencesRepository.setMusicCollectionExplicitlyClearedSync(it, false) }
        saveToDisk()
        return playlist
    }

    @Synchronized
    fun setRadioMood(mood: RadioMood) {
        if (_radioMood.value == mood) return
        _radioMood.value = mood
        saveToDisk()
    }

    @Synchronized
    fun recordQuickSkip(artist: String) {
        val key = SmartRadioEngine.primaryArtistKey(artist)
        if (key.isBlank()) return
        _sessionSkippedArtists.value = (_sessionSkippedArtists.value + key).toList().takeLast(12).toSet()
        _sessionCompletedArtists.value = _sessionCompletedArtists.value - key
    }

    @Synchronized
    fun recordFullPlay(artist: String) {
        val key = SmartRadioEngine.primaryArtistKey(artist)
        if (key.isBlank()) return
        _sessionCompletedArtists.value = (_sessionCompletedArtists.value + key).toList().takeLast(15).toSet()
        _sessionSkippedArtists.value = _sessionSkippedArtists.value - key
    }

    @Synchronized
    fun clearSessionSignals() {
        _sessionSkippedArtists.value = emptySet()
        _sessionCompletedArtists.value = emptySet()
    }

    fun getLikedArtistKeys(): Set<String> {
        val fromSeeds = _likedSeeds.value.mapNotNull { seedText ->
            val parsed = SmartRadioEngine.parseSeedText(seedText)
            SmartRadioEngine.primaryArtistKey(parsed.artist).takeIf { it.isNotBlank() }
        }
        val fromLikedSongs = _likedSongs.value.mapNotNull { track ->
            SmartRadioEngine.primaryArtistKey(track.artist).takeIf { it.isNotBlank() }
        }
        return (fromSeeds + fromLikedSongs).toSet()
    }

    internal fun isSameTrack(a: AudioQueueItem, sourceUrl: String, artist: String, title: String): Boolean {
        if (sourceUrl.isNotBlank() && a.sourceUrl.equals(sourceUrl, ignoreCase = true)) return true
        val vidA = YouTubeScraper.extractVideoId(a.sourceUrl)
        val vidB = YouTubeScraper.extractVideoId(sourceUrl)
        if (vidA != null && vidB != null && vidA == vidB) return true
        val keyA = SmartRadioEngine.normalizeForDedupe(a.artist, a.title)
        val keyB = SmartRadioEngine.normalizeForDedupe(artist, title)
        return keyA.first.isNotBlank() && keyA.second.isNotBlank() && keyA == keyB
    }

    fun isTrackLiked(sourceUrl: String, artist: String, title: String): Boolean {
        return _likedSongs.value.any { isSameTrack(it, sourceUrl, artist, title) }
    }

    fun isTrackLiked(item: AudioQueueItem): Boolean = isTrackLiked(item.sourceUrl, item.artist, item.title)

    /**
     * Toggle status Disukai pada 1 lagu. Mengembalikan `true` jika kini disukai, `false` jika batal disukai.
     */
    @Synchronized
    fun toggleLikeTrack(item: AudioQueueItem): Boolean {
        val existingIdx = _likedSongs.value.indexOfFirst {
            isSameTrack(it, item.sourceUrl, item.artist, item.title)
        }
        return if (existingIdx >= 0) {
            _likedSongs.value = _likedSongs.value.toMutableList().apply { removeAt(existingIdx) }
            if (_likedSongs.value.isEmpty() && _savedPlaylists.value.isEmpty()) {
                appContext?.let { UserPreferencesRepository.setMusicCollectionExplicitlyClearedSync(it, true) }
            }
            saveToDisk()
            false
        } else {
            val cleanItem = item.copy(id = java.util.UUID.randomUUID().toString())
            _likedSongs.value = listOf(cleanItem) + _likedSongs.value
            recordLikedSeed(item.displayTitle, persist = false)
            recordFullPlay(item.artist)
            appContext?.let { UserPreferencesRepository.setMusicCollectionExplicitlyClearedSync(it, false) }
            saveToDisk()
            true
        }
    }

    fun isTrackInPlaylist(playlistId: String, item: AudioQueueItem): Boolean {
        val pl = _savedPlaylists.value.firstOrNull { it.id == playlistId } ?: return false
        return pl.items.any { isSameTrack(it, item.sourceUrl, item.artist, item.title) }
    }

    @Synchronized
    fun addTrackToPlaylist(playlistId: String, item: AudioQueueItem): Boolean {
        var added = false
        val updated = _savedPlaylists.value.map { pl ->
            if (pl.id != playlistId) {
                pl
            } else if (pl.items.any { isSameTrack(it, item.sourceUrl, item.artist, item.title) }) {
                pl
            } else {
                added = true
                val copyItem = item.copy(id = java.util.UUID.randomUUID().toString())
                pl.copy(items = pl.items + copyItem)
            }
        }
        if (added) {
            _savedPlaylists.value = updated
            saveToDisk()
        }
        return added
    }

    @Synchronized
    fun removeTrackFromPlaylist(playlistId: String, trackId: String): Boolean {
        var removed = false
        val updated = _savedPlaylists.value.map { pl ->
            if (pl.id != playlistId) {
                pl
            } else {
                val filtered = pl.items.filterNot { it.id == trackId }
                if (filtered.size != pl.items.size) {
                    removed = true
                    pl.copy(items = filtered)
                } else {
                    pl
                }
            }
        }
        if (removed) {
            _savedPlaylists.value = updated
            saveToDisk()
        }
        return removed
    }

    @Synchronized
    fun renamePlaylist(playlistId: String, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isBlank()) return false
        var changed = false
        val updated = _savedPlaylists.value.map { pl ->
            if (pl.id == playlistId && pl.name != clean) {
                changed = true
                pl.copy(name = clean)
            } else {
                pl
            }
        }
        if (changed) {
            _savedPlaylists.value = updated
            saveToDisk()
        }
        return changed
    }

    @Synchronized
    fun createPlaylistWithTrack(name: String, item: AudioQueueItem): SavedMusicPlaylist? {
        val copyItem = item.copy(id = java.util.UUID.randomUUID().toString())
        return savePlaylist(name, listOf(copyItem))
    }

    @Synchronized
    fun deletePlaylist(playlistId: String) {
        val updated = _savedPlaylists.value.filterNot { it.id == playlistId }
        if (updated.size != _savedPlaylists.value.size) {
            _savedPlaylists.value = updated
            if (_likedSongs.value.isEmpty() && _savedPlaylists.value.isEmpty()) {
                appContext?.let { UserPreferencesRepository.setMusicCollectionExplicitlyClearedSync(it, true) }
            }
            saveToDisk()
        }
    }

    @Synchronized
    fun moveSavedPlaylist(fromIndex: Int, toIndex: Int, persist: Boolean = true): Boolean {
        val current = _savedPlaylists.value
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return false
        }
        val mutable = current.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        _savedPlaylists.value = mutable
        if (persist) saveToDisk()
        return true
    }

    @Synchronized
    fun moveTrackInPlaylist(
        playlistId: String,
        fromIndex: Int,
        toIndex: Int,
        persist: Boolean = true,
    ): Boolean {
        if (fromIndex == toIndex) return false
        var changed = false
        val updated = _savedPlaylists.value.map { pl ->
            if (pl.id != playlistId) {
                pl
            } else if (fromIndex !in pl.items.indices || toIndex !in pl.items.indices) {
                pl
            } else {
                changed = true
                val mutable = pl.items.toMutableList()
                val moved = mutable.removeAt(fromIndex)
                mutable.add(toIndex, moved)
                pl.copy(items = mutable)
            }
        }
        if (changed) {
            _savedPlaylists.value = updated
            if (persist) saveToDisk()
        }
        return changed
    }

    @Synchronized
    fun moveLikedSong(fromIndex: Int, toIndex: Int, persist: Boolean = true): Boolean {
        val current = _likedSongs.value
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return false
        }
        val mutable = current.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        _likedSongs.value = mutable
        if (persist) saveToDisk()
        return true
    }

    @Synchronized
    fun persistChanges() {
        saveToDisk()
    }

    data class ImportStats(
        val playlistsImported: Int,
        val tracksAdded: Int,
        val likedSongsAdded: Int,
    )

    /**
     * Mengimpor koleksi playlist / lagu disukai / preferensi radio ke penyimpanan lokal.
     *
     * - [mergeExisting] = `true`: menggabungkan playlist & lagu baru tanpa menghapus yang sudah ada
     *   (deduplikasi berdasarkan ID / nama playlist dan URL / videoId / artis+judul lagu).
     * - [mergeExisting] = `false`: mengganti daftar playlist/lagu disukai sesuai isi backup.
     */
    @Synchronized
    fun importMusicData(
        incomingPlaylists: List<SavedMusicPlaylist>,
        incomingLikedSongs: List<AudioQueueItem>,
        incomingLikedSeeds: List<String> = emptyList(),
        incomingDislikedArtists: Set<String> = emptySet(),
        incomingRadioMood: RadioMood? = null,
        mergeExisting: Boolean = true,
        replaceLikedSongsWhenNotMerging: Boolean = true,
    ): ImportStats {
        if (!mergeExisting) {
            val cleanedPlaylists = incomingPlaylists.map { pl ->
                pl.copy(
                    id = pl.id.ifBlank { java.util.UUID.randomUUID().toString() },
                    items = deduplicateTracks(pl.items),
                )
            }
            if (cleanedPlaylists.isNotEmpty() || !replaceLikedSongsWhenNotMerging) {
                _savedPlaylists.value = cleanedPlaylists
            }
            if (replaceLikedSongsWhenNotMerging) {
                _likedSongs.value = deduplicateTracks(incomingLikedSongs)
            }
            if (incomingLikedSeeds.isNotEmpty()) {
                _likedSeeds.value = incomingLikedSeeds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(30)
            }
            if (incomingDislikedArtists.isNotEmpty()) {
                _dislikedArtists.value = incomingDislikedArtists.map { it.trim() }.filter { it.isNotBlank() }.toSet()
            }
            if (incomingRadioMood != null) {
                _radioMood.value = incomingRadioMood
            }
            if (_savedPlaylists.value.isNotEmpty() || _likedSongs.value.isNotEmpty()) {
                appContext?.let { UserPreferencesRepository.setMusicCollectionExplicitlyClearedSync(it, false) }
            }
            saveToDisk()
            return ImportStats(
                playlistsImported = cleanedPlaylists.size,
                tracksAdded = cleanedPlaylists.sumOf { it.items.size },
                likedSongsAdded = if (replaceLikedSongsWhenNotMerging) _likedSongs.value.size else 0,
            )
        }

        // Mode Merge: pertahankan semua data lama dan tambahkan playlist / lagu baru tanpa duplikat
        val mergedPlaylists = _savedPlaylists.value.toMutableList()
        var playlistsImported = 0
        var tracksAdded = 0

        for (incoming in incomingPlaylists) {
            val cleanName = incoming.name.trim()
            if (cleanName.isBlank()) continue
            val existingIdx = mergedPlaylists.indexOfFirst { existing ->
                existing.id == incoming.id || existing.name.equals(cleanName, ignoreCase = true)
            }
            if (existingIdx >= 0) {
                val existing = mergedPlaylists[existingIdx]
                val mergedItems = existing.items.toMutableList()
                var addedHere = 0
                for (track in incoming.items) {
                    val dupIdx = mergedItems.indexOfFirst {
                        isSameTrack(it, track.sourceUrl, track.artist, track.title)
                    }
                    if (dupIdx < 0) {
                        mergedItems.add(track.copy(id = track.id.ifBlank { java.util.UUID.randomUUID().toString() }))
                        addedHere++
                    } else if (mergedItems[dupIdx].localUri.isNullOrBlank() && !track.localUri.isNullOrBlank()) {
                        mergedItems[dupIdx] = mergedItems[dupIdx].copy(localUri = track.localUri)
                    }
                }
                mergedPlaylists[existingIdx] = existing.copy(items = mergedItems)
                if (addedHere > 0) {
                    playlistsImported++
                    tracksAdded += addedHere
                }
            } else {
                val uniqueItems = deduplicateTracks(incoming.items)
                if (uniqueItems.isNotEmpty()) {
                    mergedPlaylists.add(
                        SavedMusicPlaylist(
                            id = incoming.id.ifBlank { java.util.UUID.randomUUID().toString() },
                            name = cleanName,
                            createdAt = incoming.createdAt,
                            items = uniqueItems,
                        )
                    )
                    playlistsImported++
                    tracksAdded += uniqueItems.size
                }
            }
        }

        val mergedLiked = _likedSongs.value.toMutableList()
        var likedAdded = 0
        for (track in incomingLikedSongs) {
            val dupIdx = mergedLiked.indexOfFirst {
                isSameTrack(it, track.sourceUrl, track.artist, track.title)
            }
            if (dupIdx < 0) {
                mergedLiked.add(track.copy(id = track.id.ifBlank { java.util.UUID.randomUUID().toString() }))
                likedAdded++
            } else if (mergedLiked[dupIdx].localUri.isNullOrBlank() && !track.localUri.isNullOrBlank()) {
                mergedLiked[dupIdx] = mergedLiked[dupIdx].copy(localUri = track.localUri)
            }
        }

        if (incomingLikedSeeds.isNotEmpty()) {
            val existingSeeds = _likedSeeds.value.toMutableList()
            for (seed in incomingLikedSeeds) {
                val clean = seed.trim()
                if (clean.isNotBlank() && existingSeeds.none { it.equals(clean, ignoreCase = true) }) {
                    existingSeeds.add(clean)
                }
            }
            _likedSeeds.value = existingSeeds.take(30)
        }

        if (incomingDislikedArtists.isNotEmpty()) {
            val existingBlocked = _dislikedArtists.value.toMutableSet()
            for (artist in incomingDislikedArtists) {
                val clean = artist.trim()
                if (clean.isNotBlank() && existingBlocked.none { it.equals(clean, ignoreCase = true) }) {
                    existingBlocked.add(clean)
                }
            }
            _dislikedArtists.value = existingBlocked
        }

        _savedPlaylists.value = mergedPlaylists
        _likedSongs.value = mergedLiked
        if (mergedPlaylists.isNotEmpty() || mergedLiked.isNotEmpty()) {
            appContext?.let { UserPreferencesRepository.setMusicCollectionExplicitlyClearedSync(it, false) }
        }
        saveToDisk()

        return ImportStats(
            playlistsImported = playlistsImported,
            tracksAdded = tracksAdded,
            likedSongsAdded = likedAdded,
        )
    }

    /**
     * Menyinkronkan `localUri` seluruh lagu di `savedPlaylists` dan `likedSongs` terhadap
     * riwayat unduhan lokal di perangkat:
     * - Lagu yang baru selesai diunduh otomatis tertaut ke `mediaUri` lokalnya (mode offline instan).
     * - Lagu yang file fisiknya sudah dihapus dibersihkan `localUri`-nya agar kembali streaming.
     *
     * Mengembalikan jumlah lagu yang status `localUri`-nya diperbarui.
     */
    @Synchronized
    fun syncLocalUrisWithHistory(
        localHistory: List<com.suzu.downloader.data.local.entity.DownloadHistoryEntity>,
        isUriReachable: (String) -> Boolean,
    ): Int {
        val currentPlaylists = _savedPlaylists.value
        val currentLiked = _likedSongs.value
        if (currentPlaylists.isEmpty() && currentLiked.isEmpty()) return 0

        val currentPayload = MusicPlaylistBackupManager.MusicBackupPayload(
            savedPlaylists = currentPlaylists,
            likedSongs = currentLiked,
        )
        val (syncedPayload, _) = MusicPlaylistBackupManager.relinkPayloadLocalUris(
            payload = currentPayload,
            localHistory = localHistory,
            isUriReachable = isUriReachable,
        )

        var changedTracks = 0
        for (i in currentPlaylists.indices) {
            val oldItems = currentPlaylists[i].items
            val newItems = syncedPayload.savedPlaylists[i].items
            for (j in oldItems.indices) {
                if (oldItems[j].localUri != newItems[j].localUri) changedTracks++
            }
        }
        for (i in currentLiked.indices) {
            if (currentLiked[i].localUri != syncedPayload.likedSongs[i].localUri) changedTracks++
        }

        if (changedTracks > 0) {
            _savedPlaylists.value = syncedPayload.savedPlaylists
            _likedSongs.value = syncedPayload.likedSongs
            saveToDisk()
        }
        return changedTracks
    }

    private fun deduplicateTracks(items: List<AudioQueueItem>): List<AudioQueueItem> {
        val result = mutableListOf<AudioQueueItem>()
        for (item in items) {
            if (result.none { isSameTrack(it, item.sourceUrl, item.artist, item.title) }) {
                result.add(item.copy(id = item.id.ifBlank { java.util.UUID.randomUUID().toString() }))
            }
        }
        return result
    }

    @Synchronized
    fun linkLocalFolder(
        treeUri: String,
        displayName: String,
        trackCount: Int,
    ): LinkedLocalMusicFolder {
        val cleanUri = treeUri.trim()
        val cleanName = displayName.trim().ifBlank { "Musik Lokal" }
        val now = System.currentTimeMillis()
        val existing = _linkedLocalFolders.value.firstOrNull { it.treeUri == cleanUri }
        val updatedFolder = if (existing != null) {
            existing.copy(
                displayName = cleanName,
                trackCount = trackCount.coerceAtLeast(0),
                lastSyncedAt = now,
            )
        } else {
            LinkedLocalMusicFolder(
                treeUri = cleanUri,
                displayName = cleanName,
                trackCount = trackCount.coerceAtLeast(0),
                addedAt = now,
                lastSyncedAt = now,
            )
        }
        val nextList = if (existing != null) {
            _linkedLocalFolders.value.map { if (it.id == existing.id) updatedFolder else it }
        } else {
            listOf(updatedFolder) + _linkedLocalFolders.value
        }
        _linkedLocalFolders.value = nextList
        saveToDisk()
        return updatedFolder
    }

    @Synchronized
    fun updateLinkedFolderTrackCount(
        id: String,
        trackCount: Int,
        displayName: String? = null,
    ) {
        val current = _linkedLocalFolders.value
        if (current.none { it.id == id }) return
        val now = System.currentTimeMillis()
        _linkedLocalFolders.value = current.map { folder ->
            if (folder.id == id) {
                folder.copy(
                    displayName = displayName?.trim()?.takeIf { it.isNotBlank() } ?: folder.displayName,
                    trackCount = trackCount.coerceAtLeast(0),
                    lastSyncedAt = now,
                )
            } else {
                folder
            }
        }
        saveToDisk()
    }

    @Synchronized
    fun removeLinkedLocalFolder(id: String) {
        val next = _linkedLocalFolders.value.filterNot { it.id == id }
        if (next.size == _linkedLocalFolders.value.size) return
        _linkedLocalFolders.value = next
        saveToDisk()
    }

    @Synchronized
    internal fun resetForTesting() {
        _dislikedArtists.value = emptySet()
        _likedSeeds.value = emptyList()
        _savedPlaylists.value = emptyList()
        _likedSongs.value = emptyList()
        _linkedLocalFolders.value = emptyList()
        _radioMood.value = RadioMood.NORMAL
    }
}
