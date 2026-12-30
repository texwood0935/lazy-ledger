package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDeduplicationTest {

    @Test
    fun walletThenCard_sameCurrency_autoIgnoresCard() {
        val existingWallet = TransactionEntity(
            id = 10L,
            amountMinor = 1800L,
            currency = CurrencyCode.CNY,
            merchant = "霸王茶姬",
            category = ExpenseCategory.DRINKS_SNACKS,
            channel = PaymentChannel.WECHAT_PAY,
            timestampEpochMs = 1_700_000_000_000L
        )
        val incomingCard = ParsedExpense(
            amountMinor = 1800L,
            currency = CurrencyCode.CNY,
            merchant = "招商银行信用卡",
            category = ExpenseCategory.OTHER,
            channel = PaymentChannel.CREDIT_CARD,
            note = "信用卡自动抓单",
            rawText = "您尾号8848信用卡消费18.00元"
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = incomingCard,
            recentConfirmed = listOf(existingWallet),
            jpyToCnyRate = 0.0475,
            autoDeduplicateWalletCard = true
        )
        assertTrue(decision is DeduplicationDecision.AutoIgnoreIncoming)
    }

    @Test
    fun cardThenWallet_sameCurrency_replacesCardWithWallet() {
        val existingCard = TransactionEntity(
            id = 11L,
            amountMinor = 680L,
            currency = CurrencyCode.JPY,
            merchant = "Vpass · PAYPAY",
            category = ExpenseCategory.OTHER,
            channel = PaymentChannel.CREDIT_CARD,
            timestampEpochMs = 1_700_000_000_000L
        )
        val incomingPayPay = ParsedExpense(
            amountMinor = 680L,
            currency = CurrencyCode.JPY,
            merchant = "セブン-イレブン",
            category = ExpenseCategory.DINING_CONVENIENCE,
            channel = PaymentChannel.PAYPAY,
            note = "PayPay 自动抓单",
            rawText = "PayPayでセブン-イレブンに680円支払いました"
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = incomingPayPay,
            recentConfirmed = listOf(existingCard),
            jpyToCnyRate = 0.0475,
            autoDeduplicateWalletCard = true
        )
        assertTrue(decision is DeduplicationDecision.AutoReplaceExistingWithIncoming)
    }

    @Test
    fun crossCurrencyWalletAndCard_withinTolerance_autoDeduplicates() {
        val existingWeChat = TransactionEntity(
            id = 12L,
            amountMinor = 1800L, // CN¥18.00 => ~379 JPY at 0.0475
            currency = CurrencyCode.CNY,
            merchant = "瑞幸咖啡",
            category = ExpenseCategory.DRINKS_SNACKS,
            channel = PaymentChannel.WECHAT_PAY,
            timestampEpochMs = 1_700_000_000_000L
        )
        val incomingJpCard = ParsedExpense(
            amountMinor = 385L, // ~1.5% FX spread
            currency = CurrencyCode.JPY,
            merchant = "WECHATPAY*LUCKIN",
            category = ExpenseCategory.OTHER,
            channel = PaymentChannel.CREDIT_CARD,
            note = "信用卡自动抓单",
            rawText = "【三井住友カード】385円 WECHATPAY"
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = incomingJpCard,
            recentConfirmed = listOf(existingWeChat),
            jpyToCnyRate = 0.0475,
            autoDeduplicateWalletCard = true
        )
        assertTrue(decision is DeduplicationDecision.AutoIgnoreIncoming)
    }

    @Test
    fun sameChannelRepeat_flagsManualConfirmationInsteadOfAutoIgnoring() {
        val existingPayPay = TransactionEntity(
            id = 13L,
            amountMinor = 350L,
            currency = CurrencyCode.JPY,
            merchant = "LAWSON",
            category = ExpenseCategory.DRINKS_SNACKS,
            channel = PaymentChannel.PAYPAY,
            timestampEpochMs = 1_700_000_000_000L
        )
        val incomingPayPay = ParsedExpense(
            amountMinor = 350L,
            currency = CurrencyCode.JPY,
            merchant = "LAWSON",
            category = ExpenseCategory.DRINKS_SNACKS,
            channel = PaymentChannel.PAYPAY,
            note = "PayPay 自动抓单",
            rawText = "PayPayでローソンに350円支払いました"
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = incomingPayPay,
            recentConfirmed = listOf(existingPayPay),
            jpyToCnyRate = 0.0475,
            autoDeduplicateWalletCard = true
        )
        assertTrue(decision is DeduplicationDecision.FlagSuspectedDuplicate)
    }

    @Test
    fun dualBankAppCardPush_keepsRicherMerchantName() {
        val existingCmbGeneric = TransactionEntity(
            id = 20L,
            amountMinor = 480L,
            currency = CurrencyCode.JPY,
            merchant = "信用卡消费",
            category = ExpenseCategory.OTHER,
            channel = PaymentChannel.CREDIT_CARD,
            timestampEpochMs = 1_700_000_000_000L,
            sourcePackage = "cmb.pb"
        )
        val incomingZhangShang = ParsedExpense(
            amountMinor = 480L,
            currency = CurrencyCode.JPY,
            merchant = "PLAYSTATION STORE TOKYO JP",
            category = ExpenseCategory.ENTERTAINMENT,
            channel = PaymentChannel.CREDIT_CARD,
            note = "信用卡自动抓单",
            rawText = "您在PLAYSTATION STORE TOKYO JP有一笔480.00日元的网上交易已成功"
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = incomingZhangShang,
            recentConfirmed = listOf(existingCmbGeneric),
            jpyToCnyRate = 0.0412,
            autoDeduplicateWalletCard = true,
            incomingSourcePackage = "com.cmbchina.ccd.pluto.cmbActivity",
            incomingTimestampMs = 1_700_000_002_000L
        )
        assertTrue(decision is DeduplicationDecision.AutoReplaceExistingWithIncoming)
    }

    @Test
    fun dualBankAppRefund_replacesGenericBankRefundWithMeituanMerchant() {
        val existingCmbGenericRefund = TransactionEntity(
            id = 21L,
            amountMinor = 2130L,
            currency = CurrencyCode.CNY,
            merchant = "银行卡入账 / 退款",
            category = ExpenseCategory.INCOME_REFUND,
            channel = PaymentChannel.CREDIT_CARD,
            timestampEpochMs = 1_700_000_000_000L,
            sourcePackage = "cmb.pb",
            type = com.lazyledger.app.data.model.TransactionType.INCOME
        )
        val incomingMeituanRefund = ParsedExpense(
            amountMinor = 2130L,
            currency = CurrencyCode.CNY,
            merchant = "美团支付-美团厦门三快在线科技有限公司",
            category = ExpenseCategory.INCOME_REFUND,
            channel = PaymentChannel.CREDIT_CARD,
            note = "银行卡收款/退款自动抓单",
            rawText = "退款提醒 您在美团支付-美团厦门三快在线科技有限公司有一笔21.30",
            type = com.lazyledger.app.data.model.TransactionType.INCOME
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = incomingMeituanRefund,
            recentConfirmed = listOf(existingCmbGenericRefund),
            jpyToCnyRate = 0.0412,
            autoDeduplicateWalletCard = true,
            incomingSourcePackage = "com.cmbchina.ccd.pluto.cmbActivity",
            incomingTimestampMs = 1_700_000_000_200L
        )
        assertTrue(decision is DeduplicationDecision.AutoReplaceExistingWithIncoming)
    }
}
