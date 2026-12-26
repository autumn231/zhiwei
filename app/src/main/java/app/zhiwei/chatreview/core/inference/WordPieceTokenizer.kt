package app.zhiwei.chatreview.core.inference

import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.Speaker
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Locale

data class EncodedDialogue(
    val inputIds: LongArray,
    val tokenTypeIds: LongArray,
    val targetMask: FloatArray,
    val lastTargetMask: FloatArray,
)

/**
 * Pure-Kotlin WordPiece tokenizer aligned 100% with the verified v5 W4A32 8K vocabulary
 * and Python `favor-infer-v3.py` encoding rules.
 */
class WordPieceTokenizer(rawJsonBytes: ByteArray) {

    private val vocab: Map<String, Int>
    private val unkId: Int
    private val clsId: Int
    private val sepId: Int

    val vocabSize: Int get() = vocab.size

    init {
        val root = JSONObject(String(rawJsonBytes, StandardCharsets.UTF_8))
        val vocabObj = root.getJSONObject("model").getJSONObject("vocab")
        val map = HashMap<String, Int>(vocabObj.length() * 2)
        val keys = vocabObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = vocabObj.getInt(k)
        }
        vocab = map
        unkId = requireNotNull(vocab["[UNK]"]) { "Missing [UNK] in tokenizer.json" }
        clsId = requireNotNull(vocab["[CLS]"]) { "Missing [CLS] in tokenizer.json" }
        sepId = requireNotNull(vocab["[SEP]"]) { "Missing [SEP] in tokenizer.json" }
    }

    fun encode(turns: List<DialogueTurn>, maxLength: Int = 384): EncodedDialogue {
        val allParts = mutableListOf<Part>()
        for (turn in turns) {
            val isOther = turn.speaker != Speaker.ME
            val prefix = if (isOther) "对方：" else "我："
            var ids = tokenize(prefix + turn.text.trim())
            if (ids.size > 140) {
                ids = ids.subList(ids.size - 140, ids.size).toList()
            }
            if (ids.isNotEmpty()) {
                allParts.add(Part(isOther = isOther, ids = ids))
            }
        }
        if (allParts.isEmpty()) {
            allParts.add(Part(isOther = true, ids = tokenize("对方：")))
        }

        val budget = maxLength - 1 // Reserve 1 slot for leading [CLS]
        val rev = mutableListOf<Part>()
        var used = 0
        for (i in allParts.size - 1 downTo 0) {
            val part = allParts[i]
            val cost = part.ids.size + 1 // +1 for trailing [SEP]
            if (used + cost <= budget) {
                rev.add(part)
                used += cost
            } else if (rev.isEmpty()) {
                val maxKeep = budget - 1
                val start = maxOf(0, part.ids.size - maxKeep)
                rev.add(Part(part.isOther, part.ids.subList(start, part.ids.size)))
                break
            } else {
                break
            }
        }
        rev.reverse()

        var lastOtherIndex = -1
        for (i in rev.indices) {
            if (rev[i].isOther) lastOtherIndex = i
        }

        val totalLen = 1 + rev.sumOf { it.ids.size + 1 }
        val inputIds = LongArray(totalLen)
        val tokenTypeIds = LongArray(totalLen)
        val targetMask = FloatArray(totalLen)
        val lastTargetMask = FloatArray(totalLen)

        var pos = 0
        inputIds[pos] = clsId.toLong()
        tokenTypeIds[pos] = 0L
        targetMask[pos] = 0f
        lastTargetMask[pos] = 0f
        pos++

        for (i in rev.indices) {
            val part = rev[i]
            val typeId = if (part.isOther) 1L else 0L
            val isLastOther = part.isOther && i == lastOtherIndex
            for (tokenId in part.ids) {
                inputIds[pos] = tokenId.toLong()
                tokenTypeIds[pos] = typeId
                targetMask[pos] = if (part.isOther) 1f else 0f
                lastTargetMask[pos] = if (isLastOther) 1f else 0f
                pos++
            }
            inputIds[pos] = sepId.toLong()
            tokenTypeIds[pos] = typeId
            targetMask[pos] = 0f
            lastTargetMask[pos] = 0f
            pos++
        }

        return EncodedDialogue(
            inputIds = inputIds,
            tokenTypeIds = tokenTypeIds,
            targetMask = targetMask,
            lastTargetMask = lastTargetMask,
        )
    }

    internal fun tokenize(text: String): List<Int> {
        val output = mutableListOf<Int>()
        val normalized = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val buffer = StringBuilder()
        var idx = 0
        while (idx < normalized.length) {
            val cp = normalized.codePointAt(idx)
            idx += Character.charCount(cp)
            val type = Character.getType(cp)
            if (type == Character.NON_SPACING_MARK.toInt()) continue
            if (cp == 0 || cp == 0xFFFD || type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt()) {
                if (cp == 9 || cp == 10 || cp == 13) flush(buffer, output)
                continue
            }
            if (Character.isWhitespace(cp) || type == Character.SPACE_SEPARATOR.toInt()) {
                flush(buffer, output)
                continue
            }
            if (isCjk(cp) || isPunctuation(cp, type)) {
                flush(buffer, output)
                val single = if (Character.isBmpCodePoint(cp)) {
                    cp.toChar().toString()
                } else {
                    String(Character.toChars(cp))
                }
                output.add(vocab[single] ?: unkId)
            } else {
                buffer.appendCodePoint(cp)
            }
        }
        flush(buffer, output)
        return output
    }

    private fun flush(buffer: StringBuilder, output: MutableList<Int>) {
        if (buffer.isNotEmpty()) {
            wordPiece(buffer.toString(), output)
            buffer.setLength(0)
        }
    }

    private fun wordPiece(token: String, output: MutableList<Int>) {
        // Fast path: whole token already in vocab (common for short words & numbers)
        if (token.length <= 100) {
            val direct = vocab[token]
            if (direct != null) {
                output.add(direct)
                return
            }
        }
        val cpCount = token.codePointCount(0, token.length)
        if (cpCount > 100) {
            output.add(unkId)
            return
        }
        val cps = IntArray(cpCount)
        var offset = 0
        var cIdx = 0
        while (offset < token.length) {
            val cp = token.codePointAt(offset)
            cps[cIdx++] = cp
            offset += Character.charCount(cp)
        }
        var start = 0
        val subIds = ArrayList<Int>(4)
        while (start < cps.size) {
            var end = cps.size
            var foundId = -1
            while (start < end) {
                val sub = if (start > 0) "##" + String(cps, start, end - start) else String(cps, start, end - start)
                val candidate = vocab[sub]
                if (candidate != null) {
                    foundId = candidate
                    break
                }
                end--
            }
            if (foundId < 0) {
                output.add(unkId)
                return
            }
            subIds.add(foundId)
            start = end
        }
        output.addAll(subIds)
    }

    private fun isCjk(cp: Int): Boolean =
        (cp in 0x4E00..0x9FFF) ||
            (cp in 0x3400..0x4DBF) ||
            (cp in 0x20000..0x2A6DF) ||
            (cp in 0x2A700..0x2B73F) ||
            (cp in 0x2B740..0x2B81F) ||
            (cp in 0x2B820..0x2CEAF) ||
            (cp in 0xF900..0xFAFF) ||
            (cp in 0x2F800..0x2FA1F)

    private fun isPunctuation(cp: Int, type: Int): Boolean =
        type == Character.CONNECTOR_PUNCTUATION.toInt() ||
            type == Character.DASH_PUNCTUATION.toInt() ||
            type == Character.START_PUNCTUATION.toInt() ||
            type == Character.END_PUNCTUATION.toInt() ||
            type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
            type == Character.OTHER_PUNCTUATION.toInt() ||
            (cp in 33..47) || (cp in 58..64) || (cp in 91..96) || (cp in 123..126)

    private class Part(
        val isOther: Boolean,
        val ids: List<Int>,
    )
}
