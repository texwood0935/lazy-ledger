package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Generates Excel/WPS-friendly UTF-8 CSV (with BOM) preserving both original
 * currency amounts and converted display-currency totals.
 */
object CsvExporter {
    private const val UTF8_BOM = "\uFEFF"
    private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val fileDateFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun suggestedFileName(nowEpochMs: Long = System.currentTimeMillis(), zoneId: ZoneId = ZoneId.systemDefault()): String {
        val dateStr = fileDateFormatter.withZone(zoneId).format(Instant.ofEpochMilli(nowEpochMs))
        return "LazyLedger_$dateStr.csv"
    }

    fun buildCsv(
        transactions: List<TransactionEntity>,
        displayCurrency: CurrencyCode,
        jpyToCnyRate: Double,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val fmt = timestampFormatter.withZone(zoneId)
        val header = listOf(
            "时间",
            "类型",
            "商户",
            "分类",
            "支付渠道",
            "原币种",
            "原币金额",
            "折算币种",
            "折算金额",
            "备注"
        ).joinToString(",")

        val rows = transactions.map { tx ->
            val timeStr = fmt.format(Instant.ofEpochMilli(tx.timestampEpochMs))
            val origMajor = CurrencyConverter.minorToMajor(tx.amountMinor, tx.currency).toPlainString()
            val convertedMajor = CurrencyConverter.convertToMajor(
                amountMinor = tx.amountMinor,
                from = tx.currency,
                to = displayCurrency,
                jpyToCnyRate = jpyToCnyRate
            ).toPlainString()

            listOf(
                timeStr,
                tx.type.label,
                tx.merchant,
                tx.category.label,
                tx.channel.label,
                tx.currency.code,
                origMajor,
                displayCurrency.code,
                convertedMajor,
                tx.note
            ).joinToString(",", transform = ::escapeCsvField)
        }

        return UTF8_BOM + (listOf(header) + rows).joinToString("\r\n")
    }

    private fun escapeCsvField(value: String): String {
        val cleaned = value.replace("\r", " ").replace("\n", " ")
        return if (cleaned.contains(',') || cleaned.contains('"')) {
            "\"${cleaned.replace("\"", "\"\"")}\""
        } else {
            cleaned
        }
    }
}
