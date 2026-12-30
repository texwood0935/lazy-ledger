package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat

object CurrencyConverter {
    private val jpyFormat = DecimalFormat("#,##0")
    private val cnyFormat = DecimalFormat("#,##0.00")

    fun minorToMajor(amountMinor: Long, currency: CurrencyCode): BigDecimal =
        BigDecimal.valueOf(amountMinor)
            .divide(BigDecimal.valueOf(currency.minorScale), currency.fractionDigits, RoundingMode.HALF_UP)

    fun majorToMinor(amountMajor: BigDecimal, currency: CurrencyCode): Long =
        amountMajor.multiply(BigDecimal.valueOf(currency.minorScale))
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()

    fun convertToMajor(
        amountMinor: Long,
        from: CurrencyCode,
        to: CurrencyCode,
        jpyToCnyRate: Double
    ): BigDecimal {
        val major = minorToMajor(amountMinor, from)
        if (from == to) return major
        val rate = BigDecimal.valueOf(jpyToCnyRate.coerceAtLeast(0.0001))
        return when {
            from == CurrencyCode.JPY && to == CurrencyCode.CNY ->
                major.multiply(rate).setScale(2, RoundingMode.HALF_UP)
            from == CurrencyCode.CNY && to == CurrencyCode.JPY ->
                major.divide(rate, 0, RoundingMode.HALF_UP)
            else -> major
        }
    }

    fun formatOriginal(amountMinor: Long, currency: CurrencyCode): String {
        val major = minorToMajor(amountMinor, currency)
        return formatMajor(major, currency)
    }

    fun formatMajor(amountMajor: BigDecimal, currency: CurrencyCode): String = when (currency) {
        CurrencyCode.JPY -> "${currency.shortSymbol}${jpyFormat.format(amountMajor.setScale(0, RoundingMode.HALF_UP))}"
        CurrencyCode.CNY -> "${currency.shortSymbol}${cnyFormat.format(amountMajor.setScale(2, RoundingMode.HALF_UP))}"
    }

    /** Threshold for "small fragmented expense": <= 1000 JPY equivalent */
    fun isSmallTicket(amountMinor: Long, currency: CurrencyCode, jpyToCnyRate: Double): Boolean {
        val jpyEquivalent = convertToMajor(amountMinor, currency, CurrencyCode.JPY, jpyToCnyRate)
        return jpyEquivalent <= BigDecimal.valueOf(1000L)
    }
}
