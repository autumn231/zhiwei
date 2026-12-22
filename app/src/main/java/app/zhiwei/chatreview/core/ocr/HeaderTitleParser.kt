package app.zhiwei.chatreview.core.ocr

import app.zhiwei.chatreview.core.model.Speaker

data class BoxRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class OcrTextLine(
    val text: String,
    val box: BoxRect,
    val sampledGreenRatio: Float = 0f,
    val sampledWhiteRatio: Float = 0f,
    val bubbleRegionId: Int? = null,
    val bubbleRegionSpeaker: Speaker? = null,
)

data class HeaderParseResult(
    val title: String?,
    val isLikelyGroupChat: Boolean,
)

/**
 * Pure-Kotlin WeChat top navigation bar title extractor & group-chat detector.
 * Operates strictly on top 4%..13.5% band and rejects status-bar noise / chat bubbles.
 */
object HeaderTitleParser {

    private val STATUS_NOISE_REGEX = Regex(
        "^(?i)(vpn|wifi|wi-fi|5g|4g|lte|hd|volte|\\d{1,2}:\\d{2}|\\d{1,3}%|\\d+\\.?\\d*[km]?/s|中国移动|中国联通|中国电信|无服务)$",
    )
    private val SUBTITLE_NOISE_REGEX = Regex(
        "^(对方正在输入.*|正在输入.*|语音通话中.*|视频通话中.*|正在讲话.*|安全提示.*)$",
    )
    private val GROUP_COUNT_REGEX = Regex("^(.*?)\\s*[（(]\\s*(\\d{1,4})\\s*[)）]\\s*$")
    private val LEADING_UNREAD_REGEX = Regex("^[<‹〈←\\s]*([（(]\\s*\\d{1,4}\\+?\\s*[)）]|\\d{1,3}\\+?)\\s*")
    private val TRAILING_MENU_REGEX = Regex("[\\s.·…•]+$")
    private val PURE_PUNCT_OR_DIGITS_REGEX = Regex("^[\\p{Punct}\\s\\d+·…•<>‹〈←→]+$")

    fun parse(
        lines: List<OcrTextLine>,
        imageWidth: Int,
        imageHeight: Int,
    ): HeaderParseResult {
        if (lines.isEmpty() || imageWidth <= 0 || imageHeight <= 0) {
            return HeaderParseResult(title = null, isLikelyGroupChat = false)
        }

        val minY = imageHeight * 0.038f
        val maxY = imageHeight * 0.138f
        val minCenterX = imageWidth * 0.14f
        val maxCenterX = imageWidth * 0.86f

        val candidates = lines.filter { line ->
            val cy = line.box.centerY
            val cx = line.box.centerX
            cy in minY..maxY &&
                cx in minCenterX..maxCenterX &&
                line.box.height <= imageHeight * 0.06f &&
                line.box.width <= imageWidth * 0.78f
        }.sortedWith(compareBy<OcrTextLine> { it.box.top }.thenBy { it.box.left })

        if (candidates.isEmpty()) {
            return HeaderParseResult(title = null, isLikelyGroupChat = false)
        }

        for (candidate in candidates) {
            val raw = candidate.text.trim()
            if (raw.isEmpty()) continue
            if (STATUS_NOISE_REGEX.matches(raw)) continue
            if (SUBTITLE_NOISE_REGEX.matches(raw)) continue

            // Ignore right-edge menu dots or left-edge back unread count alone
            if (candidate.box.left > imageWidth * 0.78f) continue
            if (candidate.box.right < imageWidth * 0.22f && PURE_PUNCT_OR_DIGITS_REGEX.matches(raw)) continue

            var cleaned = raw
                .replace(LEADING_UNREAD_REGEX, "")
                .replace(TRAILING_MENU_REGEX, "")
                .trim()

            if (cleaned.isEmpty() || PURE_PUNCT_OR_DIGITS_REGEX.matches(cleaned)) continue
            if (STATUS_NOISE_REGEX.matches(cleaned) || SUBTITLE_NOISE_REGEX.matches(cleaned)) continue

            var isGroup = false
            val groupMatch = GROUP_COUNT_REGEX.matchEntire(cleaned)
            if (groupMatch != null) {
                val baseName = groupMatch.groupValues[1].trim()
                val memberCount = groupMatch.groupValues[2].toIntOrNull() ?: 0
                if (baseName.isNotEmpty() && memberCount >= 3) {
                    isGroup = true
                    cleaned = baseName
                }
            }

            // Guard against mistaking a long chat sentence for a header title
            if (cleaned.length > 24 || cleaned.contains("。") || cleaned.contains("？") || cleaned.contains("！")) {
                continue
            }

            return HeaderParseResult(
                title = cleaned,
                isLikelyGroupChat = isGroup,
            )
        }

        return HeaderParseResult(title = null, isLikelyGroupChat = false)
    }
}
