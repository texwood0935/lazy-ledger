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

    @Test
    fun sliceForSchedule_scopesDailyWeeklyMonthlyAndHandlesMidnightDoze() {
        val zone = ZoneId.of("Asia/Shanghai")
        fun txAt(id: Long, y: Int, m: Int, d: Int, h: Int, min: Int, sim: Boolean = false) = TransactionEntity(
            id = id,
            amountMinor = 1000L,
            currency = CurrencyCode.CNY,
            merchant = "商户$id",
            category = ExpenseCategory.DINING_CONVENIENCE,
            channel = PaymentChannel.WECHAT_PAY,
            timestampEpochMs = ZonedDateTime.of(y, m, d, h, min, 0, 0, zone).toInstant().toEpochMilli(),
            isSimulated = sim
        )

        val all = listOf(
            txAt(1L, 2026, 11, 20, 12, 0), // Nov 20
            txAt(2L, 2026, 12, 20, 12, 0), // Dec 20
            txAt(3L, 2026, 12, 28, 13, 21), // Dec 28
            txAt(4L, 2026, 12, 29, 11, 34), // Dec 29
            txAt(5L, 2026, 12, 30, 11, 33), // Dec 30
            txAt(6L, 2026, 12, 30, 20, 35), // Dec 30
            txAt(7L, 2026, 12, 30, 21, 0, sim = true) // Dec 30 simulated (must be excluded)
        )

        // 1. DAILY at 2026-12-30 22:00 -> ONLY Dec 30 real txs (5, 6)
        val eveningNow = ZonedDateTime.of(2026, 12, 30, 22, 0, 0, 0, zone).toInstant().toEpochMilli()
        val dailyEvening = LedgerContextBuilder.sliceForSchedule(all, ScheduleFrequency.DAILY, eveningNow, zone)
        assertEquals(listOf(5L, 6L), dailyEvening.transactions.map { it.id })
        assertTrue(dailyEvening.periodLabel.contains("2026-12-30"))

        // 2. DAILY triggered just past midnight at 2026-12-31 00:01 -> summarizes Dec 30 full day (5, 6), NOT Dec 28/29!
        val midnightNow = ZonedDateTime.of(2026, 12, 31, 0, 1, 0, 0, zone).toInstant().toEpochMilli()
        val dailyMidnight = LedgerContextBuilder.sliceForSchedule(all, ScheduleFrequency.DAILY, midnightNow, zone)
        assertEquals(listOf(5L, 6L), dailyMidnight.transactions.map { it.id })
        assertTrue(dailyMidnight.periodLabel.contains("2026-12-30"))

        // 3. WEEKLY_SUNDAY at 2026-12-30 20:00 -> Dec 24..30 (3, 4, 5, 6; excludes Dec 20 and Nov 20)
        val weekly = LedgerContextBuilder.sliceForSchedule(all, ScheduleFrequency.WEEKLY_SUNDAY, eveningNow, zone)
        assertEquals(listOf(3L, 4L, 5L, 6L), weekly.transactions.map { it.id })

        // 4. MONTHLY_FIRST on 2027-01-01 09:00 -> full Dec 2026 (2, 3, 4, 5, 6; excludes Nov 20)
        val janFirst = ZonedDateTime.of(2027, 1, 1, 9, 0, 0, 0, zone).toInstant().toEpochMilli()
        val monthly = LedgerContextBuilder.sliceForSchedule(all, ScheduleFrequency.MONTHLY_FIRST, janFirst, zone)
        assertEquals(listOf(2L, 3L, 4L, 5L, 6L), monthly.transactions.map { it.id })
        assertTrue(monthly.periodLabel.contains("2026年12月"))

        // 5. Chat question detector ("今天花了多少" -> Dec 30 only; "昨天" -> Dec 29 only)
        val qToday = LedgerContextBuilder.sliceForQuestion(all, "今天花了多少钱？", eveningNow, zone)
        assertEquals(listOf(5L, 6L), qToday?.transactions?.map { it.id })
        val qYesterday = LedgerContextBuilder.sliceForQuestion(all, "昨天外卖花了多少", eveningNow, zone)
        assertEquals(listOf(4L), qYesterday?.transactions?.map { it.id })
    }
}
