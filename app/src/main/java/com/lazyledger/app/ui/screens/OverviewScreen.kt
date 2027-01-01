package com.lazyledger.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.TransactionType
import com.lazyledger.app.domain.CurrencyConverter
import com.lazyledger.app.domain.QuickEntryParser
import com.lazyledger.app.ui.LazyLedgerUiState
import com.lazyledger.app.ui.components.CategoryAvatar
import com.lazyledger.app.ui.components.ChannelTag
import com.lazyledger.app.ui.components.CurrencyTogglePill
import com.lazyledger.app.ui.components.IncomeBadge
import com.lazyledger.app.ui.components.KakeiboCard
import com.lazyledger.app.ui.components.SectionHeader
import com.lazyledger.app.ui.components.SimulatedBadge
import com.lazyledger.app.ui.theme.HoneyAccent
import com.lazyledger.app.ui.theme.HoneyContainer
import com.lazyledger.app.ui.theme.IndigoAccent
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
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class OverviewPeriod(val label: String) {
    TODAY("当天"),
    MONTH("当月"),
    YEAR("当年"),
    ALL("总计")
}

@Composable
fun OverviewScreen(
    uiState: LazyLedgerUiState,
    onSelectCurrency: (CurrencyCode) -> Unit,
    onUpdateRate: (Double) -> Unit,
    onRefreshLiveRate: () -> Unit,
    onQuickAddExpense: (String) -> Unit,
    onPickScreenshot: (Uri) -> Unit,
    onJumpToCapture: () -> Unit,
    onJumpToLedger: () -> Unit
) {
    var showRateDialog by remember { mutableStateOf(false) }
    var showQuickAddDialog by remember { mutableStateOf(false) }
    var selectedPeriod by rememberSaveable { mutableStateOf(OverviewPeriod.MONTH) }

    val screenshotPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) onPickScreenshot(uri)
    }

    val allTxs = uiState.confirmedTransactions
    val zoneId = remember { ZoneId.systemDefault() }
    val todayDate = LocalDate.now(zoneId)
    val periodSubtitle = remember(selectedPeriod, todayDate) {
        when (selectedPeriod) {
            OverviewPeriod.TODAY -> "%02d月%02d日".format(todayDate.monthValue, todayDate.dayOfMonth)
            OverviewPeriod.MONTH -> "${todayDate.year}年${todayDate.monthValue}月"
            OverviewPeriod.YEAR -> "${todayDate.year}年"
            OverviewPeriod.ALL -> "累计"
        }
    }
    val txs = remember(allTxs, selectedPeriod, todayDate, zoneId) {
        val startMs = when (selectedPeriod) {
            OverviewPeriod.TODAY -> todayDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
            OverviewPeriod.MONTH -> todayDate.withDayOfMonth(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            OverviewPeriod.YEAR -> todayDate.withDayOfYear(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            OverviewPeriod.ALL -> Long.MIN_VALUE
        }
        if (startMs == Long.MIN_VALUE) allTxs else allTxs.filter { it.timestampEpochMs >= startMs }
    }
    val expenseTxs = remember(txs) { txs.filter { it.type == TransactionType.EXPENSE } }
    val incomeTxs = remember(txs) { txs.filter { it.type == TransactionType.INCOME } }
    val prefs = uiState.preferences
    val displayCurrency = prefs.displayCurrency
    val rate = prefs.jpyToCnyRate

    val totalExpenseDisplay = remember(expenseTxs, displayCurrency, rate) {
        expenseTxs.fold(BigDecimal.ZERO) { acc, tx ->
            acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, rate)
        }
    }
    val totalIncomeDisplay = remember(incomeTxs, displayCurrency, rate) {
        incomeTxs.fold(BigDecimal.ZERO) { acc, tx ->
            acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, rate)
        }
    }
    val netExpenseDisplay = remember(totalExpenseDisplay, totalIncomeDisplay) {
        totalExpenseDisplay.subtract(totalIncomeDisplay)
    }
    val jpyOriginalSum = remember(expenseTxs) {
        expenseTxs.filter { it.currency == CurrencyCode.JPY }.sumOf { it.amountMinor }
    }
    val cnyOriginalSum = remember(expenseTxs) {
        expenseTxs.filter { it.currency == CurrencyCode.CNY }.sumOf { it.amountMinor }
    }
    val smallTicketCount = remember(expenseTxs, rate) {
        expenseTxs.count { CurrencyConverter.isSmallTicket(it.amountMinor, it.currency, rate) }
    }
    val smallTicketRatio = if (expenseTxs.isEmpty()) 0 else (smallTicketCount * 100) / expenseTxs.size

    val categoryBreakdown = remember(expenseTxs, displayCurrency, rate) {
        expenseTxs.groupBy { it.category }
            .map { (cat, list) ->
                val sum = list.fold(BigDecimal.ZERO) { acc, tx ->
                    acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, rate)
                }
                Triple(cat, sum, list.size)
            }
            .sortedByDescending { it.second }
    }

    val channelBreakdown = remember(expenseTxs, displayCurrency, rate) {
        expenseTxs.groupBy { it.channel }
            .map { (ch, list) ->
                val sum = list.fold(BigDecimal.ZERO) { acc, tx ->
                    acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, rate)
                }
                Triple(ch, sum, list.size)
            }
            .sortedByDescending { it.second }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 顶部栏
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "やさしい家計簿",
                        style = MaterialTheme.typography.labelLarge,
                        color = MatchaPrimary
                    )
                    Text(
                        text = "懒账本 · 总览",
                        style = MaterialTheme.typography.headlineMedium,
                        color = InkPrimary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        enabled = !uiState.isAiBusy,
                        onClick = { screenshotPicker.launch("image/*") },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, WarmBorder),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        if (uiState.isAiBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = IndigoAccent
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.ImageSearch,
                                contentDescription = "截图记账",
                                tint = IndigoAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "识图", color = IndigoAccent, style = MaterialTheme.typography.labelLarge)
                    }
                    Button(
                        onClick = { showQuickAddDialog = true },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MatchaPrimary,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(text = "记一笔", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 若存在疑似重复通知，显示温柔提醒横幅
        if (uiState.suspectedDuplicates.isNotEmpty()) {
            item {
                KakeiboCard(
                    containerColor = HoneyContainer,
                    borderColor = HoneyAccent.copy(alpha = 0.45f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onJumpToCapture() },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = HoneyAccent,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "拦截到 ${uiState.suspectedDuplicates.size} 笔疑似重复通知",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary
                            )
                            Text(
                                text = "点击前往「抓单」一键忽略或保留两笔",
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkSecondary
                            )
                        }
                    }
                }
            }
        }

        // 主汇总卡片（时间维度切换 + 双币折算 + 小额零碎占比）
        item {
            KakeiboCard {
                // 当天 / 当月 / 当年 / 总计 切换胶囊
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(WashiSurfaceVariant)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    OverviewPeriod.entries.forEach { period ->
                        val active = period == selectedPeriod
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (active) Color.White else Color.Transparent)
                                .clickable { selectedPeriod = period }
                                .padding(vertical = 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = period.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (active) MatchaPrimary else InkSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 标签行（左：统计维度标题，右：JPY/CNY 切换胶囊，绝不被大金额挤压）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (incomeTxs.isNotEmpty()) {
                            "$periodSubtitle · 净支出（扣回款）"
                        } else {
                            "$periodSubtitle · 折算支出"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    CurrencyTogglePill(
                        selected = displayCurrency,
                        onSelect = onSelectCurrency
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                // 独占整行的大号金额，大额消费也清爽不折行
                val headlineAmount = if (incomeTxs.isNotEmpty()) netExpenseDisplay else totalExpenseDisplay
                val formattedHeadline = if (headlineAmount < BigDecimal.ZERO) {
                    "+${CurrencyConverter.formatMajor(headlineAmount.abs(), displayCurrency)}"
                } else {
                    CurrencyConverter.formatMajor(headlineAmount, displayCurrency)
                }
                Text(
                    text = formattedHeadline,
                    style = MaterialTheme.typography.displaySmall.tabular(),
                    color = if (headlineAmount < BigDecimal.ZERO) MatchaPrimary else InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (incomeTxs.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(WashiSurfaceVariant)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Column {
                                Text("总支出", style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                                Text(
                                    text = CurrencyConverter.formatMajor(totalExpenseDisplay, displayCurrency),
                                    style = MaterialTheme.typography.titleMedium.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MatchaContainer)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Column {
                                Text(
                                    text = "收款 / AA回款（${incomeTxs.size}笔）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MatchaPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "+${CurrencyConverter.formatMajor(totalIncomeDisplay, displayCurrency)}",
                                    style = MaterialTheme.typography.titleMedium.tabular(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MatchaPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 原币拆分（上下两行，大额金额完整显示不被截断）+ 汇率调节胶囊
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(WashiSurfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "原币累计",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary
                        )
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White)
                                .clickable { showRateDialog = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SwapHoriz,
                                contentDescription = "调整汇率",
                                tint = MatchaPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "100円≈${"%.2f".format(rate * 100)}元",
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = MatchaPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${CurrencyConverter.formatOriginal(jpyOriginalSum, CurrencyCode.JPY)} · ${CurrencyConverter.formatOriginal(cnyOriginalSum, CurrencyCode.CNY)}",
                        style = MaterialTheme.typography.titleMedium.tabular(),
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // 柿红小额占比指标
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(PersimmonContainer)
                            .padding(12.dp)
                    ) {
                        Column {
                            Text(
                                text = "小额占比（≤¥1,000）",
                                style = MaterialTheme.typography.labelMedium,
                                color = PersimmonAccent,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "$smallTicketRatio% · ${smallTicketCount}/${expenseTxs.size} 笔",
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = InkPrimary,
                                maxLines = 1
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MatchaContainer)
                            .padding(12.dp)
                    ) {
                        Column {
                            Text(
                                text = "已记录流水",
                                style = MaterialTheme.typography.labelMedium,
                                color = MatchaPrimary,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (incomeTxs.isNotEmpty()) "${expenseTxs.size}支 · ${incomeTxs.size}收" else "${expenseTxs.size} 笔支出",
                                style = MaterialTheme.typography.titleMedium.tabular(),
                                fontWeight = FontWeight.SemiBold,
                                color = InkPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 空账本引导卡（真实账本起步状态）或当前时间维度暂无记录提示
        if (allTxs.isEmpty()) {
            item {
                KakeiboCard {
                    SectionHeader(
                        title = "账本已就绪，等待你的第一笔消费",
                        subtitle = "开启通知监听后，日常用 PayPay、微信、支付宝、信用卡或 Suica 付款会自动入账。"
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onJumpToCapture,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("配置自动抓单")
                        }
                        OutlinedButton(
                            onClick = { showQuickAddDialog = true },
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text("随手记一笔", color = InkPrimary)
                        }
                    }
                }
            }
        } else if (txs.isEmpty()) {
            item {
                KakeiboCard {
                    SectionHeader(
                        title = "${selectedPeriod.label}暂无收支记录",
                        subtitle = "可点击上方「当月 / 当年 / 总计」切换统计区间，或点右上角随时记一笔。"
                    )
                }
            }
        } else {
            // 分类占比环形图 + 清晰两行图例（仅统计支出，杜绝回款污染）
            if (categoryBreakdown.isNotEmpty() && totalExpenseDisplay > BigDecimal.ZERO) {
                item {
                    KakeiboCard {
                        SectionHeader(
                            title = "支出分类构成",
                            subtitle = "仅统计支出 · 按当前显示币种折算"
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryDonutChart(
                                slices = categoryBreakdown.map { it.first.accentColor to it.second.toFloat() },
                                totalText = "${categoryBreakdown.size} 类",
                                modifier = Modifier.size(96.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                categoryBreakdown.take(5).forEach { (cat, sum, count) ->
                                    val pct = if (totalExpenseDisplay > BigDecimal.ZERO) {
                                        sum.multiply(BigDecimal(100))
                                            .divide(totalExpenseDisplay, 0, RoundingMode.HALF_UP)
                                            .toInt()
                                    } else 0
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(9.dp)
                                                    .clip(CircleShape)
                                                    .background(cat.accentColor)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = cat.label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = InkPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = CurrencyConverter.formatMajor(sum, displayCurrency),
                                                style = MaterialTheme.typography.labelLarge.tabular(),
                                                fontWeight = FontWeight.SemiBold,
                                                color = InkPrimary,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                        Text(
                                            text = "    $pct% · ${count}笔",
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            color = InkSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 支付渠道分布
            if (channelBreakdown.isNotEmpty() && totalExpenseDisplay > BigDecimal.ZERO) {
                item {
                    KakeiboCard {
                        SectionHeader(
                            title = "支出渠道分布",
                            subtitle = "覆盖 PayPay / 微信 / 支付宝 / 信用卡 / Suica"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        channelBreakdown.forEach { (channel, sum, count) ->
                            val fraction = (sum.toFloat() / totalExpenseDisplay.toFloat()).coerceIn(0.04f, 1f)
                            Column(modifier = Modifier.padding(vertical = 5.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        ChannelTag(channel = channel)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "${count}笔",
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            color = InkSecondary
                                        )
                                    }
                                    Text(
                                        text = CurrencyConverter.formatMajor(sum, displayCurrency),
                                        style = MaterialTheme.typography.labelLarge.tabular(),
                                        color = InkPrimary
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(WashiSurfaceVariant)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(fraction)
                                            .height(7.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(channel.accentColor)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 最近记账预览
            item {
                KakeiboCard {
                    SectionHeader(
                        title = "最近记账",
                        trailing = {
                            TextButton(onClick = onJumpToLedger) {
                                Text("查看全部", color = MatchaPrimary)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    txs.take(4).forEachIndexed { idx, tx ->
                        if (idx > 0) {
                            HorizontalDivider(color = SubtleDivider, modifier = Modifier.padding(vertical = 8.dp))
                        }
                        RecentTxMiniRow(tx = tx, displayCurrency = displayCurrency, rate = rate)
                    }
                }
            }
        }
    }

    if (showRateDialog) {
        ExchangeRateDialog(
            currentRate = rate,
            rateSource = prefs.rateSource,
            rateUpdatedEpochMs = prefs.rateUpdatedEpochMs,
            isRefreshing = uiState.isRefreshingRate,
            onRefreshLive = onRefreshLiveRate,
            onDismiss = { showRateDialog = false },
            onConfirm = { newRate ->
                onUpdateRate(newRate)
                showRateDialog = false
            }
        )
    }

    if (showQuickAddDialog) {
        QuickAddExpenseDialog(
            defaultCurrency = displayCurrency,
            onDismiss = { showQuickAddDialog = false },
            onSubmit = { text ->
                onQuickAddExpense(text)
                showQuickAddDialog = false
            }
        )
    }
}

@Composable
private fun QuickAddExpenseDialog(
    defaultCurrency: CurrencyCode,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    val preview = remember(input, defaultCurrency) { QuickEntryParser.parse(input, defaultCurrency) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("随手记一笔") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "无需填表单，直接打一句话即可（自动识别金额、币种和分类）：",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("例：楼下咖啡 350日元 / 奶茶 16元") },
                    singleLine = true
                )
                if (preview != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MatchaContainer)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "${preview.merchant} · ${preview.category.label} · ${CurrencyConverter.formatOriginal(preview.amountMinor, preview.currency)}",
                            style = MaterialTheme.typography.labelLarge.tabular(),
                            color = MatchaPrimary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = input.isNotBlank(),
                onClick = { onSubmit(input) },
                colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
            ) {
                Text("入账")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = InkSecondary)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentTxMiniRow(
    tx: TransactionEntity,
    displayCurrency: CurrencyCode,
    rate: Double
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        CategoryAvatar(category = tx.category, sizeDp = 38)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tx.merchant,
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ChannelTag(channel = tx.channel)
                if (tx.type == TransactionType.INCOME) {
                    IncomeBadge()
                }
                if (tx.isSimulated) {
                    SimulatedBadge()
                }
                Text(
                    text = tx.category.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            val isIncome = tx.type == TransactionType.INCOME
            val origFormatted = CurrencyConverter.formatOriginal(tx.amountMinor, tx.currency)
            Text(
                text = if (isIncome) "+$origFormatted" else origFormatted,
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = if (isIncome) MatchaPrimary else InkPrimary,
                maxLines = 1,
                softWrap = false
            )
            if (tx.currency != displayCurrency) {
                val converted = CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, rate)
                Text(
                    text = "≈ ${CurrencyConverter.formatMajor(converted, displayCurrency)}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = InkSecondary
                )
            }
        }
    }
}

@Composable
private fun CategoryDonutChart(
    slices: List<Pair<Color, Float>>,
    totalText: String,
    modifier: Modifier = Modifier
) {
    val total = slices.sumOf { it.second.toDouble() }.toFloat().coerceAtLeast(1f)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 15.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            var startAngle = -90f
            slices.forEach { (color, value) ->
                val sweep = (value / total) * 360f
                if (sweep > 1f) {
                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = (sweep - 3f).coerceAtLeast(1f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                    startAngle += sweep
                }
            }
        }
        Text(
            text = totalText,
            style = MaterialTheme.typography.labelLarge.tabular(),
            color = InkSecondary
        )
    }
}

@Composable
private fun ExchangeRateDialog(
    currentRate: Double,
    rateSource: String,
    rateUpdatedEpochMs: Long,
    isRefreshing: Boolean,
    onRefreshLive: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit
) {
    var rateText by remember(currentRate) { mutableStateOf("%.2f".format(currentRate * 100)) }
    val parsedPer100 = rateText.toDoubleOrNull()
    val updatedStr = remember(rateUpdatedEpochMs) {
        if (rateUpdatedEpochMs > 0L) {
            DateTimeFormatter.ofPattern("MM-dd HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(rateUpdatedEpochMs))
        } else {
            "尚未刷新"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("JPY ⇄ CNY 实时汇率") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(WashiSurfaceVariant)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "来源：$rateSource",
                            style = MaterialTheme.typography.labelLarge,
                            color = InkPrimary
                        )
                        Text(
                            text = "更新时间：$updatedStr",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = InkSecondary
                        )
                    }
                    OutlinedButton(
                        enabled = !isRefreshing,
                        onClick = onRefreshLive,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, MatchaPrimary.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = MatchaPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = MatchaPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("刷新实时", color = MatchaPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(
                    text = "也可手动输入每 100 日元（JPY）折合的人民币（CNY）：",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it },
                    label = { Text("100 JPY = ? CNY") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            }
        },
        confirmButton = {
            Button(
                enabled = parsedPer100 != null && parsedPer100 in 1.0..20.0,
                onClick = {
                    if (parsedPer100 != null) onConfirm(parsedPer100 / 100.0)
                },
                colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
            ) {
                Text("保存手动值")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = InkSecondary)
            }
        }
    )
}
