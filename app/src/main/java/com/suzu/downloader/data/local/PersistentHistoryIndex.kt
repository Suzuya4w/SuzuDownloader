package com.suzu.downloader.data.local

import android.os.Environment
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap

/**
 * Penyimpanan indeks riwayat unduhan persisten tersembunyi (.suzu_history.json)
 * di folder publik SuzuDownloader.
 * 
 * Memungkinkan pemulihan URL sumber asli (sourceUrl) untuk unduhan direct (non-sosmed)
 * seperti file .pdf, .zip, .apk, .mp4 langsung, dll., bahkan jika database lokal terhapus
 * atau aplikasi di-install ulang.
 */
object PersistentHistoryIndex {

    private const val TAG = "PersistentHistoryIndex"
    private const val INDEX_FILE_NAME = ".suzu_history.json"
    private val memoryCache = ConcurrentHashMap<String, String>()
    private var isCacheLoaded = false

    private fun getIndexFile(): File {
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val suzuDir = File(downloadDir, "SuzuDownloader")
        if (!suzuDir.exists()) {
            suzuDir.mkdirs()
        }
        return File(suzuDir, INDEX_FILE_NAME)
    }

    @Synchronized
    private fun loadCacheIfNeeded() {
        if (isCacheLoaded) return
        try {
            val file = getIndexFile()
            if (file.exists() && file.length() > 0L) {
                val content = file.readText(Charsets.UTF_8)
                val json = JSONObject(content)
                val keys = json.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val obj = json.optJSONObject(key)
                    val url = obj?.optString("sourceUrl") ?: json.optString(key)
                    if (!url.isNullOrBlank()) {
                        memoryCache[key.lowercase().trim()] = url
                    }
                }
            }
            isCacheLoaded = true
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat cache riwayat persisten: ${e.message}")
        }
    }

    /**
     * Menyimpan pemetaan nama file ke tautan sumber (sourceUrl) ke .suzu_history.json
     */
    @Synchronized
    fun recordDownload(fileName: String, sourceUrl: String?, platform: String = "Direct") {
        if (fileName.isBlank() || sourceUrl.isNullOrBlank()) return
        val normKey = fileName.lowercase().trim()
        memoryCache[normKey] = sourceUrl

        try {
            val file = getIndexFile()
            val json = if (file.exists() && file.length() > 0L) {
                try {
                    JSONObject(file.readText(Charsets.UTF_8))
                } catch (_: Exception) {
                    JSONObject()
                }
            } else {
                JSONObject()
            }

            val entry = JSONObject().apply {
                put("sourceUrl", sourceUrl)
                put("platform", platform)
                put("timestamp", System.currentTimeMillis())
            }
            json.put(normKey, entry)

            // Tulis secara aman
            FileOutputStream(file).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(json.toString(2))
                    writer.flush()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis indeks persisten untuk $fileName: ${e.message}")
        }
    }

    /**
     * Mencari tautan sumber asli dari nama berkas jika tidak tersimpan di database lokal
     */
    @Synchronized
    fun lookupSourceUrl(fileName: String): String? {
        if (fileName.isBlank()) return null
        loadCacheIfNeeded()
        return memoryCache[fileName.lowercase().trim()]
    }
}
