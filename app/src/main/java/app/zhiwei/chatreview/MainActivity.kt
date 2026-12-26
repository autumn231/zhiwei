package app.zhiwei.chatreview

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.zhiwei.chatreview.core.dialogue.DialogueParser
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.share.IncomingSharePayload
import app.zhiwei.chatreview.core.share.ShareIntentExtractor
import app.zhiwei.chatreview.feature.contacts.ContactDetailScreen
import app.zhiwei.chatreview.feature.contacts.ContactsScreen
import app.zhiwei.chatreview.feature.contacts.TrendSharePreviewScreen
import app.zhiwei.chatreview.feature.home.ImportScreen
import app.zhiwei.chatreview.feature.result.ArchiveToContactSheet
import app.zhiwei.chatreview.feature.result.ResultScreen
import app.zhiwei.chatreview.feature.review.ReviewScreen
import app.zhiwei.chatreview.feature.settings.AppUpdateManager
import app.zhiwei.chatreview.feature.settings.SettingsScreen
import app.zhiwei.chatreview.feature.settings.UpdateLinks
import app.zhiwei.chatreview.ui.components.ZhiweiBottomTab
import app.zhiwei.chatreview.ui.components.ZhiweiPageTransitionContainer
import app.zhiwei.chatreview.ui.components.ZhiweiTopLevelTabsHost
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import app.zhiwei.chatreview.ui.theme.ZhiweiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    private val viewModel: ZhiweiViewModel by viewModels()

    private var pendingExportCsv: Boolean = false
    private var pendingExportIncludeDialogue: Boolean = false
    private val isExportingShareGifState = mutableStateOf(false)

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importScreenshots(uris)
        }
    }

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        if (uri != null) {
            writeExportToUri(uri, pendingExportCsv, pendingExportIncludeDialogue)
        }
    }

    private val installPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.onInstallPermissionReturned(AppUpdateManager.canRequestPackageInstalls(this))
    }

    private val apkInstallerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        viewModel.onApkInstallerReturned(
            resultOk = result.resultCode == RESULT_OK,
            currentLastUpdateTimeMs = AppUpdateManager.readInstalledPackageLastUpdateTime(this),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        if (savedInstanceState == null) {
            handleShareIntent(intent)
        }

        setContent {
            ZhiweiTheme {
                ZhiweiAppHost(
                    viewModel = viewModel,
                    isExportingShareGif = isExportingShareGifState.value,
                    onPickScreenshots = ::launchScreenshotPicker,
                    onRequestExport = ::launchBackupExport,
                    onShareTrendPng = ::exportAndShareTrendPng,
                    onShareTrendGif = ::exportAndShareTrendGif,
                    onShareResultGif = ::exportAndShareResultGif,
                    onOpenExternalUrl = ::openExternalUrl,
                    onInstallApk = ::launchApkInstaller,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onHostResumedCheckInstalledUpdate(
            currentLastUpdateTimeMs = AppUpdateManager.readInstalledPackageLastUpdateTime(this),
        )
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        lifecycleScope.launch {
            val payload = withContext(Dispatchers.IO) {
                ShareIntentExtractor.extract(applicationContext, intent)
            }
            when (payload) {
                is IncomingSharePayload.Images -> viewModel.importScreenshots(payload.uris)
                is IncomingSharePayload.Text -> viewModel.importSharedText(
                    rawText = payload.text,
                    subject = payload.subject,
                    wasTruncated = payload.wasTruncated,
                    isFromWechatZip = payload.isFromWechatZip,
                    ignoredAttachmentCount = payload.ignoredAttachmentCount,
                )
                is IncomingSharePayload.Error -> viewModel.importShareError(payload.message)
                null -> Unit
            }
        }
    }

    private fun launchScreenshotPicker() {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    private fun launchBackupExport(isCsv: Boolean, includeDialogueText: Boolean) {
        pendingExportCsv = isCsv
        pendingExportIncludeDialogue = includeDialogueText
        val fileName = if (isCsv) "zhiwei_archive_export.csv" else "zhiwei_archive_export.json"
        createDocumentLauncher.launch(fileName)
    }

    private fun writeExportToUri(uri: Uri, isCsv: Boolean, includeDialogueText: Boolean) {
        lifecycleScope.launch {
            try {
                val payload = viewModel.generateExportPayload(isCsv, includeDialogueText)
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(payload.toByteArray(Charsets.UTF_8))
                        os.flush()
                    } ?: throw IllegalStateException("无法写入导出文件")
                }
                Toast.makeText(this@MainActivity, "备份文件已导出", Toast.LENGTH_SHORT).show()
            } catch (ex: Exception) {
                Toast.makeText(this@MainActivity, "导出失败：${ex.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun exportAndShareTrendPng(
        hideRealName: Boolean,
        useRelativeDays: Boolean,
    ) {
        val state = viewModel.uiState.value
        val contact = state.activeContact ?: return
        val records = state.activeContactRecordsAsc
        if (records.isEmpty()) return

        lifecycleScope.launch {
            try {
                val shareUri = viewModel.renderSharePngUri(contact, records, hideRealName, useRelativeDays)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    clipData = ClipData.newRawUri("zhiwei_trend_png", shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, "分享脱敏趋势长图"))
            } catch (ex: Exception) {
                Toast.makeText(this@MainActivity, "生成分享图失败：${ex.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun exportAndShareTrendGif(
        hideRealName: Boolean,
        useRelativeDays: Boolean,
    ) {
        if (isExportingShareGifState.value) return
        val state = viewModel.uiState.value
        val contact = state.activeContact ?: return
        val records = state.activeContactRecordsAsc
        if (records.isEmpty()) return

        lifecycleScope.launch {
            isExportingShareGifState.value = true
            try {
                val shareUri = viewModel.renderShareTrendGifUri(contact, records, hideRealName, useRelativeDays)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/gif"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    clipData = ClipData.newRawUri("zhiwei_trend_gif", shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, "分享脱敏趋势动图（GIF）"))
            } catch (ex: Exception) {
                Toast.makeText(this@MainActivity, "生成趋势动图失败：${ex.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isExportingShareGifState.value = false
            }
        }
    }

    private fun exportAndShareResultGif(
        output: InferenceOutput,
        conclusion: ReviewConclusion,
    ) {
        if (isExportingShareGifState.value) return
        lifecycleScope.launch {
            isExportingShareGifState.value = true
            try {
                val shareUri = viewModel.renderShareResultGifUri(output, conclusion)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/gif"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    clipData = ClipData.newRawUri("zhiwei_result_gif", shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, "分享好感度结果动图（GIF）"))
            } catch (ex: Exception) {
                Toast.makeText(this@MainActivity, "生成结果动图失败：${ex.message}", Toast.LENGTH_SHORT).show()
            } finally {
                isExportingShareGifState.value = false
            }
        }
    }

    private fun openExternalUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        } catch (ex: Exception) {
            Toast.makeText(this, "无法打开浏览器：${ex.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchApkInstaller(apkFile: File) {
        if (!apkFile.exists()) {
            Toast.makeText(this, "安装包已过期，请重新下载", Toast.LENGTH_SHORT).show()
            return
        }
        if (!AppUpdateManager.canRequestPackageInstalls(this)) {
            try {
                installPermissionLauncher.launch(AppUpdateManager.buildUnknownSourcesSettingsIntent(this))
            } catch (ex: Exception) {
                Toast.makeText(this, "无法打开安装权限设置：${ex.message}", Toast.LENGTH_LONG).show()
            }
            return
        }
        viewModel.markApkInstallLaunched(
            baselineLastUpdateTimeMs = AppUpdateManager.readInstalledPackageLastUpdateTime(this),
        )
        try {
            val installIntent = AppUpdateManager.buildInstallIntent(
                context = this,
                apkFile = apkFile,
                addNewTaskFlag = false,
            ).apply {
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }
            apkInstallerLauncher.launch(installIntent)
        } catch (_: Exception) {
            try {
                startActivity(AppUpdateManager.buildInstallIntent(this, apkFile, addNewTaskFlag = true))
            } catch (ex: Exception) {
                Toast.makeText(this, "无法拉起系统安装器：${ex.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

@Composable
private fun ZhiweiAppHost(
    viewModel: ZhiweiViewModel,
    isExportingShareGif: Boolean,
    onPickScreenshots: () -> Unit,
    onRequestExport: (isCsv: Boolean, includeDialogueText: Boolean) -> Unit,
    onShareTrendPng: (hideRealName: Boolean, useRelativeDays: Boolean) -> Unit,
    onShareTrendGif: (hideRealName: Boolean, useRelativeDays: Boolean) -> Unit,
    onShareResultGif: (InferenceOutput, ReviewConclusion) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onInstallApk: (File) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(uiState.pendingInstallApk) {
        val apk = uiState.pendingInstallApk ?: return@LaunchedEffect
        viewModel.consumePendingInstallApk()
        onInstallApk(apk)
    }

    // Keep last non-null result/contact snapshot so exit fade-out never flickers blank when state resets
    var lastRenderedResult by remember { mutableStateOf<Pair<InferenceOutput, ReviewConclusion>?>(null) }
    var lastRenderedContact by remember { mutableStateOf<ContactProfile?>(null) }
    var lastTopLevelTab by remember { mutableStateOf(ZhiweiBottomTab.INTERPRET) }
    LaunchedEffect(uiState.inferenceOutput, uiState.conclusion) {
        val o = uiState.inferenceOutput
        val c = uiState.conclusion
        if (o != null && c != null) {
            lastRenderedResult = o to c
        }
    }
    LaunchedEffect(uiState.activeContact) {
        uiState.activeContact?.let { lastRenderedContact = it }
    }
    LaunchedEffect(uiState.currentDestination) {
        uiState.currentDestination.toBottomTabOrNull()?.let { lastTopLevelTab = it }
    }

    BackHandler(enabled = uiState.backStack.size > 1) {
        viewModel.navigateBack()
    }

    val onSelectBottomTab: (ZhiweiBottomTab) -> Unit = { tab ->
        when (tab) {
            ZhiweiBottomTab.INTERPRET -> viewModel.selectBottomTab(ZhiweiDestination.Home)
            ZhiweiBottomTab.CONTACTS -> viewModel.selectBottomTab(ZhiweiDestination.Contacts)
            ZhiweiBottomTab.MINE -> viewModel.selectBottomTab(ZhiweiDestination.Settings)
        }
    }

    ZhiweiPageTransitionContainer(
        targetState = uiState.currentDestination,
        contentKey = { dest -> if (dest.toBottomTabOrNull() != null) "top_level_tabs" else dest },
        tabIndexOf = { dest -> dest.toBottomTabOrNull()?.ordinal },
        navigationDepthOf = { dest -> dest.navigationDepth() },
        label = "zhiweiDestinationTransition",
    ) { dest ->
        if (dest.toBottomTabOrNull() != null) {
            val activeTab = uiState.currentDestination.toBottomTabOrNull() ?: lastTopLevelTab
            ZhiweiTopLevelTabsHost(
                selectedTab = activeTab,
                onSelectTab = onSelectBottomTab,
            ) { tab ->
                when (tab) {
                    ZhiweiBottomTab.INTERPRET -> {
                        ImportScreen(
                            recentContacts = uiState.contacts.take(3),
                            totalContactCount = uiState.contacts.size,
                            modelStatus = uiState.modelStatus,
                            isOcrProcessing = uiState.isOcrProcessing,
                            errorBanner = uiState.errorBanner,
                            onDismissError = viewModel::dismissError,
                            onPickScreenshots = onPickScreenshots,
                            onSubmitPastedText = viewModel::importPastedText,
                            onOpenContacts = { viewModel.selectBottomTab(ZhiweiDestination.Contacts) },
                            onOpenContactDetail = { cid -> viewModel.navigateTo(ZhiweiDestination.ContactDetail(cid)) },
                            onOpenSettings = { viewModel.selectBottomTab(ZhiweiDestination.Settings) },
                            onSelectBottomTab = onSelectBottomTab,
                            showBottomBar = false,
                        )
                    }

                    ZhiweiBottomTab.CONTACTS -> {
                        ContactsScreen(
                            contacts = uiState.contacts,
                            allRecords = uiState.allRecords,
                            storageMode = uiState.settings.storageMode,
                            onBack = { viewModel.navigateBack() },
                            onOpenContactDetail = { cid -> viewModel.navigateTo(ZhiweiDestination.ContactDetail(cid)) },
                            onOpenRecordDetail = { rec -> viewModel.navigateTo(ZhiweiDestination.HistoryRecordDetail(rec)) },
                            onCreateContact = viewModel::createContactOnly,
                            proDataMode = uiState.settings.proDataMode,
                            onSelectBottomTab = onSelectBottomTab,
                            onDeleteContact = { cid, removeContact ->
                                if (removeContact) {
                                    viewModel.deleteContact(cid, navigateBackIfActive = false)
                                } else {
                                    viewModel.deleteContactRecordsOnly(cid)
                                }
                            },
                            onDeleteRecord = { rid -> viewModel.deleteRecord(rid) },
                            showBottomBar = false,
                        )
                    }

                    ZhiweiBottomTab.MINE -> {
                        SettingsScreen(
                            settings = uiState.settings,
                            modelStatus = uiState.modelStatus,
                            diagnosticOutput = uiState.diagnosticOutput,
                            isRunningDiagnostic = uiState.isRunningDiagnostic,
                            showUpdateDialog = uiState.showUpdateDialog,
                            updateState = uiState.updateState,
                            onBack = { viewModel.navigateBack() },
                            onChangeArchivePromptMode = viewModel::setArchivePromptMode,
                            onChangeStorageMode = viewModel::setStorageMode,
                            onRequestExportJson = { inc -> onRequestExport(false, inc) },
                            onRequestExportCsv = { inc -> onRequestExport(true, inc) },
                            onWipeAllData = viewModel::wipeAllData,
                            onRunOnDeviceDiagnostics = viewModel::runOnDeviceDiagnostics,
                            onOpenRepoUrl = { onOpenExternalUrl(UpdateLinks.REPO_URL) },
                            onOpenReleasesUrl = { onOpenExternalUrl(UpdateLinks.RELEASES_URL) },
                            onCheckForUpdate = viewModel::openUpdateDialogAndCheck,
                            onRetryCheckForUpdate = viewModel::checkForUpdates,
                            onStartUpdateDownload = viewModel::startUpdateDownload,
                            onCancelUpdateDownload = viewModel::cancelUpdateDownload,
                            onInstallUpdateApk = viewModel::requestInstallReadyApk,
                            onDismissUpdateDialog = viewModel::dismissUpdateDialog,
                            onSetProDataMode = viewModel::setProDataMode,
                            onSelectBottomTab = onSelectBottomTab,
                            aiDraftConfig = uiState.aiDraftConfig,
                            onSetAiDraftEnabled = viewModel::setAiDraftEnabled,
                            onSaveAiDraftConfig = viewModel::saveAiDraftProviderConfig,
                            onClearAiDraftApiKey = viewModel::clearAiDraftApiKey,
                            contacts = uiState.contacts,
                            totalRecordCount = uiState.allRecords.size,
                            onOpenContactsManagement = { viewModel.selectBottomTab(ZhiweiDestination.Contacts) },
                            onDeleteContactHistory = { cid, removeContact ->
                                if (removeContact) {
                                    viewModel.deleteContact(cid, navigateBackIfActive = false)
                                } else {
                                    viewModel.deleteContactRecordsOnly(cid)
                                }
                            },
                            showBottomBar = false,
                        )
                    }
                }
            }
        } else when (dest) {
            ZhiweiDestination.Home,
            ZhiweiDestination.Contacts,
            ZhiweiDestination.Settings,
            -> Unit

            ZhiweiDestination.Review -> {
                ReviewScreen(
                    turns = uiState.reviewTurns,
                    filteredItems = uiState.filteredOcrItems,
                    detectedHeaderTitle = uiState.detectedHeaderTitle,
                    isLikelyGroupChat = uiState.isLikelyGroupChat,
                    isAnalyzing = uiState.isAnalyzing,
                    onBack = { viewModel.navigateBack() },
                    onReset = viewModel::resetReviewTurns,
                    onFlipAllSpeakers = viewModel::flipAllSpeakers,
                    onSetTurnSpeaker = viewModel::setTurnSpeaker,
                    onEditTurnText = viewModel::editTurnText,
                    onMergeWithPrevious = viewModel::mergeTurnWithPrevious,
                    onSplitTurn = viewModel::splitTurn,
                    onDeleteTurn = viewModel::deleteTurn,
                    onAddTurn = viewModel::addTurn,
                    onRestoreFilteredItem = viewModel::restoreFilteredItem,
                    onStartAnalysis = viewModel::startAnalysis,
                    rawSharedText = uiState.rawSharedText,
                    shareParseConfidence = uiState.shareParseConfidence,
                    shareParseSummary = uiState.shareParseSummary,
                    shareFallbackReason = uiState.shareFallbackReason,
                    pendingSpeakerCandidates = uiState.pendingSpeakerCandidates,
                    showRawShareTextEditor = uiState.showRawShareTextEditor,
                    onAssignSelfSpeaker = viewModel::assignSelfSpeaker,
                    onAssignSingleSpeakerAsOther = viewModel::assignSingleSpeakerAsOther,
                    onToggleRawShareTextEditor = viewModel::toggleRawShareTextEditor,
                    onReparseRawSharedText = viewModel::reparseRawSharedText,
                )
            }

            ZhiweiDestination.Result -> {
                val output = uiState.inferenceOutput ?: lastRenderedResult?.first
                val conclusion = uiState.conclusion ?: lastRenderedResult?.second
                if (output != null && conclusion != null) {
                    val suggestion = remember(
                        uiState.detectedHeaderTitle,
                        uiState.isLikelyGroupChat,
                        uiState.contacts,
                    ) {
                        viewModel.computeContactSuggestion()
                    }
                    val suggestedButtonName = suggestion.matchedContact?.displayName
                        ?: suggestion.detectedTitle?.takeIf { !suggestion.isLikelyGroupChat }

                    ResultScreen(
                        output = output,
                        conclusion = conclusion,
                        suggestedContactName = suggestedButtonName,
                        isHistorySnapshot = false,
                        isAlreadyArchived = uiState.isCurrentResultArchived,
                        archivedToastText = uiState.archivedToastText,
                        onBack = { viewModel.navigateBack() },
                        onEditDialogue = { viewModel.navigateBack() },
                        onOpenArchiveSheet = { viewModel.setArchiveSheetVisible(true) },
                        onOpenArchivedTrend = uiState.archivedContactId?.let { cid ->
                            { viewModel.navigateTo(ZhiweiDestination.ContactDetail(cid)) }
                        },
                        onStartNewReview = viewModel::returnHomeFresh,
                        proDataMode = uiState.settings.proDataMode,
                        aiDraftConfig = uiState.aiDraftConfig,
                        aiDraftStyle = uiState.aiDraftStyle,
                        aiDraftText = uiState.aiDraftText,
                        isGeneratingAiDraft = uiState.isGeneratingAiDraft,
                        aiDraftError = uiState.aiDraftError,
                        onSelectAiDraftStyle = viewModel::setAiDraftStyle,
                        onGenerateAiDraft = viewModel::generateAiReplyDraft,
                        onEditAiDraftText = viewModel::updateAiDraftText,
                        onOpenAiSettings = { viewModel.selectBottomTab(ZhiweiDestination.Settings) },
                        isExportingResultGif = isExportingShareGif,
                        onShareResultGif = { onShareResultGif(output, conclusion) },
                    )
                }
            }

            is ZhiweiDestination.ContactDetail -> {
                val contact = uiState.activeContact
                    ?: uiState.contacts.firstOrNull { it.contact.id == dest.contactId }?.contact
                    ?: lastRenderedContact?.takeIf { it.id == dest.contactId }
                if (contact != null) {
                    ContactDetailScreen(
                        contact = contact,
                        recordsAscending = uiState.activeContactRecordsAsc,
                        allContacts = uiState.contacts,
                        storageMode = uiState.settings.storageMode,
                        onBack = { viewModel.navigateBack() },
                        onOpenSharePreview = { viewModel.navigateTo(ZhiweiDestination.TrendSharePreview(contact.id)) },
                        onOpenRecordDetail = { rec -> viewModel.navigateTo(ZhiweiDestination.HistoryRecordDetail(rec)) },
                        onUpdateContact = { n, t, a, note ->
                            viewModel.updateActiveContact(contact.id, n, t, a, note)
                        },
                        onDeleteContact = { viewModel.deleteActiveContact(contact.id) },
                        onClearContactRecords = { viewModel.deleteContactRecordsOnly(contact.id) },
                        onDeleteRecord = { rid -> viewModel.deleteRecord(rid, contact.id) },
                        onReassignRecord = { rid, targetCid, ts, memo ->
                            viewModel.reassignRecord(rid, contact.id, targetCid, ts, memo)
                        },
                        proDataMode = uiState.settings.proDataMode,
                        onSelectBottomTab = onSelectBottomTab,
                    )
                }
            }

            is ZhiweiDestination.TrendSharePreview -> {
                val contact = uiState.activeContact
                    ?: uiState.contacts.firstOrNull { it.contact.id == dest.contactId }?.contact
                    ?: lastRenderedContact?.takeIf { it.id == dest.contactId }
                if (contact != null) {
                    TrendSharePreviewScreen(
                        contact = contact,
                        recordsAscending = uiState.activeContactRecordsAsc,
                        onBack = { viewModel.navigateBack() },
                        onExportPngShare = onShareTrendPng,
                        onExportGifShare = onShareTrendGif,
                        isExportingGif = isExportingShareGif,
                    )
                }
            }

            is ZhiweiDestination.HistoryRecordDetail -> {
                val output = remember(dest.record) { viewModel.recordToInferenceOutput(dest.record) }
                val restoredTurns = remember(dest.record.dialogueTurnsJson) {
                    DialogueParser.fromJson(dest.record.dialogueTurnsJson)
                }
                val conclusion = remember(output, restoredTurns) {
                    ConclusionRuleEngine.evaluate(output, restoredTurns)
                }
                ResultScreen(
                    output = output,
                    conclusion = conclusion,
                    suggestedContactName = null,
                    isHistorySnapshot = true,
                    isAlreadyArchived = true,
                    archivedToastText = null,
                    onBack = { viewModel.navigateBack() },
                    onEditDialogue = {},
                    onOpenArchiveSheet = {},
                    onOpenArchivedTrend = null,
                    onStartNewReview = {},
                    proDataMode = uiState.settings.proDataMode,
                    isExportingResultGif = isExportingShareGif,
                    onShareResultGif = { onShareResultGif(output, conclusion) },
                    onDeleteHistoryRecord = { viewModel.deleteRecord(dest.record.id, dest.record.contactId) },
                )
            }
        }
    }

    if (uiState.currentDestination == ZhiweiDestination.Result && uiState.showArchiveSheet) {
        val suggestion = remember(
            uiState.detectedHeaderTitle,
            uiState.isLikelyGroupChat,
            uiState.contacts,
        ) {
            viewModel.computeContactSuggestion()
        }
        ArchiveToContactSheet(
            contacts = uiState.contacts,
            suggestion = suggestion,
            storageMode = uiState.settings.storageMode,
            isFirstTimeArchiving = !uiState.settings.hasAcknowledgedArchivePrivacy,
            onDismiss = { viewModel.setArchiveSheetVisible(false) },
            onOpenSettings = {
                viewModel.setArchiveSheetVisible(false)
                viewModel.navigateTo(ZhiweiDestination.Settings)
            },
            onConfirmArchiveExisting = viewModel::confirmArchiveToExisting,
            onConfirmArchiveNewContact = viewModel::confirmArchiveToNewContact,
        )
    }

    // One-time alias offer dialog when user manually archives an OCR-detected new remark under an existing contact
    val aliasOffer = uiState.aliasOfferPrompt
    if (aliasOffer != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissAliasOffer,
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("关联曾用备注名？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将「${aliasOffer.detectedAlias}」记为「${aliasOffer.contactName}」的曾用备注，下次截到该顶栏时即可自动匹配？",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZhiweiPalette.WarmGraphite,
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::acceptAliasOffer,
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("记住别名")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissAliasOffer) {
                    Text("不用了", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }
}

private fun ZhiweiDestination.toBottomTabOrNull(): ZhiweiBottomTab? = when (this) {
    ZhiweiDestination.Home -> ZhiweiBottomTab.INTERPRET
    ZhiweiDestination.Contacts -> ZhiweiBottomTab.CONTACTS
    ZhiweiDestination.Settings -> ZhiweiBottomTab.MINE
    else -> null
}

private fun ZhiweiDestination.navigationDepth(): Int = when (this) {
    ZhiweiDestination.Home,
    ZhiweiDestination.Contacts,
    ZhiweiDestination.Settings,
    -> 0
    ZhiweiDestination.Review,
    is ZhiweiDestination.ContactDetail,
    is ZhiweiDestination.HistoryRecordDetail,
    -> 1
    ZhiweiDestination.Result,
    is ZhiweiDestination.TrendSharePreview,
    -> 2
}
