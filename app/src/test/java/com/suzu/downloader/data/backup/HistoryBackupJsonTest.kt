package com.suzu.downloader.data.backup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class HistoryBackupJsonTest {

    @Test
    fun testBackupJsonSerializationAndDeserialization() {
        val rootArray = JSONArray()

        val jsonObject = JSONObject().apply {
            put("id", 42L)
            put("fileName", "test_video.mp4")
            put("platform", "TikTok")
            put("thumbnailUri", "https://example.com/thumb.jpg")
            put("mediaUri", "content://media/external/video/media/100")
            put("isVideo", true)
            put("timestamp", 1700000000000L)
            put("downloadedBytes", 1024L)
            put("totalBytes", 2048L)
            put("status", "COMPLETED")
            put("sourceUrl", "https://www.tiktok.com/@user/video/123")
            put("isAudioOnly", false)
            put("errorMessage", "")
            put("scheduledTime", 0L)
            put("networkRequirement", "ANY")
            put("directMediaUrl", "")
            put("customTitle", "Sample Video")
            put("audioUrl", "")
            put("parentTaskId", 0L)
        }
        rootArray.put(jsonObject)

        val jsonString = rootArray.toString()
        assertNotNull(jsonString)

        val parsedArray = JSONArray(jsonString)
        assertEquals(1, parsedArray.length())

        val parsedObj = parsedArray.getJSONObject(0)
        assertEquals("test_video.mp4", parsedObj.getString("fileName"))
        assertEquals("TikTok", parsedObj.getString("platform"))
        assertEquals("COMPLETED", parsedObj.getString("status"))
        assertEquals("https://www.tiktok.com/@user/video/123", parsedObj.getString("sourceUrl"))
        assertEquals("Sample Video", parsedObj.getString("customTitle"))
    }
}
