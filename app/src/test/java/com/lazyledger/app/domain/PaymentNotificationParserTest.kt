package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentNotificationParserTest {

    @Test
    fun payPay_capturesExpense_andSkipsPromoCoupon() {
        val payment = PaymentNotificationParser.parseNotification(
            packageName = "jp.ne.paypay.android.app",
            title = "お支払い完了",
            body = "PayPayでセブン-イレブンに680円支払いました",
            suicaAutoChargeOnly = true
        )
        assertTrue(payment is NotificationParseResult.Matched)
        val matched = (payment as NotificationParseResult.Matched).expense
        assertEquals(680L, matched.amountMinor)
        assertEquals(CurrencyCode.JPY, matched.currency)
        assertEquals(PaymentChannel.PAYPAY, matched.channel)
        assertEquals(ExpenseCategory.DINING_CONVENIENCE, matched.category)

        val promo = PaymentNotificationParser.parseNotification(
            packageName = "jp.ne.paypay.android.app",
            title = "PayPayクーポン",
            body = "最大500円相当のポイント付与キャンペーン実施中！",
            suicaAutoChargeOnly = true
        )
        assertTrue(promo is NotificationParseResult.Skipped)
    }

    @Test
    fun weChat_capturesPayment_andIgnoresNormalChatsOrIncomingTransfers() {
        val payment = PaymentNotificationParser.parseNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "已向霸王茶姬付款18.00元",
            suicaAutoChargeOnly = true
        )
        assertTrue(payment is NotificationParseResult.Matched)
        val matched = (payment as NotificationParseResult.Matched).expense
        assertEquals(1800L, matched.amountMinor)
        assertEquals(CurrencyCode.CNY, matched.currency)
        assertEquals(PaymentChannel.WECHAT_PAY, matched.channel)
        assertEquals("霸王茶姬", matched.merchant)
        assertEquals(ExpenseCategory.DRINKS_SNACKS, matched.category)

        val normalChat = PaymentNotificationParser.parseNotification(
            packageName = "com.tencent.mm",
            title = "小明",
            body = "晚上吃拉面吗？大概1200日元",
            suicaAutoChargeOnly = true
        )
        assertTrue(normalChat is NotificationParseResult.Skipped)

        val incomingTransfer = PaymentNotificationParser.parseNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "微信支付收款到账50.00元",
            suicaAutoChargeOnly = true
        )
        assertTrue(incomingTransfer is NotificationParseResult.Matched)
        val incMatched = (incomingTransfer as NotificationParseResult.Matched).expense
        assertEquals(5000L, incMatched.amountMinor)
        assertEquals(CurrencyCode.CNY, incMatched.currency)
        assertEquals(com.lazyledger.app.data.model.TransactionType.INCOME, incMatched.type)
        assertEquals(ExpenseCategory.INCOME_REFUND, incMatched.category)

        // Real-device regression: stacked WeChat payment notification still captured cleanly
        val stackedPaid = PaymentNotificationParser.parseNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "[2条]微信支付: 已支付¥23.26",
            suicaAutoChargeOnly = true
        )
        assertTrue(stackedPaid is NotificationParseResult.Matched)
        assertEquals(2326L, (stackedPaid as NotificationParseResult.Matched).expense.amountMinor)

        // Real-device regression: WeChat discount-saved notice ("优惠已使用，本次节省¥10") MUST be skipped
        val discountSaved = PaymentNotificationParser.parseNotification(
            packageName = "com.tencent.mm",
            title = "微信支付",
            body = "[3条]微信支付: 优惠已使用，本次节省¥10",
            suicaAutoChargeOnly = true
        )
        assertTrue(discountSaved is NotificationParseResult.Skipped)
    }

    @Test
    fun alipay_capturesExpense_andIgnoresAntForest() {
        val payment = PaymentNotificationParser.parseNotification(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝通知",
            body = "你已向淘宝付款29.90元",
            suicaAutoChargeOnly = true
        )
        assertTrue(payment is NotificationParseResult.Matched)
        val matched = (payment as NotificationParseResult.Matched).expense
        assertEquals(2990L, matched.amountMinor)
        assertEquals(CurrencyCode.CNY, matched.currency)
        assertEquals(PaymentChannel.ALIPAY, matched.channel)
        assertEquals(ExpenseCategory.DAILY_SHOPPING, matched.category)

        val promo = PaymentNotificationParser.parseNotification(
            packageName = "com.eg.android.AlipayGphone",
            title = "蚂蚁森林",
            body = "你的能量球成熟了，快来收取",
            suicaAutoChargeOnly = true
        )
        assertTrue(promo is NotificationParseResult.Skipped)
    }

    @Test
    fun creditCard_handlesJapaneseAndChineseNotifications() {
        val smbc = PaymentNotificationParser.parseNotification(
            packageName = "com.smbc.card.vpass",
            title = "【三井住友カード】ご利用のお知らせ",
            body = "1,250円 一蘭渋谷店",
            suicaAutoChargeOnly = true
        )
        assertTrue(smbc is NotificationParseResult.Matched)
        val smbcMatched = (smbc as NotificationParseResult.Matched).expense
        assertEquals(1250L, smbcMatched.amountMinor)
        assertEquals(CurrencyCode.JPY, smbcMatched.currency)
        assertEquals(PaymentChannel.CREDIT_CARD, smbcMatched.channel)

        val cnBankSms = PaymentNotificationParser.parseNotification(
            packageName = "com.android.mms",
            title = "招商银行",
            body = "您尾号8848信用卡在星巴克消费人民币36.50元",
            suicaAutoChargeOnly = true,
            allowGenericFallback = true
        )
        assertTrue(cnBankSms is NotificationParseResult.Matched)
        val cnMatched = (cnBankSms as NotificationParseResult.Matched).expense
        assertEquals(3650L, cnMatched.amountMinor)
        assertEquals(CurrencyCode.CNY, cnMatched.currency)
        assertEquals(PaymentChannel.CREDIT_CARD, cnMatched.channel)
        assertEquals(ExpenseCategory.DRINKS_SNACKS, cnMatched.category)

        // Real-device screenshot regression: 掌上生活 + 招商银行 with decimal JPY ("480.00日元")
        val zhangshang = PaymentNotificationParser.parseNotification(
            packageName = "com.cmbchina.ccd.pluto.cmbActivity",
            title = "掌上生活",
            body = "您在PLAYSTATION STORE   TOKYO   JP有一笔480.00日元的网上交易已成功...",
            suicaAutoChargeOnly = true
        )
        assertTrue(zhangshang is NotificationParseResult.Matched)
        val zsMatched = (zhangshang as NotificationParseResult.Matched).expense
        assertEquals(480L, zsMatched.amountMinor)
        assertEquals(CurrencyCode.JPY, zsMatched.currency)
        assertEquals(PaymentChannel.CREDIT_CARD, zsMatched.channel)
        assertEquals("PLAYSTATION STORE TOKYO", zsMatched.merchant.take(23))
        assertEquals(ExpenseCategory.ENTERTAINMENT, zsMatched.category)

        val cmbBank = PaymentNotificationParser.parseNotification(
            packageName = "cmb.pb",
            title = "招商银行",
            body = "信用卡通知：您尾号8888的招行信用卡网上交易480.00日元。",
            suicaAutoChargeOnly = true
        )
        assertTrue(cmbBank is NotificationParseResult.Matched)
        val cmbMatched = (cmbBank as NotificationParseResult.Matched).expense
        assertEquals(480L, cmbMatched.amountMinor)
        assertEquals(CurrencyCode.JPY, cmbMatched.currency)
        assertEquals(PaymentChannel.CREDIT_CARD, cmbMatched.channel)

        // Real-device regression: CMB coupon expiry alert ("数币1元消费券") MUST be skipped
        val couponPromo = PaymentNotificationParser.parseNotification(
            packageName = "cmb.pb",
            title = "招商银行",
            body = "您的奖品“数币1元消费券”即将到期，请及时使用（如已使用或已过期，请忽略本次提醒）",
            suicaAutoChargeOnly = true
        )
        assertTrue(couponPromo is NotificationParseResult.Skipped)

        // Real-device regression: Wealth / fund auto-invest (定投计划) from CMB App & SMS MUST be skipped
        val cmbAutoInvestApp = PaymentNotificationParser.parseNotification(
            packageName = "cmb.pb",
            title = "招商银行",
            body = "您尾号6666的账户于2026年12月30日执行「某指数基金联接Y」的定投计划，扣款500.00元。",
            suicaAutoChargeOnly = true
        )
        assertTrue(cmbAutoInvestApp is NotificationParseResult.Skipped)

        val cmbAutoInvestSms = PaymentNotificationParser.parseNotification(
            packageName = "com.android.mms",
            title = "招商银行",
            body = "【招商银行】您尾号6666的账户于12月30日执行「某指数基金联接Y」的定投计划，扣款500.00元。",
            suicaAutoChargeOnly = true,
            allowGenericFallback = true
        )
        assertTrue(cmbAutoInvestSms is NotificationParseResult.Skipped)

        val alipayFund = PaymentNotificationParser.parseNotification(
            packageName = "com.eg.android.AlipayGphone",
            title = "支付宝",
            body = "你已成功申购易方达蓝筹精选基金1000.00元",
            suicaAutoChargeOnly = true
        )
        assertTrue(alipayFund is NotificationParseResult.Skipped)

        val jpNisa = PaymentNotificationParser.parseNotification(
            packageName = "com.smbc.card.vpass",
            title = "【三井住友カード】ご利用のお知らせ",
            body = "つみたて投資枠 50,000円 SBI証券",
            suicaAutoChargeOnly = true
        )
        assertTrue(jpNisa is NotificationParseResult.Skipped)
    }

    @Test
    fun suica_respectsAutoChargeOnlyPolicy() {
        val autoCharge = PaymentNotificationParser.parseNotification(
            packageName = "com.mobilesuica.msb.android",
            title = "モバイルSuica",
            body = "オートチャージ 3,000円 完了",
            suicaAutoChargeOnly = true
        )
        assertTrue(autoCharge is NotificationParseResult.Matched)
        assertEquals(3000L, (autoCharge as NotificationParseResult.Matched).expense.amountMinor)

        val tapSkipped = PaymentNotificationParser.parseNotification(
            packageName = "com.mobilesuica.msb.android",
            title = "モバイルSuica",
            body = "JR新宿駅 210円",
            suicaAutoChargeOnly = true
        )
        assertTrue(tapSkipped is NotificationParseResult.Skipped)

        val tapAllowed = PaymentNotificationParser.parseNotification(
            packageName = "com.mobilesuica.msb.android",
            title = "モバイルSuica",
            body = "JR新宿駅 210円",
            suicaAutoChargeOnly = false
        )
        assertTrue(tapAllowed is NotificationParseResult.Matched)
        assertEquals(210L, (tapAllowed as NotificationParseResult.Matched).expense.amountMinor)
    }
}
