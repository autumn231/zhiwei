package app.zhiwei.chatreview.feature.contacts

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.StorageMode
import app.zhiwei.chatreview.core.model.ToneCategory
import app.zhiwei.chatreview.ui.components.InitialAvatar
import app.zhiwei.chatreview.ui.components.MiniSparkline
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.components.ZhiweiBottomNavBar
import app.zhiwei.chatreview.ui.components.ZhiweiBottomTab
import app.zhiwei.chatreview.ui.components.ZhiweiSegmentedControl
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

private val MM_DD_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd", Locale.US)
private val YYYY_MM_DD_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

private fun formatEpochMs(epochMs: Long, formatter: DateTimeFormatter): String =
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(formatter)

@Composable
fun ContactsScreen(
    contacts: List<ContactSummary>,
    allRecords: List<AnalysisRecord>,
    storageMode: StorageMode,
    onBack: () -> Unit,
    onOpenContactDetail: (String) -> Unit,
    onOpenRecordDetail: (AnalysisRecord) -> Unit,
    onCreateContact: (name: String, tag: RelationTag) -> Unit,
    modifier: Modifier = Modifier,
    proDataMode: Boolean = false,
    onSelectBottomTab: (ZhiweiBottomTab) -> Unit = { tab ->
        if (tab == ZhiweiBottomTab.INTERPRET) onBack()
    },
    onDeleteContact: (contactId: String, removeContact: Boolean) -> Unit = { _, _ -> },
    onDeleteRecord: (String) -> Unit = {},
    showBottomBar: Boolean = true,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0=按人看, 1=全部记录
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var contactPendingDelete by remember { mutableStateOf<ContactSummary?>(null) }
    var recordPendingDelete by remember { mutableStateOf<AnalysisRecord?>(null) }

    val contactNameById = remember(contacts) {
        contacts.associate { it.contact.id to it.contact.displayName }
    }

    val filteredContacts = remember(contacts, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) contacts
        else contacts.filter { s ->
            s.contact.displayName.contains(q, ignoreCase = true) ||
                s.contact.aliases.any { it.contains(q, ignoreCase = true) } ||
                s.contact.relationTag.label.contains(q, ignoreCase = true)
        }
    }

    val filteredRecords = remember(allRecords, contactNameById, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) allRecords
        else allRecords.filter { r ->
            val cname = r.contactId?.let { contactNameById[it] } ?: "未分组"
            cname.contains(q, ignoreCase = true) || r.patternId.displayName.contains(q, ignoreCase = true)
        }
    }

    val nowMs = remember { System.currentTimeMillis() }
    val sevenDaysMs = TimeUnit.DAYS.toMillis(7)
    val thisWeekRecords = remember(filteredRecords, nowMs) {
        filteredRecords.filter { nowMs - it.happenedAtMs <= sevenDaysMs }
    }
    val earlierRecords = remember(filteredRecords, nowMs) {
        filteredRecords.filter { nowMs - it.happenedAtMs > sevenDaysMs }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ZhiweiPalette.PaperSurface),
            ) {
                ZhiweiTopBar(
                    title = "关系",
                    onBack = null,
                    trailing = {
                        Surface(
                            onClick = { showCreateDialog = true },
                            shape = RoundedCornerShape(999.dp),
                            color = ZhiweiPalette.LinenLow,
                            border = BorderStroke(1.dp, ZhiweiPalette.InkOutline),
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .defaultMinSize(minHeight = 40.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = ZhiweiPalette.SagePrimary,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("新建", style = MaterialTheme.typography.labelLarge, color = ZhiweiPalette.CharcoalInk)
                            }
                        }
                    },
                )

                // Segmented control: 按人看 | 全部记录 (spring-driven sliding pill)
                ZhiweiSegmentedControl(
                    options = listOf("按人看", "全部记录"),
                    selectedIndex = selectedTab,
                    onSelectIndex = { selectedTab = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )

                // Search bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索昵称、备注或关系…", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null, tint = ZhiweiPalette.StoneMuted)
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ZhiweiPalette.IvoryCard,
                        unfocusedContainerColor = ZhiweiPalette.IvoryCard,
                        focusedBorderColor = ZhiweiPalette.SagePrimary,
                        unfocusedBorderColor = ZhiweiPalette.InkOutline,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        },
        bottomBar = {
            if (showBottomBar) {
                ZhiweiBottomNavBar(
                    selectedTab = ZhiweiBottomTab.CONTACTS,
                    onSelectTab = onSelectBottomTab,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (selectedTab == 0) {
                if (filteredContacts.isEmpty()) {
                    item(key = "empty_contacts", contentType = "empty_state") {
                        PaperCard(containerColor = ZhiweiPalette.IvoryCard) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = if (contacts.isEmpty()) "还没有关系记录" else "没找到匹配的对象",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (contacts.isEmpty()) {
                                        "记录默认只存在这台手机里，放心记。解读完对话后点「记到 TA 的名下」，就能追踪冷暖变化。"
                                    } else {
                                        "试试换个关键词，或点右上角新建。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ZhiweiPalette.WarmGraphite,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(
                        items = filteredContacts,
                        key = { it.contact.id },
                        contentType = { "contact_card" },
                    ) { summary ->
                        ContactSummaryCard(
                            summary = summary,
                            proDataMode = proDataMode,
                            onClick = { onOpenContactDetail(summary.contact.id) },
                            onRequestDelete = { contactPendingDelete = summary },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            } else {
                if (filteredRecords.isEmpty()) {
                    item(key = "empty_timeline", contentType = "empty_state") {
                        PaperCard(containerColor = ZhiweiPalette.IvoryCard) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("暂无记录", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "记录默认只存在这台手机里，放心记。在解读结果页保存后，会按时间出现在这里。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ZhiweiPalette.WarmGraphite,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    if (thisWeekRecords.isNotEmpty()) {
                        item(key = "group_this_week", contentType = "section_header") {
                            Text(
                                text = "本周",
                                style = MaterialTheme.typography.labelLarge,
                                color = ZhiweiPalette.StoneMuted,
                                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
                            )
                        }
                        items(
                            items = thisWeekRecords,
                            key = { it.id },
                            contentType = { "timeline_row" },
                        ) { rec ->
                            TimelineRecordRow(
                                record = rec,
                                contactName = rec.contactId?.let { contactNameById[it] } ?: "未分组",
                                proDataMode = proDataMode,
                                onClick = { onOpenRecordDetail(rec) },
                                onRequestDelete = { recordPendingDelete = rec },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    if (earlierRecords.isNotEmpty()) {
                        item(key = "group_earlier", contentType = "section_header") {
                            Text(
                                text = "更早",
                                style = MaterialTheme.typography.labelLarge,
                                color = ZhiweiPalette.StoneMuted,
                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                            )
                        }
                        items(
                            items = earlierRecords,
                            key = { it.id },
                            contentType = { "timeline_row" },
                        ) { rec ->
                            TimelineRecordRow(
                                record = rec,
                                contactName = rec.contactId?.let { contactNameById[it] } ?: "未分组",
                                proDataMode = proDataMode,
                                onClick = { onOpenRecordDetail(rec) },
                                onRequestDelete = { recordPendingDelete = rec },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }

            item(key = "bottom_spacer", contentType = "spacer") {
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var tag by remember { mutableStateOf(RelationTag.CRUSH) }
        val dupExists = name.isNotBlank() && contacts.any {
            it.contact.displayName.equals(name.trim(), ignoreCase = true)
        }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("新建关系对象", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("昵称或代号（不用填真名）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (dupExists) {
                        Text(
                            text = "已有同名对象，可以共存；建议加标签或括号区分。",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.TerracottaRisk,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RelationTag.entries.forEach { t ->
                            SoftTagChip(text = t.label, selected = tag == t, onClick = { tag = t })
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreateContact(name.trim(), tag)
                            showCreateDialog = false
                        }
                    },
                    enabled = name.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("创建")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }

    val pendingContact = contactPendingDelete
    if (pendingContact != null) {
        AlertDialog(
            onDismissRequest = { contactPendingDelete = null },
            containerColor = ZhiweiPalette.IvoryCard,
            title = {
                Text(
                    text = "删除「${pendingContact.contact.displayName}」的记录？",
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (pendingContact.recordCount > 0) {
                            "名下共有 ${pendingContact.recordCount} 条记录，删除后无法恢复。"
                        } else {
                            "将删除「${pendingContact.contact.displayName}」，删除后无法恢复。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                    if (pendingContact.recordCount > 0) {
                        OutlinedButton(
                            onClick = {
                                onDeleteContact(pendingContact.contact.id, false)
                                contactPendingDelete = null
                            },
                            border = BorderStroke(1.dp, ZhiweiPalette.CinnabarError.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "只清空 ${pendingContact.recordCount} 条记录（保留对象）",
                                color = ZhiweiPalette.CinnabarError,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteContact(pendingContact.contact.id, true)
                        contactPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.CinnabarError),
                ) {
                    Text(if (pendingContact.recordCount > 0) "删除对象及全部记录" else "确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { contactPendingDelete = null }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }

    val pendingRecord = recordPendingDelete
    if (pendingRecord != null) {
        val dateText = remember(pendingRecord.happenedAtMs) {
            formatEpochMs(pendingRecord.happenedAtMs, YYYY_MM_DD_FORMATTER)
        }
        val cname = pendingRecord.contactId?.let { contactNameById[it] } ?: "未分组"
        AlertDialog(
            onDismissRequest = { recordPendingDelete = null },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("删除该条记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除「$cname」在 $dateText 的记录（${pendingRecord.patternId.displayName}），删除后无法恢复。",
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

@Composable
private fun ContactSummaryCard(
    summary: ContactSummary,
    proDataMode: Boolean,
    onClick: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val latest = summary.latestRecord
    val delta = summary.latestDelta
    val accent = when {
        latest == null -> ZhiweiPalette.StoneMuted
        latest.patternId.tone == ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
        delta != null && delta >= 3 -> ZhiweiPalette.SagePrimary
        latest.patternId.tone == ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
        else -> ZhiweiPalette.SlateSecondary
    }
    val trendTag = when {
        latest == null -> "待记录"
        latest.patternId.tone == ToneCategory.RISK -> "有点客套"
        delta != null && delta >= 3 -> "在升温"
        delta != null && delta <= -4 -> "有点凉"
        latest.patternId.tone == ToneCategory.POSITIVE -> "氛围不错"
        else -> "平稳"
    }
    val relativeStr = latest?.let { formatRelativeDaysLabel(it.happenedAtMs) } ?: "刚新建"

    PaperCard(
        modifier = modifier,
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = ZhiweiPalette.InkOutline,
        cornerRadius = 18.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InitialAvatar(
                name = summary.contact.displayName,
                colorIndex = summary.contact.avatarColorIndex,
                size = 42.dp,
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = summary.contact.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = ZhiweiPalette.CharcoalInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    SoftTagChip(
                        text = if (summary.contact.isGroupChat) "群聊" else summary.contact.relationTag.label,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (latest != null) {
                        "$relativeStr · ${latest.patternId.displayName}"
                    } else {
                        "还没有解读记录"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (summary.recentScores.isNotEmpty()) {
                MiniSparkline(
                    scores = summary.recentScores,
                    accentColor = accent,
                    modifier = Modifier
                        .width(44.dp)
                        .height(24.dp)
                        .padding(horizontal = 4.dp),
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accent),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = trendTag,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = accent,
                    )
                }
                if (proDataMode && latest != null) {
                    Text(
                        text = "${Math.round(latest.engagementScore)} 分",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = ZhiweiPalette.StoneMuted,
                    )
                }
            }

            IconButton(
                onClick = onRequestDelete,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "删除「${summary.contact.displayName}」历史或档案",
                    tint = ZhiweiPalette.StoneMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun TimelineRecordRow(
    record: AnalysisRecord,
    contactName: String,
    proDataMode: Boolean,
    onClick: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val formattedDate = remember(record.happenedAtMs) {
        formatEpochMs(record.happenedAtMs, MM_DD_FORMATTER)
    }
    val dotColor = when (record.patternId.tone) {
        ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
        ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
        ToneCategory.NEUTRAL -> ZhiweiPalette.SlateSecondary
    }

    PaperCard(
        modifier = modifier,
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = ZhiweiPalette.InkOutline,
        cornerRadius = 16.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = contactName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = ZhiweiPalette.CharcoalInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = record.patternId.displayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = dotColor,
                    )
                    if (proDataMode) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${Math.round(record.engagementScore)}分",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            color = ZhiweiPalette.StoneMuted,
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = record.memo?.takeIf { it.isNotBlank() }
                        ?: "$formattedDate${if (record.isShortDialogue) " · 短片段" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = formattedDate,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = ZhiweiPalette.StoneMuted,
            )
            IconButton(
                onClick = onRequestDelete,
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

private fun formatRelativeDaysLabel(timestampMs: Long): String {
    val diffDays = TimeUnit.MILLISECONDS.toDays((System.currentTimeMillis() - timestampMs).coerceAtLeast(0L))
    return when {
        diffDays <= 0L -> "今天聊过"
        diffDays == 1L -> "昨天聊过"
        diffDays <= 14L -> "${diffDays}天前聊过"
        else -> formatEpochMs(timestampMs, MM_DD_FORMATTER)
    }
}
