package com.suzu.downloader.downloader

import java.io.BufferedOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * Encoder Animated **GIF89a** murni Kotlin tanpa dependensi eksternal (0 KB bloat).
 *
 * Menggunakan:
 * - Global Color Table 256 warna (kubus RGB 6×6×6 = 216 warna + 40 tingkat abu-abu halus)
 * - Error-diffusion dithering Floyd-Steinberg untuk gradasi warna mulus tanpa banding kasar
 * - Kompresi LZW 8-bit standar dengan reset tabel otomatis (`clearCode = 256`, maks 4095)
 * - Ekstensi `NETSCAPE2.0` untuk loop tak terbatas.
 */
class AnimatedGifEncoder(
    private val width: Int,
    private val height: Int,
    rawOut: OutputStream,
) {
    private val out = BufferedOutputStream(rawOut, 32 * 1024)
    private var headerWritten = false
    private var finished = false

    private val paletteR = IntArray(256)
    private val paletteG = IntArray(256)
    private val paletteB = IntArray(256)

    init {
        require(width in 1..65535) { "Invalid GIF width: $width" }
        require(height in 1..65535) { "Invalid GIF height: $height" }
        buildGlobalPalette()
    }

    private fun buildGlobalPalette() {
        var idx = 0
        // 0..215: kubus RGB 6×6×6 seragam (0, 51, 102, 153, 204, 255)
        for (r in 0..5) {
            for (g in 0..5) {
                for (b in 0..5) {
                    paletteR[idx] = r * 51
                    paletteG[idx] = g * 51
                    paletteB[idx] = b * 51
                    idx++
                }
            }
        }
        // 216..255: 40 tingkat grayscale tambahan untuk detail bayangan & teks halus
        for (k in 0 until 40) {
            val v = ((k + 1) * 255.0 / 41.0).roundToInt().coerceIn(0, 255)
            paletteR[idx] = v
            paletteG[idx] = v
            paletteB[idx] = v
            idx++
        }
    }

    private fun writeHeaderIfNeeded() {
        if (headerWritten) return
        headerWritten = true

        // Header: "GIF89a"
        out.write('G'.code)
        out.write('I'.code)
        out.write('F'.code)
        out.write('8'.code)
        out.write('9'.code)
        out.write('a'.code)

        // Logical Screen Descriptor
        writeShortLE(width)
        writeShortLE(height)
        // Global Color Table Flag (1) | Color Res (7) | Sort (0) | GCT Size (7 -> 2^(7+1) = 256)
        out.write(0xF7)
        out.write(0) // Background color index
        out.write(0) // Pixel aspect ratio

        // Global Color Table (256 * 3 bytes)
        for (i in 0 until 256) {
            out.write(paletteR[i])
            out.write(paletteG[i])
            out.write(paletteB[i])
        }

        // Netscape 2.0 Application Extension (infinite loop)
        out.write(0x21)
        out.write(0xFF)
        out.write(11)
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(3)
        out.write(1)
        writeShortLE(0) // 0 = loop forever
        out.write(0)
    }

    /**
     * Menambahkan satu frame ARGB (`IntArray` berukuran `width * height`) dengan durasi [delayMs].
     */
    fun addFrame(argbPixels: IntArray, delayMs: Int) {
        require(!finished) { "GIF encoder already finished" }
        require(argbPixels.size >= width * height) { "Pixel buffer smaller than width*height" }
        writeHeaderIfNeeded()

        val delayCs = (delayMs / 10).coerceIn(2, 65535)
        // Graphic Control Extension
        out.write(0x21)
        out.write(0xF9)
        out.write(4)
        out.write(0x04) // disposal = do not dispose (prevents flicker)
        writeShortLE(delayCs)
        out.write(0) // transparent index (unused)
        out.write(0)

        // Image Descriptor
        out.write(0x2C)
        writeShortLE(0) // left
        writeShortLE(0) // top
        writeShortLE(width)
        writeShortLE(height)
        out.write(0) // no local color table, not interlaced

        val indexed = quantizeWithFloydSteinberg(argbPixels)
        encodeLzw(indexed)
    }

    fun finish() {
        if (finished) return
        writeHeaderIfNeeded()
        out.write(0x3B) // GIF Trailer
        out.flush()
        finished = true
    }

    private fun quantizeWithFloydSteinberg(argb: IntArray): ByteArray {
        val total = width * height
        val errR = FloatArray(total)
        val errG = FloatArray(total)
        val errB = FloatArray(total)
        for (i in 0 until total) {
            val px = argb[i]
            errR[i] = ((px ushr 16) and 0xFF).toFloat()
            errG[i] = ((px ushr 8) and 0xFF).toFloat()
            errB[i] = (px and 0xFF).toFloat()
        }

        val indices = ByteArray(total)
        var pos = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                val r = errR[pos].roundToInt().coerceIn(0, 255)
                val g = errG[pos].roundToInt().coerceIn(0, 255)
                val b = errB[pos].roundToInt().coerceIn(0, 255)

                val bestIdx = nearestPaletteIndex(r, g, b)
                indices[pos] = bestIdx.toByte()

                val dr = (r - paletteR[bestIdx]).toFloat()
                val dg = (g - paletteG[bestIdx]).toFloat()
                val db = (b - paletteB[bestIdx]).toFloat()

                // Floyd-Steinberg diffusion (7/16, 3/16, 5/16, 1/16)
                if (x + 1 < width) {
                    val i1 = pos + 1
                    errR[i1] += dr * (7f / 16f)
                    errG[i1] += dg * (7f / 16f)
                    errB[i1] += db * (7f / 16f)
                }
                if (y + 1 < height) {
                    val nextRow = pos + width
                    if (x > 0) {
                        val i2 = nextRow - 1
                        errR[i2] += dr * (3f / 16f)
                        errG[i2] += dg * (3f / 16f)
                        errB[i2] += db * (3f / 16f)
                    }
                    errR[nextRow] += dr * (5f / 16f)
                    errG[nextRow] += dg * (5f / 16f)
                    errB[nextRow] += db * (5f / 16f)
                    if (x + 1 < width) {
                        val i4 = nextRow + 1
                        errR[i4] += dr * (1f / 16f)
                        errG[i4] += dg * (1f / 16f)
                        errB[i4] += db * (1f / 16f)
                    }
                }
                pos++
            }
        }
        return indices
    }

    private fun nearestPaletteIndex(r: Int, g: Int, b: Int): Int {
        // 1. Kandidat dari kubus 6×6×6 (O(1))
        val ri = ((r * 5 + 127) / 255).coerceIn(0, 5)
        val gi = ((g * 5 + 127) / 255).coerceIn(0, 5)
        val bi = ((b * 5 + 127) / 255).coerceIn(0, 5)
        var bestIdx = ri * 36 + gi * 6 + bi
        val dr0 = r - paletteR[bestIdx]
        val dg0 = g - paletteG[bestIdx]
        val db0 = b - paletteB[bestIdx]
        var bestDist = dr0 * dr0 + dg0 * dg0 + db0 * db0

        // 2. Jika warna dekat netral/abu-abu, cek juga kandidat ramp grayscale (216..255)
        val maxC = maxOf(r, g, b)
        val minC = minOf(r, g, b)
        if (maxC - minC <= 32) {
            val luma = (r * 77 + g * 150 + b * 29) ushr 8
            val k = ((luma * 41 + 127) / 255 - 1).coerceIn(0, 39)
            val grayIdx = 216 + k
            val dr1 = r - paletteR[grayIdx]
            val dg1 = g - paletteG[grayIdx]
            val db1 = b - paletteB[grayIdx]
            val grayDist = dr1 * dr1 + dg1 * dg1 + db1 * db1
            if (grayDist < bestDist) {
                bestIdx = grayIdx
            }
        }
        return bestIdx
    }

    private fun encodeLzw(pixels: ByteArray) {
        val minCodeSize = 8
        out.write(minCodeSize)

        val clearCode = 1 shl minCodeSize // 256
        val eoiCode = clearCode + 1       // 257
        val hashSize = 5003
        val hashKeys = IntArray(hashSize) { -1 }
        val hashCodes = IntArray(hashSize)

        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1
        var maxCodeForSize = (1 shl codeSize) - 1

        val subBlock = ByteArray(256)
        var subBlockCount = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushSubBlock() {
            if (subBlockCount > 0) {
                out.write(subBlockCount)
                out.write(subBlock, 0, subBlockCount)
                subBlockCount = 0
            }
        }

        fun emitCode(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                subBlock[subBlockCount++] = (bitBuf and 0xFF).toByte()
                if (subBlockCount == 255) flushSubBlock()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        fun resetTable() {
            hashKeys.fill(-1)
            nextCode = eoiCode + 1
            codeSize = minCodeSize + 1
            maxCodeForSize = (1 shl codeSize) - 1
        }

        emitCode(clearCode)
        if (pixels.isNotEmpty()) {
            var prefix = pixels[0].toInt() and 0xFF
            for (i in 1 until pixels.size) {
                val c = pixels[i].toInt() and 0xFF
                val key = (prefix shl 8) or c
                var slot = ((c shl 4) xor prefix) % hashSize
                if (slot < 0) slot += hashSize
                val step = if (slot == 0) 1 else hashSize - slot

                var foundCode = -1
                while (hashKeys[slot] != -1) {
                    if (hashKeys[slot] == key) {
                        foundCode = hashCodes[slot]
                        break
                    }
                    slot -= step
                    if (slot < 0) slot += hashSize
                }

                if (foundCode != -1) {
                    prefix = foundCode
                } else {
                    emitCode(prefix)
                    if (nextCode <= 4095) {
                        hashKeys[slot] = key
                        hashCodes[slot] = nextCode
                        if (nextCode > maxCodeForSize && codeSize < 12) {
                            codeSize++
                            maxCodeForSize = (1 shl codeSize) - 1
                        }
                        nextCode++
                    } else {
                        emitCode(clearCode)
                        resetTable()
                    }
                    prefix = c
                }
            }
            emitCode(prefix)
        }
        emitCode(eoiCode)

        if (bitCount > 0) {
            subBlock[subBlockCount++] = (bitBuf and 0xFF).toByte()
            bitCount = 0
        }
        flushSubBlock()
        out.write(0) // Block Terminator
    }

    private fun writeShortLE(value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }
}
