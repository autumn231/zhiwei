package app.zhiwei.chatreview.core.share

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Payload extracted from an incoming Android system share Intent (ACTION_SEND / ACTION_SEND_MULTIPLE).
 * Image and text shares are separated cleanly so existing screenshot OCR and new WeChat text
 * forward reception coexist without adding any permissions.
 */
sealed interface IncomingSharePayload {
    data class Images(val uris: List<Uri>) : IncomingSharePayload
    data class Text(
        val text: String,
        val subject: String? = null,
        val sourceCount: Int = 1,
        val wasTruncated: Boolean = false,
    ) : IncomingSharePayload
    data class Error(val message: String) : IncomingSharePayload
}

/**
 * Safe, bounded extractor for ACTION_SEND and ACTION_SEND_MULTIPLE intents.
 * External intents and content:// streams are treated as untrusted input:
 * - Only content:// URIs are read from EXTRA_STREAM / ClipData (no file:// path traversal).
 * - Stream reads are bounded by MAX_TOTAL_BYTES and MAX_STREAM_ITEMS to prevent OOM.
 */
object ShareIntentExtractor {

    const val MAX_TOTAL_BYTES = 512 * 1024 // 512 KiB hard cap across all shared text streams
    const val MAX_TOTAL_CHARS = 120_000
    const val MAX_STREAM_ITEMS = 16

    fun isImageShare(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        return intent.type?.lowercase()?.startsWith("image/") == true
    }

    fun isTextShare(intent: Intent?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return false
        val mime = intent.type?.lowercase().orEmpty()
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
        if (!isTextShare(intent)) return null

        val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val parts = mutableListOf<String>()
        var truncated = false

        val directText = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            ?: intent.getStringExtra(Intent.EXTRA_HTML_TEXT)?.let(::stripHtmlTags)
        if (!directText.isNullOrBlank()) {
            parts.add(directText)
        } else {
            val streamUri = getParcelableExtraCompat(intent, Intent.EXTRA_STREAM)
            if (streamUri != null) {
                when (val read = readTextUriSafely(context.contentResolver, streamUri, MAX_TOTAL_BYTES)) {
                    is StreamReadResult.Success -> {
                        if (read.text.isNotBlank()) parts.add(read.text)
                        truncated = truncated || read.truncated
                    }
                    is StreamReadResult.Error -> return IncomingSharePayload.Error(read.message)
                }
            }
        }

        if (parts.isEmpty()) {
            val clipParts = extractClipDataText(context, intent)
            parts.addAll(clipParts.first)
            truncated = truncated || clipParts.second
        }

        return finalizeTextPayload(parts, subject, truncated)
    }

    private fun extractMultiple(context: Context, intent: Intent): IncomingSharePayload? {
        if (isImageShare(intent)) {
            val uris = getParcelableArrayListExtraCompat(intent, Intent.EXTRA_STREAM)
            return if (!uris.isNullOrEmpty()) IncomingSharePayload.Images(uris) else null
        }
        if (!isTextShare(intent)) return null

        val subject = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        val parts = mutableListOf<String>()
        var truncated = false
        var remainingBytes = MAX_TOTAL_BYTES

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

        val streamUris = getParcelableArrayListExtraCompat(intent, Intent.EXTRA_STREAM)
        if (!streamUris.isNullOrEmpty()) {
            if (streamUris.size > MAX_STREAM_ITEMS) truncated = true
            var streamErrors = 0
            for (uri in streamUris.take(MAX_STREAM_ITEMS)) {
                if (remainingBytes <= 0) {
                    truncated = true
                    break
                }
                when (val read = readTextUriSafely(context.contentResolver, uri, remainingBytes)) {
                    is StreamReadResult.Success -> {
                        remainingBytes = (remainingBytes - read.bytesRead).coerceAtLeast(0)
                        if (read.text.isNotBlank()) parts.add(read.text)
                        truncated = truncated || read.truncated
                    }
                    is StreamReadResult.Error -> {
                        streamErrors++
                    }
                }
            }
            if (parts.isEmpty() && streamErrors > 0) {
                return IncomingSharePayload.Error("无法读取分享的文本文件，请确认文件为常见纯文本或直接复制文本后分享。")
            }
        }

        if (parts.isEmpty()) {
            val clipParts = extractClipDataText(context, intent)
            parts.addAll(clipParts.first)
            truncated = truncated || clipParts.second
        }

        return finalizeTextPayload(parts, subject, truncated)
    }

    private fun extractClipDataText(context: Context, intent: Intent): Pair<List<String>, Boolean> {
        val clip = intent.clipData ?: return emptyList<String>() to false
        val out = mutableListOf<String>()
        var truncated = clip.itemCount > MAX_STREAM_ITEMS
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
            if (uri != null && remainingBytes > 0) {
                val read = readTextUriSafely(context.contentResolver, uri, remainingBytes)
                if (read is StreamReadResult.Success) {
                    remainingBytes = (remainingBytes - read.bytesRead).coerceAtLeast(0)
                    if (read.text.isNotBlank()) out.add(read.text)
                    truncated = truncated || read.truncated
                }
            }
        }
        return out to truncated
    }

    private fun finalizeTextPayload(
        parts: List<String>,
        subject: String?,
        initialTruncated: Boolean,
    ): IncomingSharePayload {
        val cleaned = parts
            .map { it.removePrefix("\uFEFF").trim() }
            .filter { it.isNotEmpty() }
        if (cleaned.isEmpty()) {
            return IncomingSharePayload.Error("未在本次分享中检测到可用文本内容，请重新选择聊天记录后分享。")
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
        )
    }

    private sealed interface StreamReadResult {
        data class Success(val text: String, val bytesRead: Int, val truncated: Boolean) : StreamReadResult
        data class Error(val message: String) : StreamReadResult
    }

    private fun readTextUriSafely(
        resolver: ContentResolver,
        uri: Uri,
        maxBytes: Int,
    ): StreamReadResult {
        // Security boundary: only accept content:// URIs granted by the system share sheet.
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
                val decoded = decodeTextBytes(rawBytes)
                StreamReadResult.Success(decoded, total, truncated)
            } ?: StreamReadResult.Error("无法打开分享的文本内容，请重试。")
        } catch (_: SecurityException) {
            StreamReadResult.Error("分享内容读取授权已过期，请从微信重新分享。")
        } catch (_: Exception) {
            StreamReadResult.Error("读取分享文本失败，请尝试复制文本后直接粘贴。")
        }
    }

    internal fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // Handle UTF-16 BOMs if exported by certain desktop/OEM tools; default to UTF-8.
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
            else -> String(bytes, StandardCharsets.UTF_8)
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
