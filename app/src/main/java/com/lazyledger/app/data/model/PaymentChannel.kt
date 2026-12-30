package com.lazyledger.app.data.model

import androidx.compose.ui.graphics.Color
import com.lazyledger.app.ui.theme.ClayBrown
import com.lazyledger.app.ui.theme.HoneyAccent
import com.lazyledger.app.ui.theme.IndigoAccent
import com.lazyledger.app.ui.theme.MatchaPrimary
import com.lazyledger.app.ui.theme.MatchaSoft
import com.lazyledger.app.ui.theme.PersimmonAccent

enum class PaymentChannel(
    val label: String,
    val defaultCurrency: CurrencyCode,
    val accentColor: Color
) {
    PAYPAY("PayPay", CurrencyCode.JPY, PersimmonAccent),
    WECHAT_PAY("微信支付", CurrencyCode.CNY, MatchaPrimary),
    ALIPAY("支付宝", CurrencyCode.CNY, IndigoAccent),
    CREDIT_CARD("信用卡", CurrencyCode.JPY, HoneyAccent),
    SUICA_PASMO("Suica / PASMO", CurrencyCode.JPY, MatchaSoft),
    CASH_MANUAL("手动录入", CurrencyCode.JPY, ClayBrown)
}
