package com.suzu.downloader.data.repository

import android.content.Context
import android.util.Log
import com.suzu.downloader.data.model.AudioQueueItem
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

            val savedMoodName = root.optString("radioMood").trim()
            if (savedMoodName.isNotBlank()) {
                _radioMood.value = RadioMood.entries.firstOrNull { it.name == savedMoodName } ?: RadioMood.NORMAL
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat data Smart Radio: ${e.message}")
        }
    }

    private fun parseAudioQueueItems(itemsArr: JSONArray?): List<AudioQueueItem> {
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

    private fun serializeAudioQueueItems(items: List<AudioQueueItem>): JSONArray {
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
    fun recordLikedSeed(seedText: String) {
        val clean = seedText.trim()
        if (clean.isBlank()) return
        val withoutDup = _likedSeeds.value.filterNot { it.equals(clean, ignoreCase = true) }
        _likedSeeds.value = (listOf(clean) + withoutDup).take(30)
        saveToDisk()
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

    private fun isSameTrack(a: AudioQueueItem, sourceUrl: String, artist: String, title: String): Boolean {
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
            saveToDisk()
            false
        } else {
            val cleanItem = item.copy(id = java.util.UUID.randomUUID().toString())
            _likedSongs.value = listOf(cleanItem) + _likedSongs.value
            recordLikedSeed(item.displayTitle)
            recordFullPlay(item.artist)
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
}
