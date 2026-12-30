package com.lazyledger.app.data.local

import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.ScheduleFrequency
import kotlinx.coroutines.flow.first

/**
 * Production initializer:
 * - Does NOT seed fake demo transactions (ledger starts genuinely empty).
 * - Cleans up legacy Phase-1 demo transactions once when upgrading to v1.0.1.
 * - Seeds only the two default AI scheduled task templates if none exist yet.
 */
object SampleDataSeeder {

    private val legacyDemoMerchants = listOf(
        "セブン-イレブン 新宿西口",
        "Vpass · PAYPAY*SEVEN-ELEVEN",
        "LAWSON MACHI café",
        "霸王茶姬",
        "Mobile Suica オートチャージ",
        "一蘭 渋谷店",
        "淘宝 · 手机数据线",
        "FamilyMart",
        "Spotify Japan",
        "美团外卖 · 轻食沙拉",
        "無印良品 MUJI"
    )

    suspend fun seedIfNeeded(
        db: LazyLedgerDatabase,
        prefsRepo: UserPreferencesRepository
    ) {
        val txDao = db.transactionDao()
        val taskDao = db.aiScheduledTaskDao()

        // One-time cleanup of old Phase-1 demo records on upgrade to v1.0.1
        if (!prefsRepo.isDemoDataCleanedV101.first()) {
            txDao.deleteByMerchants(legacyDemoMerchants)
            prefsRepo.markDemoDataCleanedV101()
        }

        val alreadySeeded = prefsRepo.isSeedInitialized.first()
        if (!alreadySeeded && taskDao.countAll() == 0) {
            taskDao.insertAll(
                listOf(
                    AiScheduledTaskEntity(
                        title = "每日开销小结",
                        promptGoal = "汇总今日零碎消费、便利店与饮品占比，并用一句话给出明日轻预算提醒。",
                        frequency = ScheduleFrequency.DAILY,
                        hour = 22,
                        minute = 0,
                        provider = AiProvider.CLOUD_AGY,
                        enabled = true
                    ),
                    AiScheduledTaskEntity(
                        title = "周日消费周报",
                        promptGoal = "对比 JPY / CNY 双币支出结构，揪出高频小额“刺客”消费并给出 3 条可执行省钱建议。",
                        frequency = ScheduleFrequency.WEEKLY_SUNDAY,
                        hour = 20,
                        minute = 0,
                        provider = AiProvider.CLOUD_AGY,
                        enabled = true
                    )
                )
            )
        }

        if (!alreadySeeded) {
            prefsRepo.markSeedInitialized()
        }
    }
}
