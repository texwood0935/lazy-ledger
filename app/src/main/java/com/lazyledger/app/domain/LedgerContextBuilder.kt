package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ScheduleFrequency
import com.lazyledger.app.data.model.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ScheduledPeriodSlice(
    val periodLabel: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val transactions: List<TransactionEntity>
)

/**
 * Builds compact, privacy-preserving anonymized dual-flow (expense + income/AA) ledger summaries before sending to AI.
 */
object LedgerContextBuilder {
    private val dateTimeFmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")
    private val fullDateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val shortDateFmt = DateTimeFormatter.ofPattern("MM-dd")
    private val fullDateTimeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    const val ADVISOR_SYSTEM_PROMPT =
        "你是「懒账本 / やさしい家計簿」的日系家計簿 AI 财务顾问。" +
            "请用温和、克制、清晰、直接给结论的中文回复，严格只基于提供的统计区间与数据进行分析，" +
            "重点关注小额零碎消费习惯、收款/AA回款抵扣后的净支出和 JPY/CNY 双币结构，" +
            "回答控制在 180 字以内，善用分点与具体数字，不要编造未提供的数据。"

    /**
     * Filters confirmed real transactions strictly to the target reporting window for a scheduled task:
     * - DAILY:
     *   - If triggered between 00:00..04:59 (e.g. midnight schedule or Doze delay from 23:55 -> 00:01),
     *     summarizes the FULL PREVIOUS calendar day so it never reports an empty 00:00..00:01 window.
     *   - Otherwise summarizes today (00:00..now).
     * - WEEKLY_SUNDAY: trailing 7 calendar days (ending yesterday if triggered before 05:00, else today).
     * - MONTHLY_FIRST: full previous calendar month when run on the 1st; month-to-date when test-run mid-month.
     */
    fun sliceForSchedule(
        allTransactions: List<TransactionEntity>,
        frequency: ScheduleFrequency,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ScheduledPeriodSlice {
        val nowZdt = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val today = nowZdt.toLocalDate()
        val isEarlyAfterMidnight = nowZdt.hour < 5

        val (periodLabel, startMs, endMs) = when (frequency) {
            ScheduleFrequency.DAILY -> {
                if (isEarlyAfterMidnight) {
                    val targetDate = today.minusDays(1)
                    val start = targetDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    val end = today.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                    Triple("${fullDateFmt.format(targetDate)}（昨日全天）", start, end)
                } else {
                    val start = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    Triple("${fullDateFmt.format(today)}（今日）", start, nowEpochMs)
                }
            }

            ScheduleFrequency.WEEKLY_SUNDAY -> {
                val endDate = if (isEarlyAfterMidnight) today.minusDays(1) else today
                val startDate = endDate.minusDays(6)
                val start = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val end = if (isEarlyAfterMidnight) {
                    today.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                } else {
                    nowEpochMs
                }
                Triple("${shortDateFmt.format(startDate)} ~ ${shortDateFmt.format(endDate)}（近7天）", start, end)
            }

            ScheduleFrequency.MONTHLY_FIRST -> {
                if (nowZdt.dayOfMonth == 1) {
                    val prevMonth = YearMonth.from(today).minusMonths(1)
                    val start = prevMonth.atDay(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                    val end = today.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                    Triple("${prevMonth.year}年${prevMonth.monthValue}月（上月全月）", start, end)
                } else {
                    val start = today.withDayOfMonth(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                    Triple("${today.year}年${today.monthValue}月（本月至今）", start, nowEpochMs)
                }
            }
        }

        val scoped = allTransactions.filter { tx ->
            !tx.isSimulated && tx.timestampEpochMs in startMs..endMs
        }
        return ScheduledPeriodSlice(
            periodLabel = periodLabel,
            startEpochMs = startMs,
            endEpochMs = endMs,
            transactions = scoped
        )
    }

    /**
     * Optional period detector for free-form AI chat questions ("今天花了多少" / "昨天" / "本周" / "本月" / "今年").
     * Returns null when the question is general (all history).
     */
    fun sliceForQuestion(
        allTransactions: List<TransactionEntity>,
        question: String,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ScheduledPeriodSlice? {
        val q = question.trim()
        val nowZdt = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        val today = nowZdt.toLocalDate()

        val (label, startMs, endMs) = when {
            listOf("昨天", "昨日").any { q.contains(it) } -> {
                val target = today.minusDays(1)
                Triple(
                    "${fullDateFmt.format(target)}（昨日全天）",
                    target.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    today.atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
                )
            }

            listOf("今天", "今日", "当天").any { q.contains(it) } -> {
                Triple(
                    "${fullDateFmt.format(today)}（今日）",
                    today.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    nowEpochMs
                )
            }

            listOf("本周", "这周", "近7天", "周报").any { q.contains(it) } -> {
                val startDate = today.minusDays(6)
                Triple(
                    "${shortDateFmt.format(startDate)} ~ ${shortDateFmt.format(today)}（近7天）",
                    startDate.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    nowEpochMs
                )
            }

            listOf("本月", "这个月", "当月").any { q.contains(it) } -> {
                Triple(
                    "${today.year}年${today.monthValue}月（本月至今）",
                    today.withDayOfMonth(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    nowEpochMs
                )
            }

            listOf("今年", "当年", "年度").any { q.contains(it) } -> {
                Triple(
                    "${today.year}年（今年至今）",
                    today.withDayOfYear(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    nowEpochMs
                )
            }

            else -> return null
        }

        val scoped = allTransactions.filter { !it.isSimulated && it.timestampEpochMs in startMs..endMs }
        return ScheduledPeriodSlice(label, startMs, endMs, scoped)
    }

    fun buildAnonymizedSummary(
        transactions: List<TransactionEntity>,
        displayCurrency: CurrencyCode,
        jpyToCnyRate: Double,
        periodLabel: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val nowStr = fullDateTimeFmt.withZone(zoneId).format(Instant.ofEpochMilli(nowEpochMs))
        val txTimeFmt = dateTimeFmt.withZone(zoneId)
        val scopeHeader = periodLabel ?: "全部已记录账单"

        if (transactions.isEmpty()) {
            return "【脱敏账单统计摘要】\n当前时间: $nowStr\n统计区间: $scopeHeader\n该区间内暂无已确认收支记录。"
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
                sum to "- ${cat.label}: ${CurrencyConverter.formatMajor(sum, displayCurrency)} ($pct%, ${list.size}笔)"
            }
            .sortedByDescending { it.first }
            .map { it.second }

        val channelLines = expenses.groupBy { it.channel }
            .entries
            .sortedByDescending { it.value.size }
            .joinToString(" / ") { "${it.key.label} ${it.value.size}笔" }

        val recentLines = transactions.take(30).joinToString("\n") { tx ->
            val time = txTimeFmt.format(Instant.ofEpochMilli(tx.timestampEpochMs))
            val sign = if (tx.type == TransactionType.INCOME) "+" else "-"
            val amt = CurrencyConverter.formatOriginal(tx.amountMinor, tx.currency)
            "- [$time] ${tx.type.label} | ${tx.merchant} | ${tx.category.label} | ${tx.channel.label} | $sign$amt"
        }

        return buildString {
            appendLine("【脱敏账单统计摘要】")
            appendLine("当前时间: $nowStr")
            appendLine("统计区间: $scopeHeader")
            appendLine("显示币种: ${displayCurrency.code}，汇率: 100 JPY = ${"%.2f".format(jpyToCnyRate * 100)} CNY")
            appendLine("区间总笔数: ${transactions.size} 笔（支出 ${expenses.size} 笔，收款/回款 ${incomes.size} 笔）")
            appendLine("折算总支出: ${CurrencyConverter.formatMajor(expenseTotal, displayCurrency)}，收款/AA回款: ${CurrencyConverter.formatMajor(incomeTotal, displayCurrency)}，净支出: ${CurrencyConverter.formatMajor(netExpense, displayCurrency)}")
            appendLine("支出原币合计: JPY ${CurrencyConverter.formatOriginal(jpyExpenseSum, CurrencyCode.JPY)} + CNY ${CurrencyConverter.formatOriginal(cnyExpenseSum, CurrencyCode.CNY)}")
            appendLine("小额零碎消费(<=1000 JPY 等值): ${smallTxs.size} 笔 ($smallRatioPct%)")
            appendLine("支出渠道分布: $channelLines")
            appendLine("支出分类统计:")
            catLines.forEach { appendLine(it) }
            appendLine("区间流水明细(最多30笔):")
            append(recentLines)
        }
    }
}
