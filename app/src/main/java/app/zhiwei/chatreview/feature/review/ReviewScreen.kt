package app.zhiwei.chatreview.feature.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.model.DialogueTurn
import app.zhiwei.chatreview.core.model.FilteredOcrItem
import app.zhiwei.chatreview.core.model.Speaker
import app.zhiwei.chatreview.core.share.ShareParseConfidence
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.StepProgressIndicator
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.components.zhiweiPressScale
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(
    turns: List<DialogueTurn>,
    filteredItems: List<FilteredOcrItem>,
    detectedHeaderTitle: String?,
    isLikelyGroupChat: Boolean,
    isAnalyzing: Boolean,
    onBack: () -> Unit,
    onReset: () -> Unit,
    onFlipAllSpeakers: () -> Unit,
    onSetTurnSpeaker: (turnId: String, speaker: Speaker) -> Unit,
    onEditTurnText: (turnId: String, newText: String) -> Unit,
    onMergeWithPrevious: (turnId: String) -> Unit,
    onSplitTurn: (turnId: String, firstPart: String, secondPart: String) -> Unit,
    onDeleteTurn: (turnId: String) -> Unit,
    onAddTurn: (speaker: Speaker, text: String) -> Unit,
    onRestoreFilteredItem: (itemId: String) -> Unit,
    onStartAnalysis: () -> Unit,
    modifier: Modifier = Modifier,
    rawSharedText: String? = null,
    shareParseConfidence: ShareParseConfidence? = null,
    shareParseSummary: String? = null,
    shareFallbackReason: String? = null,
    pendingSpeakerCandidates: List<String> = emptyList(),
    showRawShareTextEditor: Boolean = false,
    onAssignSelfSpeaker: (String) -> Unit = {},
    onAssignSingleSpeakerAsOther: (String) -> Unit = {},
    onToggleRawShareTextEditor: (Boolean) -> Unit = {},
    onReparseRawSharedText: (String) -> Unit = {},
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var editingTurn by remember { mutableStateOf<DialogueTurn?>(null) }
    var showFilteredDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }

    val unconfirmedIndices = remember(turns) {
        turns.mapIndexedNotNull { idx, t -> if (t.needsConfirmation || t.speaker == Speaker.UNKNOWN) idx else null }
    }
    val leadingLazyItemsCount =
        (if (pendingSpeakerCandidates.isNotEmpty()) 1 else 0) +
            (if (rawSharedText != null) 1 else 0) +
            (if (filteredItems.isNotEmpty()) 1 else 0)
    val firstUnconfirmedLazyIndex = if (pendingSpeakerCandidates.isNotEmpty()) {
        0
    } else {
        unconfirmedIndices.firstOrNull()?.let { it + leadingLazyItemsCount } ?: 0
    }
    var rawTextDraft by remember(rawSharedText) { mutableStateOf(rawSharedText.orEmpty()) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ZhiweiPalette.PaperSurface),
            ) {
                ZhiweiTopBar(
                    title = "核对对话气泡",
                    onBack = onBack,
                    trailing = {
                        TextButton(
                            onClick = onReset,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("重置", color = ZhiweiPalette.WarmGraphite)
                        }
                    },
                )
                StepProgressIndicator(currentStep = 2)
                Spacer(Modifier.height(6.dp))

                // Sticky speaker mapping & flip bar
                PaperCard(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    containerColor = ZhiweiPalette.LinenLow,
                    borderColor = ZhiweiPalette.InkOutline,
                    cornerRadius = 14.dp,
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(ZhiweiPalette.IvoryCard)
                                        .border(1.dp, ZhiweiPalette.InkStrongOutline, RoundedCornerShape(3.dp)),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "左侧：对方",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                            }

                            val flipInteraction = remember { MutableInteractionSource() }
                            Surface(
                                onClick = onFlipAllSpeakers,
                                interactionSource = flipInteraction,
                                shape = RoundedCornerShape(999.dp),
                                color = ZhiweiPalette.IvoryCard,
                                border = BorderStroke(1.dp, ZhiweiPalette.SagePrimary.copy(alpha = 0.45f)),
                                modifier = Modifier.zhiweiPressScale(flipInteraction, targetScale = 0.96f),
                            ) {
                                Text(
                                    text = "⇄ 一键翻转",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.SagePrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "右侧：我",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(ZhiweiPalette.CeladonContainer)
                                        .border(1.dp, ZhiweiPalette.SagePrimary.copy(alpha = 0.5f), RoundedCornerShape(3.dp)),
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        val helperText = if (!detectedHeaderTitle.isNullOrBlank()) {
                            "识别顶栏昵称「$detectedHeaderTitle」 · 点气泡改字，点标签切角色"
                        } else {
                            "点气泡可改字/合并/拆分，点「我/对方」标签可单条切换角色"
                        }
                        Text(
                            text = helperText,
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.WarmGraphite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isLikelyGroupChat) {
                    Spacer(Modifier.height(8.dp))
                    PaperCard(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        containerColor = ZhiweiPalette.TerracottaContainer,
                        borderColor = ZhiweiPalette.TerracottaRisk.copy(alpha = 0.45f),
                        cornerRadius = 10.dp,
                    ) {
                        Text(
                            text = "检测到疑似群聊，当前模型仅针对双人对话优化，分数与趋势仅供参考。",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.OnTerracottaContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        },
        bottomBar = {
            Surface(
                color = ZhiweiPalette.IvoryCard,
                border = BorderStroke(1.dp, ZhiweiPalette.InkOutline),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "共 ${turns.size} 条对话",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        if (unconfirmedIndices.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clickable {
                                        scope.launch { listState.animateScrollToItem(firstUnconfirmedLazyIndex) }
                                    }
                                    .padding(top = 2.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(ZhiweiPalette.TerracottaRisk),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "${unconfirmedIndices.size} 条待确认角色（点定位）",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.TerracottaRisk,
                                )
                            }
                        } else {
                            Text(
                                text = "已确认全部发言角色",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.SagePrimary,
                            )
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    val analyzeInteraction = remember { MutableInteractionSource() }
                    Button(
                        onClick = {
                            if (unconfirmedIndices.isNotEmpty()) {
                                scope.launch { listState.animateScrollToItem(firstUnconfirmedLazyIndex) }
                            } else {
                                onStartAnalysis()
                            }
                        },
                        enabled = turns.isNotEmpty() && !isAnalyzing,
                        interactionSource = analyzeInteraction,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (unconfirmedIndices.isNotEmpty()) {
                                ZhiweiPalette.TerracottaRisk
                            } else {
                                ZhiweiPalette.SagePrimary
                            },
                            contentColor = ZhiweiPalette.OnSagePrimary,
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .zhiweiPressScale(
                                interactionSource = analyzeInteraction,
                                enabled = turns.isNotEmpty() && !isAnalyzing,
                                targetScale = 0.96f,
                            ),
                    ) {
                        if (isAnalyzing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = ZhiweiPalette.OnSagePrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("本机测算中…")
                        } else if (unconfirmedIndices.isNotEmpty()) {
                            Text("先确认 ${unconfirmedIndices.size} 条待定")
                        } else {
                            Text("核对完成，测算好感度")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (pendingSpeakerCandidates.isNotEmpty()) {
                item(key = "speaker_role_picker_card", contentType = "speaker_picker") {
                    SpeakerRolePickerCard(
                        candidates = pendingSpeakerCandidates,
                        onSelectSelf = onAssignSelfSpeaker,
                        onSelectSingleOther = onAssignSingleSpeakerAsOther,
                    )
                }
            }

            if (rawSharedText != null) {
                item(key = "shared_text_fallback_panel", contentType = "shared_text_panel") {
                    if (showRawShareTextEditor) {
                        DegradedRawTextEditorCard(
                            isDegraded = shareParseConfidence == ShareParseConfidence.DEGRADED,
                            reason = shareFallbackReason,
                            draftText = rawTextDraft,
                            onDraftChange = { rawTextDraft = it },
                            onReparse = { onReparseRawSharedText(rawTextDraft) },
                            onCollapse = { onToggleRawShareTextEditor(false) },
                        )
                    } else {
                        SharedTextSummaryBar(
                            summary = shareParseSummary ?: "已解析分享文本",
                            isAmbiguous = shareParseConfidence == ShareParseConfidence.AMBIGUOUS ||
                                shareParseConfidence == ShareParseConfidence.DEGRADED,
                            onEditRawText = { onToggleRawShareTextEditor(true) },
                        )
                    }
                }
            }

            if (filteredItems.isNotEmpty()) {
                item(key = "filtered_capsule", contentType = "filtered_capsule") {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Surface(
                            onClick = { showFilteredDialog = true },
                            shape = RoundedCornerShape(999.dp),
                            color = ZhiweiPalette.OatContainer,
                        ) {
                            Text(
                                text = "已过滤 ${filteredItems.size} 条时间戳/系统提示 · 查看恢复 ›",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.WarmGraphite,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            if (turns.isEmpty()) {
                item(key = "empty_turns", contentType = "empty_state") {
                    PaperCard(containerColor = ZhiweiPalette.IvoryCard) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("暂无可分析的对话气泡", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "可点下方按钮手动添加气泡，或返回重新选择清晰截图。",
                                style = MaterialTheme.typography.bodySmall,
                                color = ZhiweiPalette.WarmGraphite,
                            )
                        }
                    }
                }
            }

            itemsIndexed(
                items = turns,
                key = { _, item -> item.id },
                contentType = { _, item ->
                    when {
                        item.needsConfirmation || item.speaker == Speaker.UNKNOWN -> "pending_bubble"
                        item.isImagePlaceholder -> "image_bubble"
                        else -> "text_bubble"
                    }
                },
            ) { index, turn ->
                Column(modifier = Modifier.animateItem()) {
                    if (index > 0 && turn.imagePageIndex != turns[index - 1].imagePageIndex) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), color = ZhiweiPalette.InkOutline)
                            Text(
                                text = "第 ${turn.imagePageIndex + 1} 张截图",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.StoneMuted,
                                modifier = Modifier.padding(horizontal = 10.dp),
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), color = ZhiweiPalette.InkOutline)
                        }
                    }

                    if (turn.needsConfirmation || turn.speaker == Speaker.UNKNOWN) {
                        PendingConfirmationBubbleCard(
                            turn = turn,
                            onConfirmOther = { onSetTurnSpeaker(turn.id, Speaker.OTHER) },
                            onConfirmMe = { onSetTurnSpeaker(turn.id, Speaker.ME) },
                            onEdit = { editingTurn = turn },
                        )
                    } else if (turn.isImagePlaceholder) {
                        ImagePlaceholderBubble(
                            turn = turn,
                            onToggleSpeaker = { onSetTurnSpeaker(turn.id, turn.speaker.toggled()) },
                            onEdit = { editingTurn = turn },
                        )
                    } else {
                        ChatTurnBubble(
                            turn = turn,
                            onToggleSpeaker = { onSetTurnSpeaker(turn.id, turn.speaker.toggled()) },
                            onClickBubble = { editingTurn = turn },
                        )
                    }
                }
            }

            item(key = "add_turn_btn", contentType = "add_turn_btn") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    OutlinedButton(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, ZhiweiPalette.InkStrongOutline),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = ZhiweiPalette.SagePrimary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("补录一条对话", color = ZhiweiPalette.CharcoalInk)
                    }
                }
            }
        }
    }

    // Inline edit / speaker switch / merge / split / delete dialog
    val activeEdit = editingTurn
    if (activeEdit != null) {
        var textDraft by remember(activeEdit.id) { mutableStateOf(activeEdit.text) }
        var speakerDraft by remember(activeEdit.id) { mutableStateOf(activeEdit.speaker) }
        val turnIndex = turns.indexOfFirst { it.id == activeEdit.id }
        AlertDialog(
            onDismissRequest = { editingTurn = null },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("编辑气泡", style = MaterialTheme.typography.titleLarge) },
            text = {
                EditBubbleEditorContent(
                    speaker = speakerDraft,
                    text = textDraft,
                    canMergeWithPrevious = turnIndex > 0,
                    canSplit = textDraft.trim().length >= 4 && !activeEdit.isImagePlaceholder,
                    onSelectSpeaker = { speakerDraft = it },
                    onTextChange = { textDraft = it },
                    onMergeWithPrevious = {
                        onMergeWithPrevious(activeEdit.id)
                        editingTurn = null
                    },
                    onSplit = {
                        val clean = textDraft.trim()
                        val splitAt = findNaturalSplitPoint(clean)
                        val first = clean.substring(0, splitAt).trim()
                        val second = clean.substring(splitAt).trim()
                        if (first.isNotEmpty() && second.isNotEmpty()) {
                            onSplitTurn(activeEdit.id, first, second)
                            editingTurn = null
                        }
                    },
                    onDelete = {
                        onDeleteTurn(activeEdit.id)
                        editingTurn = null
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (speakerDraft != Speaker.UNKNOWN &&
                            (speakerDraft != activeEdit.speaker || activeEdit.needsConfirmation)
                        ) {
                            onSetTurnSpeaker(activeEdit.id, speakerDraft)
                        }
                        if (textDraft.isNotBlank() && textDraft.trim() != activeEdit.text) {
                            onEditTurnText(activeEdit.id, textDraft.trim())
                        }
                        editingTurn = null
                    },
                    enabled = textDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTurn = null }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }

    if (showFilteredDialog) {
        AlertDialog(
            onDismissRequest = { showFilteredDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("已过滤内容（可恢复）", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (filteredItems.isEmpty()) {
                        Text("暂无已过滤项。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        filteredItems.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ZhiweiPalette.LinenLow)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.text, style = MaterialTheme.typography.bodySmall, color = ZhiweiPalette.CharcoalInk)
                                    Text(item.reason, style = MaterialTheme.typography.labelSmall, color = ZhiweiPalette.StoneMuted)
                                }
                                TextButton(onClick = { onRestoreFilteredItem(item.id) }) {
                                    Text("恢复", color = ZhiweiPalette.SagePrimary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilteredDialog = false }) {
                    Text("完成", color = ZhiweiPalette.SagePrimary)
                }
            },
        )
    }

    if (showAddDialog) {
        var newSpeaker by remember { mutableStateOf(Speaker.OTHER) }
        var newText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("补录对话气泡", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(Speaker.OTHER, Speaker.ME).forEach { sp ->
                            val selected = newSpeaker == sp
                            Surface(
                                onClick = { newSpeaker = sp },
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) ZhiweiPalette.CeladonContainer else ZhiweiPalette.LinenLow,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) ZhiweiPalette.SagePrimary else ZhiweiPalette.InkOutline,
                                ),
                            ) {
                                Text(
                                    text = sp.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ZhiweiPalette.CharcoalInk,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newText,
                        onValueChange = { newText = it },
                        placeholder = { Text("输入对话内容…") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newText.isNotBlank()) {
                            onAddTurn(newSpeaker, newText.trim())
                            showAddDialog = false
                        }
                    },
                    enabled = newText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("添加")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }
}

@Composable
internal fun EditBubbleEditorContent(
    speaker: Speaker,
    text: String,
    canMergeWithPrevious: Boolean,
    canSplit: Boolean,
    onSelectSpeaker: (Speaker) -> Unit,
    onTextChange: (String) -> Unit,
    onMergeWithPrevious: () -> Unit,
    onSplit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.imePadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "这段话是谁说的",
            style = MaterialTheme.typography.labelLarge,
            color = ZhiweiPalette.CharcoalInk,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(Speaker.OTHER, Speaker.ME).forEach { sp ->
                val selected = speaker == sp
                Surface(
                    onClick = { onSelectSpeaker(sp) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) ZhiweiPalette.CeladonContainer else ZhiweiPalette.LinenLow,
                    border = BorderStroke(
                        1.dp,
                        if (selected) ZhiweiPalette.SagePrimary else ZhiweiPalette.InkOutline,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = if (selected) "✓ ${sp.label}" else sp.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) ZhiweiPalette.OnCeladonContainer else ZhiweiPalette.CharcoalInk,
                        )
                    }
                }
            }
        }

        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            label = { Text("发言内容（${speaker.label}）") },
            minLines = 2,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (canMergeWithPrevious) {
                OutlinedButton(
                    onClick = onMergeWithPrevious,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text("与上条合并", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (canSplit) {
                OutlinedButton(
                    onClick = onSplit,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text("拆为两条", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        TextButton(onClick = onDelete) {
            Text("删除该条气泡", color = ZhiweiPalette.CinnabarError)
        }
    }
}

@Composable
private fun ChatTurnBubble(
    turn: DialogueTurn,
    onToggleSpeaker: () -> Unit,
    onClickBubble: () -> Unit,
) {
    val isMe = turn.speaker == Speaker.ME
    val metaLabel = buildString {
        append(if (isMe) "我" else "对方")
        if (!turn.sourceSpeakerName.isNullOrBlank()) {
            append(" · ")
            append(turn.sourceSpeakerName)
        }
        if (!turn.sourceTimestamp.isNullOrBlank()) {
            append(" · ")
            append(turn.sourceTimestamp)
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isMe) Alignment.End else Alignment.Start,
    ) {
        Text(
            text = metaLabel,
            style = MaterialTheme.typography.labelSmall,
            color = ZhiweiPalette.StoneMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onToggleSpeaker)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Surface(
            onClick = onClickBubble,
            shape = RoundedCornerShape(
                topStart = if (isMe) 16.dp else 4.dp,
                topEnd = if (isMe) 4.dp else 16.dp,
                bottomStart = 16.dp,
                bottomEnd = 16.dp,
            ),
            color = if (isMe) ZhiweiPalette.CeladonContainer else ZhiweiPalette.IvoryCard,
            border = BorderStroke(
                1.dp,
                if (isMe) ZhiweiPalette.SagePrimary.copy(alpha = 0.25f) else ZhiweiPalette.InkOutline,
            ),
            modifier = Modifier.widthIn(max = 290.dp),
        ) {
            Text(
                text = turn.text,
                style = MaterialTheme.typography.bodyMedium,
                color = ZhiweiPalette.CharcoalInk,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun ImagePlaceholderBubble(
    turn: DialogueTurn,
    onToggleSpeaker: () -> Unit,
    onEdit: () -> Unit,
) {
    val isMe = turn.speaker == Speaker.ME
    val sideText = if (isMe) "右侧" else "左侧"
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isMe) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(ZhiweiPalette.LinenLow.copy(alpha = 0.7f))
                .drawBehind {
                    drawRoundRect(
                        color = ZhiweiPalette.InkStrongOutline,
                        cornerRadius = CornerRadius(14.dp.toPx()),
                        style = Stroke(
                            width = 1.2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                        ),
                    )
                }
                .clickable(onClick = onEdit)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "[图片消息 · $sideText]",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.WarmGraphite,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "换边",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = ZhiweiPalette.SagePrimary,
                    modifier = Modifier.clickable(onClick = onToggleSpeaker),
                )
            }
        }
    }
}

@Composable
private fun PendingConfirmationBubbleCard(
    turn: DialogueTurn,
    onConfirmOther: () -> Unit,
    onConfirmMe: () -> Unit,
    onEdit: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(ZhiweiPalette.IvoryCard)
            .drawBehind {
                drawRoundRect(
                    color = ZhiweiPalette.TerracottaRisk,
                    cornerRadius = CornerRadius(16.dp.toPx()),
                    style = Stroke(
                        width = 1.6.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)),
                    ),
                )
            }
            .clickable(onClick = onEdit)
            .padding(14.dp),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = ZhiweiPalette.TerracottaContainer,
                ) {
                    Text(
                        text = "! 待确认 · ${turn.confirmationHint ?: "接近中线"}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ZhiweiPalette.OnTerracottaContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = onConfirmOther,
                        shape = RoundedCornerShape(999.dp),
                        color = ZhiweiPalette.TerracottaRisk,
                    ) {
                        Text(
                            text = "这是对方",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.OnSagePrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    Surface(
                        onClick = onConfirmMe,
                        shape = RoundedCornerShape(999.dp),
                        color = ZhiweiPalette.IvoryCard,
                        border = BorderStroke(1.dp, ZhiweiPalette.TerracottaRisk),
                    ) {
                        Text(
                            text = "这是我",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.TerracottaRisk,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (!turn.sourceTimestamp.isNullOrBlank()) {
                Text(
                    text = turn.sourceTimestamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                text = turn.text,
                style = MaterialTheme.typography.bodyMedium,
                color = ZhiweiPalette.CharcoalInk,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeakerRolePickerCard(
    candidates: List<String>,
    onSelectSelf: (String) -> Unit,
    onSelectSingleOther: (String) -> Unit,
) {
    PaperCard(
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = ZhiweiPalette.TerracottaRisk.copy(alpha = 0.55f),
        cornerRadius = 16.dp,
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            if (candidates.size >= 2) {
                Text(
                    text = "识别到 ${candidates.size} 位发言人 · 哪位是你本人？",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = ZhiweiPalette.CharcoalInk,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "点一下即可批量映射全部气泡，另一方自动归为「对方」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.WarmGraphite,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    candidates.forEach { name ->
                        Surface(
                            onClick = { onSelectSelf(name) },
                            shape = RoundedCornerShape(999.dp),
                            color = ZhiweiPalette.CeladonContainer,
                            border = BorderStroke(1.dp, ZhiweiPalette.SagePrimary),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = "「$name」是我",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.OnCeladonContainer,
                                )
                            }
                        }
                    }
                }
            } else if (candidates.size == 1) {
                val onlyName = candidates.first()
                Text(
                    text = "仅识别到 1 位发言人「$onlyName」",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = ZhiweiPalette.CharcoalInk,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "请先确认这位发言人身份，也可点下方编辑原文补充另一方。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.WarmGraphite,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = { onSelectSingleOther(onlyName) },
                        shape = RoundedCornerShape(999.dp),
                        color = ZhiweiPalette.TerracottaRisk,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = "这是对方",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = ZhiweiPalette.OnSagePrimary,
                            )
                        }
                    }
                    Surface(
                        onClick = { onSelectSelf(onlyName) },
                        shape = RoundedCornerShape(999.dp),
                        color = ZhiweiPalette.IvoryCard,
                        border = BorderStroke(1.dp, ZhiweiPalette.SagePrimary),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = "这是我",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = ZhiweiPalette.SagePrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedTextSummaryBar(
    summary: String,
    isAmbiguous: Boolean,
    onEditRawText: () -> Unit,
) {
    PaperCard(
        containerColor = if (isAmbiguous) ZhiweiPalette.OatContainer else ZhiweiPalette.LinenLow,
        borderColor = if (isAmbiguous) ZhiweiPalette.TerracottaRisk.copy(alpha = 0.35f) else ZhiweiPalette.InkOutline,
        cornerRadius = 12.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = ZhiweiPalette.WarmGraphite,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = onEditRawText,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = "编辑原文",
                    style = MaterialTheme.typography.labelLarge,
                    color = ZhiweiPalette.SagePrimary,
                )
            }
        }
    }
}

@Composable
private fun DegradedRawTextEditorCard(
    isDegraded: Boolean,
    reason: String?,
    draftText: String,
    onDraftChange: (String) -> Unit,
    onReparse: () -> Unit,
    onCollapse: () -> Unit,
) {
    PaperCard(
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = if (isDegraded) ZhiweiPalette.TerracottaRisk.copy(alpha = 0.6f) else ZhiweiPalette.InkStrongOutline,
        cornerRadius = 16.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isDegraded) ZhiweiPalette.TerracottaContainer else ZhiweiPalette.OatContainer,
            ) {
                Text(
                    text = if (isDegraded) "格式未完全识别 · 已降级为可编辑文本" else "原始转发文本 · 可编辑重解析",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isDegraded) ZhiweiPalette.OnTerracottaContainer else ZhiweiPalette.CharcoalInk,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = reason ?: "每行可用「我：」「对方：」标注说话人后重新解析，或收起原文直接在下方逐条确认说话人。",
                style = MaterialTheme.typography.bodySmall,
                color = ZhiweiPalette.WarmGraphite,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = draftText,
                onValueChange = onDraftChange,
                label = { Text("转发原文（可直接编辑）") },
                placeholder = { Text("我：周末有空吗？\n对方：有呀，下午比较空") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onReparse,
                    enabled = draftText.isNotBlank(),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ZhiweiPalette.SagePrimary,
                        contentColor = ZhiweiPalette.OnSagePrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("重新解析为气泡", style = MaterialTheme.typography.labelLarge)
                }
                TextButton(
                    onClick = onCollapse,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("收起原文", color = ZhiweiPalette.WarmGraphite)
                }
            }
        }
    }
}

private fun findNaturalSplitPoint(text: String): Int {
    val mid = text.length / 2
    val punct = setOf('。', '！', '？', '，', '.', '!', '?', '\n')
    var best = mid
    var bestDist = Int.MAX_VALUE
    for (i in 1 until text.length - 1) {
        if (text[i] in punct) {
            val d = kotlin.math.abs(i - mid)
            if (d < bestDist) {
                bestDist = d
                best = i + 1
            }
        }
    }
    return best.coerceIn(1, text.length - 1)
}
