package com.suzu.downloader.downloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Penggabung foto statis (`.jpg`/`.webp`/`.png`) + klip video gerak (`.mp4`) menjadi
 * berkas **Android Motion Photo (`.jpg`)** standar Google Motion Photo v1 + v2
 * (`GCamera:MotionPhoto` + `GCamera:MicroVideo` + `Container:Directory`) yang dikenali
 * oleh Google Photos, Galeri Samsung One UI, dan Galeri Xiaomi HyperOS/MIUI.
 */
object MotionPhotoMuxer {

    const val MOTION_VIDEO_URL_PREFIX = "motion_video:"
    private val XMP_HEADER_BYTES = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII)
    private val FTYP_BYTES = byteArrayOf('f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
    private val SAMSUNG_MOTION_MARKER = "MotionPhoto_Data".toByteArray(Charsets.US_ASCII)
    private val XMP_MICRO_VIDEO_OFFSET_REGEX = Regex("""GCamera:MicroVideoOffset\s*=\s*"(\d+)"""")
    private val XMP_CONTAINER_MOTION_ITEM_REGEX = Regex(
        """<Container:Item\b[^>]*Item:Semantic\s*=\s*"MotionPhoto"[^>]*Item:Length\s*=\s*"(\d+)"[^>]*/?>|<Container:Item\b[^>]*Item:Length\s*=\s*"(\d+)"[^>]*Item:Semantic\s*=\s*"MotionPhoto"[^>]*/?>""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private val XMP_CONTAINER_MP4_ITEM_REGEX = Regex(
        """<Container:Item\b[^>]*Item:Mime\s*=\s*"video/mp4"[^>]*Item:Length\s*=\s*"(\d+)"[^>]*/?>|<Container:Item\b[^>]*Item:Length\s*=\s*"(\d+)"[^>]*Item:Mime\s*=\s*"video/mp4"[^>]*/?>""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )
    private const val MAX_HEADER_SCAN_BYTES = 256 * 1024
    private const val MAX_CACHED_PREVIEW_FILES = 6

    fun wrapMotionVideoUrl(videoUrl: String): String = "$MOTION_VIDEO_URL_PREFIX${videoUrl.trim()}"

    fun unwrapMotionVideoUrl(encoded: String?): String? {
        if (encoded.isNullOrBlank()) return null
        if (!encoded.startsWith(MOTION_VIDEO_URL_PREFIX)) return null
        return encoded.removePrefix(MOTION_VIDEO_URL_PREFIX).trim().takeIf { it.isNotBlank() }
    }

    fun isJpegBytes(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8
    }

    /**
     * Membangun payload XMP hibrida Google Motion Photo v1 (`MicroVideo`) + v2 (`Container:Directory`)
     * agar kompatibel seluas mungkin dengan galeri Android modern maupun versi lama.
     */
    fun buildMotionPhotoXmp(
        videoLengthBytes: Long,
        presentationTimestampUs: Long = 0L,
    ): String {
        val len = videoLengthBytes.coerceAtLeast(1L)
        val ts = presentationTimestampUs.coerceAtLeast(0L)
        return """
<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core 5.1.0-jc003">
  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
    <rdf:Description rdf:about=""
      xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
      xmlns:Container="http://ns.google.com/photos/1.0/container/"
      xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
      GCamera:MotionPhoto="1"
      GCamera:MotionPhotoVersion="1"
      GCamera:MotionPhotoPresentationTimestampUs="$ts"
      GCamera:MicroVideo="1"
      GCamera:MicroVideoVersion="1"
      GCamera:MicroVideoOffset="$len"
      GCamera:MicroVideoPresentationTimestampUs="$ts">
      <Container:Directory>
        <rdf:Seq>
          <rdf:li rdf:parseType="Resource">
            <Container:Item
              Item:Mime="image/jpeg"
              Item:Semantic="Primary"
              Item:Length="0"
              Item:Padding="0"/>
          </rdf:li>
          <rdf:li rdf:parseType="Resource">
            <Container:Item
              Item:Mime="video/mp4"
              Item:Semantic="MotionPhoto"
              Item:Length="$len"
              Item:Padding="0"/>
          </rdf:li>
        </rdf:Seq>
      </Container:Directory>
    </rdf:Description>
  </rdf:RDF>
</x:xmpmeta>
        """.trimIndent()
    }

    /**
     * Membungkus XML XMP ke dalam segmen JPEG APP1 (`0xFF 0xE1`).
     */
    fun buildApp1XmpSegment(xmpXml: String): ByteArray {
        val xmlBytes = xmpXml.toByteArray(Charsets.UTF_8)
        val segmentLength = 2 + XMP_HEADER_BYTES.size + xmlBytes.size
        require(segmentLength <= 0xFFFF) { "XMP APP1 segment exceeds 64KB JPEG limit" }

        val out = ByteArray(2 + segmentLength)
        out[0] = 0xFF.toByte()
        out[1] = 0xE1.toByte()
        out[2] = ((segmentLength ushr 8) and 0xFF).toByte()
        out[3] = (segmentLength and 0xFF).toByte()
        System.arraycopy(XMP_HEADER_BYTES, 0, out, 4, XMP_HEADER_BYTES.size)
        System.arraycopy(xmlBytes, 0, out, 4 + XMP_HEADER_BYTES.size, xmlBytes.size)
        return out
    }

    /**
     * Menentukan offset penyisipan segmen APP1 XMP: tepat sesudah `SOI (FF D8)`, atau sesudah
     * segmen `APP0 (FF E0)` JFIF jika ada agar header JFIF tetap berada di urutan pertama.
     */
    fun findXmpInsertionOffset(jpegBytes: ByteArray): Int {
        if (!isJpegBytes(jpegBytes)) return -1
        if (jpegBytes.size >= 6 &&
            (jpegBytes[2].toInt() and 0xFF) == 0xFF &&
            (jpegBytes[3].toInt() and 0xFF) == 0xE0
        ) {
            val app0Len = ((jpegBytes[4].toInt() and 0xFF) shl 8) or (jpegBytes[5].toInt() and 0xFF)
            val afterApp0 = 2 + 2 + app0Len
            if (app0Len >= 2 && afterApp0 < jpegBytes.size) {
                return afterApp0
            }
        }
        return 2
    }

    /**
     * Menggabungkan byte JPEG + byte MP4 di memori (juga digunakan langsung oleh unit test).
     */
    fun muxBytes(
        jpegBytes: ByteArray,
        mp4Bytes: ByteArray,
        presentationTimestampUs: Long = 0L,
    ): ByteArray? {
        if (!isJpegBytes(jpegBytes) || mp4Bytes.size < 16) return null
        val cleanJpeg = stripExistingMotionPhotoMetadata(jpegBytes)
        val insertOffset = findXmpInsertionOffset(cleanJpeg)
        if (insertOffset < 2) return null

        val app1Segment = buildApp1XmpSegment(buildMotionPhotoXmp(mp4Bytes.size.toLong(), presentationTimestampUs))
        val out = ByteArrayOutputStream(cleanJpeg.size + app1Segment.size + mp4Bytes.size)
        out.write(cleanJpeg, 0, insertOffset)
        out.write(app1Segment)
        out.write(cleanJpeg, insertOffset, cleanJpeg.size - insertOffset)
        out.write(mp4Bytes)
        return out.toByteArray()
    }

    /**
     * Menggabungkan file gambar (`.jpg`/`.webp`/`.png`) dan klip video `.mp4` ke [outputFile]
     * sebagai berkas Android Motion Photo `.jpg` tanpa mengubah piksel gambar bila sudah JPEG.
     */
    fun muxIntoMotionPhoto(
        imageFile: File,
        videoFile: File,
        outputFile: File,
        presentationTimestampUs: Long = 0L,
    ): Boolean {
        if (!imageFile.exists() || imageFile.length() < 16L) return false
        if (!videoFile.exists() || videoFile.length() < 16L) return false

        val rawImageBytes = runCatching { imageFile.readBytes() }.getOrNull() ?: return false
        val jpegBytes: ByteArray = if (isJpegBytes(rawImageBytes)) {
            stripExistingMotionPhotoMetadata(rawImageBytes)
        } else {
            val bitmap = runCatching {
                BitmapFactory.decodeByteArray(rawImageBytes, 0, rawImageBytes.size)
            }.getOrNull() ?: return false
            try {
                val baos = ByteArrayOutputStream()
                val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, 95, baos)
                if (!ok) return false
                baos.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }

        val insertOffset = findXmpInsertionOffset(jpegBytes)
        if (insertOffset < 2) return false
        val videoLength = videoFile.length()
        val app1Segment = buildApp1XmpSegment(buildMotionPhotoXmp(videoLength, presentationTimestampUs))

        return try {
            FileOutputStream(outputFile).use { fos ->
                fos.write(jpegBytes, 0, insertOffset)
                fos.write(app1Segment)
                fos.write(jpegBytes, insertOffset, jpegBytes.size - insertOffset)
                FileInputStream(videoFile).use { vis ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = vis.read(buf)
                        if (read <= 0) break
                        fos.write(buf, 0, read)
                    }
                }
                fos.flush()
            }
            outputFile.exists() && outputFile.length() >= (jpegBytes.size + videoLength)
        } catch (_: Exception) {
            outputFile.delete()
            false
        }
    }

    /**
     * Mem-parsing panjang video tertanam (dalam byte dari akhir berkas) dari payload XMP Motion Photo.
     * Mendukung Google Motion Photo v1 (`GCamera:MicroVideoOffset`) dan v2 (`Container:Directory`).
     */
    fun parseVideoLengthFromXmp(xmpXml: String): Long? {
        XMP_CONTAINER_MOTION_ITEM_REGEX.find(xmpXml)?.let { m ->
            val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
            raw.toLongOrNull()?.takeIf { it > 16L }?.let { return it }
        }
        XMP_MICRO_VIDEO_OFFSET_REGEX.find(xmpXml)?.let { m ->
            m.groupValues[1].toLongOrNull()?.takeIf { it > 16L }?.let { return it }
        }
        XMP_CONTAINER_MP4_ITEM_REGEX.find(xmpXml)?.let { m ->
            val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
            raw.toLongOrNull()?.takeIf { it > 16L }?.let { return it }
        }
        return null
    }

    /**
     * Mengekstrak string XML XMP dari segmen APP1 (`0xFF 0xE1`) pada byte awal JPEG.
     */
    fun extractXmpFromJpegHeader(headerBytes: ByteArray): String? {
        if (!isJpegBytes(headerBytes)) return null
        var pos = 2
        while (pos + 4 <= headerBytes.size) {
            if ((headerBytes[pos].toInt() and 0xFF) != 0xFF) break
            while (pos < headerBytes.size && (headerBytes[pos].toInt() and 0xFF) == 0xFF) {
                pos++
            }
            if (pos >= headerBytes.size) break
            val marker = headerBytes[pos].toInt() and 0xFF
            pos++
            if (marker == 0xDA || marker == 0xD9) break // SOS / EOI
            if (marker in 0xD0..0xD8 || marker == 0x01) continue
            if (pos + 2 > headerBytes.size) break
            val segLen = ((headerBytes[pos].toInt() and 0xFF) shl 8) or (headerBytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2) break
            val payloadStart = pos + 2
            val payloadEnd = minOf(pos + segLen, headerBytes.size)
            if (marker == 0xE1 && payloadEnd - payloadStart > XMP_HEADER_BYTES.size) {
                var matchesHeader = true
                for (i in XMP_HEADER_BYTES.indices) {
                    if (headerBytes[payloadStart + i] != XMP_HEADER_BYTES[i]) {
                        matchesHeader = false
                        break
                    }
                }
                if (matchesHeader) {
                    val xmlStart = payloadStart + XMP_HEADER_BYTES.size
                    val xml = String(headerBytes, xmlStart, payloadEnd - xmlStart, Charsets.UTF_8)
                    if (xml.contains("MotionPhoto") || xml.contains("MicroVideo")) {
                        return xml
                    }
                }
            }
            pos += segLen
        }
        return null
    }

    /**
     * Menemukan offset awal boks MP4 (`....ftyp`) tertanam pada byte penuh Motion Photo.
     * Digunakan juga oleh unit test untuk memverifikasi round-trip mux ➔ extract.
     */
    fun findEmbeddedMp4OffsetInBytes(bytes: ByteArray): Int {
        if (!isJpegBytes(bytes) || bytes.size < 64) return -1
        val headerSlice = if (bytes.size > MAX_HEADER_SCAN_BYTES) bytes.copyOf(MAX_HEADER_SCAN_BYTES) else bytes
        val xmp = extractXmpFromJpegHeader(headerSlice)
        if (xmp != null) {
            val videoLen = parseVideoLengthFromXmp(xmp)?.toInt()
            if (videoLen != null && videoLen in 32 until bytes.size) {
                val expectedStart = bytes.size - videoLen
                val verified = findFtypBoxNear(bytes, expectedStart, windowBytes = 64)
                if (verified >= 0) return verified
            }
        }
        // Fallback untuk Samsung MotionPhoto_Data
        val markerIdx = indexOfBytes(bytes, SAMSUNG_MOTION_MARKER, fromIndex = 32)
        if (markerIdx >= 0) {
            val afterMarker = markerIdx + SAMSUNG_MOTION_MARKER.size
            val verified = findFtypBoxNear(bytes, afterMarker, windowBytes = 64)
            if (verified >= 0) return verified
        }
        return -1
    }

    private fun findFtypBoxNear(bytes: ByteArray, expectedStart: Int, windowBytes: Int): Int {
        val minStart = maxOf(0, expectedStart - windowBytes)
        val maxStart = minOf(bytes.size - 8, expectedStart + windowBytes)
        // Cek posisi persis terlebih dahulu
        if (expectedStart in minStart..maxStart && isFtypBoxAt(bytes, expectedStart)) {
            return expectedStart
        }
        for (idx in minStart..maxStart) {
            if (isFtypBoxAt(bytes, idx)) return idx
        }
        return -1
    }

    private fun isFtypBoxAt(bytes: ByteArray, start: Int): Boolean {
        if (start < 0 || start + 8 > bytes.size) return false
        val isFtypSig = bytes[start + 4] == FTYP_BYTES[0] &&
            bytes[start + 5] == FTYP_BYTES[1] &&
            bytes[start + 6] == FTYP_BYTES[2] &&
            bytes[start + 7] == FTYP_BYTES[3]
        if (!isFtypSig) return false
        val boxSize = ((bytes[start].toLong() and 0xFFL) shl 24) or
            ((bytes[start + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[start + 2].toLong() and 0xFFL) shl 8) or
            (bytes[start + 3].toLong() and 0xFFL)
        return boxSize in 16L..4096L
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int = 0): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        val limit = haystack.size - needle.size
        var i = fromIndex.coerceAtLeast(0)
        while (i <= limit) {
            var matched = true
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return i
            i++
        }
        return -1
    }

    /**
     * Mendeteksi dan mengekstrak klip video MP4 tertanam dari file/URI Android Motion Photo
     * (`content://`, `file://`, atau path lokal) ke direktori cache sementara agar dapat diputar
     * mulus oleh ExoPlayer di dalam penampil foto (`ImageCarouselSlide`).
     *
     * Mengembalikan `null` jika berkas bukan Motion Photo.
     */
    fun extractMotionVideoToCache(context: Context, mediaUri: String): File? {
        if (mediaUri.isBlank()) return null
        if (mediaUri.startsWith("http://", ignoreCase = true) ||
            mediaUri.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val cacheDir = File(context.cacheDir, "motion_photo_preview").apply { mkdirs() }
        val parsedUri = runCatching { Uri.parse(mediaUri) }.getOrNull() ?: return null

        val localFile: File? = when {
            mediaUri.startsWith("file://", ignoreCase = true) -> parsedUri.path?.let { File(it) }
            mediaUri.startsWith("/") -> File(mediaUri)
            else -> null
        }

        if (localFile != null && localFile.exists() && localFile.isFile) {
            val fileLen = localFile.length()
            if (fileLen < 64L) return null
            val cacheKey = hashKey("${localFile.absolutePath}:$fileLen:${localFile.lastModified()}")
            val cachedMp4 = File(cacheDir, "$cacheKey.mp4")
            if (cachedMp4.exists() && cachedMp4.length() > 32L) {
                cachedMp4.setLastModified(System.currentTimeMillis())
                return cachedMp4
            }
            val mp4Start = findEmbeddedMp4OffsetInFile(localFile, fileLen) ?: return null
            val tempMp4 = File(cacheDir, "$cacheKey.${Thread.currentThread().id}.${System.nanoTime()}.tmp")
            if (!copyFileTailToTarget(localFile, mp4Start, tempMp4)) return null
            if (!commitTempFile(tempMp4, cachedMp4)) return null
            pruneOldPreviewFiles(cacheDir, keepFile = cachedMp4)
            return cachedMp4
        }

        // content:// URI (MediaStore / SAF)
        return try {
            val resolver = context.contentResolver
            val totalLen = resolver.openAssetFileDescriptor(parsedUri, "r")?.use { afd ->
                afd.length.takeIf { it > 0L }
            }
            val headerBytes = resolver.openInputStream(parsedUri)?.use { readUpTo(it, MAX_HEADER_SCAN_BYTES) }
                ?: return null
            if (!isJpegBytes(headerBytes)) return null

            val xmp = extractXmpFromJpegHeader(headerBytes)
            val videoLen = xmp?.let { parseVideoLengthFromXmp(it) }

            val cacheKey = hashKey("$mediaUri:${totalLen ?: -1L}:${videoLen ?: -1L}")
            val cachedMp4 = File(cacheDir, "$cacheKey.mp4")
            if (cachedMp4.exists() && cachedMp4.length() > 32L) {
                cachedMp4.setLastModified(System.currentTimeMillis())
                return cachedMp4
            }

            if (totalLen != null && videoLen != null && videoLen in 32L until totalLen) {
                val expectedStart = totalLen - videoLen
                val tempMp4 = File(cacheDir, "$cacheKey.${Thread.currentThread().id}.${System.nanoTime()}.tmp")
                val extracted = resolver.openInputStream(parsedUri)?.use { input ->
                    copyStreamTailWithFtypCheck(input, expectedStart, tempMp4)
                } == true
                if (extracted && commitTempFile(tempMp4, cachedMp4)) {
                    pruneOldPreviewFiles(cacheDir, keepFile = cachedMp4)
                    return cachedMp4
                }
                tempMp4.delete()
            }

            // Fallback untuk berkas Motion Photo tanpa length AFD atau format Samsung MotionPhoto_Data
            // (batasi ukuran baca penuh <= 25 MB agar hemat memori)
            if (totalLen == null || totalLen <= 25L * 1024L * 1024L) {
                val displayName = queryDisplayName(resolver, parsedUri).orEmpty()
                val hasMotionHint = xmp != null ||
                    mediaUri.contains("_MP", ignoreCase = true) ||
                    mediaUri.contains("MVIMG", ignoreCase = true) ||
                    displayName.contains("_MP", ignoreCase = true) ||
                    displayName.contains("MVIMG", ignoreCase = true) ||
                    displayName.contains("MOTION", ignoreCase = true)
                if (!hasMotionHint) return null
                val allBytes = resolver.openInputStream(parsedUri)?.use { it.readBytes() } ?: return null
                val offset = findEmbeddedMp4OffsetInBytes(allBytes)
                if (offset < 0 || offset >= allBytes.size - 16) return null
                val tempMp4 = File(cacheDir, "$cacheKey.${Thread.currentThread().id}.${System.nanoTime()}.tmp")
                val wroteOk = try {
                    FileOutputStream(tempMp4).use { fos ->
                        fos.write(allBytes, offset, allBytes.size - offset)
                        fos.flush()
                    }
                    tempMp4.exists() && tempMp4.length() > 32L
                } catch (_: Exception) {
                    tempMp4.delete()
                    false
                }
                if (wroteOk && commitTempFile(tempMp4, cachedMp4)) {
                    pruneOldPreviewFiles(cacheDir, keepFile = cachedMp4)
                    return cachedMp4
                }
                tempMp4.delete()
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun findEmbeddedMp4OffsetInFile(file: File, fileLen: Long): Long? {
        val headerLen = minOf(fileLen, MAX_HEADER_SCAN_BYTES.toLong()).toInt()
        val header = ByteArray(headerLen)
        RandomAccessFile(file, "r").use { raf ->
            raf.readFully(header)
            if (!isJpegBytes(header)) return null
            val xmp = extractXmpFromJpegHeader(header)
            val videoLen = xmp?.let { parseVideoLengthFromXmp(it) }
            if (videoLen != null && videoLen in 32L until fileLen) {
                val expectedStart = fileLen - videoLen
                val probeStart = (expectedStart - 64L).coerceAtLeast(0L)
                val probeLen = minOf(192L, fileLen - probeStart).toInt()
                val probe = ByteArray(probeLen)
                raf.seek(probeStart)
                raf.readFully(probe)
                val localOffset = findFtypBoxNear(probe, (expectedStart - probeStart).toInt(), windowBytes = 64)
                if (localOffset >= 0) {
                    return probeStart + localOffset
                }
            }
        }
        if (fileLen <= 25L * 1024L * 1024L) {
            val allBytes = runCatching { file.readBytes() }.getOrNull() ?: return null
            val offset = findEmbeddedMp4OffsetInBytes(allBytes)
            if (offset >= 0) return offset.toLong()
        }
        return null
    }

    private fun copyFileTailToTarget(sourceFile: File, startOffset: Long, targetFile: File): Boolean {
        return try {
            RandomAccessFile(sourceFile, "r").use { raf ->
                raf.seek(startOffset)
                FileOutputStream(targetFile).use { fos ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = raf.read(buf)
                        if (read <= 0) break
                        fos.write(buf, 0, read)
                    }
                    fos.flush()
                }
            }
            targetFile.exists() && targetFile.length() > 32L
        } catch (_: Exception) {
            targetFile.delete()
            false
        }
    }

    private fun copyStreamTailWithFtypCheck(
        input: InputStream,
        expectedStart: Long,
        targetFile: File,
    ): Boolean {
        return try {
            val skipTarget = (expectedStart - 64L).coerceAtLeast(0L)
            skipExact(input, skipTarget)
            val probe = readUpTo(input, 192)
            val relExpected = (expectedStart - skipTarget).toInt()
            val ftypRel = findFtypBoxNear(probe, relExpected, windowBytes = 64)
            if (ftypRel < 0) return false

            FileOutputStream(targetFile).use { fos ->
                fos.write(probe, ftypRel, probe.size - ftypRel)
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    fos.write(buf, 0, read)
                }
                fos.flush()
            }
            targetFile.exists() && targetFile.length() > 32L
        } catch (_: Exception) {
            targetFile.delete()
            false
        }
    }

    private fun skipExact(input: InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        val discard = ByteArray(16 * 1024)
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                val read = input.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
                if (read <= 0) break
                remaining -= read
            }
        }
    }

    private fun readUpTo(input: InputStream, maxBytes: Int): ByteArray {
        val baos = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val read = input.read(buf, 0, toRead)
            if (read <= 0) break
            baos.write(buf, 0, read)
            total += read
        }
        return baos.toByteArray()
    }

    private fun commitTempFile(tempFile: File, targetFile: File): Boolean {
        if (!tempFile.exists() || tempFile.length() <= 32L) {
            tempFile.delete()
            return false
        }
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (tempFile.renameTo(targetFile)) {
            return targetFile.exists() && targetFile.length() > 32L
        }
        return try {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
            targetFile.exists() && targetFile.length() > 32L
        } catch (_: Exception) {
            tempFile.delete()
            targetFile.delete()
            false
        }
    }

    private fun queryDisplayName(resolver: android.content.ContentResolver, uri: Uri): String? {
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun stripExistingMotionPhotoMetadata(jpegBytes: ByteArray): ByteArray {
        if (!isJpegBytes(jpegBytes)) return jpegBytes
        val oldMp4Offset = findEmbeddedMp4OffsetInBytes(jpegBytes)
        val endLimit = if (oldMp4Offset > 2) oldMp4Offset else jpegBytes.size
        val out = ByteArrayOutputStream(endLimit)
        out.write(jpegBytes, 0, 2) // SOI: FF D8
        var pos = 2
        while (pos < endLimit) {
            val segStart = pos
            if ((jpegBytes[pos].toInt() and 0xFF) != 0xFF) {
                out.write(jpegBytes, pos, endLimit - pos)
                break
            }
            while (pos < endLimit && (jpegBytes[pos].toInt() and 0xFF) == 0xFF) {
                pos++
            }
            if (pos >= endLimit) {
                out.write(jpegBytes, segStart, endLimit - segStart)
                break
            }
            val marker = jpegBytes[pos].toInt() and 0xFF
            pos++
            if (marker == 0xDA || marker == 0xD9) {
                out.write(jpegBytes, segStart, endLimit - segStart)
                break
            }
            if (marker in 0xD0..0xD8 || marker == 0x01) {
                out.write(jpegBytes, segStart, pos - segStart)
                continue
            }
            if (pos + 2 > endLimit) {
                out.write(jpegBytes, segStart, endLimit - segStart)
                break
            }
            val segLen = ((jpegBytes[pos].toInt() and 0xFF) shl 8) or (jpegBytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > endLimit) {
                out.write(jpegBytes, segStart, endLimit - segStart)
                break
            }
            val segEnd = pos + segLen
            val payloadStart = pos + 2
            var isMotionXmp = false
            if (marker == 0xE1 && segEnd - payloadStart > XMP_HEADER_BYTES.size) {
                var matchesHeader = true
                for (i in XMP_HEADER_BYTES.indices) {
                    if (jpegBytes[payloadStart + i] != XMP_HEADER_BYTES[i]) {
                        matchesHeader = false
                        break
                    }
                }
                if (matchesHeader) {
                    val xmlLen = segEnd - payloadStart - XMP_HEADER_BYTES.size
                    val xml = String(jpegBytes, payloadStart + XMP_HEADER_BYTES.size, xmlLen, Charsets.UTF_8)
                    isMotionXmp = xml.contains("MotionPhoto") || xml.contains("MicroVideo")
                }
            }
            if (!isMotionXmp) {
                out.write(jpegBytes, segStart, segEnd - segStart)
            }
            pos = segEnd
        }
        return out.toByteArray()
    }

    private fun pruneOldPreviewFiles(dir: File, keepFile: File) {
        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.endsWith(".tmp") && now - f.lastModified() > 60_000L) {
                runCatching { f.delete() }
            }
        }
        val files = dir.listFiles()?.filter {
            it.isFile && !it.name.endsWith(".tmp") && it.absolutePath != keepFile.absolutePath
        } ?: return
        if (files.size < MAX_CACHED_PREVIEW_FILES) return
        files.sortedByDescending { it.lastModified() }
            .drop(MAX_CACHED_PREVIEW_FILES - 1)
            .forEach { runCatching { it.delete() } }
    }

    private fun hashKey(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
