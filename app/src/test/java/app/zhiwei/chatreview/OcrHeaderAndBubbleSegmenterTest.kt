package app.zhiwei.chatreview

import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.ocr.BoxRect
import app.zhiwei.chatreview.core.ocr.ContactMatchStrength
import app.zhiwei.chatreview.core.ocr.ContactMatcher
import app.zhiwei.chatreview.core.ocr.HeaderTitleParser
import app.zhiwei.chatreview.core.ocr.ImageBandCandidate
import app.zhiwei.chatreview.core.ocr.OcrTextLine
import app.zhiwei.chatreview.core.ocr.WechatBubbleSegmenter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrHeaderAndBubbleSegmenterTest {

    private val w = 1080
    private val h = 2400

    @Test
    fun headerParserHandlesFiveCanonicalLayouts() {
        // 1. Normal 1-on-1 chat
        val normal = HeaderTitleParser.parse(
            listOf(
                OcrTextLine("20:50", BoxRect(40, 20, 160, 60)),
                OcrTextLine("林夏", BoxRect(460, 140, 620, 210)),
                OcrTextLine("...", BoxRect(960, 140, 1040, 210)),
                OcrTextLine("刚开完会，手机一直静音", BoxRect(160, 500, 720, 560)),
            ),
            w,
            h,
        )
        assertEquals("林夏", normal.title)
        assertFalse(normal.isLikelyGroupChat)

        // 2. Cropped screenshot with no top bar (must not treat chat bubble as title)
        val noHeader = HeaderTitleParser.parse(
            listOf(
                OcrTextLine("刚开完会，手机一直静音", BoxRect(160, 500, 720, 560)),
                OcrTextLine("没事，你先喘口气", BoxRect(420, 660, 920, 720)),
            ),
            w,
            h,
        )
        assertNull(noHeader.title)

        // 3. Leading unread badge (5) + name
        val withUnread = HeaderTitleParser.parse(
            listOf(
                OcrTextLine("(5) 陈叙", BoxRect(180, 140, 560, 210)),
            ),
            w,
            h,
        )
        assertEquals("陈叙", withUnread.title)
        assertFalse(withUnread.isLikelyGroupChat)

        // 4. Typing indicator filtered out
        val typing = HeaderTitleParser.parse(
            listOf(
                OcrTextLine("对方正在输入...", BoxRect(360, 150, 720, 210)),
            ),
            w,
            h,
        )
        assertNull(typing.title)

        // 5. Group chat count suffix
        val group = HeaderTitleParser.parse(
            listOf(
                OcrTextLine("周末徒步群(18)", BoxRect(320, 140, 760, 210)),
            ),
            w,
            h,
        )
        assertEquals("周末徒步群", group.title)
        assertTrue(group.isLikelyGroupChat)
    }

    @Test
    fun contactMatcherSupportsThreeTiersAndBlocksGroupAutoMatch() {
        val contacts = listOf(
            ContactProfile("c1", "林夏", listOf("小夏"), RelationTag.CRUSH, 0, false, null, 1L, 1L),
            ContactProfile("c2", "周同学", listOf("A-周明远"), RelationTag.FRIEND, 1, false, null, 1L, 1L),
        )

        // Strong match by display name
        val s1 = ContactMatcher.match("林夏", false, contacts)
        assertEquals(ContactMatchStrength.STRONG, s1.strength)
        assertEquals("c1", s1.matchedContact?.id)

        // Strong match by alias
        val s2 = ContactMatcher.match("小夏", false, contacts)
        assertEquals(ContactMatchStrength.STRONG, s2.strength)
        assertEquals("c1", s2.matchedContact?.id)

        // Weak match by prefix strip & fuzzy edit distance <= 1
        val w1 = ContactMatcher.match("A-林夏", false, contacts)
        assertEquals(ContactMatchStrength.WEAK, w1.strength)
        assertEquals("c1", w1.matchedContact?.id)

        val w2 = ContactMatcher.match("林厦", false, contacts)
        assertEquals(ContactMatchStrength.WEAK, w2.strength)
        assertEquals("c1", w2.matchedContact?.id)

        // Group chat never auto-matches personal contacts
        val g = ContactMatcher.match("林夏", true, contacts)
        assertEquals(ContactMatchStrength.NONE, g.strength)
        assertNull(g.matchedContact)
    }

    @Test
    fun bubbleSegmenterDetectsGrayZoneConflictSystemLinesAndBothSideImages() {
        val lines = listOf(
            OcrTextLine("林夏", BoxRect(460, 140, 620, 210)),
            OcrTextLine("20:15", BoxRect(480, 340, 600, 380)),
            OcrTextLine("对方撤回了一条消息", BoxRect(340, 420, 740, 460)),
            // Clear left bubble (Other)
            OcrTextLine("刚开完会，手机静音了", BoxRect(160, 520, 620, 580), sampledGreenRatio = 0f, sampledWhiteRatio = 0.8f),
            // Clear right bubble (Me)
            OcrTextLine("没事，先吃晚饭", BoxRect(560, 660, 920, 720), sampledGreenRatio = 0.7f, sampledWhiteRatio = 0f),
            // Gray-zone centered bubble with ambiguous color -> UNKNOWN + needsConfirmation
            OcrTextLine("下午三点左右比较空", BoxRect(360, 820, 720, 880), sampledGreenRatio = 0f, sampledWhiteRatio = 0.2f),
            // Color vs position conflict -> UNKNOWN + needsConfirmation
            OcrTextLine("颜色冲突测试气泡", BoxRect(650, 960, 940, 1020), sampledGreenRatio = 0f, sampledWhiteRatio = 0.8f),
        )
        val imageBands = listOf(
            ImageBandCandidate(BoxRect(150, 740, 460, 800), Speaker.OTHER),
            ImageBandCandidate(BoxRect(620, 1080, 920, 1180), Speaker.ME),
        )

        val res = WechatBubbleSegmenter.segmentSinglePage(lines, imageBands, w, h, pageIndex = 0)

        assertEquals("林夏", res.detectedHeaderTitle)
        assertEquals(2, res.filteredItems.size) // timestamp + recall notice
        assertEquals(6, res.turns.size)

        assertEquals(Speaker.OTHER, res.turns[0].speaker)
        assertEquals(Speaker.ME, res.turns[1].speaker)
        assertTrue(res.turns[2].isImagePlaceholder)
        assertEquals(Speaker.OTHER, res.turns[2].speaker)

        // Gray-zone & conflict must be intercepted
        assertEquals(Speaker.UNKNOWN, res.turns[3].speaker)
        assertTrue(res.turns[3].needsConfirmation)
        assertEquals(Speaker.UNKNOWN, res.turns[4].speaker)
        assertTrue(res.turns[4].needsConfirmation)

        // Right-side image bubble preserved
        assertTrue(res.turns[5].isImagePlaceholder)
        assertEquals(Speaker.ME, res.turns[5].speaker)
    }
}
