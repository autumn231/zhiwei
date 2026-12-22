package app.zhiwei.chatreview.core.share

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Result of in-memory extraction of a WeChat forwarded chat archive (ZIP).
 * Never writes extracted entries to disk.
 */
sealed interface ZipExtractResult {
    data class Success(
        val text: String,
        val suggestedSubject: String?,
        val extractedTxtCount: Int,
        val ignoredAttachmentCount: Int,
    ) : ZipExtractResult

    data class Error(val message: String) : ZipExtractResult
}

/**
 * Pure in-memory, bounded extractor for WeChat native forwarded chat ZIP archives.
 *
 * Security & compatibility properties:
 * - Only reads content:// URIs granted by the Android share sheet (rejects file:// etc.).
 * - Never writes archive entries to storage (immune to Zip Slip path traversal).
 * - Handles UTF-8 and GBK-encoded ZIP entry names (retries with GBK when UTF-8 decoding fails
 *   or yields replacement characters U+FFFD).
 * - Extracts only chat record `.txt` entries and safely ignores media/file attachments.
 * - Enforces hard limits on entry count, compressed stream size, extracted TXT size, and total
 *   uncompressed bytes scanned across all entries to defend against zip bombs.
 */
object WechatZipArchiveExtractor {

    const val MAX_ZIP_ENTRIES = 512
    const val MAX_COMPRESSED_STREAM_BYTES = 32 * 1024 * 1024 // 32 MiB compressed archive cap
    const val MAX_TXT_UNCOMPRESSED_BYTES = 1 * 1024 * 1024 // 1 MiB extracted TXT cap
    const val MAX_TOTAL_UNCOMPRESSED_BYTES = 64 * 1024 * 1024 // 64 MiB total scan cap (incl. skipped attachments)
    const val MAX_TXT_FILES = 16

    private val GBK_CHARSET: Charset = runCatching { Charset.forName("GBK") }
        .getOrDefault(StandardCharsets.UTF_8)

    private val NATIVE_DOT_HINT_REGEX = Regex("(?m)^[·•・‧]\\s*\\S+")
    private val NATIVE_DATE_HINT_REGEX = Regex("(?m)^\\d{4}[-/年.]\\d{1,2}[-/月.]\\d{1,2}日?\\s+\\d{1,2}:\\d{2}")

    fun isZipHeader(bytes: ByteArray, length: Int = bytes.size): Boolean {
        if (length < 4) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        if (b0 != 0x50 || b1 != 0x4B) return false // 'P', 'K'
        return (b2 == 0x03 && b3 == 0x04) || // local file header
            (b2 == 0x05 && b3 == 0x06) || // empty archive EOCD
            (b2 == 0x07 && b3 == 0x08) // spanned archive
    }

    fun extractFromContentUri(resolver: ContentResolver, uri: Uri): ZipExtractResult {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.scheme, ignoreCase = true)) {
            return ZipExtractResult.Error("出于安全限制，仅支持读取系统分享通道授权的聊天压缩包。")
        }
        return try {
            // Quick magic-bytes sniff so non-ZIP files fail fast with a clear message
            val header = ByteArray(4)
            val headerRead = resolver.openInputStream(uri)?.use { input ->
                readFullyUpTo(input, header)
            } ?: return ZipExtractResult.Error("无法打开分享的压缩包，请重试。")
            if (!isZipHeader(header, headerRead)) {
                return ZipExtractResult.Error("分享的文件不是有效的微信聊天记录压缩包（ZIP）。")
            }

            extractWithCharsetFallback {
                resolver.openInputStream(uri)
                    ?: throw IOException("ContentResolver returned null InputStream")
            }
        } catch (_: SecurityException) {
            ZipExtractResult.Error("分享压缩包读取授权已过期，请从微信重新转发。")
        } catch (ex: ZipSafetyLimitException) {
            ZipExtractResult.Error(ex.message ?: "压缩包超过安全解析上限，已中止读取。")
        } catch (_: ZipException) {
            ZipExtractResult.Error("压缩包格式异常或已加密，无法解析聊天记录。")
        } catch (_: Exception) {
            ZipExtractResult.Error("读取聊天记录压缩包失败，请重新从微信转发或直接复制文本。")
        }
    }

    fun extractFromBytes(bytes: ByteArray): ZipExtractResult {
        if (!isZipHeader(bytes, bytes.size)) {
            return ZipExtractResult.Error("分享的文件不是有效的微信聊天记录压缩包（ZIP）。")
        }
        return try {
            extractWithCharsetFallback { ByteArrayInputStream(bytes) }
        } catch (ex: ZipSafetyLimitException) {
            ZipExtractResult.Error(ex.message ?: "压缩包超过安全解析上限，已中止读取。")
        } catch (_: ZipException) {
            ZipExtractResult.Error("压缩包格式异常或已加密，无法解析聊天记录。")
        } catch (_: Exception) {
            ZipExtractResult.Error("读取聊天记录压缩包失败，请重新从微信转发或直接复制文本。")
        }
    }

    private fun extractWithCharsetFallback(openStream: () -> InputStream): ZipExtractResult {
        return try {
            openStream().use { raw ->
                extractSinglePass(raw, StandardCharsets.UTF_8, allowCharsetFallback = true)
            }
        } catch (_: CharsetFallbackNeededException) {
            openStream().use { raw ->
                extractSinglePass(raw, GBK_CHARSET, allowCharsetFallback = false)
            }
        }
    }

    private data class TxtCandidate(
        val entryPath: String,
        val baseName: String,
        val isRootLevel: Boolean,
        val text: String,
        val score: Int,
    )

    private fun extractSinglePass(
        rawStream: InputStream,
        charset: Charset,
        allowCharsetFallback: Boolean,
    ): ZipExtractResult {
        val boundedCompressed = BoundedInputStream(rawStream, MAX_COMPRESSED_STREAM_BYTES.toLong())
        val zis = ZipInputStream(boundedCompressed, charset)

        var entryCount = 0
        var totalTxtBytes = 0L
        var totalScannedUncompressedBytes = 0L
        var ignoredAttachmentCount = 0
        val txtCandidates = mutableListOf<TxtCandidate>()
        val copyBuf = ByteArray(8192)

        while (true) {
            val entry = try {
                zis.nextEntry
            } catch (ex: IllegalArgumentException) {
                if (allowCharsetFallback) {
                    throw CharsetFallbackNeededException()
                }
                throw ex
            } ?: break

            entryCount++
            if (entryCount > MAX_ZIP_ENTRIES) {
                throw ZipSafetyLimitException("压缩包内文件条目数超过安全上限（$MAX_ZIP_ENTRIES），已中止解析。")
            }

            val rawName = entry.name.orEmpty()
            if (allowCharsetFallback && rawName.indexOf('\uFFFD') >= 0) {
                throw CharsetFallbackNeededException()
            }

            val normalizedPath = rawName.replace('\\', '/').trimStart('/')
            val isUnsafePath = normalizedPath.isEmpty() ||
                normalizedPath.split('/').any { it == ".." } ||
                normalizedPath.startsWith("__MACOSX/", ignoreCase = true) ||
                normalizedPath.substringAfterLast('/').startsWith("._")

            if (entry.isDirectory) {
                zis.closeEntry()
                continue
            }

            val declaredSize = entry.size
            if (declaredSize > MAX_TOTAL_UNCOMPRESSED_BYTES ||
                (declaredSize > 0 && totalScannedUncompressedBytes + declaredSize > MAX_TOTAL_UNCOMPRESSED_BYTES)
            ) {
                throw ZipSafetyLimitException("压缩包解压大小超过安全上限，已中止解析。")
            }

            val isTxtEntry = !isUnsafePath && normalizedPath.lowercase(Locale.ROOT).endsWith(".txt")
            if (isTxtEntry && txtCandidates.size < MAX_TXT_FILES) {
                if (declaredSize > MAX_TXT_UNCOMPRESSED_BYTES ||
                    (declaredSize > 0 && totalTxtBytes + declaredSize > MAX_TXT_UNCOMPRESSED_BYTES)
                ) {
                    throw ZipSafetyLimitException("聊天记录文本解压后超过安全上限（1 MB），已中止解析。")
                }
                val baos = ByteArrayOutputStream()
                while (true) {
                    val n = zis.read(copyBuf)
                    if (n <= 0) break
                    totalTxtBytes += n
                    totalScannedUncompressedBytes += n
                    if (totalTxtBytes > MAX_TXT_UNCOMPRESSED_BYTES) {
                        throw ZipSafetyLimitException("聊天记录文本解压后超过安全上限（1 MB），已中止解析。")
                    }
                    if (totalScannedUncompressedBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                        throw ZipSafetyLimitException("压缩包解压总大小超过安全上限，已中止解析。")
                    }
                    baos.write(copyBuf, 0, n)
                }
                val decoded = ShareIntentExtractor.decodeTextBytes(baos.toByteArray())
                    .removePrefix("\uFEFF")
                    .trim()
                if (decoded.isNotEmpty()) {
                    val fileName = normalizedPath.substringAfterLast('/')
                    val baseName = fileName.dropLast(4).trim() // strip ".txt"
                    val isRoot = !normalizedPath.contains('/')
                    txtCandidates.add(
                        TxtCandidate(
                            entryPath = normalizedPath,
                            baseName = baseName,
                            isRootLevel = isRoot,
                            text = decoded,
                            score = scoreChatTxtCandidate(baseName, isRoot, decoded),
                        ),
                    )
                }
            } else {
                // Ignore non-TXT attachments (images, audio, video, macOS metadata, etc.)
                // while still enforcing total uncompressed byte cap to defeat zip bombs.
                if (!isUnsafePath) {
                    ignoredAttachmentCount++
                }
                while (true) {
                    val n = zis.read(copyBuf)
                    if (n <= 0) break
                    totalScannedUncompressedBytes += n
                    if (totalScannedUncompressedBytes > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                        throw ZipSafetyLimitException("压缩包解压总大小超过安全上限，已中止解析。")
                    }
                }
            }
            zis.closeEntry()
        }

        if (txtCandidates.isEmpty()) {
            return ZipExtractResult.Error("压缩包内未找到聊天记录文本（.txt），请确认这是微信转发的聊天记录压缩包。")
        }

        val selected = selectChatTxtCandidates(txtCandidates)
        val joined = selected.joinToString("\n\n") { it.text }
        val suggestedSubject = selected.firstOrNull()?.baseName?.takeIf { it.isNotEmpty() }

        return ZipExtractResult.Success(
            text = joined,
            suggestedSubject = suggestedSubject,
            extractedTxtCount = selected.size,
            ignoredAttachmentCount = ignoredAttachmentCount + (txtCandidates.size - selected.size),
        )
    }

    private fun scoreChatTxtCandidate(baseName: String, isRoot: Boolean, text: String): Int {
        var score = 0
        if (isRoot) score += 20
        val lowerName = baseName.lowercase(Locale.ROOT)
        if (baseName.contains("聊天记录") || lowerName.contains("chat")) score += 30
        if (NATIVE_DOT_HINT_REGEX.containsMatchIn(text)) score += 40
        if (NATIVE_DATE_HINT_REGEX.containsMatchIn(text)) score += 30
        return score
    }

    private fun selectChatTxtCandidates(candidates: List<TxtCandidate>): List<TxtCandidate> {
        if (candidates.size == 1) return candidates
        val rootOnly = candidates.filter { it.isRootLevel }
        val pool = if (rootOnly.isNotEmpty()) rootOnly else candidates
        val bestScore = pool.maxOf { it.score }
        return if (bestScore >= 40) {
            pool.filter { it.score >= 40 }
        } else {
            listOf(pool.maxBy { it.score })
        }
    }

    private fun readFullyUpTo(input: InputStream, target: ByteArray): Int {
        var offset = 0
        while (offset < target.size) {
            val n = input.read(target, offset, target.size - offset)
            if (n <= 0) break
            offset += n
        }
        return offset
    }

    private class CharsetFallbackNeededException : RuntimeException()

    private class ZipSafetyLimitException(message: String) : IOException(message)

    private class BoundedInputStream(
        input: InputStream,
        private val maxBytes: Long,
    ) : FilterInputStream(input) {
        private var bytesRead: Long = 0L

        override fun read(): Int {
            val value = super.read()
            if (value != -1) {
                bytesRead++
                checkLimit()
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                bytesRead += n
                checkLimit()
            }
            return n
        }

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0) {
                bytesRead += skipped
                checkLimit()
            }
            return skipped
        }

        private fun checkLimit() {
            if (bytesRead > maxBytes) {
                throw ZipSafetyLimitException("压缩包体积超过安全上限（32 MB），已中止解析。")
            }
        }
    }
}
