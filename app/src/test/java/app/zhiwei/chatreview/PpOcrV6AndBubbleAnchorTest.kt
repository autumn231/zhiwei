package app.zhiwei.chatreview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.ocr.BoxRect
import app.zhiwei.chatreview.core.ocr.DetectedBubbleRegion
import app.zhiwei.chatreview.core.ocr.OcrImagePreprocessor
import app.zhiwei.chatreview.core.ocr.OcrTextLine
import app.zhiwei.chatreview.core.ocr.PpOcrV6PostProcessor
import app.zhiwei.chatreview.core.ocr.WechatBubbleRegionDetector
import app.zhiwei.chatreview.core.ocr.WechatBubbleSegmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PpOcrV6AndBubbleAnchorTest {

    @Test
    fun detResizeDimensionsAlignToMultiplesOf32WithinMaxSide() {
        val (rw1, rh1) = PpOcrV6PostProcessor.computeDetResizeDimensions(1080, 2400)
        assertEquals(0, rw1 % 32)
        assertEquals(0, rh1 % 32)
        assertEquals(1280, rh1)
        assertTrue(rw1 in 544..608)

        val (rw2, rh2) = PpOcrV6PostProcessor.computeDetResizeDimensions(899, 2048)
        assertEquals(0, rw2 % 32)
        assertEquals(0, rh2 % 32)
        assertEquals(1280, rh2)
    }

    @Test
    fun dbPostProcessExtractsHighScoreBoxAndFiltersNoise() {
        val mw = 128
        val mh = 128
        val prob = FloatArray(mw * mh)
        // High-confidence horizontal text band at [20..80, 40..48]
        for (y in 40..48) {
            for (x in 20..80) {
                prob[y * mw + x] = 0.85f
            }
        }
        // Low-confidence noise patch (above thresh 0.2 but below boxThresh 0.4)
        for (y in 90..96) {
            for (x in 10..30) {
                prob[y * mw + x] = 0.25f
            }
        }

        val boxes = PpOcrV6PostProcessor.extractDetBoxes(
            probMap = prob,
            mapWidth = mw,
            mapHeight = mh,
            origWidth = 640,
            origHeight = 640,
        )
        assertEquals("Only the high-confidence text box should survive", 1, boxes.size)
        val b = boxes.first().box
        // Unclipped box should expand beyond raw [100..405, 200..245]
        assertTrue("Expected unclip left < 100, got ${b.left}", b.left < 100)
        assertTrue("Expected unclip right > 405, got ${b.right}", b.right > 405)
        assertTrue("Expected unclip top < 200, got ${b.top}", b.top < 200)
        assertTrue("Expected unclip bottom > 245, got ${b.bottom}", b.bottom > 245)
    }

    @Test
    fun safeRecCropBoxExpandsLeftForLeadingStrokeWithoutCrossingBubbleBorder() {
        val detBox = BoxRect(left = 400, top = 500, right = 700, bottom = 540) // lineH = 40 -> extraLeft = 14
        val innerBubble = BoxRect(left = 392, top = 486, right = 740, bottom = 560)
        val crop = PpOcrV6PostProcessor.computeSafeRecCropBox(
            detBox = detBox,
            imageWidth = 1080,
            imageHeight = 2400,
            safeBubbleInnerBox = innerBubble,
        )
        assertEquals("Left expansion must clamp to safeBubbleInnerBox.left", 392, crop.left)
        assertTrue("Right should expand slightly inside bubble", crop.right > detBox.right && crop.right <= innerBubble.right)
    }

    @Test
    fun ctcDecodeHandlesBlanksDuplicatesSpacesAndBundledDictionary() {
        val dictFile = File("src/main/assets/ppocrv6/dict.txt")
        assertTrue("Bundled PP-OCRv6 dict.txt must exist", dictFile.exists())
        val dict = dictFile.readLines(Charsets.UTF_8)
        assertEquals("Official PP-OCRv6 dictionary has 6904 entries", 6904, dict.size)

        val miniDict = listOf("林", "知", "微")
        val numClasses = miniDict.size + 2 // 0=blank, 1..3=chars, 4=space
        // Sequence: [0, 1, 1, 0, 2, 4, 3, 3] -> "林知 微"
        val seq = intArrayOf(0, 1, 1, 0, 2, 4, 3, 3)
        val probs = FloatArray(seq.size * numClasses) { 0.01f }
        for (t in seq.indices) {
            probs[t * numClasses + seq[t]] = 0.96f
        }
        val decoded = PpOcrV6PostProcessor.decodeCtc(probs, 0, seq.size, numClasses, miniDict)
        assertEquals("林知 微", decoded.text)
        assertTrue(decoded.confidence > 0.9f)
    }

    @Test
    fun bubbleRegionDetectorLocatesLightAndDarkBubblesAndExcludesAvatars() {
        // Dark mode screenshot with left #2C2C2C bubble, right #3EB575 bubble, and avatar squares
        val w = 1080
        val h = 2400
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#111111"))

        val paint = Paint()
        // Left avatar inside x=[24..116] (must be excluded)
        paint.color = Color.parseColor("#3EB575")
        canvas.drawRect(24f, 400f, 116f, 492f, paint)
        // Left dark-gray bubble
        paint.color = Color.parseColor("#2C2C2C")
        canvas.drawRoundRect(RectF(160f, 400f, 700f, 520f), 14f, 14f, paint)
        // Right dark-green multi-line bubble
        paint.color = Color.parseColor("#3EB575")
        canvas.drawRoundRect(RectF(360f, 600f, 910f, 820f), 14f, 14f, paint)

        try {
            val profile = OcrImagePreprocessor.detectThemeProfile(bmp)
            assertTrue(profile.isDarkMode)
            val regions = WechatBubbleRegionDetector.detect(bmp, profile)
            assertEquals("Must detect exactly 2 chat bubbles and ignore avatar", 2, regions.size)
            assertEquals(Speaker.OTHER, regions[0].speaker)
            assertEquals(Speaker.ME, regions[1].speaker)

            // Short left-aligned tail line inside right green bubble must anchor to region[1]
            val tailLine = BoxRect(left = 390, top = 740, right = 490, bottom = 780)
            val hit = WechatBubbleRegionDetector.findContainingBubble(tailLine, regions)
            assertNotNull(hit)
            assertEquals(regions[1].id, hit?.id)
            assertEquals(Speaker.ME, hit?.speaker)
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun segmenterAnchorsRightGreenShortTailLineWithoutSplittingAndFiltersAvatarText() {
        val w = 1080
        val h = 2400
        val rightBubbleRegion = DetectedBubbleRegion(
            id = 10,
            box = BoxRect(320, 600, 920, 820),
            safeInnerBox = BoxRect(328, 606, 912, 814),
            speaker = Speaker.ME,
        )
        val nextRightBubbleRegion = DetectedBubbleRegion(
            id = 11,
            box = BoxRect(700, 845, 920, 920),
            safeInnerBox = BoxRect(708, 851, 912, 914),
            speaker = Speaker.ME,
        )

        val lines = listOf(
            // Avatar photo text noise in left avatar column (x center = 70 -> 6.5% < 13.5%)
            OcrTextLine("福", BoxRect(45, 620, 95, 665)),
            // 3-line right green bubble whose short 3rd line has centerX=400 (37% < 42%)
            OcrTextLine("我们周末可以先去展馆看一看", BoxRect(350, 625, 890, 665), sampledGreenRatio = 0.85f),
            OcrTextLine("然后顺路去万象城吃拉面和喝", BoxRect(350, 680, 890, 720), sampledGreenRatio = 0.85f),
            OcrTextLine("奶茶", BoxRect(350, 735, 450, 775), sampledGreenRatio = 0.85f),
            // Separate right bubble right below with distinct bubbleRegionId
            OcrTextLine("好吗", BoxRect(740, 860, 880, 900), sampledGreenRatio = 0.85f),
        )

        // Mode A: with bubble regions anchored
        val anchoredRes = WechatBubbleSegmenter.segmentSinglePage(
            allLines = lines,
            imageBands = emptyList(),
            width = w,
            height = h,
            bubbleRegions = listOf(rightBubbleRegion, nextRightBubbleRegion),
        )
        assertEquals("Avatar noise must be dropped and 2 distinct bubbles preserved", 2, anchoredRes.turns.size)
        assertEquals(Speaker.ME, anchoredRes.turns[0].speaker)
        assertEquals("我们周末可以先去展馆看一看然后顺路去万象城吃拉面和喝奶茶", anchoredRes.turns[0].text)
        assertEquals(Speaker.ME, anchoredRes.turns[1].speaker)
        assertEquals("好吗", anchoredRes.turns[1].text)

        // Mode B: fallback without bubble regions (e.g., custom wallpaper) must also keep short green tail merged
        val fallbackLines = lines.drop(1).dropLast(1)
        val fallbackRes = WechatBubbleSegmenter.segmentSinglePage(
            allLines = fallbackLines,
            imageBands = emptyList(),
            width = w,
            height = h,
        )
        assertEquals("Fallback green-priority rule must merge short tail line without splitting", 1, fallbackRes.turns.size)
        assertEquals(Speaker.ME, fallbackRes.turns[0].speaker)
        assertEquals("我们周末可以先去展馆看一看然后顺路去万象城吃拉面和喝奶茶", fallbackRes.turns[0].text)
    }
}
