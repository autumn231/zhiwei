package app.zhiwei.chatreview.core.inference

import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.Speaker
import kotlin.math.ln

object StructFeatures {

    /**
     * Extracts the 6 structural features aligned identically with `favor-infer-v3.py`.
     */
    fun extract(turns: List<DialogueTurn>): FloatArray {
        var otherCount = 0
        var meCount = 0
        var otherLenSum = 0.0
        var meLenSum = 0.0
        var lastOtherLen = 0.0

        for (turn in turns) {
            val charLen = turn.text.codePointCount(0, turn.text.length)
            if (turn.speaker != Speaker.ME) {
                otherCount++
                otherLenSum += charLen
                lastOtherLen = charLen.toDouble()
            } else {
                meCount++
                meLenSum += charLen
            }
        }

        val meanOther = otherLenSum / maxOf(1, otherCount)
        val meanMe = meLenSum / maxOf(1, meCount)

        return floatArrayOf(
            clip((ln(1.0 + turns.size) / 3.0).toFloat(), 0f, 1.5f),
            clip((ln(1.0 + otherCount) / 2.5).toFloat(), 0f, 1.5f),
            if (meCount > 0) clip((meanOther / maxOf(1.0, meanMe)).toFloat(), 0f, 3f) / 3f else 0.5f,
            clip((ln(1.0 + lastOtherLen) / 4.5).toFloat(), 0f, 1.5f),
            if (otherCount > 0) clip((lastOtherLen / maxOf(1.0, meanOther)).toFloat(), 0f, 3f) / 3f else 0.5f,
            if (turns.isNotEmpty() && turns.last().speaker != Speaker.ME) 1f else 0f,
        )
    }

    private fun clip(value: Float, minVal: Float, maxVal: Float): Float =
        value.coerceIn(minVal, maxVal)
}
