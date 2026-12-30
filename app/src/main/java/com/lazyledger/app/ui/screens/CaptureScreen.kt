package com.lazyledger.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lazyledger.app.data.local.CaptureLogOutcome
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.domain.CurrencyConverter
import com.lazyledger.app.domain.QuickEntryParser
import com.lazyledger.app.service.AccessibilityPermissionHelper
import com.lazyledger.app.service.NotificationPermissionHelper
import com.lazyledger.app.service.PaymentNotificationListenerService
import com.lazyledger.app.ui.LazyLedgerUiState
import com.lazyledger.app.ui.SimulatedNotificationPreset
import com.lazyledger.app.ui.components.ChannelTag
import com.lazyledger.app.ui.components.KakeiboCard
import com.lazyledger.app.ui.components.SectionHeader
import com.lazyledger.app.ui.components.SimulatedBadge
import com.lazyledger.app.ui.theme.HoneyAccent
import com.lazyledger.app.ui.theme.HoneyContainer
import com.lazyledger.app.ui.theme.IndigoAccent
import com.lazyledger.app.ui.theme.IndigoContainer
import com.lazyledger.app.ui.theme.InkPrimary
import com.lazyledger.app.ui.theme.InkSecondary
import com.lazyledger.app.ui.theme.MatchaContainer
import com.lazyledger.app.ui.theme.MatchaPrimary
import com.lazyledger.app.ui.theme.PersimmonAccent
import com.lazyledger.app.ui.theme.PersimmonContainer
import com.lazyledger.app.ui.theme.SubtleDivider
import com.lazyledger.app.ui.theme.WarmBorder
import com.lazyledger.app.ui.theme.WashiSurfaceVariant
import com.lazyledger.app.ui.theme.tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptureScreen(
    uiState: LazyLedgerUiState,
    onToggleAutoCapture: (Boolean) -> Unit,
    onToggleAutoDeduplicate: (Boolean) -> Unit,
    onToggleAccessibilityEnrich: (Boolean) -> Unit,
    onToggleAccessibilityDiagnostic: (Boolean) -> Unit,
    onToggleSuicaAutoChargeOnly: (Boolean) -> Unit,
    onToggleGenericFallback: (Boolean) -> Unit,
    onSimulatePreset: (SimulatedNotificationPreset) -> Unit,
    onClearSimulatedTransactions: () -> Unit,
    onPickScreenshot: (Uri) -> Unit,
    onSubmitQuickEntry: (String) -> Unit,
    onSubmitAiFallback: (String) -> Unit,
    onKeepDuplicate: (Long) -> Unit,
    onIgnoreDuplicate: (Long) -> Unit,
    onClearCaptureLogs: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasNotificationPermission by remember {
        mutableStateOf(NotificationPermissionHelper.isNotificationAccessGranted(context))
    }
    var hasAccessibilityPermission by remember {
        mutableStateOf(AccessibilityPermissionHelper.isServiceEnabled(context))
    }
    var showA11yPermissionDialog by remember { mutableStateOf(false) }
    var pendingEnableA11yAfterGrant by remember { mutableStateOf(false) }

    val screenshotPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) onPickScreenshot(uri)
    }

    // Auto-refresh permission status whenever returning from Android System Settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = NotificationPermissionHelper.isNotificationAccessGranted(context)
                val a11yGranted = AccessibilityPermissionHelper.isServiceEnabled(context)
                hasAccessibilityPermission = a11yGranted
                if (pendingEnableA11yAfterGrant && a11yGranted) {
                    pendingEnableA11yAfterGrant = false
                    onToggleAccessibilityEnrich(true)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var quickInput by remember { mutableStateOf("") }
    var showSandbox by remember { mutableStateOf(false) }
    val livePreview = remember(quickInput, uiState.preferences.displayCurrency) {
        QuickEntryParser.parse(quickInput, uiState.preferences.displayCurrency)
    }
    val timeFormatter = remember {
        DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())
    }
    val simCount = remember(uiState.confirmedTransactions, uiState.suspectedDuplicates) {
        uiState.confirmedTransactions.count { it.isSimulated } +
            uiState.suspectedDuplicates.count { it.isSimulated }
    }
    val recentLogRows = remember(uiState.captureLogs) {
        uiState.captureLogs.take(15).map { log ->
            log to timeFormatter.format(Instant.ofEpochMilli(log.timestampEpochMs))
        }
    }

    val listenerConnected = uiState.isListenerServiceConnected
    val captureActive = hasNotificationPermission && uiState.preferences.autoCaptureEnabled

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column {
                Text(
                    text = "自動キャプチャ",
                    style = MaterialTheme.typography.labelLarge,
                    color = MatchaPrimary
                )
                Text(
                    text = "真机自动抓单与兜底录入",
                    style = MaterialTheme.typography.headlineMedium,
                    color = InkPrimary
                )
            }
        }

        // 1. 通知监听权限与实时状态卡（含 Android 13+ 允许受限设置引导）
        item {
            KakeiboCard(
                containerColor = if (hasNotificationPermission) Color.White else PersimmonContainer.copy(alpha = 0.45f),
                borderColor = if (hasNotificationPermission) WarmBorder else PersimmonAccent.copy(alpha = 0.45f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (hasNotificationPermission) MatchaContainer else PersimmonContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (hasNotificationPermission) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                            contentDescription = null,
                            tint = if (hasNotificationPermission) MatchaPrimary else PersimmonAccent
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            captureActive && listenerConnected -> MatchaPrimary
                                            hasNotificationPermission -> HoneyAccent
                                            else -> PersimmonAccent
                                        }
                                    )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when {
                                    captureActive && listenerConnected -> "通知监听运行中"
                                    hasNotificationPermission && !uiState.preferences.autoCaptureEnabled -> "已授权 · 当前已手动暂停"
                                    hasNotificationPermission -> "已授权 · 等待系统绑定服务"
                                    else -> "尚未开启「通知使用权」"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = InkPrimary
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (hasNotificationPermission) {
                                "后台静默监听 PayPay / 微信 / 支付宝 / 信用卡 / Suica，纯本地正则解析不上传隐私。"
                            } else {
                                "开启后无需打开本 App，付款通知弹出即自动入账。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (!hasNotificationPermission) {
                    // Android 13+ 侧载 APK 受限设置 3 步引导
                    if (NotificationPermissionHelper.isAndroid13OrHigher()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Security,
                                    contentDescription = null,
                                    tint = PersimmonAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Android 13+ 侧载安装防坑指引",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = PersimmonAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "如果「懒账本」在通知使用权里显示灰掉（受限设置）：\n1. 先点下方「打开应用详情」\n2. 点右上角「⋮」→ 选择「允许受限设置」\n3. 再返回点「开启通知使用权」打开开关",
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkSecondary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { NotificationPermissionHelper.openNotificationListenerSettings(context) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("开启通知使用权")
                        }
                        if (NotificationPermissionHelper.isAndroid13OrHigher()) {
                            OutlinedButton(
                                onClick = { NotificationPermissionHelper.openAppDetailsSettings(context) },
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, PersimmonAccent.copy(alpha = 0.6f))
                            ) {
                                Text("应用详情", color = PersimmonAccent)
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!listenerConnected) {
                            Button(
                                onClick = { PaymentNotificationListenerService.requestServiceRebind(context) },
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("重新连接监听服务")
                            }
                        }
                        OutlinedButton(
                            onClick = { NotificationPermissionHelper.openNotificationListenerSettings(context) },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, WarmBorder)
                        ) {
                            Text("系统权限设置", color = InkPrimary)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = SubtleDivider)
                Spacer(modifier = Modifier.height(10.dp))

                // 抓单策略开关组
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CaptureToggleRow(
                        icon = Icons.Rounded.NotificationsActive,
                        title = "后台自动抓单总开关",
                        subtitle = "关闭后可临时暂停后台自动入账",
                        checked = uiState.preferences.autoCaptureEnabled,
                        onCheckedChange = onToggleAutoCapture
                    )
                    CaptureToggleRow(
                        icon = Icons.Rounded.Shield,
                        title = "钱包 + 银行卡自动去重",
                        subtitle = "15 分钟内同额或跨币误差 ≤4% 时自动保留钱包明细、归档银行卡提醒",
                        checked = uiState.preferences.autoDeduplicateWalletCard,
                        onCheckedChange = onToggleAutoDeduplicate
                    )
                    CaptureToggleRow(
                        icon = Icons.Rounded.Train,
                        title = "Suica / PASMO 仅抓自动充值",
                        subtitle = "只记录 Auto-Charge 充值，避免刷闸机漏推焦虑",
                        checked = uiState.preferences.suicaAutoChargeOnly,
                        onCheckedChange = onToggleSuicaAutoChargeOnly
                    )
                    CaptureToggleRow(
                        icon = Icons.Rounded.Tune,
                        title = "通用银行 / 短信关键词兜底",
                        subtitle = "对未内置包名的银行卡消费推送也尝试按关键词匹配",
                        checked = uiState.preferences.genericKeywordFallbackEnabled,
                        onCheckedChange = onToggleGenericFallback
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        PaymentChannel.PAYPAY,
                        PaymentChannel.WECHAT_PAY,
                        PaymentChannel.ALIPAY,
                        PaymentChannel.CREDIT_CARD,
                        PaymentChannel.SUICA_PASMO
                    ).forEach { channel ->
                        ChannelTag(channel = channel)
                    }
                }
            }
        }

        // 1.5 微信/支付宝付款页商户名补全（可选开关，开启时实时检查无障碍权限）
        item {
            val a11yRunning = hasAccessibilityPermission || uiState.isAccessibilityServiceConnected
            val effectiveEnabled = a11yRunning && uiState.preferences.accessibilityEnrichEnabled
            val serviceLive = uiState.isAccessibilityServiceConnected
            KakeiboCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    effectiveEnabled && serviceLive -> MatchaPrimary
                                    effectiveEnabled -> HoneyAccent
                                    a11yRunning -> HoneyAccent
                                    else -> InkSecondary.copy(alpha = 0.4f)
                                }
                            )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "微信/支付宝付款页商户补全",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary
                        )
                        Text(
                            text = when {
                                effectiveEnabled && serviceLive -> "运行中 · 支付弹窗预缓存 + 账单详情安全回填"
                                effectiveEnabled -> "已授权但服务未连接 · 覆盖安装后请去系统无障碍重开一次"
                                a11yRunning -> "已授权无障碍 · 当前开关已暂停"
                                else -> "可选无障碍增强：解决微信通知不带店名，开启时将检查权限"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = effectiveEnabled,
                        onCheckedChange = { targetOn ->
                            if (targetOn) {
                                val grantedNow = AccessibilityPermissionHelper.isServiceEnabled(context) ||
                                    uiState.isAccessibilityServiceConnected
                                hasAccessibilityPermission = grantedNow
                                if (grantedNow) {
                                    onToggleAccessibilityEnrich(true)
                                } else {
                                    showA11yPermissionDialog = true
                                }
                            } else {
                                pendingEnableA11yAfterGrant = false
                                onToggleAccessibilityEnrich(false)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = MatchaPrimary)
                    )
                }

                if (effectiveEnabled && !serviceLive) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { AccessibilityPermissionHelper.openAccessibilitySettings(context) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, HoneyAccent.copy(alpha = 0.7f))
                    ) {
                        Text("去系统无障碍重连服务", color = HoneyAccent)
                    }
                }

                if (effectiveEnabled) {
                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(color = SubtleDivider)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "无障碍自检诊断日志",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = InkPrimary
                            )
                            Text(
                                text = "开启后切去微信支付/账单页，在下方日志查看读到几个节点（0 个=被微信 8.0+ 屏蔽），测完可关",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = uiState.preferences.accessibilityDiagnosticEnabled,
                            onCheckedChange = onToggleAccessibilityDiagnostic,
                            colors = SwitchDefaults.colors(checkedTrackColor = IndigoAccent)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "隐私与安全：仅监听微信与支付宝，独立窗口扫描（绝不读聊天页）；「账单详情」仅回填已有通用记录、绝不重复记账。",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
            }
        }

        // 2. 疑似重复拦截区（15 分钟同币同额）
        item {
            KakeiboCard(
                containerColor = if (uiState.suspectedDuplicates.isNotEmpty()) HoneyContainer else Color.White,
                borderColor = if (uiState.suspectedDuplicates.isNotEmpty()) HoneyAccent.copy(alpha = 0.55f) else WarmBorder
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (uiState.suspectedDuplicates.isNotEmpty()) Icons.Rounded.Shield else Icons.Rounded.CheckCircleOutline,
                        contentDescription = null,
                        tint = if (uiState.suspectedDuplicates.isNotEmpty()) HoneyAccent else MatchaPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.suspectedDuplicates.isNotEmpty()) {
                            "疑似重复拦截（${uiState.suspectedDuplicates.size} 笔待确认）"
                        } else {
                            "15 分钟防重复守卫 · 当前无冲突"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                }

                if (uiState.suspectedDuplicates.isEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "同币种、同金额若在 15 分钟内重复推送（如 PayPay 与信用卡同时提醒），会自动拦截到这里。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                } else {
                    Spacer(modifier = Modifier.height(10.dp))
                    uiState.suspectedDuplicates.forEach { dup ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = dup.merchant,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = InkPrimary
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        ChannelTag(channel = dup.channel)
                                        if (dup.isSimulated) {
                                            SimulatedBadge()
                                        }
                                    }
                                }
                                Text(
                                    text = CurrencyConverter.formatOriginal(dup.amountMinor, dup.currency),
                                    style = MaterialTheme.typography.titleLarge.tabular(),
                                    color = HoneyAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (!dup.rawNotificationText.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "原文：${dup.rawNotificationText}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = InkSecondary
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onIgnoreDuplicate(dup.id) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                                ) {
                                    Text("忽略重复")
                                }
                                OutlinedButton(
                                    onClick = { onKeepDuplicate(dup.id) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, HoneyAccent)
                                ) {
                                    Text("保留两笔", color = InkPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. 截图 AI 识图记账（推荐：单笔小票 / 多行账单页均可，亦支持系统分享直达）
        item {
            KakeiboCard(
                containerColor = IndigoContainer.copy(alpha = 0.55f),
                borderColor = IndigoAccent.copy(alpha = 0.35f)
            ) {
                SectionHeader(
                    title = "截图 AI 识图记账（推荐）",
                    subtitle = "支持单笔付款截图、小票或 Suica/微信多行账单页批量入账"
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    enabled = !uiState.isAiBusy,
                    onClick = { screenshotPicker.launch("image/*") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    if (uiState.isAiBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("正在识图解析中…", style = MaterialTheme.typography.titleMedium)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.ImageSearch,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("选择付款 / 账单截图自动入账", style = MaterialTheme.typography.titleMedium)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "更省事的用法：在其他 App 截屏后，直接点系统截屏浮窗的「分享 → 懒账本」，自动跳回这里一键识别入账。",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
            }
        }

        // 4. 极简一句话 / 原始通知文本兜底录入
        item {
            KakeiboCard {
                SectionHeader(
                    title = "一句话随手记（现金兜底）",
                    subtitle = "打一句如「楼下咖啡 350日元」，无需填表单"
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = quickInput,
                    onValueChange = { quickInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    placeholder = {
                        Text("例：便利店饭团 380日元 / 奶茶 16元 / PayPayでローソンに420円支払いました")
                    },
                    minLines = 2,
                    maxLines = 4
                )

                if (livePreview != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MatchaContainer)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "规则预览：${livePreview.merchant} · ${livePreview.category.label}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MatchaPrimary
                            )
                            Text(
                                text = "渠道：${livePreview.channel.label}",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkSecondary
                            )
                        }
                        Text(
                            text = CurrencyConverter.formatOriginal(livePreview.amountMinor, livePreview.currency),
                            style = MaterialTheme.typography.titleMedium.tabular(),
                            fontWeight = FontWeight.SemiBold,
                            color = MatchaPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        listOf("便利店饭团 380日元", "奶茶 16元").forEach { sample ->
                            AssistChip(
                                onClick = { quickInput = sample },
                                label = { Text(sample, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            enabled = quickInput.isNotBlank() && !uiState.isAiBusy,
                            onClick = {
                                onSubmitAiFallback(quickInput)
                                quickInput = ""
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, IndigoAccent.copy(alpha = 0.5f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text("AI 解析", color = IndigoAccent, style = MaterialTheme.typography.labelLarge)
                        }
                        Button(
                            enabled = quickInput.isNotBlank(),
                            onClick = {
                                onSubmitQuickEntry(quickInput)
                                quickInput = ""
                            },
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("入账")
                        }
                    }
                }
            }
        }

        // 4. 调试沙盒（默认折叠收起，不干扰日常真实记账）
        item(key = "capture_sandbox", contentType = "sandbox") {
            KakeiboCard {
                SectionHeader(
                    title = "调试工具 · 模拟通知测试",
                    subtitle = "所有测试数据会自动打上「模拟」标签，可随时一键清掉",
                    trailing = {
                        TextButton(onClick = { showSandbox = !showSandbox }) {
                            Text(if (showSandbox) "收起" else "展开", color = MatchaPrimary)
                        }
                    }
                )
                if (showSandbox) {
                    Spacer(modifier = Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SimulatedNotificationPreset.entries.forEach { preset ->
                            AssistChip(
                                onClick = { onSimulatePreset(preset) },
                                label = {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = preset.channel.accentColor.copy(alpha = 0.10f),
                                    labelColor = InkPrimary
                                ),
                                border = BorderStroke(1.dp, preset.channel.accentColor.copy(alpha = 0.28f))
                            )
                        }
                    }
                    if (simCount > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = onClearSimulatedTransactions,
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, WarmBorder)
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = InkSecondary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("一键清除模拟数据 ($simCount)", color = InkPrimary)
                        }
                    }
                }
            }
        }

        // 5. 抓单诊断日志（拆分为独立回收 item，滑动流畅）
        item(key = "capture_logs_header", contentType = "logs_header") {
            KakeiboCard {
                SectionHeader(
                    title = "最近抓单日志",
                    subtitle = "真机碰到没匹配上的通知文案，可在这里查看原因并补充正则",
                    trailing = {
                        if (uiState.captureLogs.isNotEmpty()) {
                            TextButton(onClick = onClearCaptureLogs) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    tint = InkSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("清空", color = InkSecondary)
                            }
                        }
                    }
                )
                if (recentLogRows.isEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "暂无抓单记录。真机收到支付通知或点击上方沙盒按钮后，这里会实时展示解析与拦截轨迹。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                }
            }
        }

        items(
            items = recentLogRows,
            key = { (log, _) -> "log_${log.id}" },
            contentType = { "log_row" }
        ) { (log, timeStr) ->
            val badgeColor = when (log.outcome) {
                CaptureLogOutcome.CAPTURED -> MatchaPrimary
                CaptureLogOutcome.AUTO_DEDUPLICATED -> MatchaPrimary
                CaptureLogOutcome.SUSPECTED_DUPLICATE -> HoneyAccent
                CaptureLogOutcome.SKIPPED -> IndigoAccent
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .padding(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(badgeColor.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = log.outcome.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = badgeColor,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (log.channel != null) {
                            Spacer(modifier = Modifier.width(6.dp))
                            ChannelTag(channel = log.channel)
                        }
                    }
                    Text(
                        text = timeStr,
                        style = MaterialTheme.typography.labelMedium.tabular(),
                        color = InkSecondary
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = log.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkPrimary
                )
                Text(
                    text = "${log.sourcePackage} · ${log.rawText}",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary,
                    maxLines = 2
                )
            }
        }
    }

    if (showA11yPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showA11yPermissionDialog = false },
            containerColor = Color.White,
            title = { Text("需要开启无障碍服务") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "开启「懒账本 · 微信/支付宝商户名补全」后，付款成功页上的真实店名会自动补全到账单中并准确分类。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = "安全范围：系统配置层严格限定仅响应微信与支付宝，跳过所有聊天界面，且永不上传屏幕文本。",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkSecondary
                    )
                    if (NotificationPermissionHelper.isAndroid13OrHigher()) {
                        Text(
                            text = "Android 13+ 提示：若在系统无障碍列表里看到开关灰掉，请先点下方「受限设置」→ 右上角「⋮」→「允许受限设置」。",
                            style = MaterialTheme.typography.labelMedium,
                            color = PersimmonAccent
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showA11yPermissionDialog = false
                        pendingEnableA11yAfterGrant = true
                        AccessibilityPermissionHelper.openAccessibilitySettings(context)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                ) {
                    Text("前往开启")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (NotificationPermissionHelper.isAndroid13OrHigher()) {
                        TextButton(
                            onClick = {
                                showA11yPermissionDialog = false
                                NotificationPermissionHelper.openAppDetailsSettings(context)
                            }
                        ) {
                            Text("受限设置", color = PersimmonAccent)
                        }
                    }
                    TextButton(onClick = { showA11yPermissionDialog = false }) {
                        Text("暂不开启", color = InkSecondary)
                    }
                }
            }
        )
    }
}

@Composable
private fun CaptureToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(WashiSurfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MatchaPrimary,
            modifier = Modifier.size(19.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = InkSecondary
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedTrackColor = MatchaPrimary)
        )
    }
}
