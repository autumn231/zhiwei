package app.zhiwei.chatreview.core.rules

import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.model.RiskLevel
import app.zhiwei.chatreview.core.model.Speaker
import kotlin.math.roundToInt

/**
 * 100% deterministic, zero-LLM local decision table calibrated on the 464-case benchmark.
 * All stance recommendations are strictly template-based and never fabricate dialogue details.
 */
object ConclusionRuleEngine {

    const val BOUNDARY_DISCLAIMER = "仅为对话表现参考，不代表对方真实心意"

    fun evaluate(
        output: InferenceOutput,
        turns: List<DialogueTurn> = emptyList(),
    ): ReviewConclusion {
        val eng = output.engagementScore
        val warm = output.warmthScore
        val close = output.closingProb
        val sarc = output.sarcasmProb

        val pattern = classifyPattern(eng, warm, close, sarc)
        val closingLevel = classifyClosingRisk(close)
        val sarcasmLevel = classifySarcasmRisk(sarc)

        val delta = (eng - warm).roundToInt()
        val warmthDeltaBadge = when {
            pattern == PatternId.WARM_CLOSING || warm - eng >= 20f ->
                "客气大于热情"
            pattern == PatternId.RESTRAINED_CARE || delta >= 10 ->
                "行动大于客套"
            else -> null
        }

        val statusBadge = when (pattern) {
            PatternId.WARM_CLOSING -> "客气大于热情"
            PatternId.CLEAR_BOUNDARY -> "先留空间"
            PatternId.SARCASTIC_CONTRAST -> "留意语境"
            PatternId.MILD_PULLBACK -> "先缓一缓"
            PatternId.MUTUAL_INTIMACY -> "聊得热络"
            PatternId.RESTRAINED_CARE -> "实在上心"
            PatternId.POSITIVE_MOMENTUM -> "顺畅自然"
            PatternId.POLITE_STEADY -> "平稳日常"
            PatternId.LOW_INVESTMENT -> if (eng < 30f) "偏凉简短" else "兴致偏淡"
        }

        val headline = when (pattern) {
            PatternId.WARM_CLOSING -> "字面上很客气，但能感觉到对方准备收尾了。"
            PatternId.CLEAR_BOUNDARY -> "对方已经表达了距离或拒绝，先别再追问了。"
            PatternId.SARCASTIC_CONTRAST -> "表面看着平静，但语气里带点反话或小情绪。"
            PatternId.MILD_PULLBACK -> "对方有点想先歇一歇，不妨先留点空间。"
            PatternId.MUTUAL_INTIMACY -> "双方接话都很自然，对方明显愿意多聊。"
            PatternId.RESTRAINED_CARE -> "语气不算热络，但句句有回应，态度挺实在。"
            PatternId.POSITIVE_MOMENTUM -> "对方愿意顺着话题往下聊，节奏挺舒服。"
            PatternId.POLITE_STEADY -> "正常的客气往来，暂时看不出特别亲近或疏远。"
            PatternId.LOW_INVESTMENT -> "对方回复偏简短，这会儿可能不太想深聊。"
        }

        // Strict pure-rule templates (no day-of-week or specific dialogue details)
        val (baseStance, pitfall) = when (pattern) {
            PatternId.WARM_CLOSING ->
                "顺势礼貌道别就好，不必再追问或硬约，把空间留给对方。" to
                    "别因为对方说话客气就继续追约，容易让人有压力。"
            PatternId.CLEAR_BOUNDARY ->
                "先停下来尊重对方的界线，不用再发解释或试探消息。" to
                    "别反复追问确认，也别带着情绪继续施压。"
            PatternId.SARCASTIC_CONTRAST ->
                "先回看前文是不是有误会，别顺着字面开玩笑，必要时直接问一句。" to
                    "别把反话当顺耳话继续调侃，也别急着顶回去。"
            PatternId.MILD_PULLBACK ->
                "轻巧收个尾，先给彼此留点呼吸空间，看看对方后面会不会主动找你。" to
                    "不必急着补发一大段消息去拉回节奏。"
            PatternId.MUTUAL_INTIMACY ->
                "保持现在的松弛节奏，顺着共同话题往下聊，或自然约个下一次。" to
                    "自然真诚就好，不需要刻意试探或太用力。"
            PatternId.RESTRAINED_CARE ->
                "用实在真诚的话接住对方，顺着聊下去或敲定下一步具体安排。" to
                    "别因为对方话少、少发表情包就以为冷淡，更别反复追问。"
            PatternId.POSITIVE_MOMENTUM ->
                "顺着对方感兴趣的话题轻抛一个延伸，或提个轻松无压力的小邀约。" to
                    "别一口气连问太多问题，让来回节奏保持舒服。"
            PatternId.POLITE_STEADY ->
                "轻松聊点日常或共同兴趣，看对方会不会主动接茬，不急着推进。" to
                    "别太早试探关系，先把平常聊天聊顺了。"
            PatternId.LOW_INVESTMENT ->
                "先放慢回复频率，别连发长消息，把注意力放回自己身上。" to
                    "别追问「怎么不回」，也别用长篇大论去换回应。"
        }

        val isShort = output.isShortDialogue
        val shortNote = if (isShort) "对话较短，建议结合前后文一起看" else null
        val finalStance = if (isShort) {
            "对话有点短，先当参考；$baseStance"
        } else {
            baseStance
        }

        val warmthGapWarning = if (
            warm - eng >= 20f &&
            pattern != PatternId.WARM_CLOSING &&
            pattern != PatternId.SARCASTIC_CONTRAST
        ) {
            "字面上挺客气，但不太想往下聊"
        } else {
            null
        }

        val observations = buildObservations(output, turns)

        return ReviewConclusion(
            pattern = pattern,
            headline = headline,
            statusBadge = statusBadge,
            warmthDeltaBadge = warmthDeltaBadge,
            recommendedStance = finalStance,
            pitfallReminder = pitfall,
            closingLevel = closingLevel,
            sarcasmLevel = sarcasmLevel,
            isShortDialogue = isShort,
            shortDialogueNote = shortNote,
            warmthGapWarning = warmthGapWarning,
            observations = observations,
        )
    }

    fun classifyPattern(
        eng: Float,
        warm: Float,
        closing: Float,
        sarcasm: Float,
    ): PatternId = when {
        closing >= 0.65f && warm >= 55f -> PatternId.WARM_CLOSING
        closing >= 0.65f && warm < 55f -> PatternId.CLEAR_BOUNDARY
        sarcasm >= 0.50f -> PatternId.SARCASTIC_CONTRAST
        closing >= 0.45f -> PatternId.MILD_PULLBACK
        eng >= 78f -> PatternId.MUTUAL_INTIMACY
        eng >= 60f && (eng - warm) >= 10f && closing < 0.35f -> PatternId.RESTRAINED_CARE
        eng >= 60f -> PatternId.POSITIVE_MOMENTUM
        eng >= 45f -> PatternId.POLITE_STEADY
        else -> PatternId.LOW_INVESTMENT
    }

    fun classifyClosingRisk(prob: Float): RiskLevel = when {
        prob >= 0.65f -> RiskLevel.HIGH
        prob >= 0.45f -> RiskLevel.MODERATE
        prob >= 0.15f -> RiskLevel.LOW
        else -> RiskLevel.VERY_LOW
    }

    fun classifySarcasmRisk(prob: Float): RiskLevel = when {
        prob >= 0.65f -> RiskLevel.HIGH
        prob >= 0.50f -> RiskLevel.MODERATE
        prob >= 0.20f -> RiskLevel.LOW
        else -> RiskLevel.VERY_LOW
    }

    private fun buildObservations(
        output: InferenceOutput,
        turns: List<DialogueTurn>,
    ): List<String> {
        val notes = mutableListOf<String>()

        val gap = (output.warmthScore - output.engagementScore).roundToInt()
        if (gap >= 18) {
            notes.add("表面语气很礼貌，但没有顺着你的话题往下接")
        } else if (gap <= -12) {
            notes.add("话不多、少客套，但句句都有实际回应")
        }

        if (turns.isNotEmpty()) {
            val meTurns = turns.filter { it.speaker == Speaker.ME }
            val otherTurns = turns.filter { it.speaker != Speaker.ME }
            val lastIsOther = turns.last().speaker != Speaker.ME
            if (meTurns.isNotEmpty() && otherTurns.isNotEmpty()) {
                val meAvg = meTurns.map { it.text.codePointCount(0, it.text.length) }.average()
                val otherAvg = otherTurns.map { it.text.codePointCount(0, it.text.length) }.average()
                val ratio = otherAvg / maxOf(1.0, meAvg)
                val desc = when {
                    ratio >= 1.35 -> "对方回复比你更详细，愿意展开往下聊"
                    ratio <= 0.65 -> if (!lastIsOther) {
                        "最后一句停在你这边，对方回复也在变短"
                    } else {
                        "对方回复比你简短，话头没有太展开"
                    }
                    else -> "双方来回篇幅比较均衡，节奏自然"
                }
                notes.add(desc)
                if (ratio > 0.65 || lastIsOther) {
                    notes.add(if (lastIsOther) "最后一句停在对方这边，方便你接着聊" else "最后一句停在你这边，先留点空间看看")
                }
            } else {
                notes.add(if (lastIsOther) "最后一句停在对方这边，方便你接着聊" else "最后一句停在你这边，先留点空间看看")
            }
        } else {
            if (output.isShortDialogue) {
                notes.add("这段对话来回比较短，建议结合前后聊天一起看")
            } else if (output.closingProb >= 0.50f) {
                notes.add("对话里有明显的收尾或想先结束话题的语气")
            } else if (output.sarcasmProb >= 0.50f) {
                notes.add("语气里带有一点反差或小情绪，别只看字面意思")
            } else if (output.engagementScore >= 60f) {
                notes.add("来回节奏挺顺畅，对方接话的意愿比较明显")
            } else {
                notes.add("整体来回节奏比较平缓，暂时没有明显起伏")
            }
        }

        return notes.take(3)
    }
}
