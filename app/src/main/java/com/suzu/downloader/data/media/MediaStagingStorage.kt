package com.suzu.downloader.data.media

import android.content.Context
import java.io.File

/**
 * Mengelola direktori staging sementara aplikasi untuk unduhan multi-thread dan resume checkpoint.
 */
object MediaStagingStorage {

    fun createStagingTempFile(context: Context, fileName: String, taskId: Long? = null): File {
        val baseCacheDir = context.externalCacheDir ?: context.cacheDir
        val stagingDir = File(baseCacheDir, "staging").apply {
            if (!exists()) mkdirs()
        }
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val prefix = if (taskId != null && taskId > 0L) "suzu_${taskId}_" else "suzu_"
        return File(stagingDir, "${prefix}${safeName}.tmp")
    }

    fun cleanupStagingFile(context: Context, fileName: String, taskId: Long? = null) {
        try {
            val baseCacheDir = context.externalCacheDir ?: context.cacheDir
            val stagingDir = File(baseCacheDir, "staging")
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            if (taskId != null && taskId > 0L) {
                val target = File(stagingDir, "suzu_${taskId}_${safeName}.tmp")
                if (target.exists()) target.delete()
                val meta = File(stagingDir, "suzu_${taskId}_${safeName}.tmp.suzu_meta")
                if (meta.exists()) meta.delete()
            }
            val targetNoId = File(stagingDir, "suzu_${safeName}.tmp")
            if (targetNoId.exists()) targetNoId.delete()
            val metaNoId = File(stagingDir, "suzu_${safeName}.tmp.suzu_meta")
            if (metaNoId.exists()) metaNoId.delete()
        } catch (_: Exception) {
        }
    }

    fun getStagingCacheSizeBytes(context: Context): Long {
        return try {
            val baseCacheDirs = listOfNotNull(context.externalCacheDir, context.cacheDir)
            var total = 0L
            for (dir in baseCacheDirs) {
                val stagingDir = File(dir, "staging")
                if (stagingDir.exists() && stagingDir.isDirectory) {
                    val files = stagingDir.listFiles() ?: emptyArray()
                    for (file in files) {
                        if (file.isFile) total += file.length()
                    }
                }
            }
            total
        } catch (_: Exception) {
            0L
        }
    }

    fun clearStagingCache(context: Context): Long {
        return try {
            val baseCacheDirs = listOfNotNull(context.externalCacheDir, context.cacheDir)
            var bytesFreed = 0L
            for (dir in baseCacheDirs) {
                val stagingDir = File(dir, "staging")
                if (stagingDir.exists() && stagingDir.isDirectory) {
                    val files = stagingDir.listFiles() ?: emptyArray()
                    for (file in files) {
                        val len = file.length()
                        if (file.delete()) {
                            bytesFreed += len
                        }
                    }
                }
            }
            bytesFreed
        } catch (_: Exception) {
            0L
        }
    }
}
