package app.zhiwei.chatreview.core.share

import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.FilteredOcrItem
import app.zhiwei.chatreview.core.model.Speaker
import java.util.UUID

enum class ShareParseConfidence {
    /** Structured WeChat / explicit dialogue parsed cleanly with resolved Me/Other roles. */
    HIGH,

    /** Structured messages parsed, but speaker identity ("who is ME") or partial lines need confirmation. */
    AMBIGUOUS,

    /** Format could not be reliably parsed; degraded to editable raw text + per-line speaker confirmation. */
    DEGRADED,
}

data class WechatShareParseResult(
    val rawText: String,
    val confidence: ShareParseConfidence,
    val turns: List<DialogueTurn>,
    val filteredItems: List<FilteredOcrItem>,
    val detectedSpeakers: List<String>,
    val needsSpeakerRolePick: Boolean,
    val detectedHeaderTitle: String?,
    val isLikelyGroupChat: Boolean,
    val parseSummary: String,
    val fallbackReason: String? = null,
)

/**
 * Original parser for WeChat merged-forward / exported chat text arriving via Android system share
 * (ACTION_SEND / ACTION_SEND_MULTIPLE) or direct paste.
 *
 * Supported formats:
 * 1. WeChat block header: `Speaker  2026-12-21 20:15` / `Speaker  20:15` followed by content lines
 * 2. Speaker + timestamp inline: `Speaker 20:15: Content` / `Speaker (20:15): Content`
 * 3. Timestamp-first: `[2026-12-21 20:15] Speaker: Content` / `2026-12-21 20:15 Speaker: Content`
 * 4. Colon-separated dialogue: `我：...` / `对方：...` / `林夏：...`
 *
 * When format confidence is low or ambiguous, degrades cleanly to editable text + pending
 * speaker-confirmation turns so downstream scoring never runs on misattributed roles.
 */
object WechatShareTextParser {

    const val MAX_TURNS = 400

    private val SELF_EXPLICIT_NAMES = setOf("我", "自己", "本人", "a", "me", "i", "myself")
    private val OTHER_EXPLICIT_NAMES = setOf("对方", "ta", "b", "other")

    private val DISALLOWED_SPEAKER_LABELS = setOf(
        "时间", "日期", "地点", "位置", "备注", "链接", "地址", "原因", "原因如下",
        "说明", "注意", "提示", "标题", "摘要", "问题", "回答", "来源", "价格",
        "电话", "手机", "邮箱", "网址", "微信", "微信号", "群聊", "聊天记录",
        "http", "https", "ftp", "mailto", "tel",
        "今天", "昨天", "前天", "明天", "上午", "下午", "晚上", "中午", "凌晨",
    )

    private val IMAGE_PLACEHOLDER_TOKENS = setOf(
        "[图片]", "[照片]", "[图片消息]", "[image]", "[photo]", "[picture]",
    )

    private val IMAGE_PLACEHOLDER_WITH_FILE_REGEX = Regex(
        "^\\[(?:图片|照片|图片消息|image|photo|picture)](?:\\s+(.+))?$",
        RegexOption.IGNORE_CASE,
    )

    private val MEDIA_PLACEHOLDER_WITH_FILENAME_REGEX = Regex(
        "^\\[(视频|语音|动画表情|表情|文件)]\\s+\\S+\\.[a-zA-Z0-9]{1,8}$",
    )

    // Native WeChat ZIP TXT format:
    //   ·昵称
    //   2026年12月21日 20:15
    //   正文 / [图片] filename.jpg
    private val NATIVE_DOT_SPEAKER_REGEX = Regex("^[·•・‧]\\s*(.{1,40}?)\\s*$")
    private val NATIVE_DATETIME_LINE_REGEX = Regex(
        "^(?:" +
            "\\d{4}年\\d{1,2}月\\d{1,2}日" +
            "|\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}" +
            "|\\d{1,2}月\\d{1,2}日" +
            "|\\d{1,2}[-/.]\\d{1,2}" +
            ")\\s+(?:(?:上午|下午|晚上|凌晨|中午)\\s*)?\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*(?:AM|PM|am|pm))?$",
    )
    private val NATIVE_DOT_INLINE_HEADER_REGEX = Regex(
        "^[·•・‧]\\s*(.{1,40}?)\\s+(" +
            "(?:\\d{4}年\\d{1,2}月\\d{1,2}日|\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2})" +
            "\\s+(?:(?:上午|下午|晚上|凌晨|中午)\\s*)?\\d{1,2}:\\d{2}(?::\\d{2})?" +
            ")$",
    )

    private val PURE_SEPARATOR_REGEX = Regex("^[\\-—–=_*·~•\\s]{3,}$")

    private val DATE_DIVIDER_REGEX = Regex(
        "^[\\-—–=·\\s]*(" +
            "\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}日?" +
            "|\\d{1,2}月\\d{1,2}日" +
            "|今天|昨天|前天|星期[一二三四五六日天]|周[一二三四五六日天]" +
            ")(?:\\s+(?:上午|下午|晚上|凌晨|中午)?\\s*\\d{1,2}:\\d{2}(?::\\d{2})?)?[\\-—–=·\\s]*$",
    )

    private val STANDALONE_TIME_REGEX = Regex(
        "^(?:(?:今天|昨天|前天|星期[一二三四五六日天]|周[一二三四五六日天])\\s+)?" +
            "(?:上午|下午|晚上|凌晨|中午)?\\s*(\\d{1,2}):(\\d{2})(?::\\d{2})?(?:\\s*(?:AM|PM|am|pm))?$",
    )

    private val SYSTEM_NOTICE_REGEX = Regex(
        "^(?:" +
            ".*撤回了一条消息.*" +
            "|.*拍了拍.*" +
            "|以上是打招呼的内容.*" +
            "|以下为新消息.*" +
            "|你们已经是好友.*" +
            "|你已添加了.*" +
            "|对方已将你添加.*" +
            "|消息已发出，但被对方拒收了.*" +
            "|开启了朋友验证.*" +
            "|\\[系统消息\\].*" +
            "|.*邀请.*加入了群聊.*" +
            "|.*修改群名为.*" +
            ")$",
    )

    private val TITLE_TWO_PARTIES_REGEX = Regex("^[「『\\[【]?(.{1,20}?)[和与](.{1,20}?)的聊天记录[」』\\]】]?$")
    private val TITLE_WITH_OTHER_REGEX = Regex("^[「『\\[【]?与(.{1,20}?)的聊天记录[」』\\]】]?$")
    private val TITLE_SINGLE_REGEX = Regex("^[「『\\[【]?(.{1,24}?)的聊天记录[」』\\]】]?$")
    private val TITLE_ENGLISH_REGEX = Regex("(?i)^chat\\s+history\\s+(?:for|with|of)\\s+(.{1,30})$")
    private val GROUP_COUNT_SUFFIX_REGEX = Regex("[（(]\\d+[）)]$")

    // Core timestamp fragment used inside message headers
    private const val DATE_PART =
        "(?:\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}日?|\\d{1,2}[-/]\\d{1,2}|\\d{1,2}月\\d{1,2}日|今天|昨天|前天|星期[一二三四五六日天]|周[一二三四五六日天])"
    private const val PERIOD_PART = "(?:上午|下午|晚上|凌晨|中午)"
    private const val CLOCK_PART = "\\d{1,2}:\\d{2}(?::\\d{2})?(?:\\s*(?:AM|PM|am|pm))?"
    private const val TIME_CORE =
        "(?:$DATE_PART\\s+(?:$PERIOD_PART\\s*)?$CLOCK_PART|(?:$PERIOD_PART\\s*)?$CLOCK_PART)"

    // Pattern A1: [2026-12-21 20:15] 林夏: 内容  OR  2026-12-21 20:15 林夏: 内容
    private val TS_FIRST_COLON_REGEX = Regex(
        "^[\\[\\(【]?\\s*($TIME_CORE)\\s*[\\]\\)】]?\\s+([^:：\\n]{1,22}?)\\s*[:：]\\s*(.*)$",
    )

    // Pattern A2: [2026-12-21 20:15] 林夏   OR   2026-12-21 20:15 林夏 (requires brackets or full date)
    private val TS_FIRST_BLOCK_BRACKET_REGEX = Regex(
        "^[\\[\\(【]\\s*($TIME_CORE)\\s*[\\]\\)】]\\s+([^:：\\n]{1,22}?)\\s*$",
    )
    private val TS_FIRST_BLOCK_FULLDATE_REGEX = Regex(
        "^(\\d{4}[-/年]\\d{1,2}[-/月]\\d{1,2}日?\\s+(?:$PERIOD_PART\\s*)?$CLOCK_PART)\\s+([^:：\\n]{1,22}?)\\s*$",
    )

    // Pattern B: 林夏  2026-12-21 20:15   OR   林夏 20:15: 内容   OR   林夏 (20:15): 内容
    private val SPEAKER_TS_REGEX = Regex(
        "^([^:：\\n]{1,22}?)\\s+[\\[\\(【]?\\s*($TIME_CORE)\\s*[\\]\\)】]?(?:\\s*[:：]\\s*(.*))?$",
    )

    // Pattern C: 林夏：内容  OR  我: 内容
    private val SPEAKER_COLON_REGEX = Regex(
        "^([^:：\\n]{1,22}?)\\s*[:：]\\s*(.+)$",
    )

    private val CLOCK_EXTRACT_REGEX = Regex("(\\d{1,2}):(\\d{2})")
    private val DISALLOWED_SPEAKER_PUNCT_REGEX = Regex("[。！？!?,，、；;<>《》/\\\\]")

    private data class TitleInfo(
        val detectedHeaderTitle: String?,
        val knownOtherName: String?,
        val knownSelfName: String?,
        val isLikelyGroupChat: Boolean,
    )

    private data class RawMessage(
        val rawSpeaker: String,
        val timestamp: String?,
        val lines: MutableList<String>,
        val hasTimestampHeader: Boolean,
    )

    fun parse(rawText: String, subject: String? = null): WechatShareParseResult {
        val normalized = rawText
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()

        if (normalized.isEmpty()) {
            return WechatShareParseResult(
                rawText = "",
                confidence = ShareParseConfidence.DEGRADED,
                turns = emptyList(),
                filteredItems = emptyList(),
                detectedSpeakers = emptyList(),
                needsSpeakerRolePick = false,
                detectedHeaderTitle = null,
                isLikelyGroupChat = false,
                parseSummary = "未检测到有效文本",
                fallbackReason = "分享内容为空，请粘贴或输入对话文本。",
            )
        }

        val allLines = normalized.split("\n")
        val filteredItems = mutableListOf<FilteredOcrItem>()

        // 1. Inspect subject and optional leading title line
        var titleInfo = subject?.let(::parseTitleLine)
        var startIdx = 0
        while (startIdx < allLines.size && allLines[startIdx].trim().isEmpty()) {
            startIdx++
        }
        if (startIdx < allLines.size) {
            val firstTrimmed = allLines[startIdx].trim()
            val lineTitle = parseTitleLine(firstTrimmed)
            if (lineTitle != null) {
                titleInfo = mergeTitleInfo(lineTitle, titleInfo)
                filteredItems.add(
                    FilteredOcrItem(
                        id = UUID.randomUUID().toString(),
                        text = firstTrimmed,
                        reason = "聊天记录标题",
                    ),
                )
                startIdx++
            }
        }

        // 2. Try WeChat native ZIP TXT format (`·昵称` / `年月日 时:分` / 正文) first.
        // Native TXT carries nicknames only without Me/Other direction, so user always picks "Me".
        val nativeDotParse = tryParseWechatNativeDotFormat(allLines, startIdx)
        if (nativeDotParse != null) {
            val combinedFiltered = filteredItems + nativeDotParse.filtered
            return buildStructuredResult(
                rawText = normalized,
                messages = nativeDotParse.messages,
                unmatchedLines = nativeDotParse.unmatchedLines,
                filteredItems = combinedFiltered,
                titleInfo = titleInfo,
                hasTimestamps = true,
                requireExplicitRolePick = true,
            )
        }

        // 3. Try structured timestamped WeChat merged-forward parsing
        val timestampedParse = tryParseTimestampedWechat(allLines, startIdx)
        if (timestampedParse != null) {
            val combinedFiltered = filteredItems + timestampedParse.filtered
            return buildStructuredResult(
                rawText = normalized,
                messages = timestampedParse.messages,
                unmatchedLines = timestampedParse.unmatchedLines,
                filteredItems = combinedFiltered,
                titleInfo = titleInfo,
                hasTimestamps = true,
            )
        }

        // 4. Try structured colon-separated parsing (`我：...` / `林夏：...`)
        val colonParse = tryParseColonDialogue(allLines, startIdx)
        if (colonParse != null) {
            val combinedFiltered = filteredItems + colonParse.filtered
            return buildStructuredResult(
                rawText = normalized,
                messages = colonParse.messages,
                unmatchedLines = colonParse.unmatchedLines,
                filteredItems = combinedFiltered,
                titleInfo = titleInfo,
                hasTimestamps = false,
            )
        }

        // 5. Degrade cleanly to editable raw text + per-line pending confirmation turns
        return buildDegradedResult(
            rawText = normalized,
            lines = allLines,
            startIdx = startIdx,
            leadingFiltered = filteredItems,
            titleInfo = titleInfo,
            reason = "未识别到完整的微信转发发言人/时间格式，已降级为可编辑文本；你可以修改原文后重新解析，或直接在下方逐条确认说话人。",
        )
    }

    /**
     * Re-assigns all turns belonging to [selfSpeakerName] as Speaker.ME and all other named
     * speakers as Speaker.OTHER. Also infers [detectedHeaderTitle] when it's a 1-on-1 chat.
     */
    fun assignSelfSpeaker(
        turns: List<DialogueTurn>,
        selfSpeakerName: String,
        currentHeaderTitle: String?,
        isLikelyGroupChat: Boolean,
    ): Pair<List<DialogueTurn>, String?> {
        val updated = turns.map { turn ->
            val src = turn.sourceSpeakerName
            when {
                src == null -> turn
                src == selfSpeakerName -> turn.copy(
                    speaker = Speaker.ME,
                    needsConfirmation = false,
                    confirmationHint = null,
                )
                else -> turn.copy(
                    speaker = Speaker.OTHER,
                    needsConfirmation = false,
                    confirmationHint = null,
                )
            }
        }
        val inferredHeader = if (!currentHeaderTitle.isNullOrBlank() || isLikelyGroupChat) {
            currentHeaderTitle
        } else {
            val otherNames = updated
                .mapNotNull { it.sourceSpeakerName }
                .filter { it != selfSpeakerName }
                .distinct()
            if (otherNames.size == 1) otherNames.first() else null
        }
        return updated to inferredHeader
    }

    private data class CandidateParse(
        val messages: List<RawMessage>,
        val unmatchedLines: List<String>,
        val filtered: List<FilteredOcrItem>,
    )

    private fun tryParseWechatNativeDotFormat(lines: List<String>, startIdx: Int): CandidateParse? {
        val messages = mutableListOf<RawMessage>()
        val unmatched = mutableListOf<String>()
        val filtered = mutableListOf<FilteredOcrItem>()

        var current: RawMessage? = null
        var blankStreak = 0
        var i = startIdx

        while (i < lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) {
                blankStreak++
                i++
                continue
            }
            if (PURE_SEPARATOR_REGEX.matches(trimmed)) {
                current = null
                blankStreak++
                i++
                continue
            }

            // Primary native format: Line i = `·昵称`, Line i+1 = `2026年12月21日 20:15`
            val dotSpeakerMatch = NATIVE_DOT_SPEAKER_REGEX.matchEntire(trimmed)
            if (dotSpeakerMatch != null && i + 1 < lines.size) {
                val nextTrimmed = lines[i + 1].trim()
                val speakerCandidate = dotSpeakerMatch.groupValues[1].trim()
                if (speakerCandidate.isNotEmpty() &&
                    !PURE_SEPARATOR_REGEX.matches(speakerCandidate) &&
                    NATIVE_DATETIME_LINE_REGEX.matches(nextTrimmed) &&
                    isPlausibleTimestamp(nextTrimmed)
                ) {
                    val msg = RawMessage(
                        rawSpeaker = speakerCandidate,
                        timestamp = nextTrimmed,
                        lines = mutableListOf(),
                        hasTimestampHeader = true,
                    )
                    messages.add(msg)
                    current = msg
                    blankStreak = 0
                    i += 2
                    continue
                }
            }

            // Variant: `·昵称 2026年12月21日 20:15` on one line
            val inlineDotMatch = NATIVE_DOT_INLINE_HEADER_REGEX.matchEntire(trimmed)
            if (inlineDotMatch != null) {
                val speakerCandidate = inlineDotMatch.groupValues[1].trim()
                val ts = inlineDotMatch.groupValues[2].trim()
                if (speakerCandidate.isNotEmpty() && isPlausibleTimestamp(ts)) {
                    val msg = RawMessage(
                        rawSpeaker = speakerCandidate,
                        timestamp = ts,
                        lines = mutableListOf(),
                        hasTimestampHeader = true,
                    )
                    messages.add(msg)
                    current = msg
                    blankStreak = 0
                    i++
                    continue
                }
            }

            if (DATE_DIVIDER_REGEX.matches(trimmed)) {
                current = null
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "日期分隔"))
                blankStreak = 0
                i++
                continue
            }
            if (SYSTEM_NOTICE_REGEX.matches(trimmed) && (current == null || blankStreak >= 1)) {
                current = null
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "系统提示"))
                blankStreak = 0
                i++
                continue
            }

            if (current != null) {
                current.lines.add(trimmed)
                blankStreak = 0
            } else {
                unmatched.add(trimmed)
                blankStreak = 0
            }
            i++
        }

        val nonEmptyMessages = messages.filter { it.lines.isNotEmpty() }
        if (nonEmptyMessages.isEmpty()) return null
        if (nonEmptyMessages.size == 1 && unmatched.isNotEmpty()) return null

        val matchedBodyCount = nonEmptyMessages.sumOf { it.lines.size }
        val totalBodyCount = matchedBodyCount + unmatched.size
        if (totalBodyCount == 0) return null

        val unmatchedRatio = unmatched.size.toFloat() / totalBodyCount.toFloat()
        if (unmatchedRatio >= 0.40f) return null

        return CandidateParse(nonEmptyMessages, unmatched, filtered)
    }

    private fun tryParseTimestampedWechat(lines: List<String>, startIdx: Int): CandidateParse? {
        val messages = mutableListOf<RawMessage>()
        val unmatched = mutableListOf<String>()
        val filtered = mutableListOf<FilteredOcrItem>()

        var current: RawMessage? = null
        var blankStreak = 0

        for (i in startIdx until lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) {
                blankStreak++
                continue
            }
            if (PURE_SEPARATOR_REGEX.matches(trimmed)) {
                blankStreak++
                continue
            }
            if (DATE_DIVIDER_REGEX.matches(trimmed)) {
                current = null
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "日期分隔"))
                blankStreak = 0
                continue
            }
            if (isStandaloneTime(trimmed)) {
                current = null
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "时间戳"))
                blankStreak = 0
                continue
            }
            if (SYSTEM_NOTICE_REGEX.matches(trimmed)) {
                current = null
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "系统提示"))
                blankStreak = 0
                continue
            }

            val header = matchTimestampedHeader(trimmed)
            if (header != null) {
                val msg = RawMessage(
                    rawSpeaker = header.speaker,
                    timestamp = header.timestamp,
                    lines = mutableListOf(),
                    hasTimestampHeader = true,
                )
                if (!header.inlineContent.isNullOrBlank()) {
                    msg.lines.add(header.inlineContent.trim())
                }
                messages.add(msg)
                current = msg
                blankStreak = 0
                continue
            }

            // If a timestamped block is active, attach continuation lines (WeChat multiline messages)
            if (current != null) {
                // If there was a double blank gap after an inline-only message, treat as unmatched prose
                if (blankStreak >= 2 && current.lines.isNotEmpty()) {
                    unmatched.add(trimmed)
                } else {
                    current.lines.add(trimmed)
                }
                blankStreak = 0
            } else {
                unmatched.add(trimmed)
                blankStreak = 0
            }
        }

        val nonEmptyMessages = messages.filter { it.lines.isNotEmpty() }
        if (nonEmptyMessages.isEmpty()) return null

        // Require at least 2 timestamped entries, OR 1 timestamped entry with 0 unmatched lines
        if (nonEmptyMessages.size == 1 && unmatched.isNotEmpty()) return null

        val matchedBodyCount = nonEmptyMessages.sumOf { it.lines.size }
        val totalBodyCount = matchedBodyCount + unmatched.size
        if (totalBodyCount == 0) return null

        val unmatchedRatio = unmatched.size.toFloat() / totalBodyCount.toFloat()
        if (unmatchedRatio >= 0.40f) return null

        return CandidateParse(nonEmptyMessages, unmatched, filtered)
    }

    private fun tryParseColonDialogue(lines: List<String>, startIdx: Int): CandidateParse? {
        val messages = mutableListOf<RawMessage>()
        val unmatched = mutableListOf<String>()
        val filtered = mutableListOf<FilteredOcrItem>()

        var explicitCount = 0
        var nicknameColonCount = 0
        var bodyLineCount = 0

        for (i in startIdx until lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty() || PURE_SEPARATOR_REGEX.matches(trimmed)) continue
            if (DATE_DIVIDER_REGEX.matches(trimmed)) {
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "日期分隔"))
                continue
            }
            if (isStandaloneTime(trimmed)) {
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "时间戳"))
                continue
            }
            if (SYSTEM_NOTICE_REGEX.matches(trimmed)) {
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "系统提示"))
                continue
            }

            bodyLineCount++
            val match = SPEAKER_COLON_REGEX.matchEntire(trimmed)
            if (match != null) {
                val rawSpeaker = match.groupValues[1].trim()
                val content = match.groupValues[2].trim()
                val isExplicit = isExplicitSpeaker(rawSpeaker)
                val isUrl = content.startsWith("//")
                if (!isUrl && content.isNotEmpty() && (isExplicit || isValidSpeakerName(rawSpeaker))) {
                    if (isExplicit) explicitCount++ else nicknameColonCount++
                    messages.add(
                        RawMessage(
                            rawSpeaker = rawSpeaker,
                            timestamp = null,
                            lines = mutableListOf(content),
                            hasTimestampHeader = false,
                        ),
                    )
                    continue
                }
            }
            unmatched.add(trimmed)
        }

        if (messages.isEmpty() || bodyLineCount == 0) return null

        val matchedCount = messages.size
        val coverage = matchedCount.toFloat() / bodyLineCount.toFloat()
        val distinctSpeakers = messages.map { canonicalSpeakerKey(it.rawSpeaker) }.distinct()

        // Explicit `我：`/`对方：` works even with 1 turn if all lines matched;
        // Nickname `林夏：...` without timestamps requires >= 2 turns and >= 70% coverage
        if (explicitCount > 0) {
            if (coverage < 0.65f) return null
        } else {
            if (nicknameColonCount < 2 || coverage < 0.70f || distinctSpeakers.size < 2) {
                return null
            }
        }

        return CandidateParse(messages, unmatched, filtered)
    }

    private fun buildStructuredResult(
        rawText: String,
        messages: List<RawMessage>,
        unmatchedLines: List<String>,
        filteredItems: List<FilteredOcrItem>,
        titleInfo: TitleInfo?,
        hasTimestamps: Boolean,
        requireExplicitRolePick: Boolean = false,
    ): WechatShareParseResult {
        val limitedMessages = messages.take(MAX_TURNS)
        val distinctRawSpeakers = linkedSetOf<String>()
        for (m in limitedMessages) {
            distinctRawSpeakers.add(m.rawSpeaker)
        }

        val hasExplicitSelf = !requireExplicitRolePick && distinctRawSpeakers.any { isExplicitSelf(it) }
        val hasExplicitOther = !requireExplicitRolePick && distinctRawSpeakers.any { isExplicitOther(it) }
        val isLikelyGroupChat = (titleInfo?.isLikelyGroupChat == true) || distinctRawSpeakers.size > 2

        // Determine if we know with high confidence who is ME vs OTHER.
        // For native WeChat ZIP TXT (`·昵称` / `年月日 时:分`), nicknames carry no Me/Other direction,
        // so we never auto-guess from nicknames or title and always ask the user to pick "Me".
        val knownSelfFromTitle = titleInfo?.knownSelfName
        val knownOtherFromTitle = titleInfo?.knownOtherName

        val resolvedSelfName: String? = if (requireExplicitRolePick) {
            null
        } else {
            when {
                hasExplicitSelf -> distinctRawSpeakers.firstOrNull { isExplicitSelf(it) }
                knownSelfFromTitle != null && distinctRawSpeakers.contains(knownSelfFromTitle) -> knownSelfFromTitle
                knownOtherFromTitle != null && !isLikelyGroupChat && distinctRawSpeakers.size == 2 &&
                    distinctRawSpeakers.contains(knownOtherFromTitle) ->
                    distinctRawSpeakers.firstOrNull { it != knownOtherFromTitle }
                hasExplicitOther && !isLikelyGroupChat && distinctRawSpeakers.size == 2 ->
                    distinctRawSpeakers.firstOrNull { !isExplicitOther(it) }
                else -> null
            }
        }

        val allSpeakersExplicit = !requireExplicitRolePick && distinctRawSpeakers.all { isExplicitSpeaker(it) }
        val needsSpeakerRolePick = requireExplicitRolePick || (!allSpeakersExplicit && resolvedSelfName == null)

        val turns = mutableListOf<DialogueTurn>()
        for (msg in limitedMessages) {
            val content = msg.lines.joinToString("\n").trim()
            if (content.isEmpty()) continue
            val isImg = isImagePlaceholder(content)
            val displayContent = if (isImg) "[图片]" else normalizeMediaPlaceholder(content)

            val speaker: Speaker
            val needsConfirm: Boolean
            val hint: String?

            when {
                !requireExplicitRolePick && isExplicitSelf(msg.rawSpeaker) -> {
                    speaker = Speaker.ME
                    needsConfirm = false
                    hint = null
                }
                !requireExplicitRolePick && isExplicitOther(msg.rawSpeaker) -> {
                    speaker = Speaker.OTHER
                    needsConfirm = false
                    hint = null
                }
                resolvedSelfName != null -> {
                    speaker = if (msg.rawSpeaker == resolvedSelfName) Speaker.ME else Speaker.OTHER
                    needsConfirm = false
                    hint = null
                }
                else -> {
                    speaker = Speaker.UNKNOWN
                    needsConfirm = true
                    hint = "发言人「${msg.rawSpeaker}」"
                }
            }

            turns.add(
                DialogueTurn(
                    id = UUID.randomUUID().toString(),
                    speaker = speaker,
                    text = displayContent,
                    isImagePlaceholder = isImg,
                    needsConfirmation = needsConfirm,
                    confirmationHint = hint,
                    sourceSpeakerName = if (!requireExplicitRolePick && isExplicitSpeaker(msg.rawSpeaker)) {
                        null
                    } else {
                        msg.rawSpeaker
                    },
                    sourceTimestamp = msg.timestamp,
                ),
            )
        }

        // Preserve any unmatched trailing/stray lines as pending-confirmation turns so zero content is lost
        for (line in unmatchedLines.take((MAX_TURNS - turns.size).coerceAtLeast(0))) {
            val isImg = isImagePlaceholder(line)
            turns.add(
                DialogueTurn(
                    id = UUID.randomUUID().toString(),
                    speaker = Speaker.UNKNOWN,
                    text = if (isImg) "[图片]" else line,
                    isImagePlaceholder = isImg,
                    needsConfirmation = true,
                    confirmationHint = "未匹配到发言人",
                ),
            )
        }

        if (turns.isEmpty()) {
            return buildDegradedResult(
                rawText = rawText,
                lines = rawText.split("\n"),
                startIdx = 0,
                leadingFiltered = filteredItems,
                titleInfo = titleInfo,
                reason = "未能提取到有效对话内容，已降级为可编辑文本。",
            )
        }

        val detectedHeaderTitle = titleInfo?.detectedHeaderTitle
            ?: if (!isLikelyGroupChat && resolvedSelfName != null) {
                distinctRawSpeakers.firstOrNull {
                    it != resolvedSelfName && !isExplicitSpeaker(it)
                }
            } else {
                null
            }

        val hasUnconfirmed = turns.any { it.needsConfirmation || it.speaker == Speaker.UNKNOWN }
        val confidence = if (!needsSpeakerRolePick && !hasUnconfirmed && unmatchedLines.isEmpty()) {
            ShareParseConfidence.HIGH
        } else {
            ShareParseConfidence.AMBIGUOUS
        }

        val speakerCandidates = if (needsSpeakerRolePick) {
            if (requireExplicitRolePick) {
                distinctRawSpeakers.toList()
            } else {
                distinctRawSpeakers.filterNot { isExplicitSpeaker(it) }
            }
        } else {
            emptyList()
        }

        val modeLabel = if (hasTimestamps) "微信转发记录" else "对话文本"
        val summary = when {
            confidence == ShareParseConfidence.HIGH ->
                "已从$modeLabel 解析 ${turns.size} 条气泡"
            needsSpeakerRolePick && speakerCandidates.size >= 2 ->
                "已解析 ${turns.size} 条气泡，识别到 ${speakerCandidates.size} 位发言人，请选择哪位是你本人"
            needsSpeakerRolePick && speakerCandidates.size == 1 ->
                "仅识别到 1 位发言人「${speakerCandidates.first()}」，请确认角色或编辑原文补充说话人"
            else ->
                "已解析 ${turns.size} 条气泡，其中 ${unmatchedLines.size} 条需确认说话人"
        }

        return WechatShareParseResult(
            rawText = rawText,
            confidence = confidence,
            turns = turns,
            filteredItems = filteredItems,
            detectedSpeakers = speakerCandidates,
            needsSpeakerRolePick = needsSpeakerRolePick,
            detectedHeaderTitle = detectedHeaderTitle,
            isLikelyGroupChat = isLikelyGroupChat,
            parseSummary = summary,
            fallbackReason = if (unmatchedLines.isNotEmpty()) {
                "有 ${unmatchedLines.size} 行未能自动归属发言人，可编辑原文或逐条点选角色。"
            } else {
                null
            },
        )
    }

    private fun buildDegradedResult(
        rawText: String,
        lines: List<String>,
        startIdx: Int,
        leadingFiltered: List<FilteredOcrItem>,
        titleInfo: TitleInfo?,
        reason: String,
    ): WechatShareParseResult {
        val filtered = leadingFiltered.toMutableList()
        val turns = mutableListOf<DialogueTurn>()

        for (i in startIdx until lines.size) {
            if (turns.size >= MAX_TURNS) break
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty() || PURE_SEPARATOR_REGEX.matches(trimmed)) continue
            if (DATE_DIVIDER_REGEX.matches(trimmed)) {
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "日期分隔"))
                continue
            }
            if (isStandaloneTime(trimmed)) {
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "时间戳"))
                continue
            }
            if (SYSTEM_NOTICE_REGEX.matches(trimmed)) {
                filtered.add(FilteredOcrItem(UUID.randomUUID().toString(), trimmed, "系统提示"))
                continue
            }
            val isImg = isImagePlaceholder(trimmed)
            turns.add(
                DialogueTurn(
                    id = UUID.randomUUID().toString(),
                    speaker = Speaker.UNKNOWN,
                    text = if (isImg) "[图片]" else trimmed,
                    isImagePlaceholder = isImg,
                    needsConfirmation = true,
                    confirmationHint = "请确认说话人",
                ),
            )
        }

        return WechatShareParseResult(
            rawText = rawText,
            confidence = ShareParseConfidence.DEGRADED,
            turns = turns,
            filteredItems = filtered,
            detectedSpeakers = emptyList(),
            needsSpeakerRolePick = false,
            detectedHeaderTitle = titleInfo?.detectedHeaderTitle,
            isLikelyGroupChat = titleInfo?.isLikelyGroupChat == true,
            parseSummary = "格式未完全识别 · 已保留 ${turns.size} 条待确认文本",
            fallbackReason = reason,
        )
    }

    private data class TimestampedHeader(
        val speaker: String,
        val timestamp: String,
        val inlineContent: String?,
    )

    private fun matchTimestampedHeader(line: String): TimestampedHeader? {
        // A1: [2026-12-21 20:15] 林夏: 内容  /  2026-12-21 20:15 林夏: 内容
        TS_FIRST_COLON_REGEX.matchEntire(line)?.let { m ->
            val ts = m.groupValues[1].trim()
            val sp = m.groupValues[2].trim()
            val inline = m.groupValues[3].trim().takeIf { it.isNotEmpty() }
            if (isPlausibleTimestamp(ts) && (isExplicitSpeaker(sp) || isValidSpeakerName(sp))) {
                return TimestampedHeader(sp, ts, inline)
            }
        }
        // A2a: [20:15] 林夏  (brackets present)
        TS_FIRST_BLOCK_BRACKET_REGEX.matchEntire(line)?.let { m ->
            val ts = m.groupValues[1].trim()
            val sp = m.groupValues[2].trim()
            if (isPlausibleTimestamp(ts) && (isExplicitSpeaker(sp) || isValidSpeakerName(sp))) {
                return TimestampedHeader(sp, ts, null)
            }
        }
        // A2b: 2026-12-21 20:15 林夏 (full date present)
        TS_FIRST_BLOCK_FULLDATE_REGEX.matchEntire(line)?.let { m ->
            val ts = m.groupValues[1].trim()
            val sp = m.groupValues[2].trim()
            if (isPlausibleTimestamp(ts) && (isExplicitSpeaker(sp) || isValidSpeakerName(sp))) {
                return TimestampedHeader(sp, ts, null)
            }
        }
        // B: 林夏  2026-12-21 20:15  /  林夏 20:15: 内容
        SPEAKER_TS_REGEX.matchEntire(line)?.let { m ->
            val sp = m.groupValues[1].trim()
            val ts = m.groupValues[2].trim()
            val inline = m.groupValues[3].trim().takeIf { it.isNotEmpty() }
            if (isPlausibleTimestamp(ts) && (isExplicitSpeaker(sp) || isValidSpeakerName(sp))) {
                return TimestampedHeader(sp, ts, inline)
            }
        }
        return null
    }

    private fun parseTitleLine(line: String): TitleInfo? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.length > 48) return null

        TITLE_TWO_PARTIES_REGEX.matchEntire(trimmed)?.let { m ->
            val a = m.groupValues[1].trim()
            val b = m.groupValues[2].trim()
            return when {
                isExplicitSelf(a) && !isExplicitSelf(b) ->
                    TitleInfo(detectedHeaderTitle = b, knownOtherName = b, knownSelfName = a, isLikelyGroupChat = false)
                isExplicitSelf(b) && !isExplicitSelf(a) ->
                    TitleInfo(detectedHeaderTitle = a, knownOtherName = a, knownSelfName = b, isLikelyGroupChat = false)
                else ->
                    TitleInfo(detectedHeaderTitle = null, knownOtherName = null, knownSelfName = null, isLikelyGroupChat = false)
            }
        }

        TITLE_WITH_OTHER_REGEX.matchEntire(trimmed)?.let { m ->
            val other = m.groupValues[1].trim()
            val isGroup = other.contains("群聊") || GROUP_COUNT_SUFFIX_REGEX.containsMatchIn(other)
            return TitleInfo(
                detectedHeaderTitle = other.replace(GROUP_COUNT_SUFFIX_REGEX, "").trim().takeIf { it.isNotEmpty() },
                knownOtherName = if (isGroup) null else other,
                knownSelfName = null,
                isLikelyGroupChat = isGroup,
            )
        }

        TITLE_SINGLE_REGEX.matchEntire(trimmed)?.let { m ->
            val name = m.groupValues[1].trim()
            val isGroup = name == "群聊" || name.endsWith("群") || GROUP_COUNT_SUFFIX_REGEX.containsMatchIn(name)
            val cleanTitle = name.replace(GROUP_COUNT_SUFFIX_REGEX, "").trim()
            return TitleInfo(
                detectedHeaderTitle = if (cleanTitle == "群聊") null else cleanTitle.takeIf { it.isNotEmpty() },
                knownOtherName = if (isGroup || isExplicitSelf(cleanTitle)) null else cleanTitle,
                knownSelfName = null,
                isLikelyGroupChat = isGroup,
            )
        }

        TITLE_ENGLISH_REGEX.matchEntire(trimmed)?.let { m ->
            val name = m.groupValues[1].trim()
            val isGroup = name.lowercase().contains("group") || GROUP_COUNT_SUFFIX_REGEX.containsMatchIn(name)
            return TitleInfo(
                detectedHeaderTitle = name.replace(GROUP_COUNT_SUFFIX_REGEX, "").trim().takeIf { it.isNotEmpty() },
                knownOtherName = if (isGroup) null else name,
                knownSelfName = null,
                isLikelyGroupChat = isGroup,
            )
        }

        return null
    }

    private fun mergeTitleInfo(primary: TitleInfo, secondary: TitleInfo?): TitleInfo {
        if (secondary == null) return primary
        return TitleInfo(
            detectedHeaderTitle = primary.detectedHeaderTitle ?: secondary.detectedHeaderTitle,
            knownOtherName = primary.knownOtherName ?: secondary.knownOtherName,
            knownSelfName = primary.knownSelfName ?: secondary.knownSelfName,
            isLikelyGroupChat = primary.isLikelyGroupChat || secondary.isLikelyGroupChat,
        )
    }

    private fun isPlausibleTimestamp(ts: String): Boolean {
        val m = CLOCK_EXTRACT_REGEX.find(ts) ?: return false
        val h = m.groupValues[1].toIntOrNull() ?: return false
        val min = m.groupValues[2].toIntOrNull() ?: return false
        return h in 0..23 && min in 0..59
    }

    private fun isStandaloneTime(line: String): Boolean {
        val m = STANDALONE_TIME_REGEX.matchEntire(line) ?: return false
        val h = m.groupValues[1].toIntOrNull() ?: return false
        val min = m.groupValues[2].toIntOrNull() ?: return false
        return h in 0..23 && min in 0..59
    }

    private fun isExplicitSelf(name: String): Boolean =
        name.trim().lowercase() in SELF_EXPLICIT_NAMES

    private fun isExplicitOther(name: String): Boolean =
        name.trim().lowercase() in OTHER_EXPLICIT_NAMES

    private fun isExplicitSpeaker(name: String): Boolean =
        isExplicitSelf(name) || isExplicitOther(name)

    private fun canonicalSpeakerKey(name: String): String =
        when {
            isExplicitSelf(name) -> "__SELF__"
            isExplicitOther(name) -> "__OTHER__"
            else -> name.trim()
        }

    internal fun isValidSpeakerName(raw: String): Boolean {
        val s = raw.trim()
        if (s.isEmpty() || s.length > 20) return false
        if (s.lowercase() in DISALLOWED_SPEAKER_LABELS) return false
        if (s.all { it.isDigit() || it == '-' || it == '/' || it == ':' || it == '.' }) return false
        if (DISALLOWED_SPEAKER_PUNCT_REGEX.containsMatchIn(s)) return false
        if (s.startsWith("[") && s.endsWith("]")) return false
        return true
    }

    private fun isImagePlaceholder(content: String): Boolean {
        val trimmed = content.trim()
        if (trimmed.contains('\n')) return false
        if (trimmed.lowercase() in IMAGE_PLACEHOLDER_TOKENS || trimmed.startsWith("[图片消息")) {
            return true
        }
        val match = IMAGE_PLACEHOLDER_WITH_FILE_REGEX.matchEntire(trimmed) ?: return false
        val trailing = match.groupValues[1].trim()
        if (trailing.isEmpty()) return true
        // Native WeChat ZIP TXT encodes image messages as `[图片] filename.jpg`
        return trailing.length <= 120 && !trailing.any { it == '。' || it == '！' || it == '？' }
    }

    private fun normalizeMediaPlaceholder(content: String): String {
        val trimmed = content.trim()
        if (trimmed.contains('\n')) return trimmed
        val match = MEDIA_PLACEHOLDER_WITH_FILENAME_REGEX.matchEntire(trimmed)
        return if (match != null) "[${match.groupValues[1]}]" else trimmed
    }
}
