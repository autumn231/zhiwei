package app.zhiwei.chatreview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.share.AnimatedGifEncoder
import app.zhiwei.chatreview.core.share.ResultShareGifRenderer
import app.zhiwei.chatreview.core.share.TrendShareGifRenderer
import app.zhiwei.chatreview.core.share.TrendShareModelBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class AnimatedGifExportTest {

    private val renderDir = File(System.getProperty("java.io.tmpdir"), "zhiwei-renders").apply { mkdirs() }
    private val now = 1797857400000L

    private val sampleContact = ContactProfile(
        id = "c1",
        displayName = "林夏",
        aliases = listOf("小夏"),
        relationTag = RelationTag.CRUSH,
        avatarColorIndex = 0,
        createdAtMs = now - TimeUnit.DAYS.toMillis(30),
        updatedAtMs = now,
    )

    private val sampleRecords = listOf(
        AnalysisRecord("r1", "c1", now - TimeUnit.DAYS.toMillis(28), now, 48f, 55f, 0.14f, 0.05f, false, PatternId.POLITE_STEADY, 7, 3, false, "v5-w4a32-8k"),
        AnalysisRecord("r2", "c1", now - TimeUnit.DAYS.toMillis(25), now, 56f, 55f, 0.12f, 0.04f, false, PatternId.POLITE_STEADY, 8, 4, false, "v5-w4a32-8k"),
        AnalysisRecord("r3", "c1", now - TimeUnit.DAYS.toMillis(22), now, 38f, 62f, 0.54f, 0.08f, true, PatternId.MILD_PULLBACK, 6, 3, false, "v5-w4a32-8k"),
        AnalysisRecord("r4", "c1", now - TimeUnit.DAYS.toMillis(7), now, 58f, 50f, 0.10f, 0.04f, false, PatternId.POLITE_STEADY, 3, 1, true, "v5-w4a32-8k"),
        AnalysisRecord("r5", "c1", now - TimeUnit.DAYS.toMillis(4), now, 62f, 52f, 0.08f, 0.04f, false, PatternId.POSITIVE_MOMENTUM, 9, 4, false, "v5-w4a32-8k"),
        AnalysisRecord("r6", "c1", now - TimeUnit.DAYS.toMillis(2), now, 68f, 53f, 0.09f, 0.05f, false, PatternId.RESTRAINED_CARE, 8, 4, false, "v5-w4a32-8k"),
        AnalysisRecord("r7", "c1", now, now, 74f, 64f, 0.05f, 0.03f, false, PatternId.POSITIVE_MOMENTUM, 10, 5, false, "v5-w4a32-8k"),
    )

    /**
     * Strict binary GIF89a parser + LZW decompressor verifying every header, extension,
     * image descriptor, and exact decoded pixel count for every single frame.
     */
    private fun verifyGif89aStructureAndLzwDecode(
        bytes: ByteArray,
        expectedWidth: Int,
        expectedHeight: Int,
        expectedFrameCount: Int,
    ) {
        assertTrue("GIF too small: ${bytes.size}", bytes.size > 1000)
        assertEquals("GIF89a", String(bytes, 0, 6, Charsets.US_ASCII))

        fun u8(pos: Int): Int = bytes[pos].toInt() and 0xFF
        fun u16(pos: Int): Int = u8(pos) or (u8(pos + 1) shl 8)

        val lsdW = u16(6)
        val lsdH = u16(8)
        assertEquals(expectedWidth, lsdW)
        assertEquals(expectedHeight, lsdH)

        val packed = u8(10)
        assertTrue("Global Color Table flag must be set", (packed and 0x80) != 0)
        val gctSize = 1 shl ((packed and 0x07) + 1)
        assertEquals(256, gctSize)

        var pos = 13 + gctSize * 3
        var hasNetscapeLoop = false
        var frameCount = 0
        val delays = mutableListOf<Int>()

        while (pos < bytes.size) {
            when (val block = u8(pos++)) {
                0x3B -> break // Trailer
                0x21 -> {
                    val label = u8(pos++)
                    if (label == 0xF9) {
                        val size = u8(pos++)
                        assertEquals(4, size)
                        delays.add(u16(pos + 1))
                        pos += size
                        assertEquals(0, u8(pos++))
                    } else if (label == 0xFF) {
                        val size = u8(pos++)
                        val appId = String(bytes, pos, size, Charsets.US_ASCII)
                        if (appId == "NETSCAPE2.0") hasNetscapeLoop = true
                        pos += size
                        while (true) {
                            val subLen = u8(pos++)
                            if (subLen == 0) break
                            pos += subLen
                        }
                    } else {
                        while (true) {
                            val subLen = u8(pos++)
                            if (subLen == 0) break
                            pos += subLen
                        }
                    }
                }
                0x2C -> {
                    val left = u16(pos)
                    val top = u16(pos + 2)
                    val w = u16(pos + 4)
                    val h = u16(pos + 6)
                    val descPacked = u8(pos + 8)
                    pos += 9
                    assertEquals(0, left)
                    assertEquals(0, top)
                    assertEquals(expectedWidth, w)
                    assertEquals(expectedHeight, h)
                    assertEquals(0, descPacked)

                    val minCodeSize = u8(pos++)
                    assertEquals(8, minCodeSize)

                    val lzwData = ByteArrayOutputStream()
                    while (true) {
                        val subLen = u8(pos++)
                        if (subLen == 0) break
                        lzwData.write(bytes, pos, subLen)
                        pos += subLen
                    }
                    val decodedPixelCount = decodeLzwPixelCount(lzwData.toByteArray(), minCodeSize)
                    assertEquals(
                        "Frame #$frameCount LZW pixel count mismatch",
                        expectedWidth * expectedHeight,
                        decodedPixelCount,
                    )
                    frameCount++
                }
                else -> throw AssertionError("Unexpected GIF block 0x${block.toString(16)} at offset ${pos - 1}")
            }
        }

        assertTrue("Missing NETSCAPE2.0 loop extension", hasNetscapeLoop)
        assertEquals("Frame count mismatch", expectedFrameCount, frameCount)
        assertEquals("Each frame must have a GCE delay", expectedFrameCount, delays.size)
        assertTrue("Final hold delay should be >= 100cs for multi-frame animations", expectedFrameCount <= 4 || delays.last() >= 100)
    }

    private fun decodeLzwPixelCount(data: ByteArray, minCodeSize: Int): Int {
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1
        var codeMask = (1 shl codeSize) - 1

        val prefix = IntArray(4096)
        val suffix = IntArray(4096)
        val length = IntArray(4096) { 1 }
        val firstChar = IntArray(4096) { it }

        var bitPos = 0
        val totalBits = data.size * 8

        fun readCode(): Int {
            if (bitPos + codeSize > totalBits) return eoiCode
            var code = 0
            for (b in 0 until codeSize) {
                val byteIdx = (bitPos + b) ushr 3
                val bitIdx = (bitPos + b) and 7
                if (((data[byteIdx].toInt() ushr bitIdx) and 1) != 0) {
                    code = code or (1 shl b)
                }
            }
            bitPos += codeSize
            return code
        }

        var prevCode = -1
        var pixelCount = 0

        while (true) {
            val code = readCode()
            if (code == eoiCode) break
            if (code == clearCode) {
                codeSize = minCodeSize + 1
                nextCode = eoiCode + 1
                codeMask = (1 shl codeSize) - 1
                prevCode = -1
                continue
            }
            if (prevCode == -1) {
                assertTrue("First code after clear must be literal", code < clearCode)
                pixelCount += 1
                prevCode = code
                continue
            }

            val firstOfCurrent: Int
            if (code < nextCode) {
                pixelCount += length[code]
                firstOfCurrent = firstChar[code]
            } else if (code == nextCode) {
                firstOfCurrent = firstChar[prevCode]
                pixelCount += length[prevCode] + 1
            } else {
                throw AssertionError("Invalid LZW code $code (nextCode=$nextCode)")
            }

            if (nextCode < 4096) {
                prefix[nextCode] = prevCode
                suffix[nextCode] = firstOfCurrent
                firstChar[nextCode] = firstChar[prevCode]
                length[nextCode] = length[prevCode] + 1
                nextCode++
                if (nextCode > codeMask && codeSize < 12) {
                    codeSize++
                    codeMask = (1 shl codeSize) - 1
                }
            }
            prevCode = code
        }
        return pixelCount
    }

    @Test
    fun gifEncoderProducesValidMultiFrameGif89a() {
        val baos = ByteArrayOutputStream()
        val encoder = AnimatedGifEncoder(120, 80, loopCount = 0)
        val bmp = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val colors = listOf("#F6F3EC", "#3D6B5E", "#B86B35", "#FDFBF7")
        try {
            encoder.start(baos)
            colors.forEach { hex ->
                canvas.drawColor(Color.parseColor(hex))
                encoder.addFrame(bmp, 10)
            }
            encoder.finish()
        } finally {
            bmp.recycle()
        }

        verifyGif89aStructureAndLzwDecode(baos.toByteArray(), 120, 80, expectedFrameCount = 4)
    }

    @Test
    fun trendShareGifRendererEncodesMultiAndSinglePointTrends() {
        val model = TrendShareModelBuilder.build(sampleContact, sampleRecords)
        val gifBytes = TrendShareGifRenderer.encodeToByteArray(
            model = model,
            hideRealName = true,
            useRelativeDays = true,
            showWarmthLine = true,
        )
        verifyGif89aStructureAndLzwDecode(
            bytes = gifBytes,
            expectedWidth = TrendShareGifRenderer.WIDTH,
            expectedHeight = TrendShareGifRenderer.HEIGHT,
            expectedFrameCount = 24,
        )
        assertTrue("Trend GIF size should stay compact (< 1.5 MiB), got ${gifBytes.size}", gifBytes.size < 1_500_000)

        val finalBmp = TrendShareGifRenderer.renderFrame(model, hideRealName = true, useRelativeDays = true, showWarmthLine = true, revealProgress = 1f)
        FileOutputStream(File(renderDir, "render_gif_trend_final.png")).use { fos ->
            finalBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        finalBmp.recycle()

        val singleModel = TrendShareModelBuilder.build(sampleContact, sampleRecords.take(1))
        val singleBytes = TrendShareGifRenderer.encodeToByteArray(singleModel, hideRealName = true, useRelativeDays = true)
        verifyGif89aStructureAndLzwDecode(
            bytes = singleBytes,
            expectedWidth = TrendShareGifRenderer.WIDTH,
            expectedHeight = TrendShareGifRenderer.HEIGHT,
            expectedFrameCount = 24,
        )
    }

    @Test
    fun resultShareGifRendererEncodesPositiveAndRiskCards() {
        val positiveOut = InferenceOutput(68.2f, 53.0f, 0.09f, 0.05f, 68.2f, GateReason.NONE, 8, 4, 142, 51.4, "v5-w4a32-8k")
        val positiveConclusion = ConclusionRuleEngine.evaluate(positiveOut)
        val positiveGif = ResultShareGifRenderer.encodeToByteArray(positiveOut, positiveConclusion)
        verifyGif89aStructureAndLzwDecode(
            bytes = positiveGif,
            expectedWidth = ResultShareGifRenderer.WIDTH,
            expectedHeight = ResultShareGifRenderer.HEIGHT,
            expectedFrameCount = 21,
        )
        assertTrue("Result GIF size should stay compact (< 1.5 MiB), got ${positiveGif.size}", positiveGif.size < 1_500_000)

        val posBmp = ResultShareGifRenderer.renderFrame(positiveOut, positiveConclusion, progress = 1f)
        FileOutputStream(File(renderDir, "render_gif_result_positive_final.png")).use { fos ->
            posBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        posBmp.recycle()

        val riskOut = InferenceOutput(30.8f, 73.6f, 0.724f, 0.081f, 54.0f, GateReason.CLOSING, 6, 3, 142, 61.0, "v5-w4a32-8k")
        val riskConclusion = ConclusionRuleEngine.evaluate(riskOut)
        val riskGif = ResultShareGifRenderer.encodeToByteArray(riskOut, riskConclusion)
        verifyGif89aStructureAndLzwDecode(
            bytes = riskGif,
            expectedWidth = ResultShareGifRenderer.WIDTH,
            expectedHeight = ResultShareGifRenderer.HEIGHT,
            expectedFrameCount = 21,
        )

        val riskBmp = ResultShareGifRenderer.renderFrame(riskOut, riskConclusion, progress = 1f)
        FileOutputStream(File(renderDir, "render_gif_result_risk_final.png")).use { fos ->
            riskBmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        riskBmp.recycle()
    }
}
