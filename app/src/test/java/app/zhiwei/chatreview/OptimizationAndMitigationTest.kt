package app.zhiwei.chatreview

import app.zhiwei.chatreview.core.inference.WordPieceTokenizer
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.Speaker
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets

class OptimizationAndMitigationTest {

    @Test
    fun proguardAndNetworkSecurityMitigationsPresent() {
        val proguard = File("proguard-rules.pro").readText(StandardCharsets.UTF_8)
        assertTrue(proguard.contains("-keepnames class app.zhiwei.chatreview.**"))
        assertTrue(proguard.contains("-keeppackagenames app.zhiwei.chatreview.**"))
        assertTrue(proguard.contains("-keepattributes SourceFile,LineNumberTable"))

        val nsc = File("src/main/res/xml/network_security_config.xml").readText(StandardCharsets.UTF_8)
        assertTrue(nsc.contains("cleartextTrafficPermitted=\"false\""))
        assertTrue(nsc.contains("<certificates src=\"system\""))
    }

    @Test
    fun tokenizer464BenchmarkAndParity() {
        val tokFile = File("src/main/assets/tokenizer.json")
        val tokenizer = WordPieceTokenizer(tokFile.readBytes())
        val fixtureBytes = requireNotNull(
            javaClass.classLoader?.getResourceAsStream("eval464_w4_fixture.json"),
        ).readBytes()
        val cases = JSONObject(String(fixtureBytes, StandardCharsets.UTF_8)).getJSONArray("cases")
        val parsedCases = List(cases.length()) { i ->
            val c = cases.getJSONObject(i)
            val turnsArr = c.getJSONArray("turns")
            List(turnsArr.length()) { j ->
                val obj = turnsArr.getJSONObject(j)
                DialogueTurn(
                    id = "$i-$j",
                    speaker = Speaker.fromCode(obj.getString("s")),
                    text = obj.getString("t"),
                )
            }
        }

        // Warmup
        parsedCases.forEach { tokenizer.encode(it) }

        val runs = 5
        val t0 = System.nanoTime()
        var tokenSum = 0
        repeat(runs) {
            for (turns in parsedCases) {
                tokenSum += tokenizer.encode(turns).inputIds.size
            }
        }
        val elapsedMs = (System.nanoTime() - t0) / 1e6 / runs
        println("BENCH_TOKENIZER_464_MS=${"%.2f".format(elapsedMs)}")
        assertEquals(52476 * runs, tokenSum)
    }
}
