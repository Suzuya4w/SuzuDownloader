package com.suzu.downloader.downloader

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Helper checkpoint persisten untuk mesin unduhan berbasis segmen (HLS & DASH).
 * Menjamin direktori staging bersifat deterministik per tugas unduhan, memvalidasi
 * kecocokan jumlah segmen pada retry/resume, dan menulis segmen secara atomik (.part -> .tmp).
 */
object SegmentCheckpointHelper {

    const val META_FILE_NAME = "checkpoint.suzu_meta"
    private val TASK_ID_PREFIX_REGEX = Regex("^(suzu_\\d+)_.*")

    fun resolveStagingDir(destinationFile: File, cacheDir: File?, enginePrefix: String): File {
        val baseStaging = cacheDir
            ?: destinationFile.parentFile
            ?: File(System.getProperty("java.io.tmpdir") ?: ".")
        val match = TASK_ID_PREFIX_REGEX.matchEntire(destinationFile.name)
        val key = match?.groupValues?.get(1)
            ?: destinationFile.name.hashCode().toUInt().toString(16)
        return File(baseStaging, "${enginePrefix}_stage_$key")
    }

    fun cleanupStagingDir(destinationFile: File, cacheDir: File?, enginePrefix: String) {
        try {
            val dir = resolveStagingDir(destinationFile, cacheDir, enginePrefix)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Memastikan folder track (`video/` atau `audio/`) konsisten dengan checkpoint sebelumnya.
     * Jika jumlah segmen berubah, segmen lama dibersihkan agar tidak korup saat digabung.
     */
    fun prepareTrackCheckpoint(trackDir: File, trackKey: String, segmentCount: Int) {
        trackDir.mkdirs()
        val metaFile = File(trackDir, META_FILE_NAME)
        val isCompatible = if (metaFile.exists()) {
            try {
                val json = JSONObject(metaFile.readText())
                val savedCount = json.optInt("segmentCount", -1)
                val savedKey = json.optString("trackKey", "")
                savedCount == segmentCount && (savedKey == trackKey || trackKey.isBlank())
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }

        if (!isCompatible) {
            trackDir.listFiles()?.forEach { child ->
                if (child.name.endsWith(".tmp") || child.name.endsWith(".part") || child.name == META_FILE_NAME) {
                    child.delete()
                }
            }
            val meta = JSONObject().apply {
                put("trackKey", trackKey)
                put("segmentCount", segmentCount)
            }
            val tmpMeta = File(trackDir, "$META_FILE_NAME.part")
            tmpMeta.writeText(meta.toString())
            if (!tmpMeta.renameTo(metaFile)) {
                metaFile.writeText(meta.toString())
                tmpMeta.delete()
            }
        }
    }

    fun writeBytesAtomically(targetFile: File, data: ByteArray) {
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
        FileOutputStream(partFile).use { out ->
            out.write(data)
            out.flush()
        }
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!partFile.renameTo(targetFile)) {
            partFile.copyTo(targetFile, overwrite = true)
            partFile.delete()
        }
    }
}
