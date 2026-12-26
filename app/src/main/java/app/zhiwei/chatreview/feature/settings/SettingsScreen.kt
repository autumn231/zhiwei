package app.zhiwei.chatreview.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.zhiwei.chatreview.BuildConfig
import app.zhiwei.chatreview.core.aidraft.AiDraftConfig
import app.zhiwei.chatreview.core.aidraft.LlmProviderPreset
import app.zhiwei.chatreview.core.model.ArchivePromptMode
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.ModelAssetStatus
import app.zhiwei.chatreview.core.model.StorageMode
import app.zhiwei.chatreview.core.rules.ConclusionRuleEngine
import app.zhiwei.chatreview.core.storage.UserSettings
import app.zhiwei.chatreview.ui.components.PaperCard
import app.zhiwei.chatreview.ui.components.SoftTagChip
import app.zhiwei.chatreview.ui.components.ZhiweiBottomNavBar
import app.zhiwei.chatreview.ui.components.ZhiweiBottomTab
import app.zhiwei.chatreview.ui.components.ZhiweiTopBar
import app.zhiwei.chatreview.ui.theme.ZhiweiPalette
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: UserSettings,
    modelStatus: ModelAssetStatus?,
    diagnosticOutput: String?,
    isRunningDiagnostic: Boolean,
    showUpdateDialog: Boolean,
    updateState: AppUpdateUiState,
    onBack: () -> Unit,
    onChangeArchivePromptMode: (ArchivePromptMode) -> Unit,
    onChangeStorageMode: (mode: StorageMode, purgeExistingTexts: Boolean) -> Unit,
    onRequestExportJson: (includeDialogueText: Boolean) -> Unit,
    onRequestExportCsv: (includeDialogueText: Boolean) -> Unit,
    onWipeAllData: () -> Unit,
    onRunOnDeviceDiagnostics: () -> Unit,
    onOpenRepoUrl: () -> Unit,
    onCheckForUpdate: () -> Unit,
    onRetryCheckForUpdate: () -> Unit,
    onStartUpdateDownload: (ReleaseUpdateInfo) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onInstallUpdateApk: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    modifier: Modifier = Modifier,
    onSetProDataMode: (Boolean) -> Unit = {},
    onSelectBottomTab: (ZhiweiBottomTab) -> Unit = { tab ->
        if (tab == ZhiweiBottomTab.INTERPRET) onBack()
    },
    aiDraftConfig: AiDraftConfig = AiDraftConfig(),
    onSetAiDraftEnabled: (Boolean) -> Unit = {},
    onSaveAiDraftConfig: (LlmProviderPreset, String, String, String?) -> Unit = { _, _, _, _ -> },
    onClearAiDraftApiKey: () -> Unit = {},
    contacts: List<ContactSummary> = emptyList(),
    totalRecordCount: Int = 0,
    onOpenContactsManagement: () -> Unit = {},
    onDeleteContactHistory: (contactId: String, removeContact: Boolean) -> Unit = { _, _ -> },
    showBottomBar: Boolean = true,
) {
    var showArchiveModeDialog by remember { mutableStateOf(false) }
    var showStorageModeDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showManageHistoryDialog by remember { mutableStateOf(false) }
    var contactPendingDelete by remember { mutableStateOf<ContactSummary?>(null) }
    var showWipeConfirmDialog by remember { mutableStateOf(false) }
    var showDisclaimerDialog by remember { mutableStateOf(false) }
    var showPrivacyWhitepaperDialog by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var showAiKeyConfigDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = ZhiweiPalette.PaperSurface,
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
        topBar = {
            ZhiweiTopBar(
                title = "我的",
                onBack = null,
                trailing = {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        color = ZhiweiPalette.StoneMuted,
                        modifier = Modifier.padding(end = 14.dp),
                    )
                },
            )
        },
        bottomBar = {
            if (showBottomBar) {
                ZhiweiBottomNavBar(
                    selectedTab = ZhiweiBottomTab.MINE,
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Lightweight calm privacy assurance bar (tap to expand full whitepaper)
            PaperCard(
                containerColor = ZhiweiPalette.GlowPositive,
                borderColor = ZhiweiPalette.SagePrimary.copy(alpha = 0.25f),
                cornerRadius = 18.dp,
                onClick = { showPrivacyWhitepaperDialog = true },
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
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(ZhiweiPalette.SagePrimary),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "所有分析都在手机本地完成，聊天记录不会上传",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = ZhiweiPalette.OnCeladonContainer,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "详情 ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = ZhiweiPalette.SagePrimary,
                    )
                }
            }

            // Group 1: 记录与隐私
            SectionLabel("记录与隐私")
            PaperCard(containerColor = ZhiweiPalette.IvoryCard, cornerRadius = 18.dp) {
                SettingRow(
                    title = "保存方式",
                    subtitle = "记录全部加密存在本机，默认不留聊天原文",
                    trailingText = settings.storageMode.shortLabel,
                    onClick = { showStorageModeDialog = true },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = ZhiweiPalette.InkOutline)
                SettingRow(
                    title = "记录提醒",
                    subtitle = "默认不打扰，解读完按需保存",
                    trailingText = settings.archivePromptMode.shortLabel,
                    onClick = { showArchiveModeDialog = true },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = ZhiweiPalette.InkOutline)
                SettingRow(
                    title = "导出备份",
                    subtitle = "导出备份文件到手机本地目录",
                    trailingText = "导出 ›",
                    onClick = { showExportDialog = true },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = ZhiweiPalette.InkOutline)
                SettingRow(
                    title = "管理或清空记录",
                    subtitle = if (contacts.isEmpty() && totalRecordCount == 0) {
                        "当前还没有保存的记录"
                    } else {
                        "共 ${contacts.size} 位对象 · $totalRecordCount 条记录"
                    },
                    trailingText = "管理 ›",
                    onClick = { showManageHistoryDialog = true },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = ZhiweiPalette.InkOutline)
                SettingRow(
                    title = "彻底清空所有记录",
                    subtitle = "清空后无法恢复，所有本机记录与对象一并清除",
                    trailingText = "清空",
                    isDestructive = true,
                    onClick = { showWipeConfirmDialog = true },
                )
            }

            // Group 2: 回复灵感助手 (formerly BYOK AI reply draft)
            SectionLabel("回复灵感助手")
            PaperCard(containerColor = ZhiweiPalette.IvoryCard, cornerRadius = 18.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "开启回复灵感助手",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "帮你顺着当下氛围起个回复草稿，默认关闭",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.StoneMuted,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = aiDraftConfig.enabled,
                        onCheckedChange = onSetAiDraftEnabled,
                        colors = SwitchDefaults.colors(checkedTrackColor = ZhiweiPalette.SagePrimary),
                    )
                }
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = ZhiweiPalette.InkOutline)
                SettingRow(
                    title = "自定义接口与模型",
                    subtitle = "${aiDraftConfig.providerPreset.displayName} · 仅在手动点击生成时联网",
                    trailingText = if (aiDraftConfig.hasApiKey) "已配置 ›" else "去配置 ›",
                    onClick = { showAiKeyConfigDialog = true },
                )
            }

            // Group 3: 显示偏好
            SectionLabel("显示偏好")
            PaperCard(containerColor = ZhiweiPalette.IvoryCard, cornerRadius = 18.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "专业数据模式",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = ZhiweiPalette.CharcoalInk,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "开启后在结果页和趋势页直接显示具体分值与原始维度",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.StoneMuted,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = settings.proDataMode,
                        onCheckedChange = onSetProDataMode,
                        colors = SwitchDefaults.colors(checkedTrackColor = ZhiweiPalette.SagePrimary),
                    )
                }
            }

            // Group 4: 关于知微 (technical diagnostics folded into secondary dialog)
            SectionLabel("关于知微")
            PaperCard(containerColor = ZhiweiPalette.IvoryCard, cornerRadius = 18.dp) {
                SettingRow(
                    title = "使用边界说明",
                    subtitle = "仅作对话表现参考，不替代现实沟通与判断",
                    trailingText = "查看 ›",
                    onClick = { showDisclaimerDialog = true },
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = ZhiweiPalette.InkOutline)
                val updateTrailing = when (updateState) {
                    is AppUpdateUiState.Checking -> "检查中…"
                    is AppUpdateUiState.Downloading -> {
                        updateState.progressFraction?.let { "${(it * 100).toInt()}%" } ?: "下载中…"
                    }
                    is AppUpdateUiState.UpdateAvailable -> "有新版 ›"
                    is AppUpdateUiState.ReadyToInstall,
                    is AppUpdateUiState.NeedInstallPermission,
                    -> "待安装 ›"
                    else -> "检查 ›"
                }
                SettingRow(
                    title = "检查更新",
                    subtitle = "当前版本 v${BuildConfig.VERSION_NAME} · 手动点击才联网检查",
                    trailingText = updateTrailing,
                    onClick = onCheckForUpdate,
                )
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = ZhiweiPalette.InkOutline)
                SettingRow(
                    title = "关于与本机诊断",
                    subtitle = "查看本机离线组件状态、开源仓库与自检工具",
                    trailingText = "查看 ›",
                    onClick = { showDiagnosticsDialog = true },
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }

    if (showPrivacyWhitepaperDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyWhitepaperDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("隐私与数据安全", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "1. 纯本地分析：所有截图识别与语气解读都在你的手机上离线完成，聊天内容与原图不会上传服务器。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "2. 临时图自动清理：导入的聊天截图在识别后会自动清理，不保留原图，也不申请相册整库或通讯录权限。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "3. 本机加密存储：所有保存的关系记录均使用 SQLCipher AES-256 整库加密存储在手机本地，随时可单条删除或彻底清空。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "4. 联网边界：仅在你手动点击「检查更新」（经 ${UpdateLinks.MIRROR_HOST}）或主动开启「回复灵感助手」并点击生成时才会访问网络。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyWhitepaperDialog = false }) { Text("我知道了") }
            },
        )
    }

    if (showArchiveModeDialog) {
        AlertDialog(
            onDismissRequest = { showArchiveModeDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("归档方式", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArchivePromptMode.entries.forEach { mode ->
                        val selected = settings.archivePromptMode == mode
                        PaperCard(
                            containerColor = if (selected) ZhiweiPalette.CeladonContainer else ZhiweiPalette.LinenLow,
                            borderColor = if (selected) ZhiweiPalette.SagePrimary else ZhiweiPalette.InkOutline,
                            cornerRadius = 12.dp,
                            onClick = {
                                onChangeArchivePromptMode(mode)
                                showArchiveModeDialog = false
                            },
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(mode.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (mode == ArchivePromptMode.MANUAL) {
                                        "默认推荐：不弹窗打扰，由你在结果页按需点击归档。"
                                    } else {
                                        "分析完成后主动弹出归档确认弹窗，仍需点击确认才落盘。"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ZhiweiPalette.WarmGraphite,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showArchiveModeDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showStorageModeDialog) {
        var purgeTextsOnDowngrade by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showStorageModeDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("档案保存内容", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StorageMode.entries.forEach { mode ->
                        val selected = settings.storageMode == mode
                        PaperCard(
                            containerColor = if (selected) ZhiweiPalette.CeladonContainer else ZhiweiPalette.LinenLow,
                            borderColor = if (selected) ZhiweiPalette.SagePrimary else ZhiweiPalette.InkOutline,
                            cornerRadius = 12.dp,
                            onClick = {
                                onChangeStorageMode(
                                    mode,
                                    mode == StorageMode.METRICS_ONLY && purgeTextsOnDowngrade,
                                )
                                showStorageModeDialog = false
                            },
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(mode.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (mode == StorageMode.METRICS_ONLY) {
                                        "默认推荐：仅存日期、分数、四维指标、形态与备忘，不留聊天原文。"
                                    } else {
                                        "在整库 AES-256 加密前提下，同步保存核对后的纯文本对话，列表页绝不露出。"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ZhiweiPalette.WarmGraphite,
                                )
                            }
                        }
                    }
                    if (settings.storageMode == StorageMode.METRICS_AND_TEXT) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { purgeTextsOnDowngrade = !purgeTextsOnDowngrade },
                        ) {
                            Checkbox(
                                checked = purgeTextsOnDowngrade,
                                onCheckedChange = { purgeTextsOnDowngrade = it },
                            )
                            Text(
                                text = "切回 L1 时同步清除历史记录中已存的对话原文（保留趋势分数）",
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showStorageModeDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showExportDialog) {
        var includeDialogue by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("结构化明文导出", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "提醒：导出的 JSON / CSV 文件为明文，请妥善保管并避免误传公共网盘。默认仅导出指标与形态，不含对话原文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.OnTerracottaContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(ZhiweiPalette.TerracottaContainer)
                            .padding(10.dp),
                    )
                    if (settings.storageMode == StorageMode.METRICS_AND_TEXT) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { includeDialogue = !includeDialogue },
                        ) {
                            Checkbox(checked = includeDialogue, onCheckedChange = { includeDialogue = it })
                            Text("额外包含历史中保存的对话原文", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                showExportDialog = false
                                onRequestExportJson(includeDialogue)
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("导出 JSON")
                        }
                        OutlinedButton(
                            onClick = {
                                showExportDialog = false
                                onRequestExportCsv(includeDialogue)
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("导出 CSV")
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text("取消") }
            },
        )
    }

    if (showManageHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showManageHistoryDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("按联系人 / 单条删除历史", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "可在此按联系人批量删除历史记录，或前往加密档案页的时间线逐条删除单条记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                    if (contacts.isEmpty()) {
                        Text(
                            text = if (totalRecordCount > 0) {
                                "当前仅有 $totalRecordCount 条未分组记录，请前往加密档案页逐条管理。"
                            } else {
                                "暂无可清理的联系人档案或历史记录。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = ZhiweiPalette.StoneMuted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ZhiweiPalette.LinenLow)
                                .padding(12.dp),
                        )
                    } else {
                        contacts.forEach { summary ->
                            PaperCard(
                                containerColor = ZhiweiPalette.LinenLow,
                                borderColor = ZhiweiPalette.InkOutline,
                                cornerRadius = 12.dp,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = summary.contact.displayName,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = ZhiweiPalette.CharcoalInk,
                                        )
                                        Text(
                                            text = "${summary.contact.relationTag.label} · ${summary.recordCount} 条记录",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ZhiweiPalette.StoneMuted,
                                        )
                                    }
                                    IconButton(
                                        onClick = { contactPendingDelete = summary },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "删除「${summary.contact.displayName}」历史或档案",
                                            tint = ZhiweiPalette.CinnabarError,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                OutlinedButton(
                    onClick = {
                        showManageHistoryDialog = false
                        onOpenContactsManagement()
                    },
                ) {
                    Text("去档案页逐条删除", color = ZhiweiPalette.SagePrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManageHistoryDialog = false }) {
                    Text("关闭", color = ZhiweiPalette.WarmGraphite)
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
                            "该联系人名下共有 ${pendingContact.recordCount} 条加密历史记录。删除后立即执行数据库空闲页擦除，不可恢复。"
                        } else {
                            "将永久删除「${pendingContact.contact.displayName}」的空白联系人档案，不可恢复。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                    if (pendingContact.recordCount > 0) {
                        OutlinedButton(
                            onClick = {
                                onDeleteContactHistory(pendingContact.contact.id, false)
                                contactPendingDelete = null
                            },
                            border = BorderStroke(1.dp, ZhiweiPalette.CinnabarError.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "仅清空 ${pendingContact.recordCount} 条记录（保留档案）",
                                color = ZhiweiPalette.CinnabarError,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteContactHistory(pendingContact.contact.id, true)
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

    if (showWipeConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showWipeConfirmDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("清空全部本机档案？", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    text = "将永久删除全部联系人、历次好感度记录、加密数据库文件与 Keystore 密钥。此操作不可撤销。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ZhiweiPalette.WarmGraphite,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeConfirmDialog = false
                        onWipeAllData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.CinnabarError),
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirmDialog = false }) { Text("取消") }
            },
        )
    }

    if (showDisclaimerDialog) {
        AlertDialog(
            onDismissRequest = { showDisclaimerDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("分析边界与隐私承诺", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1. ${ConclusionRuleEngine.BOUNDARY_DISCLAIMER}。", style = MaterialTheme.typography.bodySmall)
                    Text("2. 聊天片段易受情绪、忙闲与语境缺失影响，短对话结果自动降权，请结合现实沟通判断。", style = MaterialTheme.typography.bodySmall)
                    Text("3. 推理、OCR 与归档全程本机运行，聊天内容与截图永不上云、永不保存原图；网络权限仅用于手动检查更新，不申请系统通讯录权限。", style = MaterialTheme.typography.bodySmall)
                    Text("4. 下一步建议姿态全部由本机确定性规则生成，尊重双方边界，绝不提供施压或操控话术。", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showDisclaimerDialog = false }) { Text("我知道了") }
            },
        )
    }

    if (showUpdateDialog) {
        AlertDialog(
            onDismissRequest = onDismissUpdateDialog,
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("应用内检查更新", style = MaterialTheme.typography.titleLarge) },
            text = {
                InAppUpdateDialogContent(
                    updateState = updateState,
                    onRetryCheck = onRetryCheckForUpdate,
                    onStartDownload = onStartUpdateDownload,
                    onCancelDownload = onCancelUpdateDownload,
                    onInstallApk = onInstallUpdateApk,
                )
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onDismissUpdateDialog) {
                    Text(
                        text = if (updateState is AppUpdateUiState.Downloading) "后台下载" else "关闭",
                        color = ZhiweiPalette.WarmGraphite,
                    )
                }
            },
        )
    }

    if (showDiagnosticsDialog) {
        val modelMb = modelStatus?.let {
            String.format(Locale.US, "%.1f MB", it.modelSizeBytes / 1048576.0)
        } ?: "28.3 MB"
        AlertDialog(
            onDismissRequest = { showDiagnosticsDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("关于与本机诊断", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "知微 v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) · ${BuildConfig.APPLICATION_ID}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = ZhiweiPalette.CharcoalInk,
                    )
                    Text(
                        text = if (modelStatus?.isReady == true) {
                            "推理模型：v5 W4A32 · $modelMb · ${modelStatus.vocabSize} 词表 · arm64-v8a · SHA-256 ${modelStatus.sha256Prefix}"
                        } else {
                            "推理模型：${modelStatus?.errorMessage ?: "初始化中…"}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                    Text(
                        text = "OCR 引擎：PP-OCRv6 tiny (ONNX Runtime) · 加密库：SQLCipher AES-256",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                    TextButton(
                        onClick = onOpenRepoUrl,
                        modifier = Modifier.align(Alignment.Start),
                    ) {
                        Text("开源仓库：${UpdateLinks.REPO_DISPLAY} ›", color = ZhiweiPalette.SagePrimary)
                    }
                    HorizontalDivider(color = ZhiweiPalette.InkOutline)
                    Text(
                        text = "本机自检：验证内置 W4A32 模型与分词器在当前设备上的 4 组基准推理误差（门槛 ≤0.10）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                    if (diagnosticOutput != null) {
                        Text(
                            text = diagnosticOutput,
                            style = MaterialTheme.typography.labelSmall,
                            color = ZhiweiPalette.CharcoalInk,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ZhiweiPalette.LinenLow)
                                .padding(10.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onRunOnDeviceDiagnostics,
                    enabled = !isRunningDiagnostic,
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text(if (isRunningDiagnostic) "运行中…" else "运行 4 组端侧自检")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiagnosticsDialog = false }) { Text("关闭") }
            },
        )
    }

    if (showAiKeyConfigDialog) {
        var presetDraft by remember(aiDraftConfig) { mutableStateOf(aiDraftConfig.providerPreset) }
        var baseUrlDraft by remember(aiDraftConfig) { mutableStateOf(aiDraftConfig.baseUrl) }
        var modelDraft by remember(aiDraftConfig) { mutableStateOf(aiDraftConfig.modelName) }
        var apiKeyDraft by remember { mutableStateOf("") }
        var showKeyPlaintext by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showAiKeyConfigDialog = false },
            containerColor = ZhiweiPalette.IvoryCard,
            title = { Text("配置自备 LLM Key", style = MaterialTheme.typography.titleLarge) },
            text = {
                AiKeyConfigDialogContent(
                    preset = presetDraft,
                    baseUrl = baseUrlDraft,
                    modelName = modelDraft,
                    apiKeyInput = apiKeyDraft,
                    hasExistingKey = aiDraftConfig.hasApiKey,
                    showKeyPlaintext = showKeyPlaintext,
                    onSelectPreset = { next ->
                        presetDraft = next
                        if (next != LlmProviderPreset.CUSTOM) {
                            baseUrlDraft = next.defaultBaseUrl
                            modelDraft = next.defaultModel
                        }
                    },
                    onBaseUrlChange = { baseUrlDraft = it },
                    onModelNameChange = { modelDraft = it },
                    onApiKeyChange = { apiKeyDraft = it },
                    onToggleShowKey = { showKeyPlaintext = !showKeyPlaintext },
                    onClearSavedKey = {
                        onClearAiDraftApiKey()
                        apiKeyDraft = ""
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveAiDraftConfig(
                            presetDraft,
                            baseUrlDraft,
                            modelDraft,
                            apiKeyDraft.takeIf { it.isNotBlank() },
                        )
                        showAiKeyConfigDialog = false
                    },
                    enabled = baseUrlDraft.trim().startsWith("https://") && modelDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                ) {
                    Text("加密保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAiKeyConfigDialog = false }) {
                    Text("取消", color = ZhiweiPalette.WarmGraphite)
                }
            },
        )
    }
}

@Composable
internal fun AiKeyConfigDialogContent(
    preset: LlmProviderPreset,
    baseUrl: String,
    modelName: String,
    apiKeyInput: String,
    hasExistingKey: Boolean,
    showKeyPlaintext: Boolean,
    onSelectPreset: (LlmProviderPreset) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onModelNameChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleShowKey: () -> Unit,
    onClearSavedKey: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "兼容 OpenAI Chat Completions 接口，密钥仅经 Android Keystore AES-256-GCM 加密存本机，永不打印、不入云备份。",
            style = MaterialTheme.typography.labelSmall,
            color = ZhiweiPalette.WarmGraphite,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(ZhiweiPalette.LinenLow)
                .padding(10.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LlmProviderPreset.entries.forEach { item ->
                SoftTagChip(
                    text = item.displayName,
                    selected = preset == item,
                    onClick = { onSelectPreset(item) },
                )
            }
        }
        OutlinedTextField(
            value = baseUrl,
            onValueChange = onBaseUrlChange,
            label = { Text("HTTPS 接口地址（Base URL）") },
            singleLine = true,
            isError = baseUrl.isNotBlank() && !baseUrl.trim().startsWith("https://"),
            supportingText = if (baseUrl.isNotBlank() && !baseUrl.trim().startsWith("https://")) {
                { Text("仅允许 https:// 加密地址") }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = modelName,
            onValueChange = onModelNameChange,
            label = { Text("模型名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = onApiKeyChange,
            label = {
                Text(if (hasExistingKey) "API Key（已加密保存，留空保持不变）" else "API Key（本地加密存储）")
            },
            placeholder = { Text(if (hasExistingKey) "输入新密钥以覆盖" else "sk-...") },
            singleLine = true,
            visualTransformation = if (showKeyPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = onToggleShowKey) {
                    Text(
                        text = if (showKeyPlaintext) "隐藏" else "显示",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.SagePrimary,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (hasExistingKey) {
            TextButton(onClick = onClearSavedKey) {
                Text("清除已保存的 API Key", color = ZhiweiPalette.CinnabarError)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = ZhiweiPalette.WarmGraphite,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    trailingText: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (isDestructive) ZhiweiPalette.CinnabarError else ZhiweiPalette.CharcoalInk,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = ZhiweiPalette.StoneMuted,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = trailingText,
            style = MaterialTheme.typography.labelLarge,
            color = if (isDestructive) ZhiweiPalette.CinnabarError else ZhiweiPalette.SagePrimary,
        )
    }
}

@Composable
private fun ModelStatusRow(
    title: String,
    subtitle: String,
    badge: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = ZhiweiPalette.CharcoalInk,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = ZhiweiPalette.StoneMuted,
            )
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = ZhiweiPalette.CeladonContainer,
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = ZhiweiPalette.OnCeladonContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
internal fun InAppUpdateDialogContent(
    updateState: AppUpdateUiState,
    onRetryCheck: () -> Unit,
    onStartDownload: (ReleaseUpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallApk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "当前版本：v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = ZhiweiPalette.CharcoalInk,
        )

        when (updateState) {
            AppUpdateUiState.Idle,
            AppUpdateUiState.Checking,
            -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 8.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = ZhiweiPalette.SagePrimary,
                    )
                    Text(
                        text = "正在通过加速站检查最新版本…",
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                }
            }

            is AppUpdateUiState.UpToDate -> {
                Text(
                    text = "当前已是最新版本（${updateState.latestTag}），无需更新。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.OnCeladonContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ZhiweiPalette.CeladonContainer.copy(alpha = 0.72f))
                        .padding(10.dp),
                )
                OutlinedButton(
                    onClick = onRetryCheck,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("重新检查", color = ZhiweiPalette.CharcoalInk)
                }
            }

            is AppUpdateUiState.UpdateAvailable -> {
                val release = updateState.release
                val sizeLabel = if (release.apkSizeBytes > 0L) {
                    " · ${formatApkSize(release.apkSizeBytes)}"
                } else {
                    ""
                }
                Text(
                    text = "发现新版本：${release.tagName}$sizeLabel",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = ZhiweiPalette.SagePrimary,
                )
                if (release.releaseNotes.isNotBlank()) {
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = ZhiweiPalette.WarmGraphite,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ZhiweiPalette.LinenLow)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    )
                }
                Text(
                    text = "下载源：${UpdateLinks.MIRROR_HOST} 加速站（应用内直下安装，不上传聊天内容）",
                    style = MaterialTheme.typography.labelSmall,
                    color = ZhiweiPalette.StoneMuted,
                )
                Button(
                    onClick = { onStartDownload(release) },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("立即下载并安装")
                }
            }

            is AppUpdateUiState.Downloading -> {
                val pct = updateState.progressFraction
                Text(
                    text = "正在下载 ${updateState.release.tagName}（加速站：${UpdateLinks.MIRROR_HOST}）",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = ZhiweiPalette.CharcoalInk,
                )
                if (pct != null) {
                    LinearProgressIndicator(
                        progress = { pct },
                        color = ZhiweiPalette.SagePrimary,
                        trackColor = ZhiweiPalette.LinenLow,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "${formatApkSize(updateState.downloadedBytes)} / ${formatApkSize(updateState.totalBytes)} (${(pct * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                } else {
                    LinearProgressIndicator(
                        color = ZhiweiPalette.SagePrimary,
                        trackColor = ZhiweiPalette.LinenLow,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "已下载 ${formatApkSize(updateState.downloadedBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZhiweiPalette.WarmGraphite,
                    )
                }
                OutlinedButton(
                    onClick = onCancelDownload,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("取消下载", color = ZhiweiPalette.WarmGraphite)
                }
            }

            is AppUpdateUiState.ReadyToInstall -> {
                Text(
                    text = "新版安装包 ${updateState.release.tagName} 已下载校验完成，可立即安装；安装完成后会自动清理本机安装包缓存。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.OnCeladonContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ZhiweiPalette.CeladonContainer.copy(alpha = 0.72f))
                        .padding(10.dp),
                )
                Button(
                    onClick = onInstallApk,
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("立即安装")
                }
            }

            is AppUpdateUiState.NeedInstallPermission -> {
                Text(
                    text = "新版安装包 ${updateState.release.tagName} 已就绪，请先在系统设置中允许知微「安装未知应用」，授权返回后将自动调起安装。",
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.OnTerracottaContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ZhiweiPalette.TerracottaContainer)
                        .padding(10.dp),
                )
                Button(
                    onClick = onInstallApk,
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("前往授权并安装")
                }
            }

            is AppUpdateUiState.Error -> {
                Text(
                    text = updateState.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = ZhiweiPalette.OnTerracottaContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ZhiweiPalette.TerracottaContainer)
                        .padding(10.dp),
                )
                val retryRel = updateState.retryRelease
                Button(
                    onClick = {
                        if (retryRel != null) onStartDownload(retryRel) else onRetryCheck()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ZhiweiPalette.SagePrimary),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (retryRel != null) "重试下载" else "重新检查")
                }
            }
        }
    }
}

private fun formatApkSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
