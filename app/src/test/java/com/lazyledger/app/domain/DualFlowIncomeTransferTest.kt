package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DualFlowIncomeTransferTest {

    @Test
    fun parsesIncomingAaTransfersRefundsAndOutgoingTransfers() {
        // Alipay incoming AA transfer
        val alipayIncome = PaymentNotificationParser.parseNotification(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝通知",
            body = "支付宝收款到账120.50元",
            suicaAutoChargeOnly = true
        )
        assertTrue(alipayIncome is NotificationParseResult.Matched)
        val aInc = (alipayIncome as NotificationParseResult.Matched).expense
        assertEquals(TransactionType.INCOME, aInc.type)
        assertEquals(12050L, aInc.amountMinor)
        assertEquals(ExpenseCategory.INCOME_REFUND, aInc.category)

        // PayPay received transfer
        val payPayReceive = PaymentNotificationParser.parseNotification(
            packageName = "jp.ne.paypay.android.app",
            title = "PayPay",
            body = "友だちから2,000円の送金を受け取りました",
            suicaAutoChargeOnly = true
        )
        assertTrue(payPayReceive is NotificationParseResult.Matched)
        val pInc = (payPayReceive as NotificationParseResult.Matched).expense
        assertEquals(TransactionType.INCOME, pInc.type)
        assertEquals(2000L, pInc.amountMinor)

        // Outgoing bank transfer
        val bankTransferOut = PaymentNotificationParser.parseNotification(
            packageName = "cmb.pb",
            title = "招商银行",
            body = "您尾号8888银行卡转出200.00元",
            suicaAutoChargeOnly = true
        )
        assertTrue(bankTransferOut is NotificationParseResult.Matched)
        val bOut = (bankTransferOut as NotificationParseResult.Matched).expense
        assertEquals(TransactionType.EXPENSE, bOut.type)
        assertEquals(20000L, bOut.amountMinor)
        assertEquals(ExpenseCategory.TRANSFER_REDPACKET, bOut.category)

        // Someone claiming our already-sent red packet is noise (NOT income)
        val redPacketClaimed = PaymentNotificationParser.parseNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "小明领取了你的红包 20.00元",
            suicaAutoChargeOnly = true
        )
        assertTrue(redPacketClaimed is NotificationParseResult.Skipped)
    }

    @Test
    fun quickEntry_parsesManualIncomeAndAaPayback() {
        val aa = QuickEntryParser.parse("AA回款 2000日元")
        assertNotNull(aa)
        assertEquals(TransactionType.INCOME, aa!!.type)
        assertEquals(2000L, aa.amountMinor)
        assertEquals(CurrencyCode.JPY, aa.currency)
        assertEquals(ExpenseCategory.INCOME_REFUND, aa.category)

        val plusCny = QuickEntryParser.parse("+50元 朋友红包")
        assertNotNull(plusCny)
        assertEquals(TransactionType.INCOME, plusCny!!.type)
        assertEquals(5000L, plusCny.amountMinor)
        assertEquals(CurrencyCode.CNY, plusCny.currency)
    }

    @Test
    fun deduplication_neverDeduplicatesExpenseAgainstSameAmountRefund() {
        val expense = TransactionEntity(
            id = 30L,
            amountMinor = 1000L,
            currency = CurrencyCode.JPY,
            merchant = "テスト店",
            category = ExpenseCategory.DINING_CONVENIENCE,
            channel = PaymentChannel.PAYPAY,
            timestampEpochMs = 1_700_000_000_000L,
            type = TransactionType.EXPENSE
        )
        val refund = ParsedExpense(
            amountMinor = 1000L,
            currency = CurrencyCode.JPY,
            merchant = "PayPay 返金",
            category = ExpenseCategory.INCOME_REFUND,
            channel = PaymentChannel.PAYPAY,
            note = "返金",
            rawText = "PayPayから1,000円返金されました",
            type = TransactionType.INCOME
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = refund,
            recentConfirmed = listOf(expense),
            jpyToCnyRate = 0.0412,
            autoDeduplicateWalletCard = true
        )
        assertTrue(decision is DeduplicationDecision.AcceptAsNew)
    }
}
