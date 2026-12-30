package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Builds compact, privacy-preserving anonymized dual-flow (expense + income/AA) ledger summaries before sending to AI.
 */
object LedgerContextBuilder {
    private val dateTimeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

    const val ADVISOR_SYSTEM_PROMPT =
        "你是「懒账本 / やさしい家計簿」的日系家計簿 AI 财务顾问。" +
            "请用温和、克制、清晰、直接给结论的中文回复，重点关注小额零碎消费习惯、收款/AA回款抵扣后的净支出和 JPY/CNY 双币结构，" +
            "回答控制在 180 字以内，善用分点与具体数字，不要编造未提供的数据。"

    fun buildAnonymizedSummary(
        transactions: List<TransactionEntity>,
        displayCurrency: CurrencyCode,
        jpyToCnyRate: Double
    ): String {
        if (transactions.isEmpty()) {
            return "当前账本暂无已确认记录。"
        }

        val expenses = transactions.filter { it.type == TransactionType.EXPENSE }
        val incomes = transactions.filter { it.type == TransactionType.INCOME }

        val expenseTotal = expenses.fold(BigDecimal.ZERO) { acc, tx ->
            acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
        }
        val incomeTotal = incomes.fold(BigDecimal.ZERO) { acc, tx ->
            acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
        }
        val netExpense = expenseTotal.subtract(incomeTotal)

        val jpyExpenseSum = expenses.filter { it.currency == CurrencyCode.JPY }.sumOf { it.amountMinor }
        val cnyExpenseSum = expenses.filter { it.currency == CurrencyCode.CNY }.sumOf { it.amountMinor }
        val smallTxs = expenses.filter {
            CurrencyConverter.isSmallTicket(it.amountMinor, it.currency, jpyToCnyRate)
        }
        val smallRatioPct = if (expenses.isEmpty()) 0 else (smallTxs.size * 100) / expenses.size

        val catLines = expenses.groupBy { it.category }
            .map { (cat, list) ->
                val sum = list.fold(BigDecimal.ZERO) { acc, tx ->
                    acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
                }
                val pct = if (expenseTotal > BigDecimal.ZERO) {
                    sum.multiply(BigDecimal(100)).divide(expenseTotal, 0, RoundingMode.HALF_UP).toInt()
                } else 0
                "- ${cat.label}: ${CurrencyConverter.formatMajor(sum, displayCurrency)} ($pct%, ${list.size}笔)"
            }
            .sortedByDescending { it }

        val channelLines = expenses.groupBy { it.channel }
            .entries
            .sortedByDescending { it.value.size }
            .joinToString(" / ") { "${it.key.label} ${it.value.size}笔" }

        val recentLines = transactions.take(15).joinToString("\n") { tx ->
            val time = dateTimeFmt.format(Instant.ofEpochMilli(tx.timestampEpochMs))
            val sign = if (tx.type == TransactionType.INCOME) "+" else "-"
            val amt = CurrencyConverter.formatOriginal(tx.amountMinor, tx.currency)
            "- [$time] ${tx.type.label} | ${tx.merchant} | ${tx.category.label} | ${tx.channel.label} | $sign$amt"
        }

        return buildString {
            appendLine("【脱敏账单统计摘要】")
            appendLine("显示币种: ${displayCurrency.code}，汇率: 100 JPY = ${"%.2f".format(jpyToCnyRate * 100)} CNY")
            appendLine("总笔数: ${transactions.size} 笔（支出 ${expenses.size} 笔，收款/回款 ${incomes.size} 笔）")
            appendLine("折算总支出: ${CurrencyConverter.formatMajor(expenseTotal, displayCurrency)}，收款/AA回款: ${CurrencyConverter.formatMajor(incomeTotal, displayCurrency)}，净支出: ${CurrencyConverter.formatMajor(netExpense, displayCurrency)}")
            appendLine("支出原币合计: JPY ${CurrencyConverter.formatOriginal(jpyExpenseSum, CurrencyCode.JPY)} + CNY ${CurrencyConverter.formatOriginal(cnyExpenseSum, CurrencyCode.CNY)}")
            appendLine("小额零碎消费(<=1000 JPY 等值): ${smallTxs.size} 笔 ($smallRatioPct%)")
            appendLine("支出渠道分布: $channelLines")
            appendLine("支出分类统计:")
            catLines.forEach { appendLine(it) }
            appendLine("最近流水(最多15笔):")
            append(recentLines)
        }
    }
}
