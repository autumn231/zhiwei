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

    const val BOUNDARY_DISCLAIMER = "这是对话表现的参考信号，不是对方真实好感或关系结论"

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
                "客套高于推进 (温差 ${(warm - eng).roundToInt()})"
            pattern == PatternId.RESTRAINED_CARE || delta >= 10 ->
                "行动高于寒暄 (+$delta)"
            else -> null
        }

        val statusBadge = when (pattern) {
            PatternId.WARM_CLOSING -> "温差明显 · 建议收口"
            PatternId.CLEAR_BOUNDARY -> "信号明确 · 尊重边界"
            PatternId.SARCASTIC_CONTRAST -> "留意语境 · 避免硬接"
            PatternId.MILD_PULLBACK -> "节奏放缓 · 留出空间"
            PatternId.MUTUAL_INTIMACY -> "高度投入"
            PatternId.RESTRAINED_CARE -> "积极投入"
            PatternId.POSITIVE_MOMENTUM -> "推进顺畅"
            PatternId.POLITE_STEADY -> "平稳互动"
            PatternId.LOW_INVESTMENT -> if (eng < 30f) "冷淡回避" else "偏淡应付"
        }

        val headline = when (pattern) {
            PatternId.WARM_CLOSING -> "表面语气客气，但收尾或拉开距离的信号较明显"
            PatternId.CLEAR_BOUNDARY -> "对方给出了较明确的结束话题或设边界信号"
            PatternId.SARCASTIC_CONTRAST -> "字面可能平稳，但存在较明显的反讽或不满信号"
            PatternId.MILD_PULLBACK -> "有一定委婉收尾或暂缓互动的倾向，推进意愿偏弱"
            PatternId.MUTUAL_INTIMACY -> "互动投入度和推进意愿很高，氛围自然紧密"
            PatternId.RESTRAINED_CARE -> "表达偏克制、少热词，但实际投入和在意度偏高"
            PatternId.POSITIVE_MOMENTUM -> "推进信号偏积极，对方愿意接话并延展话题"
            PatternId.POLITE_STEADY -> "属于正常的礼貌日常互动，暂无明显拉近或排斥信号"
            PatternId.LOW_INVESTMENT -> if (eng < 30f) {
                "对方回复投入度很低，有较明显的冷淡或回避倾向"
            } else {
                "对方回复投入度偏低，推进动力不足"
            }
        }

        // Strict pure-rule templates (no day-of-week or specific dialogue details)
        val (baseStance, pitfall) = when (pattern) {
            PatternId.WARM_CLOSING ->
                "顺势礼貌收口，不再追问或硬约，把空间留给对方。" to
                    "不要被表面的客气措辞误导而继续追约，避免让对方感到压迫。"
            PatternId.CLEAR_BOUNDARY ->
                "立即停止推进并尊重对方决定，不再发解释或试探消息。" to
                    "切忌反复确认、情绪化追问或换个方式继续施压。"
            PatternId.SARCASTIC_CONTRAST ->
                "先回看前文是否有踩雷或误会，别顺着字面开玩笑，必要时坦诚沟通。" to
                    "避免把反话当顺耳话继续调侃，也不要立刻升级争执。"
            PatternId.MILD_PULLBACK ->
                "轻巧结束本轮对话，先给彼此留出空间，观察对方后续是否主动。" to
                    "不必急着补发长段消息来挽回节奏。"
            PatternId.MUTUAL_INTIMACY ->
                "保持当前节奏，顺势深化共同话题或推进下一步自然安排。" to
                    "保持真实和松弛，无需刻意试探或过度用力。"
            PatternId.RESTRAINED_CARE ->
                "用实在真诚的回应接住对方，顺着聊下去或敲定下一步具体安排。" to
                    "别因对方少用表情包或话少而误判冷淡、反复追问确认。"
            PatternId.POSITIVE_MOMENTUM ->
                "顺着对方感兴趣的方向轻抛一个延伸话题，或提出轻松具体的邀约。" to
                    "避免一次性连抛太多问题，保持双方来回节奏均衡。"
            PatternId.POLITE_STEADY ->
                "轻松聊共同兴趣，观察对方是否主动反问或延展，不急着推进。" to
                    "避免过早升级关系试探，先把日常交流聊自然。"
            PatternId.LOW_INVESTMENT ->
                "先放慢频率、不连发长消息，把精力放回自己身上看对方是否主动。" to
                    "不要用追问“怎么不回”或长篇大论去换取回应。"
        }

        val isShort = output.isShortDialogue
        val shortNote = if (isShort) "片段较短，建议结合更多上下文，暂不凭这几句下重判断。" else null
        val finalStance = if (isShort) {
            "暂不凭当前短片段下重判断，可补充前后上下文后再看；$baseStance"
        } else {
            baseStance
        }

        val warmthGapWarning = if (
            warm - eng >= 20f &&
            pattern != PatternId.WARM_CLOSING &&
            pattern != PatternId.SARCASTIC_CONTRAST
        ) {
            "表面寒暄高于实际推进度，注意区分客套与投入"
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
        notes.add("共 ${output.turnCount} 轮发言，其中对方 ${output.otherTurnCount} 条")

        if (turns.isNotEmpty()) {
            val meTurns = turns.filter { it.speaker == Speaker.ME }
            val otherTurns = turns.filter { it.speaker != Speaker.ME }
            if (meTurns.isNotEmpty() && otherTurns.isNotEmpty()) {
                val meAvg = meTurns.map { it.text.codePointCount(0, it.text.length) }.average()
                val otherAvg = otherTurns.map { it.text.codePointCount(0, it.text.length) }.average()
                val ratio = otherAvg / maxOf(1.0, meAvg)
                val desc = when {
                    ratio >= 1.35 -> "对方平均回复篇幅明显长于你"
                    ratio <= 0.65 -> "对方平均回复篇幅偏短于你"
                    else -> "双方回复篇幅较为均衡"
                }
                notes.add(desc)
            }
            val lastIsOther = turns.last().speaker != Speaker.ME
            notes.add(if (lastIsOther) "末条由对方承接" else "末条由你发出，尚待对方回应")
        }

        val gap = (output.warmthScore - output.engagementScore).roundToInt()
        if (gap >= 18) {
            notes.add("表面语气温度高于推进信号 $gap 分，存在明显客套温差")
        } else if (gap <= -12) {
            notes.add("推进信号高于表面温度 ${-gap} 分，表达克制但有承接动作")
        }

        return notes.take(3)
    }
}
