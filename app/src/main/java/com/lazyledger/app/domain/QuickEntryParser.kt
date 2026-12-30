package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.TransactionType
import java.math.BigDecimal

data class ParsedExpense(
    val amountMinor: Long,
    val currency: CurrencyCode,
    val merchant: String,
    val category: ExpenseCategory,
    val channel: PaymentChannel,
    val note: String,
    val rawText: String,
    val isSuicaTapNotAutoCharge: Boolean = false,
    val type: TransactionType = TransactionType.EXPENSE
)

object QuickEntryParser {
    const val DUPLICATE_WINDOW_MS: Long = 15L * 60L * 1000L

    private val amountWithUnitRegex = Regex(
        """(?:(CN¥|RMB|¥|￥)\s*)?(\d{1,3}(?:,\d{3})+|\d+(?:\.\d{1,2})?)\s*(円|日元|jpy|元|块|人民币|cny)?""",
        RegexOption.IGNORE_CASE
    )

    fun parse(input: String, defaultCurrency: CurrencyCode = CurrencyCode.JPY): ParsedExpense? {
        val cleaned = input.trim()
        if (cleaned.isEmpty()) return null

        val match = amountWithUnitRegex.find(cleaned) ?: return null
        val prefix = match.groupValues[1].uppercase()
        val rawNumber = match.groupValues[2].replace(",", "")
        val suffix = match.groupValues[3].lowercase()
        val amountMajor = rawNumber.toBigDecimalOrNull() ?: return null
        if (amountMajor <= BigDecimal.ZERO) return null

        val channel = inferChannel(cleaned)
        val currency = inferCurrency(prefix, suffix, cleaned, channel, defaultCurrency)
        val amountMinor = CurrencyConverter.majorToMinor(amountMajor, currency)
        val txType = inferManualTransactionType(cleaned)
        val merchant = extractMerchant(cleaned, match.value, channel)
        val category = if (txType == TransactionType.INCOME) {
            ExpenseCategory.INCOME_REFUND
        } else {
            inferCategory(cleaned, channel)
        }
        val isSuicaNonAuto = channel == PaymentChannel.SUICA_PASMO &&
            !cleaned.contains("オートチャージ", ignoreCase = true) &&
            !cleaned.contains("auto-charge", ignoreCase = true) &&
            !cleaned.contains("自动充值") &&
            !cleaned.contains("チャージ")

        return ParsedExpense(
            amountMinor = amountMinor,
            currency = currency,
            merchant = merchant,
            category = category,
            channel = channel,
            note = if (cleaned.length > 26) "规则引擎自动解析" else cleaned,
            rawText = cleaned,
            isSuicaTapNotAutoCharge = isSuicaNonAuto,
            type = txType
        )
    }

    private fun inferManualTransactionType(text: String): TransactionType {
        val lower = text.lowercase()
        val isIncome = text.startsWith("+") ||
            listOf("收款", "回款", "aa回款", "aa收款", "报销", "退款", "返现", "收到转账", "收红包", "入账", "返金", "受け取り").any {
                it in lower
            }
        return if (isIncome) TransactionType.INCOME else TransactionType.EXPENSE
    }

    private fun inferChannel(text: String): PaymentChannel = when {
        text.contains("paypay", ignoreCase = true) -> PaymentChannel.PAYPAY
        text.contains("微信") || text.contains("wechat", ignoreCase = true) -> PaymentChannel.WECHAT_PAY
        text.contains("支付宝") || text.contains("alipay", ignoreCase = true) -> PaymentChannel.ALIPAY
        text.contains("suica", ignoreCase = true) ||
            text.contains("pasmo", ignoreCase = true) ||
            text.contains("交通卡") -> PaymentChannel.SUICA_PASMO
        text.contains("カード") ||
            text.contains("信用卡") ||
            text.contains("vpass", ignoreCase = true) ||
            text.contains("visa", ignoreCase = true) ||
            text.contains("mastercard", ignoreCase = true) -> PaymentChannel.CREDIT_CARD
        else -> PaymentChannel.CASH_MANUAL
    }

    private fun inferCurrency(
        prefix: String,
        suffix: String,
        text: String,
        channel: PaymentChannel,
        defaultCurrency: CurrencyCode
    ): CurrencyCode = when {
        suffix in setOf("円", "日元", "jpy") -> CurrencyCode.JPY
        suffix in setOf("元", "块", "人民币", "cny") || prefix in setOf("CN¥", "RMB") -> CurrencyCode.CNY
        channel == PaymentChannel.WECHAT_PAY || channel == PaymentChannel.ALIPAY -> CurrencyCode.CNY
        channel == PaymentChannel.PAYPAY || channel == PaymentChannel.SUICA_PASMO -> CurrencyCode.JPY
        text.contains("円") || text.contains("日元") -> CurrencyCode.JPY
        text.contains("人民币") || text.contains("元") -> CurrencyCode.CNY
        else -> defaultCurrency
    }

    private fun extractMerchant(text: String, amountToken: String, channel: PaymentChannel): String {
        val withoutAmount = text.replace(amountToken, " ")
            .replace(Regex("""【[^】]+】"""), " ")
            .replace(
                Regex(
                    """(PayPayで|支払いました|ご利用のお知らせ|微信支付：?|支付宝成功付款|你已支付|已向|付款|支付|完了|オートチャージ)""",
                    RegexOption.IGNORE_CASE
                ),
                " "
            )
            .replace(Regex("""[：:・にへを、。]+"""), " ")
            .trim()
            .replace(Regex("""\s+"""), " ")

        return when {
            withoutAmount.isNotBlank() -> withoutAmount.take(24)
            channel == PaymentChannel.SUICA_PASMO -> "Mobile Suica 自动充值"
            else -> "${channel.label} 消费"
        }
    }

    fun inferCategory(text: String, channel: PaymentChannel): ExpenseCategory {
        val lower = text.lowercase()
        return when {
            channel == PaymentChannel.SUICA_PASMO ||
                listOf("jr", "地铁", "电车", "打车", "taxi", "suica", "pasmo", "公交", "新干线").any { it in lower } ->
                ExpenseCategory.TRANSIT
            listOf("咖啡", "coffee", "拿铁", "奶茶", "茶", "café", "cafe", "星巴克", "starbucks", "瑞幸", "零食", "甜点", "可乐", "饮料", "霸王茶姬", "喜茶", "奈雪", "蜜雪", "库迪", "古茗", "茶百道").any { it in lower } ->
                ExpenseCategory.DRINKS_SNACKS
            listOf("便利店", "7-11", "seven", "セブン", "lawson", "ローソン", "familymart", "ファミマ", "全家", "罗森", "拉面", "饭团", "便当", "午餐", "晚餐", "外卖", "美团", "饿了么", "一蘭", "食堂", "餐厅", "麦当劳", "肯德基", "汉堡", "火锅", "烧烤", "面馆", "粉", "老乡鸡", "盒马").any { it in lower } ->
                ExpenseCategory.DINING_CONVENIENCE
            listOf("muji", "無印", "淘宝", "京东", "拼多多", "amazon", "日用", "药妆", "超市", "百元店", "daiso", "数据线", "屈臣氏", "名创", "山姆", "宜家").any { it in lower } ->
                ExpenseCategory.DAILY_SHOPPING
            listOf("spotify", "netflix", "youtube", "游戏", "电影", "steam", "会员", "订阅", "kindle", "idolmaster", "gakuen", "nintendo", "playstation", "dmm", "app store", "google play", "bilibili").any { it in lower } ->
                ExpenseCategory.ENTERTAINMENT
            listOf("红包", "转账", "转出", "汇款", "送金", "振込").any { it in lower } ->
                ExpenseCategory.TRANSFER_REDPACKET
            else -> ExpenseCategory.OTHER
        }
    }
}
