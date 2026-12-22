package app.zhiwei.chatreview

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.share.IncomingSharePayload
import app.zhiwei.chatreview.core.share.ShareIntentExtractor
import app.zhiwei.chatreview.core.share.ShareParseConfidence
import app.zhiwei.chatreview.core.share.WechatShareTextParser
import app.zhiwei.chatreview.core.share.WechatZipArchiveExtractor
import app.zhiwei.chatreview.core.share.ZipExtractResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WechatShareReceiverAndParserTest {

    @Test
    fun manifestResolvesActionSendAndSendMultipleTextWithZeroNewPermissions() {
        val ctx = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager

        val sendTextIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "我：hello\n对方：hi")
        }
        val sendTextResolved = pm.queryIntentActivities(sendTextIntent, PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue(
            "MainActivity must resolve ACTION_SEND text/plain",
            sendTextResolved.any { it.activityInfo.name.endsWith("MainActivity") },
        )

        val sendMultiTextIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
        }
        val sendMultiResolved = pm.queryIntentActivities(sendMultiTextIntent, PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue(
            "MainActivity must resolve ACTION_SEND_MULTIPLE text/plain",
            sendMultiResolved.any { it.activityInfo.name.endsWith("MainActivity") },
        )

        val sendImageIntent = Intent(Intent.ACTION_SEND).apply { type = "image/png" }
        assertTrue(
            "Existing image/* share filter must remain intact",
            pm.queryIntentActivities(sendImageIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .any { it.activityInfo.name.endsWith("MainActivity") },
        )

        val zipAndOctetMimes = listOf("application/zip", "application/octet-stream")
        val actions = listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)
        for (action in actions) {
            for (mime in zipAndOctetMimes) {
                val intent = Intent(action).apply { type = mime }
                assertTrue(
                    "MainActivity must resolve $action with $mime",
                    pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                        .any { it.activityInfo.name.endsWith("MainActivity") },
                )
            }
        }

        val pkgInfo = pm.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        val perms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertEquals(
            "Must add ZERO new permissions",
            setOf("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES"),
            perms.filterNot { it.endsWith("DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION") }.toSet(),
        )
    }

    @Test
    fun parsesClassicWechatMergedForwardBlockFormatWithTitleAndExplicitSelf() {
        val sample = """
            林夏和我的聊天记录
            —————  2026-12-21  —————

            林夏  20:15
            刚开完会，手机一直静音
            刚看到你消息

            我  20:16
            没事，你先喘口气，晚饭吃了吗？

            林夏撤回了一条消息

            林夏  20:18
            [图片]

            林夏  20:19
            还没，一会儿楼下买点。周末那个展还开吗？
        """.trimIndent()

        val result = WechatShareTextParser.parse(sample)
        assertEquals(ShareParseConfidence.HIGH, result.confidence)
        assertFalse(result.needsSpeakerRolePick)
        assertFalse(result.isLikelyGroupChat)
        assertEquals("林夏", result.detectedHeaderTitle)
        assertEquals(4, result.turns.size)

        assertEquals(Speaker.OTHER, result.turns[0].speaker)
        assertEquals("林夏", result.turns[0].sourceSpeakerName)
        assertEquals("20:15", result.turns[0].sourceTimestamp)
        assertEquals("刚开完会，手机一直静音\n刚看到你消息", result.turns[0].text)

        assertEquals(Speaker.ME, result.turns[1].speaker)
        assertEquals("20:16", result.turns[1].sourceTimestamp)
        assertEquals("没事，你先喘口气，晚饭吃了吗？", result.turns[1].text)

        assertEquals(Speaker.OTHER, result.turns[2].speaker)
        assertTrue(result.turns[2].isImagePlaceholder)
        assertEquals("[图片]", result.turns[2].text)

        assertEquals(Speaker.OTHER, result.turns[3].speaker)
        assertEquals("20:19", result.turns[3].sourceTimestamp)

        // Title, date divider, and system notice are preserved in filteredItems
        assertTrue(result.filteredItems.size >= 3)
        assertTrue(result.filteredItems.any { it.text.contains("撤回了一条消息") })
    }

    @Test
    fun parsesTwoNicknameWechatForwardAsAmbiguousAndResolvesViaSingleTapSelfPick() {
        val sample = """
            林夏 2026-12-21 20:15:03
            今天那个展灯光氛围真不错

            阿明 2026-12-21 20:16:10
            我也觉得，周末要不要再约一次？

            林夏 2026-12-21 20:17:45
            好呀，下午三点左右比较空
        """.trimIndent()

        val parsed = WechatShareTextParser.parse(sample)
        assertEquals(ShareParseConfidence.AMBIGUOUS, parsed.confidence)
        assertTrue(parsed.needsSpeakerRolePick)
        assertEquals(listOf("林夏", "阿明"), parsed.detectedSpeakers)
        assertEquals(3, parsed.turns.size)
        assertTrue(parsed.turns.all { it.speaker == Speaker.UNKNOWN && it.needsConfirmation })

        val (resolvedTurns, inferredHeader) = WechatShareTextParser.assignSelfSpeaker(
            turns = parsed.turns,
            selfSpeakerName = "阿明",
            currentHeaderTitle = parsed.detectedHeaderTitle,
            isLikelyGroupChat = parsed.isLikelyGroupChat,
        )
        assertEquals("林夏", inferredHeader)
        assertEquals(Speaker.OTHER, resolvedTurns[0].speaker)
        assertEquals(Speaker.ME, resolvedTurns[1].speaker)
        assertEquals(Speaker.OTHER, resolvedTurns[2].speaker)
        assertTrue(resolvedTurns.none { it.needsConfirmation })
    }

    @Test
    fun parsesTimestampFirstAndInlineColonFormatsAndDetectsGroupChat() {
        val tsFirst = """
            [2026-12-21 20:15] 林夏: 刚到地铁站
            [2026-12-21 20:16] 阿明: 我在出口等你
            [2026-12-21 20:17] 周明远: 你们先吃别等我
        """.trimIndent()

        val result = WechatShareTextParser.parse(tsFirst)
        assertEquals(ShareParseConfidence.AMBIGUOUS, result.confidence)
        assertTrue("3 speakers must flag group chat", result.isLikelyGroupChat)
        assertEquals(3, result.turns.size)
        assertEquals(listOf("林夏", "阿明", "周明远"), result.detectedSpeakers)
        assertEquals("2026-12-21 20:15", result.turns[0].sourceTimestamp)
        assertEquals("刚到地铁站", result.turns[0].text)

        val inlineSpeakerTs = """
            与林夏的聊天记录
            林夏 20:15: 晚上有空吗
            阿明 20:16: 有的，吃完饭聊聊
        """.trimIndent()
        val inlineRes = WechatShareTextParser.parse(inlineSpeakerTs)
        assertEquals(ShareParseConfidence.HIGH, inlineRes.confidence)
        assertEquals("林夏", inlineRes.detectedHeaderTitle)
        assertEquals(Speaker.OTHER, inlineRes.turns[0].speaker)
        assertEquals(Speaker.ME, inlineRes.turns[1].speaker)
    }

    @Test
    fun degradesUnstructuredTextAndProseColonsToEditablePendingConfirmationTurns() {
        val prose = """
            今天天气真不错
            原因如下：下午临时加了个会
            链接：https://example.com/demo
            晚点再联系吧
        """.trimIndent()

        val result = WechatShareTextParser.parse(prose)
        assertEquals(ShareParseConfidence.DEGRADED, result.confidence)
        assertNotNull(result.fallbackReason)
        assertEquals(4, result.turns.size)
        assertTrue(
            "Degraded turns must all require user speaker confirmation",
            result.turns.all { it.speaker == Speaker.UNKNOWN && it.needsConfirmation },
        )
        assertEquals(prose, result.rawText)
    }

    @Test
    fun extractsActionSendAndSendMultipleTextAndContentStreamsWithSafetyGuards() {
        val ctx = RuntimeEnvironment.getApplication()
        Robolectric.buildContentProvider(InMemoryTextContentProvider::class.java)
            .create("app.zhiwei.chatreview.testshare")

        // 1. ACTION_SEND EXTRA_TEXT + EXTRA_SUBJECT
        val singleIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "与林夏的聊天记录")
            putExtra(Intent.EXTRA_TEXT, "林夏 20:15\n晚上有空吗\n阿明 20:16\n有的")
        }
        val singlePayload = ShareIntentExtractor.extract(ctx, singleIntent) as IncomingSharePayload.Text
        assertEquals("与林夏的聊天记录", singlePayload.subject)
        assertTrue(singlePayload.text.contains("晚上有空吗"))
        assertFalse(singlePayload.wasTruncated)

        // 2. ACTION_SEND_MULTIPLE with EXTRA_TEXT ArrayList
        val multiTextIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putCharSequenceArrayListExtra(
                Intent.EXTRA_TEXT,
                arrayListOf("林夏 20:15\n第一段", "我 20:16\n第二段"),
            )
        }
        val multiPayload = ShareIntentExtractor.extract(ctx, multiTextIntent) as IncomingSharePayload.Text
        assertEquals(2, multiPayload.sourceCount)
        assertTrue(multiPayload.text.contains("第一段") && multiPayload.text.contains("第二段"))

        // 3. ACTION_SEND_MULTIPLE with content:// text streams (UTF-8 BOM + normal)
        InMemoryTextContentProvider.files["part1.txt"] =
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                "林夏 20:15\n第一条消息".toByteArray(StandardCharsets.UTF_8)
        InMemoryTextContentProvider.files["part2.txt"] =
            "我 20:16\n第二条消息".toByteArray(StandardCharsets.UTF_8)

        val streamMultiIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(
                    Uri.parse("content://app.zhiwei.chatreview.testshare/part1.txt"),
                    Uri.parse("content://app.zhiwei.chatreview.testshare/part2.txt"),
                ),
            )
        }
        val streamPayload = ShareIntentExtractor.extract(ctx, streamMultiIntent) as IncomingSharePayload.Text
        assertEquals(2, streamPayload.sourceCount)
        assertFalse(streamPayload.text.startsWith("\uFEFF"))
        assertTrue(streamPayload.text.contains("第一条消息") && streamPayload.text.contains("第二条消息"))

        // 4. Security boundary: reject file:// URI in EXTRA_STREAM
        val unsafeFileIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///etc/hosts"))
        }
        val blocked = ShareIntentExtractor.extract(ctx, unsafeFileIntent)
        assertTrue("file:// stream must be rejected", blocked is IncomingSharePayload.Error)

        // 5. Bounded stream cap prevents OOM on oversized text files
        InMemoryTextContentProvider.files["huge.txt"] =
            ByteArray(ShareIntentExtractor.MAX_TOTAL_BYTES + 32_768) { 'A'.code.toByte() }
        val hugeIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://app.zhiwei.chatreview.testshare/huge.txt"))
        }
        val capped = ShareIntentExtractor.extract(ctx, hugeIntent) as IncomingSharePayload.Text
        assertTrue("Oversized stream must set wasTruncated", capped.wasTruncated)
        assertTrue(capped.text.length <= ShareIntentExtractor.MAX_TOTAL_CHARS)

        // 6. ClipData fallback when EXTRA_TEXT is absent
        val clipIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            clipData = ClipData.newPlainText("chat", "我：测试\n对方：收到")
        }
        val clipPayload = ShareIntentExtractor.extract(ctx, clipIntent) as IncomingSharePayload.Text
        assertEquals("我：测试\n对方：收到", clipPayload.text)

        // 7. Non-share intent returns null
        assertNull(ShareIntentExtractor.extract(ctx, Intent(Intent.ACTION_MAIN)))
    }

    @Test
    fun extractsAndParsesSyntheticWechatNativeZipWithGbkEntryNamesAndAttachments() {
        val ctx = RuntimeEnvironment.getApplication()
        Robolectric.buildContentProvider(InMemoryTextContentProvider::class.java)
            .create("app.zhiwei.chatreview.testshare")

        val nativeTxt = """
            ·林夏
            2026年12月21日 20:15
            刚开完会，手机一直静音
            刚看到你消息

            ·阿明
            2026年12月21日 20:16
            没事，你先喘口气，晚饭吃了吗？

            ·林夏
            2026年12月21日 20:18
            [图片] 照片_01.jpg

            ·林夏
            2026年12月21日 20:19
            还没，一会儿楼下买点。周末那个展还开吗？
        """.trimIndent()

        val gbk = Charset.forName("GBK")
        val zipBytes = buildZipBytes(
            charset = gbk,
            entries = listOf(
                "林夏和阿明的聊天记录.txt" to nativeTxt.toByteArray(StandardCharsets.UTF_8),
                "照片_01.jpg" to byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10),
                "附件/语音_01.amr" to "#!AMR\nfake-audio-bytes".toByteArray(StandardCharsets.US_ASCII),
                "__MACOSX/._林夏和阿明的聊天记录.txt" to byteArrayOf(0x00, 0x05, 0x16, 0x07),
            ),
        )
        InMemoryTextContentProvider.files["wechat_chat.zip"] = zipBytes
        val zipUri = Uri.parse("content://app.zhiwei.chatreview.testshare/wechat_chat.zip")

        // 1. ACTION_SEND + application/zip
        val sendZipIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, zipUri)
        }
        val payload = ShareIntentExtractor.extract(ctx, sendZipIntent) as IncomingSharePayload.Text
        assertTrue("Payload must flag WeChat ZIP source", payload.isFromWechatZip)
        assertEquals(2, payload.ignoredAttachmentCount)
        assertEquals("林夏和阿明的聊天记录", payload.subject)
        assertFalse(payload.wasTruncated)

        // 2. ACTION_SEND + application/octet-stream (WeChat often emits octet-stream)
        val sendOctetIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, zipUri)
        }
        val octetPayload = ShareIntentExtractor.extract(ctx, sendOctetIntent) as IncomingSharePayload.Text
        assertTrue(octetPayload.isFromWechatZip)
        assertEquals(payload.text, octetPayload.text)

        // 3. ACTION_SEND_MULTIPLE + application/zip
        val sendMultiZipIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "application/zip"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(zipUri))
        }
        val multiPayload = ShareIntentExtractor.extract(ctx, sendMultiZipIntent) as IncomingSharePayload.Text
        assertTrue(multiPayload.isFromWechatZip)
        assertEquals(payload.text, multiPayload.text)

        // 4. Parse native `·昵称` / `年月日 时:分` / 正文 + `[图片] 文件名`
        val parsed = WechatShareTextParser.parse(payload.text, payload.subject)
        assertEquals(ShareParseConfidence.AMBIGUOUS, parsed.confidence)
        assertTrue("Native WeChat TXT must always require user to pick 'Me'", parsed.needsSpeakerRolePick)
        assertEquals(listOf("林夏", "阿明"), parsed.detectedSpeakers)
        assertEquals(4, parsed.turns.size)
        assertTrue(parsed.turns.all { it.speaker == Speaker.UNKNOWN && it.needsConfirmation })

        assertEquals("林夏", parsed.turns[0].sourceSpeakerName)
        assertEquals("2026年12月21日 20:15", parsed.turns[0].sourceTimestamp)
        assertEquals("刚开完会，手机一直静音\n刚看到你消息", parsed.turns[0].text)

        assertEquals("阿明", parsed.turns[1].sourceSpeakerName)
        assertEquals("2026年12月21日 20:16", parsed.turns[1].sourceTimestamp)

        assertTrue("Media placeholder `[图片] 照片_01.jpg` must map to image turn", parsed.turns[2].isImagePlaceholder)
        assertEquals("[图片]", parsed.turns[2].text)
        assertEquals("林夏", parsed.turns[2].sourceSpeakerName)

        // 5. User picks "阿明" as self -> batch maps all bubbles + infers counterpart header
        val (resolvedTurns, inferredHeader) = WechatShareTextParser.assignSelfSpeaker(
            turns = parsed.turns,
            selfSpeakerName = "阿明",
            currentHeaderTitle = parsed.detectedHeaderTitle,
            isLikelyGroupChat = parsed.isLikelyGroupChat,
        )
        assertEquals("林夏", inferredHeader)
        assertEquals(Speaker.OTHER, resolvedTurns[0].speaker)
        assertEquals(Speaker.ME, resolvedTurns[1].speaker)
        assertEquals(Speaker.OTHER, resolvedTurns[2].speaker)
        assertTrue(resolvedTurns[2].isImagePlaceholder)
        assertEquals(Speaker.OTHER, resolvedTurns[3].speaker)
        assertTrue(resolvedTurns.none { it.needsConfirmation || it.speaker == Speaker.UNKNOWN })

        // 6. Verify GBK-encoded TXT body + nickname "A" still forces explicit self-pick
        val gbkBodyTxt = """
            ·A
            2026年12月22日 09:05
            早上好，资料我发你了

            ·林夏
            2026年12月22日 09:08
            收到，辛苦啦
        """.trimIndent()
        val gbkBodyZip = buildZipBytes(
            charset = gbk,
            entries = listOf("聊天记录.txt" to gbkBodyTxt.toByteArray(gbk)),
        )
        val gbkExtract = WechatZipArchiveExtractor.extractFromBytes(gbkBodyZip) as ZipExtractResult.Success
        val gbkParsed = WechatShareTextParser.parse(gbkExtract.text, gbkExtract.suggestedSubject)
        assertTrue("Nickname 'A' in native TXT must not bypass user role pick", gbkParsed.needsSpeakerRolePick)
        assertEquals(listOf("A", "林夏"), gbkParsed.detectedSpeakers)
        assertEquals("早上好，资料我发你了", gbkParsed.turns[0].text)
    }

    @Test
    fun enforcesZipBombAndSecurityLimitsOnWechatZipArchive() {
        val ctx = RuntimeEnvironment.getApplication()
        Robolectric.buildContentProvider(InMemoryTextContentProvider::class.java)
            .create("app.zhiwei.chatreview.testshare")

        // 1. file:// scheme must be rejected for ZIP intents
        val fileZipIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///sdcard/chat.zip"))
        }
        val fileBlocked = ShareIntentExtractor.extract(ctx, fileZipIntent)
        assertTrue("file:// ZIP URI must be rejected", fileBlocked is IncomingSharePayload.Error)

        // 2. Entry count bomb (> MAX_ZIP_ENTRIES) must be blocked
        val manyEntries = (1..(WechatZipArchiveExtractor.MAX_ZIP_ENTRIES + 8)).map { idx ->
            "img_$idx.jpg" to byteArrayOf(1, 2, 3)
        }
        val entryBombZip = buildZipBytes(StandardCharsets.UTF_8, manyEntries)
        val entryBombRes = WechatZipArchiveExtractor.extractFromBytes(entryBombZip)
        assertTrue("Excessive entry count must fail", entryBombRes is ZipExtractResult.Error)

        // 3. TXT decompression zip bomb (> MAX_TXT_UNCOMPRESSED_BYTES) must be blocked
        val hugeZeroTxt = ByteArray(WechatZipArchiveExtractor.MAX_TXT_UNCOMPRESSED_BYTES + 65_536) { 'A'.code.toByte() }
        val txtBombZip = buildZipBytes(StandardCharsets.UTF_8, listOf("聊天记录.txt" to hugeZeroTxt))
        assertTrue("Compressed zip bomb should be tiny compared to payload", txtBombZip.size < 32_768)
        val txtBombRes = WechatZipArchiveExtractor.extractFromBytes(txtBombZip)
        assertTrue("TXT zip bomb must be rejected", txtBombRes is ZipExtractResult.Error)

        // 4. ZIP with attachments only (no .txt) returns clear error
        val noTxtZip = buildZipBytes(StandardCharsets.UTF_8, listOf("photo.jpg" to byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
        val noTxtRes = WechatZipArchiveExtractor.extractFromBytes(noTxtZip)
        assertTrue("ZIP without .txt must return Error", noTxtRes is ZipExtractResult.Error)

        // 5. application/octet-stream with non-ZIP binary bytes returns Error; plain text succeeds
        InMemoryTextContentProvider.files["random.bin"] = byteArrayOf(0x00, 0x01, 0x02, 0x7F, 0x00, 0x09)
        val binIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://app.zhiwei.chatreview.testshare/random.bin"))
        }
        assertTrue(ShareIntentExtractor.extract(ctx, binIntent) is IncomingSharePayload.Error)

        InMemoryTextContentProvider.files["plain.dat"] = "我：hello\n对方：hi".toByteArray(StandardCharsets.UTF_8)
        val plainOctetIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, Uri.parse("content://app.zhiwei.chatreview.testshare/plain.dat"))
        }
        val plainRes = ShareIntentExtractor.extract(ctx, plainOctetIntent) as IncomingSharePayload.Text
        assertFalse(plainRes.isFromWechatZip)
        assertEquals("我：hello\n对方：hi", plainRes.text)
    }

    private fun buildZipBytes(
        charset: Charset,
        entries: List<Pair<String, ByteArray>>,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos, charset).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    class InMemoryTextContentProvider : ContentProvider() {
        companion object {
            val files = mutableMapOf<String, ByteArray>()
        }

        override fun onCreate(): Boolean = true
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String = "text/plain"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int = 0

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            val key = uri.lastPathSegment ?: error("missing key")
            val bytes = files[key] ?: error("not found: $key")
            val tmp = File.createTempFile("share_test_", ".txt", context?.cacheDir)
            tmp.writeBytes(bytes)
            tmp.deleteOnExit()
            return ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
        }
    }
}
