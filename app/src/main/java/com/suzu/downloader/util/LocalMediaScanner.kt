package com.suzu.downloader.util

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.suzu.downloader.data.model.AudioQueueItem
import com.suzu.downloader.scraper.RemoteZipReader
import com.suzu.downloader.ui.viewer.MediaSlide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class LocalMediaKind {
    VIDEO,
    AUDIO,
    IMAGE,
    UNKNOWN,
}

data class LocalAudioFolderScanResult(
    val folderName: String,
    val items: List<AudioQueueItem>,
    val isAccessDenied: Boolean = false,
)

/**
 * Utilitas pemindaian & klasifikasi media lokal (foto, video, dan musik lokal via SAF)
 * termasuk ekstraksi cepat nama file (`Artist - Title`) dan pengayaan metadata ID3
 * (`MediaMetadataRetriever`) di background agar pemutaran antrean musik lokal langsung jalan.
 */
object LocalMediaScanner {

    val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v", "ts")
    val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "wma", "amr")
    val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

    private val LEADING_TRACK_NUM_REGEX = Regex(
        """^(?:\[\s*\d{1,3}\s*]|\(\s*\d{1,3}\s*\)|\d{1,3})\s*(?:[-–—.]\s*|\s+)"""
    )
    private val ARTIST_TITLE_SPLIT_REGEX = Regex("""\s+[-–—]\s+""")

    fun classifyMediaKind(fileName: String, mimeType: String? = null): LocalMediaKind {
        val mime = mimeType?.trim()?.lowercase().orEmpty()
        if (mime.startsWith("video/")) return LocalMediaKind.VIDEO
        if (mime.startsWith("audio/")) return LocalMediaKind.AUDIO
        if (mime.startsWith("image/")) return LocalMediaKind.IMAGE

        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            ext in VIDEO_EXTS -> LocalMediaKind.VIDEO
            ext in AUDIO_EXTS -> LocalMediaKind.AUDIO
            ext in IMAGE_EXTS -> LocalMediaKind.IMAGE
            else -> LocalMediaKind.UNKNOWN
        }
    }

    /**
     * Memecah nama file audio lokal menjadi pasangan `(artist, title)` secara bersih,
     * menghapus ekstensi serta nomor urut track di awal (`01 - `, `02. `, `[03] `).
     */
    fun parseArtistAndTitleFromFileName(fileName: String): Pair<String, String> {
        val base = fileName.substringAfterLast('/').substringBeforeLast('.').trim()
        if (base.isBlank()) return "" to "Audio"
        val cleaned = base
            .replace('_', ' ')
            .replace(LEADING_TRACK_NUM_REGEX, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { base }

        val match = ARTIST_TITLE_SPLIT_REGEX.find(cleaned)
        if (match != null) {
            val left = cleaned.substring(0, match.range.first).trim()
            val right = cleaned.substring(match.range.last + 1).trim()
            if (left.isNotBlank() && right.isNotBlank()) {
                return left to right
            }
        }
        return "" to cleaned
    }

    fun extractFolderDisplayNameFromDocId(docId: String): String {
        val normalized = docId.trim().trimEnd('/')
        if (normalized.isBlank()) return ""
        val afterColon = normalized.substringAfter(':', normalized).trimEnd('/')
        val segment = afterColon.substringAfterLast('/').trim()
        return segment.ifBlank { normalized.substringAfterLast('/').trim() }
    }

    fun extractFolderDisplayName(context: Context, treeUri: Uri): String {
        val fromDocId = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            extractFolderDisplayNameFromDocId(docId)
        }.getOrDefault("")
        if (fromDocId.isNotBlank()) return fromDocId

        val fromQuery = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (cursor.moveToFirst() && idx != -1) cursor.getString(idx).orEmpty().trim() else ""
            }.orEmpty()
        }.getOrDefault("")

        return fromQuery.ifBlank { treeUri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty() }
            .ifBlank { "Musik Lokal" }
    }

    fun buildLocalAudioQueueItemFast(
        uri: Uri,
        displayName: String,
        folderLabel: String = "",
    ): AudioQueueItem {
        val (artist, title) = parseArtistAndTitleFromFileName(displayName)
        val uriStr = uri.toString()
        return AudioQueueItem(
            id = "local_${uriStr.hashCode()}",
            title = title,
            artist = artist,
            sourceUrl = uriStr,
            localUri = uriStr,
            reasonLabel = folderLabel,
        )
    }

    fun tryTakePersistableReadPermission(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun resolveDisplayNameAndSize(context: Context, uri: Uri): Pair<String, Long> {
        var displayName = ""
        var fileSize = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx != -1) displayName = cursor.getString(nameIdx).orEmpty()
                    if (sizeIdx != -1) fileSize = cursor.getLong(sizeIdx)
                }
            }
        }
        if (displayName.isBlank()) {
            displayName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Media"
        }
        return displayName to fileSize
    }

    suspend fun buildLocalAudioQueueFromUris(
        context: Context,
        uris: List<Uri>,
        reasonLabel: String = "",
    ): List<AudioQueueItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<Pair<String, AudioQueueItem>>()
        for (uri in uris) {
            tryTakePersistableReadPermission(context, uri)
            val (name, _) = resolveDisplayNameAndSize(context, uri)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            if (classifyMediaKind(name, mime) != LocalMediaKind.AUDIO) continue
            items.add(name to buildLocalAudioQueueItemFast(uri, name, reasonLabel))
        }
        items.sortedWith(RemoteZipReader.naturalStringComparator { it.first }).map { it.second }
    }

    suspend fun buildLocalSlidesFromUris(
        context: Context,
        uris: List<Uri>,
        filterKind: LocalMediaKind? = null,
    ): List<MediaSlide> = withContext(Dispatchers.IO) {
        val slides = mutableListOf<MediaSlide>()
        val now = System.currentTimeMillis()
        for (uri in uris) {
            tryTakePersistableReadPermission(context, uri)
            val (name, size) = resolveDisplayNameAndSize(context, uri)
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            val kind = classifyMediaKind(name, mime)
            if (kind == LocalMediaKind.UNKNOWN) continue
            if (filterKind != null && kind != filterKind) continue
            val uriStr = uri.toString()
            slides.add(
                MediaSlide(
                    id = uriStr.hashCode().toLong(),
                    fileName = name,
                    mediaUri = uriStr,
                    isVideo = kind == LocalMediaKind.VIDEO,
                    thumbnailUri = if (kind == LocalMediaKind.VIDEO || kind == LocalMediaKind.IMAGE) uriStr else null,
                    platform = "Lokal",
                    timestamp = now,
                    fileSize = size,
                )
            )
        }
        slides.sortedWith(RemoteZipReader.naturalStringComparator { it.fileName })
    }

    /**
     * Memindai 1 folder lokal (SAF Tree URI) khusus untuk berkas audio hingga kedalaman 2 level.
     */
    suspend fun scanLocalAudioFolder(
        context: Context,
        treeUri: Uri,
    ): LocalAudioFolderScanResult = withContext(Dispatchers.IO) {
        val folderName = extractFolderDisplayName(context, treeUri)
        val collected = mutableListOf<Pair<String, AudioQueueItem>>()
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            collectAudioRecursive(
                context = context,
                treeUri = treeUri,
                parentDocId = rootDocId,
                folderLabel = folderName,
                depth = 0,
                out = collected,
            )
        } catch (_: SecurityException) {
            return@withContext LocalAudioFolderScanResult(
                folderName = folderName,
                items = emptyList(),
                isAccessDenied = true,
            )
        } catch (_: IllegalArgumentException) {
            return@withContext LocalAudioFolderScanResult(
                folderName = folderName,
                items = emptyList(),
                isAccessDenied = true,
            )
        } catch (_: Exception) {
            return@withContext LocalAudioFolderScanResult(
                folderName = folderName,
                items = emptyList(),
                isAccessDenied = false,
            )
        }
        val sorted = collected
            .sortedWith(RemoteZipReader.naturalStringComparator { it.first })
            .map { it.second }
        LocalAudioFolderScanResult(
            folderName = folderName,
            items = sorted,
            isAccessDenied = false,
        )
    }

    private fun collectAudioRecursive(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        folderLabel: String,
        depth: Int,
        out: MutableList<Pair<String, AudioQueueItem>>,
    ) {
        if (depth > 2) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

            while (cursor.moveToNext()) {
                val docId = if (idIdx != -1) cursor.getString(idIdx).orEmpty() else continue
                val name = if (nameIdx != -1) cursor.getString(nameIdx).orEmpty() else continue
                val mime = if (mimeIdx != -1) cursor.getString(mimeIdx).orEmpty() else ""

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    collectAudioRecursive(context, treeUri, docId, folderLabel, depth + 1, out)
                    continue
                }
                if (classifyMediaKind(name, mime) != LocalMediaKind.AUDIO) continue
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                out.add(name to buildLocalAudioQueueItemFast(docUri, name, folderLabel))
            }
        }
    }

    /**
     * Memperkaya metadata ID3 (`TITLE`, `ARTIST`, `ALBUM`, `DURATION`) di background tanpa memblokir
     * mulai pemutaran. Mengembalikan map `localUri -> AudioQueueItem` yang berhasil diperkaya.
     */
    suspend fun enrichLocalAudioMetadata(
        context: Context,
        items: List<AudioQueueItem>,
        maxItems: Int = 80,
    ): Map<String, AudioQueueItem> = withContext(Dispatchers.IO) {
        val enriched = mutableMapOf<String, AudioQueueItem>()
        for (item in items.take(maxItems)) {
            val uriStr = item.localUri?.takeIf { it.isNotBlank() } ?: continue
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uriStr))
                val metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                val metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
                val metaAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                val durSec = durMs?.takeIf { it > 0L }?.let { (it / 1000L).toInt().coerceAtLeast(1) }

                val updated = item.copy(
                    title = metaTitle?.takeIf { it.isNotBlank() } ?: item.title,
                    artist = metaArtist?.takeIf { it.isNotBlank() } ?: item.artist,
                    album = metaAlbum?.takeIf { it.isNotBlank() } ?: item.album,
                    durationSec = durSec ?: item.durationSec,
                )
                if (updated != item) {
                    enriched[uriStr] = updated
                }
            } catch (_: Exception) {
                // Pertahankan hasil parsing nama file jika berkas tidak mendukung retriever
            } finally {
                runCatching { retriever.release() }
            }
        }
        enriched
    }
}
