package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.TransactionType
import java.math.BigDecimal

sealed interface NotificationParseResult {
    data class Matched(val expense: ParsedExpense) : NotificationParseResult
    data class Skipped(val reason: String, val channelHint: PaymentChannel? = null) : NotificationParseResult
}

/**
 * Package-aware local regex parser for Android payment notifications.
 * Runs 100% locally first (zero API tokens, zero latency) and filters out
 * chat messages, incoming transfers, refunds, and promotional pushes.
 */
object PaymentNotificationParser {

    // Known payment / wallet / card app package names
    val PAYPAY_PACKAGES = setOf(
        "jp.ne.paypay.android.app"
    )
    val WECHAT_PACKAGES = setOf(
        "com.tencent.mm"
    )
    val ALIPAY_PACKAGES = setOf(
        "com.eg.android.AlipayGphone",
        "hk.alipay.wallet"
    )
    val SUICA_PASMO_PACKAGES = setOf(
        "com.mobilesuica.msb.android",
        "jp.co.pasmo.android.app",
        "com.felicanetworks.mfm.main",
        "jp.co.jreast.mobilesuica"
    )
    val CREDIT_CARD_PACKAGES = setOf(
        "com.smbc.card.vpass",
        "jp.co.smbc_card.vpass",
        "jp.co.rakuten_card.app",
        "jp.co.jcb.myjcb",
        "jp.co.eposcard.eposapp",
        "jp.co.mufg.bk.card",
        "com.americanexpress.android.acctsvcs.jp",
        "com.google.android.apps.walletnfcrel",
        "cmb.pb",
        "com.cmbchina.pb",
        "com.cmbchina.ccd.pluto.cmbActivity",
        "com.icbc",
        "com.chinamworld.main",
        "com.chinamworld.bocmbci",
        "com.android.bankabc",
        "com.bankcomm.Bankcomm",
        "com.pingan.paces.ccms",
        "com.ecitic.bank.mobile",
        "com.unionpay"
    )

    val ALL_KNOWN_PAYMENT_PACKAGES: Set<String> =
        PAYPAY_PACKAGES + WECHAT_PACKAGES + ALIPAY_PACKAGES + SUICA_PASMO_PACKAGES + CREDIT_CARD_PACKAGES

    // Strictly non-monetary / promo / informational noise (income & transfers are now parsed separately!)
    private val promoOrNonExpenseKeywords = listOf(
        "クーポン", "キャンペーン", "抽選", "お知らせです", "お得", "ポイント付与", "還元",
        "验证码", "認証コード", "确认收货", "蚂蚁森林", "芭芭拉农场",
        "账单已出", "还款提醒", "ご利用代金確定", "お引き落とし予定",
        "领取了你的红包", "领取了您的红包",
        "消费券", "优惠券", "代金券", "满减券", "立减金", "红包券", "体验金",
        "优惠已使用", "本次节省", "已节省", "为您节省", "优惠已抵扣", "立减金已使用", "已使用优惠",
        "即将到期", "请及时使用", "您的奖品", "已过期", "抽奖", "中奖", "好礼", "福利", "待领取", "快过期"
    )

    // Wealth management / fund auto-invest / asset allocation movements (NOT consumption expenses)
    private val investmentOrWealthKeywords = listOf(
        "定投", "定投计划", "基金", "理财", "理财通", "朝朝宝", "朝朝盈",
        "申购", "认购", "赎回", "联接A", "联接C", "联接Y", "ETF",
        "蚂蚁财富", "天天基金", "活期宝", "货币市场", "个人养老金",
        "定期存款", "大额存单", "积存金", "黄金积存", "银证转账", "国债", "逆回购",
        "余额宝转入", "转入余额宝", "余额宝自动转入", "余额宝收益",
        "零钱通转入", "转入零钱通", "零钱通收益", "理财收益", "基金分红",
        "投資信託", "つみたて", "積立", "NISA", "iDeCo", "株式買付"
    )

    private val incomingMoneyKeywords = listOf(
        "收款到账", "微信支付收款", "支付宝收款", "收款成功", "已收款", "收到转账",
        "向你转账", "转账给你", "已存入零钱", "退回零钱", "退款到账", "退款成功", "退款", "返现", "报销",
        "入账", "到账", "转入", "工资",
        "受け取りました", "送金を受け取り", "返金", "入金", "キャッシュバック", "払い戻し"
    )

    private val outgoingTransferKeywords = listOf(
        "转账成功", "转出", "汇款", "发红包", "红包支出", "送金完了", "送金しました", "振込"
    )

    private val jpyAmountPatterns = listOf(
        Regex("""([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:円|日元|JPY)""", RegexOption.IGNORE_CASE),
        Regex("""(?:¥|￥)\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)""")
    )

    private val cnyAmountPatterns = listOf(
        Regex("""(?:CN¥|RMB|￥|¥)\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
        Regex("""([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:元|块|人民币|CNY)""", RegexOption.IGNORE_CASE)
    )

    // PayPay specific merchant extractors
    private val payPayMerchantPatterns = listOf(
        Regex("""PayPayで\s*(.+?)\s*(?:に|で)\s*[0-9,]+\s*円"""),
        Regex("""(.+?)\s*で\s*[0-9,]+\s*円\s*支払"""),
        Regex("""利用店舗[:：]\s*([^\n\r]+)"""),
        Regex("""お支払い先[:：]\s*([^\n\r]+)""")
    )

    // WeChat / Alipay merchant extractors
    private val cnMerchantPatterns = listOf(
        Regex("""(?:已向|向|在)\s*([^，,。.\s付消支]{1,24}?)\s*(?:付款|支付|消费)"""),
        Regex("""商户(?:名称)?[:：]\s*([^\n\r，,]{1,24})"""),
        Regex("""收款方[:：]\s*([^\n\r，,]{1,24})""")
    )

    // Credit card merchant extractors (SMBC Vpass, Rakuten, JCB, CMB 掌上生活, CN bank notifications)
    private val cardMerchantPatterns = listOf(
        Regex("""(?:您?在|于)\s*(.+?)\s*有一笔"""),
        Regex("""(?:利用先|ご利用先|加盟店|店舗)[:：]\s*([^\n\r]{1,28})"""),
        Regex("""[0-9,]+(?:\.[0-9]{1,2})?\s*円\s+([A-Za-z0-9\p{IsHan}\p{IsHiragana}\p{IsKatakana}*・\-_\s]{2,28})"""),
        Regex("""(?:在|于)\s*([^，,。.\s]{2,20}?)\s*(?:消费|支出|刷卡|交易)""")
    )

    fun isKnownPaymentPackage(packageName: String): Boolean =
        packageName in ALL_KNOWN_PAYMENT_PACKAGES

    fun parseNotification(
        packageName: String,
        title: String?,
        body: String?,
        suicaAutoChargeOnly: Boolean,
        allowGenericFallback: Boolean = false
    ): NotificationParseResult {
        val cleanTitle = title?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        val combined = listOf(cleanTitle, cleanBody).filter { it.isNotEmpty() }.joinToString(" ").trim()
        if (combined.isEmpty()) {
            return NotificationParseResult.Skipped("通知内容为空")
        }

        val channel = resolveChannelByPackage(packageName) ?: if (allowGenericFallback) {
            inferChannelFromText(combined)
        } else {
            null
        }

        if (channel == null) {
            return NotificationParseResult.Skipped("非目标支付应用 ($packageName)")
        }

        return when (channel) {
            PaymentChannel.PAYPAY -> parsePayPay(combined)
            PaymentChannel.WECHAT_PAY -> parseWeChat(cleanTitle, cleanBody, combined)
            PaymentChannel.ALIPAY -> parseAlipay(combined)
            PaymentChannel.SUICA_PASMO -> parseSuica(combined, suicaAutoChargeOnly)
            PaymentChannel.CREDIT_CARD -> parseCreditCard(combined)
            PaymentChannel.CASH_MANUAL -> NotificationParseResult.Skipped("非支付通知")
        }
    }

    private fun resolveChannelByPackage(packageName: String): PaymentChannel? = when (packageName) {
        in PAYPAY_PACKAGES -> PaymentChannel.PAYPAY
        in WECHAT_PACKAGES -> PaymentChannel.WECHAT_PAY
        in ALIPAY_PACKAGES -> PaymentChannel.ALIPAY
        in SUICA_PASMO_PACKAGES -> PaymentChannel.SUICA_PASMO
        in CREDIT_CARD_PACKAGES -> PaymentChannel.CREDIT_CARD
        else -> null
    }

    private fun inferChannelFromText(text: String): PaymentChannel? = when {
        text.contains("paypay", ignoreCase = true) -> PaymentChannel.PAYPAY
        text.contains("微信支付") -> PaymentChannel.WECHAT_PAY
        text.contains("支付宝") -> PaymentChannel.ALIPAY
        text.contains("suica", ignoreCase = true) || text.contains("pasmo", ignoreCase = true) ->
            PaymentChannel.SUICA_PASMO
        listOf("三井住友", "vpass", "楽天カード", "jcb", "信用卡", "银行卡", "尾号", "掌上生活", "招商银行", "招行").any {
            text.contains(it, ignoreCase = true)
        } -> PaymentChannel.CREDIT_CARD
        else -> null
    }

    private fun hasNonExpenseNoise(text: String): Boolean =
        promoOrNonExpenseKeywords.any { text.contains(it, ignoreCase = true) }

    private fun isInvestmentOrWealth(text: String): Boolean =
        investmentOrWealthKeywords.any { text.contains(it, ignoreCase = true) }

    private fun isIncomingMoney(text: String): Boolean =
        incomingMoneyKeywords.any { text.contains(it, ignoreCase = true) }

    private fun isOutgoingTransfer(text: String): Boolean =
        outgoingTransferKeywords.any { text.contains(it, ignoreCase = true) }

    private fun parsePayPay(text: String): NotificationParseResult {
        if (hasNonExpenseNoise(text)) {
            return NotificationParseResult.Skipped("忽略 PayPay 营销通知", PaymentChannel.PAYPAY)
        }
        if (isInvestmentOrWealth(text)) {
            return NotificationParseResult.Skipped("忽略理财 / 基金定投通知", PaymentChannel.PAYPAY)
        }
        val incoming = isIncomingMoney(text)
        val outgoingTransfer = isOutgoingTransfer(text)
        val isPayment = listOf("支払", "決済", "お支払い", "paid", "payment").any {
            text.contains(it, ignoreCase = true)
        }
        if (!incoming && !outgoingTransfer && !isPayment) {
            return NotificationParseResult.Skipped("非 PayPay 资金变动通知", PaymentChannel.PAYPAY)
        }
        val amount = extractAmount(text, jpyAmountPatterns)
            ?: return NotificationParseResult.Skipped("PayPay 通知未解析出金额", PaymentChannel.PAYPAY)

        val merchant = firstGroupMatch(text, payPayMerchantPatterns)
            ?.let(::cleanMerchantName)
            ?.takeIf { it.isNotBlank() }
            ?: when {
                incoming -> "PayPay 收款/返金"
                outgoingTransfer -> "PayPay 转账送金"
                else -> "PayPay 付款"
            }

        val txType = if (incoming) TransactionType.INCOME else TransactionType.EXPENSE
        val category = when {
            incoming -> ExpenseCategory.INCOME_REFUND
            outgoingTransfer -> ExpenseCategory.TRANSFER_REDPACKET
            else -> QuickEntryParser.inferCategory("$merchant $text", PaymentChannel.PAYPAY)
        }
        return NotificationParseResult.Matched(
            ParsedExpense(
                amountMinor = CurrencyConverter.majorToMinor(amount, CurrencyCode.JPY),
                currency = CurrencyCode.JPY,
                merchant = merchant,
                category = category,
                channel = PaymentChannel.PAYPAY,
                note = if (incoming) "PayPay 自动收款/返金" else "PayPay 自动抓单",
                rawText = text,
                type = txType
            )
        )
    }

    private fun parseWeChat(title: String, body: String, combined: String): NotificationParseResult {
        // WeChat hosts regular chat messages under com.tencent.mm; strictly gate on WeChat Pay / transfer markers!
        val isWeChatMoneyNotice = title.contains("微信支付") ||
            title.contains("微信收款") ||
            combined.contains("微信支付") ||
            combined.contains("付款成功") ||
            combined.contains("微信支付凭证") ||
            combined.contains("收款到账") ||
            combined.contains("已存入零钱") ||
            combined.contains("退回零钱") ||
            combined.contains("[微信转账]") ||
            combined.contains("微信转账")
        if (!isWeChatMoneyNotice) {
            return NotificationParseResult.Skipped("忽略微信普通聊天消息", PaymentChannel.WECHAT_PAY)
        }
        if (hasNonExpenseNoise(combined)) {
            return NotificationParseResult.Skipped("忽略微信非资金通知", PaymentChannel.WECHAT_PAY)
        }
        if (isInvestmentOrWealth(combined)) {
            return NotificationParseResult.Skipped("忽略理财 / 基金定投通知", PaymentChannel.WECHAT_PAY)
        }

        val incoming = isIncomingMoney(combined)
        val outgoingTransfer = isOutgoingTransfer(combined)
        // Strip sender label ("微信支付" / "[3条]微信支付") and "支付分" so the sender name alone never satisfies the "支付" verb!
        val effectiveContent = combined
            .replace(Regex("""(?:\[\d+条\])?\s*微信支付\s*[:：]?"""), " ")
            .replace("微信支付凭证", " ")
            .replace("支付分", " ")
        val hasExpenseVerb = listOf("已支付", "支付", "付款", "消费", "支出", "扣费", "扣款", "转出", "红包").any {
            effectiveContent.contains(it)
        }
        if (!incoming && !outgoingTransfer && !hasExpenseVerb) {
            return NotificationParseResult.Skipped("非微信资金变动通知", PaymentChannel.WECHAT_PAY)
        }

        val (currency, amount) = extractDualCurrencyAmount(combined, preferCny = true)
            ?: return NotificationParseResult.Skipped("微信通知未解析出金额", PaymentChannel.WECHAT_PAY)

        val merchant = firstGroupMatch(combined, cnMerchantPatterns)
            ?.let(::cleanMerchantName)
            ?.takeIf { it.isNotBlank() }
            ?: when {
                incoming && combined.contains("退款") -> "微信退款到账"
                incoming -> "微信收款 / 转账"
                outgoingTransfer -> "微信转出 / 红包"
                else -> "微信支付商户"
            }

        val txType = if (incoming) TransactionType.INCOME else TransactionType.EXPENSE
        val category = when {
            incoming -> ExpenseCategory.INCOME_REFUND
            outgoingTransfer || combined.contains("红包") -> ExpenseCategory.TRANSFER_REDPACKET
            else -> QuickEntryParser.inferCategory("$merchant $combined", PaymentChannel.WECHAT_PAY)
        }
        return NotificationParseResult.Matched(
            ParsedExpense(
                amountMinor = CurrencyConverter.majorToMinor(amount, currency),
                currency = currency,
                merchant = merchant,
                category = category,
                channel = PaymentChannel.WECHAT_PAY,
                note = if (incoming) "微信收款/回款自动抓单" else "微信支付自动抓单",
                rawText = combined,
                type = txType
            )
        )
    }

    private fun parseAlipay(text: String): NotificationParseResult {
        if (hasNonExpenseNoise(text)) {
            return NotificationParseResult.Skipped("忽略支付宝营销通知", PaymentChannel.ALIPAY)
        }
        if (isInvestmentOrWealth(text)) {
            return NotificationParseResult.Skipped("忽略理财 / 基金定投通知", PaymentChannel.ALIPAY)
        }
        val incoming = isIncomingMoney(text)
        val outgoingTransfer = isOutgoingTransfer(text)
        val hasExpenseVerb = listOf("付款", "支付", "支出", "消费", "扣款", "花呗", "余额宝", "转账", "红包").any { text.contains(it) }
        if (!incoming && !outgoingTransfer && !hasExpenseVerb) {
            return NotificationParseResult.Skipped("非支付宝资金变动通知", PaymentChannel.ALIPAY)
        }
        val (currency, amount) = extractDualCurrencyAmount(text, preferCny = true)
            ?: return NotificationParseResult.Skipped("支付宝通知未解析出金额", PaymentChannel.ALIPAY)

        val merchant = firstGroupMatch(text, cnMerchantPatterns)
            ?.let(::cleanMerchantName)
            ?.takeIf { it.isNotBlank() }
            ?: when {
                incoming && text.contains("退款") -> "支付宝退款"
                incoming -> "支付宝收款 / 回款"
                outgoingTransfer -> "支付宝转账"
                else -> "支付宝消费"
            }

        val txType = if (incoming) TransactionType.INCOME else TransactionType.EXPENSE
        val category = when {
            incoming -> ExpenseCategory.INCOME_REFUND
            outgoingTransfer || text.contains("红包") -> ExpenseCategory.TRANSFER_REDPACKET
            else -> QuickEntryParser.inferCategory("$merchant $text", PaymentChannel.ALIPAY)
        }
        return NotificationParseResult.Matched(
            ParsedExpense(
                amountMinor = CurrencyConverter.majorToMinor(amount, currency),
                currency = currency,
                merchant = merchant,
                category = category,
                channel = PaymentChannel.ALIPAY,
                note = if (incoming) "支付宝收款/回款自动抓单" else "支付宝自动抓单",
                rawText = text,
                type = txType
            )
        )
    }

    private fun parseSuica(text: String, suicaAutoChargeOnly: Boolean): NotificationParseResult {
        if (hasNonExpenseNoise(text)) {
            return NotificationParseResult.Skipped("忽略交通卡公告通知", PaymentChannel.SUICA_PASMO)
        }
        val isAutoCharge = listOf("オートチャージ", "auto-charge", "autocharge", "自动充值", "チャージ").any {
            text.contains(it, ignoreCase = true)
        }
        val amount = extractAmount(text, jpyAmountPatterns)
            ?: return NotificationParseResult.Skipped("Suica/PASMO 通知未解析出金额", PaymentChannel.SUICA_PASMO)

        if (!isAutoCharge && suicaAutoChargeOnly) {
            return NotificationParseResult.Skipped(
                reason = "已按策略跳过 Suica 单次刷卡通知（仅抓 Auto-Charge）",
                channelHint = PaymentChannel.SUICA_PASMO
            )
        }

        val merchant = when {
            isAutoCharge && text.contains("pasmo", ignoreCase = true) -> "Mobile PASMO オートチャージ"
            isAutoCharge -> "Mobile Suica オートチャージ"
            else -> "交通卡消费"
        }
        return NotificationParseResult.Matched(
            ParsedExpense(
                amountMinor = CurrencyConverter.majorToMinor(amount, CurrencyCode.JPY),
                currency = CurrencyCode.JPY,
                merchant = merchant,
                category = ExpenseCategory.TRANSIT,
                channel = PaymentChannel.SUICA_PASMO,
                note = if (isAutoCharge) "交通卡自动充值" else "交通卡支出",
                rawText = text,
                isSuicaTapNotAutoCharge = !isAutoCharge
            )
        )
    }

    private fun parseCreditCard(text: String): NotificationParseResult {
        if (hasNonExpenseNoise(text)) {
            return NotificationParseResult.Skipped("忽略信用卡账单/营销通知", PaymentChannel.CREDIT_CARD)
        }
        if (isInvestmentOrWealth(text)) {
            return NotificationParseResult.Skipped("忽略理财 / 基金定投通知", PaymentChannel.CREDIT_CARD)
        }
        val incoming = isIncomingMoney(text)
        val outgoingTransfer = isOutgoingTransfer(text)
        val hasCardSpendVerb = listOf(
            "ご利用", "カード利用", "決済", "お支払い", "利用のお知らせ",
            "消费", "支出", "扣款", "刷卡", "交易", "快捷支付", "财付通", "spent", "charged", "paid"
        ).any { text.contains(it, ignoreCase = true) }
        if (!incoming && !outgoingTransfer && !hasCardSpendVerb) {
            return NotificationParseResult.Skipped("非银行卡资金变动通知", PaymentChannel.CREDIT_CARD)
        }

        val preferCny = listOf("元", "人民币", "CNY", "RMB", "消费", "尾号", "入账", "转入", "转出").any { text.contains(it, ignoreCase = true) } &&
            !text.contains("円") && !text.contains("日元") && !text.contains("JPY", ignoreCase = true)

        val (currency, amount) = extractDualCurrencyAmount(text, preferCny = preferCny)
            ?: return NotificationParseResult.Skipped("银行卡通知未解析出金额", PaymentChannel.CREDIT_CARD)

        val merchant = firstGroupMatch(text, cardMerchantPatterns)
            ?.let(::cleanMerchantName)
            ?.takeIf { it.isNotBlank() }
            ?: when {
                incoming -> "银行卡入账 / 退款"
                outgoingTransfer -> "银行卡转出"
                else -> "信用卡消费"
            }

        val txType = if (incoming) TransactionType.INCOME else TransactionType.EXPENSE
        val category = when {
            incoming -> ExpenseCategory.INCOME_REFUND
            outgoingTransfer -> ExpenseCategory.TRANSFER_REDPACKET
            else -> QuickEntryParser.inferCategory("$merchant $text", PaymentChannel.CREDIT_CARD)
        }
        return NotificationParseResult.Matched(
            ParsedExpense(
                amountMinor = CurrencyConverter.majorToMinor(amount, currency),
                currency = currency,
                merchant = merchant,
                category = category,
                channel = PaymentChannel.CREDIT_CARD,
                note = if (incoming) "银行卡收款/退款自动抓单" else "信用卡自动抓单",
                rawText = text,
                type = txType
            )
        )
    }

    private fun extractDualCurrencyAmount(
        text: String,
        preferCny: Boolean
    ): Pair<CurrencyCode, BigDecimal>? {
        val explicitJpy = Regex("""([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:円|日元|JPY)""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)?.replace(",", "")?.toBigDecimalOrNull()
        if (explicitJpy != null && explicitJpy > BigDecimal.ZERO) {
            return CurrencyCode.JPY to explicitJpy
        }

        val explicitCny = Regex(
            """(?:(?:CN¥|RMB)\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?))|(?:([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:元|块|人民币|CNY))""",
            RegexOption.IGNORE_CASE
        ).find(text)?.let { match ->
            (match.groupValues[1].ifEmpty { match.groupValues[2] }).replace(",", "").toBigDecimalOrNull()
        }
        if (explicitCny != null && explicitCny > BigDecimal.ZERO) {
            return CurrencyCode.CNY to explicitCny
        }

        return if (preferCny) {
            extractAmount(text, cnyAmountPatterns)?.let { CurrencyCode.CNY to it }
        } else {
            extractAmount(text, jpyAmountPatterns)?.let { CurrencyCode.JPY to it }
        }
    }

    private fun extractAmount(text: String, patterns: List<Regex>): BigDecimal? {
        for (regex in patterns) {
            val match = regex.find(text) ?: continue
            val raw = match.groupValues[1].replace(",", "")
            val parsed = raw.toBigDecimalOrNull()
            if (parsed != null && parsed > BigDecimal.ZERO) return parsed
        }
        return null
    }

    private fun firstGroupMatch(text: String, patterns: List<Regex>): String? {
        for (regex in patterns) {
            val match = regex.find(text) ?: continue
            val value = match.groupValues.getOrNull(1)?.trim()
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    private fun cleanMerchantName(raw: String): String =
        raw.replace(Regex("""【[^】]+】"""), "")
            .replace(Regex("""[。、，,]+$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(26)
}
