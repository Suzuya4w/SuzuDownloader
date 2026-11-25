package com.suzu.downloader.data.network

import com.suzu.downloader.data.model.DohMode
import com.suzu.downloader.data.model.NetworkConfig
import okhttp3.Dns
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

class LocalDohProxyServerTest {

    @Test
    fun readHttpHeaderBytes_preservesTrailingTlsClientHelloBytesInStream() {
        val httpHead = "CONNECT example.com:443 HTTP/1.1\r\nHost: example.com:443\r\n\r\n"
        val simulatedTlsClientHello = byteArrayOf(0x16, 0x03, 0x01, 0x00, 0x55, 0x01, 0x00, 0x00)
        val combined = httpHead.toByteArray(Charsets.US_ASCII) + simulatedTlsClientHello

        val stream = ByteArrayInputStream(combined)
        val readHeader = LocalDohProxyServer.readHttpHeaderBytes(stream)

        assertNotNull(readHeader)
        assertEquals(httpHead, String(readHeader!!, Charsets.US_ASCII))

        // Byte TLS ClientHello tepat setelah \r\n\r\n harus tetap utuh di stream!
        val remaining = stream.readBytes()
        assertArrayEquals(simulatedTlsClientHello, remaining)
    }

    @Test
    fun parseHostPort_handlesIpv4DomainAndIpv6() {
        assertEquals("example.com" to 443, LocalDohProxyServer.parseHostPort("example.com:443", 443))
        assertEquals("example.com" to 80, LocalDohProxyServer.parseHostPort("example.com", 80))
        assertEquals("2001:db8::1" to 8443, LocalDohProxyServer.parseHostPort("[2001:db8::1]:8443", 443))
    }

    @Test
    fun connectTunnel_relaysBidirectionalBytesWithoutSwallowingPayload() {
        // Echo server target lokal
        val echoServer = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val echoThread = Thread {
            try {
                echoServer.accept().use { s ->
                    val buf = ByteArray(1024)
                    val n = s.getInputStream().read(buf)
                    if (n > 0) {
                        s.getOutputStream().write(buf, 0, n)
                        s.getOutputStream().flush()
                    }
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }

        val fakeDoh = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                listOf(InetAddress.getByName("127.0.0.1"))
        }
        val proxyServer = LocalDohProxyServer(
            config = NetworkConfig(dohMode = DohMode.CLOUDFLARE),
            dohDns = fakeDoh,
        )
        val proxyPort = proxyServer.start()

        try {
            assertTrue(proxyPort > 0)
            Socket().use { client ->
                client.connect(InetSocketAddress("127.0.0.1", proxyPort), 5_000)
                val out = client.getOutputStream()
                val input = client.getInputStream()

                val connectReq = "CONNECT localhost:${echoServer.localPort} HTTP/1.1\r\nHost: localhost:${echoServer.localPort}\r\n\r\n"
                val tlsPayload = byteArrayOf(0x16, 0x03, 0x03, 0x00, 0x10, 0x41, 0x42, 0x43)

                out.write(connectReq.toByteArray(Charsets.US_ASCII))
                out.flush()

                val respHeader = LocalDohProxyServer.readHttpHeaderBytes(input)
                val statusLine = String(respHeader!!, Charsets.US_ASCII).substringBefore("\r\n")
                assertTrue(statusLine.contains("200"))

                // Kirim payload TLS setelah tunnel established
                out.write(tlsPayload)
                out.flush()

                val echoed = ByteArray(tlsPayload.size)
                var totalRead = 0
                while (totalRead < tlsPayload.size) {
                    val r = input.read(echoed, totalRead, tlsPayload.size - totalRead)
                    if (r <= 0) break
                    totalRead += r
                }
                assertArrayEquals(tlsPayload, echoed)
            }
        } finally {
            proxyServer.stop()
            echoServer.close()
            echoThread.join(1000)
        }
    }
}
