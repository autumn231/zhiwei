package app.zhiwei.chatreview

import app.zhiwei.chatreview.core.inference.StructFeatures
import app.zhiwei.chatreview.core.inference.WordPieceTokenizer
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.Speaker
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets

class TokenizerAndFeaturesParityTest {

    @Test
    fun kotlinTokenizerMatchesAll464FixtureTokenIdsExactly() {
        val tokFile = File("src/main/assets/tokenizer.json")
        assertTrue("tokenizer.json must exist at ${tokFile.absolutePath}", tokFile.exists())
        val tokenizer = WordPieceTokenizer(tokFile.readBytes())
        assertEquals(7947, tokenizer.vocabSize)

        val fixtureBytes = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("eval464_w4_fixture.json"),
        ) { "eval464_w4_fixture.json missing from test resources" }.readBytes()

        val root = JSONObject(String(fixtureBytes, StandardCharsets.UTF_8))
        val cases = root.getJSONArray("cases")
        assertEquals(464, cases.length())

        var totalTokens = 0
        var mismatches = 0
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val cid = c.getString("id")
            val turnsArr = c.getJSONArray("turns")
            val turns = List(turnsArr.length()) { j ->
                val obj = turnsArr.getJSONObject(j)
                DialogueTurn(
                    id = "$cid-$j",
                    speaker = Speaker.fromCode(obj.getString("s")),
                    text = obj.getString("t"),
                )
            }

            val encoded = tokenizer.encode(turns)
            val expIdsArr = c.getJSONArray("ids")
            val expIds = LongArray(expIdsArr.length()) { expIdsArr.getLong(it) }
            totalTokens += expIds.size

            if (!encoded.inputIds.contentEquals(expIds)) {
                mismatches++
            }
            assertArrayEquals("Token ID mismatch on $cid", expIds, encoded.inputIds)
            assertEquals(encoded.inputIds.size, encoded.tokenTypeIds.size)
            assertEquals(encoded.inputIds.size, encoded.targetMask.size)
            assertEquals(encoded.inputIds.size, encoded.lastTargetMask.size)
            assertTrue(encoded.inputIds.size <= 384)

            val sf = StructFeatures.extract(turns)
            assertEquals(6, sf.size)
            for (v in sf) {
                assertTrue("Non-finite struct feature on $cid", v.isFinite())
                assertTrue("Negative struct feature on $cid", v >= 0f)
            }
        }

        assertEquals(0, mismatches)
        assertEquals(52476, totalTokens)
    }
}
