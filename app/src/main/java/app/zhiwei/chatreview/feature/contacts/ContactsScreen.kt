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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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
    onDeleteContact: (contactId: String, removeContact: Boolean) -> Unit = { _, _ -> },
    onDeleteRecord: (String) -> Unit = {},
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0=按联系人, 1=全部时间线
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
                    title = "本机加密档案",
                    onBack = onBack,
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

                // Segmented control: 按联系人 | 全部时间线
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ZhiweiPalette.OatContainer)
                        .padding(3.dp),
                ) {
                    SegmentTabButton(
                        title = "按联系人 (${contacts.size})",
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f),
                    )
                    SegmentTabButton(
                        title = "全部时间线 (${allRecords.size})",
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Search bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("搜索昵称、代号或曾用备注…", style = MaterialTheme.typography.bodySmall) },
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

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "按最近更新排序 · 列表不露聊天原文",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.StoneMuted,
                    )
                    Text(
                        text = storageMode.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.StoneMuted,
                    )
                }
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
                    item(key = "empty_contacts") {
                        PaperCard(containerColor = ZhiweiPalette.IvoryCard) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = if (contacts.isEmpty()) "还没有本机联系人档案" else "未找到匹配的档案",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ZhiweiPalette.CharcoalInk,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (contacts.isEmpty()) {
                                        "默认不自动保存任何记录。测算好感度后点「归档到联系人」，即可追踪长期好感度趋势。"
                                    } else {
                                        "试试更换关键词，或点右上角新建档案。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ZhiweiPalette.WarmGraphite,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(filteredContacts, key = { it.contact.id }) { summary ->
                        ContactSummaryCard(
                            summary = summary,
                            onClick = { onOpenContactDetail(summary.contact.id) },
                            onRequestDelete = { contactPendingDelete = summary },
                        )
                    }
                }
            } else {
                if (filteredRecords.isEmpty()) {
                    item(key = "empty_timeline") {
                        PaperCard(containerColor = ZhiweiPalette.IvoryCard) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("暂无好感度记录", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "在好感度结果页手动确认归档后，记录会按时间顺序出现在这里。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ZhiweiPalette.WarmGraphite,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    items(filteredRecords, key = { it.id }) { rec ->
                        TimelineRecordRow(
                            record = rec,
                            contactName = rec.contactId?.let { contactNameById[it] } ?: "未分组",
                            onClick = { onOpenRecordDetail(rec) },
                            onRequestDelete = { recordPendingDelete = rec },
                        )
                    }
                }
            }

            item(key = "vault_footer") {
                Text(
                    text = "SQLCipher AES-256 整库加密 · 不申请系统通讯录权限",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                )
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
            title = { Text("新建联系人档案", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(modifier = Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("昵称或代号（不要求真名）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (dupExists) {
                        Text(
                            text = "已有同名档案，允许共存；建议加标签或括号备注区分。",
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
                    text = "按联系人删除「${pendingContact.contact.displayName}」？",
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (pendingContact.recordCount > 0) {
                            "该联系人名下共有 ${pendingContact.recordCount} 条加密历史记录。删除后将立即执行数据库空闲页擦除，不可恢复。"
                        } else {
                            "将永久删除「${pendingContact.contact.displayName}」的空白联系人档案，不可恢复。"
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
                                text = "仅清空该联系人 ${pendingContact.recordCount} 条记录（保留档案）",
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
                    Text(if (pendingContact.recordCount > 0) "删除联系人及全部记录" else "删除联系人档案")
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
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(pendingRecord.happenedAtMs))
        }
        val cname = pendingRecord.contactId?.let { contactNameById[it] } ?: "未分组"
        AlertDialog(
            onDismissRequest = { recordPendingDelete = null },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("删除该条历史记录？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除「$cname」在 $dateText 的记录（${pendingRecord.engagementScore.roundToInt()} 分 · ${pendingRecord.patternId.displayName}），并擦除数据库空闲页，保留联系人档案。",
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
private fun SegmentTabButton(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) ZhiweiPalette.IvoryCard else ZhiweiPalette.OatContainer)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) ZhiweiPalette.CharcoalInk else ZhiweiPalette.WarmGraphite,
        )
    }
}

@Composable
private fun ContactSummaryCard(
    summary: ContactSummary,
    onClick: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val latest = summary.latestRecord
    val accent = when (latest?.patternId?.tone) {
        ToneCategory.RISK -> ZhiweiPalette.TerracottaRisk
        ToneCategory.POSITIVE -> ZhiweiPalette.SagePrimary
        else -> ZhiweiPalette.SlateSecondary
    }
    val dateFmt = remember { SimpleDateFormat("MM/dd", Locale.US) }
    val dateStr = latest?.let { dateFmt.format(Date(it.happenedAtMs)) } ?: "新建"
    val delta = summary.latestDelta
    val deltaStr = when {
        delta == null -> null
        delta > 0 -> "↗+$delta"
        delta < 0 -> "↘$delta"
        else -> "→0"
    }

    PaperCard(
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
                    text = "${summary.recordCount} 次测算 · $dateStr",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                )
            }

            if (summary.recentScores.isNotEmpty()) {
                MiniSparkline(
                    scores = summary.recentScores,
                    accentColor = accent,
                    modifier = Modifier
                        .width(52.dp)
                        .height(28.dp)
                        .padding(horizontal = 4.dp),
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = latest?.engagementScore?.roundToInt()?.toString() ?: "—",
                        style = MaterialTheme.typography.headlineSmall,
                        color = accent,
                    )
                    if (deltaStr != null) {
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = deltaStr,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if ((delta ?: 0) < 0) ZhiweiPalette.TerracottaRisk else ZhiweiPalette.SagePrimary,
                        )
                    }
                }
                Text(
                    text = latest?.patternId?.displayName ?: "待记录",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.WarmGraphite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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
    onClick: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val dateFmt = remember { SimpleDateFormat("MM/dd", Locale.US) }
    val scoreBg = when (record.patternId.tone) {
        ToneCategory.POSITIVE -> ZhiweiPalette.CeladonContainer
        ToneCategory.RISK -> ZhiweiPalette.TerracottaContainer
        ToneCategory.NEUTRAL -> ZhiweiPalette.SlateContainer
    }
    val scoreFg = when (record.patternId.tone) {
        ToneCategory.POSITIVE -> ZhiweiPalette.OnCeladonContainer
        ToneCategory.RISK -> ZhiweiPalette.OnTerracottaContainer
        ToneCategory.NEUTRAL -> ZhiweiPalette.OnSlateContainer
    }

    PaperCard(
        containerColor = ZhiweiPalette.IvoryCard,
        borderColor = ZhiweiPalette.InkOutline,
        cornerRadius = 14.dp,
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
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scoreBg),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${record.engagementScore.roundToInt()}",
                    style = MaterialTheme.typography.titleLarge,
                    color = scoreFg,
                )
            }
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
                        style = MaterialTheme.typography.labelSmall,
                        color = scoreFg,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${dateFmt.format(Date(record.happenedAtMs))} · ${record.turnCount} 轮${if (record.isShortDialogue) " · 短片段" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                )
            }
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
