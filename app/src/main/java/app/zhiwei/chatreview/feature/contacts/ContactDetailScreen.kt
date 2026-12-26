package app.zhiwei.chatreview.feature.contacts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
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
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.StorageMode
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.core.share.TrendShareModelBuilder
import app.zhiwei.chatreview.ui.components.InitialAvatar
import app.zhiwei.chatreview.ui.components.InteractiveTrendChart
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.components.ZhiweiBottomNavBar
import app.zhiwei.chatreview.ui.components.ZhiweiBottomTab
import app.zhiwei.chatreview.ui.components.ZhiweiMotion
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
    proDataMode: Boolean = false,
    onSelectBottomTab: (ZhiweiBottomTab) -> Unit = { tab ->
        if (tab != ZhiweiBottomTab.CONTACTS) onBack()
    },
    onClearContactRecords: () -> Unit = {},
) {
    val reduceMotion = rememberReduceMotion()
    val scope = rememberCoroutineScope()

    var showWarmth by remember(proDataMode) { mutableStateOf(proDataMode) }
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

    LaunchedEffect(recordsAscending.size, reduceMotion) {
        if (reduceMotion || recordsAscending.size <= 1) {
            revealProgress.snapTo(1f)
        } else {
            revealProgress.snapTo(0f)
            revealProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 620,
                    easing = ZhiweiMotion.EmphasizedDecelerate,
                ),
            )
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
    val trendSummary = remember(recordsAscending, spanDays) {
        val raw = TrendShareModelBuilder.computeTrendSummary(recordsAscending)
        when {
            recordsAscending.size < 2 -> raw
            spanDays >= 12 -> "最近半个月，$raw"
            spanDays >= 5 -> "最近一周多，$raw"
            else -> raw
        }
    }
    val summaryColor = remember(recordsAscending) {
        if (recordsAscending.size < 2) ZhiweiPalette.WarmGraphite
        else {
            val recent = recordsAscending.takeLast(minOf(3, recordsAscending.size))
            val diff = recent.last().engagementScore - recent.first().engagementScore
            when {
                diff >= 3f -> ZhiweiPalette.SagePrimary
                diff <= -3f -> ZhiweiPalette.TerracottaRisk
                else -> ZhiweiPalette.SlateSecondary
            }
        }
    }
    val dateFmt = remember { SimpleDateFormat("MM/dd", Locale.US) }
    val monthDayCnFmt = remember { SimpleDateFormat("M月d日", Locale.CHINA) }
    val recordsDesc = remember(recordsAscending) { recordsAscending.asReversed() }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
        topBar = {
            ZhiweiTopBar(
                title = "关系变化",
                onBack = onBack,
                trailing = {
                    if (recordsAscending.isNotEmpty()) {
                        TextButton(
                            onClick = onOpenSharePreview,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(
                                text = "分享卡片",
                                style = MaterialTheme.typography.labelLarge,
                                color = ZhiweiPalette.SagePrimary,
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
                                text = { Text("编辑名称与备注") },
                                onClick = {
                                    showMenu = false
                                    showEditContactDialog = true
                                },
                            )
                            if (recordsAscending.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("清空名下全部记录（保留对象）", color = ZhiweiPalette.CinnabarError) },
                                    onClick = {
                                        showMenu = false
                                        showClearRecordsDialog = true
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("删除该关系对象", color = ZhiweiPalette.CinnabarError) },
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
        bottomBar = {
            ZhiweiBottomNavBar(
                selectedTab = ZhiweiBottomTab.CONTACTS,
                onSelectTab = onSelectBottomTab,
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
            // 1. Contact Stage Overview Header
            item(key = "contact_header", contentType = "contact_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    InitialAvatar(
                        name = contact.displayName,
                        colorIndex = contact.avatarColorIndex,
                        size = 50.dp,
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
                            Text(
                                text = "${if (contact.isGroupChat) "群聊" else contact.relationTag.label} · 记录 ${recordsAscending.size} 次 · $spanDays 天",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZhiweiPalette.StoneMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = trendSummary,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = summaryColor,
                        )
                    }
                }
            }

            // 2. Temperature Flow Card
            item(key = "trend_card", contentType = "trend_card") {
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
                                    Text("还没有记录", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = "在「解读」页看完对话后点「记到 TA 的名下」，就能在这里看到冷暖变化。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ZhiweiPalette.WarmGraphite,
                                    )
                                }
                            }
                            1 -> {
                                val only = recordsAscending.first()
                                Text("初次记录", style = MaterialTheme.typography.labelLarge, color = ZhiweiPalette.WarmGraphite)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = only.patternId.displayName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = ZhiweiPalette.SagePrimary,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = patternShortHeadline(only.patternId),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "再记一次就能画出冷暖走势，满 3 次可以看「回看变化」。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ZhiweiPalette.StoneMuted,
                                )
                            }
                            else -> {
                                // Header row: 冷暖走势 + 回看变化
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "冷暖走势",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = ZhiweiPalette.CharcoalInk,
                                    )
                                    if (recordsAscending.size >= 3) {
                                        TextButton(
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
                                        ) {
                                            Text(
                                                text = if (isPlaying) "■ 停止" else "▶ 回看变化",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = ZhiweiPalette.SagePrimary,
                                            )
                                        }
                                    }
                                }

                                // Optional Pro Data Mode chart toggles
                                if (proDataMode) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 6.dp)
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SoftTagChip(text = "━ 接话热情", selected = true)
                                        SoftTagChip(
                                            text = "┄ 字面客气",
                                            selected = showWarmth,
                                            backgroundColor = if (showWarmth) ZhiweiPalette.TerracottaContainer else ZhiweiPalette.LinenLow,
                                            contentColor = if (showWarmth) ZhiweiPalette.OnTerracottaContainer else ZhiweiPalette.WarmGraphite,
                                            borderColor = if (showWarmth) ZhiweiPalette.TerracottaRisk.copy(alpha = 0.45f) else ZhiweiPalette.InkOutline,
                                            onClick = { showWarmth = !showWarmth },
                                        )
                                        if (recordsAscending.size >= 5) {
                                            SoftTagChip(
                                                text = "平滑曲线",
                                                selected = showMovingAvg,
                                                onClick = { showMovingAvg = !showMovingAvg },
                                            )
                                        }
                                    }
                                }

                                val activeIdx = selectedIdx.coerceIn(0, recordsAscending.lastIndex)
                                val activeRec = recordsAscending[activeIdx]

                                InteractiveTrendChart(
                                    recordsAscending = recordsAscending,
                                    selectedIndex = activeIdx,
                                    onSelectIndex = { selectedIdx = it },
                                    showWarmth = if (proDataMode) showWarmth else false,
                                    showMovingAverage = if (proDataMode) showMovingAvg else false,
                                    revealProgress = revealProgress.value,
                                    showNumericAxis = proDataMode,
                                    showKeyNodeLabels = !proDataMode,
                                )

                                Spacer(Modifier.height(10.dp))

                                // Selected node soft conclusion card (matches preview 04)
                                val calloutBg = when (activeRec.patternId.tone) {
                                    ToneCategory.POSITIVE -> ZhiweiPalette.GlowPositive
                                    ToneCategory.RISK -> ZhiweiPalette.GlowWarmClosing
                                    ToneCategory.NEUTRAL -> ZhiweiPalette.GlowNeutral
                                }
                                val calloutAccent = when (activeRec.patternId.tone) {
                                    ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
                                    ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
                                    ToneCategory.NEUTRAL -> ZhiweiPalette.SlateSecondary
                                }
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = calloutBg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenRecordDetail(activeRec) },
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "${monthDayCnFmt.format(Date(activeRec.happenedAtMs))} · ${activeRec.patternId.displayName}",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = calloutAccent,
                                            )
                                            if (proDataMode) {
                                                Text(
                                                    text = "${activeRec.engagementScore.roundToInt()} / 100",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                                    color = calloutAccent,
                                                )
                                            }
                                        }
                                        Text(
                                            text = activeRec.memo?.takeIf { it.isNotBlank() }
                                                ?: patternShortHeadline(activeRec.patternId),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontSize = 13.sp,
                                                lineHeight = 19.sp,
                                            ),
                                            color = ZhiweiPalette.CharcoalInk,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. History Records Timeline Header
            item(key = "records_header", contentType = "records_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "历次记录",
                        style = MaterialTheme.typography.titleMedium,
                        color = ZhiweiPalette.CharcoalInk,
                    )
                    Text(
                        text = storageMode.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.StoneMuted,
                    )
                }
            }

            itemsIndexed(
                items = recordsDesc,
                key = { _, rec -> rec.id },
                contentType = { _, _ -> "history_record_row" },
            ) { _, rec ->
                val dotColor = when (rec.patternId.tone) {
                    ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
                    ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
                    ToneCategory.NEUTRAL -> ZhiweiPalette.SlateSecondary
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
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = rec.patternId.displayName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                                if (proDataMode) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "${rec.engagementScore.roundToInt()}分",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = dotColor,
                                    )
                                }
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = rec.memo?.takeIf { it.isNotBlank() }
                                    ?: patternShortHeadline(rec.patternId),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                color = ZhiweiPalette.WarmGraphite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = dateFmt.format(Date(rec.happenedAtMs)),
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = ZhiweiPalette.StoneMuted,
                        )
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
            title = { Text("编辑对象信息", style = MaterialTheme.typography.titleLarge) },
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
                        label = { Text("曾用备注名（逗号分隔）") },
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
            title = { Text("清空全部记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除「${contact.displayName}」名下全部 ${recordsAscending.size} 条记录，清空后无法恢复；对象名称会保留。",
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
            title = { Text("确认删除对象？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除「${contact.displayName}」及其名下全部 ${recordsAscending.size} 条记录，删除后无法恢复。",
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
                    Text("归属对象", style = MaterialTheme.typography.labelLarge)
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
                        Text("删除该条记录", color = ZhiweiPalette.CinnabarError)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val adjusted = managing.happenedAtMs + TimeUnit.DAYS.toMillis(dayDelta.toLong())
                        onReassignRecord(
                            managing.id,
                            targetId,
                            adjusted,
                            memoDraft.trim().takeIf { it.isNotEmpty() },
                        )
                        recordToManage = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("保存修改")
                }
            },
            dismissButton = {
                TextButton(onClick = { recordToManage = null }) { Text("取消") }
            },
        )
    }

    val pendingRecord = recordPendingDelete
    if (pendingRecord != null) {
        val dateText = remember(pendingRecord.happenedAtMs) {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(pendingRecord.happenedAtMs))
        }
        AlertDialog(
            onDismissRequest = { recordPendingDelete = null },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("删除该条记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除 $dateText 的记录（${pendingRecord.patternId.displayName}），删除后无法恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZhiweiPalette.WarmGraphite,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRecord(pendingRecord.id)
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

private fun patternShortHeadline(pattern: PatternId): String = when (pattern) {
    PatternId.MUTUAL_INTIMACY -> "双方接话都很自然，对方明显愿意多聊。"
    PatternId.RESTRAINED_CARE -> "语气不算热络，但句句有回应。"
    PatternId.POSITIVE_MOMENTUM -> "对方愿意顺着话题往下聊，节奏挺舒服。"
    PatternId.POLITE_STEADY -> "正常的客气往来，暂时比较平稳。"
    PatternId.LOW_INVESTMENT -> "对方回复偏简短，兴致不太高。"
    PatternId.MILD_PULLBACK -> "对方有点想先歇一歇，不妨留点空间。"
    PatternId.WARM_CLOSING -> "字面上很客气，但准备收尾了。"
    PatternId.CLEAR_BOUNDARY -> "对方已经表达了距离或拒绝。"
    PatternId.SARCASTIC_CONTRAST -> "表面平静，语气里带点小情绪。"
}
