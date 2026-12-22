package app.zhiwei.chatreview.core.dialogue

import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.Speaker
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object DialogueParser {

    val SAMPLE_POSITIVE_TURNS: List<DialogueTurn> = listOf(
        DialogueTurn("s1", Speaker.OTHER, "刚开完会，手机一直静音"),
        DialogueTurn("s2", Speaker.ME, "没事，你先喘口气，晚饭吃了吗？"),
        DialogueTurn("s3", Speaker.OTHER, "还没，一会儿楼下买点。你上次说的那家书店还开吗"),
        DialogueTurn("s4", Speaker.ME, "开的，最近有插画展，想去的话我提前预约"),
        DialogueTurn("s5", Speaker.OTHER, "行，下午三点左右比较空，不用太早"),
        DialogueTurn("s6", Speaker.ME, "好，那我订三点半，顺便看看附近有没有安静点的地方吃饭"),
        DialogueTurn("s7", Speaker.OTHER, "可以，我来找找附近的店，晚点发你"),
        DialogueTurn("s8", Speaker.ME, "没问题，你先忙完吃口饭"),
    )

    val SAMPLE_WARM_CLOSING_TURNS: List<DialogueTurn> = listOf(
        DialogueTurn("w1", Speaker.ME, "最近忙完这阵，下周要不要约着吃顿饭？"),
        DialogueTurn("w2", Speaker.OTHER, "哈哈谢谢你想着呀，不过最近家里和工作事挺多的，实在抽不开身呢"),
        DialogueTurn("w3", Speaker.ME, "没事，那等你闲一点，或者喝杯咖啡也可以"),
        DialogueTurn("w4", Speaker.OTHER, "真的不好意思呀，这段时间精力实在顾不上，就不耽误你时间啦"),
        DialogueTurn("w5", Speaker.ME, "好吧，那你先忙"),
        DialogueTurn("w6", Speaker.OTHER, "嗯嗯，你也照顾好自己，有缘再聊哈"),
    )

    val SELF_TEST_SAMPLE_TEXT =
        "我：周末想去看展，你有空吗？\n对方：有呀，最近正好想出去走走。\n我：那看完一起吃饭？\n对方：好啊，我把下午空出来。"

    fun parseText(rawText: String): List<DialogueTurn> {
        val result = mutableListOf<DialogueTurn>()
        rawText.replace("\r\n", "\n").replace("\r", "\n").split("\n").forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            val (speaker, content) = when {
                trimmed.startsWith("我：") || trimmed.startsWith("我:") ->
                    Speaker.ME to trimmed.substring(2).trim()
                trimmed.startsWith("对方：") || trimmed.startsWith("对方:") ->
                    Speaker.OTHER to trimmed.substring(3).trim()
                trimmed.startsWith("A：") || trimmed.startsWith("A:") ||
                    trimmed.startsWith("a：") || trimmed.startsWith("a:") ->
                    Speaker.ME to trimmed.substring(2).trim()
                trimmed.startsWith("B：") || trimmed.startsWith("B:") ||
                    trimmed.startsWith("b：") || trimmed.startsWith("b:") ->
                    Speaker.OTHER to trimmed.substring(2).trim()
                else -> Speaker.OTHER to trimmed
            }
            if (content.isNotEmpty()) {
                val isImg = content == "[图片]" || content.startsWith("[图片消息")
                result.add(
                    DialogueTurn(
                        id = UUID.randomUUID().toString(),
                        speaker = speaker,
                        text = if (isImg) "[图片]" else content,
                        isImagePlaceholder = isImg,
                    ),
                )
            }
        }
        return result
    }

    fun formatAsText(turns: List<DialogueTurn>): String =
        turns.joinToString("\n") { turn ->
            val prefix = if (turn.speaker == Speaker.ME) "我：" else "对方："
            prefix + (if (turn.isImagePlaceholder) "[图片]" else turn.text.trim())
        }

    fun toJson(turns: List<DialogueTurn>): String {
        val array = JSONArray()
        for (turn in turns) {
            val obj = JSONObject()
            obj.put("s", if (turn.speaker == Speaker.ME) "A" else "B")
            obj.put("t", if (turn.isImagePlaceholder) "[图片]" else turn.text.trim())
            if (turn.isImagePlaceholder) obj.put("img", true)
            array.put(obj)
        }
        return array.toString()
    }

    fun fromJson(json: String?): List<DialogueTurn> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val sp = Speaker.fromCode(obj.optString("s", "B"))
                    val txt = obj.optString("t", "")
                    val isImg = obj.optBoolean("img", false) || txt == "[图片]"
                    add(
                        DialogueTurn(
                            id = "restored_$i",
                            speaker = if (sp == Speaker.UNKNOWN) Speaker.OTHER else sp,
                            text = txt,
                            isImagePlaceholder = isImg,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
