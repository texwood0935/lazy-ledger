package com.lazyledger.app.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.TransactionType
import com.lazyledger.app.domain.CurrencyConverter
import com.lazyledger.app.ui.LazyLedgerUiState
import com.lazyledger.app.ui.components.CategoryAvatar
import com.lazyledger.app.ui.components.ChannelTag
import com.lazyledger.app.ui.components.IncomeBadge
import com.lazyledger.app.ui.components.KakeiboCard
import com.lazyledger.app.ui.components.SimulatedBadge
import com.lazyledger.app.ui.theme.CardWhite
import com.lazyledger.app.ui.theme.InkPrimary
import com.lazyledger.app.ui.theme.InkSecondary
import com.lazyledger.app.ui.theme.MatchaContainer
import com.lazyledger.app.ui.theme.MatchaPrimary
import com.lazyledger.app.ui.theme.SubtleDivider
import com.lazyledger.app.ui.theme.WarmBorder
import com.lazyledger.app.ui.theme.WashiSurfaceVariant
import com.lazyledger.app.ui.theme.tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Immutable
private data class LedgerRowUiModel(
    val tx: TransactionEntity,
    val amountText: String,
    val metaLine: String,
    val isIncome: Boolean
)

@Immutable
private data class LedgerDayGroup(
    val dateLabel: String,
    val rows: List<LedgerRowUiModel>
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LedgerScreen(
    uiState: LazyLedgerUiState,
    onUpdateCategory: (Long, ExpenseCategory) -> Unit,
    onDeleteTransaction: (Long) -> Unit,
    onClearSimulatedTransactions: () -> Unit,
    onClearAllTransactions: () -> Unit,
    onSuggestedCsvFileName: () -> String,
    onBuildCsvContent: () -> String,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf<TransactionType?>(null) }
    var selectedCurrency by remember { mutableStateOf<CurrencyCode?>(null) }
    var selectedChannel by remember { mutableStateOf<PaymentChannel?>(null) }
    var editingCategoryTx by remember { mutableStateOf<TransactionEntity?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val simulatedCount = remember(uiState.confirmedTransactions, uiState.suspectedDuplicates) {
        uiState.confirmedTransactions.count { it.isSimulated } +
            uiState.suspectedDuplicates.count { it.isSimulated }
    }

    val csvCreateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val content = onBuildCsvContent()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("无法打开目标文件")
        }.onSuccess {
            onShowMessage("已导出 CSV 账单（共 ${uiState.confirmedTransactions.size} 笔，Excel 无乱码）")
        }.onFailure { err ->
            onShowMessage("导出 CSV 失败：${err.message ?: "请重试"}")
        }
    }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("MM月dd日 E").withZone(ZoneId.systemDefault()) }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()) }

    val filtered = remember(uiState.confirmedTransactions, searchQuery, selectedType, selectedCurrency, selectedChannel) {
        val q = searchQuery.trim().lowercase()
        uiState.confirmedTransactions.filter { tx ->
            val matchQuery = q.isEmpty() ||
                tx.merchant.lowercase().contains(q) ||
                tx.note.lowercase().contains(q) ||
                tx.category.label.lowercase().contains(q)
            val matchType = selectedType == null || tx.type == selectedType
            val matchCurrency = selectedCurrency == null || tx.currency == selectedCurrency
            val matchChannel = selectedChannel == null || tx.channel == selectedChannel
            matchQuery && matchType && matchCurrency && matchChannel
        }
    }

    val dayGroups = remember(filtered) {
        filtered.groupBy { tx ->
            dateFormatter.format(Instant.ofEpochMilli(tx.timestampEpochMs))
        }.map { (dateLabel, itemsInDay) ->
            LedgerDayGroup(
                dateLabel = dateLabel,
                rows = itemsInDay.map { tx ->
                    val isIncome = tx.type == TransactionType.INCOME
                    val formatted = CurrencyConverter.formatOriginal(tx.amountMinor, tx.currency)
                    val timeStr = timeFormatter.format(Instant.ofEpochMilli(tx.timestampEpochMs))
                    val metaLine = if (tx.note.isNotBlank()) "$timeStr · ${tx.note}" else timeStr
                    LedgerRowUiModel(
                        tx = tx,
                        amountText = if (isIncome) "+$formatted" else formatted,
                        metaLine = metaLine,
                        isIncome = isIncome
                    )
                }
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 108.dp)
    ) {
        item(key = "ledger_header", contentType = "header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "帳簿・明細",
                        style = MaterialTheme.typography.labelLarge,
                        color = MatchaPrimary
                    )
                    Text(
                        text = "账单明细（${filtered.size}）",
                        style = MaterialTheme.typography.headlineMedium,
                        color = InkPrimary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (uiState.confirmedTransactions.isNotEmpty() || uiState.suspectedDuplicates.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirm = true }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "清空账单",
                                tint = InkSecondary
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { csvCreateLauncher.launch(onSuggestedCsvFileName()) },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, WarmBorder),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = MatchaPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("导出 CSV", color = MatchaPrimary, maxLines = 1, softWrap = false)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }

        // 搜索框
        item(key = "ledger_search", contentType = "search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = InkSecondary) },
                placeholder = { Text("搜索商户、备注或分类…") }
            )
            Spacer(modifier = Modifier.height(12.dp))
        }

        // 币种 & 渠道筛选
        item(key = "ledger_filters", contentType = "filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedType == null && selectedCurrency == null && selectedChannel == null,
                        onClick = {
                            selectedType = null
                            selectedCurrency = null
                            selectedChannel = null
                        },
                        label = { Text("全部") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MatchaContainer,
                            selectedLabelColor = MatchaPrimary
                        )
                    )
                }
                items(TransactionType.entries) { txType ->
                    FilterChip(
                        selected = selectedType == txType,
                        onClick = { selectedType = if (selectedType == txType) null else txType },
                        label = { Text(txType.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MatchaContainer,
                            selectedLabelColor = MatchaPrimary
                        )
                    )
                }
                if (simulatedCount > 0) {
                    item {
                        FilterChip(
                            selected = false,
                            onClick = onClearSimulatedTransactions,
                            label = { Text("清除模拟 ($simulatedCount)") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = WashiSurfaceVariant,
                                labelColor = InkPrimary
                            )
                        )
                    }
                }
                items(CurrencyCode.entries) { code ->
                    FilterChip(
                        selected = selectedCurrency == code,
                        onClick = { selectedCurrency = if (selectedCurrency == code) null else code },
                        label = { Text(code.code) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MatchaContainer,
                            selectedLabelColor = MatchaPrimary
                        )
                    )
                }
                items(PaymentChannel.entries) { channel ->
                    FilterChip(
                        selected = selectedChannel == channel,
                        onClick = { selectedChannel = if (selectedChannel == channel) null else channel },
                        label = { Text(channel.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = channel.accentColor.copy(alpha = 0.14f),
                            selectedLabelColor = InkPrimary
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        if (dayGroups.isEmpty()) {
            item(key = "ledger_empty", contentType = "empty") {
                KakeiboCard {
                    Text(
                        text = "没有符合筛选条件的账单记录。",
                        style = MaterialTheme.typography.bodyLarge,
                        color = InkSecondary
                    )
                }
            }
        } else {
            dayGroups.forEach { group ->
                item(key = "day_header_${group.dateLabel}", contentType = "day_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = group.dateLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = InkSecondary
                        )
                        Text(
                            text = "${group.rows.size} 笔",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = InkSecondary
                        )
                    }
                }
                itemsIndexed(
                    items = group.rows,
                    key = { _, row -> row.tx.id },
                    contentType = { _, _ -> "tx_row" }
                ) { idx, row ->
                    val isLast = idx == group.rows.lastIndex
                    LedgerTransactionRow(
                        row = row,
                        onEditCategory = { editingCategoryTx = row.tx },
                        onDelete = { onDeleteTransaction(row.tx.id) }
                    )
                    Spacer(modifier = Modifier.height(if (isLast) 14.dp else 8.dp))
                }
            }
        }
    }

    // 内联改分类弹窗
    editingCategoryTx?.let { tx ->
        AlertDialog(
            onDismissRequest = { editingCategoryTx = null },
            containerColor = Color.White,
            title = { Text("修改分类 · ${tx.merchant}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpenseCategory.entries.forEach { category ->
                        val selected = category == tx.category
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) MatchaContainer else WashiSurfaceVariant)
                                .clickable {
                                    onUpdateCategory(tx.id, category)
                                    editingCategoryTx = null
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryAvatar(category = category, sizeDp = 30)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = category.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (selected) MatchaPrimary else InkPrimary
                                )
                                Text(
                                    text = category.jpSubtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = InkSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingCategoryTx = null }) {
                    Text("关闭", color = InkSecondary)
                }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = Color.White,
            title = { Text("清空全部账单？") },
            text = {
                Text(
                    text = "这会删除当前账本里的所有交易记录（不影响你的 AI 配置与定时任务），清空后无法恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllTransactions()
                        showClearConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MatchaPrimary)
                ) {
                    Text("确认清空")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消", color = InkSecondary)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LedgerTransactionRow(
    row: LedgerRowUiModel,
    onEditCategory: () -> Unit,
    onDelete: () -> Unit
) {
    val tx = row.tx
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = CardWhite,
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top
        ) {
            CategoryAvatar(category = tx.category, sizeDp = 40)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tx.merchant,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(5.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    ChannelTag(channel = tx.channel)
                    if (row.isIncome) {
                        IncomeBadge()
                    }
                    if (tx.isSimulated) {
                        SimulatedBadge()
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(WashiSurfaceVariant)
                            .clickable(onClick = onEditCategory)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "${tx.category.label} ▾",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = row.metaLine,
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = row.amountText,
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    fontWeight = FontWeight.SemiBold,
                    color = if (row.isIncome) MatchaPrimary else InkPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(2.dp))
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除",
                        tint = InkSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
