package com.suzu.downloader.data.repository

import android.content.Context
import android.util.Log
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.data.model.SavedMusicPlaylist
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

    @Synchronized
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
            loadFromDisk()
        }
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
                val itemsArr = pObj.optJSONArray("items") ?: JSONArray()
                val items = mutableListOf<AudioQueueItem>()
                for (j in 0 until itemsArr.length()) {
                    val tObj = itemsArr.optJSONObject(j) ?: continue
                    val title = tObj.optString("title").trim()
                    val sourceUrl = tObj.optString("sourceUrl").trim()
                    if (title.isBlank() || sourceUrl.isBlank()) continue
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
                        )
                    )
                }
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
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat data Smart Radio: ${e.message}")
        }
    }

    @Synchronized
    private fun saveToDisk() {
        val file = getStorageFile() ?: return
        try {
            val root = JSONObject().apply {
                put("dislikedArtists", JSONArray(_dislikedArtists.value.toList()))
                put("likedSeeds", JSONArray(_likedSeeds.value))
                put(
                    "savedPlaylists",
                    JSONArray().apply {
                        _savedPlaylists.value.forEach { pl ->
                            put(
                                JSONObject().apply {
                                    put("id", pl.id)
                                    put("name", pl.name)
                                    put("createdAt", pl.createdAt)
                                    put(
                                        "items",
                                        JSONArray().apply {
                                            pl.items.forEach { item ->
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
                                                    }
                                                )
                                            }
                                        }
                                    )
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
    fun deletePlaylist(playlistId: String) {
        val updated = _savedPlaylists.value.filterNot { it.id == playlistId }
        if (updated.size != _savedPlaylists.value.size) {
            _savedPlaylists.value = updated
            saveToDisk()
        }
    }
}
