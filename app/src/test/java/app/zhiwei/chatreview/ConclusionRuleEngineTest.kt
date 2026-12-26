package app.zhiwei.chatreview

import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.RiskLevel
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConclusionRuleEngineTest {

    private fun makeOutput(
        eng: Float,
        warm: Float,
        close: Float = 0.05f,
        sarc: Float = 0.05f,
        turns: Int = 8,
        otherTurns: Int = 4,
    ) = InferenceOutput(
        engagementScore = eng,
        warmthScore = warm,
        closingProb = close,
        sarcasmProb = sarc,
        rawPreGateScore = eng,
        gateReason = if (close >= 0.50f) GateReason.CLOSING else GateReason.NONE,
        turnCount = turns,
        otherTurnCount = otherTurns,
        tokenCount = 120,
        inferenceMs = 45.0,
        modelVersion = "v5-distill-whole-dialogue-w4a32-8k",
    )

    @Test
    fun coversAllNineMutuallyExclusivePatterns() {
        assertEquals(PatternId.WARM_CLOSING, ConclusionRuleEngine.classifyPattern(31f, 74f, 0.72f, 0.08f))
        assertEquals(PatternId.CLEAR_BOUNDARY, ConclusionRuleEngine.classifyPattern(25f, 35f, 0.80f, 0.05f))
        assertEquals(PatternId.SARCASTIC_CONTRAST, ConclusionRuleEngine.classifyPattern(27f, 62f, 0.20f, 0.55f))
        assertEquals(PatternId.MILD_PULLBACK, ConclusionRuleEngine.classifyPattern(44f, 52f, 0.52f, 0.10f))
        assertEquals(PatternId.MUTUAL_INTIMACY, ConclusionRuleEngine.classifyPattern(82f, 78f, 0.04f, 0.04f))
        assertEquals(PatternId.RESTRAINED_CARE, ConclusionRuleEngine.classifyPattern(68f, 53f, 0.09f, 0.05f))
        assertEquals(PatternId.POSITIVE_MOMENTUM, ConclusionRuleEngine.classifyPattern(71f, 68f, 0.06f, 0.04f))
        assertEquals(PatternId.POLITE_STEADY, ConclusionRuleEngine.classifyPattern(53f, 55f, 0.12f, 0.08f))
        assertEquals(PatternId.LOW_INVESTMENT, ConclusionRuleEngine.classifyPattern(36f, 34f, 0.25f, 0.07f))
    }

    @Test
    fun shortDialogueDegradesConclusionAndStance() {
        val shortRes = ConclusionRuleEngine.evaluate(makeOutput(eng = 72f, warm = 68f, turns = 3, otherTurns = 1))
        assertTrue(shortRes.isShortDialogue)
        assertNotNull(shortRes.shortDialogueNote)
        assertTrue(shortRes.recommendedStance.contains("先当参考"))

        val normalRes = ConclusionRuleEngine.evaluate(makeOutput(eng = 72f, warm = 68f, turns = 6, otherTurns = 3))
        assertFalse(normalRes.isShortDialogue)
        assertNull(normalRes.shortDialogueNote)
    }

    @Test
    fun warmthGapWarningTriggersWhenWarmthExceedsEngagementBy20() {
        val res = ConclusionRuleEngine.evaluate(makeOutput(eng = 50f, warm = 73f, close = 0.25f, sarc = 0.10f))
        assertEquals(PatternId.POLITE_STEADY, res.pattern)
        assertNotNull(res.warmthGapWarning)
        assertTrue(res.warmthGapWarning!!.contains("字面上挺客气"))
    }

    @Test
    fun riskLevelsMatchCalibratedThresholds() {
        assertEquals(RiskLevel.HIGH, ConclusionRuleEngine.classifyClosingRisk(0.65f))
        assertEquals(RiskLevel.MODERATE, ConclusionRuleEngine.classifyClosingRisk(0.45f))
        assertEquals(RiskLevel.LOW, ConclusionRuleEngine.classifyClosingRisk(0.20f))
        assertEquals(RiskLevel.VERY_LOW, ConclusionRuleEngine.classifyClosingRisk(0.05f))

        assertEquals(RiskLevel.HIGH, ConclusionRuleEngine.classifySarcasmRisk(0.65f))
        assertEquals(RiskLevel.MODERATE, ConclusionRuleEngine.classifySarcasmRisk(0.50f))
        assertEquals(RiskLevel.LOW, ConclusionRuleEngine.classifySarcasmRisk(0.35f))
        assertEquals(RiskLevel.VERY_LOW, ConclusionRuleEngine.classifySarcasmRisk(0.08f))
    }

    @Test
    fun allRuleTemplatesArePureRuleWithoutDayOfWeekOrSpecificEvents() {
        val forbiddenWords = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日", "星期", "书店", "插画展")
        val samples = listOf(
            makeOutput(31f, 74f, 0.72f, 0.08f),
            makeOutput(25f, 35f, 0.80f, 0.05f),
            makeOutput(27f, 62f, 0.20f, 0.55f),
            makeOutput(44f, 52f, 0.52f, 0.10f),
            makeOutput(82f, 78f, 0.04f, 0.04f),
            makeOutput(68f, 53f, 0.09f, 0.05f),
            makeOutput(71f, 68f, 0.06f, 0.04f),
            makeOutput(53f, 55f, 0.12f, 0.08f),
            makeOutput(24f, 22f, 0.25f, 0.07f),
            makeOutput(38f, 34f, 0.25f, 0.07f),
        )
        for (out in samples) {
            val c = ConclusionRuleEngine.evaluate(out)
            val combined = "${c.headline} ${c.recommendedStance} ${c.pitfallReminder}"
            for (word in forbiddenWords) {
                assertFalse("Forbidden detail '$word' leaked into rule template: $combined", combined.contains(word))
            }
        }
        // Verify revised Restrained Care stance specifically
        val restrained = ConclusionRuleEngine.evaluate(makeOutput(68f, 53f, 0.09f, 0.05f))
        assertEquals(PatternId.RESTRAINED_CARE, restrained.pattern)
        assertEquals("用实在真诚的话接住对方，顺着聊下去或敲定下一步具体安排。", restrained.recommendedStance)
    }
}
