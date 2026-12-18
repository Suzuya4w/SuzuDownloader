package com.suzu.downloader.util

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.suzu.downloader.scraper.FileHosterResolver
import com.suzu.downloader.scraper.RemoteRarReader
import com.suzu.downloader.scraper.RemoteZipReader
import com.suzu.downloader.sniffer.ArchiveSubtitleMatcher
import com.suzu.downloader.sniffer.LocalZipStreamServer
import com.suzu.downloader.ui.viewer.MediaSlide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Utilitas untuk:
 * 1. Mengekstrak otomatis file media (video/audio) dari arsip `.zip` dengan perlindungan Zip-Slip.
 * 2. Memindai 1 folder lokal (SAF Tree URI) menjadi playlist `MediaSlide` terurut alami.
 * 3. Membuka berkas `.zip` lokal langsung menjadi playlist `MediaSlide` via `LocalZipStreamServer`.
 */
object ZipExtractorHelper {

    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "flv", "m4v", "ts")
    private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus")

    data class ExtractedMediaFile(
        val file: File,
        val displayName: String,
        val isVideo: Boolean,
    )

    fun extractMediaFromZip(zipFile: File, outputDir: File): List<ExtractedMediaFile> {
        if (!zipFile.exists() || zipFile.length() <= 0L) return emptyList()
        if (!outputDir.exists()) outputDir.mkdirs()
        val canonicalOutDir = outputDir.canonicalPath

        val extracted = mutableListOf<ExtractedMediaFile>()
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile), 64 * 1024)).use { zis ->
            val buffer = ByteArray(64 * 1024)
            var entry = zis.nextEntry
            while (entry != null) {
                val rawName = entry.name.orEmpty()
                val baseName = rawName.substringAfterLast('/').trim()
                if (!entry.isDirectory &&
                    baseName.isNotBlank() &&
                    !rawName.contains("__MACOSX/", ignoreCase = true) &&
                    !baseName.startsWith("._")
                ) {
                    val ext = baseName.substringAfterLast('.', "").lowercase()
                    val isVideo = ext in VIDEO_EXTS
                    val isAudio = ext in AUDIO_EXTS
                    if (isVideo || isAudio) {
                        val safeName = baseName.replace(Regex("[\\x00-\\x1F\\x7F\"*:<>?\\\\/|]"), "_")
                        var targetFile = File(outputDir, safeName)
                        var counter = 1
                        while (targetFile.exists()) {
                            val stem = safeName.substringBeforeLast('.')
                            val suffix = if (safeName.contains('.')) ".${safeName.substringAfterLast('.')}" else ""
                            targetFile = File(outputDir, "${stem}_$counter$suffix")
                            counter++
                        }
                        if (targetFile.canonicalPath.startsWith(canonicalOutDir + File.separator)) {
                            FileOutputStream(targetFile).use { fos ->
                                while (true) {
                                    val count = zis.read(buffer)
                                    if (count <= 0) break
                                    fos.write(buffer, 0, count)
                                }
                                fos.flush()
                            }
                            if (targetFile.length() > 0L) {
                                extracted.add(
                                    ExtractedMediaFile(
                                        file = targetFile,
                                        displayName = targetFile.name,
                                        isVideo = isVideo,
                                    )
                                )
                            } else {
                                targetFile.delete()
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        return extracted.sortedWith(RemoteZipReader.naturalStringComparator { it.displayName })
    }

    suspend fun scanLocalFolderSlides(
        context: Context,
        treeUri: Uri,
    ): List<MediaSlide> = withContext(Dispatchers.IO) {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val collected = mutableListOf<MediaSlide>()
        collectFolderRecursive(context, treeUri, treeDocId, depth = 0, out = collected)

        val videos = collected.filter { it.isVideo }
        val audios = collected.filter { !it.isVideo && LocalMediaScanner.classifyMediaKind(it.fileName) == LocalMediaKind.AUDIO }
        val images = collected.filter { !it.isVideo && LocalMediaScanner.classifyMediaKind(it.fileName) == LocalMediaKind.IMAGE }
        val result = when {
            videos.isNotEmpty() -> videos
            audios.isNotEmpty() -> audios
            images.isNotEmpty() -> images
            else -> collected
        }
        result.sortedWith(RemoteZipReader.naturalStringComparator { it.fileName })
    }

    private fun collectFolderRecursive(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        depth: Int,
        out: MutableList<MediaSlide>,
    ) {
        if (depth > 2) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val docId = if (idIdx != -1) cursor.getString(idIdx).orEmpty() else continue
                val name = if (nameIdx != -1) cursor.getString(nameIdx).orEmpty() else continue
                val mime = if (mimeIdx != -1) cursor.getString(mimeIdx).orEmpty() else ""
                val size = if (sizeIdx != -1) cursor.getLong(sizeIdx) else 0L
                val modified = if (modIdx != -1) cursor.getLong(modIdx) else System.currentTimeMillis()

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    collectFolderRecursive(context, treeUri, docId, depth + 1, out)
                    continue
                }

                val kind = LocalMediaScanner.classifyMediaKind(name, mime)
                if (kind == LocalMediaKind.UNKNOWN) continue
                val isVid = kind == LocalMediaKind.VIDEO

                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                out.add(
                    MediaSlide(
                        id = docUri.toString().hashCode().toLong(),
                        fileName = name,
                        mediaUri = docUri.toString(),
                        isVideo = isVid,
                        thumbnailUri = if (isVid || kind == LocalMediaKind.IMAGE) docUri.toString() else null,
                        platform = "Lokal",
                        timestamp = modified,
                        fileSize = size,
                    )
                )
            }
        }
    }

    suspend fun openLocalZipSlides(
        context: Context,
        zipUri: Uri,
        displayName: String,
    ): List<MediaSlide> = withContext(Dispatchers.IO) {
        val localFile = resolveLocalArchiveFile(context, zipUri, displayName, "local_zip", "zip")
        if (!localFile.exists() || localFile.length() <= 22L) return@withContext emptyList()
        val source = RemoteZipReader.LocalFileRangeSource(localFile)
        val scan = RemoteZipReader.listMediaAndSubtitleEntries(source)
        val subByPath = scan.subtitleEntries.associateBy { it.fileName }
        val subPaths = scan.subtitleEntries.map { it.fileName }

        scan.mediaEntries.map { entry ->
            val streamUrl = LocalZipStreamServer.registerLocalFileEntry(localFile, entry)
            val isVid = FileHosterResolver.inferIsVideo(entry.displayName)
            val slide = MediaSlide(
                id = "${localFile.absolutePath}|${entry.fileName}".hashCode().toLong(),
                fileName = entry.displayName,
                mediaUri = streamUrl,
                isVideo = isVid,
                platform = "ZIP",
                timestamp = localFile.lastModified(),
                fileSize = entry.uncompressedSize.coerceAtLeast(entry.compressedSize),
            )
            if (isVid && subPaths.isNotEmpty()) {
                val matchedPath = ArchiveSubtitleMatcher.matchBestSidecarSubtitle(entry.fileName, subPaths)
                val subEntry = matchedPath?.let { subByPath[it] }
                if (subEntry != null) {
                    val subBytes = ArchiveSubtitleMatcher.extractZipEntryBytes(source, subEntry)
                    if (subBytes != null && subBytes.isNotEmpty()) {
                        ArchiveSubtitleMatcher.persistSidecarIfAbsent(
                            context = context,
                            slide = slide,
                            isStreaming = false,
                            subtitleBytes = subBytes,
                            subtitleDisplayName = subEntry.displayName,
                        )
                    }
                }
            }
            slide
        }
    }

    suspend fun openLocalRarSlides(
        context: Context,
        rarUri: Uri,
        displayName: String,
    ): List<MediaSlide> = withContext(Dispatchers.IO) {
        val localFile = resolveLocalArchiveFile(context, rarUri, displayName, "local_rar", "rar")
        if (!localFile.exists() || localFile.length() <= 16L) return@withContext emptyList()
        val source = RemoteZipReader.LocalFileRangeSource(localFile)
        val scan = RemoteRarReader.listPlayableMediaAndSubtitleEntries(source)
        val subByPath = scan.subtitleEntries.associateBy { it.fileName }
        val subPaths = scan.subtitleEntries.map { it.fileName }

        scan.mediaEntries.map { entry ->
            val streamUrl = LocalZipStreamServer.registerLocalRarEntry(localFile, entry)
            val isVid = FileHosterResolver.inferIsVideo(entry.displayName)
            val slide = MediaSlide(
                id = "${localFile.absolutePath}|${entry.fileName}".hashCode().toLong(),
                fileName = entry.displayName,
                mediaUri = streamUrl,
                isVideo = isVid,
                platform = entry.version.name,
                timestamp = localFile.lastModified(),
                fileSize = entry.unpackedSize.coerceAtLeast(entry.packedSize),
            )
            if (isVid && subPaths.isNotEmpty()) {
                val matchedPath = ArchiveSubtitleMatcher.matchBestSidecarSubtitle(entry.fileName, subPaths)
                val subEntry = matchedPath?.let { subByPath[it] }
                if (subEntry != null) {
                    val subBytes = ArchiveSubtitleMatcher.extractStoredRarEntryBytes(source, subEntry)
                    if (subBytes != null && subBytes.isNotEmpty()) {
                        ArchiveSubtitleMatcher.persistSidecarIfAbsent(
                            context = context,
                            slide = slide,
                            isStreaming = false,
                            subtitleBytes = subBytes,
                            subtitleDisplayName = subEntry.displayName,
                        )
                    }
                }
            }
            slide
        }
    }

    private fun resolveLocalArchiveFile(
        context: Context,
        uri: Uri,
        displayName: String,
        cacheFolderName: String,
        fallbackExt: String,
    ): File {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return File(uri.path.orEmpty())
        }
        val cacheDir = File(context.cacheDir, cacheFolderName).apply { if (!exists()) mkdirs() }
        val key = "${uri}_$displayName".hashCode().toString()
        val cached = File(cacheDir, "$key.$fallbackExt")
        if (!cached.exists() || cached.length() == 0L) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(cached).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            }
        }
        return cached
    }
}
