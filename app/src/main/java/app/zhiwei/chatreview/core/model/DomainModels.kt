package app.zhiwei.chatreview.core.model

enum class Speaker(val code: String, val label: String) {
    ME("A", "我"),
    OTHER("B", "对方"),
    UNKNOWN("U", "待确认"),
    ;

    fun toggled(): Speaker = when (this) {
        ME -> OTHER
        OTHER -> ME
        UNKNOWN -> OTHER
    }

    companion object {
        fun fromCode(code: String): Speaker = when (code.uppercase()) {
            "A", "ME", "我" -> ME
            "B", "OTHER", "对方" -> OTHER
            else -> UNKNOWN
        }
    }
}

data class DialogueTurn(
    val id: String,
    val speaker: Speaker,
    val text: String,
    val isImagePlaceholder: Boolean = false,
    val needsConfirmation: Boolean = false,
    val confirmationHint: String? = null,
    val imagePageIndex: Int = 0,
    val sourceSpeakerName: String? = null,
    val sourceTimestamp: String? = null,
)

data class FilteredOcrItem(
    val id: String,
    val text: String,
    val reason: String,
    val suggestedSpeaker: Speaker = Speaker.OTHER,
    val imagePageIndex: Int = 0,
)

enum class GateReason(val displayLabel: String) {
    NONE(""),
    CLOSING("已结合收尾下调"),
    SARCASM("已结合暗讽下调"),
    BOTH("已结合收尾与暗讽下调"),
}

data class InferenceOutput(
    val engagementScore: Float,
    val warmthScore: Float,
    val closingProb: Float,
    val sarcasmProb: Float,
    val rawPreGateScore: Float,
    val gateReason: GateReason,
    val turnCount: Int,
    val otherTurnCount: Int,
    val tokenCount: Int,
    val inferenceMs: Double,
    val modelVersion: String,
) {
    val gateApplied: Boolean get() = gateReason != GateReason.NONE

    val tier: Int
        get() = when {
            engagementScore < 30f -> 1
            engagementScore < 45f -> 2
            engagementScore < 60f -> 3
            engagementScore < 78f -> 4
            else -> 5
        }

    val nonDefensiveScore: Float
        get() = (100f * (1f - maxOf(closingProb, sarcasmProb))).coerceIn(0f, 100f)

    val isShortDialogue: Boolean
        get() = turnCount < 4 || otherTurnCount < 2
}

enum class RiskLevel(val label: String) {
    VERY_LOW("极低"),
    LOW("较少"),
    MODERATE("有一些"),
    HIGH("较明显"),
}

enum class ToneCategory {
    POSITIVE,
    NEUTRAL,
    RISK,
}

enum class PatternId(
    val displayName: String,
    val shortTrendLabel: String,
    val tone: ToneCategory,
) {
    WARM_CLOSING("客气地想结束", "客气收尾", ToneCategory.RISK),
    CLEAR_BOUNDARY("态度很明确", "明确边界", ToneCategory.RISK),
    SARCASTIC_CONTRAST("有点话里有话", "话里有话", ToneCategory.RISK),
    MILD_PULLBACK("节奏放慢了", "节奏放慢", ToneCategory.RISK),
    MUTUAL_INTIMACY("聊得很投机", "聊得投机", ToneCategory.POSITIVE),
    RESTRAINED_CARE("话少但上心", "话少上心", ToneCategory.POSITIVE),
    POSITIVE_MOMENTUM("氛围不错", "氛围不错", ToneCategory.POSITIVE),
    POLITE_STEADY("礼貌日常", "礼貌日常", ToneCategory.NEUTRAL),
    LOW_INVESTMENT("兴致不高", "兴致不高", ToneCategory.NEUTRAL),
    ;

    companion object {
        fun fromNameOrDefault(name: String): PatternId =
            entries.firstOrNull { it.name == name } ?: POLITE_STEADY
    }
}

data class ReviewConclusion(
    val pattern: PatternId,
    val headline: String,
    val statusBadge: String,
    val warmthDeltaBadge: String?,
    val recommendedStance: String,
    val pitfallReminder: String,
    val closingLevel: RiskLevel,
    val sarcasmLevel: RiskLevel,
    val isShortDialogue: Boolean,
    val shortDialogueNote: String?,
    val warmthGapWarning: String?,
    val observations: List<String>,
)

enum class RelationTag(val label: String) {
    CRUSH("暧昧"),
    PARTNER("伴侣"),
    FRIEND("朋友"),
    DATING("相亲"),
    WORK("同事"),
    OTHER("其他"),
    ;

    companion object {
        fun fromNameOrDefault(name: String?): RelationTag =
            entries.firstOrNull { it.name == name } ?: OTHER
    }
}

enum class StorageMode(val label: String, val shortLabel: String) {
    METRICS_ONLY("只留冷暖记录", "只留冷暖结论"),
    METRICS_AND_TEXT("同时保存对话原文", "含加密原文"),
}

enum class ArchivePromptMode(val label: String, val shortLabel: String) {
    MANUAL("手动记录", "手动记录"),
    PROMPT_AFTER_ANALYSIS("看完后提醒我记下来", "看完后提醒"),
}

data class ContactProfile(
    val id: String,
    val displayName: String,
    val aliases: List<String>,
    val relationTag: RelationTag,
    val avatarColorIndex: Int,
    val isGroupChat: Boolean = false,
    val note: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

data class AnalysisRecord(
    val id: String,
    val contactId: String?,
    val happenedAtMs: Long,
    val createdAtMs: Long,
    val engagementScore: Float,
    val warmthScore: Float,
    val closingProb: Float,
    val sarcasmProb: Float,
    val gateApplied: Boolean,
    val patternId: PatternId,
    val turnCount: Int,
    val otherTurnCount: Int,
    val isShortDialogue: Boolean,
    val modelVersion: String,
    val memo: String? = null,
    val dialogueTurnsJson: String? = null,
)

data class ContactSummary(
    val contact: ContactProfile,
    val recordCount: Int,
    val latestRecord: AnalysisRecord?,
    val previousRecord: AnalysisRecord?,
    val recentScores: List<Float>,
) {
    val latestDelta: Int?
        get() {
            val latest = latestRecord ?: return null
            val prev = previousRecord ?: return null
            return Math.round(latest.engagementScore) - Math.round(prev.engagementScore)
        }
}

/**
 * Physically isolated share model: never holds dialogue turns or user memos.
 */
data class TrendShareModel(
    val contactRealName: String,
    val relationLabel: String,
    val points: List<TrendSharePoint>,
    val latestScore: Int,
    val latestPatternName: String,
    val firstToLatestDelta: Int,
    val spanDays: Int,
    val trendSummary: String,
)

data class TrendSharePoint(
    val happenedAtMs: Long,
    val relativeDay: Int,
    val engagementScore: Float,
    val warmthScore: Float,
    val isShortDialogue: Boolean,
    val isRiskPoint: Boolean,
    val gapDaysBefore: Int,
)

data class ModelAssetStatus(
    val version: String,
    val modelFileName: String,
    val modelSizeBytes: Long,
    val vocabSize: Int,
    val sha256Prefix: String,
    val isReady: Boolean,
    val initMs: Double,
    val intraOpThreads: Int,
    val errorMessage: String? = null,
)
