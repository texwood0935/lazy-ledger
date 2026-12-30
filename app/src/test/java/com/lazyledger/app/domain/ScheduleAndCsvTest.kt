package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.ScheduleFrequency
import com.lazyledger.app.worker.AiReportScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleAndCsvTest {

    @Test
    fun scheduler_computesExactNextDelayForDailyWeeklyMonthly() {
        val zone = ZoneId.of("Asia/Tokyo")
        // Monday 2026-12-28 10:00
        val mondayMorning = ZonedDateTime.of(2026, 12, 28, 10, 0, 0, 0, zone)

        // Daily 22:00 => same day +12h
        val dailySameDay = AiReportScheduler.computeInitialDelayMillis(ScheduleFrequency.DAILY, 22, 0, mondayMorning)
        assertEquals(12L * 3600_000L, dailySameDay)

        // Daily 08:00 => tomorrow 08:00 (+22h)
        val dailyNextDay = AiReportScheduler.computeInitialDelayMillis(ScheduleFrequency.DAILY, 8, 0, mondayMorning)
        assertEquals(22L * 3600_000L, dailyNextDay)

        // Weekly Sunday 20:00 from Monday 10:00 => 6 days + 10 hours
        val weekly = AiReportScheduler.computeInitialDelayMillis(ScheduleFrequency.WEEKLY_SUNDAY, 20, 0, mondayMorning)
        assertEquals((6L * 24L + 10L) * 3600_000L, weekly)

        // Monthly 1st 09:00 from Dec 28 10:00 => Jan 1 09:00 (3 days + 23 hours)
        val monthly = AiReportScheduler.computeInitialDelayMillis(ScheduleFrequency.MONTHLY_FIRST, 9, 0, mondayMorning)
        assertEquals((3L * 24L + 23L) * 3600_000L, monthly)
    }

    @Test
    fun csvExporter_includesUtf8BomAndEscapesCommasAndQuotes() {
        val txs = listOf(
            TransactionEntity(
                id = 1L,
                amountMinor = 680L,
                currency = CurrencyCode.JPY,
                merchant = "7-Eleven, \"Shinjuku\"",
                category = ExpenseCategory.DINING_CONVENIENCE,
                channel = PaymentChannel.PAYPAY,
                timestampEpochMs = 1_766_900_000_000L,
                note = "饭团, 茶"
            )
        )

        val csv = CsvExporter.buildCsv(
            transactions = txs,
            displayCurrency = CurrencyCode.CNY,
            jpyToCnyRate = 0.0475,
            zoneId = ZoneId.of("Asia/Tokyo")
        )

        assertTrue(csv.startsWith("\uFEFF时间,类型,商户,分类,支付渠道,原币种,原币金额,折算币种,折算金额,备注"))
        assertTrue(csv.contains(",支出,\"7-Eleven, \"\"Shinjuku\"\"\""))
        assertTrue(csv.contains("JPY,680,CNY,32.30,\"饭团, 茶\""))
    }

    @Test
    fun markdownSanitizer_stripsRawFormattingForNotifications() {
        val raw = "今日净支出 **CN¥44.11**\n- **零碎消费**：2笔\n### 提醒"
        val clean = com.lazyledger.app.ui.components.MarkdownSanitizer.toPlainText(raw)
        assertEquals("今日净支出 CN¥44.11\n• 零碎消费：2笔\n提醒", clean)
    }
}
