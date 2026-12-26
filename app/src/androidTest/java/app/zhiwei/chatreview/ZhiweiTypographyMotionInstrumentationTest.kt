package app.zhiwei.chatreview

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.feature.home.ImportScreen
import app.zhiwei.chatreview.feature.result.ResultScreen
import app.zhiwei.chatreview.feature.review.ReviewScreen
import app.zhiwei.chatreview.ui.components.LocalReduceMotion
import app.zhiwei.chatreview.ui.components.ZhiweiPageTransitionContainer
import app.zhiwei.chatreview.ui.theme.ZhiweiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ZhiweiTypographyMotionInstrumentationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val sampleOutput = InferenceOutput(
        engagementScore = 68.2f,
        warmthScore = 53.0f,
        closingProb = 0.09f,
        sarcasmProb = 0.05f,
        rawPreGateScore = 68.2f,
        gateReason = GateReason.NONE,
        turnCount = 8,
        otherTurnCount = 4,
        tokenCount = 142,
        inferenceMs = 51.4,
        modelVersion = "v5-w4a32-8k",
    )

    @Test
    fun verifyResultEntranceAndReduceMotionOnDevice() {
        val conclusion = ConclusionRuleEngine.evaluate(sampleOutput)
        composeRule.mainClock.autoAdvance = false

        var reduceMotion by mutableStateOf(false)
        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                ZhiweiTheme {
                    ResultScreen(
                        output = sampleOutput,
                        conclusion = conclusion,
                        suggestedContactName = "林夏",
                        isHistorySnapshot = false,
                        isAlreadyArchived = false,
                        archivedToastText = null,
                        onBack = {},
                        onEditDialogue = {},
                        onOpenArchiveSheet = {},
                        onOpenArchivedTrend = null,
                        onStartNewReview = {},
                        initialDetailsExpanded = true,
                    )
                }
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        val startBounds = composeRule.onNodeWithText(conclusion.headline).getUnclippedBoundsInRoot()
        assertTrue(
            "Frame 0 under normal motion must start at score 0",
            composeRule.onAllNodesWithText("0").fetchSemanticsNodes().isNotEmpty(),
        )

        composeRule.mainClock.advanceTimeBy(1320L)
        composeRule.waitForIdle()
        val endBounds = composeRule.onNodeWithText(conclusion.headline).getUnclippedBoundsInRoot()
        assertEquals(startBounds.right.value, endBounds.right.value, 0.5f)
        assertEquals(startBounds.bottom.value, endBounds.bottom.value, 0.5f)
        composeRule.onNodeWithContentDescription("综合参考分 68 分").assertExists()
        assertTrue(composeRule.onAllNodesWithText("68").fetchSemanticsNodes().isNotEmpty())

        // Switch Reduce Motion ON and confirm immediate settled state
        composeRule.runOnUiThread { reduceMotion = true }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("68").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun verifyPageTransitionNormalAndReduceMotionOnDevice() {
        composeRule.mainClock.autoAdvance = false
        var dest by mutableStateOf<ZhiweiDestination>(ZhiweiDestination.Home)
        var reduceMotion by mutableStateOf(false)

        val turns = listOf(
            DialogueTurn("1", Speaker.OTHER, "刚开完会，手机一直静音"),
            DialogueTurn("2", Speaker.ME, "没事，你先喘口气"),
        )

        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                ZhiweiTheme {
                    ZhiweiPageTransitionContainer(targetState = dest) { current ->
                        when (current) {
                            ZhiweiDestination.Home -> ImportScreen(
                                recentContacts = emptyList(),
                                totalContactCount = 0,
                                modelStatus = null,
                                isOcrProcessing = false,
                                errorBanner = null,
                                onDismissError = {},
                                onPickScreenshots = {},
                                onSubmitPastedText = {},
                                onOpenContacts = {},
                                onOpenContactDetail = {},
                                onOpenSettings = {},
                            )
                            ZhiweiDestination.Review -> ReviewScreen(
                                turns = turns,
                                filteredItems = emptyList(),
                                detectedHeaderTitle = "林夏",
                                isLikelyGroupChat = false,
                                isAnalyzing = false,
                                onBack = {},
                                onReset = {},
                                onFlipAllSpeakers = {},
                                onSetTurnSpeaker = { _, _ -> },
                                onEditTurnText = { _, _ -> },
                                onMergeWithPrevious = {},
                                onSplitTurn = { _, _, _ -> },
                                onDeleteTurn = {},
                                onAddTurn = { _, _ -> },
                                onRestoreFilteredItem = {},
                                onStartAnalysis = {},
                            )
                            else -> Unit
                        }
                    }
                }
            }
        }

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("纯本地 · 不上传").assertIsDisplayed()

        // Normal transition Home -> Review
        composeRule.runOnUiThread { dest = ZhiweiDestination.Review }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.waitForIdle()
        val earlyTop = composeRule.onNodeWithText("核对对话气泡").getUnclippedBoundsInRoot().top
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        val settledTop = composeRule.onNodeWithText("核对对话气泡").getUnclippedBoundsInRoot().top
        assertTrue("Entering page must glide upward (early=$earlyTop, settled=$settledTop)", earlyTop > settledTop)

        // Reduce motion transition Review -> Home -> Review snaps with zero overlap
        composeRule.runOnUiThread {
            reduceMotion = true
            dest = ZhiweiDestination.Home
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("核对对话气泡").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("纯本地 · 不上传").assertIsDisplayed()
    }
}
