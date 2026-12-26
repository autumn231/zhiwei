package app.zhiwei.chatreview

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.zhiwei.chatreview.core.aidraft.AiDraftConfig
import app.zhiwei.chatreview.core.aidraft.AiDraftConfigStore
import app.zhiwei.chatreview.core.aidraft.AiDraftResult
import app.zhiwei.chatreview.core.aidraft.AiReplyDraftClient
import app.zhiwei.chatreview.core.aidraft.EncryptedAiDraftConfigStore
import app.zhiwei.chatreview.core.aidraft.LlmProviderPreset
import app.zhiwei.chatreview.core.aidraft.ReplyDraftStyle
import app.zhiwei.chatreview.core.dialogue.DialogueParser
import app.zhiwei.chatreview.core.inference.InferenceEngine
import app.zhiwei.chatreview.core.inference.OnnxInferenceEngine
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ArchivePromptMode
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.FilteredOcrItem
import app.zhiwei.chatreview.core.model.GateReason
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ModelAssetStatus
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.model.StorageMode
import app.zhiwei.chatreview.core.ocr.ContactMatchSuggestion
import app.zhiwei.chatreview.core.ocr.ContactMatcher
import app.zhiwei.chatreview.core.ocr.WechatOcrPipeline
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.share.ResultShareGifRenderer
import app.zhiwei.chatreview.core.share.ShareParseConfidence
import app.zhiwei.chatreview.core.share.TrendShareGifRenderer
import app.zhiwei.chatreview.core.share.TrendShareModelBuilder
import app.zhiwei.chatreview.core.share.TrendSharePngRenderer
import app.zhiwei.chatreview.core.share.WechatShareTextParser
import app.zhiwei.chatreview.core.storage.ArchiveRepository
import app.zhiwei.chatreview.core.storage.SettingsStore
import app.zhiwei.chatreview.core.storage.SharedPrefsSettingsStore
import app.zhiwei.chatreview.core.storage.SqlCipherArchiveRepository
import app.zhiwei.chatreview.core.storage.UserSettings
import app.zhiwei.chatreview.feature.settings.ApkDownloadResult
import app.zhiwei.chatreview.feature.settings.AppUpdateManager
import app.zhiwei.chatreview.feature.settings.AppUpdateUiState
import app.zhiwei.chatreview.feature.settings.ReleaseUpdateInfo
import app.zhiwei.chatreview.feature.settings.UpdateCheckResult
import app.zhiwei.chatreview.feature.settings.UpdateVersionParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

sealed interface ZhiweiDestination {
    data object Home : ZhiweiDestination
    data object Review : ZhiweiDestination
    data object Result : ZhiweiDestination
    data object Contacts : ZhiweiDestination
    data class ContactDetail(val contactId: String) : ZhiweiDestination
    data class TrendSharePreview(val contactId: String) : ZhiweiDestination
    data class HistoryRecordDetail(val record: AnalysisRecord) : ZhiweiDestination
    data object Settings : ZhiweiDestination
}

data class AliasOfferPrompt(
    val contactId: String,
    val contactName: String,
    val detectedAlias: String,
)

data class ZhiweiUiState(
    val backStack: List<ZhiweiDestination> = listOf(ZhiweiDestination.Home),
    val modelStatus: ModelAssetStatus? = null,
    val settings: UserSettings = UserSettings(),
    val contacts: List<ContactSummary> = emptyList(),
    val allRecords: List<AnalysisRecord> = emptyList(),
    val isOcrProcessing: Boolean = false,
    val isAnalyzing: Boolean = false,
    val errorBanner: String? = null,

    // Active review session (ephemeral in memory; never persisted unless user taps Archive)
    val reviewTurns: List<DialogueTurn> = emptyList(),
    val initialReviewTurns: List<DialogueTurn> = emptyList(),
    val filteredOcrItems: List<FilteredOcrItem> = emptyList(),
    val detectedHeaderTitle: String? = null,
    val isLikelyGroupChat: Boolean = false,
    val rawSharedText: String? = null,
    val shareParseConfidence: ShareParseConfidence? = null,
    val shareParseSummary: String? = null,
    val shareFallbackReason: String? = null,
    val pendingSpeakerCandidates: List<String> = emptyList(),
    val initialPendingSpeakerCandidates: List<String> = emptyList(),
    val showRawShareTextEditor: Boolean = false,

    // Active result
    val inferenceOutput: InferenceOutput? = null,
    val conclusion: ReviewConclusion? = null,
    val showArchiveSheet: Boolean = false,
    val isCurrentResultArchived: Boolean = false,
    val archivedContactId: String? = null,
    val archivedToastText: String? = null,
    val aliasOfferPrompt: AliasOfferPrompt? = null,

    // Optional BYOK AI reply draft (default OFF, zero impact without key)
    val aiDraftConfig: AiDraftConfig = AiDraftConfig(),
    val aiDraftStyle: ReplyDraftStyle = ReplyDraftStyle.FOLLOW_STANCE,
    val aiDraftText: String = "",
    val isGeneratingAiDraft: Boolean = false,
    val aiDraftError: String? = null,

    // Active contact detail cache
    val activeContact: ContactProfile? = null,
    val activeContactRecordsAsc: List<AnalysisRecord> = emptyList(),

    // Diagnostics (folded inside Settings -> About)
    val diagnosticOutput: String? = null,
    val isRunningDiagnostic: Boolean = false,

    // In-app manual update (never auto-triggered)
    val showUpdateDialog: Boolean = false,
    val updateState: AppUpdateUiState = AppUpdateUiState.Idle,
    val pendingInstallApk: File? = null,
) {
    val currentDestination: ZhiweiDestination
        get() = backStack.lastOrNull() ?: ZhiweiDestination.Home
}

class ZhiweiViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "ZhiweiApp"
    }

    private val ocrPipeline = WechatOcrPipeline(application)
    private val settingsStore: SettingsStore = SharedPrefsSettingsStore(application)
    private val aiDraftConfigStore: AiDraftConfigStore = EncryptedAiDraftConfigStore(application)
    private val aiDraftClient = AiReplyDraftClient()
    private val archiveRepo: ArchiveRepository = SqlCipherArchiveRepository(application)
    private val appUpdateManager = AppUpdateManager.createDefault(application)
    private var updateJob: Job? = null
    private var aiDraftJob: Job? = null
    private var installLaunchBaselineLastUpdateTimeMs: Long? = null
    private var awaitingApkInstallReturn: Boolean = false

    @Volatile
    private var engine: InferenceEngine? = null

    private val _uiState = MutableStateFlow(
        ZhiweiUiState(
            settings = settingsStore.settings.value,
            aiDraftConfig = aiDraftConfigStore.config.value,
        ),
    )
    val uiState: StateFlow<ZhiweiUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            ocrPipeline.cleanupAllImportCache()
            appUpdateManager.cleanupStaleApks()
        }
        observeStores()
        initModelAsync()
        viewModelScope.launch {
            runCatching { archiveRepo.refresh() }
                .onFailure { Log.w(TAG, "Initial archive refresh skipped: ${it.javaClass.simpleName}") }
        }
    }

    private fun cleanupImportCacheAsync() {
        viewModelScope.launch(Dispatchers.IO) {
            ocrPipeline.cleanupAllImportCache()
        }
    }

    private fun observeStores() {
        viewModelScope.launch {
            settingsStore.settings.collect { s ->
                _uiState.update { it.copy(settings = s) }
            }
        }
        viewModelScope.launch {
            aiDraftConfigStore.config.collect { cfg ->
                _uiState.update { it.copy(aiDraftConfig = cfg) }
            }
        }
        viewModelScope.launch {
            archiveRepo.contacts.collect { list ->
                _uiState.update { it.copy(contacts = list) }
                val dest = _uiState.value.currentDestination
                if (dest is ZhiweiDestination.ContactDetail || dest is ZhiweiDestination.TrendSharePreview) {
                    val cid = when (dest) {
                        is ZhiweiDestination.ContactDetail -> dest.contactId
                        is ZhiweiDestination.TrendSharePreview -> dest.contactId
                        else -> null
                    }
                    if (cid != null) loadContactDetail(cid)
                }
            }
        }
        viewModelScope.launch {
            archiveRepo.allRecords.collect { recs ->
                _uiState.update { it.copy(allRecords = recs) }
            }
        }
    }

    private fun initModelAsync() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val created = OnnxInferenceEngine(getApplication())
                engine = created
                val status = created.assetStatus
                Log.i(
                    TAG,
                    String.format(
                        Locale.US,
                        "W4 ready init=%.1fms vocab=%d threads=%d sha=%s",
                        status.initMs,
                        status.vocabSize,
                        status.intraOpThreads,
                        status.sha256Prefix,
                    ),
                )
                _uiState.update { it.copy(modelStatus = status) }
            } catch (ex: Exception) {
                Log.e(TAG, "Model initialization failed: ${ex.javaClass.simpleName}")
                _uiState.update {
                    it.copy(
                        modelStatus = ModelAssetStatus(
                            version = "v5-w4a32-8k",
                            modelFileName = OnnxInferenceEngine.MODEL_ASSET,
                            modelSizeBytes = 0L,
                            vocabSize = 0,
                            sha256Prefix = "",
                            isReady = false,
                            initMs = 0.0,
                            intraOpThreads = 0,
                            errorMessage = ex.message ?: "模型资产未就绪",
                        ),
                    )
                }
            }
        }
    }

    fun selectBottomTab(dest: ZhiweiDestination) {
        if (dest == ZhiweiDestination.Home) {
            cleanupImportCacheAsync()
            _uiState.update { it.copy(backStack = listOf(ZhiweiDestination.Home), showArchiveSheet = false) }
        } else {
            _uiState.update { state ->
                if (state.currentDestination == dest) state
                else state.copy(backStack = listOf(ZhiweiDestination.Home, dest), showArchiveSheet = false)
            }
        }
    }

    fun navigateTo(dest: ZhiweiDestination) {
        if (dest is ZhiweiDestination.ContactDetail) {
            loadContactDetail(dest.contactId)
        } else if (dest is ZhiweiDestination.TrendSharePreview) {
            loadContactDetail(dest.contactId)
        }
        _uiState.update { state ->
            if (state.currentDestination == dest) state
            else state.copy(backStack = state.backStack + dest)
        }
    }

    fun navigateBack(): Boolean {
        val currentStack = _uiState.value.backStack
        if (currentStack.size <= 1) return false
        val popped = currentStack.dropLast(1)
        if (popped.last() == ZhiweiDestination.Home) {
            cleanupImportCacheAsync()
        }
        _uiState.update { it.copy(backStack = popped, showArchiveSheet = false) }
        return true
    }

    fun returnHomeFresh() {
        aiDraftJob?.cancel()
        cleanupImportCacheAsync()
        _uiState.update {
            it.copy(
                backStack = listOf(ZhiweiDestination.Home),
                reviewTurns = emptyList(),
                initialReviewTurns = emptyList(),
                filteredOcrItems = emptyList(),
                detectedHeaderTitle = null,
                isLikelyGroupChat = false,
                rawSharedText = null,
                shareParseConfidence = null,
                shareParseSummary = null,
                shareFallbackReason = null,
                pendingSpeakerCandidates = emptyList(),
                initialPendingSpeakerCandidates = emptyList(),
                showRawShareTextEditor = false,
                inferenceOutput = null,
                conclusion = null,
                showArchiveSheet = false,
                isCurrentResultArchived = false,
                archivedContactId = null,
                archivedToastText = null,
                aiDraftText = "",
                isGeneratingAiDraft = false,
                aiDraftError = null,
            )
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorBanner = null) }
    }

    fun importScreenshots(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isOcrProcessing = true, errorBanner = null) }
            try {
                val seg = ocrPipeline.recognizeUris(uris)
                if (seg.turns.isEmpty() && seg.filteredItems.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isOcrProcessing = false,
                            errorBanner = "未在截图中识别到聊天文字，请确认选择清晰竖屏聊天截图或尝试直接粘贴文本。",
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isOcrProcessing = false,
                        reviewTurns = seg.turns,
                        initialReviewTurns = seg.turns,
                        filteredOcrItems = seg.filteredItems,
                        detectedHeaderTitle = seg.detectedHeaderTitle,
                        isLikelyGroupChat = seg.isLikelyGroupChat,
                        rawSharedText = null,
                        shareParseConfidence = null,
                        shareParseSummary = null,
                        shareFallbackReason = null,
                        pendingSpeakerCandidates = emptyList(),
                        initialPendingSpeakerCandidates = emptyList(),
                        showRawShareTextEditor = false,
                        isCurrentResultArchived = false,
                        archivedContactId = null,
                        archivedToastText = null,
                        backStack = listOf(ZhiweiDestination.Home, ZhiweiDestination.Review),
                    )
                }
            } catch (ex: Exception) {
                Log.w(TAG, "OCR failed: ${ex.javaClass.simpleName}")
                _uiState.update {
                    it.copy(
                        isOcrProcessing = false,
                        errorBanner = "图片识别失败：请确认选择常见 PNG/JPEG 截图后重试。",
                    )
                }
            }
        }
    }

    fun importPastedText(raw: String) {
        importSharedText(rawText = raw, subject = null, wasTruncated = false)
    }

    fun importSharedText(
        rawText: String,
        subject: String? = null,
        wasTruncated: Boolean = false,
        isFromWechatZip: Boolean = false,
        ignoredAttachmentCount: Int = 0,
    ) {
        val parsed = WechatShareTextParser.parse(rawText = rawText, subject = subject)
        if (parsed.turns.isEmpty()) {
            _uiState.update {
                it.copy(
                    errorBanner = parsed.fallbackReason ?: "未解析出有效对话内容，请输入至少一条消息。",
                )
            }
            return
        }
        val notes = mutableListOf<String>()
        if (isFromWechatZip && ignoredAttachmentCount > 0) {
            notes.add("已忽略 $ignoredAttachmentCount 个附件")
        }
        if (wasTruncated) {
            notes.add("内容较长，已安全截取前段")
        }
        val summaryWithNote = if (notes.isNotEmpty()) {
            "${parsed.parseSummary}（${notes.joinToString("，")}）"
        } else {
            parsed.parseSummary
        }
        _uiState.update {
            it.copy(
                errorBanner = null,
                reviewTurns = parsed.turns,
                initialReviewTurns = parsed.turns,
                filteredOcrItems = parsed.filteredItems,
                detectedHeaderTitle = parsed.detectedHeaderTitle,
                isLikelyGroupChat = parsed.isLikelyGroupChat,
                rawSharedText = parsed.rawText,
                shareParseConfidence = parsed.confidence,
                shareParseSummary = summaryWithNote,
                shareFallbackReason = parsed.fallbackReason,
                pendingSpeakerCandidates = parsed.detectedSpeakers,
                initialPendingSpeakerCandidates = parsed.detectedSpeakers,
                showRawShareTextEditor = parsed.confidence == ShareParseConfidence.DEGRADED,
                isCurrentResultArchived = false,
                archivedContactId = null,
                archivedToastText = null,
                backStack = listOf(ZhiweiDestination.Home, ZhiweiDestination.Review),
            )
        }
    }

    fun importShareError(message: String) {
        _uiState.update { it.copy(errorBanner = message) }
    }

    fun assignSelfSpeaker(speakerName: String) {
        _uiState.update { state ->
            val (updatedTurns, inferredHeader) = WechatShareTextParser.assignSelfSpeaker(
                turns = state.reviewTurns,
                selfSpeakerName = speakerName,
                currentHeaderTitle = state.detectedHeaderTitle,
                isLikelyGroupChat = state.isLikelyGroupChat,
            )
            val remainingUnconfirmed = updatedTurns.count { it.needsConfirmation || it.speaker == Speaker.UNKNOWN }
            val nextConfidence = if (remainingUnconfirmed == 0) {
                ShareParseConfidence.HIGH
            } else {
                ShareParseConfidence.AMBIGUOUS
            }
            val nextSummary = if (remainingUnconfirmed == 0) {
                "已将「$speakerName」设为我，共 ${updatedTurns.size} 条气泡"
            } else {
                "已将「$speakerName」设为我，还有 $remainingUnconfirmed 条待确认"
            }
            state.copy(
                reviewTurns = updatedTurns,
                detectedHeaderTitle = inferredHeader,
                pendingSpeakerCandidates = emptyList(),
                shareParseConfidence = nextConfidence,
                shareParseSummary = nextSummary,
            )
        }
    }

    fun assignSingleSpeakerAsOther(speakerName: String) {
        _uiState.update { state ->
            val updatedTurns = state.reviewTurns.map { turn ->
                if (turn.sourceSpeakerName == speakerName) {
                    turn.copy(
                        speaker = Speaker.OTHER,
                        needsConfirmation = false,
                        confirmationHint = null,
                    )
                } else {
                    turn
                }
            }
            val inferredHeader = if (state.detectedHeaderTitle.isNullOrBlank() && !state.isLikelyGroupChat) {
                speakerName
            } else {
                state.detectedHeaderTitle
            }
            val remainingUnconfirmed = updatedTurns.count { it.needsConfirmation || it.speaker == Speaker.UNKNOWN }
            state.copy(
                reviewTurns = updatedTurns,
                detectedHeaderTitle = inferredHeader,
                pendingSpeakerCandidates = emptyList(),
                shareParseConfidence = if (remainingUnconfirmed == 0) ShareParseConfidence.HIGH else ShareParseConfidence.AMBIGUOUS,
                shareParseSummary = "已将「$speakerName」设为对方，共 ${updatedTurns.size} 条气泡",
            )
        }
    }

    fun toggleRawShareTextEditor(visible: Boolean) {
        _uiState.update { it.copy(showRawShareTextEditor = visible) }
    }

    fun reparseRawSharedText(editedText: String) {
        val parsed = WechatShareTextParser.parse(rawText = editedText)
        if (parsed.turns.isEmpty()) {
            _uiState.update {
                it.copy(
                    rawSharedText = editedText,
                    shareFallbackReason = "未解析出有效对话内容，请检查文本后重试。",
                    showRawShareTextEditor = true,
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                reviewTurns = parsed.turns,
                filteredOcrItems = parsed.filteredItems,
                detectedHeaderTitle = parsed.detectedHeaderTitle ?: it.detectedHeaderTitle,
                isLikelyGroupChat = parsed.isLikelyGroupChat,
                rawSharedText = parsed.rawText,
                shareParseConfidence = parsed.confidence,
                shareParseSummary = parsed.parseSummary,
                shareFallbackReason = parsed.fallbackReason,
                pendingSpeakerCandidates = parsed.detectedSpeakers,
                showRawShareTextEditor = parsed.confidence == ShareParseConfidence.DEGRADED,
            )
        }
    }

    fun resetReviewTurns() {
        _uiState.update {
            it.copy(
                reviewTurns = it.initialReviewTurns,
                pendingSpeakerCandidates = it.initialPendingSpeakerCandidates,
            )
        }
    }

    fun flipAllSpeakers() {
        _uiState.update { state ->
            state.copy(
                reviewTurns = state.reviewTurns.map { turn ->
                    if (turn.speaker == Speaker.UNKNOWN) turn
                    else turn.copy(speaker = turn.speaker.toggled())
                },
            )
        }
    }

    fun setTurnSpeaker(turnId: String, speaker: Speaker) {
        _uiState.update { state ->
            state.copy(
                reviewTurns = state.reviewTurns.map { turn ->
                    if (turn.id == turnId) {
                        turn.copy(speaker = speaker, needsConfirmation = false, confirmationHint = null)
                    } else {
                        turn
                    }
                },
            )
        }
    }

    fun editTurnText(turnId: String, newText: String) {
        _uiState.update { state ->
            state.copy(
                reviewTurns = state.reviewTurns.map { turn ->
                    if (turn.id == turnId) {
                        turn.copy(text = newText, isImagePlaceholder = newText == "[图片]")
                    } else {
                        turn
                    }
                },
            )
        }
    }

    fun mergeTurnWithPrevious(turnId: String) {
        _uiState.update { state ->
            val list = state.reviewTurns.toMutableList()
            val idx = list.indexOfFirst { it.id == turnId }
            if (idx <= 0) return@update state
            val prev = list[idx - 1]
            val cur = list[idx]
            list[idx - 1] = prev.copy(
                text = prev.text.trimEnd() + " " + cur.text.trimStart(),
                isImagePlaceholder = false,
            )
            list.removeAt(idx)
            state.copy(reviewTurns = list)
        }
    }

    fun splitTurn(turnId: String, firstPart: String, secondPart: String) {
        _uiState.update { state ->
            val list = state.reviewTurns.toMutableList()
            val idx = list.indexOfFirst { it.id == turnId }
            if (idx < 0) return@update state
            val orig = list[idx]
            list[idx] = orig.copy(text = firstPart)
            list.add(
                idx + 1,
                orig.copy(id = UUID.randomUUID().toString(), text = secondPart),
            )
            state.copy(reviewTurns = list)
        }
    }

    fun deleteTurn(turnId: String) {
        _uiState.update { state ->
            state.copy(reviewTurns = state.reviewTurns.filterNot { it.id == turnId })
        }
    }

    fun addTurn(speaker: Speaker, text: String) {
        _uiState.update { state ->
            state.copy(
                reviewTurns = state.reviewTurns + DialogueTurn(
                    id = UUID.randomUUID().toString(),
                    speaker = speaker,
                    text = text,
                ),
            )
        }
    }

    fun restoreFilteredItem(itemId: String) {
        _uiState.update { state ->
            val target = state.filteredOcrItems.firstOrNull { it.id == itemId } ?: return@update state
            state.copy(
                filteredOcrItems = state.filteredOcrItems.filterNot { it.id == itemId },
                reviewTurns = state.reviewTurns + DialogueTurn(
                    id = UUID.randomUUID().toString(),
                    speaker = target.suggestedSpeaker,
                    text = target.text,
                    imagePageIndex = target.imagePageIndex,
                ),
            )
        }
    }

    fun startAnalysis() {
        val turns = _uiState.value.reviewTurns
        if (turns.isEmpty()) return

        aiDraftJob?.cancel()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    errorBanner = null,
                    aiDraftText = "",
                    isGeneratingAiDraft = false,
                    aiDraftError = null,
                )
            }
            try {
                val activeEngine = withContext(Dispatchers.IO) {
                    engine ?: OnnxInferenceEngine(getApplication()).also { engine = it }
                }
                val output = withContext(Dispatchers.Default) {
                    activeEngine.infer(turns)
                }
                val conclusion = ConclusionRuleEngine.evaluate(output, turns)
                val shouldAutoPrompt = _uiState.value.settings.archivePromptMode == ArchivePromptMode.PROMPT_AFTER_ANALYSIS
                _uiState.update { state ->
                    state.copy(
                        isAnalyzing = false,
                        modelStatus = activeEngine.assetStatus,
                        inferenceOutput = output,
                        conclusion = conclusion,
                        showArchiveSheet = shouldAutoPrompt,
                        isCurrentResultArchived = false,
                        archivedContactId = null,
                        archivedToastText = null,
                        backStack = state.backStack.filterNot { it == ZhiweiDestination.Result } + ZhiweiDestination.Result,
                    )
                }
            } catch (ex: Exception) {
                Log.e(TAG, "Inference failed: ${ex.javaClass.simpleName}")
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorBanner = "本地推理失败：${ex.message ?: "请检查端侧模型状态"}",
                    )
                }
            }
        }
    }

    fun computeContactSuggestion(): ContactMatchSuggestion {
        val state = _uiState.value
        return ContactMatcher.match(
            detectedTitle = state.detectedHeaderTitle,
            isLikelyGroupChat = state.isLikelyGroupChat,
            contacts = state.contacts.map { it.contact },
        )
    }

    fun setArchiveSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showArchiveSheet = visible) }
    }

    fun confirmArchiveToExisting(
        contactId: String,
        happenedAtMs: Long,
        memo: String?,
        saveTextL2: Boolean,
        rememberAlias: String?,
    ) {
        val state = _uiState.value
        val output = state.inferenceOutput ?: return
        val conclusion = state.conclusion ?: return

        viewModelScope.launch {
            if (!state.settings.hasAcknowledgedArchivePrivacy) {
                settingsStore.markArchivePrivacyAcknowledged()
                settingsStore.setStorageMode(
                    if (saveTextL2) StorageMode.METRICS_AND_TEXT else StorageMode.METRICS_ONLY,
                )
            }
            val dialogueJson = if (saveTextL2) DialogueParser.toJson(state.reviewTurns) else null
            val record = AnalysisRecord(
                id = UUID.randomUUID().toString(),
                contactId = contactId,
                happenedAtMs = happenedAtMs,
                createdAtMs = System.currentTimeMillis(),
                engagementScore = output.engagementScore,
                warmthScore = output.warmthScore,
                closingProb = output.closingProb,
                sarcasmProb = output.sarcasmProb,
                gateApplied = output.gateApplied,
                patternId = conclusion.pattern,
                turnCount = output.turnCount,
                otherTurnCount = output.otherTurnCount,
                isShortDialogue = output.isShortDialogue,
                modelVersion = output.modelVersion,
                memo = memo,
                dialogueTurnsJson = dialogueJson,
            )
            archiveRepo.insertRecord(record)
            val contactName = state.contacts.firstOrNull { it.contact.id == contactId }?.contact?.displayName ?: "该联系人"
            _uiState.update {
                it.copy(
                    showArchiveSheet = false,
                    isCurrentResultArchived = true,
                    archivedContactId = contactId,
                    archivedToastText = "已加密归档至「$contactName」",
                    aliasOfferPrompt = if (!rememberAlias.isNullOrBlank()) {
                        AliasOfferPrompt(contactId, contactName, rememberAlias)
                    } else {
                        null
                    },
                )
            }
        }
    }

    fun confirmArchiveToNewContact(
        name: String,
        tag: RelationTag,
        isGroupChat: Boolean,
        happenedAtMs: Long,
        memo: String?,
        saveTextL2: Boolean,
    ) {
        val state = _uiState.value
        val output = state.inferenceOutput ?: return
        val conclusion = state.conclusion ?: return

        viewModelScope.launch {
            if (!state.settings.hasAcknowledgedArchivePrivacy) {
                settingsStore.markArchivePrivacyAcknowledged()
                settingsStore.setStorageMode(
                    if (saveTextL2) StorageMode.METRICS_AND_TEXT else StorageMode.METRICS_ONLY,
                )
            }
            val colorIndex = state.contacts.size.mod(8)
            val created = archiveRepo.createContact(
                displayName = name,
                relationTag = tag,
                avatarColorIndex = colorIndex,
                isGroupChat = isGroupChat,
            )
            val dialogueJson = if (saveTextL2) DialogueParser.toJson(state.reviewTurns) else null
            val record = AnalysisRecord(
                id = UUID.randomUUID().toString(),
                contactId = created.id,
                happenedAtMs = happenedAtMs,
                createdAtMs = System.currentTimeMillis(),
                engagementScore = output.engagementScore,
                warmthScore = output.warmthScore,
                closingProb = output.closingProb,
                sarcasmProb = output.sarcasmProb,
                gateApplied = output.gateApplied,
                patternId = conclusion.pattern,
                turnCount = output.turnCount,
                otherTurnCount = output.otherTurnCount,
                isShortDialogue = output.isShortDialogue,
                modelVersion = output.modelVersion,
                memo = memo,
                dialogueTurnsJson = dialogueJson,
            )
            archiveRepo.insertRecord(record)
            _uiState.update {
                it.copy(
                    showArchiveSheet = false,
                    isCurrentResultArchived = true,
                    archivedContactId = created.id,
                    archivedToastText = "已新建并归档至「${created.displayName}」",
                )
            }
        }
    }

    fun acceptAliasOffer() {
        val offer = _uiState.value.aliasOfferPrompt ?: return
        viewModelScope.launch {
            archiveRepo.addAlias(offer.contactId, offer.detectedAlias)
            _uiState.update { it.copy(aliasOfferPrompt = null) }
        }
    }

    fun dismissAliasOffer() {
        _uiState.update { it.copy(aliasOfferPrompt = null) }
    }

    fun createContactOnly(name: String, tag: RelationTag) {
        viewModelScope.launch {
            val colorIdx = _uiState.value.contacts.size.mod(8)
            archiveRepo.createContact(name, tag, colorIdx)
        }
    }

    fun loadContactDetail(contactId: String) {
        viewModelScope.launch {
            val contact = archiveRepo.getContactById(contactId)
            val records = archiveRepo.getRecordsForContact(contactId)
            _uiState.update {
                it.copy(activeContact = contact, activeContactRecordsAsc = records)
            }
        }
    }

    fun updateActiveContact(
        contactId: String,
        newName: String,
        newTag: RelationTag,
        aliases: List<String>,
        note: String?,
    ) {
        viewModelScope.launch {
            archiveRepo.updateContact(contactId, newName, newTag, aliases, note)
            loadContactDetail(contactId)
        }
    }

    fun deleteContact(contactId: String, navigateBackIfActive: Boolean = false) {
        viewModelScope.launch {
            archiveRepo.deleteContact(contactId)
            val dest = _uiState.value.currentDestination
            val isViewingDeleted = (dest is ZhiweiDestination.ContactDetail && dest.contactId == contactId) ||
                (dest is ZhiweiDestination.TrendSharePreview && dest.contactId == contactId)
            if (_uiState.value.activeContact?.id == contactId) {
                _uiState.update { it.copy(activeContact = null, activeContactRecordsAsc = emptyList()) }
            }
            if (navigateBackIfActive || isViewingDeleted) {
                navigateBack()
            }
        }
    }

    fun deleteContactRecordsOnly(contactId: String) {
        viewModelScope.launch {
            archiveRepo.deleteRecordsForContact(contactId)
            if (_uiState.value.activeContact?.id == contactId) {
                loadContactDetail(contactId)
            }
        }
    }

    fun deleteActiveContact(contactId: String) {
        deleteContact(contactId, navigateBackIfActive = true)
    }

    fun deleteRecord(recordId: String, contactId: String? = null) {
        viewModelScope.launch {
            archiveRepo.deleteRecord(recordId)
            val dest = _uiState.value.currentDestination
            if (dest is ZhiweiDestination.HistoryRecordDetail && dest.record.id == recordId) {
                navigateBack()
            }
            val activeId = contactId ?: _uiState.value.activeContact?.id
            if (activeId != null && _uiState.value.activeContact?.id == activeId) {
                loadContactDetail(activeId)
            }
        }
    }

    fun reassignRecord(
        recordId: String,
        currentContactId: String,
        newContactId: String,
        happenedAtMs: Long,
        memo: String?,
    ) {
        viewModelScope.launch {
            archiveRepo.updateRecordMeta(recordId, newContactId, happenedAtMs, memo)
            loadContactDetail(currentContactId)
        }
    }

    fun setArchivePromptMode(mode: ArchivePromptMode) {
        settingsStore.setArchivePromptMode(mode)
    }

    fun setProDataMode(enabled: Boolean) {
        settingsStore.setProDataMode(enabled)
    }

    fun setStorageMode(mode: StorageMode, purgeExistingTexts: Boolean) {
        settingsStore.setStorageMode(mode)
        if (purgeExistingTexts && mode == StorageMode.METRICS_ONLY) {
            viewModelScope.launch {
                archiveRepo.purgeAllStoredDialogueTexts()
            }
        }
    }

    fun wipeAllData() {
        aiDraftJob?.cancel()
        viewModelScope.launch {
            archiveRepo.wipeAllData()
            settingsStore.resetAll()
            aiDraftConfigStore.wipeAll()
            ocrPipeline.cleanupAllImportCache()
            _uiState.update {
                it.copy(
                    activeContact = null,
                    activeContactRecordsAsc = emptyList(),
                    archivedToastText = null,
                    aiDraftText = "",
                    isGeneratingAiDraft = false,
                    aiDraftError = null,
                )
            }
        }
    }

    fun setAiDraftEnabled(enabled: Boolean) {
        aiDraftConfigStore.setEnabled(enabled)
        if (!enabled) {
            aiDraftJob?.cancel()
            _uiState.update { it.copy(isGeneratingAiDraft = false, aiDraftError = null) }
        }
    }

    fun saveAiDraftProviderConfig(
        preset: LlmProviderPreset,
        baseUrl: String,
        modelName: String,
        newApiKey: String?,
    ) {
        aiDraftConfigStore.saveProviderConfig(preset, baseUrl, modelName, newApiKey)
        _uiState.update { it.copy(aiDraftError = null) }
    }

    fun clearAiDraftApiKey() {
        aiDraftJob?.cancel()
        aiDraftConfigStore.clearApiKey()
        _uiState.update { it.copy(isGeneratingAiDraft = false, aiDraftError = null) }
    }

    fun setAiDraftStyle(style: ReplyDraftStyle) {
        _uiState.update { it.copy(aiDraftStyle = style) }
    }

    fun updateAiDraftText(text: String) {
        _uiState.update { it.copy(aiDraftText = text) }
    }

    fun generateAiReplyDraft() {
        val state = _uiState.value
        val output = state.inferenceOutput ?: return
        val conclusion = state.conclusion ?: return
        val cfg = state.aiDraftConfig
        if (!cfg.enabled) return

        aiDraftJob?.cancel()
        _uiState.update { it.copy(isGeneratingAiDraft = true, aiDraftError = null) }
        aiDraftJob = viewModelScope.launch {
            val apiKey = withContext(Dispatchers.IO) { aiDraftConfigStore.readDecryptedApiKey() }
            if (apiKey.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        isGeneratingAiDraft = false,
                        aiDraftError = "未找到已保存的 API Key，请先在设置中填入",
                    )
                }
                return@launch
            }
            val result = aiDraftClient.generateReplyDraft(
                baseUrl = cfg.baseUrl,
                modelName = cfg.modelName,
                apiKey = apiKey,
                output = output,
                conclusion = conclusion,
                turns = state.reviewTurns,
                style = state.aiDraftStyle,
            )
            when (result) {
                is AiDraftResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isGeneratingAiDraft = false,
                            aiDraftText = result.draftText,
                            aiDraftError = null,
                        )
                    }
                }
                is AiDraftResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isGeneratingAiDraft = false,
                            aiDraftError = result.userMessage,
                        )
                    }
                }
            }
        }
    }

    suspend fun generateExportPayload(isCsv: Boolean, includeDialogueText: Boolean): String =
        if (isCsv) archiveRepo.exportCsv(includeDialogueText)
        else archiveRepo.exportJson(includeDialogueText)

    suspend fun renderSharePngUri(
        contact: ContactProfile,
        recordsAscending: List<AnalysisRecord>,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
    ): Uri = withContext(Dispatchers.IO) {
        val model = TrendShareModelBuilder.build(contact, recordsAscending)
        TrendSharePngRenderer.exportToShareUri(
            context = getApplication(),
            model = model,
            hideRealName = hideRealName,
            useRelativeDays = useRelativeDays,
            showWarmthLine = true,
        )
    }

    suspend fun renderShareTrendGifUri(
        contact: ContactProfile,
        recordsAscending: List<AnalysisRecord>,
        hideRealName: Boolean,
        useRelativeDays: Boolean,
    ): Uri = withContext(Dispatchers.Default) {
        val model = TrendShareModelBuilder.build(contact, recordsAscending)
        TrendShareGifRenderer.exportToShareUri(
            context = getApplication(),
            model = model,
            hideRealName = hideRealName,
            useRelativeDays = useRelativeDays,
            showWarmthLine = true,
        )
    }

    suspend fun renderShareResultGifUri(
        output: InferenceOutput,
        conclusion: ReviewConclusion,
    ): Uri = withContext(Dispatchers.Default) {
        ResultShareGifRenderer.exportToShareUri(
            context = getApplication(),
            output = output,
            conclusion = conclusion,
        )
    }

    fun runOnDeviceDiagnostics() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningDiagnostic = true) }
            val report = withContext(Dispatchers.Default) {
                try {
                    val active = engine ?: OnnxInferenceEngine(getApplication()).also { engine = it }
                    val cases = listOf(
                        Triple("预填样例", DialogueParser.SELF_TEST_SAMPLE_TEXT, 63.5682),
                        Triple(
                            "关门对抗",
                            "我：我想继续聊聊，也想约你周末见面。\n对方：别再联系我了，我已经说得很清楚。\n我：我只是想确认一次。\n对方：不需要确认，请尊重我的决定。",
                            25.2766,
                        ),
                        Triple(
                            "暗讽对抗",
                            "我：今天这个安排确实很周到。\n对方：你可真会安排，真是谢谢你啊。\n我：我不是故意的。\n对方：行吧，你说什么都对。",
                            26.7332,
                        ),
                        Triple(
                            "热乎对照",
                            "我：今天辛苦啦，记得早点休息。\n对方：谢谢你还记得，看到消息心里暖暖的。\n我：下次我带你去吃你喜欢的那家。\n对方：好期待呀，和你一起去肯定很开心。",
                            63.0201,
                        ),
                    )
                    val sb = StringBuilder()
                    var allPass = true
                    for ((label, raw, expected) in cases) {
                        val res = active.infer(DialogueParser.parseText(raw))
                        val diff = abs(res.engagementScore - expected)
                        val pass = diff <= 0.10
                        allPass = allPass && pass
                        sb.append(
                            String.format(
                                Locale.CHINA,
                                "%s：%.4f（预期 %.4f，差 %.4f）%s · %.1fms\n",
                                label,
                                res.engagementScore,
                                expected,
                                diff,
                                if (pass) "通过" else "失败",
                                res.inferenceMs,
                            ),
                        )
                    }
                    sb.append(if (allPass) "结论：4 组基准全部通过" else "结论：存在偏差项")
                    Log.i(TAG, "Diagnostics completed allPass=$allPass")
                    sb.toString()
                } catch (ex: Exception) {
                    "自检失败：${ex.message ?: ex.javaClass.simpleName}"
                }
            }
            _uiState.update { it.copy(isRunningDiagnostic = false, diagnosticOutput = report) }
        }
    }

    fun recordToInferenceOutput(record: AnalysisRecord): InferenceOutput {
        val gateReason = when {
            !record.gateApplied -> GateReason.NONE
            record.closingProb >= 0.50f && record.sarcasmProb >= 0.65f -> GateReason.BOTH
            record.sarcasmProb >= 0.65f -> GateReason.SARCASM
            else -> GateReason.CLOSING
        }
        return InferenceOutput(
            engagementScore = record.engagementScore,
            warmthScore = record.warmthScore,
            closingProb = record.closingProb,
            sarcasmProb = record.sarcasmProb,
            rawPreGateScore = record.engagementScore,
            gateReason = gateReason,
            turnCount = record.turnCount,
            otherTurnCount = record.otherTurnCount,
            tokenCount = 0,
            inferenceMs = 0.0,
            modelVersion = record.modelVersion,
        )
    }

    fun openUpdateDialogAndCheck() {
        val current = _uiState.value.updateState
        _uiState.update { it.copy(showUpdateDialog = true) }
        val shouldStartCheck = when (current) {
            is AppUpdateUiState.Idle,
            is AppUpdateUiState.UpToDate,
            is AppUpdateUiState.Error,
            -> true
            is AppUpdateUiState.Checking,
            is AppUpdateUiState.UpdateAvailable,
            is AppUpdateUiState.Downloading,
            is AppUpdateUiState.ReadyToInstall,
            is AppUpdateUiState.NeedInstallPermission,
            -> false
        }
        if (shouldStartCheck) {
            checkForUpdates()
        }
    }

    fun dismissUpdateDialog() {
        _uiState.update { it.copy(showUpdateDialog = false) }
    }

    fun checkForUpdates() {
        updateJob?.cancel()
        _uiState.update {
            it.copy(
                showUpdateDialog = true,
                updateState = AppUpdateUiState.Checking,
            )
        }
        updateJob = viewModelScope.launch {
            val nextState = when (val result = appUpdateManager.checkForUpdate()) {
                is UpdateCheckResult.UpdateAvailable -> AppUpdateUiState.UpdateAvailable(result.release)
                is UpdateCheckResult.UpToDate -> AppUpdateUiState.UpToDate(
                    currentVersion = BuildConfig.VERSION_NAME,
                    latestTag = result.latestTag,
                )
                is UpdateCheckResult.Failure -> AppUpdateUiState.Error(message = result.userMessage)
            }
            _uiState.update { it.copy(updateState = nextState) }
        }
    }

    fun startUpdateDownload(release: ReleaseUpdateInfo) {
        updateJob?.cancel()
        _uiState.update {
            it.copy(
                showUpdateDialog = true,
                updateState = AppUpdateUiState.Downloading(
                    release = release,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes,
                ),
            )
        }
        updateJob = viewModelScope.launch {
            val result = appUpdateManager.downloadApk(release) { downloaded, total ->
                _uiState.update { state ->
                    if (state.updateState is AppUpdateUiState.Downloading) {
                        state.copy(
                            updateState = AppUpdateUiState.Downloading(
                                release = release,
                                downloadedBytes = downloaded,
                                totalBytes = total,
                            ),
                        )
                    } else {
                        state
                    }
                }
            }
            when (result) {
                is ApkDownloadResult.Success -> {
                    val canInstall = AppUpdateManager.canRequestPackageInstalls(getApplication())
                    if (canInstall) {
                        _uiState.update {
                            it.copy(
                                updateState = AppUpdateUiState.ReadyToInstall(release, result.apkFile),
                                pendingInstallApk = result.apkFile,
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                updateState = AppUpdateUiState.NeedInstallPermission(release, result.apkFile),
                            )
                        }
                    }
                }
                is ApkDownloadResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            updateState = AppUpdateUiState.Error(
                                message = result.userMessage,
                                retryRelease = release,
                            ),
                        )
                    }
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        val current = _uiState.value.updateState
        updateJob?.cancel()
        updateJob = null
        val next = if (current is AppUpdateUiState.Downloading) {
            AppUpdateUiState.UpdateAvailable(current.release)
        } else {
            AppUpdateUiState.Idle
        }
        _uiState.update { it.copy(updateState = next) }
    }

    fun requestInstallReadyApk() {
        when (val current = _uiState.value.updateState) {
            is AppUpdateUiState.ReadyToInstall -> {
                if (AppUpdateManager.canRequestPackageInstalls(getApplication())) {
                    _uiState.update { it.copy(pendingInstallApk = current.apkFile) }
                } else {
                    _uiState.update {
                        it.copy(
                            updateState = AppUpdateUiState.NeedInstallPermission(
                                current.release,
                                current.apkFile,
                            ),
                        )
                    }
                }
            }
            is AppUpdateUiState.NeedInstallPermission -> {
                if (AppUpdateManager.canRequestPackageInstalls(getApplication())) {
                    _uiState.update {
                        it.copy(
                            updateState = AppUpdateUiState.ReadyToInstall(current.release, current.apkFile),
                            pendingInstallApk = current.apkFile,
                        )
                    }
                } else {
                    _uiState.update { it.copy(pendingInstallApk = current.apkFile) }
                }
            }
            else -> Unit
        }
    }

    fun onInstallPermissionReturned(canInstall: Boolean) {
        val current = _uiState.value.updateState
        if (current is AppUpdateUiState.NeedInstallPermission && canInstall) {
            _uiState.update {
                it.copy(
                    updateState = AppUpdateUiState.ReadyToInstall(current.release, current.apkFile),
                    pendingInstallApk = current.apkFile,
                )
            }
        }
    }

    fun consumePendingInstallApk() {
        _uiState.update { it.copy(pendingInstallApk = null) }
    }

    fun markApkInstallLaunched(baselineLastUpdateTimeMs: Long) {
        installLaunchBaselineLastUpdateTimeMs = baselineLastUpdateTimeMs
        awaitingApkInstallReturn = true
    }

    fun onApkInstallerReturned(resultOk: Boolean, currentLastUpdateTimeMs: Long) {
        reconcilePostInstallCleanup(
            resultOk = resultOk,
            currentLastUpdateTimeMs = currentLastUpdateTimeMs,
        )
    }

    fun onHostResumedCheckInstalledUpdate(currentLastUpdateTimeMs: Long) {
        val current = _uiState.value.updateState
        if (
            awaitingApkInstallReturn ||
            current is AppUpdateUiState.ReadyToInstall ||
            current is AppUpdateUiState.NeedInstallPermission
        ) {
            reconcilePostInstallCleanup(
                resultOk = false,
                currentLastUpdateTimeMs = currentLastUpdateTimeMs,
            )
        }
    }

    private fun reconcilePostInstallCleanup(
        resultOk: Boolean,
        currentLastUpdateTimeMs: Long,
    ) {
        val baseline = installLaunchBaselineLastUpdateTimeMs
        val packageUpdated = baseline != null && baseline > 0L && currentLastUpdateTimeMs > baseline
        val current = _uiState.value.updateState
        val (release, apkFile) = when (current) {
            is AppUpdateUiState.ReadyToInstall -> current.release to current.apkFile
            is AppUpdateUiState.NeedInstallPermission -> current.release to current.apkFile
            else -> null to null
        }

        val targetAlreadyInstalled = release != null &&
            !UpdateVersionParser.isNewerVersion(release.versionName, BuildConfig.VERSION_NAME)
        val installSucceeded = resultOk || packageUpdated || targetAlreadyInstalled

        if (installSucceeded) {
            awaitingApkInstallReturn = false
            installLaunchBaselineLastUpdateTimeMs = null
            viewModelScope.launch(Dispatchers.IO) {
                val cleanup = appUpdateManager.cleanupAfterInstall(
                    apkFile = apkFile,
                    targetVersionName = release?.versionName,
                    installedVersionName = BuildConfig.VERSION_NAME,
                    installSucceeded = true,
                )
                Log.i(
                    TAG,
                    "Post-install APK cleanup deletedFiles=${cleanup.deletedFiles} freedBytes=${cleanup.freedBytes}",
                )
            }
            if (release != null) {
                _uiState.update {
                    it.copy(
                        updateState = AppUpdateUiState.UpToDate(
                            currentVersion = BuildConfig.VERSION_NAME,
                            latestTag = release.tagName,
                        ),
                        pendingInstallApk = null,
                    )
                }
            }
            return
        }

        awaitingApkInstallReturn = false
        if (apkFile != null && !apkFile.exists()) {
            _uiState.update {
                it.copy(
                    updateState = AppUpdateUiState.Idle,
                    pendingInstallApk = null,
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        updateJob?.cancel()
        aiDraftJob?.cancel()
        ocrPipeline.cleanupAllImportCache()
        engine?.close()
    }
}
