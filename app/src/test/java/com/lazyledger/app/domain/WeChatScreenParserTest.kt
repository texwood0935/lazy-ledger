package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class WeChatScreenParserTest {

    @Test
    fun weChatSuccessPage_singleAmountNode_extractsPaymentSuccess() {
        val nodes = listOf(
            "支付成功",
            "霸王茶姬(上海静安店)",
            "￥18.00",
            "支付方式",
            "招商银行信用卡(8888)",
            "完成"
        )
        val result = PaymentScreenTextParser.inspectScreenNodes("com.tencent.mm", nodes)
        assertTrue(result is ScreenParseResult.PaymentSuccess)
        val parsed = (result as ScreenParseResult.PaymentSuccess).expense
        assertEquals(1800L, parsed.amountMinor)
        assertEquals(CurrencyCode.CNY, parsed.currency)
        assertEquals("霸王茶姬(上海静安店)", parsed.merchant)
        assertEquals(ExpenseCategory.DRINKS_SNACKS, parsed.category)
        assertEquals(PaymentChannel.WECHAT_PAY, parsed.channel)
    }

    @Test
    fun weChatSuccessPage_splitSymbolAndAmountNodes_extractsMerchant() {
        val nodes = listOf(
            "支付成功",
            "罗森便利店",
            "￥",
            "24.30",
            "完成"
        )
        val parsed = PaymentScreenTextParser.parseScreenNodes("com.tencent.mm", nodes)
        assertNotNull(parsed)
        assertEquals(2430L, parsed!!.amountMinor)
        assertEquals("罗森便利店", parsed.merchant)
        assertEquals(ExpenseCategory.DINING_CONVENIENCE, parsed.category)
    }

    @Test
    fun weChatBillDetailPage_classifiedStrictlyAsBillDetailWithTimestamp() {
        val zone = ZoneId.of("Asia/Shanghai")
        val nodes = listOf(
            "账单详情",
            "美团外卖",
            "-35.50",
            "当前状态",
            "支付成功",
            "支付时间",
            "2026-12-28 19:20:10",
            "收款方",
            "美团外卖官方商户"
        )
        // Must NOT be classified as PaymentSuccess (which could create duplicates)
        assertNull(PaymentScreenTextParser.parseScreenNodes("com.tencent.mm", nodes))

        val result = PaymentScreenTextParser.inspectScreenNodes("com.tencent.mm", nodes, zone)
        assertTrue(result is ScreenParseResult.BillDetail)
        val detail = result as ScreenParseResult.BillDetail
        assertEquals(3550L, detail.amountMinor)
        assertEquals("美团外卖官方商户", detail.merchant)
        assertEquals(ExpenseCategory.DINING_CONVENIENCE, detail.category)

        val expectedEpoch = LocalDateTime.of(2026, 12, 28, 19, 20, 10)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
        assertEquals(expectedEpoch, detail.billTimestampEpochMs)
    }

    @Test
    fun weChatVoucherCard_classifiedAsBillDetailEnrichOnly() {
        val nodes = listOf(
            "微信支付凭证",
            "付款金额",
            "￥23.48",
            "收款方",
            "美团外卖",
            "支付时间",
            "2026年12月29日 11:34:57"
        )
        val result = PaymentScreenTextParser.inspectScreenNodes("com.tencent.mm", nodes)
        assertTrue(result is ScreenParseResult.BillDetail)
        val detail = result as ScreenParseResult.BillDetail
        assertEquals(2348L, detail.amountMinor)
        assertEquals("美团外卖", detail.merchant)
        assertNotNull(detail.billTimestampEpochMs)
    }

    @Test
    fun weChatNormalChatScreen_isStrictlyIgnored() {
        val chatNodes = listOf(
            "小明",
            "晚上吃拉面吗？支付成功大概35元",
            "按住说话",
            "发送"
        )
        val result = PaymentScreenTextParser.inspectScreenNodes("com.tencent.mm", chatNodes)
        assertNull(result)
    }

    @Test
    fun floatingPaymentDialogOverChatWindow_isNotPoisonedByBackgroundChat() {
        val dialogWindow = listOf(
            "请输入支付密码",
            "美团外卖",
            "￥",
            "23.48",
            "支付方式",
            "招商银行信用卡(8888)",
            "使用指纹"
        )
        val backgroundChatWindow = listOf(
            "工作群",
            "中午点外卖吗",
            "按住说话",
            "发送"
        )
        val result = PaymentScreenTextParser.inspectWindowSnapshots(
            packageName = "com.tencent.mm",
            windowTextLists = listOf(dialogWindow, backgroundChatWindow)
        )
        assertTrue(result is ScreenParseResult.PendingConfirmation)
        val pending = result as ScreenParseResult.PendingConfirmation
        assertEquals(2348L, pending.amountMinor)
        assertEquals("美团外卖", pending.merchant)
        assertEquals(ExpenseCategory.DINING_CONVENIENCE, pending.category)
    }

    @Test
    fun alipaySuccessPage_extractsMerchantAndCategory() {
        val nodes = listOf(
            "支付成功",
            "瑞幸咖啡",
            "19.90元",
            "完成"
        )
        val parsed = PaymentScreenTextParser.parseScreenNodes("com.eg.android.AlipayGphone", nodes)
        assertNotNull(parsed)
        assertEquals(1990L, parsed!!.amountMinor)
        assertEquals("瑞幸咖啡", parsed.merchant)
        assertEquals(ExpenseCategory.DRINKS_SNACKS, parsed.category)
        assertEquals(PaymentChannel.ALIPAY, parsed.channel)
    }

    @Test
    fun deduplication_ignoresGenericWeChatNotificationAfterScreenCapturedMerchant() {
        val existingFromScreen = TransactionEntity(
            id = 50L,
            amountMinor = 2430L,
            currency = CurrencyCode.CNY,
            merchant = "罗森便利店",
            category = ExpenseCategory.DINING_CONVENIENCE,
            channel = PaymentChannel.WECHAT_PAY,
            timestampEpochMs = 1_700_000_000_000L,
            sourcePackage = "com.tencent.mm#screen"
        )
        val genericNotif = ParsedExpense(
            amountMinor = 2430L,
            currency = CurrencyCode.CNY,
            merchant = "微信支付商户",
            category = ExpenseCategory.OTHER,
            channel = PaymentChannel.WECHAT_PAY,
            note = "微信支付自动抓单",
            rawText = "微信支付：已支付24.30元"
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = genericNotif,
            recentConfirmed = listOf(existingFromScreen),
            jpyToCnyRate = 0.0412,
            autoDeduplicateWalletCard = true,
            incomingSourcePackage = "com.tencent.mm",
            incomingTimestampMs = 1_700_000_001_500L
        )
        assertTrue(decision is DeduplicationDecision.AutoIgnoreIncoming)
    }
}
