package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.TransactionType
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId

sealed interface ScreenParseResult {
    /**
     * Real-time payment completion page ("支付成功" / "付款成功") right after paying:
     * enriches recent generic notification or records cleanly if notification hasn't arrived yet.
     */
    data class PaymentSuccess(val expense: ParsedExpense) : ScreenParseResult

    /**
     * Historical bill detail page ("账单详情" / "微信支付凭证" / page with "交易单号" or "支付时间"):
     * STRICTLY ENRICH-ONLY — matches an existing generic transaction by amount (+ timestamp when present)
     * and NEVER inserts a brand-new duplicate expense when user browses old bills.
     */
    data class BillDetail(
        val channel: PaymentChannel,
        val currency: CurrencyCode,
        val amountMinor: Long,
        val merchant: String,
        val category: ExpenseCategory,
        val type: TransactionType,
        val billTimestampEpochMs: Long?,
        val rawPreview: String
    ) : ScreenParseResult

    /**
     * Payment confirmation / password / fingerprint sheet BEFORE user confirms:
     * NEVER directly records an expense (user may cancel); cached briefly in memory so when the
     * generic WeChat notification arrives 1-5s later, merchant & category are filled instantly.
     */
    data class PendingConfirmation(
        val channel: PaymentChannel,
        val currency: CurrencyCode,
        val amountMinor: Long,
        val merchant: String,
        val category: ExpenseCategory,
        val rawPreview: String
    ) : ScreenParseResult
}

/**
 * Pure parser for Accessibility node text lists captured from WeChat Pay & Alipay.
 * Evaluates EACH window independently so background chat windows never poison foreground payment dialogs.
 */
object PaymentScreenTextParser {

    private val billDetailMarkers = listOf(
        "账单详情",
        "支付凭证",
        "微信支付凭证",
        "交易单号",
        "商户单号",
        "转账单号",
        "支付时间",
        "付款时间",
        "转账时间",
        "当前状态",
        "付款金额"
    )

    private val successPageMarkers = listOf(
        "支付成功",
        "付款成功",
        "交易成功"
    )

    private val confirmationSheetMarkers = listOf(
        "请输入支付密码",
        "验证指纹",
        "指纹支付",
        "面容支付",
        "使用密码",
        "使用指纹",
        "确认支付",
        "确认付款",
        "立即支付",
        "立即付款",
        "付款详情",
        "微信支付安全保障"
    )

    private val chatWindowMarkers = setOf(
        "按住说话",
        "切换到按住说话",
        "发送",
        "更多功能按钮，已折叠",
        "切换到键盘"
    )

    private val merchantFieldLabels = setOf(
        "收款方",
        "商户全称",
        "收款商户",
        "收款方全称",
        "付款给",
        "商家名称",
        "对方账户",
        "商品说明",
        "商品",
        "订单信息"
    )

    private val nonMerchantChromeTexts = setOf(
        "支付成功", "付款成功", "交易成功", "账单详情", "支付凭证", "微信支付凭证", "已完成", "完成",
        "请输入支付密码", "验证指纹", "指纹支付", "面容支付", "使用密码", "使用指纹",
        "确认支付", "确认付款", "立即支付", "立即付款", "付款详情", "请验证指纹", "轻触感测器",
        "返回", "关闭", "确定", "继续", "取消", "查看详情", "全部账单", "联系商户", "开发票",
        "微信支付", "支付宝", "支付宝收银台", "支付方式", "付款方式", "当前状态", "付款金额",
        "支付时间", "付款时间", "交易时间", "转账时间", "交易单号", "商户单号", "转账单号", "收款方备注",
        "零钱", "零钱通", "花呗", "余额宝", "余额", "立减", "优惠", "满减", "积分", "更换",
        "商家小程序", "关注公众号", "付款给", "收款方", "收款方全称", "商户全称", "收款商户",
        "商品", "商品说明", "订单信息", "账单服务", "在此商户的交易", "定位", "备注",
        "对此订单有疑惑", "常见问题", "申请售后", "查看账单", "消费记录", "有疑问",
        "忘记密码", "安全保障中", "微信支付安全保障", "已全额退款", "支付已成功",
        "¥", "￥", "CN¥", "RMB", "元", "日元", "JPY", "CNY"
    )

    private val amountRegex = Regex(
        """^[-+]?\s*(?:CN¥|RMB|¥|￥)?\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:元|円|日元|JPY|CNY)?$""",
        RegexOption.IGNORE_CASE
    )

    private val inlineCurrencySymbolRegex = Regex("""^[¥￥]$""")
    private val pureNumberRegex = Regex("""^[-+]?\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)$""")
    private val timeOrOrderLikeRegex = Regex("""^\d{4}[-/年]\d{1,2}[-/月]\d{1,2}.*$|^\d{1,2}:\d{2}(:\d{2})?$|^\d{10,}$""")

    private val billTimestampRegex = Regex(
        """(\d{4})[-/年](\d{1,2})[-/月](\d{1,2})日?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?"""
    )

    /**
     * Evaluates a list of independent window text lists (topmost/foreground window first).
     * Never merges separate windows together, so a background chat window cannot poison a floating payment dialog.
     */
    fun inspectWindowSnapshots(
        packageName: String,
        windowTextLists: List<List<String>>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ScreenParseResult? {
        for (windowNodes in windowTextLists) {
            val res = inspectScreenNodes(packageName, windowNodes, zoneId)
            if (res != null) return res
        }
        return null
    }

    /** Returns true if a single window looks like a normal WeChat chat composer screen. */
    fun isLikelyChatWindow(nodes: List<String>): Boolean =
        nodes.any { it.trim() in chatWindowMarkers }

    /** Convenience wrapper for real-time payment success pages only. */
    fun parseScreenNodes(packageName: String, rawNodes: List<String>): ParsedExpense? =
        (inspectScreenNodes(packageName, rawNodes) as? ScreenParseResult.PaymentSuccess)?.expense

    fun inspectScreenNodes(
        packageName: String,
        rawNodes: List<String>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ScreenParseResult? {
        val channel = when (packageName) {
            in PaymentNotificationParser.WECHAT_PACKAGES -> PaymentChannel.WECHAT_PAY
            in PaymentNotificationParser.ALIPAY_PACKAGES -> PaymentChannel.ALIPAY
            else -> return null
        }

        val nodes = rawNodes.map { it.trim() }.filter { it.isNotEmpty() }
        if (nodes.size < 2) return null

        // Guard for normal WeChat chat windows (only applies to THIS single window, never cross-window)
        if (channel == PaymentChannel.WECHAT_PAY && isLikelyChatWindow(nodes)) {
            return null
        }

        // Priority 1: Bill Detail / Payment Voucher page -> ALWAYS BillDetail (enrich-only, NEVER inserts new duplicate!)
        val billDetailIdx = nodes.indexOfFirst { node ->
            billDetailMarkers.any { marker -> node == marker || (node.length <= 18 && node.contains(marker)) }
        }
        // Priority 2: Confirmation / Password / Fingerprint sheet -> PendingConfirmation (in-memory hint only)
        val confirmIdx = if (billDetailIdx < 0) {
            nodes.indexOfFirst { node ->
                confirmationSheetMarkers.any { marker -> node == marker || (node.length <= 18 && node.contains(marker)) }
            }
        } else -1
        // Priority 3: Real-time Payment Success page -> PaymentSuccess
        val successIdx = if (billDetailIdx < 0 && confirmIdx < 0) {
            nodes.indexOfFirst { node ->
                successPageMarkers.any { marker -> node == marker || (node.length <= 14 && node.contains(marker)) }
            }
        } else -1

        if (billDetailIdx < 0 && confirmIdx < 0 && successIdx < 0) return null

        val markerIndex = when {
            billDetailIdx >= 0 -> billDetailIdx
            confirmIdx >= 0 -> confirmIdx
            else -> successIdx
        }

        val amountResult = extractAmountFromNodes(nodes) ?: return null
        val (currency, amountMajor, amountIndex) = amountResult
        val merchant = extractMerchantFromNodes(nodes, markerIndex, amountIndex) ?: return null

        val joined = nodes.joinToString(" ")
        val amountMinor = CurrencyConverter.majorToMinor(amountMajor, currency)
        val formattedMajor = CurrencyConverter.formatMajor(amountMajor, currency)

        if (confirmIdx >= 0) {
            val category = QuickEntryParser.inferCategory("$merchant $joined", channel)
            return ScreenParseResult.PendingConfirmation(
                channel = channel,
                currency = currency,
                amountMinor = amountMinor,
                merchant = merchant.take(26),
                category = category,
                rawPreview = "CONFIRM[$channel]: $merchant $formattedMajor"
            )
        }

        val isIncomeScreen = listOf("已收款", "收款成功", "已存入零钱", "退款成功", "已退回", "全额退款", "退款入账")
            .any { joined.contains(it) } || nodes.getOrNull(amountIndex)?.startsWith("+") == true
        val txType = if (isIncomeScreen) TransactionType.INCOME else TransactionType.EXPENSE
        val category = if (txType == TransactionType.INCOME) {
            ExpenseCategory.INCOME_REFUND
        } else {
            QuickEntryParser.inferCategory("$merchant $joined", channel)
        }

        if (billDetailIdx >= 0) {
            val billTs = extractBillTimestampEpochMs(nodes, zoneId)
            return ScreenParseResult.BillDetail(
                channel = channel,
                currency = currency,
                amountMinor = amountMinor,
                merchant = merchant.take(26),
                category = category,
                type = txType,
                billTimestampEpochMs = billTs,
                rawPreview = "DETAIL[$channel]: $merchant $formattedMajor"
            )
        }

        return ScreenParseResult.PaymentSuccess(
            ParsedExpense(
                amountMinor = amountMinor,
                currency = currency,
                merchant = merchant.take(26),
                category = category,
                channel = channel,
                note = "付款成功页自动补全商户",
                rawText = "SUCCESS[$channel]: $merchant $formattedMajor",
                type = txType
            )
        )
    }

    internal fun extractBillTimestampEpochMs(
        nodes: List<String>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        for (node in nodes) {
            val m = billTimestampRegex.find(node) ?: continue
            val year = m.groupValues[1].toIntOrNull() ?: continue
            val month = m.groupValues[2].toIntOrNull() ?: continue
            val day = m.groupValues[3].toIntOrNull() ?: continue
            val hour = m.groupValues[4].toIntOrNull() ?: continue
            val minute = m.groupValues[5].toIntOrNull() ?: continue
            val second = m.groupValues[6].toIntOrNull() ?: 0
            val epochMs = runCatching {
                LocalDateTime.of(year, month, day, hour, minute, second)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
            if (epochMs != null) return epochMs
        }
        return null
    }

    private data class ExtractedAmount(
        val currency: CurrencyCode,
        val amount: BigDecimal,
        val nodeIndex: Int
    )

    private fun extractAmountFromNodes(nodes: List<String>): ExtractedAmount? {
        // Pattern 1: Split currency symbol + number across two adjacent TextViews (very common in WeChat: ["￥", "23.48"])
        for (i in 0 until nodes.size - 1) {
            if (inlineCurrencySymbolRegex.matches(nodes[i])) {
                val numMatch = pureNumberRegex.matchEntire(nodes[i + 1]) ?: continue
                val num = numMatch.groupValues[1].replace(",", "").toBigDecimalOrNull() ?: continue
                if (num > BigDecimal.ZERO && num <= BigDecimal("500000")) {
                    return ExtractedAmount(CurrencyCode.CNY, num, i)
                }
            }
        }

        // Pattern 2: Single node containing currency symbol or unit (e.g. "￥23.48", "¥18.00", "23.48元", "680円")
        for (i in nodes.indices) {
            val node = nodes[i]
            val hasMarker = node.contains("¥") || node.contains("￥") ||
                node.contains("元") || node.contains("円") ||
                node.contains("日元") || node.contains("CNY", ignoreCase = true) ||
                node.contains("JPY", ignoreCase = true)
            if (!hasMarker) continue
            val match = amountRegex.matchEntire(node) ?: continue
            val num = match.groupValues[1].replace(",", "").toBigDecimalOrNull() ?: continue
            if (num <= BigDecimal.ZERO || num > BigDecimal("500000")) continue
            val currency = if (node.contains("円") || node.contains("日元") || node.contains("JPY", ignoreCase = true)) {
                CurrencyCode.JPY
            } else {
                CurrencyCode.CNY
            }
            return ExtractedAmount(currency, num, i)
        }

        // Pattern 3: Signed decimal amount on bill detail page (e.g. "-35.50" or "+50.00")
        for (i in nodes.indices) {
            val node = nodes[i]
            if (!(node.startsWith("-") || node.startsWith("+"))) continue
            val match = pureNumberRegex.matchEntire(node) ?: continue
            val raw = match.groupValues[1].replace(",", "")
            if (!raw.contains(".")) continue
            val num = raw.toBigDecimalOrNull() ?: continue
            if (num > BigDecimal.ZERO && num <= BigDecimal("500000")) {
                return ExtractedAmount(CurrencyCode.CNY, num, i)
            }
        }

        return null
    }

    private fun extractMerchantFromNodes(
        nodes: List<String>,
        markerIndex: Int,
        amountIndex: Int
    ): String? {
        // Priority 1: Explicit labeled field (e.g. "收款方" -> next node "霸王茶姬", or "收款方：霸王茶姬")
        for (i in nodes.indices) {
            val node = nodes[i]
            for (label in merchantFieldLabels) {
                if (node == label && i + 1 < nodes.size) {
                    val candidate = cleanCandidate(nodes[i + 1])
                    if (isPlausibleMerchant(candidate)) return candidate
                }
                if (node.startsWith("$label:") || node.startsWith("$label：")) {
                    val candidate = cleanCandidate(node.substringAfter(':').substringAfter('：'))
                    if (isPlausibleMerchant(candidate)) return candidate
                }
            }
        }

        // Priority 2: Directly before amountIndex (very common in WeChat Bill Detail & Payment Dialog: merchant sits right above ￥XX.XX)
        for (offset in 1..3) {
            val idx = amountIndex - offset
            if (idx in nodes.indices && idx != markerIndex) {
                val candidate = cleanCandidate(nodes[idx])
                if (isPlausibleMerchant(candidate)) return candidate
            }
        }

        // Priority 3: Between markerIndex and amountIndex
        if (amountIndex > markerIndex) {
            for (i in (markerIndex + 1) until amountIndex) {
                val candidate = cleanCandidate(nodes[i])
                if (isPlausibleMerchant(candidate)) return candidate
            }
        }

        // Priority 4: Right after amountIndex (some Alipay/WeChat confirmation sheets place merchant below amount)
        for (offset in 1..3) {
            val idx = amountIndex + offset
            if (idx in nodes.indices && idx != markerIndex) {
                val candidate = cleanCandidate(nodes[idx])
                if (isPlausibleMerchant(candidate)) return candidate
            }
        }

        return null
    }

    private fun cleanCandidate(raw: String): String =
        raw.trim().replace(Regex("""\s+"""), " ")

    private fun isPlausibleMerchant(text: String): Boolean {
        if (text.length < 2 || text.length > 36) return false
        if (text in nonMerchantChromeTexts) return false
        if (nonMerchantChromeTexts.any { chrome -> chrome.length >= 4 && text.startsWith(chrome) }) return false
        if (amountRegex.matches(text) || pureNumberRegex.matches(text)) return false
        if (timeOrOrderLikeRegex.matches(text)) return false
        if (text.contains("支付方式") || text.contains("优惠") || text.contains("立减") ||
            text.contains("银行(") || text.contains("信用卡(") || text.contains("储蓄卡(")
        ) {
            return false
        }
        return true
    }
}
