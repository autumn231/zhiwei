package app.zhiwei.chatreview.core.share

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Payload extracted from an incoming Android system share Intent (ACTION_SEND / ACTION_SEND_MULTIPLE).
 * Image shares, WeChat native ZIP chat archives, and text shares are handled without adding any
 * extra permissions.
 */
sealed interface IncomingSharePayload {
    data class Images(val uris: List<Uri>) : IncomingSharePayload
    data class Text(
        val text: String,
        val subject: String? = null,
        val sourceCount: Int = 1,
        val wasTruncated: Boolean = false,
        val isFromWechatZip: Boolean = false,
        val ignoredAttachmentCount: Int = 0,
    ) : IncomingSharePayload
    data class Error(val message: String) : IncomingSharePayload
}

/**
 * Safe, bounded extractor for ACTION_SEND and ACTION_SEND_MULTIPLE intents.
 * External intents and content:// streams are treated as untrusted input:
 * - Only content:// URIs are read from EXTRA_STREAM / ClipData (no file:// path traversal).
 * - ZIP archives (application/zip, application/octet-stream, or PK magic bytes) are unpacked
 *   strictly in memory via [WechatZipArchiveExtractor] with entry-count and size caps.
 * - Text stream reads are bounded by MAX_TOTAL_BYTES and MAX_STREAM_ITEMS to prevent OOM.
 */
object ShareIntentExtractor {

    const val MAX_TOTAL_BYTES = 512 * 1024 // 512 KiB hard cap across shared plain text streams
    const val MAX_TOTAL_CHARS = 120_000
    const val MAX_STREAM_ITEMS = 16

    private val ZIP_MIME_TYPES = setOf(
        "application/zip",
        "application/x-zip-compressed",
        "application/x-zip",
        "multipart/x-zip",
    )

    private val OCTET_STREAM_MIME_TYPES = setOf(
        "application/octet-stream",
    )

    private val GB18030_CHARSET: Charset = runCatching { Charset.forName("GB18030") }
        .getOrElse {
            runCatching { Charset.forName("GBK") }.getOrDefault(StandardCharsets.UTF_8)
        }

    fun isImageShare(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        return intent.type?.lowercase()?.startsWith("image/") == true
    }

    fun isArchiveOrBinaryShare(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        val mime = normalizedMime(intent.type)
        return mime in ZIP_MIME_TYPES || mime in OCTET_STREAM_MIME_TYPES
    }

    fun isTextShare(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        val mime = normalizedMime(intent.type)
        if (mime.startsWith("text/")) return true
        // Fallback when sender leaves MIME blank or generic but supplies EXTRA_TEXT
        if ((mime.isEmpty() || mime == "*/*") &&
            (intent.hasExtra(Intent.EXTRA_TEXT) || intent.hasExtra(Intent.EXTRA_HTML_TEXT))
        ) {
            return true
        }
        return false
    }

    fun extract(context: Context, intent: Intent?): IncomingSharePayload? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> extractSingle(context, intent)
            Intent.ACTION_SEND_MULTIPLE -> extractMultiple(context, intent)
            else -> null
        }
    }

    private fun extractSingle(context: Context, intent: Intent): IncomingSharePayload? {
        if (isImageShare(intent)) {
            val uri = getParcelableExtraCompat(intent, Intent.EXTRA_STREAM)
            return if (uri != null) IncomingSharePayload.Images(listOf(uri)) else null
        }
        val isArchiveMime = isArchiveOrBinaryShare(intent)
        val isTextMime = isTextShare(intent)
        if (!isArchiveMime && !isTextMime) return null

        val mime = normalizedMime(intent.type)
        var subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val parts = mutableListOf<String>()
        var truncated = false
        var fromZip = false
        var ignoredAttachments = 0

        val streamUri = getParcelableExtraCompat(intent, Intent.EXTRA_STREAM)
            ?: firstClipUri(intent)

        if (isArchiveMime && streamUri != null) {
            when (val read = readStreamUriSafely(context.contentResolver, streamUri, mime, MAX_TOTAL_BYTES)) {
                is StreamReadResult.Success -> {
                    if (read.text.isNotBlank()) parts.add(read.text)
                    truncated = truncated || read.truncated
                    fromZip = fromZip || read.fromZip
                    ignoredAttachments += read.ignoredAttachments
                    if (subject == null && !read.suggestedSubject.isNullOrBlank()) {
                        subject = read.suggestedSubject
                    }
                }
                is StreamReadResult.Error -> return IncomingSharePayload.Error(read.message)
            }
        } else {
            val directText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                ?: intent.getStringExtra(Intent.EXTRA_HTML_TEXT)?.let(::stripHtmlTags)
            if (!directText.isNullOrBlank()) {
                parts.add(directText)
            } else if (streamUri != null) {
                when (val read = readStreamUriSafely(context.contentResolver, streamUri, mime, MAX_TOTAL_BYTES)) {
                    is StreamReadResult.Success -> {
                        if (read.text.isNotBlank()) parts.add(read.text)
                        truncated = truncated || read.truncated
                        fromZip = fromZip || read.fromZip
                        ignoredAttachments += read.ignoredAttachments
                        if (subject == null && !read.suggestedSubject.isNullOrBlank()) {
                            subject = read.suggestedSubject
                        }
                    }
                    is StreamReadResult.Error -> return IncomingSharePayload.Error(read.message)
                }
            }
        }

        if (parts.isEmpty()) {
            val clipResult = extractClipData(context, intent, mime)
            if (clipResult.errorMessage != null && clipResult.parts.isEmpty()) {
                return IncomingSharePayload.Error(clipResult.errorMessage)
            }
            parts.addAll(clipResult.parts)
            truncated = truncated || clipResult.truncated
            fromZip = fromZip || clipResult.fromZip
            ignoredAttachments += clipResult.ignoredAttachments
            if (subject == null && !clipResult.suggestedSubject.isNullOrBlank()) {
                subject = clipResult.suggestedSubject
            }
        }

        return finalizeTextPayload(
            parts = parts,
            subject = subject,
            initialTruncated = truncated,
            isFromWechatZip = fromZip,
            ignoredAttachmentCount = ignoredAttachments,
        )
    }

    private fun extractMultiple(context: Context, intent: Intent): IncomingSharePayload? {
        if (isImageShare(intent)) {
            val uris = getParcelableArrayListExtraCompat(intent, Intent.EXTRA_STREAM)
            return if (!uris.isNullOrEmpty()) IncomingSharePayload.Images(uris) else null
        }
        val isArchiveMime = isArchiveOrBinaryShare(intent)
        val isTextMime = isTextShare(intent)
        if (!isArchiveMime && !isTextMime) return null

        val mime = normalizedMime(intent.type)
        var subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val parts = mutableListOf<String>()
        var truncated = false
        var fromZip = false
        var ignoredAttachments = 0
        var remainingBytes = MAX_TOTAL_BYTES

        if (!isArchiveMime) {
            val textList = intent.getCharSequenceArrayListExtra(Intent.EXTRA_TEXT)
            if (!textList.isNullOrEmpty()) {
                for (item in textList.take(MAX_STREAM_ITEMS)) {
                    val str = item?.toString().orEmpty()
                    if (str.isNotBlank()) parts.add(str)
                }
                if (textList.size > MAX_STREAM_ITEMS) truncated = true
            } else {
                val singleText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                if (!singleText.isNullOrBlank()) parts.add(singleText)
            }
        }

        val streamUris = getParcelableArrayListExtraCompat(intent, Intent.EXTRA_STREAM)
        if (!streamUris.isNullOrEmpty()) {
            if (streamUris.size > MAX_STREAM_ITEMS) truncated = true
            var firstStreamError: String? = null
            for (uri in streamUris.take(MAX_STREAM_ITEMS)) {
                if (remainingBytes <= 0 && !isArchiveMime) {
                    truncated = true
                    break
                }
                val budget = if (remainingBytes > 0) remainingBytes else MAX_TOTAL_BYTES
                when (val read = readStreamUriSafely(context.contentResolver, uri, mime, budget)) {
                    is StreamReadResult.Success -> {
                        if (!read.fromZip) {
                            remainingBytes = (remainingBytes - read.bytesRead).coerceAtLeast(0)
                        }
                        if (read.text.isNotBlank()) parts.add(read.text)
                        truncated = truncated || read.truncated
                        fromZip = fromZip || read.fromZip
                        ignoredAttachments += read.ignoredAttachments
                        if (subject == null && !read.suggestedSubject.isNullOrBlank()) {
                            subject = read.suggestedSubject
                        }
                    }
                    is StreamReadResult.Error -> {
                        if (firstStreamError == null) firstStreamError = read.message
                    }
                }
            }
            if (parts.isEmpty() && firstStreamError != null) {
                return IncomingSharePayload.Error(firstStreamError)
            }
        }

        if (parts.isEmpty()) {
            val clipResult = extractClipData(context, intent, mime)
            if (clipResult.errorMessage != null && clipResult.parts.isEmpty()) {
                return IncomingSharePayload.Error(clipResult.errorMessage)
            }
            parts.addAll(clipResult.parts)
            truncated = truncated || clipResult.truncated
            fromZip = fromZip || clipResult.fromZip
            ignoredAttachments += clipResult.ignoredAttachments
            if (subject == null && !clipResult.suggestedSubject.isNullOrBlank()) {
                subject = clipResult.suggestedSubject
            }
        }

        return finalizeTextPayload(
            parts = parts,
            subject = subject,
            initialTruncated = truncated,
            isFromWechatZip = fromZip,
            ignoredAttachmentCount = ignoredAttachments,
        )
    }

    private data class ClipExtractOutcome(
        val parts: List<String>,
        val truncated: Boolean,
        val fromZip: Boolean,
        val ignoredAttachments: Int,
        val suggestedSubject: String?,
        val errorMessage: String?,
    )

    private fun extractClipData(context: Context, intent: Intent, mime: String): ClipExtractOutcome {
        val clip = intent.clipData ?: return ClipExtractOutcome(emptyList(), false, false, 0, null, null)
        val out = mutableListOf<String>()
        var truncated = clip.itemCount > MAX_STREAM_ITEMS
        var fromZip = false
        var ignoredAttachments = 0
        var suggestedSubject: String? = null
        var firstError: String? = null
        var remainingBytes = MAX_TOTAL_BYTES
        val count = minOf(clip.itemCount, MAX_STREAM_ITEMS)
        for (i in 0 until count) {
            val item = clip.getItemAt(i) ?: continue
            val direct = item.text?.toString()
            if (!direct.isNullOrBlank()) {
                out.add(direct)
                continue
            }
            val uri = item.uri
            if (uri != null && (remainingBytes > 0 || mime in ZIP_MIME_TYPES || mime in OCTET_STREAM_MIME_TYPES)) {
                val budget = if (remainingBytes > 0) remainingBytes else MAX_TOTAL_BYTES
                when (val read = readStreamUriSafely(context.contentResolver, uri, mime, budget)) {
                    is StreamReadResult.Success -> {
                        if (!read.fromZip) {
                            remainingBytes = (remainingBytes - read.bytesRead).coerceAtLeast(0)
                        }
                        if (read.text.isNotBlank()) out.add(read.text)
                        truncated = truncated || read.truncated
                        fromZip = fromZip || read.fromZip
                        ignoredAttachments += read.ignoredAttachments
                        if (suggestedSubject == null && !read.suggestedSubject.isNullOrBlank()) {
                            suggestedSubject = read.suggestedSubject
                        }
                    }
                    is StreamReadResult.Error -> {
                        if (firstError == null) firstError = read.message
                    }
                }
            }
        }
        return ClipExtractOutcome(out, truncated, fromZip, ignoredAttachments, suggestedSubject, firstError)
    }

    private fun firstClipUri(intent: Intent): Uri? {
        val clip = intent.clipData ?: return null
        for (i in 0 until minOf(clip.itemCount, MAX_STREAM_ITEMS)) {
            val uri = clip.getItemAt(i)?.uri
            if (uri != null) return uri
        }
        return null
    }

    private fun finalizeTextPayload(
        parts: List<String>,
        subject: String?,
        initialTruncated: Boolean,
        isFromWechatZip: Boolean,
        ignoredAttachmentCount: Int,
    ): IncomingSharePayload {
        val cleaned = parts
            .map { it.removePrefix("\uFEFF").trim() }
            .filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) {
            return IncomingSharePayload.Error("未在本次分享中检测到可用聊天文本内容，请重新选择聊天记录后分享。")
        }
        val joined = cleaned.joinToString("\n\n")
        val truncated = initialTruncated || joined.length > MAX_TOTAL_CHARS
        val bounded = if (joined.length > MAX_TOTAL_CHARS) {
            joined.substring(0, MAX_TOTAL_CHARS)
        } else {
            joined
        }
        return IncomingSharePayload.Text(
            text = bounded,
            subject = subject,
            sourceCount = cleaned.size,
            wasTruncated = truncated,
            isFromWechatZip = isFromWechatZip,
            ignoredAttachmentCount = ignoredAttachmentCount,
        )
    }

    private sealed interface StreamReadResult {
        data class Success(
            val text: String,
            val bytesRead: Int,
            val truncated: Boolean,
            val fromZip: Boolean = false,
            val ignoredAttachments: Int = 0,
            val suggestedSubject: String? = null,
        ) : StreamReadResult

        data class Error(val message: String) : StreamReadResult
    }

    private fun readStreamUriSafely(
        resolver: ContentResolver,
        uri: Uri,
        mime: String,
        maxPlainTextBytes: Int,
    ): StreamReadResult {
        // Security boundary: only accept content:// URIs granted by the system share sheet.
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.scheme, ignoreCase = true)) {
            return StreamReadResult.Error("出于安全限制，仅支持读取系统分享通道授权的聊天内容。")
        }

        // Sniff first 4 bytes to detect ZIP archives regardless of whether sender sets
        // application/zip, application/octet-stream, or text/plain.
        val isZipHeader = try {
            val prefix = ByteArray(4)
            val n = resolver.openInputStream(uri)?.use { input ->
                var off = 0
                while (off < prefix.size) {
                    val r = input.read(prefix, off, prefix.size - off)
                    if (r <= 0) break
                    off += r
                }
                off
            } ?: return StreamReadResult.Error("无法打开分享的内容，请重试。")
            WechatZipArchiveExtractor.isZipHeader(prefix, n)
        } catch (_: SecurityException) {
            return StreamReadResult.Error("分享内容读取授权已过期，请从微信重新转发。")
        } catch (_: Exception) {
            return StreamReadResult.Error("读取分享内容失败，请重试或直接复制文本后粘贴。")
        }

        if (isZipHeader || mime in ZIP_MIME_TYPES) {
            return when (val zipRes = WechatZipArchiveExtractor.extractFromContentUri(resolver, uri)) {
                is ZipExtractResult.Success -> StreamReadResult.Success(
                    text = zipRes.text,
                    bytesRead = zipRes.text.length,
                    truncated = false,
                    fromZip = true,
                    ignoredAttachments = zipRes.ignoredAttachmentCount,
                    suggestedSubject = zipRes.suggestedSubject,
                )
                is ZipExtractResult.Error -> StreamReadResult.Error(zipRes.message)
            }
        }

        // Non-ZIP stream (text/* or application/octet-stream plain text fallback)
        return readTextUriSafely(
            resolver = resolver,
            uri = uri,
            maxBytes = maxPlainTextBytes,
            rejectBinaryPayload = mime in OCTET_STREAM_MIME_TYPES,
        )
    }

    private fun readTextUriSafely(
        resolver: ContentResolver,
        uri: Uri,
        maxBytes: Int,
        rejectBinaryPayload: Boolean,
    ): StreamReadResult {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.scheme, ignoreCase = true)) {
            return StreamReadResult.Error("出于安全限制，仅支持读取系统分享通道授权的文本内容。")
        }
        return try {
            resolver.openInputStream(uri)?.use { input ->
                val baos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                var truncated = false
                while (true) {
                    val toRead = minOf(buf.size, maxBytes - total + 1)
                    if (toRead <= 0) {
                        truncated = true
                        break
                    }
                    val n = input.read(buf, 0, toRead)
                    if (n <= 0) break
                    if (total + n > maxBytes) {
                        val allowed = maxBytes - total
                        if (allowed > 0) baos.write(buf, 0, allowed)
                        total = maxBytes
                        truncated = true
                        break
                    }
                    baos.write(buf, 0, n)
                    total += n
                }
                val rawBytes = baos.toByteArray()
                if (rejectBinaryPayload && looksLikeBinaryBytes(rawBytes)) {
                    return StreamReadResult.Error("该文件不是可解析的微信聊天记录（ZIP 或纯文本）。")
                }
                val decoded = decodeTextBytes(rawBytes)
                StreamReadResult.Success(decoded, total, truncated)
            } ?: StreamReadResult.Error("无法打开分享的文本内容，请重试。")
        } catch (_: SecurityException) {
            StreamReadResult.Error("分享内容读取授权已过期，请从微信重新分享。")
        } catch (_: Exception) {
            StreamReadResult.Error("读取分享文本失败，请尝试复制文本后直接粘贴。")
        }
    }

    private fun looksLikeBinaryBytes(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        // Allow UTF-16 BOM text files
        if (bytes.size >= 2 &&
            ((bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) ||
                (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()))
        ) {
            return false
        }
        val checkLen = minOf(bytes.size, 4096)
        for (i in 0 until checkLen) {
            if (bytes[i] == 0.toByte()) return true
        }
        return false
    }

    internal fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // Handle UTF-16 BOMs and UTF-8 BOM first; otherwise try strict UTF-8 and fall back to GB18030/GBK.
        return when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            bytes.size >= 3 &&
                bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() &&
                bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
            else -> try {
                val decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                decoder.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                String(bytes, GB18030_CHARSET)
            }
        }
    }

    internal fun stripHtmlTags(html: String): String =
        html.replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|tr)>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .trim()

    private fun normalizedMime(rawMime: String?): String =
        rawMime?.substringBefore(';')?.trim()?.lowercase().orEmpty()

    @Suppress("DEPRECATION")
    private fun getParcelableExtraCompat(intent: Intent, name: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(name, Uri::class.java)
        } else {
            intent.getParcelableExtra(name)
        }

    @Suppress("DEPRECATION")
    private fun getParcelableArrayListExtraCompat(intent: Intent, name: String): ArrayList<Uri>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(name, Uri::class.java)
        } else {
            intent.getParcelableArrayListExtra(name)
        }
}
