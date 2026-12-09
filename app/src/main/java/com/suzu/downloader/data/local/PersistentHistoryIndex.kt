package com.suzu.downloader.data.local

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap

/**
 * Penyimpanan indeks riwayat unduhan persisten (.suzu_history.json / suzu_history_index.json).
 *
 * Pada Android 10+ (Scoped Storage), penulisan ke folder publik memakai MediaStore.Downloads
 * yang aman terhadap batasan akses berkas non-media, disertai salinan internal di filesDir
 * agar pencatatan tidak pernah gagal (EACCES) pasca uninstall-reinstall ketika file lama
 * masih dimiliki oleh UID instalasi sebelumnya.
 */
object PersistentHistoryIndex {

    private const val TAG = "PersistentHistoryIndex"
    private const val LEGACY_PUBLIC_FILE_NAME = ".suzu_history.json"
    private const val SCOPED_INDEX_FILE_NAME = "suzu_history_index.json"
    private const val INTERNAL_INDEX_FILE_NAME = "suzu_history_index.json"
    private const val RELATIVE_SUBDIR = "Download/SuzuDownloader"

    private val memoryCache = ConcurrentHashMap<String, String>()
    private val thumbnailCache = ConcurrentHashMap<String, String>()
    private var isCacheLoaded = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var ownedMediaStoreUri: Uri? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun getInternalIndexFile(context: Context): File {
        return File(context.filesDir, INTERNAL_INDEX_FILE_NAME)
    }

    private fun getLegacyPublicFile(): File {
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val suzuDir = File(downloadDir, "SuzuDownloader")
        if (!suzuDir.exists()) {
            suzuDir.mkdirs()
        }
        return File(suzuDir, LEGACY_PUBLIC_FILE_NAME)
    }

    private fun mergeJsonIntoCache(content: String) {
        if (content.isBlank()) return
        try {
            val json = JSONObject(content)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = json.optJSONObject(key)
                val url = obj?.optString("sourceUrl") ?: json.optString(key)
                val normKey = key.lowercase().trim()
                if (!url.isNullOrBlank()) {
                    memoryCache[normKey] = url
                }
                val thumb = obj?.optString("thumbnailUrl")
                if (!thumb.isNullOrBlank()) {
                    thumbnailCache[normKey] = thumb
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun readJsonObjectSafe(content: String?): JSONObject {
        if (content.isNullOrBlank()) return JSONObject()
        return try {
            JSONObject(content)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    @Synchronized
    private fun loadCacheIfNeeded() {
        if (isCacheLoaded) return
        try {
            // 1. Baca file legacy publik jika masih dapat diakses (Android < 11 atau UID sama)
            try {
                val legacyFile = getLegacyPublicFile()
                if (legacyFile.exists() && legacyFile.canRead() && legacyFile.length() > 0L) {
                    mergeJsonIntoCache(legacyFile.readText(Charsets.UTF_8))
                }
            } catch (_: Exception) {
            }

            // 2. Baca dari MediaStore.Downloads (Android 10+)
            val ctx = appContext
            if (ctx != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                readFromMediaStoreDownloads(ctx)
            }

            // 3. Baca dari indeks internal aplikasi (prioritas terbaru)
            if (ctx != null) {
                val internalFile = getInternalIndexFile(ctx)
                if (internalFile.exists() && internalFile.length() > 0L) {
                    mergeJsonIntoCache(internalFile.readText(Charsets.UTF_8))
                }
            }

            isCacheLoaded = true
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat cache riwayat persisten: ${e.message}")
        }
    }

    private fun readFromMediaStoreDownloads(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
            )
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$RELATIVE_SUBDIR%", "suzu_history_index%.json")
            resolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} ASC")?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                while (cursor.moveToNext()) {
                    if (idCol == -1) continue
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                    try {
                        resolver.openInputStream(uri)?.use { input ->
                            val text = input.bufferedReader(Charsets.UTF_8).readText()
                            mergeJsonIntoCache(text)
                            ownedMediaStoreUri = uri
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun writeJsonToMediaStoreDownloads(context: Context, jsonText: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

            var targetUri = ownedMediaStoreUri
            if (targetUri == null) {
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
                val args = arrayOf("%$RELATIVE_SUBDIR%", "suzu_history_index%.json")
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
                    ownedMediaStoreUri = targetUri
                    return
                } catch (_: Exception) {
                    // URI lama mungkin tidak dimiliki oleh UID instalasi ini; buat entri milik app baru
                    ownedMediaStoreUri = null
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, SCOPED_INDEX_FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_SUBDIR)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(collection, values) ?: return
            try {
                resolver.openOutputStream(insertedUri)?.use { out ->
                    OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                        writer.write(jsonText)
                        writer.flush()
                    }
                }
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(insertedUri, finalizeValues, null, null)
                ownedMediaStoreUri = insertedUri
            } catch (_: Exception) {
                try {
                    resolver.delete(insertedUri, null, null)
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis indeks persisten via MediaStore: ${e.message}")
        }
    }

    /**
     * Menyimpan pemetaan nama file ke tautan sumber (sourceUrl).
     */
    @Synchronized
    fun recordDownload(
        fileName: String,
        sourceUrl: String?,
        platform: String = "Direct",
        context: Context? = null,
        thumbnailUrl: String? = null,
    ) {
        if (context != null && appContext == null) {
            appContext = context.applicationContext
        }
        if (fileName.isBlank() || sourceUrl.isNullOrBlank()) return
        val normKey = fileName.lowercase().trim()
        memoryCache[normKey] = sourceUrl
        if (!thumbnailUrl.isNullOrBlank()) {
            thumbnailCache[normKey] = thumbnailUrl
        }

        val entry = JSONObject().apply {
            put("sourceUrl", sourceUrl)
            put("platform", platform)
            if (!thumbnailUrl.isNullOrBlank()) {
                put("thumbnailUrl", thumbnailUrl)
            }
            put("timestamp", System.currentTimeMillis())
        }

        val ctx = appContext
        if (ctx != null) {
            try {
                val internalFile = getInternalIndexFile(ctx)
                val internalJson = if (internalFile.exists() && internalFile.length() > 0L) {
                    readJsonObjectSafe(internalFile.readText(Charsets.UTF_8))
                } else {
                    JSONObject()
                }
                internalJson.put(normKey, entry)
                val jsonText = internalJson.toString(2)

                FileOutputStream(internalFile).use { fos ->
                    OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                        writer.write(jsonText)
                        writer.flush()
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    writeJsonToMediaStoreDownloads(ctx, jsonText)
                } else {
                    writeLegacyPublicFile(normKey, entry)
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "Gagal menulis indeks persisten untuk $fileName: ${e.message}")
            }
        }

        // Fallback untuk lingkungan tanpa Context (misal Android < 10 atau JVM test)
        writeLegacyPublicFile(normKey, entry)
    }

    private fun writeLegacyPublicFile(normKey: String, entry: JSONObject) {
        try {
            val file = getLegacyPublicFile()
            val json = if (file.exists() && file.canRead() && file.length() > 0L) {
                readJsonObjectSafe(file.readText(Charsets.UTF_8))
            } else {
                JSONObject()
            }
            json.put(normKey, entry)
            FileOutputStream(file).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(json.toString(2))
                    writer.flush()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis indeks publik legacy: ${e.message}")
        }
    }

    /**
     * Memindahkan entri indeks persisten dari nama berkas lama ke nama baru agar
     * tautan sumber dan thumbnail tetap terjaga pasca rename (baik in-app maupun eksternal).
     */
    @Synchronized
    fun renameRecord(
        oldFileName: String,
        newFileName: String,
        fallbackSourceUrl: String? = null,
        fallbackPlatform: String = "Direct",
        fallbackThumbnailUrl: String? = null,
        context: Context? = null,
    ) {
        if (context != null && appContext == null) {
            appContext = context.applicationContext
        }
        if (oldFileName.isBlank() || newFileName.isBlank()) return
        val oldNorm = oldFileName.lowercase().trim()
        val newNorm = newFileName.lowercase().trim()
        if (oldNorm == newNorm) return

        loadCacheIfNeeded()
        val resolvedUrl = memoryCache[oldNorm]?.takeIf { it.isNotBlank() }
            ?: fallbackSourceUrl?.takeIf { it.isNotBlank() }
        val resolvedThumb = thumbnailCache[oldNorm]?.takeIf { it.isNotBlank() }
            ?: fallbackThumbnailUrl?.takeIf { it.isNotBlank() }

        if (resolvedUrl.isNullOrBlank() && resolvedThumb.isNullOrBlank()) return

        memoryCache.remove(oldNorm)
        thumbnailCache.remove(oldNorm)
        if (!resolvedUrl.isNullOrBlank()) {
            memoryCache[newNorm] = resolvedUrl
        }
        if (!resolvedThumb.isNullOrBlank()) {
            thumbnailCache[newNorm] = resolvedThumb
        }

        val entry = JSONObject().apply {
            if (!resolvedUrl.isNullOrBlank()) put("sourceUrl", resolvedUrl)
            put("platform", fallbackPlatform)
            if (!resolvedThumb.isNullOrBlank()) put("thumbnailUrl", resolvedThumb)
            put("timestamp", System.currentTimeMillis())
        }

        val ctx = appContext
        if (ctx != null) {
            try {
                val internalFile = getInternalIndexFile(ctx)
                val internalJson = if (internalFile.exists() && internalFile.length() > 0L) {
                    readJsonObjectSafe(internalFile.readText(Charsets.UTF_8))
                } else {
                    JSONObject()
                }
                val existingObj = internalJson.optJSONObject(oldNorm)
                if (existingObj != null) {
                    if (!entry.has("sourceUrl") && existingObj.has("sourceUrl")) {
                        entry.put("sourceUrl", existingObj.optString("sourceUrl"))
                    }
                    if (!entry.has("thumbnailUrl") && existingObj.has("thumbnailUrl")) {
                        entry.put("thumbnailUrl", existingObj.optString("thumbnailUrl"))
                    }
                    if (existingObj.optString("platform").isNotBlank()) {
                        entry.put("platform", existingObj.optString("platform"))
                    }
                }
                internalJson.remove(oldNorm)
                internalJson.put(newNorm, entry)
                val jsonText = internalJson.toString(2)

                FileOutputStream(internalFile).use { fos ->
                    OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                        writer.write(jsonText)
                        writer.flush()
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    writeJsonToMediaStoreDownloads(ctx, jsonText)
                } else {
                    try {
                        val legacyFile = getLegacyPublicFile()
                        val legacyJson = if (legacyFile.exists() && legacyFile.canRead() && legacyFile.length() > 0L) {
                            readJsonObjectSafe(legacyFile.readText(Charsets.UTF_8))
                        } else {
                            JSONObject()
                        }
                        legacyJson.remove(oldNorm)
                        legacyJson.put(newNorm, entry)
                        FileOutputStream(legacyFile).use { fos ->
                            OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                                writer.write(legacyJson.toString(2))
                                writer.flush()
                            }
                        }
                    } catch (_: Exception) {}
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "Gagal memindahkan indeks persisten $oldFileName -> $newFileName: ${e.message}")
            }
        }
    }

    /**
     * Mencari tautan sumber asli dari nama berkas jika tidak tersimpan di database lokal.
     */
    @Synchronized
    fun lookupSourceUrl(fileName: String, context: Context? = null): String? {
        if (context != null && appContext == null) {
            appContext = context.applicationContext
        }
        if (fileName.isBlank()) return null
        loadCacheIfNeeded()
        return memoryCache[fileName.lowercase().trim()]
    }

    /**
     * Mencari URL thumbnail tersimpan dari nama berkas pasca pemulihan riwayat.
     */
    @Synchronized
    fun lookupThumbnailUrl(fileName: String, context: Context? = null): String? {
        if (context != null && appContext == null) {
            appContext = context.applicationContext
        }
        if (fileName.isBlank()) return null
        loadCacheIfNeeded()
        return thumbnailCache[fileName.lowercase().trim()]
    }
}
