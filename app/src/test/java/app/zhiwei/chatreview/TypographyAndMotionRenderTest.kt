package app.zhiwei.chatreview

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.FilteredOcrItem
import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ModelAssetStatus
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.model.StorageMode
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.share.ResultShareGifRenderer
import app.zhiwei.chatreview.core.storage.UserSettings
import app.zhiwei.chatreview.feature.contacts.ContactDetailScreen
import app.zhiwei.chatreview.feature.contacts.ContactsScreen
import app.zhiwei.chatreview.feature.home.ImportScreen
import app.zhiwei.chatreview.feature.result.ResultScreen
import app.zhiwei.chatreview.feature.review.ReviewScreen
import app.zhiwei.chatreview.feature.settings.AppUpdateUiState
import app.zhiwei.chatreview.feature.settings.SettingsScreen
import app.zhiwei.chatreview.ui.components.LocalReduceMotion
import app.zhiwei.chatreview.ui.components.ZhiweiBottomTab
import app.zhiwei.chatreview.ui.components.ZhiweiMotion
import app.zhiwei.chatreview.ui.components.ZhiweiPageTransitionContainer
import app.zhiwei.chatreview.ui.components.ZhiweiTopLevelTabsHost
import app.zhiwei.chatreview.ui.components.zhiweiPageTransitionSpec
import app.zhiwei.chatreview.ui.components.zhiweiTabTransitionSpec
import app.zhiwei.chatreview.ui.theme.ZhiweiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class TypographyAndMotionRenderTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val renderDir = File(System.getProperty("java.io.tmpdir"), "zhiwei-renders/motion").apply {
        mkdirs()
    }

    private val now = 1797857400000L // 2026-12-21
    private val sampleContact = ContactProfile(
        id = "c1",
        displayName = "林夏",
        aliases = listOf("小夏"),
        relationTag = RelationTag.CRUSH,
        avatarColorIndex = 0,
        createdAtMs = now - TimeUnit.DAYS.toMillis(30),
        updatedAtMs = now,
    )

    private val sampleRecords = listOf(
        AnalysisRecord("r1", "c1", now - TimeUnit.DAYS.toMillis(28), now, 48f, 55f, 0.14f, 0.05f, false, PatternId.POLITE_STEADY, 7, 3, false, "v5-w4a32-8k", "初次聊起共同兴趣"),
        AnalysisRecord("r2", "c1", now - TimeUnit.DAYS.toMillis(25), now, 56f, 55f, 0.12f, 0.04f, false, PatternId.POLITE_STEADY, 8, 4, false, "v5-w4a32-8k", "聊得很自然"),
        AnalysisRecord("r3", "c1", now - TimeUnit.DAYS.toMillis(22), now, 38f, 62f, 0.54f, 0.08f, true, PatternId.MILD_PULLBACK, 6, 3, false, "v5-w4a32-8k", "忙碌期节奏放缓"),
        AnalysisRecord("r4", "c1", now - TimeUnit.DAYS.toMillis(7), now, 58f, 50f, 0.10f, 0.04f, false, PatternId.POLITE_STEADY, 3, 1, true, "v5-w4a32-8k", "简短问候"),
        AnalysisRecord("r5", "c1", now - TimeUnit.DAYS.toMillis(4), now, 62f, 52f, 0.08f, 0.04f, false, PatternId.POSITIVE_MOMENTUM, 9, 4, false, "v5-w4a32-8k", "主动分享工作近况"),
        AnalysisRecord("r6", "c1", now - TimeUnit.DAYS.toMillis(2), now, 68f, 53f, 0.09f, 0.05f, false, PatternId.RESTRAINED_CARE, 8, 4, false, "v5-w4a32-8k", "刚开完会仍顺着接话"),
        AnalysisRecord("r7", "c1", now, now, 74f, 64f, 0.05f, 0.03f, false, PatternId.POSITIVE_MOMENTUM, 10, 5, false, "v5-w4a32-8k", "互动节奏自然延展"),
    )

    private val sampleSummaries = listOf(
        ContactSummary(sampleContact, 7, sampleRecords.last(), sampleRecords[5], sampleRecords.map { it.engagementScore }),
        ContactSummary(
            ContactProfile("c2", "陈叙", emptyList(), RelationTag.FRIEND, 1, false, null, now, now - TimeUnit.DAYS.toMillis(3)),
            5,
            sampleRecords[5].copy(id = "r_c2", contactId = "c2"),
            sampleRecords[5].copy(id = "r_c2_prev", contactId = "c2", engagementScore = 67f),
            listOf(63f, 65f, 66f, 67f, 68f),
        ),
    )

    private val readyModel = ModelAssetStatus(
        version = "v5-distill-whole-dialogue-w4a32-8k",
        modelFileName = "favor-v5-w4a32.onnx",
        modelSizeBytes = 29_667_918L,
        vocabSize = 7947,
        sha256Prefix = "56a7b8068793",
        isReady = true,
        initMs = 560.0,
        intraOpThreads = 4,
    )

    private val sampleResultOutput = InferenceOutput(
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

    private fun captureFrame(fileName: String) {
        val rootView = composeRule.activity.window.decorView
        if (rootView.width > 0 && rootView.height > 0) {
            val bmp = Bitmap.createBitmap(rootView.width, rootView.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            rootView.draw(canvas)
            FileOutputStream(File(renderDir, fileName)).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            bmp.recycle()
        }
    }

    @Test
    fun resultMotionSpecMatchesResultGifRendererExactly() {
        assertEquals(ResultShareGifRenderer.BLOOM_DURATION_MS, ZhiweiMotion.RESULT_BLOOM_DURATION_MS)
        assertEquals(ResultShareGifRenderer.SETTLE_DURATION_MS, ZhiweiMotion.RESULT_SETTLE_DURATION_MS)
        assertEquals(1080, ZhiweiMotion.RESULT_BLOOM_DURATION_MS)
        assertEquals(160, ZhiweiMotion.RESULT_SETTLE_DURATION_MS)
        listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 1f).forEach { t ->
            assertEquals(
                "Cubic-out easing must match ResultShareGifRenderer at t=$t",
                ResultShareGifRenderer.easeOutProgress(t),
                ZhiweiMotion.ResultEaseOutCubic.transform(t),
                1e-6f,
            )
        }
    }

    @Test
    fun resultEntranceAnimatesScoreAndTriangleWithZeroLayoutJitterAndCapturesKeyframes() {
        val conclusion = ConclusionRuleEngine.evaluate(sampleResultOutput)
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides false) {
                ZhiweiTheme {
                    ResultScreen(
                        output = sampleResultOutput,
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

        // t = 0ms (start frame): score begins at 0, headline already at final position
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        val headlineStart = composeRule.onNodeWithText(conclusion.headline).getUnclippedBoundsInRoot()
        assertTrue(
            "Start frame must render score 0 before bloom begins",
            composeRule.onAllNodesWithText("0").fetchSemanticsNodes().isNotEmpty(),
        )
        captureFrame("result_entrance_f00_0000ms.png")
        captureFrame("keyframe_01_start_0ms.png")

        // Capture smooth 60ms sequence matching the exported GIF's 6cs frame cadence (0..1320ms)
        var elapsedMs = 0L
        var frameIdx = 1
        while (elapsedMs < 1320L) {
            composeRule.mainClock.advanceTimeBy(60L)
            composeRule.waitForIdle()
            elapsedMs += 60L
            captureFrame(String.format("result_entrance_f%02d_%04dms.png", frameIdx, elapsedMs))
            when (elapsedMs) {
                240L -> {
                    val headlineMidEarly = composeRule.onNodeWithText(conclusion.headline).getUnclippedBoundsInRoot()
                    assertEquals("Headline right edge must not jitter at 240ms", headlineStart.right.value, headlineMidEarly.right.value, 0.5f)
                    assertEquals("Headline bottom edge must not jitter at 240ms", headlineStart.bottom.value, headlineMidEarly.bottom.value, 0.5f)
                    captureFrame("keyframe_02_early_240ms.png")
                }
                540L -> {
                    val headlineMid = composeRule.onNodeWithText(conclusion.headline).getUnclippedBoundsInRoot()
                    assertEquals("Headline right edge must not jitter at 540ms", headlineStart.right.value, headlineMid.right.value, 0.5f)
                    captureFrame("keyframe_03_mid_540ms.png")
                }
                1080L -> captureFrame("keyframe_04_end_1080ms.png")
                1140L -> captureFrame("keyframe_05_settle_1140ms.png")
                1320L -> captureFrame("keyframe_06_final_1320ms.png")
            }
            frameIdx++
        }

        // Verify final settled state & zero layout shift against t=0ms
        val headlineEnd = composeRule.onNodeWithText(conclusion.headline).getUnclippedBoundsInRoot()
        assertEquals("Headline left must not shift", headlineStart.left.value, headlineEnd.left.value, 0.5f)
        assertEquals("Headline top must not shift", headlineStart.top.value, headlineEnd.top.value, 0.5f)
        assertEquals("Headline right must not shift", headlineStart.right.value, headlineEnd.right.value, 0.5f)
        assertEquals("Headline bottom must not shift", headlineStart.bottom.value, headlineEnd.bottom.value, 0.5f)

        assertTrue(
            "Final frame must display target score 68",
            composeRule.onAllNodesWithText("68").fetchSemanticsNodes().isNotEmpty(),
        )
        composeRule.onNodeWithContentDescription("综合参考分 68 分").assertExists()

        // Verify 360x640 above-the-fold typography/whitespace: temperature bar sits cleanly above bottom action bar
        val adviceTitleBounds = composeRule.onNodeWithText("接下来怎么接").getUnclippedBoundsInRoot()
        val bottomCtaBounds = composeRule.onNodeWithText("改对话").getUnclippedBoundsInRoot()
        assertTrue(
            "Advice card (top=${adviceTitleBounds.top}) must sit cleanly above bottom bar CTA (top=${bottomCtaBounds.top}) at 360x640",
            adviceTitleBounds.top < bottomCtaBounds.top - 4.dp,
        )
    }

    @Test
    fun resultEntranceRespectsReduceMotionImmediatelyAtFrameZero() {
        val conclusion = ConclusionRuleEngine.evaluate(sampleResultOutput)
        composeRule.mainClock.autoAdvance = false

        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides true) {
                ZhiweiTheme {
                    ResultScreen(
                        output = sampleResultOutput,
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
        assertTrue(
            "With Reduce Motion ON, score 68 must appear immediately at frame 0",
            composeRule.onAllNodesWithText("68").fetchSemanticsNodes().isNotEmpty(),
        )
        assertTrue(
            "With Reduce Motion ON, score must not start at 0",
            composeRule.onAllNodesWithText("0").fetchSemanticsNodes().isEmpty(),
        )
        captureFrame("result_reduce_motion_0ms.png")
    }

    @Test
    fun sixPageTransitionsSlideAndFadeCleanlyAndSnapUnderReduceMotion() {
        // 1. Spec check under Reduce Motion
        val reducedSpec = zhiweiPageTransitionSpec(reduceMotion = true, slideOffsetPx = 24)
        assertEquals(EnterTransition.None, reducedSpec.targetContentEnter)
        assertEquals(ExitTransition.None, reducedSpec.initialContentExit)

        // 2. Render full 6-page transition host under normal motion
        val conclusion = ConclusionRuleEngine.evaluate(sampleResultOutput)
        val reviewTurns = listOf(
            DialogueTurn("1", Speaker.OTHER, "刚开完会，手机一直静音"),
            DialogueTurn("2", Speaker.ME, "没事，你先喘口气，晚饭吃了吗？"),
        )
        var currentDest by mutableStateOf<ZhiweiDestination>(ZhiweiDestination.Home)
        var reduceMotion by mutableStateOf(false)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                ZhiweiTheme {
                    ZhiweiPageTransitionContainer(targetState = currentDest) { dest ->
                        when (dest) {
                            ZhiweiDestination.Home -> ImportScreen(
                                recentContacts = sampleSummaries,
                                totalContactCount = sampleSummaries.size,
                                modelStatus = readyModel,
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
                                turns = reviewTurns,
                                filteredItems = listOf(FilteredOcrItem("f1", "20:15", "时间戳")),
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
                            ZhiweiDestination.Result -> ResultScreen(
                                output = sampleResultOutput,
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
                            )
                            ZhiweiDestination.Contacts -> ContactsScreen(
                                contacts = sampleSummaries,
                                allRecords = sampleRecords,
                                storageMode = StorageMode.METRICS_ONLY,
                                onBack = {},
                                onOpenContactDetail = {},
                                onOpenRecordDetail = {},
                                onCreateContact = { _, _ -> },
                            )
                            is ZhiweiDestination.ContactDetail -> ContactDetailScreen(
                                contact = sampleContact,
                                recordsAscending = sampleRecords,
                                allContacts = sampleSummaries,
                                storageMode = StorageMode.METRICS_ONLY,
                                onBack = {},
                                onOpenSharePreview = {},
                                onOpenRecordDetail = {},
                                onUpdateContact = { _, _, _, _ -> },
                                onDeleteContact = {},
                                onDeleteRecord = {},
                                onReassignRecord = { _, _, _, _ -> },
                            )
                            ZhiweiDestination.Settings -> SettingsScreen(
                                settings = UserSettings(),
                                modelStatus = readyModel,
                                diagnosticOutput = null,
                                isRunningDiagnostic = false,
                                showUpdateDialog = false,
                                updateState = AppUpdateUiState.Idle,
                                onBack = {},
                                onChangeArchivePromptMode = {},
                                onChangeStorageMode = { _, _ -> },
                                onRequestExportJson = {},
                                onRequestExportCsv = {},
                                onWipeAllData = {},
                                onRunOnDeviceDiagnostics = {},
                                onOpenRepoUrl = {},
                                onCheckForUpdate = {},
                                onRetryCheckForUpdate = {},
                                onStartUpdateDownload = {},
                                onCancelUpdateDownload = {},
                                onInstallUpdateApk = {},
                                onDismissUpdateDialog = {},
                            )
                            else -> Unit
                        }
                    }
                }
            }
        }

        // Settle Home
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.waitForIdle()
        captureFrame("page_01_home.png")

        var seqFrame = 0
        fun recordHold(count: Int) {
            repeat(count) {
                captureFrame(String.format("sixpage_seq_%03d.png", seqFrame++))
            }
        }
        fun transitionAndRecord(
            next: ZhiweiDestination,
            midFrameName: String,
            settleExtraMs: Long = 100L,
            captureAtMidMs: Long = 96L,
            earlyCheck: (() -> Unit)? = null,
        ) {
            composeRule.runOnUiThread { currentDest = next }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            earlyCheck?.invoke()
            var t = 0L
            var midCaptured = false
            while (t < 240L) {
                composeRule.mainClock.advanceTimeBy(40L)
                composeRule.waitForIdle()
                t += 40L
                captureFrame(String.format("sixpage_seq_%03d.png", seqFrame++))
                if (!midCaptured && t >= captureAtMidMs) {
                    captureFrame(midFrameName)
                    midCaptured = true
                }
            }
            if (settleExtraMs > 0L) {
                composeRule.mainClock.advanceTimeBy(settleExtraMs)
                composeRule.waitForIdle()
            }
        }

        recordHold(6)

        // Transition 1: Home -> Review (verify subtle upward slide offset at t=0..32ms vs settled)
        var reviewTopEarly = 0.dp
        transitionAndRecord(
            next = ZhiweiDestination.Review,
            midFrameName = "trans_01_home_to_review_mid.png",
            earlyCheck = {
                composeRule.mainClock.advanceTimeBy(16L)
                composeRule.waitForIdle()
                reviewTopEarly = composeRule.onNodeWithText("核对对话气泡").getUnclippedBoundsInRoot().top
            },
        )
        val reviewTopSettled = composeRule.onNodeWithText("核对对话气泡").getUnclippedBoundsInRoot().top
        assertTrue(
            "Entering page must start slightly lower and glide upward (early=$reviewTopEarly, settled=$reviewTopSettled)",
            reviewTopEarly > reviewTopSettled,
        )
        captureFrame("page_02_review.png")
        recordHold(6)

        // Transition 2: Review -> Result (also let result entrance settle cleanly)
        transitionAndRecord(
            next = ZhiweiDestination.Result,
            midFrameName = "trans_02_review_to_result_mid.png",
            settleExtraMs = 1200L,
        )
        captureFrame("page_03_result.png")
        recordHold(8)

        // Transition 3: Result -> Contacts
        transitionAndRecord(
            next = ZhiweiDestination.Contacts,
            midFrameName = "trans_03_result_to_contacts_mid.png",
        )
        captureFrame("page_04_contacts.png")
        recordHold(6)

        // Transition 4: Contacts -> ContactDetail (Trend)
        transitionAndRecord(
            next = ZhiweiDestination.ContactDetail(sampleContact.id),
            midFrameName = "trans_04_contacts_to_detail_mid.png",
            settleExtraMs = 560L,
        )
        captureFrame("page_05_detail_trend.png")
        recordHold(8)

        // Transition 5: ContactDetail -> Settings
        transitionAndRecord(
            next = ZhiweiDestination.Settings,
            midFrameName = "trans_05_detail_to_settings_mid.png",
        )
        captureFrame("page_06_settings.png")
        recordHold(6)

        // 3. Reduce Motion verification: Settings -> Review must snap immediately with zero vertical slide
        composeRule.runOnUiThread {
            reduceMotion = true
            currentDest = ZhiweiDestination.Review
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        val reducedReviewTop = composeRule.onNodeWithText("核对对话气泡").getUnclippedBoundsInRoot().top
        assertTrue(
            "Under Reduce Motion, Settings must exit immediately with zero crossfade overlap",
            composeRule.onAllNodesWithText("记录与隐私").fetchSemanticsNodes().isEmpty(),
        )
        assertEquals(
            "Under Reduce Motion, entering page must snap straight to settled top with 0dp offset",
            reviewTopSettled.value,
            reducedReviewTop.value,
            0.5f,
        )
        captureFrame("trans_reduce_motion_snap.png")
    }

    @Test
    fun bottomTabTransitionsAreDirectionAwareKeepBarStationaryAndSupportSwipe() {
        // 1. Reduce Motion spec check for horizontal tab transition
        val reducedTabSpec = zhiweiTabTransitionSpec(direction = 1, reduceMotion = true)
        assertEquals(EnterTransition.None, reducedTabSpec.targetContentEnter)
        assertEquals(ExitTransition.None, reducedTabSpec.initialContentExit)

        // 2. Mount production ZhiweiTopLevelTabsHost with all 3 tabs
        var selectedTab by mutableStateOf(ZhiweiBottomTab.INTERPRET)
        var reduceMotion by mutableStateOf(false)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                ZhiweiTheme {
                    ZhiweiTopLevelTabsHost(
                        selectedTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                    ) { tab ->
                        when (tab) {
                            ZhiweiBottomTab.INTERPRET -> ImportScreen(
                                recentContacts = sampleSummaries,
                                totalContactCount = sampleSummaries.size,
                                modelStatus = readyModel,
                                isOcrProcessing = false,
                                errorBanner = null,
                                onDismissError = {},
                                onPickScreenshots = {},
                                onSubmitPastedText = {},
                                onOpenContacts = { selectedTab = ZhiweiBottomTab.CONTACTS },
                                onOpenContactDetail = {},
                                onOpenSettings = { selectedTab = ZhiweiBottomTab.MINE },
                                onSelectBottomTab = { selectedTab = it },
                                showBottomBar = false,
                            )
                            ZhiweiBottomTab.CONTACTS -> ContactsScreen(
                                contacts = sampleSummaries,
                                allRecords = sampleRecords,
                                storageMode = StorageMode.METRICS_ONLY,
                                onBack = {},
                                onOpenContactDetail = {},
                                onOpenRecordDetail = {},
                                onCreateContact = { _, _ -> },
                                onSelectBottomTab = { selectedTab = it },
                                showBottomBar = false,
                            )
                            ZhiweiBottomTab.MINE -> SettingsScreen(
                                settings = UserSettings(),
                                modelStatus = readyModel,
                                diagnosticOutput = null,
                                isRunningDiagnostic = false,
                                showUpdateDialog = false,
                                updateState = AppUpdateUiState.Idle,
                                onBack = {},
                                onChangeArchivePromptMode = {},
                                onChangeStorageMode = { _, _ -> },
                                onRequestExportJson = {},
                                onRequestExportCsv = {},
                                onWipeAllData = {},
                                onRunOnDeviceDiagnostics = {},
                                onOpenRepoUrl = {},
                                onCheckForUpdate = {},
                                onRetryCheckForUpdate = {},
                                onStartUpdateDownload = {},
                                onCancelUpdateDownload = {},
                                onInstallUpdateApk = {},
                                onDismissUpdateDialog = {},
                                onSelectBottomTab = { selectedTab = it },
                                showBottomBar = false,
                            )
                        }
                    }
                }
            }
        }

        fun onBottomTab(label: String) = composeRule.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasText(label),
        )

        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        val bottomBarTabTopStart = onBottomTab("解读").getUnclippedBoundsInRoot().top
        captureFrame("nav_00_interpret_settled.png")

        // Moving RIGHT: 解读(0) -> 关系(1)
        onBottomTab("关系").performClick()
        composeRule.mainClock.advanceTimeBy(80L)
        composeRule.waitForIdle()
        val contactsEarlyLeft = composeRule.onNodeWithText("按人看").getUnclippedBoundsInRoot().left
        val bottomBarMidTop = onBottomTab("解读").getUnclippedBoundsInRoot().top
        assertEquals(
            "Persistent bottom bar must never shift vertically during tab transitions",
            bottomBarTabTopStart.value,
            bottomBarMidTop.value,
            0.5f,
        )
        captureFrame("nav_01_to_contacts_mid.png")

        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
        val contactsSettledLeft = composeRule.onNodeWithText("按人看").getUnclippedBoundsInRoot().left
        assertTrue(
            "Moving right (0->1) must slide Contacts in from the right (early=$contactsEarlyLeft, settled=$contactsSettledLeft)",
            contactsEarlyLeft > contactsSettledLeft,
        )
        captureFrame("nav_01_contacts_settled.png")

        // Moving RIGHT: 关系(1) -> 我的(2)
        onBottomTab("我的").performClick()
        composeRule.mainClock.advanceTimeBy(80L)
        composeRule.waitForIdle()
        val mineEarlyLeft = composeRule.onNodeWithText("记录与隐私").getUnclippedBoundsInRoot().left
        captureFrame("nav_02_to_mine_mid.png")

        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
        val mineSettledLeft = composeRule.onNodeWithText("记录与隐私").getUnclippedBoundsInRoot().left
        assertTrue(
            "Moving right (1->2) must slide Mine in from the right (early=$mineEarlyLeft, settled=$mineSettledLeft)",
            mineEarlyLeft > mineSettledLeft,
        )
        captureFrame("nav_02_mine_settled.png")

        // Moving LEFT: 我的(2) -> 关系(1)
        onBottomTab("关系").performClick()
        composeRule.mainClock.advanceTimeBy(80L)
        composeRule.waitForIdle()
        val contactsBackEarlyLeft = composeRule.onNodeWithText("按人看").getUnclippedBoundsInRoot().left
        captureFrame("nav_03_to_contacts_left_mid.png")

        composeRule.mainClock.advanceTimeBy(500L)
        composeRule.waitForIdle()
        assertTrue(
            "Moving left (2->1) must slide Contacts in from the left (early=$contactsBackEarlyLeft, settled=$contactsSettledLeft)",
            contactsBackEarlyLeft < contactsSettledLeft,
        )

        // Return to 解读(0) then verify horizontal swipe gesture advances to 关系(1)
        onBottomTab("解读").performClick()
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()
        assertEquals(ZhiweiBottomTab.INTERPRET, selectedTab)

        composeRule.onNodeWithText("纯本地 · 不上传").performTouchInput {
            swipeLeft(startX = right * 0.9f, endX = left + 10f, durationMillis = 120L)
        }
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()
        assertEquals(
            "Swiping left on Interpret page must advance bottom tab state to CONTACTS",
            ZhiweiBottomTab.CONTACTS,
            selectedTab,
        )

        // Reduce Motion: instant snap with zero horizontal travel
        composeRule.runOnUiThread {
            reduceMotion = true
            selectedTab = ZhiweiBottomTab.MINE
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        val mineReducedLeft = composeRule.onNodeWithText("记录与隐私").getUnclippedBoundsInRoot().left
        assertEquals(
            "Under Reduce Motion, tab switch must snap immediately to final X position",
            mineSettledLeft.value,
            mineReducedLeft.value,
            0.5f,
        )
        captureFrame("nav_reduce_motion_snap.png")
    }

    @Test
    fun depthTransitionsAndSegmentedControlAndDesignPreviews() {
        val previewOutDir = System.getenv("ZHIWEI_PREVIEW_OUT_DIR")
            ?.takeIf { it.isNotBlank() }
            ?.let { File(it).apply { mkdirs() } }
            ?: renderDir

        fun savePreview(name: String) {
            val root = composeRule.activity.window.decorView.rootView
            val bmp = Bitmap.createBitmap(
                root.width.coerceAtLeast(1),
                root.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            root.draw(Canvas(bmp))
            FileOutputStream(File(previewOutDir, name)).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bmp.recycle()
        }

        // 1. Verify direction-aware depth transition (forward right->left, back left->right, reduceMotion snap)
        composeRule.mainClock.autoAdvance = false
        var depthState by mutableStateOf(0)
        var reduceMotion by mutableStateOf(false)
        var showDetailsInitially by mutableStateOf(false)

        val sampleTurns = listOf(
            DialogueTurn("t1", Speaker.OTHER, "刚开完会，手机一直静音，刚看到你的消息"),
            DialogueTurn("t2", Speaker.ME, "没事，你先喘口气，晚饭吃了没？"),
            DialogueTurn("t3", Speaker.OTHER, "正准备点外卖，你呢？周末那个展你后来去看了吗"),
            DialogueTurn("t4", Speaker.ME, "还没呢，想着要不要周六下午一起去"),
            DialogueTurn("t5", Speaker.UNKNOWN, "好呀，周六下午三点左右我都方便", needsConfirmation = true),
        )
        val positiveOutput = InferenceOutput(
            engagementScore = 74.2f,
            warmthScore = 64.0f,
            closingProb = 0.05f,
            sarcasmProb = 0.03f,
            rawPreGateScore = 74.2f,
            gateReason = GateReason.NONE,
            turnCount = 10,
            otherTurnCount = 5,
            tokenCount = 168,
            inferenceMs = 46.2,
            modelVersion = "v5-w4a32-8k",
        )
        val positiveConclusion = ConclusionRuleEngine.evaluate(positiveOutput)

        composeRule.setContent {
            CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                ZhiweiTheme {
                    ZhiweiPageTransitionContainer(
                        targetState = depthState,
                        navigationDepthOf = { it },
                    ) { stage ->
                        when (stage) {
                            0 -> ImportScreen(
                                recentContacts = sampleSummaries,
                                totalContactCount = sampleSummaries.size,
                                modelStatus = readyModel,
                                isOcrProcessing = false,
                                errorBanner = null,
                                onDismissError = {},
                                onPickScreenshots = {},
                                onSubmitPastedText = {},
                                onOpenContacts = {},
                                onOpenContactDetail = {},
                                onOpenSettings = {},
                            )
                            1 -> ReviewScreen(
                                turns = sampleTurns,
                                filteredItems = listOf(FilteredOcrItem("f1", "昨天 21:34", "时间戳")),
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
                            2 -> ResultScreen(
                                output = positiveOutput,
                                conclusion = positiveConclusion,
                                suggestedContactName = "林夏",
                                isHistorySnapshot = false,
                                isAlreadyArchived = false,
                                archivedToastText = null,
                                onBack = {},
                                onEditDialogue = {},
                                onOpenArchiveSheet = {},
                                onOpenArchivedTrend = null,
                                onStartNewReview = {},
                                initialDetailsExpanded = showDetailsInitially,
                                onShareResultGif = {},
                            )
                            3 -> ContactsScreen(
                                contacts = sampleSummaries,
                                allRecords = sampleRecords,
                                storageMode = StorageMode.METRICS_ONLY,
                                onBack = {},
                                onOpenContactDetail = {},
                                onOpenRecordDetail = {},
                                onCreateContact = { _, _ -> },
                            )
                            4 -> ContactDetailScreen(
                                contact = sampleContact,
                                recordsAscending = sampleRecords,
                                allContacts = sampleSummaries,
                                storageMode = StorageMode.METRICS_ONLY,
                                onBack = {},
                                onOpenSharePreview = {},
                                onOpenRecordDetail = {},
                                onUpdateContact = { _, _, _, _ -> },
                                onDeleteContact = {},
                                onDeleteRecord = {},
                                onReassignRecord = { _, _, _, _ -> },
                            )
                            else -> SettingsScreen(
                                settings = UserSettings(),
                                modelStatus = readyModel,
                                diagnosticOutput = null,
                                isRunningDiagnostic = false,
                                showUpdateDialog = false,
                                updateState = AppUpdateUiState.Idle,
                                onBack = {},
                                onChangeArchivePromptMode = {},
                                onChangeStorageMode = { _, _ -> },
                                onRequestExportJson = {},
                                onRequestExportCsv = {},
                                onWipeAllData = {},
                                onRunOnDeviceDiagnostics = {},
                                onOpenRepoUrl = {},
                                onCheckForUpdate = {},
                                onRetryCheckForUpdate = {},
                                onStartUpdateDownload = {},
                                onCancelUpdateDownload = {},
                                onInstallUpdateApk = {},
                                onDismissUpdateDialog = {},
                                contacts = sampleSummaries,
                                totalRecordCount = sampleRecords.size,
                            )
                        }
                    }
                }
            }
        }

        // Screen 01: Home Import settled
        composeRule.mainClock.advanceTimeBy(800L)
        composeRule.waitForIdle()
        savePreview("01_home_import.png")

        // Forward 0 -> 1 (Review): enters from right
        composeRule.runOnUiThread { depthState = 1 }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.waitForIdle()
        val reviewEarlyLeft = composeRule.onNodeWithText("核对对话气泡").getUnclippedBoundsInRoot().left
        composeRule.mainClock.advanceTimeBy(420L)
        composeRule.waitForIdle()
        val reviewSettledLeft = composeRule.onNodeWithText("核对对话气泡").getUnclippedBoundsInRoot().left
        assertTrue(
            "Forward drill-down must enter from right (early=$reviewEarlyLeft, settled=$reviewSettledLeft)",
            reviewEarlyLeft > reviewSettledLeft,
        )
        savePreview("02_review_bubbles.png")

        // Forward 1 -> 2 (Result collapsed): settled temperature hero
        composeRule.runOnUiThread { depthState = 2 }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1400L)
        composeRule.waitForIdle()
        savePreview("03_result_temperature.png")

        // Tap expand data details -> verify animated score & progress settle cleanly
        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithText("想看具体分值？查看数据明细").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("综合参考分 74 分").assertExists()
        composeRule.onNodeWithText("话里有话倾向").performScrollTo()
        composeRule.waitForIdle()
        savePreview("04_result_details_expanded.png")
        composeRule.mainClock.autoAdvance = false

        // Back 2 -> 0: returns from left
        composeRule.runOnUiThread { depthState = 0 }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(16L)
        composeRule.waitForIdle()
        val homeBackEarlyLeft = composeRule.onNodeWithText("纯本地 · 不上传").getUnclippedBoundsInRoot().left
        composeRule.mainClock.advanceTimeBy(420L)
        composeRule.waitForIdle()
        val homeBackSettledLeft = composeRule.onNodeWithText("纯本地 · 不上传").getUnclippedBoundsInRoot().left
        assertTrue(
            "Back navigation must enter from left (early=$homeBackEarlyLeft, settled=$homeBackSettledLeft)",
            homeBackEarlyLeft < homeBackSettledLeft,
        )

        // Screen 05: Contacts with sliding segmented control
        composeRule.runOnUiThread { depthState = 3 }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()
        savePreview("05_contacts_segmented.png")

        // Screen 06: Contact Detail Trend
        composeRule.runOnUiThread { depthState = 4 }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(900L)
        composeRule.waitForIdle()
        savePreview("06_contact_detail_trend.png")

        // Screen 07: Settings / Mine
        composeRule.runOnUiThread { depthState = 5 }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()
        savePreview("07_settings_mine.png")
    }
}
