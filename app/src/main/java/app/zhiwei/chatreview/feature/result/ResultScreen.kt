package app.zhiwei.chatreview.feature.result

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.ReviewConclusion
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.ui.components.ConsumerMetricProgressBar
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.components.TemperatureScaleBar
import app.zhiwei.chatreview.ui.components.ZhiweiMotion
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.components.rememberReduceMotion
import app.zhiwei.chatreview.ui.components.rememberResultEntranceState
import app.zhiwei.chatreview.ui.components.zhiweiPressScale
import app.zhiwei.chatreview.ui.components.zhiweiStaggerReveal
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import app.zhiwei.chatreview.ui.theme.ZhiweiRadii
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
    proDataMode: Boolean = false,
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
    var detailsExpanded by rememberSaveable(proDataMode, initialDetailsExpanded) {
        mutableStateOf(proDataMode || initialDetailsExpanded)
    }
    var showDeleteHistoryDialog by remember { mutableStateOf(false) }

    val reduceMotion = rememberReduceMotion()
    val entrance = rememberResultEntranceState(key = output)
    val wasInitiallyExpanded = remember(output, proDataMode, initialDetailsExpanded) {
        proDataMode || initialDetailsExpanded
    }
    val manualDetailsReveal = remember(output, reduceMotion) {
        Animatable(if (reduceMotion || wasInitiallyExpanded) 1f else 0f)
    }
    LaunchedEffect(detailsExpanded, reduceMotion) {
        if (!wasInitiallyExpanded && detailsExpanded) {
            if (reduceMotion) {
                manualDetailsReveal.snapTo(1f)
            } else {
                manualDetailsReveal.snapTo(0f)
                manualDetailsReveal.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 520,
                        easing = ZhiweiMotion.ResultEaseOutCubic,
                    ),
                )
            }
        }
    }
    val detailsProgress = if (wasInitiallyExpanded) {
        entrance.bloomProgress
    } else {
        manualDetailsReveal.value.coerceIn(0f, 1f)
    }
    val animatedScore = (output.engagementScore * detailsProgress).roundToInt()
    val targetTempPos = remember(output, conclusion.pattern) {
        computeTemperaturePosition(output, conclusion.pattern)
    }
    val animatedTempPos = (0.5f + (targetTempPos - 0.5f) * entrance.bloomProgress).coerceIn(0.04f, 0.96f)

    val accentColor = when (conclusion.pattern) {
        PatternId.CLEAR_BOUNDARY -> ZhiweiPalette.CoolBoundaryInk
        else -> when (conclusion.pattern.tone) {
            ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
            ToneCategory.NEUTRAL -> ZhiweiPalette.SlateSecondary
            ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
        }
    }
    val glowTint = when (conclusion.pattern) {
        PatternId.CLEAR_BOUNDARY -> ZhiweiPalette.GlowLow
        PatternId.WARM_CLOSING, PatternId.SARCASTIC_CONTRAST, PatternId.MILD_PULLBACK -> ZhiweiPalette.GlowWarmClosing
        PatternId.MUTUAL_INTIMACY, PatternId.RESTRAINED_CARE, PatternId.POSITIVE_MOMENTUM -> ZhiweiPalette.GlowPositive
        PatternId.POLITE_STEADY, PatternId.LOW_INVESTMENT -> ZhiweiPalette.GlowNeutral
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        topBar = {
            ZhiweiTopBar(
                title = if (isHistorySnapshot) "记录详情" else "解读结果",
                onBack = onBack,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onShareResultGif != null) {
                            TextButton(
                                onClick = onShareResultGif,
                                enabled = !isExportingResultGif,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                if (isExportingResultGif) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                        color = ZhiweiPalette.SagePrimary,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("生成中…", color = ZhiweiPalette.SagePrimary)
                                } else {
                                    Text(
                                        text = "分享卡片",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = ZhiweiPalette.SagePrimary,
                                    )
                                }
                            }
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
                                        text = "看冷暖变化 →",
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
                                Text("改对话", color = ZhiweiPalette.CharcoalInk)
                            }
                            val archiveInteraction = remember { MutableInteractionSource() }
                            Button(
                                onClick = if (isAlreadyArchived) onStartNewReview else onOpenArchiveSheet,
                                interactionSource = archiveInteraction,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ZhiweiPalette.SagePrimary,
                                    contentColor = ZhiweiPalette.OnSagePrimary,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .zhiweiPressScale(archiveInteraction, targetScale = 0.96f),
                            ) {
                                val ctaText = when {
                                    isAlreadyArchived -> "解读下一段"
                                    !suggestedContactName.isNullOrBlank() -> "记到「$suggestedContactName」名下"
                                    else -> "记到 TA 的名下"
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. First-Fold Temperature Conclusion Card (zero raw numbers on first screen)
            PaperCard(
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = 20.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(glowTint.copy(alpha = 0.65f), ZhiweiPalette.IvoryCard),
                            ),
                        )
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accentColor),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = conclusion.pattern.displayName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = accentColor,
                            )
                        }
                        if (conclusion.warmthDeltaBadge != null) {
                            Text(
                                text = conclusion.warmthDeltaBadge,
                                style = MaterialTheme.typography.labelMedium,
                                color = ZhiweiPalette.StoneMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    Text(
                        text = conclusion.headline,
                        style = MaterialTheme.typography.headlineSmall,
                        color = ZhiweiPalette.CharcoalInk,
                    )

                    Spacer(Modifier.height(18.dp))

                    TemperatureScaleBar(
                        positionFraction = animatedTempPos,
                        accentColor = accentColor,
                        settlePulseProgress = entrance.settlePulseProgress,
                    )

                    if (conclusion.shortDialogueNote != null) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = conclusion.shortDialogueNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.OnTerracottaContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ZhiweiPalette.TerracottaContainer.copy(alpha = 0.65f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = ZhiweiPalette.InkOutline)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = ConclusionRuleEngine.BOUNDARY_DISCLAIMER,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                        color = ZhiweiPalette.StoneMuted,
                    )
                }
            }

            // 2. Actionable Advice Card: 接下来怎么接 (Support 1: 55ms overlap, composite-only)
            PaperCard(
                modifier = Modifier.zhiweiStaggerReveal(key = output, delayMs = 55, offsetDp = 8.dp),
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = ZhiweiRadii.Card,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(start = 14.dp, end = 18.dp, top = 16.dp, bottom = 16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(accentColor),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "接下来怎么接",
                            style = MaterialTheme.typography.labelLarge,
                            color = accentColor,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = conclusion.recommendedStance,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "尽量别这样：${conclusion.pitfallReminder}",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.WarmGraphite,
                        )
                    }
                }
            }

            // 2.5 Optional BYOK AI Reply Draft Card (hidden when default OFF)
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

            // 3. Natural Dialogue Observations: 对话里的小细节 (Support 2: 100ms overlap)
            if (conclusion.observations.isNotEmpty()) {
                PaperCard(
                    modifier = Modifier.zhiweiStaggerReveal(key = output, delayMs = 100, offsetDp = 6.dp),
                    containerColor = ZhiweiPalette.LinenLow,
                    borderColor = ZhiweiPalette.InkOutline,
                    cornerRadius = ZhiweiRadii.Card,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            text = "对话里的小细节",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        conclusion.observations.forEach { obs ->
                            Text(
                                text = "· $obs",
                                style = MaterialTheme.typography.bodySmall,
                                color = ZhiweiPalette.WarmGraphite,
                            )
                        }
                    }
                }
            }

            // 4. Second Layer: Collapsible Data Details (default collapsed unless proDataMode)
            val chevronRotation by animateFloatAsState(
                targetValue = if (detailsExpanded) 180f else 0f,
                animationSpec = if (reduceMotion) snap() else ZhiweiMotion.tabIconSpring(),
                label = "detailsChevronRotation",
            )
            PaperCard(
                modifier = Modifier.zhiweiStaggerReveal(key = output, delayMs = 130, offsetDp = 6.dp),
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = ZhiweiRadii.Card,
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { detailsExpanded = !detailsExpanded },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (detailsExpanded) "数据明细" else "想看具体分值？查看数据明细",
                            style = if (detailsExpanded) {
                                MaterialTheme.typography.titleMedium
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                            color = if (detailsExpanded) ZhiweiPalette.CharcoalInk else ZhiweiPalette.WarmGraphite,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (detailsExpanded) "收起" else "展开",
                                style = MaterialTheme.typography.labelLarge,
                                color = ZhiweiPalette.SagePrimary,
                            )
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = ZhiweiPalette.SagePrimary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .graphicsLayer { rotationZ = chevronRotation },
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = detailsExpanded,
                        enter = expandVertically(
                            animationSpec = if (reduceMotion) snap() else tween(
                                durationMillis = ZhiweiMotion.EXPAND_ENTER_MS,
                                easing = ZhiweiMotion.EmphasizedDecelerate,
                            ),
                        ) + fadeIn(
                            animationSpec = if (reduceMotion) snap() else tween(
                                durationMillis = 220,
                                easing = ZhiweiMotion.EmphasizedDecelerate,
                            ),
                        ),
                        exit = shrinkVertically(
                            animationSpec = if (reduceMotion) snap() else tween(
                                durationMillis = ZhiweiMotion.EXPAND_EXIT_MS,
                                easing = ZhiweiMotion.EmphasizedAccelerate,
                            ),
                        ) + fadeOut(
                            animationSpec = if (reduceMotion) snap() else tween(
                                durationMillis = 140,
                                easing = ZhiweiMotion.EmphasizedAccelerate,
                            ),
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(top = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            HorizontalDivider(color = ZhiweiPalette.InkOutline)

                            // Overall Reference Score
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(
                                        text = "综合参考分",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ZhiweiPalette.WarmGraphite,
                                    )
                                    if (proDataMode && output.gateApplied) {
                                        Text(
                                            text = output.gateReason.displayLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ZhiweiPalette.TerracottaRisk,
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.Bottom) {
                                    val scoreStyle = MaterialTheme.typography.displaySmall.copy(
                                        fontSize = 32.sp,
                                        lineHeight = 36.sp,
                                    )
                                    Box(contentAlignment = Alignment.BottomEnd) {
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
                                                contentDescription = "综合参考分 ${output.engagementScore.roundToInt()} 分"
                                            },
                                        )
                                    }
                                    Text(
                                        text = " / 100",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        color = ZhiweiPalette.StoneMuted,
                                        modifier = Modifier.padding(bottom = 4.dp),
                                    )
                                }
                            }

                            // 4 Human-Readable Progress Bars (replacing obscure radar triangle)
                            val engInt = (output.engagementScore * detailsProgress).roundToInt()
                            val warmInt = (output.warmthScore * detailsProgress).roundToInt()
                            val closePct = (output.closingProb * 100f * detailsProgress).roundToInt()
                            val sarcPct = (output.sarcasmProb * 100f * detailsProgress).roundToInt()

                            ConsumerMetricProgressBar(
                                label = "接话热情",
                                levelText = scoreLevelLabel(output.engagementScore),
                                valueText = "$engInt",
                                progress = (output.engagementScore / 100f) * detailsProgress,
                                barColor = ZhiweiPalette.SagePrimary,
                                valueColor = if (output.engagementScore.roundToInt() >= 60) ZhiweiPalette.SagePrimary else ZhiweiPalette.WarmGraphite,
                            )
                            ConsumerMetricProgressBar(
                                label = "字面客气",
                                levelText = scoreLevelLabel(output.warmthScore),
                                valueText = "$warmInt",
                                progress = (output.warmthScore / 100f) * detailsProgress,
                                barColor = if (output.warmthScore - output.engagementScore >= 18f) {
                                    ZhiweiPalette.TerracottaRisk
                                } else {
                                    ZhiweiPalette.SlateSecondary
                                },
                                valueColor = if (output.warmthScore - output.engagementScore >= 18f) {
                                    ZhiweiPalette.TerracottaRisk
                                } else {
                                    ZhiweiPalette.WarmGraphite
                                },
                            )
                            ConsumerMetricProgressBar(
                                label = "想结束话题倾向",
                                levelText = conclusion.closingLevel.label,
                                valueText = "$closePct%",
                                progress = output.closingProb * detailsProgress,
                                barColor = if (output.closingProb >= 0.45f) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.SlateSecondary,
                                valueColor = if (output.closingProb >= 0.45f) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.WarmGraphite,
                            )
                            ConsumerMetricProgressBar(
                                label = "话里有话倾向",
                                levelText = conclusion.sarcasmLevel.label,
                                valueText = "$sarcPct%",
                                progress = output.sarcasmProb * detailsProgress,
                                barColor = if (output.sarcasmProb >= 0.45f) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.SlateSecondary,
                                valueColor = if (output.sarcasmProb >= 0.45f) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.WarmGraphite,
                            )

                            HorizontalDivider(color = ZhiweiPalette.InkOutline)
                            Text(
                                text = if (proDataMode) {
                                    String.format(
                                        Locale.US,
                                        "本机模型 %s · %d 轮对话 · 仅作参考，不代表对方真实心意",
                                        output.modelVersion,
                                        output.turnCount,
                                    )
                                } else {
                                    "数值由本机模型直接算出，仅作参考。可在「我的 → 专业数据模式」设为默认展开。"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 17.sp),
                                color = ZhiweiPalette.StoneMuted,
                            )
                        }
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
            title = { Text("删除此条记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除这条记录（${conclusion.pattern.displayName}），清空后无法恢复，联系人信息会保留。",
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

private fun scoreLevelLabel(score: Float): String = when {
    score >= 70f -> "较高"
    score >= 48f -> "中等"
    else -> "偏低"
}

private fun computeTemperaturePosition(output: InferenceOutput, pattern: PatternId): Float {
    return when (pattern) {
        PatternId.CLEAR_BOUNDARY -> 0.08f
        PatternId.LOW_INVESTMENT -> if (output.engagementScore < 30f) 0.16f else 0.28f
        PatternId.MILD_PULLBACK -> 0.32f
        PatternId.WARM_CLOSING -> 0.50f
        PatternId.SARCASTIC_CONTRAST -> 0.46f
        PatternId.POLITE_STEADY -> 0.58f
        PatternId.RESTRAINED_CARE -> 0.74f
        PatternId.POSITIVE_MOMENTUM -> 0.78f
        PatternId.MUTUAL_INTIMACY -> 0.92f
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
                    text = "回复灵感助手",
                    style = MaterialTheme.typography.titleMedium,
                    color = ZhiweiPalette.CharcoalInk,
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (config.hasApiKey) ZhiweiPalette.CeladonContainer else ZhiweiPalette.OatContainer,
                ) {
                    Text(
                        text = if (config.hasApiKey) "按需联网" else "尚未配置",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (config.hasApiKey) ZhiweiPalette.OnCeladonContainer else ZhiweiPalette.WarmGraphite,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            if (!config.hasApiKey) {
                Text(
                    text = "已开启回复灵感助手，配置自定义接口后即可顺着当下氛围起草回复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.WarmGraphite,
                )
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ZhiweiPalette.SagePrimary.copy(alpha = 0.55f)),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("去「我的」配置", color = ZhiweiPalette.SagePrimary)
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
                            Text("检查接口配置", color = ZhiweiPalette.OnTerracottaContainer)
                        }
                    }
                }

                if (draftText.isNotEmpty()) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = onEditDraft,
                        label = { Text("参考回复（可直接修改）") },
                        minLines = 2,
                        maxLines = 5,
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
                            Text("正在起草…", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Text(
                                text = if (draftText.isEmpty()) "帮我想一句回复" else "换一句试试",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    if (draftText.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(draftText))
                                copiedNotice = true
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, ZhiweiPalette.SagePrimary.copy(alpha = 0.55f)),
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text(
                                text = if (copiedNotice) "已复制 ✓" else "复制草稿",
                                color = ZhiweiPalette.SagePrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}
