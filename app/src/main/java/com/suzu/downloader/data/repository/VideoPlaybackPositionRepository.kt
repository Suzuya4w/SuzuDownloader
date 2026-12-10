package com.suzu.downloader.data.repository

import android.content.Context
import android.util.Log
import com.suzu.downloader.ui.viewer.MediaSlide
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

data class VideoResumeEntry(
    val key: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
)

/**
 * Menyimpan posisi detik terakhir tontonan video (baik stream online dari Sniffer maupun video lokal)
 * agar user dapat melanjutkan dari posisi terakhir atau tetap memilih mulai dari 00:00.
 *
 * - Untuk stream online, kunci memakai pageUrl (tanpa query token sementara) + judul agar tetap cocok
 *   meski link stream di-sniff ulang dengan token baru.
 * - Video yang baru ditonton < 8 detik tidak menimpa posisi lama; video yang sudah >= 92% (atau sisa < 15 detik)
 *   otomatis dianggap selesai dan posisinya dihapus.
 */
object VideoPlaybackPositionRepository {

    private const val TAG = "VideoResumeRepo"
    private const val FILE_NAME = "video_resume_positions.json"
    const val MIN_RESUME_POSITION_MS = 8_000L
    const val END_NEAR_MARGIN_MS = 15_000L
    const val END_NEAR_RATIO = 0.92
    const val ENTRY_TTL_MS = 30L * 24L * 60L * 60L * 1000L
    const val MAX_ENTRIES = 40

    private var appContext: Context? = null
    private var loaded = false
    private val entries = mutableListOf<VideoResumeEntry>()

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

    @Synchronized
    fun getSavedPositionMs(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        init(context)
        val key = buildTrackKey(slide, isStreaming)
        if (key.isBlank()) return 0L
        val match = entries.firstOrNull { it.key == key } ?: return 0L
        if (nowMs - match.updatedAtMs > ENTRY_TTL_MS || match.updatedAtMs > nowMs + 60_000L) {
            entries.removeAll { it.key == key }
            saveToDisk()
            return 0L
        }
        return match.positionMs.coerceAtLeast(0L)
    }

    @Synchronized
    fun recordPosition(
        context: Context,
        slide: MediaSlide,
        isStreaming: Boolean,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        init(context)
        if (durationMs <= 0L) return
        val key = buildTrackKey(slide, isStreaming)
        if (key.isBlank()) return

        if (isNearEnd(positionMs, durationMs)) {
            val removed = entries.removeAll { it.key == key }
            if (removed) saveToDisk()
            return
        }

        if (positionMs < MIN_RESUME_POSITION_MS) {
            return
        }

        val updated = upsertAndPrune(
            current = entries,
            incoming = VideoResumeEntry(
                key = key,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAtMs = nowMs,
            ),
            nowMs = nowMs,
        )
        entries.clear()
        entries.addAll(updated)
        saveToDisk()
    }

    @Synchronized
    fun clearPosition(context: Context, slide: MediaSlide, isStreaming: Boolean) {
        init(context)
        val key = buildTrackKey(slide, isStreaming)
        if (key.isBlank()) return
        if (entries.removeAll { it.key == key }) {
            saveToDisk()
        }
    }

    @Synchronized
    fun clearAll(context: Context) {
        init(context)
        if (entries.isNotEmpty()) {
            entries.clear()
            saveToDisk()
        }
    }

    internal fun buildTrackKey(slide: MediaSlide, isStreaming: Boolean): String {
        val uri = slide.mediaUri.trim()
        val name = slide.fileName.trim().lowercase()
        val page = slide.sourceUrl?.trim().orEmpty()

        if (uri.contains("/rar-cache/", ignoreCase = true)) {
            return if (name.isNotBlank()) "rar:$name|${slide.fileSize}" else ""
        }
        if (isStreaming) {
            val cleanPage = stripQueryAndFragment(page)
            return when {
                cleanPage.isNotBlank() && name.isNotBlank() -> "stream:$cleanPage|$name"
                cleanPage.isNotBlank() -> "stream:$cleanPage"
                uri.isNotBlank() -> {
                    val cleanUri = stripQueryAndFragment(uri)
                    if (name.isNotBlank()) "stream_uri:$cleanUri|$name" else "stream_uri:$cleanUri"
                }
                else -> ""
            }
        }
        return if (uri.isNotBlank()) "local:$uri" else ""
    }

    internal fun isNearEnd(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        val remaining = durationMs - positionMs
        val ratio = positionMs.toDouble() / durationMs.toDouble()
        return remaining <= END_NEAR_MARGIN_MS || ratio >= END_NEAR_RATIO
    }

    internal fun stripQueryAndFragment(url: String): String {
        if (url.isBlank()) return ""
        return url.substringBefore('#').substringBefore('?').trim()
    }

    internal fun upsertAndPrune(
        current: List<VideoResumeEntry>,
        incoming: VideoResumeEntry,
        nowMs: Long = System.currentTimeMillis(),
        ttlMs: Long = ENTRY_TTL_MS,
        maxEntries: Int = MAX_ENTRIES,
    ): List<VideoResumeEntry> {
        return (listOf(incoming) + current)
            .asSequence()
            .filter { it.key.isNotBlank() && it.positionMs >= MIN_RESUME_POSITION_MS }
            .filter { (nowMs - it.updatedAtMs) in 0L..ttlMs }
            .sortedByDescending { it.updatedAtMs }
            .distinctBy { it.key }
            .take(maxEntries)
            .toList()
    }

    private fun getCacheFile(): File? {
        val ctx = appContext ?: return null
        return File(ctx.filesDir, FILE_NAME)
    }

    private fun loadFromDisk(nowMs: Long = System.currentTimeMillis()) {
        val file = getCacheFile() ?: return
        if (!file.exists() || file.length() <= 0L) return
        try {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val parsed = mutableListOf<VideoResumeEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("key").trim()
                val pos = obj.optLong("positionMs", 0L)
                val dur = obj.optLong("durationMs", 0L)
                val ts = obj.optLong("updatedAtMs", 0L)
                if (key.isNotBlank() && pos >= MIN_RESUME_POSITION_MS && dur > 0L) {
                    parsed.add(VideoResumeEntry(key, pos, dur, ts))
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
            Log.w(TAG, "Gagal memuat posisi resume video: ${e.message}")
        }
    }

    private fun saveToDisk() {
        val file = getCacheFile() ?: return
        try {
            val arr = JSONArray()
            entries.forEach { entry ->
                arr.put(
                    JSONObject().apply {
                        put("key", entry.key)
                        put("positionMs", entry.positionMs)
                        put("durationMs", entry.durationMs)
                        put("updatedAtMs", entry.updatedAtMs)
                    }
                )
            }
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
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
            Log.w(TAG, "Gagal menyimpan posisi resume video: ${e.message}")
        }
    }
}
