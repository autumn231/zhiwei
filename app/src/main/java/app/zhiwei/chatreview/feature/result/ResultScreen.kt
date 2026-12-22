package app.zhiwei.chatreview.feature.result

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.model.InferenceOutput
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.ui.components.InteractionTriangleSection
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.TonePill
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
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
) {
    var detailsExpanded by rememberSaveable { mutableStateOf(initialDetailsExpanded) }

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
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = ZhiweiPalette.OatContainer,
                        modifier = Modifier.padding(end = 8.dp),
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
                            style = MaterialTheme.typography.titleLarge,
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
                        Column(horizontalAlignment = Alignment.End) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = "${output.engagementScore.roundToInt()}",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = accentColor,
                                )
                                Text(
                                    text = "/100",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ZhiweiPalette.StoneMuted,
                                    modifier = Modifier.padding(bottom = 6.dp, start = 2.dp),
                                )
                            }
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
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.OnTerracottaContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ZhiweiPalette.TerracottaContainer.copy(alpha = 0.7f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = ZhiweiPalette.InkOutline)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = ConclusionRuleEngine.BOUNDARY_DISCLAIMER,
                        style = MaterialTheme.typography.labelSmall,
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
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "好感度信号分布",
                            style = MaterialTheme.typography.titleMedium,
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        if (conclusion.warmthDeltaBadge != null) {
                            Text(
                                text = conclusion.warmthDeltaBadge,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = accentColor,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))

                    InteractionTriangleSection(
                        engagementScore = output.engagementScore,
                        warmthScore = output.warmthScore,
                        nonDefensiveScore = output.nonDefensiveScore,
                        tone = conclusion.pattern.tone,
                        closingLevel = conclusion.closingLevel,
                        sarcasmLevel = conclusion.sarcasmLevel,
                    )

                    if (conclusion.warmthGapWarning != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = conclusion.warmthGapWarning,
                            style = MaterialTheme.typography.bodySmall,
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
                            .clickable { detailsExpanded = !detailsExpanded }
                            .padding(top = 12.dp, bottom = 2.dp),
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
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "· 避坑提醒：${conclusion.pitfallReminder}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.WarmGraphite,
                        )
                    }
                }
            }

            // 4. Deterministic Objective Observations
            if (conclusion.observations.isNotEmpty()) {
                PaperCard(
                    containerColor = ZhiweiPalette.LinenLow,
                    borderColor = ZhiweiPalette.InkOutline,
                    cornerRadius = 14.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "客观对话观察",
                            style = MaterialTheme.typography.labelLarge,
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        conclusion.observations.forEach { obs ->
                            Text(
                                text = "• $obs",
                                style = MaterialTheme.typography.bodySmall,
                                color = ZhiweiPalette.WarmGraphite,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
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
