package com.suzu.downloader.scraper

import com.suzu.downloader.sniffer.LocalZipStreamServer
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class MegaResolverTest {

    private fun encodeBase64UrlNoPad(bytes: ByteArray): String {
        return Base64.getEncoder().encodeToString(bytes)
            .replace('+', '-')
            .replace('/', '_')
            .trimEnd('=')
    }

    @Test
    fun parseMegaFileUrl_supportsModernAndLegacyFormatsAndDerivesKeyAndNonce() {
        val rawKey = ByteArray(32) { i -> (i + 1).toByte() }
        val encoded = encodeBase64UrlNoPad(rawKey)

        val modernUrl = "https://mega.nz/file/AbCdEf12#$encoded"
        val legacyUrl = "https://mega.co.nz/#!AbCdEf12!$encoded"

        assertTrue(MegaResolver.isMegaFileUrl(modernUrl))
        assertTrue(MegaResolver.isMegaFileUrl(legacyUrl))
        assertFalse(MegaResolver.isMegaFileUrl("https://mega.nz/file/AbCdEf12")) // missing #KEY

        val parsedModern = MegaResolver.parseMegaFileUrl(modernUrl)
        val parsedLegacy = MegaResolver.parseMegaFileUrl(legacyUrl)
        assertNotNull(parsedModern)
        assertNotNull(parsedLegacy)
        assertEquals("AbCdEf12", parsedModern!!.fileId)
        assertArrayEquals(parsedModern.aesKey, parsedLegacy!!.aesKey)
        assertArrayEquals(parsedModern.nonce, parsedLegacy.nonce)

        // Verifikasi XOR 16 byte pertama dengan 16 byte terakhir
        for (i in 0 until 16) {
            val expected = (rawKey[i].toInt() xor rawKey[i + 16].toInt()).toByte()
            assertEquals(expected, parsedModern.aesKey[i])
        }
        assertArrayEquals(rawKey.copyOfRange(16, 24), parsedModern.nonce)
    }

    @Test
    fun decryptAttributesName_decryptsMegaAesCbcMetadata() {
        val aesKey = ByteArray(16) { (it * 7 + 3).toByte() }
        val rawAttr = """MEGA{"n":"Episode_01_1080p.mkv"}""".toByteArray(Charsets.UTF_8)
        val paddedLen = ((rawAttr.size + 15) / 16) * 16
        val padded = rawAttr.copyOf(paddedLen)

        val encCipher = Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(ByteArray(16)))
        }
        val atEncoded = encodeBase64UrlNoPad(encCipher.doFinal(padded))

        val decrypted = MegaResolver.decryptAttributesName(atEncoded, aesKey)
        assertEquals("Episode_01_1080p.mkv", decrypted)
    }

    @Test
    fun decryptMegaSliceStream_supportsRandomAccessUnalignedOffsets() {
        val aesKey = ByteArray(16) { (it + 11).toByte() }
        val nonce = ByteArray(8) { (it + 42).toByte() }
        val plainText = ("SuzuDownloader-MEGA-AES-CTR-RandomAccess-Test-Payload-" + "0123456789ABCDEF".repeat(8))
            .toByteArray(Charsets.UTF_8)

        // Enkripsi seluruh payload dari blok 0 dengan AES-128-CTR
        val encCipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(aesKey, "AES"),
                IvParameterSpec(MegaResolver.buildCtrIv(nonce, 0L)),
            )
        }
        val cipherText = encCipher.doFinal(plainText)

        // Uji dekripsi pada offset tidak kelipatan 16 (mis. start = 23, length = 59)
        val startOffset = 23L
        val length = 59L
        val alignedStart = ((startOffset / 16L) * 16L).toInt()
        val endExclusive = (startOffset + length).toInt()
        val upstreamSlice = cipherText.copyOfRange(alignedStart, endExclusive)

        val out = ByteArrayOutputStream()
        LocalZipStreamServer.decryptMegaSliceStream(
            input = ByteArrayInputStream(upstreamSlice),
            output = out,
            aesKey = aesKey,
            nonce = nonce,
            startOffset = startOffset,
            contentLength = length,
        )

        val expectedSlice = plainText.copyOfRange(startOffset.toInt(), endExclusive)
        assertArrayEquals(expectedSlice, out.toByteArray())
    }

    @Test
    fun resolveMegaFile_parsesRpcResponseAndDecryptsFileName() {
        val rawKey = ByteArray(32) { (it + 5).toByte() }
        val encodedKey = encodeBase64UrlNoPad(rawKey)
        val megaUrl = "https://mega.nz/file/TestId99#$encodedKey"
        val parsed = MegaResolver.parseMegaFileUrl(megaUrl)!!

        val rawAttr = """MEGA{"n":"Anime_Batch.zip"}""".toByteArray(Charsets.UTF_8)
        val padded = rawAttr.copyOf(((rawAttr.size + 15) / 16) * 16)
        val encCipher = Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(parsed.aesKey, "AES"), IvParameterSpec(ByteArray(16)))
        }
        val atEncoded = encodeBase64UrlNoPad(encCipher.doFinal(padded))

        val rpcResponse = """[{"s": 52428800, "at": "$atEncoded", "g": "https://cdn.mega.test/dl/file123"}]"""
        val mockClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "application/json")
                    .body(rpcResponse.toResponseBody())
                    .build()
            }
            .build()

        val resolved = MegaResolver(mockClient).resolveMegaFile(megaUrl)
        assertEquals("Anime_Batch.zip", resolved.fileName)
        assertEquals(52428800L, resolved.fileSize)
        assertEquals("https://cdn.mega.test/dl/file123", resolved.cdnUrl)
    }
}
