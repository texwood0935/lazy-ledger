package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiContextTest {

    @Test
    fun ledgerContextBuilder_anonymizesRawNotificationsAndSummarizesDualCurrency() {
        val txs = listOf(
            TransactionEntity(
                id = 1L,
                amountMinor = 680L,
                currency = CurrencyCode.JPY,
                merchant = "セブン-イレブン",
                category = ExpenseCategory.DINING_CONVENIENCE,
                channel = PaymentChannel.PAYPAY,
                timestampEpochMs = 1_700_000_000_000L,
                rawNotificationText = "SENSITIVE_CARD_NUMBER_9999",
                sourcePackage = "jp.ne.paypay.android.app"
            ),
            TransactionEntity(
                id = 2L,
                amountMinor = 1800L,
                currency = CurrencyCode.CNY,
                merchant = "霸王茶姬",
                category = ExpenseCategory.DRINKS_SNACKS,
                channel = PaymentChannel.WECHAT_PAY,
                timestampEpochMs = 1_700_003_600_000L,
                rawNotificationText = "PRIVATE_RAW_BODY",
                sourcePackage = "com.tencent.mm"
            )
        )

        val summary = LedgerContextBuilder.buildAnonymizedSummary(
            transactions = txs,
            displayCurrency = CurrencyCode.JPY,
            jpyToCnyRate = 0.0475
        )

        assertTrue(summary.contains("总笔数: 2 笔"))
        assertTrue(summary.contains("¥680"))
        assertTrue(summary.contains("CN¥18.00"))
        assertTrue(summary.contains("PayPay 1笔"))
        assertFalse(summary.contains("SENSITIVE_CARD_NUMBER_9999"))
        assertFalse(summary.contains("PRIVATE_RAW_BODY"))
        assertFalse(summary.contains("jp.ne.paypay.android.app"))
    }
}
