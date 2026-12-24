package app.zhiwei.chatreview.feature.contacts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.StorageMode
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.core.share.TrendShareModelBuilder
import app.zhiwei.chatreview.ui.components.InitialAvatar
import app.zhiwei.chatreview.ui.components.InteractiveTrendChart
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.components.TonePill
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.components.rememberReduceMotion
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@Composable
fun ContactDetailScreen(
    contact: ContactProfile,
    recordsAscending: List<AnalysisRecord>,
    allContacts: List<ContactSummary>,
    storageMode: StorageMode,
    onBack: () -> Unit,
    onOpenSharePreview: () -> Unit,
    onOpenRecordDetail: (AnalysisRecord) -> Unit,
    onUpdateContact: (newName: String, newTag: RelationTag, aliases: List<String>, note: String?) -> Unit,
    onDeleteContact: () -> Unit,
    onDeleteRecord: (String) -> Unit,
    onReassignRecord: (recordId: String, targetContactId: String, happenedAtMs: Long, memo: String?) -> Unit,
    modifier: Modifier = Modifier,
    onClearContactRecords: () -> Unit = {},
) {
    val reduceMotion = rememberReduceMotion()
    val scope = rememberCoroutineScope()

    var showWarmth by remember { mutableStateOf(true) }
    var showMovingAvg by remember { mutableStateOf(false) }
    var selectedIdx by remember(recordsAscending.size) {
        mutableIntStateOf((recordsAscending.size - 1).coerceAtLeast(0))
    }
    var isPlaying by remember { mutableStateOf(false) }
    val revealProgress = remember { Animatable(if (reduceMotion) 1f else 0f) }

    var showMenu by remember { mutableStateOf(false) }
    var showEditContactDialog by remember { mutableStateOf(false) }
    var showDeleteContactDialog by remember { mutableStateOf(false) }
    var showClearRecordsDialog by remember { mutableStateOf(false) }
    var recordToManage by remember { mutableStateOf<AnalysisRecord?>(null) }
    var recordPendingDelete by remember { mutableStateOf<AnalysisRecord?>(null) }

    // Initial subtle entry reveal (~500ms), or instant if Reduce Motion is enabled
    LaunchedEffect(recordsAscending.size, reduceMotion) {
        if (reduceMotion || recordsAscending.size <= 1) {
            revealProgress.snapTo(1f)
        } else {
            revealProgress.snapTo(0f)
            revealProgress.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = LinearEasing))
        }
    }

    val spanDays = remember(recordsAscending) {
        if (recordsAscending.size < 2) 1
        else maxOf(
            1,
            TimeUnit.MILLISECONDS.toDays(
                recordsAscending.last().happenedAtMs - recordsAscending.first().happenedAtMs,
            ).toInt() + 1,
        )
    }
    val trendSummary = remember(recordsAscending) {
        TrendShareModelBuilder.computeTrendSummary(recordsAscending)
    }
    val dateFmt = remember { SimpleDateFormat("MM/dd", Locale.US) }
    val recordsDesc = remember(recordsAscending) { recordsAscending.asReversed() }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        topBar = {
            ZhiweiTopBar(
                title = "档案详情",
                onBack = onBack,
                trailing = {
                    if (recordsAscending.isNotEmpty()) {
                        Surface(
                            onClick = onOpenSharePreview,
                            shape = RoundedCornerShape(999.dp),
                            color = ZhiweiPalette.LinenLow,
                            border = BorderStroke(1.dp, ZhiweiPalette.InkOutline),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                        ) {
                            Text(
                                text = "导出分享",
                                style = MaterialTheme.typography.labelLarge,
                                color = ZhiweiPalette.CharcoalInk,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "更多操作", tint = ZhiweiPalette.WarmGraphite)
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("编辑名称与别名") },
                                onClick = {
                                    showMenu = false
                                    showEditContactDialog = true
                                },
                            )
                            if (recordsAscending.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("清空该联系人全部记录（保留档案）", color = ZhiweiPalette.CinnabarError) },
                                    onClick = {
                                        showMenu = false
                                        showClearRecordsDialog = true
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("删除该联系人档案", color = ZhiweiPalette.CinnabarError) },
                                onClick = {
                                    showMenu = false
                                    showDeleteContactDialog = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Contact Header
            item(key = "contact_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InitialAvatar(
                        name = contact.displayName,
                        colorIndex = contact.avatarColorIndex,
                        size = 48.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = contact.displayName,
                                style = MaterialTheme.typography.headlineSmall,
                                color = ZhiweiPalette.CharcoalInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            SoftTagChip(
                                text = if (contact.isGroupChat) "群聊" else contact.relationTag.label,
                                selected = true,
                            )
                            if (contact.aliases.isNotEmpty()) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "别名：${contact.aliases.joinToString("、")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ZhiweiPalette.StoneMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = "${recordsAscending.size} 次测算 · 跨越 $spanDays 天 · $trendSummary",
                            style = MaterialTheme.typography.bodySmall.copy(
                                lineHeight = 18.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = ZhiweiPalette.WarmGraphite,
                        )
                    }
                }
            }

            // Trend Card (tiered cold-start handling: 0 / 1 / 2 / 3+)
            item(key = "trend_card") {
                PaperCard(
                    containerColor = ZhiweiPalette.IvoryCard,
                    borderColor = ZhiweiPalette.InkOutline,
                    cornerRadius = 18.dp,
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
                        when (recordsAscending.size) {
                            0 -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text("归档第一段好感度记录", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "从首页完成好感度测算后归档到此联系人，即可开始追踪长期好感度趋势。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ZhiweiPalette.WarmGraphite,
                                    )
                                }
                            }
                            1 -> {
                                val only = recordsAscending.first()
                                Text("当前水位基准（1 次记录）", style = MaterialTheme.typography.labelLarge, color = ZhiweiPalette.WarmGraphite)
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(verticalAlignment = Alignment.Bottom) {
                                        Text(
                                            text = "${only.engagementScore.roundToInt()}",
                                            style = MaterialTheme.typography.displaySmall,
                                            color = ZhiweiPalette.SagePrimary,
                                        )
                                        Text(
                                            text = " / 100",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ZhiweiPalette.StoneMuted,
                                            modifier = Modifier.padding(bottom = 6.dp),
                                        )
                                    }
                                    TonePill(text = only.patternId.displayName, tone = only.patternId.tone)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "再记录 1 次即可连成趋势线，满 3 次解锁「▶ 播放历程」动态回放。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ZhiweiPalette.StoneMuted,
                                )
                            }
                            else -> {
                                // Top controls: 推进主分 / 表面温度 / 平滑 (scrollable) + 播放历程 (single-line)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SoftTagChip(text = "━ 好感度", selected = true)
                                        SoftTagChip(
                                            text = "┄ 温度",
                                            selected = showWarmth,
                                            backgroundColor = if (showWarmth) ZhiweiPalette.TerracottaContainer else ZhiweiPalette.LinenLow,
                                            contentColor = if (showWarmth) ZhiweiPalette.OnTerracottaContainer else ZhiweiPalette.WarmGraphite,
                                            borderColor = if (showWarmth) ZhiweiPalette.TerracottaRisk.copy(alpha = 0.45f) else ZhiweiPalette.InkOutline,
                                            onClick = { showWarmth = !showWarmth },
                                        )
                                        if (recordsAscending.size >= 5) {
                                            SoftTagChip(
                                                text = "平滑",
                                                selected = showMovingAvg,
                                                onClick = { showMovingAvg = !showMovingAvg },
                                            )
                                        }
                                    }

                                    if (recordsAscending.size >= 3) {
                                        Surface(
                                            onClick = {
                                                if (isPlaying) {
                                                    isPlaying = false
                                                    scope.launch { revealProgress.snapTo(1f) }
                                                } else if (reduceMotion) {
                                                    selectedIdx = recordsAscending.lastIndex
                                                    scope.launch { revealProgress.snapTo(1f) }
                                                } else {
                                                    isPlaying = true
                                                    scope.launch {
                                                        val totalMs = (recordsAscending.size * 520).coerceIn(2500, 6000)
                                                        revealProgress.snapTo(0f)
                                                        selectedIdx = 0
                                                        revealProgress.animateTo(
                                                            targetValue = 1f,
                                                            animationSpec = tween(totalMs, easing = LinearEasing),
                                                        ) {
                                                            val cur = (value * (recordsAscending.size - 1)).roundToInt()
                                                                .coerceIn(0, recordsAscending.lastIndex)
                                                            selectedIdx = cur
                                                        }
                                                        selectedIdx = recordsAscending.lastIndex
                                                        isPlaying = false
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            color = ZhiweiPalette.SagePrimary,
                                        ) {
                                            Text(
                                                text = if (isPlaying) "■ 停止" else "▶ 播放历程",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = ZhiweiPalette.OnSagePrimary,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.height(10.dp))

                                // Cursor readout strip synced with selected node
                                val activeIdx = selectedIdx.coerceIn(0, recordsAscending.lastIndex)
                                val activeRec = recordsAscending[activeIdx]
                                val prevRec = if (activeIdx > 0) recordsAscending[activeIdx - 1] else null
                                val diffText = prevRec?.let {
                                    val d = activeRec.engagementScore.roundToInt() - it.engagementScore.roundToInt()
                                    if (d >= 0) "较上次 +$d" else "较上次 $d"
                                } ?: "首次记录"

                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ZhiweiPalette.LinenLow.copy(alpha = 0.8f),
                                    border = BorderStroke(1.dp, ZhiweiPalette.InkOutline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenRecordDetail(activeRec) },
                                ) {
                                    val activeScoreColor = when (activeRec.patternId.tone) {
                                        ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
                                        ToneCategory.NEUTRAL -> ZhiweiPalette.SlateSecondary
                                        ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
                                    }
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = dateFmt.format(Date(activeRec.happenedAtMs)),
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontFeatureSettings = "tnum",
                                                ),
                                                color = ZhiweiPalette.WarmGraphite,
                                                maxLines = 1,
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            Text(
                                                text = "${activeRec.engagementScore.roundToInt()} 分",
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontSize = 17.sp,
                                                    lineHeight = 20.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    fontFeatureSettings = "tnum",
                                                ),
                                                color = activeScoreColor,
                                                maxLines = 1,
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            TonePill(
                                                text = activeRec.patternId.displayName,
                                                tone = activeRec.patternId.tone,
                                                leadingDot = false,
                                            )
                                        }
                                        Text(
                                            text = "$diffText · 温度 ${activeRec.warmthScore.roundToInt()}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = ZhiweiPalette.WarmGraphite,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }

                                if (recordsAscending.size == 2) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "样本较少（2 次），趋势尚不稳定，满 3 次解锁历程回放。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ZhiweiPalette.StoneMuted,
                                    )
                                }

                                Spacer(Modifier.height(8.dp))

                                InteractiveTrendChart(
                                    recordsAscending = recordsAscending,
                                    selectedIndex = activeIdx,
                                    onSelectIndex = { selectedIdx = it },
                                    showWarmth = showWarmth,
                                    showMovingAverage = showMovingAvg,
                                    revealProgress = revealProgress.value,
                                )

                                Spacer(Modifier.height(6.dp))

                                // Legend strip
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    LegendItem("正常对话", ZhiweiPalette.SagePrimary, hollow = false)
                                    LegendItem("短片段(降权)", ZhiweiPalette.SlateSecondary, hollow = true)
                                    LegendItem("风险拐点", ZhiweiPalette.TerracottaRisk, hollow = false)
                                }
                            }
                        }
                    }
                }
            }

            // History list header (extra top separation to bind visually to list below)
            item(key = "records_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "历次好感度记录",
                        style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.1.sp),
                        color = ZhiweiPalette.CharcoalInk,
                    )
                    Text(
                        text = if (storageMode == StorageMode.METRICS_ONLY) "仅存指标 · 不含原文" else "已加密存原文",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.StoneMuted,
                    )
                }
            }

            itemsIndexed(recordsDesc, key = { _, rec -> rec.id }) { _, rec ->
                val scoreBg = when (rec.patternId.tone) {
                    ToneCategory.POSITIVE -> ZhiweiPalette.CeladonContainer
                    ToneCategory.RISK -> ZhiweiPalette.TerracottaContainer
                    ToneCategory.NEUTRAL -> ZhiweiPalette.SlateContainer
                }
                val scoreFg = when (rec.patternId.tone) {
                    ToneCategory.POSITIVE -> ZhiweiPalette.OnCeladonContainer
                    ToneCategory.RISK -> ZhiweiPalette.OnTerracottaContainer
                    ToneCategory.NEUTRAL -> ZhiweiPalette.OnSlateContainer
                }

                PaperCard(
                    containerColor = ZhiweiPalette.IvoryCard,
                    borderColor = ZhiweiPalette.InkOutline,
                    cornerRadius = 14.dp,
                    onClick = { onOpenRecordDetail(rec) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(scoreBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${rec.engagementScore.roundToInt()}",
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFeatureSettings = "tnum",
                                ),
                                color = scoreFg,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = rec.patternId.displayName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${dateFmt.format(Date(rec.happenedAtMs))} · ${rec.turnCount} 轮",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = ZhiweiPalette.StoneMuted,
                                )
                            }
                            if (!rec.memo.isNullOrBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = rec.memo,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = ZhiweiPalette.WarmGraphite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        TextButton(onClick = { recordToManage = rec }) {
                            Text("管理", style = MaterialTheme.typography.labelMedium, color = ZhiweiPalette.WarmGraphite)
                        }
                        IconButton(
                            onClick = { recordPendingDelete = rec },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "删除该条记录",
                                tint = ZhiweiPalette.StoneMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditContactDialog) {
        var nameDraft by remember(contact) { mutableStateOf(contact.displayName) }
        var tagDraft by remember(contact) { mutableStateOf(contact.relationTag) }
        var aliasDraft by remember(contact) { mutableStateOf(contact.aliases.joinToString(", ")) }
        var noteDraft by remember(contact) { mutableStateOf(contact.note.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditContactDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("编辑联系人档案", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("名称（改名后旧名自动保留为别名）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = aliasDraft,
                        onValueChange = { aliasDraft = it },
                        label = { Text("关联备注/曾用名（逗号分隔）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RelationTag.entries.forEach { t ->
                            SoftTagChip(text = t.label, selected = tagDraft == t, onClick = { tagDraft = t })
                        }
                    }
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        label = { Text("简短备注（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (nameDraft.isNotBlank()) {
                            val parsedAliases = aliasDraft.split(",", "，", "、")
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                            onUpdateContact(nameDraft.trim(), tagDraft, parsedAliases, noteDraft.trim().takeIf { it.isNotEmpty() })
                            showEditContactDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditContactDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }

    if (showClearRecordsDialog) {
        AlertDialog(
            onDismissRequest = { showClearRecordsDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("清空该联系人全部记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除「${contact.displayName}」名下全部 ${recordsAscending.size} 条历史记录，并擦除数据库空闲页；联系人名称与别名会保留。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZhiweiPalette.WarmGraphite,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearRecordsDialog = false
                        onClearContactRecords()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.CinnabarError),
                ) {
                    Text("确认清空记录")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearRecordsDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }

    if (showDeleteContactDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteContactDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("确认删除档案？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除「${contact.displayName}」及其名下全部 ${recordsAscending.size} 条好感度记录，并擦除数据库空闲页，不可恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZhiweiPalette.WarmGraphite,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteContactDialog = false
                        onDeleteContact()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.CinnabarError),
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteContactDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }

    val managing = recordToManage
    if (managing != null) {
        var targetId by remember(managing.id) { mutableStateOf(managing.contactId ?: contact.id) }
        var memoDraft by remember(managing.id) { mutableStateOf(managing.memo.orEmpty()) }
        var dayDelta by remember(managing.id) { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { recordToManage = null },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("管理单条记录", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("归属联系人", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        allContacts.forEach { s ->
                            SoftTagChip(
                                text = s.contact.displayName,
                                selected = targetId == s.contact.id,
                                onClick = { targetId = s.contact.id },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val adjusted = managing.happenedAtMs + TimeUnit.DAYS.toMillis(dayDelta.toLong())
                        Text(
                            text = "日期：${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(adjusted))}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row {
                            TextButton(onClick = { dayDelta -= 1 }) { Text("-1天") }
                            TextButton(onClick = { dayDelta += 1 }) { Text("+1天") }
                        }
                    }
                    OutlinedTextField(
                        value = memoDraft,
                        onValueChange = { memoDraft = it },
                        label = { Text("备忘") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(
                        onClick = {
                            recordToManage = null
                            recordPendingDelete = managing
                        },
                    ) {
                        Text("删除该条记录（保留联系人）", color = ZhiweiPalette.CinnabarError)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val adjusted = managing.happenedAtMs + TimeUnit.DAYS.toMillis(dayDelta.toLong())
                        onReassignRecord(managing.id, targetId, adjusted, memoDraft.trim().takeIf { it.isNotEmpty() })
                        recordToManage = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("保存修改")
                }
            },
            dismissButton = {
                TextButton(onClick = { recordToManage = null }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }

    val pendingDelete = recordPendingDelete
    if (pendingDelete != null) {
        val dateText = remember(pendingDelete.happenedAtMs) {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(pendingDelete.happenedAtMs))
        }
        AlertDialog(
            onDismissRequest = { recordPendingDelete = null },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("删除该条历史记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除「${contact.displayName}」在 $dateText 的记录（${pendingDelete.engagementScore.roundToInt()} 分 · ${pendingDelete.patternId.displayName}），并擦除数据库空闲页，保留联系人档案。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZhiweiPalette.WarmGraphite,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRecord(pendingDelete.id)
                        recordPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.CinnabarError),
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { recordPendingDelete = null }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }
}

@Composable
private fun LegendItem(label: String, color: androidx.compose.ui.graphics.Color, hollow: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (hollow) ZhiweiPalette.IvoryCard else color)
                .then(
                    if (hollow) Modifier.border(1.6.dp, color, CircleShape) else Modifier,
                ),
        )
        Spacer(Modifier.width(5.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = ZhiweiPalette.StoneMuted)
    }
}
