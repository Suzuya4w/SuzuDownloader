package com.suzu.downloader.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import com.suzu.downloader.sniffer.SubtitleEncodingNormalizer
import com.suzu.downloader.ui.viewer.MediaSlide
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest

data class PersistedVideoSubtitle(
    val key: String,
    val localFilePath: String? = null,
    val displayName: String? = null,
    val mimeType: String? = null,
    val delayMs: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class SubtitleImportOutcome(
    val entry: PersistedVideoSubtitle,
    val detectedCharset: String,
    val wasConvertedToUtf8: Boolean,
)

/**
 * Menyimpan subtitle eksternal (sudah dinormalisasi ke UTF-8 lokal) dan offset sinkronisasi
 * (delay +/- ms) per video secara persisten agar tetap terpasang saat video dibuka ulang.
 */
object VideoSubtitleRepository {

    private const val TAG = "VideoSubtitleRepo"
    private const val INDEX_FILE_NAME = "video_subtitles.json"
    private const val SUBTITLES_DIR_NAME = "subtitles"
    const val MIN_DELAY_MS: Long = -30_000L
    const val MAX_DELAY_MS: Long = 30_000L
    const val ENTRY_TTL_MS: Long = 60L * 24L * 60L * 60L * 1000L
    const val MAX_ENTRIES: Int = 60

    private var appContext: Context? = null
    private var loaded = false
    private val entries = mutableListOf<PersistedVideoSubtitle>()

    @Synchronized
    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        if (!loaded) {
            loaded = true
            loadFromDisk()
        }
    }

    @Synchronized
    fun reloadFromDisk(context: Context? = null) {
        if (context != null) {
            appContext = context.applicationContext
        }
        loaded = true
        entries.clear()
        loadFromDisk()
    }

    fun clampDelayMs(delayMs: Long): Long = delayMs.coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)

    @Synchronized
    fun getSavedSubtitle(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): PersistedVideoSubtitle? {
        init(context)
        val key = VideoPlaybackPositionRepository.buildTrackKey(slide, isStreaming)
        if (key.isBlank()) return null
        val match = entries.firstOrNull { it.key == key } ?: return null
        if (nowMs - match.updatedAtMs > ENTRY_TTL_MS || match.updatedAtMs > nowMs + 60_000L) {
            removeEntryAndFileLocked(key)
            saveToDisk()
            return null
        }
        val path = match.localFilePath
        if (!path.isNullOrBlank() && !File(path).exists()) {
            // File lokal hilang: pertahankan delay jika bukan 0, atau hapus entri jika kosong
            val repaired = match.copy(localFilePath = null, displayName = null, mimeType = null)
            if (repaired.delayMs == 0L) {
                entries.removeAll { it.key == key }
                saveToDisk()
                return null
            }
            replaceEntryLocked(repaired, nowMs)
            saveToDisk()
            return repaired
        }
        return match
    }

    /**
     * Membaca subtitle dari [sourceUri], menormalisasi encodingnya ke UTF-8 bersih,
     * menyimpannya ke direktori privat aplikasi, lalu mengaitkannya dengan [slide].
     */
    fun importAndSaveExternalSubtitle(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        sourceUri: Uri,
        displayName: String?,
    ): SubtitleImportOutcome? {
        val rawBytes = readUriBytesLimited(context, sourceUri) ?: return null
        return saveNormalizedExternalSubtitleBytes(
            context = context,
            slide = slide,
            isStreaming = isStreaming,
            rawBytes = rawBytes,
            displayName = displayName,
        )
    }

    fun saveNormalizedExternalSubtitleBytes(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        rawBytes: ByteArray,
        displayName: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): SubtitleImportOutcome? {
        val normalized = SubtitleEncodingNormalizer.normalize(rawBytes, displayName)
        if (normalized.utf8Text.isBlank()) return null

        val key = VideoPlaybackPositionRepository.buildTrackKey(slide, isStreaming)
        val subDir = File(context.applicationContext.filesDir, SUBTITLES_DIR_NAME).apply { mkdirs() }
        val fileHash = sha1Short(if (key.isNotBlank()) key else "${slide.mediaUri}|$nowMs")
        val targetFile = File(subDir, "sub_${fileHash}.${normalized.extension}")
        val tmpFile = File(subDir, "sub_${fileHash}.${normalized.extension}.tmp")

        try {
            FileOutputStream(tmpFile).use { fos ->
                fos.write(normalized.utf8Text.toByteArray(Charsets.UTF_8))
                fos.flush()
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menulis file subtitle UTF-8: ${e.message}")
            runCatching { tmpFile.delete() }
            return null
        }

        val finalDisplayName = displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Subtitle.${normalized.extension}"

        val savedEntry = synchronized(this) {
            init(context)
            val existing = if (key.isNotBlank()) entries.firstOrNull { it.key == key } else null
            // Hapus file lama jika ekstensinya berbeda
            val oldPath = existing?.localFilePath
            if (!oldPath.isNullOrBlank() && oldPath != targetFile.absolutePath) {
                runCatching { File(oldPath).delete() }
            }
            val incoming = PersistedVideoSubtitle(
                key = key,
                localFilePath = targetFile.absolutePath,
                displayName = finalDisplayName,
                mimeType = normalized.mimeType,
                delayMs = existing?.delayMs ?: 0L,
                updatedAtMs = nowMs,
            )
            if (key.isNotBlank()) {
                replaceEntryLocked(incoming, nowMs)
                saveToDisk()
                cleanupOrphanFilesLocked()
            }
            incoming
        }

        return SubtitleImportOutcome(
            entry = savedEntry,
            detectedCharset = normalized.detectedCharset,
            wasConvertedToUtf8 = normalized.wasConverted,
        )
    }

    @Synchronized
    fun saveDelayMs(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        delayMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        init(context)
        val key = VideoPlaybackPositionRepository.buildTrackKey(slide, isStreaming)
        if (key.isBlank()) return
        val clamped = clampDelayMs(delayMs)
        val existing = entries.firstOrNull { it.key == key }
        if (clamped == 0L && existing?.localFilePath.isNullOrBlank()) {
            if (entries.removeAll { it.key == key }) {
                saveToDisk()
            }
            return
        }
        val incoming = (existing ?: PersistedVideoSubtitle(key = key)).copy(
            delayMs = clamped,
            updatedAtMs = nowMs,
        )
        replaceEntryLocked(incoming, nowMs)
        saveToDisk()
    }

    @Synchronized
    fun clearExternalSubtitle(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        init(context)
        val key = VideoPlaybackPositionRepository.buildTrackKey(slide, isStreaming)
        if (key.isBlank()) return
        val existing = entries.firstOrNull { it.key == key } ?: return
        existing.localFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        if (existing.delayMs == 0L) {
            entries.removeAll { it.key == key }
        } else {
            replaceEntryLocked(
                existing.copy(
                    localFilePath = null,
                    displayName = null,
                    mimeType = null,
                    updatedAtMs = nowMs,
                ),
                nowMs,
            )
        }
        saveToDisk()
        cleanupOrphanFilesLocked()
    }

    internal fun upsertAndPrune(
        current: List<PersistedVideoSubtitle>,
        incoming: PersistedVideoSubtitle,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = ENTRY_TTL_MS,
        maxEntries: Int = MAX_ENTRIES,
    ): List<PersistedVideoSubtitle> {
        return (listOf(incoming) + current)
            .asSequence()
            .filter { it.key.isNotBlank() && (!it.localFilePath.isNullOrBlank() || it.delayMs != 0L) }
            .filter { (nowMs - it.updatedAtMs) in 0L..ttlMs }
            .sortedByDescending { it.updatedAtMs }
            .distinctBy { it.key }
            .take(maxEntries)
            .toList()
    }

    private fun replaceEntryLocked(incoming: PersistedVideoSubtitle, nowMs: Long) {
        val updated = upsertAndPrune(entries, incoming, nowMs)
        entries.clear()
        entries.addAll(updated)
    }

    private fun removeEntryAndFileLocked(key: String) {
        entries.filter { it.key == key }.forEach { entry ->
            entry.localFilePath?.let { runCatching { File(it).delete() } }
        }
        entries.removeAll { it.key == key }
    }

    private fun cleanupOrphanFilesLocked() {
        val ctx = appContext ?: return
        val subDir = File(ctx.filesDir, SUBTITLES_DIR_NAME)
        if (!subDir.exists() || !subDir.isDirectory) return
        val activePaths = entries.mapNotNull { it.localFilePath }.toSet()
        subDir.listFiles()?.forEach { file ->
            if (file.isFile && file.absolutePath !in activePaths) {
                runCatching { file.delete() }
            }
        }
    }

    private fun readUriBytesLimited(context: Context, uri: Uri): ByteArray? {
        return try {
            val input = if (uri.scheme.equals("file", ignoreCase = true) && !uri.path.isNullOrBlank()) {
                File(uri.path!!).inputStream()
            } else {
                context.contentResolver.openInputStream(uri)
            } ?: return null

            input.use { stream ->
                val buffer = ByteArray(16 * 1024)
                val out = ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > SubtitleEncodingNormalizer.MAX_SUBTITLE_BYTES) {
                        Log.w(TAG, "File subtitle terlalu besar (>${SubtitleEncodingNormalizer.MAX_SUBTITLE_BYTES} B)")
                        return null
                    }
                    out.write(buffer, 0, read)
                }
                out.toByteArray()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal membaca URI subtitle: ${e.message}")
            null
        }
    }

    private fun sha1Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }

    private fun getIndexFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, INDEX_FILE_NAME)
    }

    private fun loadFromDisk(nowMs: Long = System.currentTimeMillis()) {
        val file = getIndexFile() ?: return
        if (!file.exists() || file.length() <= 0L) return
        try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val parsed = mutableListOf<PersistedVideoSubtitle>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("key").trim()
                val localPath = obj.optString("localFilePath").trim().takeIf { it.isNotEmpty() }
                val displayName = obj.optString("displayName").trim().takeIf { it.isNotEmpty() }
                val mimeType = obj.optString("mimeType").trim().takeIf { it.isNotEmpty() }
                val delayMs = clampDelayMs(obj.optLong("delayMs", 0L))
                val updatedAtMs = obj.optLong("updatedAtMs", 0L)
                if (key.isNotBlank() && (localPath != null || delayMs != 0L)) {
                    parsed.add(
                        PersistedVideoSubtitle(
                            key = key,
                            localFilePath = localPath,
                            displayName = displayName,
                            mimeType = mimeType,
                            delayMs = delayMs,
                            updatedAtMs = updatedAtMs,
                        )
                    )
                }
            }
            entries.clear()
            entries.addAll(
                parsed
                    .filter { (nowMs - it.updatedAtMs) in 0L..ENTRY_TTL_MS }
                    .sortedByDescending { it.updatedAtMs }
                    .distinctBy { it.key }
                    .take(MAX_ENTRIES)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memuat index subtitle tersimpan: ${e.message}")
        }
    }

    private fun saveToDisk() {
        val file = getIndexFile() ?: return
        try {
            val arr = JSONArray()
            entries.forEach { entry ->
                arr.put(
                    JSONObject().apply {
                        put("key", entry.key)
                        if (entry.localFilePath != null) put("localFilePath", entry.localFilePath)
                        if (entry.displayName != null) put("displayName", entry.displayName)
                        if (entry.mimeType != null) put("mimeType", entry.mimeType)
                        put("delayMs", entry.delayMs)
                        put("updatedAtMs", entry.updatedAtMs)
                    }
                )
            }
            val tmp = File(file.parentFile, "$INDEX_FILE_NAME.tmp")
            FileOutputStream(tmp).use { fos ->
                OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                    writer.write(arr.toString())
                    writer.flush()
                }
            }
            if (tmp.exists()) {
                if (file.exists()) file.delete()
                tmp.renameTo(file)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal menyimpan index subtitle: ${e.message}")
        }
    }
}
