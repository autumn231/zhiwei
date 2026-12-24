package app.zhiwei.chatreview.feature.result

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zhiwei.chatreview.core.aidraft.AiDraftConfig
import app.zhiwei.chatreview.core.aidraft.ReplyDraftStyle
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.ui.components.InteractionTriangleSection
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.components.TonePill
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.components.rememberResultEntranceState
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ResultScreen(
    output: InferenceOutput,
    conclusion: ReviewConclusion,
    suggestedContactName: String?,
    isHistorySnapshot: Boolean,
    isAlreadyArchived: Boolean,
    archivedToastText: String?,
    onBack: () -> Unit,
    onEditDialogue: () -> Unit,
    onOpenArchiveSheet: () -> Unit,
    onOpenArchivedTrend: (() -> Unit)?,
    onStartNewReview: () -> Unit,
    modifier: Modifier = Modifier,
    initialDetailsExpanded: Boolean = false,
    aiDraftConfig: AiDraftConfig = AiDraftConfig(),
    aiDraftStyle: ReplyDraftStyle = ReplyDraftStyle.FOLLOW_STANCE,
    aiDraftText: String = "",
    isGeneratingAiDraft: Boolean = false,
    aiDraftError: String? = null,
    onSelectAiDraftStyle: (ReplyDraftStyle) -> Unit = {},
    onGenerateAiDraft: () -> Unit = {},
    onEditAiDraftText: (String) -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
    isExportingResultGif: Boolean = false,
    onShareResultGif: (() -> Unit)? = null,
    onDeleteHistoryRecord: (() -> Unit)? = null,
) {
    var detailsExpanded by rememberSaveable { mutableStateOf(initialDetailsExpanded) }
    var showDeleteHistoryDialog by remember { mutableStateOf(false) }

    val entrance = rememberResultEntranceState(key = output)
    val animatedScore = (output.engagementScore * entrance.bloomProgress).roundToInt()

    val accentColor = when (conclusion.pattern.tone) {
        ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
        ToneCategory.NEUTRAL -> ZhiweiPalette.SlateSecondary
        ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        topBar = {
            ZhiweiTopBar(
                title = if (isHistorySnapshot) "历史好感度详情" else "好感度结果",
                onBack = onBack,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = ZhiweiPalette.OatContainer,
                            modifier = Modifier.padding(end = if (isHistorySnapshot && onDeleteHistoryRecord != null) 2.dp else 8.dp),
                        ) {
                            val badge = if (conclusion.isShortDialogue) {
                                "${output.turnCount} 轮 · 短片段参考"
                            } else {
                                "${output.turnCount} 轮 · 本机离线"
                            }
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.WarmGraphite,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (isHistorySnapshot && onDeleteHistoryRecord != null) {
                            IconButton(
                                onClick = { showDeleteHistoryDialog = true },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = "删除此条历史记录",
                                    tint = ZhiweiPalette.CinnabarError,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!isHistorySnapshot) {
                Surface(
                    color = ZhiweiPalette.IvoryCard,
                    border = BorderStroke(1.dp, ZhiweiPalette.InkOutline),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        if (archivedToastText != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ZhiweiPalette.CeladonContainer)
                                    .clickable(enabled = onOpenArchivedTrend != null) {
                                        onOpenArchivedTrend?.invoke()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = archivedToastText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ZhiweiPalette.OnCeladonContainer,
                                )
                                if (onOpenArchivedTrend != null) {
                                    Text(
                                        text = "查看趋势 →",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = ZhiweiPalette.SagePrimary,
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onEditDialogue,
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, ZhiweiPalette.InkStrongOutline),
                                modifier = Modifier.height(48.dp),
                            ) {
                                Text("修改对话", color = ZhiweiPalette.CharcoalInk)
                            }
                            Button(
                                onClick = if (isAlreadyArchived) onStartNewReview else onOpenArchiveSheet,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ZhiweiPalette.SagePrimary,
                                    contentColor = ZhiweiPalette.OnSagePrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                val ctaText = when {
                                    isAlreadyArchived -> "测算下一段"
                                    !suggestedContactName.isNullOrBlank() -> "归档到「$suggestedContactName」"
                                    else -> "归档到联系人"
                                }
                                Text(ctaText, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Hero Conclusion Card
            PaperCard(
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = if (conclusion.pattern.tone == ToneCategory.RISK) {
                    ZhiweiPalette.TerracottaRisk.copy(alpha = 0.45f)
                } else {
                    ZhiweiPalette.InkOutline
                },
                cornerRadius = 18.dp,
            ) {
                if (conclusion.pattern.tone == ToneCategory.RISK) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(ZhiweiPalette.TerracottaRisk),
                    )
                }
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TonePill(text = conclusion.pattern.displayName, tone = conclusion.pattern.tone)
                        Text(
                            text = conclusion.statusBadge,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = conclusion.headline,
                            style = MaterialTheme.typography.titleLarge.copy(
                                lineHeight = 27.sp,
                                letterSpacing = 0.15.sp,
                            ),
                            color = ZhiweiPalette.CharcoalInk,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(ZhiweiPalette.InkOutline),
                        )
                        Spacer(Modifier.width(12.dp))
                        val scoreStyle = MaterialTheme.typography.displaySmall.copy(
                            lineHeight = 40.sp,
                            letterSpacing = (-0.5).sp,
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    // Invisible target score preserves exact width so count-up causes zero layout shift
                                    Text(
                                        text = "${output.engagementScore.roundToInt()}",
                                        style = scoreStyle,
                                        modifier = Modifier
                                            .alpha(0f)
                                            .clearAndSetSemantics {},
                                    )
                                    Text(
                                        text = "$animatedScore",
                                        style = scoreStyle,
                                        color = accentColor,
                                        modifier = Modifier.semantics {
                                            contentDescription = "好感度指数 ${output.engagementScore.roundToInt()} 分"
                                        },
                                    )
                                }
                                Text(
                                    text = "/100",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = ZhiweiPalette.StoneMuted,
                                    modifier = Modifier.padding(bottom = 5.dp, start = 2.dp),
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            if (output.gateApplied) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = ZhiweiPalette.TerracottaContainer,
                                ) {
                                    Text(
                                        text = output.gateReason.displayLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = ZhiweiPalette.OnTerracottaContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            } else {
                                Text(
                                    text = "好感度指数",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ZhiweiPalette.StoneMuted,
                                )
                            }
                        }
                    }

                    if (conclusion.shortDialogueNote != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = conclusion.shortDialogueNote,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                            color = ZhiweiPalette.OnTerracottaContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ZhiweiPalette.TerracottaContainer.copy(alpha = 0.7f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(color = ZhiweiPalette.InkOutline)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = ConclusionRuleEngine.BOUNDARY_DISCLAIMER,
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 17.sp),
                        color = ZhiweiPalette.StoneMuted,
                    )
                }
            }

            // 2. Triangle Chart + Risk Capsules + Collapsible Detailed Signal Drawer
            PaperCard(
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = 18.dp,
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "好感度信号分布",
                            style = MaterialTheme.typography.titleMedium,
                            color = ZhiweiPalette.CharcoalInk,
                            modifier = Modifier.weight(1f),
                        )
                        if (conclusion.warmthDeltaBadge != null) {
                            Text(
                                text = conclusion.warmthDeltaBadge,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))

                    InteractionTriangleSection(
                        engagementScore = output.engagementScore,
                        warmthScore = output.warmthScore,
                        nonDefensiveScore = output.nonDefensiveScore,
                        tone = conclusion.pattern.tone,
                        closingLevel = conclusion.closingLevel,
                        sarcasmLevel = conclusion.sarcasmLevel,
                        revealProgress = entrance.bloomProgress,
                        settlePulseProgress = entrance.settlePulseProgress,
                    )

                    if (conclusion.warmthGapWarning != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = conclusion.warmthGapWarning,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                            color = ZhiweiPalette.OnTerracottaContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ZhiweiPalette.TerracottaContainer.copy(alpha = 0.65f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = ZhiweiPalette.InkOutline)

                    // Collapsible detail toggle (default collapsed per D6 Option A)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clickable { detailsExpanded = !detailsExpanded }
                            .padding(top = 8.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (detailsExpanded) {
                                "详细信号（已展开 · 非现实好感概率）"
                            } else {
                                "查看详细信号（精确小数、风险概率与模型版本）"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = ZhiweiPalette.WarmGraphite,
                        )
                        Text(
                            text = if (detailsExpanded) "收起 ▲" else "展开 ▼",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.SagePrimary,
                        )
                    }

                    AnimatedVisibility(
                        visible = detailsExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DetailMetricBox(
                                    label = if (output.gateApplied) "好感度主分（已门控）" else "好感度主分",
                                    value = String.format(Locale.US, "%.1f / 100", output.engagementScore),
                                    highlight = output.gateApplied,
                                    modifier = Modifier.weight(1f),
                                )
                                DetailMetricBox(
                                    label = "表面温度",
                                    value = String.format(Locale.US, "%.1f / 100", output.warmthScore),
                                    highlight = false,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DetailMetricBox(
                                    label = "关门/边界信号",
                                    value = String.format(
                                        Locale.US,
                                        "%.1f%%%s",
                                        output.closingProb * 100f,
                                        if (output.closingProb >= 0.50f) " (触及门控)" else "",
                                    ),
                                    highlight = output.closingProb >= 0.50f,
                                    modifier = Modifier.weight(1f),
                                )
                                DetailMetricBox(
                                    label = "暗讽信号",
                                    value = String.format(
                                        Locale.US,
                                        "%.1f%%%s",
                                        output.sarcasmProb * 100f,
                                        if (output.sarcasmProb >= 0.65f) " (触及门控)" else "",
                                    ),
                                    highlight = output.sarcasmProb >= 0.50f,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "模型 %s · %d tokens · %.0f ms · 原始模型输出仅作结构参考",
                                    output.modelVersion,
                                    output.tokenCount,
                                    output.inferenceMs,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.StoneMuted,
                            )
                        }
                    }
                }
            }

            // 3. Recommended Stance Card (100% pure-rule template, zero LLM)
            PaperCard(
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = 18.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .background(accentColor),
                    )
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "下一步建议姿态",
                            style = MaterialTheme.typography.labelLarge,
                            color = accentColor,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = conclusion.recommendedStance,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 24.sp,
                            ),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "· 避坑提醒：${conclusion.pitfallReminder}",
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                            color = ZhiweiPalette.WarmGraphite,
                        )
                    }
                }
            }

            // 3.5 Optional BYOK AI Reply Draft Card (strictly hidden when default OFF)
            if (aiDraftConfig.enabled && !isHistorySnapshot) {
                AiReplyDraftCard(
                    config = aiDraftConfig,
                    selectedStyle = aiDraftStyle,
                    draftText = aiDraftText,
                    isGenerating = isGeneratingAiDraft,
                    errorMessage = aiDraftError,
                    onSelectStyle = onSelectAiDraftStyle,
                    onGenerate = onGenerateAiDraft,
                    onEditDraft = onEditAiDraftText,
                    onOpenSettings = onOpenAiSettings,
                )
            }

            // 4. Deterministic Objective Observations
            if (conclusion.observations.isNotEmpty()) {
                PaperCard(
                    containerColor = ZhiweiPalette.LinenLow,
                    borderColor = ZhiweiPalette.InkOutline,
                    cornerRadius = 14.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "客观对话观察",
                            style = MaterialTheme.typography.labelLarge,
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        conclusion.observations.forEach { obs ->
                            Text(
                                text = "• $obs",
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                color = ZhiweiPalette.WarmGraphite,
                            )
                        }
                    }
                }
            }

            // 5. Privacy-safe animated GIF result card export via Android system share
            if (onShareResultGif != null) {
                OutlinedButton(
                    onClick = onShareResultGif,
                    enabled = !isExportingResultGif,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ZhiweiPalette.SagePrimary.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    if (isExportingResultGif) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = ZhiweiPalette.SagePrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "正在生成结果动图（GIF）…",
                            style = MaterialTheme.typography.labelLarge,
                            color = ZhiweiPalette.SagePrimary,
                        )
                    } else {
                        Text(
                            text = "导出结果动图（GIF）并分享",
                            style = MaterialTheme.typography.labelLarge,
                            color = ZhiweiPalette.SagePrimary,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
        }
    }

    if (showDeleteHistoryDialog && onDeleteHistoryRecord != null) {
        AlertDialog(
            onDismissRequest = { showDeleteHistoryDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("删除此条历史记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除这条历史好感度记录（${output.engagementScore.roundToInt()} 分 · ${conclusion.pattern.displayName}），并擦除数据库空闲页，保留联系人档案。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZhiweiPalette.WarmGraphite,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteHistoryDialog = false
                        onDeleteHistoryRecord()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.CinnabarError),
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteHistoryDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }
}

@Composable
private fun AiReplyDraftCard(
    config: AiDraftConfig,
    selectedStyle: ReplyDraftStyle,
    draftText: String,
    isGenerating: Boolean,
    errorMessage: String?,
    onSelectStyle: (ReplyDraftStyle) -> Unit,
    onGenerate: () -> Unit,
    onEditDraft: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboardManager = LocalClipboardManager.current
    var copiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(copiedNotice) {
        if (copiedNotice) {
            delay(1800)
            copiedNotice = false
        }
    }

    PaperCard(
        modifier = modifier,
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = ZhiweiPalette.SagePrimary.copy(alpha = 0.35f),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "AI 回复草稿",
                    style = MaterialTheme.typography.titleMedium,
                    color = ZhiweiPalette.CharcoalInk,
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (config.hasApiKey) ZhiweiPalette.CeladonContainer else ZhiweiPalette.OatContainer,
                ) {
                    Text(
                        text = if (config.hasApiKey) "自备 Key · 按需联网" else "尚未配置 Key",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (config.hasApiKey) ZhiweiPalette.OnCeladonContainer else ZhiweiPalette.WarmGraphite,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            if (!config.hasApiKey) {
                Text(
                    text = "已开启 AI 回复草稿，但尚未填入自备 LLM Key；不填写也不影响本机好感度分析与归档闭环。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.WarmGraphite,
                )
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ZhiweiPalette.SagePrimary.copy(alpha = 0.55f)),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("去设置填入自备 Key", color = ZhiweiPalette.SagePrimary)
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ReplyDraftStyle.entries.forEach { style ->
                        SoftTagChip(
                            text = style.label,
                            selected = selectedStyle == style,
                            onClick = { onSelectStyle(style) },
                        )
                    }
                }

                if (errorMessage != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ZhiweiPalette.TerracottaContainer)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.OnTerracottaContainer,
                        )
                        TextButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("检查 Key 与模型设置", color = ZhiweiPalette.OnTerracottaContainer)
                        }
                    }
                }

                if (draftText.isNotEmpty()) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = onEditDraft,
                        label = { Text("回复草稿（可自由编辑）") },
                        minLines = 2,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onGenerate,
                        enabled = !isGenerating,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ZhiweiPalette.SagePrimary,
                            contentColor = ZhiweiPalette.OnSagePrimary,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = ZhiweiPalette.OnSagePrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("生成草稿中…")
                        } else {
                            Text(if (draftText.isEmpty()) "生成回复草稿" else "重新生成")
                        }
                    }
                    if (draftText.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(draftText))
                                copiedNotice = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, ZhiweiPalette.InkStrongOutline),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text(
                                text = if (copiedNotice) "已复制" else "复制草稿",
                                color = if (copiedNotice) ZhiweiPalette.SagePrimary else ZhiweiPalette.CharcoalInk,
                            )
                        }
                    }
                }

                Text(
                    text = "点击后将当前对话片段与建议姿态发往 ${config.providerPreset.displayName}（${config.modelName}），不含联系人备注名。",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                )
            }
        }
    }
}

@Composable
private fun DetailMetricBox(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = ZhiweiPalette.LinenLow.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, ZhiweiPalette.InkOutline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ZhiweiPalette.WarmGraphite,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = if (highlight) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.CharcoalInk,
            )
        }
    }
}
