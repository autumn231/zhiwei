package app.zhiwei.chatreview.core.aidraft

import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.model.RiskLevel
import app.zhiwei.chatreview.core.model.Speaker
import kotlin.math.roundToInt

enum class ReplyDraftStyle(val label: String, val instruction: String) {
    FOLLOW_STANCE("按建议姿态", "严格贴合建议姿态与当前互动节奏"),
    CONCISE("更简洁", "尽量精短（1~2 句以内），留白克制"),
    GENTLE("更温和", "语气柔和礼貌，降低压迫感"),
}

/**
 * Concise, grounded prompt builder for optional BYOK reply drafting.
 * Never includes contact real names, aliases, or archive memos.
 */
object AiReplyPromptBuilder {

    const val SYSTEM_PROMPT =
        "你是克制、真诚的中文微信回复起草助手。请结合好感度结论、建议姿态与对话语境，为用户拟写 1 条自然得体的回复草稿。\n" +
            "要求：\n" +
            "1. 严格遵循建议姿态与避坑提醒；若对方有收尾、拉远或边界信号，礼貌收口，不追问、不施压。\n" +
            "2. 像真人日常聊天，自然简洁（1~3 句），不油腻、不套路、不操控、不编造对话中未提及的事实。\n" +
            "3. 只输出可直接发送的回复正文，不要解释、前缀、引号或编号。"

    private const val MAX_TURNS_FOR_PROMPT = 12
    private const val MAX_DIALOGUE_CHARS = 1200

    fun buildUserPrompt(
        output: InferenceOutput,
        conclusion: ReviewConclusion,
        turns: List<DialogueTurn>,
        style: ReplyDraftStyle = ReplyDraftStyle.FOLLOW_STANCE,
    ): String {
        val sb = StringBuilder()
        sb.append("【好感度结论】")
        sb.append(conclusion.pattern.displayName)
        sb.append("（好感度 ")
        sb.append(output.engagementScore.roundToInt())
        sb.append("/100，表面温度 ")
        sb.append(output.warmthScore.roundToInt())
        sb.append("/100，")
        sb.append(conclusion.statusBadge)
        sb.append("）\n")

        if (conclusion.closingLevel == RiskLevel.HIGH || conclusion.closingLevel == RiskLevel.MODERATE ||
            conclusion.sarcasmLevel == RiskLevel.HIGH || conclusion.sarcasmLevel == RiskLevel.MODERATE
        ) {
            sb.append("【风险信号】关门/边界：")
            sb.append(conclusion.closingLevel.label)
            sb.append("；暗讽：")
            sb.append(conclusion.sarcasmLevel.label)
            sb.append('\n')
        }

        sb.append("【建议姿态】").append(conclusion.recommendedStance).append('\n')
        sb.append("【避坑提醒】").append(conclusion.pitfallReminder).append('\n')
        sb.append("【语气偏好】").append(style.instruction).append('\n')

        val recentTurns = selectRecentTurns(turns)
        if (recentTurns.isNotEmpty()) {
            sb.append("【最近对话】\n")
            for (turn in recentTurns) {
                val role = when (turn.speaker) {
                    Speaker.ME -> "我"
                    Speaker.OTHER -> "对方"
                    Speaker.UNKNOWN -> "未确认"
                }
                sb.append(role).append("：").append(turn.text.trim()).append('\n')
            }
        }
        sb.append("请直接给出 1 条适合「我」发送的回复草稿：")
        return sb.toString()
    }

    private fun selectRecentTurns(turns: List<DialogueTurn>): List<DialogueTurn> {
        if (turns.isEmpty()) return emptyList()
        val tail = turns.takeLast(MAX_TURNS_FOR_PROMPT)
        val picked = ArrayList<DialogueTurn>(tail.size)
        var usedChars = 0
        for (i in tail.lastIndex downTo 0) {
            val t = tail[i]
            val clean = t.text.trim()
            if (clean.isEmpty()) continue
            val len = clean.length + 4
            if (picked.isNotEmpty() && usedChars + len > MAX_DIALOGUE_CHARS) break
            picked.add(t)
            usedChars += len
        }
        picked.reverse()
        return picked
    }
}
