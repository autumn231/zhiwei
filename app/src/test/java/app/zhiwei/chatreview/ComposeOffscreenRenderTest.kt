package app.zhiwei.chatreview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.aidraft.AiDraftConfig
import app.zhiwei.chatreview.core.aidraft.LlmProviderPreset
import app.zhiwei.chatreview.core.aidraft.ReplyDraftStyle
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
import app.zhiwei.chatreview.core.ocr.ContactMatchStrength
import app.zhiwei.chatreview.core.ocr.ContactMatchSuggestion
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.share.TrendShareModelBuilder
import app.zhiwei.chatreview.core.share.TrendSharePngRenderer
import app.zhiwei.chatreview.core.storage.UserSettings
import app.zhiwei.chatreview.feature.contacts.ContactDetailScreen
import app.zhiwei.chatreview.feature.contacts.ContactsScreen
import app.zhiwei.chatreview.feature.contacts.TrendShareFormat
import app.zhiwei.chatreview.feature.contacts.TrendSharePreviewScreen
import app.zhiwei.chatreview.feature.home.ImportScreen
import app.zhiwei.chatreview.feature.result.ArchiveToContactContent
import app.zhiwei.chatreview.feature.result.ResultScreen
import app.zhiwei.chatreview.feature.review.EditBubbleEditorContent
import app.zhiwei.chatreview.feature.review.ReviewScreen
import app.zhiwei.chatreview.feature.settings.AiKeyConfigDialogContent
import app.zhiwei.chatreview.feature.settings.AppUpdateUiState
import app.zhiwei.chatreview.feature.settings.InAppUpdateDialogContent
import app.zhiwei.chatreview.feature.settings.ReleaseUpdateInfo
import app.zhiwei.chatreview.feature.settings.SettingsScreen
import app.zhiwei.chatreview.feature.settings.UpdateLinks
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.theme.ZhiweiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class ComposeOffscreenRenderTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val renderDir = File(System.getProperty("java.io.tmpdir"), "zhiwei-renders").apply { mkdirs() }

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
        ContactSummary(
            ContactProfile("c3", "周明远", emptyList(), RelationTag.DATING, 2, false, null, now, now - TimeUnit.DAYS.toMillis(1)),
            4,
            AnalysisRecord("r_c3", "c3", now - TimeUnit.DAYS.toMillis(1), now, 31f, 74f, 0.72f, 0.08f, true, PatternId.WARM_CLOSING, 6, 3, false, "v5-w4a32-8k"),
            AnalysisRecord("r_c3_p", "c3", now - TimeUnit.DAYS.toMillis(5), now, 42f, 68f, 0.48f, 0.07f, false, PatternId.MILD_PULLBACK, 6, 3, false, "v5-w4a32-8k"),
            listOf(46f, 44f, 42f, 31f),
        ),
        ContactSummary(
            ContactProfile("c4", "苏安", emptyList(), RelationTag.WORK, 3, false, null, now, now - TimeUnit.DAYS.toMillis(6)),
            1,
            AnalysisRecord("r_c4", "c4", now - TimeUnit.DAYS.toMillis(6), now, 54f, 52f, 0.12f, 0.05f, false, PatternId.POLITE_STEADY, 6, 3, false, "v5-w4a32-8k"),
            null,
            listOf(54f),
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

    private fun saveRootRender(fileName: String) {
        composeRule.waitForIdle()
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
    fun render01HomeImportScreen() {
        composeRule.setContent {
            ZhiweiTheme {
                ImportScreen(
                    recentContacts = sampleSummaries.take(3),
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
            }
        }
        composeRule.onNodeWithText("好感度显示器").assertIsDisplayed()
        composeRule.onNodeWithText("导入微信聊天截图").assertIsDisplayed()
        composeRule.onNodeWithText("选择聊天截图").assertIsDisplayed()
        composeRule.onNodeWithText("粘贴或输入对话").assertIsDisplayed()
        composeRule.onNodeWithText("示例体验").assertDoesNotExist()
        saveRootRender("render_01_home.png")
    }

    @Test
    fun reviewScreenEditBubbleSupportsSwitchingSpeaker() {
        var selectedSpeaker = Speaker.OTHER
        composeRule.setContent {
            var speakerState by remember { mutableStateOf(Speaker.OTHER) }
            var textState by remember { mutableStateOf("今天天气不错") }
            ZhiweiTheme {
                EditBubbleEditorContent(
                    speaker = speakerState,
                    text = textState,
                    canMergeWithPrevious = true,
                    canSplit = true,
                    onSelectSpeaker = {
                        speakerState = it
                        selectedSpeaker = it
                    },
                    onTextChange = { textState = it },
                    onMergeWithPrevious = {},
                    onSplit = {},
                    onDelete = {},
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        composeRule.onNodeWithText("这段话是谁说的").assertIsDisplayed()
        composeRule.onNodeWithText("✓ 对方").assertIsDisplayed()
        composeRule.onNodeWithText("我").performClick()
        composeRule.onNodeWithText("✓ 我").assertIsDisplayed()
        composeRule.onNodeWithText("发言内容（我）").assertIsDisplayed()
        assertEquals(Speaker.ME, selectedSpeaker)
        saveRootRender("render_02b_edit_bubble_dialog.png")
    }

    @Test
    fun resultTopBarAppliesStatusBarInsetPadding() {
        var topInset by mutableStateOf(0.dp)
        composeRule.setContent {
            ZhiweiTheme {
                ZhiweiTopBar(
                    title = "好感度结果",
                    onBack = {},
                    windowInsets = WindowInsets(top = topInset),
                )
            }
        }
        composeRule.waitForIdle()
        val beforeTop = composeRule.onNodeWithText("好感度结果").getUnclippedBoundsInRoot().top

        composeRule.runOnUiThread { topInset = 44.dp }
        composeRule.waitForIdle()
        val afterTop = composeRule.onNodeWithText("好感度结果").getUnclippedBoundsInRoot().top
        assertTrue(
            "Top bar title must shift below 44dp status bar (before=$beforeTop, after=$afterTop)",
            afterTop >= beforeTop + 40.dp,
        )
    }

    @Test
    fun render02ReviewScreenWithGrayZone() {
        val turns = listOf(
            DialogueTurn("1", Speaker.OTHER, "刚开完会，手机一直静音"),
            DialogueTurn("2", Speaker.ME, "没事，你先喘口气，晚饭吃了吗？"),
            DialogueTurn("3", Speaker.OTHER, "[图片]", isImagePlaceholder = true),
            DialogueTurn("4", Speaker.UNKNOWN, "下午三点左右比较空，别太早", needsConfirmation = true, confirmationHint = "接近中线"),
        )
        composeRule.setContent {
            ZhiweiTheme {
                ReviewScreen(
                    turns = turns,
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
            }
        }
        composeRule.onNodeWithText("核对对话气泡").assertIsDisplayed()
        composeRule.onNodeWithText("这是对方").assertIsDisplayed()
        saveRootRender("render_02_review.png")
    }

    @Test
    fun render03ResultPositiveAndLargeFont() {
        val out = InferenceOutput(68.2f, 53.0f, 0.09f, 0.05f, 68.2f, GateReason.NONE, 8, 4, 142, 51.4, "v5-w4a32-8k")
        val conclusion = ConclusionRuleEngine.evaluate(out)
        composeRule.setContent {
            ZhiweiTheme {
                ResultScreen(
                    output = out,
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
            }
        }
        composeRule.onNodeWithText("好感度结果").assertIsDisplayed()
        composeRule.onNodeWithText("克制用心型").assertIsDisplayed()
        composeRule.onNodeWithText("归档到「林夏」").assertIsDisplayed()
        composeRule.onNodeWithText(ConclusionRuleEngine.BOUNDARY_DISCLAIMER).assertIsDisplayed()
        saveRootRender("render_03_result_positive.png")
    }

    @Test
    fun render03bResultWarmClosingExpandedAndLargeFont() {
        val out = InferenceOutput(30.8f, 73.6f, 0.724f, 0.081f, 54.0f, GateReason.CLOSING, 6, 3, 142, 61.0, "v5-w4a32-8k")
        val conclusion = ConclusionRuleEngine.evaluate(out)
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 1.25f)) {
                ZhiweiTheme {
                    ResultScreen(
                        output = out,
                        conclusion = conclusion,
                        suggestedContactName = "周明远",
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
        composeRule.onNodeWithText("客套收尾型").assertIsDisplayed()
        composeRule.onNodeWithText("已结合收尾下调").assertIsDisplayed()
        saveRootRender("render_03b_result_warm_closing_largefont.png")
    }

    @Test
    fun render03cArchiveSheetContent() {
        val sug = ContactMatchSuggestion("林夏", false, ContactMatchStrength.STRONG, sampleContact)
        composeRule.setContent {
            ZhiweiTheme {
                ArchiveToContactContent(
                    contacts = sampleSummaries,
                    suggestion = sug,
                    storageMode = StorageMode.METRICS_ONLY,
                    isFirstTimeArchiving = true,
                    onDismiss = {},
                    onOpenSettings = {},
                    onConfirmArchiveExisting = { _, _, _, _, _ -> },
                    onConfirmArchiveNewContact = { _, _, _, _, _, _ -> },
                )
            }
        }
        composeRule.onNodeWithText("归档到联系人档案").assertIsDisplayed()
        saveRootRender("render_03c_archive_sheet.png")
    }

    @Test
    fun render04ContactsAnd05DetailAnd06Settings() {
        composeRule.setContent {
            ZhiweiTheme {
                ContactsScreen(
                    contacts = sampleSummaries,
                    allRecords = sampleRecords,
                    storageMode = StorageMode.METRICS_ONLY,
                    onBack = {},
                    onOpenContactDetail = {},
                    onOpenRecordDetail = {},
                    onCreateContact = { _, _ -> },
                )
            }
        }
        composeRule.onNodeWithText("本机加密档案").assertIsDisplayed()
        saveRootRender("render_04_contacts.png")
    }

    @Test
    fun render05ContactDetailTrendScreen() {
        composeRule.setContent {
            ZhiweiTheme {
                ContactDetailScreen(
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
            }
        }
        composeRule.onNodeWithText("档案详情").assertIsDisplayed()
        composeRule.onNodeWithText("▶ 播放历程").assertIsDisplayed()
        saveRootRender("render_05_detail_trend.png")
    }

    @Test
    fun render05bSharePreviewAndStaticPngExport() {
        composeRule.setContent {
            ZhiweiTheme {
                TrendSharePreviewScreen(
                    contact = sampleContact,
                    recordsAscending = sampleRecords,
                    onBack = {},
                    onExportPngShare = { _, _ -> },
                )
            }
        }
        composeRule.onNodeWithText("某段关系的好感度趋势").assertIsDisplayed()
        saveRootRender("render_05b_share_preview.png")

        // Also test static PNG Canvas renderer
        val model = TrendShareModelBuilder.build(sampleContact, sampleRecords)
        val bmp = TrendSharePngRenderer.renderBitmap(model, hideRealName = true, useRelativeDays = true)
        assertTrue(bmp.width == 1080 && bmp.height == 1280)
        FileOutputStream(File(renderDir, "render_05b_exported_png.png")).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        bmp.recycle()
    }

    @Test
    fun render06SettingsPrivacyScreen() {
        composeRule.setContent {
            ZhiweiTheme {
                SettingsScreen(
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
            }
        }
        composeRule.onNodeWithText("本机离线推理 · 聊天内容永不上云").assertIsDisplayed()
        composeRule.onNodeWithText("好感度分析模型 · v5 W4A32").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("PP-OCRv6 tiny 离线识别（ONNX） · 临时图离页即删").performScrollTo().assertIsDisplayed()
        saveRootRender("render_06_settings.png")
        composeRule.onNodeWithText("项目仓库").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("检查更新").performScrollTo().assertIsDisplayed()
        saveRootRender("render_06_settings_about.png")
    }

    @Test
    fun render06bInAppUpdateDialogAvailableAndDownloading() {
        val sampleRelease = ReleaseUpdateInfo(
            tagName = "v1.0.4",
            versionName = "1.0.4",
            releaseTitle = "知微 v1.0.4",
            releaseNotes = "1. 优化应用内更新体验\n2. 提升深色模式 OCR 识别稳定度",
            publishedAt = "2026-12-23T08:00:00Z",
            apkAssetName = "zhiwei-v1.0.4.apk",
            apkSizeBytes = 43_800_000L,
            rawDownloadUrl = "${UpdateLinks.RELEASE_DOWNLOAD_PREFIX}v1.0.4/zhiwei-v1.0.4.apk",
            acceleratedDownloadUrl = UpdateLinks.buildAcceleratedUrl(
                "${UpdateLinks.RELEASE_DOWNLOAD_PREFIX}v1.0.4/zhiwei-v1.0.4.apk",
            ),
        )
        var state by mutableStateOf<AppUpdateUiState>(AppUpdateUiState.UpdateAvailable(sampleRelease))
        composeRule.setContent {
            ZhiweiTheme {
                InAppUpdateDialogContent(
                    updateState = state,
                    onRetryCheck = {},
                    onStartDownload = {},
                    onCancelDownload = {},
                    onInstallApk = {},
                    modifier = Modifier.padding(20.dp),
                )
            }
        }
        composeRule.onNodeWithText("立即下载并安装").assertIsDisplayed()
        composeRule.onNodeWithText("在浏览器打开 GitHub Releases").assertDoesNotExist()
        saveRootRender("render_06b_update_available.png")

        composeRule.runOnUiThread {
            state = AppUpdateUiState.Downloading(
                release = sampleRelease,
                downloadedBytes = 24_100_000L,
                totalBytes = 43_800_000L,
            )
        }
        composeRule.onNodeWithText("取消下载").assertIsDisplayed()
        saveRootRender("render_06c_update_downloading.png")
    }

    @Test
    fun render03dResultWithAiDraftEnabledAndResultGifButton() {
        val out = InferenceOutput(68.2f, 53.0f, 0.09f, 0.05f, 68.2f, GateReason.NONE, 8, 4, 142, 51.4, "v5-w4a32-8k")
        val conclusion = ConclusionRuleEngine.evaluate(out)
        val enabledCfg = AiDraftConfig(
            enabled = true,
            providerPreset = LlmProviderPreset.DEEPSEEK,
            baseUrl = LlmProviderPreset.DEEPSEEK.defaultBaseUrl,
            modelName = LlmProviderPreset.DEEPSEEK.defaultModel,
            hasApiKey = true,
        )
        composeRule.setContent {
            ZhiweiTheme {
                ResultScreen(
                    output = out,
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
                    aiDraftConfig = enabledCfg,
                    aiDraftStyle = ReplyDraftStyle.FOLLOW_STANCE,
                    aiDraftText = "刚开完会辛苦啦，先好好喘口气，晚上想吃什么我陪你挑一家轻松点的。",
                    onShareResultGif = {},
                )
            }
        }
        composeRule.onNodeWithText("AI 回复草稿").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("复制草稿").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("导出结果动图（GIF）并分享").performScrollTo().assertIsDisplayed()
        saveRootRender("render_03d_result_ai_draft.png")
    }

    @Test
    fun render03eResultDefaultOffHidesAiDraftCard() {
        val out = InferenceOutput(68.2f, 53.0f, 0.09f, 0.05f, 68.2f, GateReason.NONE, 8, 4, 142, 51.4, "v5-w4a32-8k")
        val conclusion = ConclusionRuleEngine.evaluate(out)
        composeRule.setContent {
            ZhiweiTheme {
                ResultScreen(
                    output = out,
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
                    aiDraftConfig = AiDraftConfig(), // default OFF
                    onShareResultGif = {},
                )
            }
        }
        composeRule.onNodeWithText("AI 回复草稿").assertDoesNotExist()
        composeRule.onNodeWithText("导出结果动图（GIF）并分享").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun render05cTrendSharePreviewGifMode() {
        composeRule.setContent {
            ZhiweiTheme {
                TrendSharePreviewScreen(
                    contact = sampleContact,
                    recordsAscending = sampleRecords,
                    onBack = {},
                    onExportPngShare = { _, _ -> },
                    onExportGifShare = { _, _ -> },
                    initialFormat = TrendShareFormat.GIF,
                )
            }
        }
        composeRule.onNodeWithText("导出并分享趋势动图（GIF）").assertIsDisplayed()
        saveRootRender("render_05c_share_preview_gif.png")
    }

    @Test
    fun render06dSettingsAiKeyConfigDialog() {
        composeRule.setContent {
            ZhiweiTheme {
                AiKeyConfigDialogContent(
                    preset = LlmProviderPreset.DEEPSEEK,
                    baseUrl = LlmProviderPreset.DEEPSEEK.defaultBaseUrl,
                    modelName = LlmProviderPreset.DEEPSEEK.defaultModel,
                    apiKeyInput = "",
                    hasExistingKey = true,
                    showKeyPlaintext = false,
                    onSelectPreset = {},
                    onBaseUrlChange = {},
                    onModelNameChange = {},
                    onApiKeyChange = {},
                    onToggleShowKey = {},
                    onClearSavedKey = {},
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        composeRule.onNodeWithText("DeepSeek").assertIsDisplayed()
        composeRule.onNodeWithText("清除已保存的 API Key").assertIsDisplayed()
        saveRootRender("render_06d_ai_key_dialog.png")
    }
}
