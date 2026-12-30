package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class DomainLogicTest {

    @Test
    fun currencyConverter_convertsExactMinorUnits() {
        val cnyFromJpy = CurrencyConverter.convertToMajor(
            amountMinor = 1000L,
            from = CurrencyCode.JPY,
            to = CurrencyCode.CNY,
            jpyToCnyRate = 0.0475
        )
        assertEquals(BigDecimal("47.50"), cnyFromJpy)

        val jpyFromCny = CurrencyConverter.convertToMajor(
            amountMinor = 4750L, // CN¥47.50
            from = CurrencyCode.CNY,
            to = CurrencyCode.JPY,
            jpyToCnyRate = 0.0475
        )
        assertEquals(BigDecimal("1000"), jpyFromCny)
    }

    @Test
    fun quickEntryParser_parsesJapaneseAndChineseInputs() {
        val jpy = QuickEntryParser.parse("便利店饭团 380日元")
        assertNotNull(jpy)
        assertEquals(380L, jpy!!.amountMinor)
        assertEquals(CurrencyCode.JPY, jpy.currency)
        assertEquals(ExpenseCategory.DINING_CONVENIENCE, jpy.category)

        val cny = QuickEntryParser.parse("奶茶 16.5元")
        assertNotNull(cny)
        assertEquals(1650L, cny!!.amountMinor)
        assertEquals(CurrencyCode.CNY, cny.currency)
        assertEquals(ExpenseCategory.DRINKS_SNACKS, cny.category)

        val paypay = QuickEntryParser.parse("PayPayでローソンに420円支払いました")
        assertNotNull(paypay)
        assertEquals(PaymentChannel.PAYPAY, paypay!!.channel)
        assertEquals(420L, paypay.amountMinor)
        assertEquals(CurrencyCode.JPY, paypay.currency)
    }

    @Test
    fun quickEntryParser_distinguishesSuicaAutoChargeFromTap() {
        val autoCharge = QuickEntryParser.parse("モバイルSuica オートチャージ 3,000円 完了")
        assertNotNull(autoCharge)
        assertEquals(PaymentChannel.SUICA_PASMO, autoCharge!!.channel)
        assertFalse(autoCharge.isSuicaTapNotAutoCharge)

        val gateTap = QuickEntryParser.parse("モバイルSuica JR新宿駅 210円")
        assertNotNull(gateTap)
        assertEquals(PaymentChannel.SUICA_PASMO, gateTap!!.channel)
        assertTrue(gateTap.isSuicaTapNotAutoCharge)
    }
}
