package app.zhiwei.chatreview.core.share

import android.graphics.Bitmap
import android.graphics.Color
import java.io.BufferedOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * Pure-Kotlin GIF89a animated encoder with a warm-paper Zhiwei palette + 3D RGB555 LUT
 * and fast open-addressing LZW compression (zero native/MediaCodec dependencies).
 */
class AnimatedGifEncoder(
    private val width: Int,
    private val height: Int,
    private val loopCount: Int = 0, // 0 = infinite loop
) {
    private var output: BufferedOutputStream? = null
    private var started = false
    private val pixelBuffer = IntArray(width * height)
    private val indexBuffer = ByteArray(width * height)
    private val lzwHashKeys = IntArray(LZW_HASH_SIZE)
    private val lzwHashVals = IntArray(LZW_HASH_SIZE)
    private val lzwSubBlock = ByteArray(255)

    private companion object {
        const val LZW_HASH_SIZE = 8192
    }

    fun start(rawOut: OutputStream) {
        val out = BufferedOutputStream(rawOut, 32 * 1024)
        output = out
        started = true

        // 1. Header: GIF89a
        out.write('G'.code)
        out.write('I'.code)
        out.write('F'.code)
        out.write('8'.code)
        out.write('9'.code)
        out.write('a'.code)

        // 2. Logical Screen Descriptor
        writeShortLE(out, width)
        writeShortLE(out, height)
        // Packed: Global Color Table flag=1 (0x80), Color Res=7 (0x70), Sort=0, Size of GCT=7 (2^(7+1)=256)
        out.write(0xF7)
        out.write(0) // Background color index
        out.write(0) // Pixel aspect ratio

        // 3. Global Color Table (256 * 3 = 768 bytes)
        out.write(ZhiweiGifPalette.paletteBytes)

        // 4. Netscape 2.0 Application Extension for looping
        if (loopCount >= 0) {
            out.write(0x21) // Extension Introducer
            out.write(0xFF) // Application Extension Label
            out.write(11)   // Block Size
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(3)    // Sub-block size
            out.write(1)    // Sub-block ID
            writeShortLE(out, loopCount)
            out.write(0)    // Block terminator
        }
    }

    fun addFrame(bitmap: Bitmap, delayCentiseconds: Int) {
        val out = checkNotNull(output) { "AnimatedGifEncoder.start() must be called before addFrame()" }
        require(bitmap.width == width && bitmap.height == height) {
            "Frame size ${bitmap.width}x${bitmap.height} does not match GIF size ${width}x$height"
        }

        bitmap.getPixels(pixelBuffer, 0, width, 0, 0, width, height)
        ZhiweiGifPalette.quantizePixels(pixelBuffer, indexBuffer)

        // Graphic Control Extension
        out.write(0x21)
        out.write(0xF9)
        out.write(4) // Byte size
        out.write(0) // Disposal=0, no transparency
        writeShortLE(out, delayCentiseconds.coerceIn(2, 65535))
        out.write(0) // Transparent color index (unused)
        out.write(0) // Block terminator

        // Image Descriptor
        out.write(0x2C)
        writeShortLE(out, 0) // Left
        writeShortLE(out, 0) // Top
        writeShortLE(out, width)
        writeShortLE(out, height)
        out.write(0) // No local color table, not interlaced

        // LZW Image Data (minimum code size = 8 for 256-color GCT)
        writeLzwCompressed(out, indexBuffer)
    }

    fun finish() {
        val out = output ?: return
        if (started) {
            out.write(0x3B) // GIF Trailer
            out.flush()
            started = false
        }
        output = null
    }

    private fun writeShortLE(out: OutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    /**
     * Standard GIF variable-width LZW encoder (minCodeSize = 8, Clear = 256, EOI = 257, max = 4095)
     * backed by an open-addressing IntArray hash table for allocation-free encoding.
     */
    private fun writeLzwCompressed(out: OutputStream, pixels: ByteArray) {
        val minCodeSize = 8
        val clearCode = 1 shl minCodeSize // 256
        val eoiCode = clearCode + 1       // 257
        val hashMask = LZW_HASH_SIZE - 1

        val hashKeys = lzwHashKeys
        val hashVals = lzwHashVals
        hashKeys.fill(-1)

        out.write(minCodeSize)

        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1
        var maxCodeForSize = (1 shl codeSize) - 1

        var bitBuf = 0
        var bitCount = 0
        val subBlock = lzwSubBlock
        var subBlockLen = 0

        fun flushSubBlock() {
            if (subBlockLen > 0) {
                out.write(subBlockLen)
                out.write(subBlock, 0, subBlockLen)
                subBlockLen = 0
            }
        }

        fun emitCode(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
                if (subBlockLen == 255) flushSubBlock()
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
        if (pixels.isEmpty()) {
            emitCode(eoiCode)
            if (bitCount > 0) {
                subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
            }
            flushSubBlock()
            out.write(0)
            return
        }

        var prefix = pixels[0].toInt() and 0xFF
        for (i in 1 until pixels.size) {
            val k = pixels[i].toInt() and 0xFF
            val key = (prefix shl 8) or k
            var slot = ((key * 2654435761L).toInt() ushr 19) and hashMask
            var found = -1
            while (true) {
                val existingKey = hashKeys[slot]
                if (existingKey == key) {
                    found = hashVals[slot]
                    break
                }
                if (existingKey == -1) {
                    break
                }
                slot = (slot + 1) and hashMask
            }

            if (found != -1) {
                prefix = found
            } else {
                emitCode(prefix)
                if (nextCode <= 4095) {
                    hashKeys[slot] = key
                    hashVals[slot] = nextCode
                    nextCode++
                    if (nextCode - 1 > maxCodeForSize && codeSize < 12) {
                        codeSize++
                        maxCodeForSize = (1 shl codeSize) - 1
                    }
                } else {
                    emitCode(clearCode)
                    resetTable()
                }
                prefix = k
            }
        }

        emitCode(prefix)
        emitCode(eoiCode)
        if (bitCount > 0) {
            subBlock[subBlockLen++] = (bitBuf and 0xFF).toByte()
        }
        flushSubBlock()
        out.write(0) // Zero-length sub-block terminator
    }
}

/**
 * 256-color palette tailored to Zhiwei's warm-paper ink & mineral colors plus anti-aliasing ramps
 * and a uniform RGB fallback cube, indexed via a cached 32x32x32 RGB555 LUT.
 */
internal object ZhiweiGifPalette {

    val colorsArgb: IntArray
    val paletteBytes: ByteArray
    private val rgb555Lut: ByteArray

    init {
        val list = ArrayList<Int>(256)
        val seen = HashSet<Int>(512)

        fun addColor(argb: Int) {
            val opaque = argb or (0xFF shl 24)
            if (list.size < 256 && seen.add(opaque)) {
                list.add(opaque)
            }
        }

        fun addRamp(fromHex: String, toHex: String, steps: Int) {
            val c0 = Color.parseColor(fromHex)
            val c1 = Color.parseColor(toHex)
            val r0 = Color.red(c0)
            val g0 = Color.green(c0)
            val b0 = Color.blue(c0)
            val r1 = Color.red(c1)
            val g1 = Color.green(c1)
            val b1 = Color.blue(c1)
            for (s in 0..steps) {
                val t = s.toFloat() / steps.toFloat()
                val r = (r0 + (r1 - r0) * t).roundToInt().coerceIn(0, 255)
                val g = (g0 + (g1 - g0) * t).roundToInt().coerceIn(0, 255)
                val b = (b0 + (b1 - b0) * t).roundToInt().coerceIn(0, 255)
                addColor(Color.rgb(r, g, b))
            }
        }

        // Exact Zhiwei palette anchors
        val anchors = listOf(
            "#F6F3EC", "#FDFBF7", "#EFEAE0", "#E8E2D5", "#DDD5C7", "#C8BFAE",
            "#25231F", "#5E5A52", "#8A8479",
            "#3D6B5E", "#FBF9F5", "#DCEAE4", "#1E3E35",
            "#5B6B76", "#E2E7EA", "#27343D",
            "#B86B35", "#F6E5D4", "#6B3814",
            "#A8423B", "#F7DFDC", "#5E1E19",
            "#EBF2EE", "#F3EFE6", "#F1E7DD",
        )
        anchors.forEach { addColor(Color.parseColor(it)) }

        // Smooth anti-aliasing ramps from IvoryCard & bands to ink & accent strokes
        addRamp("#FDFBF7", "#25231F", 16)
        addRamp("#FDFBF7", "#5E5A52", 10)
        addRamp("#FDFBF7", "#8A8479", 8)
        addRamp("#FDFBF7", "#3D6B5E", 14)
        addRamp("#FDFBF7", "#B86B35", 14)
        addRamp("#FDFBF7", "#5B6B76", 10)
        addRamp("#EBF2EE", "#3D6B5E", 10)
        addRamp("#EBF2EE", "#B86B35", 8)
        addRamp("#F3EFE6", "#3D6B5E", 8)
        addRamp("#F3EFE6", "#B86B35", 8)
        addRamp("#F1E7DD", "#3D6B5E", 8)
        addRamp("#F1E7DD", "#B86B35", 8)
        addRamp("#DCEAE4", "#1E3E35", 8)
        addRamp("#F6E5D4", "#6B3814", 8)
        addRamp("#E2E7EA", "#27343D", 6)
        addRamp("#F6F3EC", "#DDD5C7", 6)
        addRamp("#EFEAE0", "#25231F", 8)
        addRamp("#EFEAE0", "#3D6B5E", 8)

        // Fill remaining slots with uniform 4x4x4 RGB cube so any arbitrary color stays accurate
        val levels = intArrayOf(0, 85, 170, 255)
        for (r in levels) {
            for (g in levels) {
                for (b in levels) {
                    addColor(Color.rgb(r, g, b))
                }
            }
        }
        while (list.size < 256) {
            list.add(Color.parseColor("#FDFBF7"))
        }

        colorsArgb = list.toIntArray()
        paletteBytes = ByteArray(256 * 3)
        val pr = IntArray(256)
        val pg = IntArray(256)
        val pb = IntArray(256)
        for (i in 0 until 256) {
            val c = colorsArgb[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            pr[i] = r
            pg[i] = g
            pb[i] = b
            paletteBytes[i * 3] = r.toByte()
            paletteBytes[i * 3 + 1] = g.toByte()
            paletteBytes[i * 3 + 2] = b.toByte()
        }

        // Precompute 32x32x32 RGB555 -> palette index LUT
        val lut = ByteArray(32 * 32 * 32)
        for (r5 in 0 until 32) {
            val r = (r5 shl 3) or (r5 ushr 2)
            for (g5 in 0 until 32) {
                val g = (g5 shl 3) or (g5 ushr 2)
                for (b5 in 0 until 32) {
                    val b = (b5 shl 3) or (b5 ushr 2)
                    var bestIdx = 0
                    var bestDist = Int.MAX_VALUE
                    for (i in 0 until 256) {
                        val dr = r - pr[i]
                        val dg = g - pg[i]
                        val db = b - pb[i]
                        // Perceptually weighted squared RGB distance
                        val dist = dr * dr * 2 + dg * dg * 4 + db * db
                        if (dist < bestDist) {
                            bestDist = dist
                            bestIdx = i
                            if (dist == 0) break
                        }
                    }
                    lut[(r5 shl 10) or (g5 shl 5) or b5] = bestIdx.toByte()
                }
            }
        }
        rgb555Lut = lut
    }

    fun quantizePixels(argbPixels: IntArray, outIndices: ByteArray) {
        val lut = rgb555Lut
        for (i in argbPixels.indices) {
            val p = argbPixels[i]
            val r5 = (p ushr 19) and 0x1F
            val g5 = (p ushr 11) and 0x1F
            val b5 = (p ushr 3) and 0x1F
            outIndices[i] = lut[(r5 shl 10) or (g5 shl 5) or b5]
        }
    }
}
