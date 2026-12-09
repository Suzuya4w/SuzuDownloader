package com.suzu.downloader.data.media

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import org.json.JSONObject

/**
 * Mengelola pembacaan dan penulisan indeks riwayat tautan (`suzu_history_auto.json`)
 * pada folder kustom SAF (Storage Access Framework) pengguna.
 */
object SafHistoryHelper {

    private const val TAG = "SafHistoryHelper"
    private const val HISTORY_FILE_NAME = "suzu_history_auto.json"

    fun recordSafDownloadHistory(
        context: Context,
        treeUriString: String,
        fileName: String,
        sourceUrl: String?,
        platform: String = "Direct",
    ) {
        if (treeUriString.isBlank() || fileName.isBlank() || sourceUrl.isNullOrBlank()) return
        try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var existingFileUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameCol)
                        if (name.equals(HISTORY_FILE_NAME, ignoreCase = true)) {
                            val childDocId = cursor.getString(idCol)
                            existingFileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                            break
                        }
                    }
                }
            }

            val rootJson = if (existingFileUri != null) {
                try {
                    resolver.openInputStream(existingFileUri!!)?.use { inputStream ->
                        val text = inputStream.bufferedReader(Charsets.UTF_8).readText()
                        if (text.isNotBlank()) JSONObject(text) else JSONObject()
                    } ?: JSONObject()
                } catch (_: Exception) {
                    JSONObject()
                }
            } else {
                JSONObject()
            }

            val normKey = fileName.lowercase().trim()
            val entry = JSONObject().apply {
                put("sourceUrl", sourceUrl)
                put("platform", platform)
                put("timestamp", System.currentTimeMillis())
            }
            rootJson.put(normKey, entry)

            val targetUri = existingFileUri ?: run {
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                DocumentsContract.createDocument(
                    resolver,
                    parentDocUri,
                    "application/json",
                    HISTORY_FILE_NAME,
                )
            } ?: return

            resolver.openOutputStream(targetUri, "wt")?.use { outputStream ->
                outputStream.writer(Charsets.UTF_8).use { writer ->
                    writer.write(rootJson.toString(2))
                    writer.flush()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal auto-mirroring riwayat ke SAF: ${e.message}")
        }
    }

    fun readSafHistoryIndex(context: Context, treeUriString: String): Map<String, String> {
        if (treeUriString.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var targetUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameCol)
                        if (name.equals(HISTORY_FILE_NAME, ignoreCase = true)) {
                            val childDocId = cursor.getString(idCol)
                            targetUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                            break
                        }
                    }
                }
            }

            if (targetUri != null) {
                resolver.openInputStream(targetUri!!)?.use { inputStream ->
                    val text = inputStream.bufferedReader(Charsets.UTF_8).readText()
                    if (text.isNotBlank()) {
                        val json = JSONObject(text)
                        val keys = json.keys()
                        while (keys.hasNext()) {
                            val key = keys.next()
                            val obj = json.optJSONObject(key)
                            val url = obj?.optString("sourceUrl") ?: json.optString(key)
                            if (!url.isNullOrBlank()) {
                                result[key.lowercase().trim()] = url
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal membaca indeks riwayat SAF: ${e.message}")
        }
        return result
    }

    fun renameSafDownloadHistory(
        context: Context,
        treeUriString: String,
        oldFileName: String,
        newFileName: String,
        fallbackSourceUrl: String? = null,
        fallbackPlatform: String = "Direct",
    ) {
        if (treeUriString.isBlank() || oldFileName.isBlank() || newFileName.isBlank()) return
        val oldNorm = oldFileName.lowercase().trim()
        val newNorm = newFileName.lowercase().trim()
        if (oldNorm == newNorm) return
        try {
            val resolver = context.contentResolver
            val treeUri = Uri.parse(treeUriString)
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)

            var existingFileUri: Uri? = null
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idCol != -1 && nameCol != -1) {
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(nameCol)
                        if (name.equals(HISTORY_FILE_NAME, ignoreCase = true)) {
                            val childDocId = cursor.getString(idCol)
                            existingFileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                            break
                        }
                    }
                }
            }

            val rootJson = if (existingFileUri != null) {
                try {
                    resolver.openInputStream(existingFileUri!!)?.use { inputStream ->
                        val text = inputStream.bufferedReader(Charsets.UTF_8).readText()
                        if (text.isNotBlank()) JSONObject(text) else JSONObject()
                    } ?: JSONObject()
                } catch (_: Exception) {
                    JSONObject()
                }
            } else {
                JSONObject()
            }

            val oldEntry = rootJson.optJSONObject(oldNorm)
            val oldUrl = oldEntry?.optString("sourceUrl")?.takeIf { it.isNotBlank() }
                ?: rootJson.optString(oldNorm).takeIf { it.startsWith("http", ignoreCase = true) }
                ?: fallbackSourceUrl?.takeIf { it.isNotBlank() }
            if (oldUrl.isNullOrBlank()) return

            val platform = oldEntry?.optString("platform")?.takeIf { it.isNotBlank() } ?: fallbackPlatform
            val entry = JSONObject().apply {
                put("sourceUrl", oldUrl)
                put("platform", platform)
                put("timestamp", System.currentTimeMillis())
            }
            rootJson.remove(oldNorm)
            rootJson.put(newNorm, entry)

            val targetUri = existingFileUri ?: run {
                val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                DocumentsContract.createDocument(
                    resolver,
                    parentDocUri,
                    "application/json",
                    HISTORY_FILE_NAME,
                )
            } ?: return

            resolver.openOutputStream(targetUri, "wt")?.use { outputStream ->
                outputStream.writer(Charsets.UTF_8).use { writer ->
                    writer.write(rootJson.toString(2))
                    writer.flush()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal memindahkan indeks riwayat SAF: ${e.message}")
        }
    }
}
