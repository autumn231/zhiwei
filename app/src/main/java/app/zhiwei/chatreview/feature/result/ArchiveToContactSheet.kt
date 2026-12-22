package app.zhiwei.chatreview.feature.result

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.RelationTag
import app.zhiwei.chatreview.core.model.StorageMode
import app.zhiwei.chatreview.core.ocr.ContactMatchStrength
import app.zhiwei.chatreview.core.ocr.ContactMatchSuggestion
import app.zhiwei.chatreview.ui.components.InitialAvatar
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveToContactSheet(
    contacts: List<ContactSummary>,
    suggestion: ContactMatchSuggestion,
    storageMode: StorageMode,
    isFirstTimeArchiving: Boolean,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onConfirmArchiveExisting: (
        contactId: String,
        happenedAtMs: Long,
        memo: String?,
        saveTextL2: Boolean,
        rememberAlias: String?,
    ) -> Unit,
    onConfirmArchiveNewContact: (
        name: String,
        tag: RelationTag,
        isGroupChat: Boolean,
        happenedAtMs: Long,
        memo: String?,
        saveTextL2: Boolean,
    ) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ZhiweiPalette.IvoryCard,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        ArchiveToContactContent(
            contacts = contacts,
            suggestion = suggestion,
            storageMode = storageMode,
            isFirstTimeArchiving = isFirstTimeArchiving,
            onDismiss = onDismiss,
            onOpenSettings = onOpenSettings,
            onConfirmArchiveExisting = onConfirmArchiveExisting,
            onConfirmArchiveNewContact = onConfirmArchiveNewContact,
        )
    }
}

@Composable
fun ArchiveToContactContent(
    contacts: List<ContactSummary>,
    suggestion: ContactMatchSuggestion,
    storageMode: StorageMode,
    isFirstTimeArchiving: Boolean,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onConfirmArchiveExisting: (
        contactId: String,
        happenedAtMs: Long,
        memo: String?,
        saveTextL2: Boolean,
        rememberAlias: String?,
    ) -> Unit,
    onConfirmArchiveNewContact: (
        name: String,
        tag: RelationTag,
        isGroupChat: Boolean,
        happenedAtMs: Long,
        memo: String?,
        saveTextL2: Boolean,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Only STRONG match auto-highlights; WEAK match does not auto-select (requires user tap)
    val initialSelectedId = if (suggestion.strength == ContactMatchStrength.STRONG) {
        suggestion.matchedContact?.id
    } else {
        null
    }

    var selectedContactId by remember(suggestion, contacts) { mutableStateOf(initialSelectedId) }
    var creatingNew by remember(suggestion, contacts) {
        mutableStateOf(initialSelectedId == null && (contacts.isEmpty() || !suggestion.detectedTitle.isNullOrBlank()))
    }
    var newNameDraft by remember(suggestion) { mutableStateOf(suggestion.detectedTitle.orEmpty()) }
    var newTag by remember { mutableStateOf(RelationTag.CRUSH) }
    var daysAgo by remember { mutableIntStateOf(0) }
    var memoDraft by remember { mutableStateOf("") }
    var saveTextL2 by remember(storageMode) { mutableStateOf(storageMode == StorageMode.METRICS_AND_TEXT) }

    val happenedAtMs = remember(daysAgo) {
        System.currentTimeMillis() - TimeUnit.DAYS.toMillis(daysAgo.toLong())
    }
    val dateLabel = remember(happenedAtMs, daysAgo) {
        val formatted = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(happenedAtMs))
        when (daysAgo) {
            0 -> "$formatted（今天）"
            1 -> "$formatted（昨天）"
            2 -> "$formatted（前天）"
            else -> "$formatted（${daysAgo}天前）"
        }
    }

    val selectedContact = contacts.firstOrNull { it.contact.id == selectedContactId }
    val duplicateNameExists = creatingNew && newNameDraft.isNotBlank() &&
        contacts.any { it.contact.displayName.equals(newNameDraft.trim(), ignoreCase = true) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("归档到联系人档案", style = MaterialTheme.typography.headlineSmall, color = ZhiweiPalette.CharcoalInk)
                Text(
                    text = "手动确认后才会写入本机加密库",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.StoneMuted,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "关闭", tint = ZhiweiPalette.WarmGraphite)
            }
        }

        Spacer(Modifier.height(12.dp))

        // OCR Suggestion Card (if header title was detected)
        if (!suggestion.detectedTitle.isNullOrBlank()) {
            val matched = suggestion.matchedContact
            val headerBannerText = when {
                suggestion.isLikelyGroupChat ->
                    "检测到疑似群聊「${suggestion.detectedTitle}」· 不自动匹配个人档案"
                suggestion.strength == ContactMatchStrength.STRONG && matched != null ->
                    "检测到截图顶栏「${suggestion.detectedTitle}」· 匹配已有档案"
                suggestion.strength == ContactMatchStrength.WEAK && matched != null ->
                    "检测到截图顶栏「${suggestion.detectedTitle}」· 可能是「${matched.displayName}」？"
                else ->
                    "检测到截图顶栏「${suggestion.detectedTitle}」· 可一键新建档案"
            }

            PaperCard(
                containerColor = ZhiweiPalette.CeladonContainer.copy(alpha = 0.45f),
                borderColor = ZhiweiPalette.SagePrimary.copy(alpha = 0.45f),
                cornerRadius = 14.dp,
                onClick = {
                    if (matched != null && !suggestion.isLikelyGroupChat) {
                        selectedContactId = matched.id
                        creatingNew = false
                    } else {
                        creatingNew = true
                        newNameDraft = suggestion.detectedTitle
                        selectedContactId = null
                    }
                },
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = headerBannerText,
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.OnCeladonContainer,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "请确认",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.SagePrimary,
                        )
                    }
                    if (matched != null && !suggestion.isLikelyGroupChat) {
                        Spacer(Modifier.height(8.dp))
                        val matchedSummary = contacts.firstOrNull { it.contact.id == matched.id }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            InitialAvatar(
                                name = matched.displayName,
                                colorIndex = matched.avatarColorIndex,
                                size = 34.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = matched.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = ZhiweiPalette.CharcoalInk,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    SoftTagChip(text = matched.relationTag.label)
                                }
                                Text(
                                    text = "已有 ${matchedSummary?.recordCount ?: 0} 次测算",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ZhiweiPalette.WarmGraphite,
                                )
                            }
                            if (selectedContactId == matched.id && !creatingNew) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(ZhiweiPalette.SagePrimary),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "已选中",
                                        tint = ZhiweiPalette.OnSagePrimary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        // Quick switch recent contacts or create new
        Text("选择或新建联系人", style = MaterialTheme.typography.labelLarge, color = ZhiweiPalette.CharcoalInk)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            contacts.take(6).forEach { summary ->
                val isSel = !creatingNew && selectedContactId == summary.contact.id
                SoftTagChip(
                    text = if (isSel) "✓ ${summary.contact.displayName}" else summary.contact.displayName,
                    selected = isSel,
                    onClick = {
                        selectedContactId = summary.contact.id
                        creatingNew = false
                    },
                )
            }
            SoftTagChip(
                text = "+ 新建档案",
                selected = creatingNew,
                onClick = {
                    creatingNew = true
                    selectedContactId = null
                },
            )
        }

        if (creatingNew) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = newNameDraft,
                onValueChange = { newNameDraft = it },
                label = { Text("昵称或代号（不要求真名）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (duplicateNameExists) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "已有同名档案，允许共存；建议加标签或括号备注以便区分。",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.TerracottaRisk,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RelationTag.entries.forEach { tag ->
                    SoftTagChip(
                        text = tag.label,
                        selected = newTag == tag,
                        onClick = { newTag = tag },
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Conversation Date selector
        PaperCard(
            containerColor = ZhiweiPalette.LinenLow.copy(alpha = 0.7f),
            borderColor = ZhiweiPalette.InkOutline,
            cornerRadius = 12.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "对话日期：$dateLabel",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = ZhiweiPalette.CharcoalInk,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { daysAgo += 1 }) {
                        Text("前一天", color = ZhiweiPalette.SagePrimary)
                    }
                    if (daysAgo > 0) {
                        TextButton(onClick = { daysAgo = (daysAgo - 1).coerceAtLeast(0) }) {
                            Text("后一天", color = ZhiweiPalette.SagePrimary)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = memoDraft,
            onValueChange = { if (it.length <= 60) memoDraft = it },
            label = { Text("一句话备忘（可选，不会进入脱敏分享图）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(12.dp))

        // Transparent Privacy & Storage Granularity Notice (L1 default, optional L2)
        PaperCard(
            containerColor = ZhiweiPalette.LinenLow.copy(alpha = 0.75f),
            borderColor = ZhiweiPalette.InkOutline,
            cornerRadius = 12.dp,
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (saveTextL2) "指标 + 加密对话文本（L2）" else "默认仅存分数与形态指标（L1）",
                        style = MaterialTheme.typography.labelLarge,
                        color = ZhiweiPalette.CharcoalInk,
                    )
                    Text(
                        text = "设置 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = ZhiweiPalette.SagePrimary,
                        modifier = Modifier.clickable(onClick = onOpenSettings),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "不保存截图原图、不上传云端；所有档案均经 SQLCipher AES-256 本机加密，随时可单删或一键清空。",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.WarmGraphite,
                )
                if (isFirstTimeArchiving) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { saveTextL2 = !saveTextL2 },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = saveTextL2, onCheckedChange = { saveTextL2 = it })
                        Text(
                            text = "同时加密保存本次核对后的对话文字（可随时在设置中关闭并清除）",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.CharcoalInk,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        val canConfirm = if (creatingNew) newNameDraft.isNotBlank() else selectedContact != null
        val targetDisplayName = if (creatingNew) newNameDraft.trim() else selectedContact?.contact?.displayName.orEmpty()

        Button(
            onClick = {
                val memo = memoDraft.trim().takeIf { it.isNotEmpty() }
                if (creatingNew) {
                    onConfirmArchiveNewContact(
                        newNameDraft.trim(),
                        newTag,
                        suggestion.isLikelyGroupChat,
                        happenedAtMs,
                        memo,
                        saveTextL2,
                    )
                } else if (selectedContact != null) {
                    val detected = suggestion.detectedTitle?.trim()
                    val shouldOfferAlias = !suggestion.isLikelyGroupChat &&
                        !detected.isNullOrEmpty() &&
                        !selectedContact.contact.displayName.equals(detected, ignoreCase = true) &&
                        selectedContact.contact.aliases.none { it.equals(detected, ignoreCase = true) }
                    onConfirmArchiveExisting(
                        selectedContact.contact.id,
                        happenedAtMs,
                        memo,
                        saveTextL2,
                        if (shouldOfferAlias) detected else null,
                    )
                }
            },
            enabled = canConfirm,
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ZhiweiPalette.SagePrimary,
                contentColor = ZhiweiPalette.OnSagePrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
        ) {
            Text(
                text = if (targetDisplayName.isNotEmpty()) "✓ 确认归档到「$targetDisplayName」" else "请选择或输入联系人",
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}
