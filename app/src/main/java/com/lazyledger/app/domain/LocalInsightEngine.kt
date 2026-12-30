package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Phase 1 local analytical responder grounded in real Room database statistics.
 * In Phase 3, the same anonymized summary payload will be sent directly to DeepSeek / Gemini APIs.
 */
object LocalInsightEngine {

    enum class QuickPrompt(val label: String) {
        WEEKLY_REPORT("本周消费周报"),
        SMALL_ASSASSINS("揪出零碎刺客"),
        DUAL_CURRENCY_CHANNELS("双币与渠道对比"),
        SAVING_TIPS("省钱建议")
    }

    fun generateQuickInsight(
        prompt: QuickPrompt,
        transactions: List<TransactionEntity>,
        displayCurrency: CurrencyCode,
        jpyToCnyRate: Double,
        provider: AiProvider
    ): String {
        if (transactions.isEmpty()) {
            return "目前账本还没有已确认的消费记录。可以先到「抓单」页点一次模拟付款，或随手输一句“便利店饭团 380日元”，我再帮你做分析。"
        }

        val totalDisplay = transactions.fold(BigDecimal.ZERO) { acc, tx ->
            acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
        }
        val jpySum = transactions.filter { it.currency == CurrencyCode.JPY }.sumOf { it.amountMinor }
        val cnySum = transactions.filter { it.currency == CurrencyCode.CNY }.sumOf { it.amountMinor }
        val smallTxs = transactions.filter { CurrencyConverter.isSmallTicket(it.amountMinor, it.currency, jpyToCnyRate) }
        val smallRatioPct = (smallTxs.size * 100) / transactions.size

        val byCategory = transactions.groupBy { it.category }.mapValues { (_, list) ->
            list.fold(BigDecimal.ZERO) { acc, tx ->
                acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
            }
        }.entries.sortedByDescending { it.value }

        val topCat = byCategory.firstOrNull()
        val byChannel = transactions.groupBy { it.channel }.entries.sortedByDescending { it.value.size }
        val header = "[${provider.displayName} 本地预览 · 阶段 3 接入真 API]\n"

        return when (prompt) {
            QuickPrompt.WEEKLY_REPORT -> buildString {
                append(header)
                append("近期共记录 ${transactions.size} 笔消费，折合 ${CurrencyConverter.formatMajor(totalDisplay, displayCurrency)}。\n")
                if (topCat != null) {
                    val share = if (totalDisplay > BigDecimal.ZERO) {
                        topCat.value.multiply(BigDecimal(100)).divide(totalDisplay, 0, RoundingMode.HALF_UP)
                    } else BigDecimal.ZERO
                    append("• 最大头是「${topCat.key.label}」：${CurrencyConverter.formatMajor(topCat.value, displayCurrency)}（占 ${share}%）。\n")
                }
                append("• 其中 ≤¥1,000 等值的小额零碎消费共 ${smallTxs.size} 笔（占比 ${smallRatioPct}%）。\n")
                append("• 原币明细：JPY ${CurrencyConverter.formatOriginal(jpySum, CurrencyCode.JPY)} + CNY ${CurrencyConverter.formatOriginal(cnySum, CurrencyCode.CNY)}。")
            }

            QuickPrompt.SMALL_ASSASSINS -> buildString {
                append(header)
                val smallTotal = smallTxs.fold(BigDecimal.ZERO) { acc, tx ->
                    acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
                }
                val topSmallMerchants = smallTxs.groupBy { it.merchant }
                    .entries.sortedByDescending { it.value.size }
                    .take(3)
                    .joinToString("、") { "${it.key}(${it.value.size}笔)" }
                append("揪出 ${smallTxs.size} 笔“零碎刺客”消费，单笔虽小但合计达到 ${CurrencyConverter.formatMajor(smallTotal, displayCurrency)}。\n")
                append("• 高频场景：$topSmallMerchants。\n")
                val drinkAndConv = transactions.filter {
                    it.category == ExpenseCategory.DRINKS_SNACKS || it.category == ExpenseCategory.DINING_CONVENIENCE
                }.size
                append("• 便利店与饮品共出现 $drinkAndConv 笔，建议给每日“随手买”设一个 ¥800 轻上限。")
            }

            QuickPrompt.DUAL_CURRENCY_CHANNELS -> buildString {
                append(header)
                append("双币构成（按当前汇率 100 JPY = ${"%.2f".format(jpyToCnyRate * 100)} CNY）：\n")
                append("• 日元原币：${CurrencyConverter.formatOriginal(jpySum, CurrencyCode.JPY)}\n")
                append("• 人民币原币：${CurrencyConverter.formatOriginal(cnySum, CurrencyCode.CNY)}\n")
                append("• 支付渠道热度：")
                append(byChannel.take(4).joinToString(" · ") { "${it.key.label} ${it.value.size}笔" })
            }

            QuickPrompt.SAVING_TIPS -> buildString {
                append(header)
                append("基于你当前的消费节奏，有 3 个零负担微调建议：\n")
                append("1. 便利店咖啡/饮品合并采购：把每天零买换成每周集中补货，预计可省下 25% 左右。\n")
                append("2. 保持 Suica 仅记录自动充值，避免为单程刷卡分心。\n")
                append("3. 开启每天 22:00 的 AI 轻小结，睡前扫一眼当天零碎支出，无需手动复盘。")
            }
        }
    }

    fun answerQuestion(
        question: String,
        transactions: List<TransactionEntity>,
        displayCurrency: CurrencyCode,
        jpyToCnyRate: Double,
        provider: AiProvider
    ): String {
        val q = question.lowercase()
        val matchedCategory = when {
            listOf("交通", "suica", "通勤", "地铁", "电车").any { it in q } -> ExpenseCategory.TRANSIT
            listOf("咖啡", "奶茶", "零食", "饮品", "喝").any { it in q } -> ExpenseCategory.DRINKS_SNACKS
            listOf("吃", "餐", "便利店", "外卖", "拉面").any { it in q } -> ExpenseCategory.DINING_CONVENIENCE
            listOf("购物", "日用", "淘宝", "muji").any { it in q } -> ExpenseCategory.DAILY_SHOPPING
            listOf("娱乐", "订阅", "spotify").any { it in q } -> ExpenseCategory.ENTERTAINMENT
            else -> null
        }

        if (matchedCategory != null) {
            val filtered = transactions.filter { it.category == matchedCategory }
            val sum = filtered.fold(BigDecimal.ZERO) { acc, tx ->
                acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
            }
            return "[${provider.displayName} 本地预览]\n「${matchedCategory.label}」共找到 ${filtered.size} 笔记录，折合 ${CurrencyConverter.formatMajor(sum, displayCurrency)}。" +
                if (filtered.isNotEmpty()) "\n最近一笔：${filtered.first().merchant}（${CurrencyConverter.formatOriginal(filtered.first().amountMinor, filtered.first().currency)}）。" else ""
        }

        if (listOf("小额", "零碎", "刺客").any { it in q }) {
            return generateQuickInsight(QuickPrompt.SMALL_ASSASSINS, transactions, displayCurrency, jpyToCnyRate, provider)
        }
        if (listOf("汇率", "双币", "日元", "人民币", "渠道").any { it in q }) {
            return generateQuickInsight(QuickPrompt.DUAL_CURRENCY_CHANNELS, transactions, displayCurrency, jpyToCnyRate, provider)
        }
        return generateQuickInsight(QuickPrompt.WEEKLY_REPORT, transactions, displayCurrency, jpyToCnyRate, provider)
    }

    fun runScheduledTaskPreview(
        taskTitle: String,
        promptGoal: String,
        transactions: List<TransactionEntity>,
        displayCurrency: CurrencyCode,
        jpyToCnyRate: Double,
        provider: AiProvider
    ): String {
        val total = transactions.fold(BigDecimal.ZERO) { acc, tx ->
            acc + CurrencyConverter.convertToMajor(tx.amountMinor, tx.currency, displayCurrency, jpyToCnyRate)
        }
        val smallCount = transactions.count { CurrencyConverter.isSmallTicket(it.amountMinor, it.currency, jpyToCnyRate) }
        return "【$taskTitle · ${provider.displayName} 试跑】当前共 ${transactions.size} 笔支出（折合 ${CurrencyConverter.formatMajor(total, displayCurrency)}），其中零碎小额占 $smallCount 笔。目标「${promptGoal.take(26)}」已按脱敏汇总完成试跑。"
    }
}
