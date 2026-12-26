package app.zhiwei.chatreview.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.ModelAssetStatus
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.ui.components.InitialAvatar
import app.zhiwei.chatreview.ui.components.MiniSparkline
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.ZhiweiBottomNavBar
import app.zhiwei.chatreview.ui.components.ZhiweiBottomTab
import app.zhiwei.chatreview.ui.components.ZhiweiBrandBadge
import app.zhiwei.chatreview.ui.components.ZhiweiMotion
import app.zhiwei.chatreview.ui.components.rememberReduceMotion
import app.zhiwei.chatreview.ui.components.zhiweiPressScale
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import app.zhiwei.chatreview.ui.theme.ZhiweiRadii
import app.zhiwei.chatreview.ui.theme.ZhiweiSpacing
import java.util.concurrent.TimeUnit

@Composable
fun ImportScreen(
    recentContacts: List<ContactSummary>,
    totalContactCount: Int,
    modelStatus: ModelAssetStatus?,
    isOcrProcessing: Boolean,
    errorBanner: String?,
    onDismissError: () -> Unit,
    onPickScreenshots: () -> Unit,
    onSubmitPastedText: (String) -> Unit,
    onOpenContacts: () -> Unit,
    onOpenContactDetail: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onSelectBottomTab: (ZhiweiBottomTab) -> Unit = { tab ->
        when (tab) {
            ZhiweiBottomTab.INTERPRET -> Unit
            ZhiweiBottomTab.CONTACTS -> onOpenContacts()
            ZhiweiBottomTab.MINE -> onOpenSettings()
        }
    },
    showBottomBar: Boolean = true,
) {
    var showPasteDialog by rememberSaveable { mutableStateOf(false) }
    var pasteDraft by rememberSaveable { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
        bottomBar = {
            if (showBottomBar) {
                ZhiweiBottomNavBar(
                    selectedTab = ZhiweiBottomTab.INTERPRET,
                    onSelectTab = onSelectBottomTab,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            // Minimalist Brand Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ZhiweiBrandBadge(size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "知微",
                        style = MaterialTheme.typography.headlineSmall,
                        color = ZhiweiPalette.CharcoalInk,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(ZhiweiPalette.SagePrimary),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "纯本地 · 不上传",
                        style = MaterialTheme.typography.labelMedium,
                        color = ZhiweiPalette.StoneMuted,
                    )
                }
            }

            if (errorBanner != null) {
                Spacer(Modifier.height(12.dp))
                PaperCard(
                    containerColor = ZhiweiPalette.TerracottaContainer,
                    borderColor = ZhiweiPalette.TerracottaRisk.copy(alpha = 0.5f),
                    cornerRadius = 12.dp,
                    onClick = onDismissError,
                ) {
                    Text(
                        text = errorBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.OnTerracottaContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            // Only show a gentle banner if the on-device model actually failed to initialize
            if (modelStatus != null && !modelStatus.isReady && !modelStatus.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                PaperCard(
                    containerColor = ZhiweiPalette.TerracottaContainer.copy(alpha = 0.7f),
                    borderColor = ZhiweiPalette.TerracottaRisk.copy(alpha = 0.4f),
                    cornerRadius = 12.dp,
                    onClick = { onSelectBottomTab(ZhiweiBottomTab.MINE) },
                ) {
                    Text(
                        text = "本机分析组件初始化异常，点此前往「我的」查看诊断",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.OnTerracottaContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Primary Hero Import Card (one-screen direct CTA)
            PaperCard(
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = ZhiweiRadii.Hero,
            ) {
                val ctaInteractionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    ZhiweiPalette.GlowPositive.copy(alpha = 0.42f),
                                    ZhiweiPalette.IvoryCard,
                                    ZhiweiPalette.IvoryCard,
                                ),
                            ),
                        )
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DualBubbleIllustration()
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "发张聊天截图\n看看这段聊得怎么样",
                        style = MaterialTheme.typography.headlineSmall,
                        color = ZhiweiPalette.CharcoalInk,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "支持微信单张或多张截图，看完自动清理临时图",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.WarmGraphite,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(18.dp))

                    Button(
                        onClick = onPickScreenshots,
                        enabled = !isOcrProcessing,
                        interactionSource = ctaInteractionSource,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .zhiweiPressScale(
                                interactionSource = ctaInteractionSource,
                                enabled = !isOcrProcessing,
                                targetScale = 0.96f,
                            ),
                        shape = RoundedCornerShape(ZhiweiRadii.Pill),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ZhiweiPalette.SagePrimary,
                            contentColor = ZhiweiPalette.OnSagePrimary,
                        ),
                    ) {
                        if (isOcrProcessing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = ZhiweiPalette.OnSagePrimary,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("正在本机识别气泡…", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Text("选聊天截图", style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp))
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "也可以在微信或相册里直接「分享到知微」",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.StoneMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(Modifier.height(ZhiweiSpacing.CardGap))

            // Secondary lightweight entry: Paste or input text
            PaperCard(
                containerColor = ZhiweiPalette.LinenLow,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = ZhiweiRadii.Card,
                onClick = { showPasteDialog = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = null,
                            tint = ZhiweiPalette.WarmGraphite,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "粘贴文字或手动输入",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                    }
                    Text(
                        text = "去输入 ›",
                        style = MaterialTheme.typography.labelLarge,
                        color = ZhiweiPalette.SagePrimary,
                    )
                }
            }

            // Recent contacts quick strip (consumer temperature words only, zero scores)
            if (recentContacts.isNotEmpty()) {
                Spacer(Modifier.height(ZhiweiSpacing.SectionGap))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "最近关注",
                        style = MaterialTheme.typography.titleMedium,
                        color = ZhiweiPalette.CharcoalInk,
                    )
                    Text(
                        text = "全部关系 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = ZhiweiPalette.SagePrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenContacts)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                val visibleRecent = recentContacts.take(2)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    visibleRecent.forEach { summary ->
                        RecentContactTemperatureCard(
                            summary = summary,
                            onClick = { onOpenContactDetail(summary.contact.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (visibleRecent.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showPasteDialog) {
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = {
                Text("粘贴文字或手动输入", style = MaterialTheme.typography.titleLarge)
            },
            text = {
                Column(modifier = Modifier.imePadding()) {
                    Text(
                        text = "支持粘贴微信合并转发记录，或每行用「我：」「对方：」区分说话人；未识别的格式会自动进入核对页确认。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = pasteDraft,
                        onValueChange = { pasteDraft = it },
                        placeholder = {
                            Text("我：周末有空一起看展吗？\n对方：好呀，下午比较方便")
                        },
                        minLines = 5,
                        maxLines = 9,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (pasteDraft.isNotBlank()) {
                            onSubmitPastedText(pasteDraft)
                            pasteDraft = ""
                            showPasteDialog = false
                        }
                    },
                    enabled = pasteDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("去核对对话")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }
}

@Composable
private fun DualBubbleIllustration() {
    val reduceMotion = rememberReduceMotion()
    val waveReveal = remember(reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            waveReveal.snapTo(1f)
        } else {
            waveReveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 680,
                    easing = ZhiweiMotion.EmphasizedDecelerate,
                ),
            )
        }
    }
    Box(
        modifier = Modifier
            .size(width = 92.dp, height = 56.dp)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val leftTopLeft = Offset(4.dp.toPx(), 4.dp.toPx())
                val leftSize = Size(w * 0.56f, h * 0.54f)
                val corner = CornerRadius(12.dp.toPx())
                val leftStroke = Stroke(1.3.dp.toPx())
                val line1Start = Offset(15.dp.toPx(), 15.dp.toPx())
                val line1End = Offset(36.dp.toPx(), 15.dp.toPx())
                val line2Start = Offset(15.dp.toPx(), 22.dp.toPx())
                val line2End = Offset(28.dp.toPx(), 22.dp.toPx())
                val lineStrokeW = 2.dp.toPx()

                val rx = w * 0.36f
                val ry = h * 0.36f
                val rw = w * 0.60f
                val rh = h * 0.56f
                val rightTopLeft = Offset(rx, ry)
                val rightSize = Size(rw, rh)
                val rightStroke = Stroke(1.5.dp.toPx())
                val waveStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                val wave = Path().apply {
                    val wy = ry + rh * 0.54f
                    moveTo(rx + rw * 0.20f, wy + 2.dp.toPx())
                    cubicTo(
                        rx + rw * 0.34f, wy - 7.dp.toPx(),
                        rx + rw * 0.46f, wy + 7.dp.toPx(),
                        rx + rw * 0.62f, wy - 2.dp.toPx(),
                    )
                    cubicTo(
                        rx + rw * 0.70f, wy - 5.dp.toPx(),
                        rx + rw * 0.76f, wy - 1.dp.toPx(),
                        rx + rw * 0.80f, wy - 2.dp.toPx(),
                    )
                }
                val pathMeasure = PathMeasure().apply { setPath(wave, false) }
                val waveLen = pathMeasure.length
                val partial = Path()

                onDrawBehind {
                    drawRoundRect(
                        color = ZhiweiPalette.LinenLow,
                        topLeft = leftTopLeft,
                        size = leftSize,
                        cornerRadius = corner,
                    )
                    drawRoundRect(
                        color = ZhiweiPalette.InkStrongOutline,
                        topLeft = leftTopLeft,
                        size = leftSize,
                        cornerRadius = corner,
                        style = leftStroke,
                    )
                    drawLine(
                        color = ZhiweiPalette.StoneMuted,
                        start = line1Start,
                        end = line1End,
                        strokeWidth = lineStrokeW,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = ZhiweiPalette.StoneMuted,
                        start = line2Start,
                        end = line2End,
                        strokeWidth = lineStrokeW,
                        cap = StrokeCap.Round,
                    )

                    drawRoundRect(
                        color = ZhiweiPalette.GlowPositive,
                        topLeft = rightTopLeft,
                        size = rightSize,
                        cornerRadius = corner,
                    )
                    drawRoundRect(
                        color = ZhiweiPalette.SagePrimary,
                        topLeft = rightTopLeft,
                        size = rightSize,
                        cornerRadius = corner,
                        style = rightStroke,
                    )
                    val progress = waveReveal.value.coerceIn(0f, 1f)
                    if (progress >= 0.99f) {
                        drawPath(path = wave, color = ZhiweiPalette.SagePrimary, style = waveStroke)
                    } else if (progress > 0f) {
                        partial.rewind()
                        pathMeasure.getSegment(0f, waveLen * progress, partial, true)
                        drawPath(path = partial, color = ZhiweiPalette.SagePrimary, style = waveStroke)
                    }
                }
            },
    )
}

@Composable
private fun RecentContactTemperatureCard(
    summary: ContactSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest = summary.latestRecord
    val delta = summary.latestDelta
    val statusColor = when {
        latest == null -> ZhiweiPalette.StoneMuted
        latest.patternId.tone == ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
        delta != null && delta >= 3 -> ZhiweiPalette.SagePrimary
        latest.patternId.tone == ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
        else -> ZhiweiPalette.SlateSecondary
    }
    val statusLabel = when {
        latest == null -> "待记录"
        latest.patternId.tone == ToneCategory.RISK -> "有点客套"
        delta != null && delta >= 3 -> "正在升温"
        delta != null && delta <= -4 -> "有点降温"
        latest.patternId.tone == ToneCategory.POSITIVE -> "氛围不错"
        else -> "平稳日常"
    }
    val relativeTime = latest?.let { formatRelativeDaysShort(it.happenedAtMs) } ?: "新建"

    PaperCard(
        modifier = modifier,
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = ZhiweiPalette.InkOutline,
        cornerRadius = 16.dp,
        onClick = onClick,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InitialAvatar(
                    name = summary.contact.displayName,
                    colorIndex = summary.contact.avatarColorIndex,
                    size = 34.dp,
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.contact.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ZhiweiPalette.CharcoalInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${summary.contact.relationTag.label} · $relativeTime",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.StoneMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = ZhiweiPalette.InkOutline.copy(alpha = 0.7f))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = statusColor,
                        maxLines = 1,
                    )
                }
                if (summary.recentScores.isNotEmpty()) {
                    MiniSparkline(
                        scores = summary.recentScores,
                        accentColor = statusColor,
                        modifier = Modifier
                            .width(38.dp)
                            .height(18.dp),
                    )
                }
            }
        }
    }
}

private fun formatRelativeDaysShort(timestampMs: Long): String {
    val diffDays = TimeUnit.MILLISECONDS.toDays((System.currentTimeMillis() - timestampMs).coerceAtLeast(0L))
    return when {
        diffDays <= 0L -> "今天"
        diffDays == 1L -> "昨天"
        diffDays <= 14L -> "${diffDays}天前"
        else -> "较早"
    }
}
