package com.suzu.downloader.downloader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Penggabung foto statis (`.jpg`/`.webp`/`.png`) + klip video gerak (`.mp4`) menjadi
 * berkas **Android Motion Photo (`.jpg`)** standar Google Motion Photo v1 + v2
 * (`GCamera:MotionPhoto` + `GCamera:MicroVideo` + `Container:Directory`) yang dikenali
 * oleh Google Photos, Galeri Samsung One UI, dan Galeri Xiaomi HyperOS/MIUI.
 */
object MotionPhotoMuxer {

    const val MOTION_VIDEO_URL_PREFIX = "motion_video:"
    private val XMP_HEADER_BYTES = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.US_ASCII)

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
    fun buildMotionPhotoXmp(videoLengthBytes: Long): String {
        val len = videoLengthBytes.coerceAtLeast(1L)
        return """
<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core 5.1.0-jc003">
  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
    <rdf:Description rdf:about=""
      xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
      xmlns:Container="http://ns.google.com/photos/1.0/container/"
      xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
      GCamera:MotionPhoto="1"
      GCamera:MotionPhotoVersion="1"
      GCamera:MotionPhotoPresentationTimestampUs="0"
      GCamera:MicroVideo="1"
      GCamera:MicroVideoVersion="1"
      GCamera:MicroVideoOffset="$len"
      GCamera:MicroVideoPresentationTimestampUs="0">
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
    fun muxBytes(jpegBytes: ByteArray, mp4Bytes: ByteArray): ByteArray? {
        if (!isJpegBytes(jpegBytes) || mp4Bytes.size < 16) return null
        val insertOffset = findXmpInsertionOffset(jpegBytes)
        if (insertOffset < 2) return null

        val app1Segment = buildApp1XmpSegment(buildMotionPhotoXmp(mp4Bytes.size.toLong()))
        val out = ByteArrayOutputStream(jpegBytes.size + app1Segment.size + mp4Bytes.size)
        out.write(jpegBytes, 0, insertOffset)
        out.write(app1Segment)
        out.write(jpegBytes, insertOffset, jpegBytes.size - insertOffset)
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
    ): Boolean {
        if (!imageFile.exists() || imageFile.length() < 16L) return false
        if (!videoFile.exists() || videoFile.length() < 16L) return false

        val rawImageBytes = runCatching { imageFile.readBytes() }.getOrNull() ?: return false
        val jpegBytes: ByteArray = if (isJpegBytes(rawImageBytes)) {
            rawImageBytes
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
        val app1Segment = buildApp1XmpSegment(buildMotionPhotoXmp(videoLength))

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
}
