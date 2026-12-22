package app.zhiwei.chatreview.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.ModelAssetStatus
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.ui.components.InitialAvatar
import app.zhiwei.chatreview.ui.components.OfflineTrustBanner
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.ZhiweiBrandBadge
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import kotlin.math.roundToInt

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
) {
    var showPasteDialog by rememberSaveable { mutableStateOf(false) }
    var pasteDraft by rememberSaveable { mutableStateOf("") }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            // Top Brand Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZhiweiBrandBadge(size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "知微",
                            style = MaterialTheme.typography.headlineSmall,
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "好感度显示器",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.StoneMuted,
                            modifier = Modifier.padding(bottom = 3.dp),
                        )
                    }
                }
                Surface(
                    onClick = onOpenContacts,
                    shape = RoundedCornerShape(999.dp),
                    color = ZhiweiPalette.LinenLow,
                    border = BorderStroke(1.dp, ZhiweiPalette.InkOutline),
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (totalContactCount > 0) "档案 ($totalContactCount)" else "档案",
                            style = MaterialTheme.typography.labelLarge,
                            color = ZhiweiPalette.CharcoalInk,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "设置与隐私",
                        tint = ZhiweiPalette.WarmGraphite,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            OfflineTrustBanner()

            if (errorBanner != null) {
                Spacer(Modifier.height(10.dp))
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

            Spacer(Modifier.height(14.dp))

            // Primary Hero Import Card
            PaperCard(
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = 20.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DualBubbleIllustration()
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "导入微信聊天截图",
                        style = MaterialTheme.typography.headlineSmall,
                        color = ZhiweiPalette.CharcoalInk,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "端侧自动整理对话气泡与发言角色，不索取整库相册权限，退出即清临时图",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.WarmGraphite,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))

                    Button(
                        onClick = onPickScreenshots,
                        enabled = !isOcrProcessing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(999.dp),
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
                            Text("选择聊天截图", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "支持微信转发聊天记录，或在相册里「分享到知微」",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.StoneMuted,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // Secondary card: Paste or input dialogue
            PaperCard(
                containerColor = ZhiweiPalette.LinenLow,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = 16.dp,
                onClick = { showPasteDialog = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = null,
                                tint = ZhiweiPalette.SagePrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "粘贴或输入对话",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = ZhiweiPalette.CharcoalInk,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "直接粘贴聊天文本或手动录入多轮对话",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.WarmGraphite,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "输入 ›",
                        style = MaterialTheme.typography.labelLarge,
                        color = ZhiweiPalette.SagePrimary,
                    )
                }
            }

            // Recent contacts quick strip (only shown when >= 1 contact exists)
            if (recentContacts.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "最近档案 · 点击看趋势",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ZhiweiPalette.CharcoalInk,
                    )
                    Text(
                        text = "全部 $totalContactCount 人 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = ZhiweiPalette.SagePrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenContacts)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    recentContacts.take(3).forEach { summary ->
                        RecentContactTile(
                            summary = summary,
                            onClick = { onOpenContactDetail(summary.contact.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat((3 - recentContacts.take(3).size).coerceAtLeast(0)) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Quiet local model readiness footnote
            val statusText = when {
                modelStatus == null -> "正在初始化本机 W4A32 模型…"
                modelStatus.isReady -> "端侧模型就绪 · ${modelStatus.vocabSize} 词表 · 纯本机运行"
                else -> "模型加载异常：${modelStatus.errorMessage ?: "请前往设置诊断"}"
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = ZhiweiPalette.StoneMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showPasteDialog) {
        AlertDialog(
            onDismissRequest = { showPasteDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = {
                Text("粘贴或输入对话", style = MaterialTheme.typography.titleLarge)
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
                    Text("进入气泡核对")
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
    Canvas(modifier = Modifier.size(width = 86.dp, height = 52.dp)) {
        val w = size.width
        val h = size.height
        // Left soft bubble
        drawRoundRect(
            color = ZhiweiPalette.LinenLow,
            topLeft = Offset(2.dp.toPx(), 4.dp.toPx()),
            size = Size(w * 0.56f, h * 0.52f),
            cornerRadius = CornerRadius(10.dp.toPx()),
        )
        drawRoundRect(
            color = ZhiweiPalette.InkStrongOutline,
            topLeft = Offset(2.dp.toPx(), 4.dp.toPx()),
            size = Size(w * 0.56f, h * 0.52f),
            cornerRadius = CornerRadius(10.dp.toPx()),
            style = Stroke(1.2.dp.toPx()),
        )
        drawLine(
            color = ZhiweiPalette.StoneMuted,
            start = Offset(12.dp.toPx(), 14.dp.toPx()),
            end = Offset(34.dp.toPx(), 14.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = ZhiweiPalette.StoneMuted,
            start = Offset(12.dp.toPx(), 21.dp.toPx()),
            end = Offset(26.dp.toPx(), 21.dp.toPx()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )

        // Right celadon bubble
        drawRoundRect(
            color = ZhiweiPalette.CeladonContainer,
            topLeft = Offset(w * 0.38f, h * 0.42f),
            size = Size(w * 0.58f, h * 0.52f),
            cornerRadius = CornerRadius(10.dp.toPx()),
        )
        drawRoundRect(
            color = ZhiweiPalette.SagePrimary.copy(alpha = 0.55f),
            topLeft = Offset(w * 0.38f, h * 0.42f),
            size = Size(w * 0.58f, h * 0.52f),
            cornerRadius = CornerRadius(10.dp.toPx()),
            style = Stroke(1.2.dp.toPx()),
        )
        drawLine(
            color = ZhiweiPalette.SagePrimary,
            start = Offset(w * 0.48f, h * 0.62f),
            end = Offset(w * 0.82f, h * 0.62f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = ZhiweiPalette.SagePrimary,
            start = Offset(w * 0.48f, h * 0.76f),
            end = Offset(w * 0.70f, h * 0.76f),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )

        // Accent plus dot
        val plusCenter = Offset(w * 0.82f, 10.dp.toPx())
        drawCircle(color = ZhiweiPalette.TerracottaContainer, radius = 8.dp.toPx(), center = plusCenter)
        drawCircle(
            color = ZhiweiPalette.TerracottaRisk,
            radius = 8.dp.toPx(),
            center = plusCenter,
            style = Stroke(1.2.dp.toPx()),
        )
        drawLine(
            color = ZhiweiPalette.TerracottaRisk,
            start = Offset(plusCenter.x - 3.5.dp.toPx(), plusCenter.y),
            end = Offset(plusCenter.x + 3.5.dp.toPx(), plusCenter.y),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = ZhiweiPalette.TerracottaRisk,
            start = Offset(plusCenter.x, plusCenter.y - 3.5.dp.toPx()),
            end = Offset(plusCenter.x, plusCenter.y + 3.5.dp.toPx()),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun RecentContactTile(
    summary: ContactSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest = summary.latestRecord
    val scoreColor = when (latest?.patternId?.tone) {
        ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
        ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
        else -> ZhiweiPalette.SlateSecondary
    }
    val delta = summary.latestDelta
    val deltaText = when {
        delta == null -> null
        delta > 0 -> "↗ +$delta"
        delta < 0 -> "↘ $delta"
        else -> "→ 0"
    }

    PaperCard(
        modifier = modifier,
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = ZhiweiPalette.InkOutline,
        cornerRadius = 14.dp,
        onClick = onClick,
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InitialAvatar(
                    name = summary.contact.displayName,
                    colorIndex = summary.contact.avatarColorIndex,
                    size = 24.dp,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = summary.contact.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = ZhiweiPalette.CharcoalInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = latest?.engagementScore?.roundToInt()?.toString() ?: "—",
                    style = MaterialTheme.typography.headlineSmall,
                    color = scoreColor,
                )
                if (deltaText != null) {
                    Text(
                        text = deltaText,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if ((delta ?: 0) < 0) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.SagePrimary,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = latest?.patternId?.displayName ?: "待记录",
                style = MaterialTheme.typography.labelSmall,
                color = ZhiweiPalette.StoneMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
