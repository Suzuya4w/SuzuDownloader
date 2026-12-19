package com.suzu.downloader.sniffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class RarRelayClientTest {

    @Test
    fun parseHostAndPort_handlesSchemesAndDefaultPort() {
        assertEquals("192.168.1.10" to 8765, RarRelayClient.parseHostAndPort("192.168.1.10"))
        assertEquals("192.168.1.10" to 9000, RarRelayClient.parseHostAndPort("192.168.1.10:9000"))
        assertEquals("192.168.1.10" to 8765, RarRelayClient.parseHostAndPort("http://192.168.1.10:8765/"))
        assertEquals("10.0.0.5" to 8765, RarRelayClient.parseHostAndPort("  https://10.0.0.5/health "))
        assertNull(RarRelayClient.parseHostAndPort(""))
        assertNull(RarRelayClient.parseHostAndPort("192.168.1.10:99999"))
    }

    @Test
    fun isPrivateLanHost_allowsOnlyPrivateAndLoopbackAddresses() {
        assertTrue(RarRelayClient.isPrivateLanHost("127.0.0.1"))
        assertTrue(RarRelayClient.isPrivateLanHost("192.168.1.25"))
        assertTrue(RarRelayClient.isPrivateLanHost("10.0.0.2"))
        assertTrue(RarRelayClient.isPrivateLanHost("172.16.5.10"))
        assertTrue(RarRelayClient.isPrivateLanHost("100.80.12.34")) // Tailscale CGNAT
        assertFalse(RarRelayClient.isPrivateLanHost("8.8.8.8"))
        assertFalse(RarRelayClient.isPrivateLanHost("1.1.1.1"))
    }

    @Test
    fun parseDiscoveryPayload_parsesValidJsonAndRejectsForeignPayload() {
        val json = """{"app":"suzu-rar-relay","version":1,"host":"DESKTOP-SUZU","port":8765,"extractor":"UnRAR","freeMb":51200}"""
        val relay = RarRelayClient.parseDiscoveryPayload(json, "192.168.1.50")
        assertNotNull(relay)
        assertEquals("192.168.1.50", relay?.host)
        assertEquals(8765, relay?.port)
        assertEquals("DESKTOP-SUZU", relay?.hostName)
        assertEquals("UnRAR", relay?.extractor)
        assertEquals(51200L, relay?.freeMb)

        assertNull(RarRelayClient.parseDiscoveryPayload("""{"app":"other-app"}""", "192.168.1.50"))
    }

    @Test
    fun pingAndPcRelaySession_streamsSlicesOverLocalLoopback() {
        val payload = ByteArray(1024) { ((it * 7 + 3) and 0xFF).toByte() }
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val exec = Executors.newCachedThreadPool()
        val serverThread = Thread {
            while (!server.isClosed) {
                try {
                    val sock = server.accept()
                    exec.execute {
                        sock.use { s ->
                            val input = s.getInputStream().buffered()
                            val firstLine = RarRelayClient.readAsciiLine(input) ?: return@use
                            val parts = firstLine.split(' ')
                            val method = parts[0]
                            val path = parts[1].substringBefore('?')
                            var contentLen = 0
                            while (true) {
                                val line = RarRelayClient.readAsciiLine(input) ?: break
                                if (line.isEmpty()) break
                                if (line.lowercase().startsWith("content-length:")) {
                                    contentLen = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            if (contentLen > 0) {
                                input.readNBytes(contentLen)
                            }
                            val out = s.getOutputStream()
                            when {
                                method == "GET" && path == "/health" -> {
                                    val body = """{"ok":true,"host":"TEST-PC","extractor":"UnRAR","freeMb":9999}"""
                                    writeJson(out, body)
                                }
                                method == "POST" && path == "/api/session" -> {
                                    val body = """{"sessionId":"sess1","writtenBytes":1024,"totalBytes":1024,"downloadedBytes":1024,"completed":true,"error":null}"""
                                    writeJson(out, body)
                                }
                                method == "GET" && path == "/api/progress/sess1" -> {
                                    val body = """{"sessionId":"sess1","writtenBytes":1024,"totalBytes":1024,"downloadedBytes":1024,"completed":true,"error":null}"""
                                    writeJson(out, body)
                                }
                                method == "GET" && path == "/api/stream/sess1" -> {
                                    val slice = payload.copyOfRange(100, 300)
                                    val head = "HTTP/1.1 206 Partial Content\r\nContent-Length: ${slice.size}\r\nConnection: close\r\n\r\n"
                                    out.write(head.toByteArray(StandardCharsets.US_ASCII))
                                    out.write(slice)
                                    out.flush()
                                }
                                method == "DELETE" -> {
                                    writeJson(out, """{"ok":true}""")
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val relay = RarRelayClient.pingRelay("127.0.0.1", port, timeoutMs = 2000)
            assertNotNull(relay)
            assertEquals("TEST-PC", relay?.hostName)

            // Pastikan resolveActiveRelay memprioritaskan PC yang dipilih/di-pin pengguna
            RarRelayClient.invalidateCache()
            val resolvedPinned = RarRelayClient.resolveActiveRelay(
                manualHostInput = "127.0.0.1:$port",
                forceRefresh = true,
            )
            assertNotNull(resolvedPinned)
            assertEquals("TEST-PC", resolvedPinned?.hostName)
            assertEquals(port, resolvedPinned?.port)

            var observedError: String? = null
            val session = PcRelayRollingSession(
                token = "tok123",
                relay = relay!!,
                entryName = "Ep01.mkv",
                expectedSize = payload.size.toLong(),
                remoteUrl = "https://example.com/test.rar",
                headers = emptyMap(),
                headerOffset = 0L,
                dataOffset = 0L,
                compressedSize = 512L,
                isSolidArchive = false,
                producerExecutor = exec,
                onProgressUpdate = { _, _, _, err ->
                    if (err != null && err != "Dibatalkan") observedError = err
                },
            )
            val out = ByteArrayOutputStream()
            session.streamSlice(100L, 299L, out)
            val received = out.toByteArray()
            assertEquals(200, received.size)
            assertTrue(payload.copyOfRange(100, 300).contentEquals(received))
            assertNull(observedError)
            session.cancel()
        } finally {
            server.close()
            exec.shutdownNow()
        }
    }

    @Test
    fun pcRelaySession_autoResumesMidStreamSocketDropAndIngestsClusters() {
        val payload = ByteArray(1024) { ((it * 13 + 5) and 0xFF).toByte() }
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val exec = Executors.newCachedThreadPool()
        val streamAttempts = java.util.concurrent.atomic.AtomicInteger(0)
        val serverThread = Thread {
            while (!server.isClosed) {
                try {
                    val sock = server.accept()
                    exec.execute {
                        sock.use { s ->
                            val input = s.getInputStream().buffered()
                            val firstLine = RarRelayClient.readAsciiLine(input) ?: return@use
                            val parts = firstLine.split(' ')
                            val method = parts[0]
                            val path = parts[1].substringBefore('?')
                            var contentLen = 0
                            var rangeHdr: String? = null
                            while (true) {
                                val line = RarRelayClient.readAsciiLine(input) ?: break
                                if (line.isEmpty()) break
                                if (line.lowercase().startsWith("content-length:")) {
                                    contentLen = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                } else if (line.lowercase().startsWith("range:")) {
                                    rangeHdr = line.substringAfter(':').trim()
                                }
                            }
                            if (contentLen > 0) {
                                input.readNBytes(contentLen)
                            }
                            val out = s.getOutputStream()
                            when {
                                method == "POST" && path == "/api/session" -> {
                                    val body = """{"sessionId":"sess2","writtenBytes":1024,"totalBytes":1024,"downloadedBytes":1024,"completed":true,"clusterIndexSupported":true,"clusters":[[0,64],[5000,320],[10000,640]],"error":""}"""
                                    writeJson(out, body)
                                }
                                method == "GET" && path == "/api/progress/sess2" -> {
                                    val body = """{"sessionId":"sess2","writtenBytes":1024,"totalBytes":1024,"downloadedBytes":1024,"completed":true,"clusterIndexSupported":true,"clusters":[],"error":""}"""
                                    writeJson(out, body)
                                }
                                method == "GET" && path == "/api/stream/sess2" -> {
                                    val rangeSpec = rangeHdr?.substringAfter("bytes=") ?: "0-1023"
                                    val rStart = rangeSpec.substringBefore('-').toInt()
                                    val rEnd = rangeSpec.substringAfter('-').toInt()
                                    val fullSlice = payload.copyOfRange(rStart, rEnd + 1)
                                    val attempt = streamAttempts.incrementAndGet()
                                    val head = "HTTP/1.1 206 Partial Content\r\nContent-Length: ${fullSlice.size}\r\nConnection: close\r\n\r\n"
                                    out.write(head.toByteArray(StandardCharsets.US_ASCII))
                                    if (attempt == 1) {
                                        // Simulasikan koneksi LAN putus di tengah jalan (hanya kirim 70 byte dari 200 byte!)
                                        out.write(fullSlice, 0, minOf(70, fullSlice.size))
                                        out.flush()
                                    } else {
                                        out.write(fullSlice)
                                        out.flush()
                                    }
                                }
                                method == "DELETE" -> {
                                    writeJson(out, """{"ok":true}""")
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val relay = RarRelayClient.DiscoveredRelay(host = "127.0.0.1", port = port, hostName = "TEST-PC")
            val session = PcRelayRollingSession(
                token = "tok_resume",
                relay = relay,
                entryName = "Ep02.mkv",
                expectedSize = payload.size.toLong(),
                remoteUrl = "https://example.com/test.rar",
                headers = emptyMap(),
                headerOffset = 0L,
                dataOffset = 0L,
                compressedSize = 512L,
                isSolidArchive = false,
                producerExecutor = exec,
                onProgressUpdate = { _, _, _, _ -> },
            )
            val out = ByteArrayOutputStream()
            session.streamSlice(100L, 299L, out)
            val received = out.toByteArray()
            assertEquals(200, received.size)
            assertTrue(payload.copyOfRange(100, 300).contentEquals(received))
            assertTrue("Should have reconnected after mid-stream drop", streamAttempts.get() >= 2)

            // Verifikasi indeks Cluster dari PC Relay ikut terisi
            assertTrue(session.supportsProgressiveClusterSeek())
            assertEquals(10_000_000L, session.getMaxIndexedTimeUs())
            val seekPts = session.findClusterSeekPoints(7_000_000L)
            assertNotNull(seekPts)
            assertEquals(5_000_000L, seekPts?.first?.timeUs)
            assertEquals(320L, seekPts?.first?.byteOffset)
            assertEquals(10_000_000L, seekPts?.second?.timeUs)
            assertEquals(640L, seekPts?.second?.byteOffset)

            session.cancel()
        } finally {
            server.close()
            exec.shutdownNow()
        }
    }

    @Test
    fun pcRelaySession_fastPullLocalMirrorSurvivesPcServerShutdown() {
        val payload = ByteArray(4096) { ((it * 19 + 11) and 0xFF).toByte() }
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val exec = Executors.newCachedThreadPool()
        val tempRoot = java.nio.file.Files.createTempDirectory("suzu_fast_pull_test").toFile()
        Thread {
            while (!server.isClosed) {
                try {
                    val sock = server.accept()
                    exec.execute {
                        sock.use { s ->
                            val input = s.getInputStream().buffered()
                            val firstLine = RarRelayClient.readAsciiLine(input) ?: return@use
                            val parts = firstLine.split(' ')
                            val method = parts[0]
                            val path = parts[1].substringBefore('?')
                            var contentLen = 0
                            var rangeHdr: String? = null
                            while (true) {
                                val line = RarRelayClient.readAsciiLine(input) ?: break
                                if (line.isEmpty()) break
                                if (line.lowercase().startsWith("content-length:")) {
                                    contentLen = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                } else if (line.lowercase().startsWith("range:")) {
                                    rangeHdr = line.substringAfter(':').trim()
                                }
                            }
                            if (contentLen > 0) input.readNBytes(contentLen)
                            val out = s.getOutputStream()
                            when {
                                method == "POST" && path == "/api/session" -> {
                                    writeJson(out, """{"sessionId":"sess_fp","writtenBytes":4096,"totalBytes":4096,"downloadedBytes":4096,"completed":true,"clusterIndexSupported":false,"error":""}""")
                                }
                                method == "GET" && path == "/api/progress/sess_fp" -> {
                                    writeJson(out, """{"sessionId":"sess_fp","writtenBytes":4096,"totalBytes":4096,"downloadedBytes":4096,"completed":true,"clusterIndexSupported":false,"error":""}""")
                                }
                                method == "GET" && path == "/api/stream/sess_fp" -> {
                                    val rangeSpec = rangeHdr?.substringAfter("bytes=") ?: "0-4095"
                                    val rStart = rangeSpec.substringBefore('-').toInt()
                                    val rEnd = rangeSpec.substringAfter('-').toInt()
                                    val slice = payload.copyOfRange(rStart, rEnd + 1)
                                    val head = "HTTP/1.1 206 Partial Content\r\nContent-Length: ${slice.size}\r\nConnection: close\r\n\r\n"
                                    out.write(head.toByteArray(StandardCharsets.US_ASCII))
                                    out.write(slice)
                                    out.flush()
                                }
                                method == "DELETE" -> writeJson(out, """{"ok":true}""")
                            }
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val relay = RarRelayClient.DiscoveredRelay(host = "127.0.0.1", port = port, hostName = "TEST-PC")
            val session = PcRelayRollingSession(
                token = "tok_fp",
                relay = relay,
                entryName = "Ep05.mkv",
                expectedSize = payload.size.toLong(),
                remoteUrl = "https://example.com/test.rar",
                headers = emptyMap(),
                headerOffset = 0L,
                dataOffset = 0L,
                compressedSize = 2048L,
                isSolidArchive = false,
                producerExecutor = exec,
                localMirrorCacheDir = tempRoot,
                onProgressUpdate = { _, _, _, _ -> },
            )
            session.ensureStarted()

            // Tunggu fast-pull selesai menyedot file ke cache lokal HP
            val deadline = System.currentTimeMillis() + 5000L
            while (!session.isLocalMirrorCompleted() && System.currentTimeMillis() < deadline) {
                Thread.sleep(30L)
            }
            assertTrue("Fast-Pull local mirror should complete", session.isLocalMirrorCompleted())
            assertNotNull(session.getCompletedLocalCacheFile())

            // MATIKAN SERVER PC RELAY! Stream harus tetap 100% jalan dari cache lokal HP!
            server.close()

            val out = ByteArrayOutputStream()
            session.streamSlice(500L, 1999L, out)
            val received = out.toByteArray()
            assertEquals(1500, received.size)
            assertTrue(payload.copyOfRange(500, 2000).contentEquals(received))
            assertFalse(session.isCancelledOrFailed())

            session.cancel()
            assertNull(session.getCompletedLocalCacheFile())
        } finally {
            try { server.close() } catch (_: Exception) {}
            exec.shutdownNow()
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun castDiscoveryAndStatusParsing_extractsPlayersAndState() {
        val discoveryJson = """
            {"app":"suzu-rar-relay","version":3,"host":"DESKTOP-SUZU","port":8765,"extractor":"libarchive","freeMb":51200,"castSupported":true,"availablePlayers":["mpv","vlc","browser"]}
        """.trimIndent()
        val parsed = RarRelayClient.parseDiscoveryPayload(discoveryJson, "192.168.1.25")
        assertNotNull(parsed)
        assertTrue(parsed!!.castSupported)
        assertEquals(listOf("mpv", "vlc", "browser"), parsed.availablePlayers)

        val statusJson = """
            {
              "active":true,
              "castId":"abc123",
              "player":"mpv",
              "availablePlayers":["mpv","vlc","browser"],
              "title":"Ep03.mkv",
              "currentIndex":2,
              "totalItems":12,
              "positionSec":124.5,
              "durationSec":1420.0,
              "paused":false,
              "speed":1.25,
              "volume":85,
              "muted":false,
              "ended":false,
              "subTracks":[
                {"id":"1","label":"Indonesia • IND","lang":"ind","selected":true},
                {"id":"2","label":"English • ENG","lang":"eng","selected":false}
              ],
              "audioTracks":[
                {"id":"1","label":"Japanese • JPN","lang":"jpn","selected":true},
                {"id":"2","label":"English • ENG","lang":"eng","selected":false}
              ],
              "error":null
            }
        """.trimIndent()
        val st = RarRelayClient.parseCastStatus(statusJson)
        assertNotNull(st)
        assertTrue(st!!.active)
        assertEquals("mpv", st.player)
        assertEquals("Ep03.mkv", st.title)
        assertEquals(2, st.currentIndex)
        assertEquals(12, st.totalItems)
        assertEquals(124.5, st.positionSec, 0.01)
        assertEquals(1420.0, st.durationSec, 0.01)
        assertEquals(1.25, st.speed, 0.01)
        assertEquals(85, st.volume)
        assertEquals(2, st.subTracks.size)
        assertTrue(st.subTracks[0].selected)
        assertEquals("Indonesia • IND", st.subTracks[0].label)
        assertEquals(2, st.audioTracks.size)
        assertEquals("Japanese • JPN", st.audioTracks[0].label)
        assertNull(st.error)
    }

    @Test
    fun slowRelaySpeedMonitor_detectsSustainedSlownessAndRecovers() {
        val monitor = SlowRelaySpeedMonitor(
            warmupMs = 6_000L,
            windowMs = 8_000L,
            slowThresholdBytesPerSec = 150L * 1024L,
            recoveryThresholdBytesPerSec = 300L * 1024L,
            startNowMs = 0L,
        )

        // During 6s warmup: never triggers slow detection
        assertFalse(monitor.record(0L, isCompleted = false, nowMs = 3_000L).isSlow)
        assertFalse(monitor.record(50L * 1024L, isCompleted = false, nowMs = 5_900L).isSlow)

        // Warmup ends at 6s; window starts at 6s with 50 KB
        assertFalse(monitor.record(50L * 1024L, isCompleted = false, nowMs = 6_000L).isSlow)

        // Over next 8s (t=14s), only +400 KB arrives (~50 KB/s < 150 KB/s) -> slow detected!
        val slowSample = monitor.record(450L * 1024L, isCompleted = false, nowMs = 14_000L)
        assertTrue(slowSample.isSlow)
        assertTrue(slowSample.speedBytesPerSec < 150L * 1024L)

        // Next 8s (t=22s), speed rises to +3.2 MB (~400 KB/s >= 300 KB/s) -> recovers!
        val recoveredSample = monitor.record(450L * 1024L + 3200L * 1024L, isCompleted = false, nowMs = 22_000L)
        assertFalse(recoveredSample.isSlow)
        assertTrue(recoveredSample.speedBytesPerSec >= 300L * 1024L)

        // Completion clears slow flag immediately
        assertFalse(monitor.record(5_000_000L, isCompleted = true, nowMs = 23_000L).isSlow)
    }

    @Test
    fun localLanMediaServer_parsesValidAndSuffixByteRanges() {
        assertEquals(0L to 99L, LocalLanMediaServer.parseByteRange("bytes=0-99", 1000L))
        assertEquals(500L to 999L, LocalLanMediaServer.parseByteRange("bytes=500-", 1000L))
        assertEquals(900L to 999L, LocalLanMediaServer.parseByteRange("bytes=-100", 1000L))
        assertNull(LocalLanMediaServer.parseByteRange("bytes=1200-1500", 1000L))
        assertNull(LocalLanMediaServer.parseByteRange("invalid", 1000L))
    }

    @Test
    fun parseDiscoveryPayload_readsPcTransferSupportedFlag() {
        val raw = """
            {"app":"suzu-rar-relay","version":5,"host":"MY-PC","port":8765,"extractor":"libarchive","freeMb":2048,"castSupported":true,"pcTransferSupported":true,"availablePlayers":["mpv","browser"],"authRequired":false}
        """.trimIndent()
        val parsed = RarRelayClient.parseDiscoveryPayload(raw, "192.168.1.50")
        assertNotNull(parsed)
        assertTrue(parsed!!.pcTransferSupported)
        assertTrue(parsed.castSupported)
        assertEquals("MY-PC", parsed.hostName)
    }

    @Test
    fun pcTransferApis_saveRarDownloadAndStreamingUploadWorkOverLanSocket() {
        val uploadedBytes = java.util.concurrent.atomic.AtomicReference<ByteArray>(ByteArray(0))
        val receivedUploadFilename = java.util.concurrent.atomic.AtomicReference("")
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val exec = Executors.newCachedThreadPool()

        Thread {
            while (!server.isClosed) {
                try {
                    val sock = server.accept()
                    exec.execute {
                        sock.use { s ->
                            val input = s.getInputStream().buffered()
                            val firstLine = RarRelayClient.readAsciiLine(input) ?: return@use
                            val parts = firstLine.split(' ')
                            val method = parts[0]
                            val fullPath = parts[1]
                            val path = fullPath.substringBefore('?')
                            var contentLen = 0
                            var filenameHdr = ""
                            while (true) {
                                val line = RarRelayClient.readAsciiLine(input) ?: break
                                if (line.isEmpty()) break
                                if (line.lowercase().startsWith("content-length:")) {
                                    contentLen = line.substringAfter(':').trim().toIntOrNull() ?: 0
                                } else if (line.lowercase().startsWith("x-suzu-filename:")) {
                                    filenameHdr = line.substringAfter(':').trim()
                                }
                            }
                            val bodyBytes = if (contentLen > 0) input.readNBytes(contentLen) else ByteArray(0)
                            val out = s.getOutputStream()
                            when {
                                method == "POST" && path == "/api/session/sid99/save-to-pc" -> {
                                    writeJson(
                                        out,
                                        """{"ok":true,"immediate":true,"saveDir":"C:/Users/Test/Downloads/SuzuDownloader","task":{"taskId":"t1","filename":"Ep01.mkv","status":"completed"}}""",
                                    )
                                }
                                method == "POST" && path == "/api/pc/download" -> {
                                    writeJson(
                                        out,
                                        """{"ok":true,"saveDir":"C:/Users/Test/Downloads/SuzuDownloader","task":{"taskId":"t2","filename":"movie.mp4","status":"running"}}""",
                                    )
                                }
                                method == "POST" && path == "/api/pc/upload" -> {
                                    uploadedBytes.set(bodyBytes)
                                    receivedUploadFilename.set(java.net.URLDecoder.decode(filenameHdr, "UTF-8"))
                                    writeJson(
                                        out,
                                        """{"ok":true,"saveDir":"C:/Users/Test/Downloads/SuzuDownloader","task":{"taskId":"t3","filename":"clip 01.mp4","status":"completed"}}""",
                                    )
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            val relay = RarRelayClient.DiscoveredRelay(host = "127.0.0.1", port = port, hostName = "DESK-PC")

            val saveRes = RarRelayClient.saveRarSessionToPc(relay, "sid99", "Ep01.mkv")
            assertTrue(saveRes.ok)
            assertTrue(saveRes.immediate)
            assertEquals("Ep01.mkv", saveRes.filename)
            assertEquals("DESK-PC", saveRes.hostName)

            val dlRes = RarRelayClient.startDirectDownloadOnPc(
                relay = relay,
                url = "https://cdn.example.com/movie.mp4",
                filename = "movie.mp4",
                headers = mapOf("Referer" to "https://example.com"),
                isHls = false,
            )
            assertTrue(dlRes.ok)
            assertEquals("t2", dlRes.taskId)
            assertEquals("movie.mp4", dlRes.filename)

            val sampleData = ByteArray(10_000) { (it * 7 and 0xFF).toByte() }
            var reportedTotal = 0L
            val upRes = RarRelayClient.uploadStreamToPc(
                relay = relay,
                filename = "clip 01.mp4",
                contentLength = sampleData.size.toLong(),
                inputStream = sampleData.inputStream(),
                onProgress = { sent, total -> if (sent == total) reportedTotal = total },
            )
            assertTrue(upRes.ok)
            assertEquals("clip 01.mp4", upRes.filename)
            assertEquals("clip 01.mp4", receivedUploadFilename.get())
            assertEquals(sampleData.size.toLong(), reportedTotal)
            assertTrue(sampleData.contentEquals(uploadedBytes.get()))
        } finally {
            server.close()
            exec.shutdownNow()
        }
    }

    private fun writeJson(out: java.io.OutputStream, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(StandardCharsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }
}
