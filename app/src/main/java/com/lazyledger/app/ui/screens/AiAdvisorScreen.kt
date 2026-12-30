package com.lazyledger.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lazyledger.app.data.local.AiScheduledTaskEntity
import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.ScheduleFrequency
import com.lazyledger.app.domain.LocalInsightEngine
import com.lazyledger.app.service.ReportNotificationHelper
import com.lazyledger.app.ui.LazyLedgerUiState
import com.lazyledger.app.ui.components.KakeiboCard
import com.lazyledger.app.ui.components.KakeiboMarkdownText
import com.lazyledger.app.ui.components.SectionHeader
import com.lazyledger.app.ui.theme.HoneyAccent
import com.lazyledger.app.ui.theme.HoneyContainer
import com.lazyledger.app.ui.theme.IndigoAccent
import com.lazyledger.app.ui.theme.IndigoContainer
import com.lazyledger.app.ui.theme.InkPrimary
import com.lazyledger.app.ui.theme.InkSecondary
import com.lazyledger.app.ui.theme.MatchaContainer
import com.lazyledger.app.ui.theme.MatchaPrimary
import com.lazyledger.app.ui.theme.PersimmonAccent
import com.lazyledger.app.ui.theme.SubtleDivider
import com.lazyledger.app.ui.theme.WarmBorder
import com.lazyledger.app.ui.theme.WashiSurfaceVariant
import com.lazyledger.app.ui.theme.tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiAdvisorScreen(
    uiState: LazyLedgerUiState,
    highlightedReportTaskId: Long? = null,
    onDismissHighlightedReport: () -> Unit = {},
    onSelectProvider: (AiProvider) -> Unit,
    onSaveAiConfig: (String, String?, String?, String?) -> Unit,
    onTestConnection: () -> Unit,
    onRunQuickPrompt: (LocalInsightEngine.QuickPrompt) -> Unit,
    onAskQuestion: (String) -> Unit,
    onToggleTask: (Long, Boolean) -> Unit,
    onTestRunTask: (AiScheduledTaskEntity) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onAddTask: (String, String, ScheduleFrequency, Int, Int, AiProvider) -> Unit,
    onUpdateTask: (Long, String, String, ScheduleFrequency, Int, Int, AiProvider) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var questionText by remember { mutableStateOf("") }
    var showNewTaskDialog by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<AiScheduledTaskEntity?>(null) }
    var deletingTask by remember { mutableStateOf<AiScheduledTaskEntity?>(null) }
    var showConfigDialog by remember { mutableStateOf(false) }
    var viewingReportTask by remember { mutableStateOf<AiScheduledTaskEntity?>(null) }
    var hasPostNotifPermission by remember {
        mutableStateOf(ReportNotificationHelper.hasPostNotificationPermission(context))
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPostNotifPermission = granted
        onShowMessage(if (granted) "已开启 AI 定时报告通知推送" else "未授予通知权限，报告仍会保存在本页中")
    }

    // Open full report modal when user taps a system notification
    LaunchedEffect(highlightedReportTaskId, uiState.scheduledTasks) {
        if (highlightedReportTaskId != null) {
            val match = uiState.scheduledTasks.firstOrNull { it.id == highlightedReportTaskId }
            if (match != null) {
                viewingReportTask = match
                onDismissHighlightedReport()
            }
        }
    }

    val activeProvider = uiState.preferences.activeAiProvider
    val isConfigured = uiState.isActiveProviderConfigured()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "AI アドバイザー",
                        style = MaterialTheme.typography.labelLarge,
                        color = IndigoAccent
                    )
                    Text(
                        text = "AI 账本顾问",
                        style = MaterialTheme.typography.headlineMedium,
                        color = InkPrimary
                    )
                }
                OutlinedButton(
                    onClick = { showConfigDialog = true },
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, IndigoAccent.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Key,
                        contentDescription = null,
                        tint = IndigoAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("配置连接", color = IndigoAccent)
                }
            }
        }

        // 模型切换胶囊（云端 agy / 云端 codex / DeepSeek / Gemini）
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AiProvider.entries) { provider ->
                    val selected = provider == activeProvider
                    val ready = uiState.isProviderConfigured(provider)
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectProvider(provider) },
                        label = {
                            Text(
                                text = if (ready) "${provider.displayName} ✓" else provider.displayName,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = IndigoAccent,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
        }

        // 连接状态与加密存储说明卡
        item {
            KakeiboCard(
                containerColor = if (isConfigured) IndigoContainer else Color.White,
                borderColor = IndigoAccent.copy(alpha = 0.30f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isConfigured) MatchaPrimary else HoneyAccent)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isConfigured) {
                                "${activeProvider.shortBadge} · 已加密就绪"
                            } else {
                                "${activeProvider.shortBadge} · 未填凭证（当前本地预览）"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (activeProvider.usesCloudBridge) {
                                "服务地址：${uiState.preferences.cloudBridgeUrl}（走云服务器 CLI 订阅额度）"
                            } else {
                                "直连接口：${activeProvider.endpointHint} · 仅发脱敏聚合统计"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary
                        )
                    }
                }

                if (!uiState.aiStatusBanner.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.85f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (uiState.isAiBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = IndigoAccent
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = uiState.aiStatusBanner,
                            style = MaterialTheme.typography.labelMedium,
                            color = IndigoAccent
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { showConfigDialog = true },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isConfigured) "修改配置" else "填入云端口令 / Key", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        enabled = isConfigured && !uiState.isAiBusy,
                        onClick = onTestConnection,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, IndigoAccent.copy(alpha = 0.4f)),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("一键测通", color = IndigoAccent, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 快捷分析 + 对话查账
        item {
            KakeiboCard {
                SectionHeader(
                    title = "对话式查账与一键洞察",
                    subtitle = if (isConfigured) "实时发送脱敏账单统计至 ${activeProvider.shortBadge}" else "未配口令时自动走本地统计预览"
                )
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LocalInsightEngine.QuickPrompt.entries.forEach { prompt ->
                        AssistChip(
                            enabled = !uiState.isAiBusy,
                            onClick = { onRunQuickPrompt(prompt) },
                            label = { Text(prompt.label, style = MaterialTheme.typography.labelLarge) },
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = IndigoContainer,
                                labelColor = IndigoAccent
                            ),
                            border = BorderStroke(1.dp, IndigoAccent.copy(alpha = 0.25f))
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    uiState.chatMessages.takeLast(8).forEach { msg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.90f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (msg.isUser) MatchaContainer else WashiSurfaceVariant)
                                    .padding(12.dp)
                            ) {
                                if (!msg.isUser && msg.providerTag != null) {
                                    Text(
                                        text = msg.providerTag,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = IndigoAccent,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                                if (msg.isUser) {
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodyMedium.tabular(),
                                        color = InkPrimary
                                    )
                                } else {
                                    KakeiboMarkdownText(
                                        markdown = msg.text,
                                        baseStyle = MaterialTheme.typography.bodyMedium.tabular(),
                                        textColor = InkPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = questionText,
                        onValueChange = { questionText = it },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        singleLine = true,
                        enabled = !uiState.isAiBusy,
                        placeholder = { Text("问问 AI：我最近哪项小额花超了？") }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        enabled = questionText.isNotBlank() && !uiState.isAiBusy,
                        onClick = {
                            onAskQuestion(questionText)
                            questionText = ""
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        if (uiState.isAiBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "发送",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // AI 定时分析任务（WorkManager 真后台调度 + 推送通知）
        item {
            KakeiboCard {
                SectionHeader(
                    title = "AI 定时分析任务",
                    subtitle = "WorkManager 后台准时唤醒，点击推送通知直达完整报告",
                    trailing = {
                        Button(
                            onClick = { showNewTaskDialog = true },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("新建", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                )

                if (!hasPostNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(HoneyContainer)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = HoneyAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "开启通知权限后，定时报告会自动弹出摘要提醒",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        TextButton(
                            onClick = {
                                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        ) {
                            Text("开启", color = MatchaPrimary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                if (uiState.scheduledTasks.isEmpty()) {
                    Text(
                        text = "还没有定时任务，点右上角「新建」创建一个每日或每周自动分析。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        uiState.scheduledTasks.forEach { task ->
                            ScheduledTaskCard(
                                task = task,
                                busy = uiState.isAiBusy,
                                onToggle = { onToggleTask(task.id, it) },
                                onTestRun = { onTestRunTask(task) },
                                onEdit = { editingTask = task },
                                onViewDetail = { viewingReportTask = task },
                                onRequestDelete = { deletingTask = task }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showConfigDialog) {
        AiConfigDialog(
            currentBridgeUrl = uiState.preferences.cloudBridgeUrl,
            hasCloudToken = uiState.secretStatus.hasCloudBridgeToken,
            hasDeepSeekKey = uiState.secretStatus.hasDeepSeekKey,
            hasGeminiKey = uiState.secretStatus.hasGeminiKey,
            onDismiss = { showConfigDialog = false },
            onSave = { url, token, ds, gem ->
                onSaveAiConfig(url, token, ds, gem)
                showConfigDialog = false
            }
        )
    }

    if (showNewTaskDialog) {
        ScheduledTaskEditorDialog(
            dialogTitle = "新建 AI 定时分析任务",
            confirmLabel = "保存并调度",
            initialTitle = "每晚零碎开销小结",
            initialGoal = "汇总当天便利店与饮品小额支出，给出一句温和提醒。",
            initialFrequency = ScheduleFrequency.DAILY,
            initialHour = 22,
            initialMinute = 0,
            initialProvider = activeProvider,
            onDismiss = { showNewTaskDialog = false },
            onConfirm = { title, goal, freq, hour, minute, provider ->
                onAddTask(title, goal, freq, hour, minute, provider)
                showNewTaskDialog = false
            }
        )
    }

    editingTask?.let { task ->
        ScheduledTaskEditorDialog(
            dialogTitle = "编辑定时任务",
            confirmLabel = "保存修改",
            initialTitle = task.title,
            initialGoal = task.promptGoal,
            initialFrequency = task.frequency,
            initialHour = task.hour,
            initialMinute = task.minute,
            initialProvider = task.provider,
            onDismiss = { editingTask = null },
            onConfirm = { title, goal, freq, hour, minute, provider ->
                onUpdateTask(task.id, title, goal, freq, hour, minute, provider)
                editingTask = null
            }
        )
    }

    deletingTask?.let { task ->
        AlertDialog(
            onDismissRequest = { deletingTask = null },
            containerColor = Color.White,
            title = { Text("删除定时任务？") },
            text = {
                Text(
                    text = "确定要删除「${task.title}」（${task.formattedSchedule()}）并取消其后台调度吗？",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteTask(task.id)
                        deletingTask = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PersimmonAccent)
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTask = null }) {
                    Text("取消", color = InkSecondary)
                }
            }
        )
    }

    viewingReportTask?.let { task ->
        val runTimeFmt = remember {
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        }
        val runTimeText = task.lastRunEpochMs?.let { runTimeFmt.format(Instant.ofEpochMilli(it)) } ?: "尚未执行"
        val reportBody = task.lastSummary ?: "该任务尚未生成报告，点击「立即试跑」可马上生成并推送通知。"

        AlertDialog(
            onDismissRequest = { viewingReportTask = null },
            containerColor = Color.White,
            title = {
                Column {
                    Text(task.title, style = MaterialTheme.typography.titleLarge, color = InkPrimary)
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${task.provider.displayName} · 更新于 $runTimeText",
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = IndigoAccent
                    )
                }
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(WashiSurfaceVariant)
                            .padding(14.dp)
                    ) {
                        KakeiboMarkdownText(
                            markdown = reportBody,
                            baseStyle = MaterialTheme.typography.bodyMedium.tabular(),
                            textColor = InkPrimary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewingReportTask = null },
                    colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                ) {
                    Text("关闭")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(reportBody))
                        onShowMessage("已复制报告全文")
                    }
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("复制全文", color = IndigoAccent)
                }
            }
        )
    }
}

@Composable
private fun AiConfigDialog(
    currentBridgeUrl: String,
    hasCloudToken: Boolean,
    hasDeepSeekKey: Boolean,
    hasGeminiKey: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String?, String?, String?) -> Unit
) {
    var bridgeUrl by remember { mutableStateOf(currentBridgeUrl) }
    var cloudTokenInput by remember { mutableStateOf("") }
    var deepSeekInput by remember { mutableStateOf("") }
    var geminiInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("AI 云端桥接与密钥设置") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "自建云端桥接服务（可选）",
                    style = MaterialTheme.typography.labelLarge,
                    color = IndigoAccent,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = bridgeUrl,
                    onValueChange = { bridgeUrl = it },
                    label = { Text("服务器地址") },
                    singleLine = true,
                    placeholder = { Text("https://your-bridge.example.com") }
                )
                OutlinedTextField(
                    value = cloudTokenInput,
                    onValueChange = { cloudTokenInput = it },
                    label = { Text(if (hasCloudToken) "云端口令（已加密保存，留空不变）" else "云端口令 (Bearer Token)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    placeholder = { Text("ll_...") }
                )

                HorizontalDivider(color = SubtleDivider)
                Text(
                    text = "备选：直连自带 API Key（BYOK，可选）",
                    style = MaterialTheme.typography.labelLarge,
                    color = InkSecondary
                )
                OutlinedTextField(
                    value = deepSeekInput,
                    onValueChange = { deepSeekInput = it },
                    label = { Text(if (hasDeepSeekKey) "DeepSeek Key（已保存，留空不变）" else "DeepSeek API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    placeholder = { Text("sk-...") }
                )
                OutlinedTextField(
                    value = geminiInput,
                    onValueChange = { geminiInput = it },
                    label = { Text(if (hasGeminiKey) "Gemini Key（已保存，留空不变）" else "Gemini API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    placeholder = { Text("AIza...") }
                )
                Text(
                    text = "所有口令与 Key 均经 Android Keystore (AES-256-GCM) 加密存放在本机。",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        bridgeUrl,
                        cloudTokenInput.takeIf { it.isNotBlank() },
                        deepSeekInput.takeIf { it.isNotBlank() },
                        geminiInput.takeIf { it.isNotBlank() }
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent)
            ) {
                Text("加密保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = InkSecondary)
            }
        }
    )
}

@Composable
private fun ScheduledTaskCard(
    task: AiScheduledTaskEntity,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onTestRun: () -> Unit,
    onEdit: () -> Unit,
    onViewDetail: () -> Unit,
    onRequestDelete: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(WashiSurfaceVariant)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = IndigoAccent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${task.formattedSchedule()} · ${task.provider.displayName}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = IndigoAccent
                )
            }
            Switch(
                checked = task.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedTrackColor = MatchaPrimary)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = task.promptGoal,
            style = MaterialTheme.typography.bodyMedium,
            color = InkSecondary
        )
        if (!task.lastSummary.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .clickable { onViewDetail() }
                    .padding(10.dp)
            ) {
                Column {
                    KakeiboMarkdownText(
                        markdown = task.lastSummary,
                        baseStyle = MaterialTheme.typography.labelMedium.tabular(),
                        textColor = InkPrimary,
                        maxBlocks = 4
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "点击展开完整报告 →",
                        style = MaterialTheme.typography.labelMedium,
                        color = IndigoAccent
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                enabled = !busy,
                onClick = onTestRun,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(3.dp))
                Text("试跑", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = onEdit,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, WarmBorder),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("编辑", color = IndigoAccent, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(modifier = Modifier.weight(1f))
            TextButton(
                onClick = onRequestDelete,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除任务",
                    tint = PersimmonAccent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(3.dp))
                Text("删除", color = PersimmonAccent, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduledTaskEditorDialog(
    dialogTitle: String,
    confirmLabel: String,
    initialTitle: String,
    initialGoal: String,
    initialFrequency: ScheduleFrequency,
    initialHour: Int,
    initialMinute: Int,
    initialProvider: AiProvider,
    onDismiss: () -> Unit,
    onConfirm: (String, String, ScheduleFrequency, Int, Int, AiProvider) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var goal by remember { mutableStateOf(initialGoal) }
    var frequency by remember { mutableStateOf(initialFrequency) }
    var hourText by remember { mutableStateOf("%02d".format(initialHour)) }
    var minuteText by remember { mutableStateOf("%02d".format(initialMinute)) }
    var provider by remember { mutableStateOf(initialProvider) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(dialogTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("任务名称") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    label = { Text("分析目标") },
                    minLines = 2
                )
                Text("执行频率", style = MaterialTheme.typography.labelLarge, color = InkSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ScheduleFrequency.entries.forEach { f ->
                        FilterChip(
                            selected = frequency == f,
                            onClick = { frequency = f },
                            label = { Text(f.label) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hourText,
                        onValueChange = { hourText = it.filter(Char::isDigit).take(2) },
                        label = { Text("小时 (0-23)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = minuteText,
                        onValueChange = { minuteText = it.filter(Char::isDigit).take(2) },
                        label = { Text("分钟 (0-59)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                Text("使用后端", style = MaterialTheme.typography.labelLarge, color = InkSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiProvider.entries.forEach { p ->
                        FilterChip(
                            selected = provider == p,
                            onClick = { provider = p },
                            label = { Text(p.displayName) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        title,
                        goal,
                        frequency,
                        hourText.toIntOrNull() ?: initialHour,
                        minuteText.toIntOrNull() ?: initialMinute,
                        provider
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent)
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = InkSecondary)
            }
        }
    )
}
