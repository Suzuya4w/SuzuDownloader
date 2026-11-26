package com.suzu.downloader.scraper

import androidx.annotation.Keep
import java.io.File

/**
 * Bridge JNI ke modul native minimal `libsuzu_rar_jni.so` (berbasis libarchive, lisensi BSD-2-Clause)
 * sebagai jalur fallback untuk arsip `.rar` terkompresi (`-m1`–`-m5`) atau solid.
 *
 * Arsip RAR mode *Store* (`-m0`) tetap ditangani langsung oleh [RemoteRarReader] (Pure Kotlin)
 * tanpa menyentuh JNI maupun disk cache.
 */
@Keep
object RarArchiveBridge {

    private var isLibraryLoaded = false

    init {
        try {
            System.loadLibrary("suzu_rar_jni")
            isLibraryLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            isLibraryLoaded = false
        }
    }

    fun isAvailable(): Boolean = isLibraryLoaded

    enum class StreamResult(val code: Int) {
        OK(0),
        CANCELLED(-1),
        NOT_FOUND(-2),
        ENCRYPTED(-3),
        ARCHIVE_ERROR(-4),
        IO_ERROR(-5);

        companion object {
            fun fromCode(code: Int): StreamResult {
                return entries.firstOrNull { it.code == code } ?: ARCHIVE_ERROR
            }
        }
    }

    @Keep
    interface RarStreamCallback {
        @Keep
        fun read(buffer: ByteArray): Int

        @Keep
        fun seek(offset: Long, whence: Int): Long

        @Keep
        fun onBytesWritten(totalWritten: Long): Boolean
    }

    fun streamEntryToFile(
        callback: RarStreamCallback,
        targetEntryName: String,
        outputFile: File,
    ): StreamResult {
        if (!isLibraryLoaded) return StreamResult.ARCHIVE_ERROR
        outputFile.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
        }
        val code = nativeStreamEntryToFile(callback, targetEntryName, outputFile.absolutePath)
        return StreamResult.fromCode(code)
    }

    @JvmStatic
    @Keep
    external fun nativeStreamEntryToFile(
        callback: RarStreamCallback,
        targetEntryName: String,
        outputPath: String,
    ): Int
}
