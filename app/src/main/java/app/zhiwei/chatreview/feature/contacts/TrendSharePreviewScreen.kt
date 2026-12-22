package app.zhiwei.chatreview.feature.contacts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.share.TrendShareModelBuilder
import app.zhiwei.chatreview.ui.components.InteractiveTrendChart
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.components.ZhiweiBrandBadge
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.components.rememberReduceMotion
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette

enum class TrendShareFormat(val shortLabel: String) {
    PNG("静态 PNG"),
    GIF("动图 GIF"),
}

@Composable
fun TrendSharePreviewScreen(
    contact: ContactProfile,
    recordsAscending: List<AnalysisRecord>,
    onBack: () -> Unit,
    onExportPngShare: (hideRealName: Boolean, useRelativeDays: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onExportGifShare: (hideRealName: Boolean, useRelativeDays: Boolean) -> Unit = { _, _ -> },
    isExportingGif: Boolean = false,
    initialFormat: TrendShareFormat = TrendShareFormat.PNG,
) {
    val reduceMotion = rememberReduceMotion()
    var hideRealName by rememberSaveable { mutableStateOf(true) }
    var useRelativeDays by rememberSaveable { mutableStateOf(true) }
    var selectedFormat by rememberSaveable { mutableStateOf(initialFormat) }
    val previewReveal = remember { Animatable(1f) }

    LaunchedEffect(selectedFormat, recordsAscending.size, reduceMotion) {
        if (selectedFormat == TrendShareFormat.GIF && !reduceMotion && recordsAscending.size >= 2) {
            previewReveal.snapTo(0f)
            previewReveal.animateTo(1f, animationSpec = tween(durationMillis = 1200, easing = LinearEasing))
        } else {
            previewReveal.snapTo(1f)
        }
    }

    val shareModel = remember(contact, recordsAscending) {
        TrendShareModelBuilder.build(contact, recordsAscending)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        topBar = {
            ZhiweiTopBar(
                title = "导出脱敏趋势图表",
                onBack = onBack,
                trailing = {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = ZhiweiPalette.CeladonContainer,
                        modifier = Modifier.padding(end = 10.dp),
                    ) {
                        Text(
                            text = selectedFormat.shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.OnCeladonContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(
                color = ZhiweiPalette.PaperSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Button(
                    onClick = {
                        when (selectedFormat) {
                            TrendShareFormat.PNG -> onExportPngShare(hideRealName, useRelativeDays)
                            TrendShareFormat.GIF -> onExportGifShare(hideRealName, useRelativeDays)
                        }
                    },
                    enabled = recordsAscending.isNotEmpty() && !isExportingGif,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ZhiweiPalette.SagePrimary,
                        contentColor = ZhiweiPalette.OnSagePrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    if (isExportingGif && selectedFormat == TrendShareFormat.GIF) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = ZhiweiPalette.OnSagePrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("正在生成趋势动图（GIF）…", style = MaterialTheme.typography.labelLarge)
                    } else {
                        val cta = when (selectedFormat) {
                            TrendShareFormat.PNG -> "保存或分享脱敏长图（PNG）"
                            TrendShareFormat.GIF -> "导出并分享趋势动图（GIF）"
                        }
                        Text(cta, style = MaterialTheme.typography.labelLarge)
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Preview Tray
            PaperCard(
                containerColor = ZhiweiPalette.OatContainer.copy(alpha = 0.75f),
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = 18.dp,
            ) {
                PaperCard(
                    modifier = Modifier.padding(12.dp),
                    containerColor = ZhiweiPalette.IvoryCard,
                    borderColor = ZhiweiPalette.InkOutline,
                    cornerRadius = 14.dp,
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ZhiweiBrandBadge(size = 22.dp)
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = "知微 · 好感度趋势卡",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                            }
                            if (hideRealName) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = ZhiweiPalette.CeladonContainer,
                                ) {
                                    Text(
                                        text = "已脱敏",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = ZhiweiPalette.OnCeladonContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (hideRealName) "某段关系的好感度趋势" else "与「${shareModel.contactRealName}」的好感度趋势",
                            style = MaterialTheme.typography.titleLarge,
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        Spacer(Modifier.height(2.dp))
                        val spanLabel = if (useRelativeDays) "第 1 天至第 ${shareModel.spanDays} 天" else "跨越 ${shareModel.spanDays} 天"
                        Text(
                            text = "共 ${shareModel.points.size} 次测算 · $spanLabel · ${shareModel.trendSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.WarmGraphite,
                        )

                        Spacer(Modifier.height(8.dp))

                        InteractiveTrendChart(
                            recordsAscending = recordsAscending,
                            selectedIndex = (recordsAscending.size - 1).coerceAtLeast(0),
                            onSelectIndex = {},
                            showWarmth = true,
                            showMovingAverage = false,
                            revealProgress = previewReveal.value,
                            useRelativeDays = useRelativeDays,
                        )

                        Spacer(Modifier.height(10.dp))

                        // 3-column summary metrics
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ZhiweiPalette.LinenLow)
                                .padding(vertical = 10.dp, horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            ShareStatCell("${shareModel.latestScore}", "最新好感度")
                            ShareStatCell(shareModel.latestPatternName, "当前形态")
                            val deltaStr = if (shareModel.firstToLatestDelta > 0) {
                                "+${shareModel.firstToLatestDelta}"
                            } else {
                                "${shareModel.firstToLatestDelta}"
                            }
                            ShareStatCell(deltaStr, "较首次变化")
                        }

                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = ZhiweiPalette.InkOutline)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "由知微本机离线生成 · ${ConclusionRuleEngine.BOUNDARY_DISCLAIMER}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.StoneMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            // Export format & privacy redaction controls
            PaperCard(
                containerColor = ZhiweiPalette.IvoryCard,
                borderColor = ZhiweiPalette.InkOutline,
                cornerRadius = 16.dp,
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("导出格式", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "支持静态高清 PNG 或曲线渐进动图 GIF",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.StoneMuted,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SoftTagChip(
                                text = "静态 PNG",
                                selected = selectedFormat == TrendShareFormat.PNG,
                                onClick = { selectedFormat = TrendShareFormat.PNG },
                            )
                            SoftTagChip(
                                text = "动图 GIF",
                                selected = selectedFormat == TrendShareFormat.GIF,
                                onClick = { selectedFormat = TrendShareFormat.GIF },
                            )
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = ZhiweiPalette.InkOutline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("隐藏原备注名（默认开启）", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "已替换为「某段关系」，防止熟人识别",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.StoneMuted,
                            )
                        }
                        Switch(
                            checked = hideRealName,
                            onCheckedChange = { hideRealName = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = ZhiweiPalette.SagePrimary),
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = ZhiweiPalette.InkOutline)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("使用相对天数（第 1 天…）", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "隐藏具体月日，进一步保护隐私",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.StoneMuted,
                            )
                        }
                        Switch(
                            checked = useRelativeDays,
                            onCheckedChange = { useRelativeDays = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = ZhiweiPalette.SagePrimary),
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = ZhiweiPalette.InkOutline)

                    Text(
                        text = "分享图物理隔离聊天原文与备忘，绝不带入文字内容。",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShareStatCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = ZhiweiPalette.SagePrimary,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = ZhiweiPalette.WarmGraphite,
        )
    }
}
