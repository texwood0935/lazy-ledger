package com.lazyledger.app

import android.app.Application
import com.lazyledger.app.data.local.LazyLedgerDatabase
import com.lazyledger.app.data.local.SampleDataSeeder
import com.lazyledger.app.data.local.SecretStore
import com.lazyledger.app.data.local.UserPreferencesRepository
import com.lazyledger.app.data.remote.AiGatewayClient
import com.lazyledger.app.data.remote.ExchangeRateClient
import com.lazyledger.app.domain.TransactionIngestionCoordinator
import com.lazyledger.app.service.ReportNotificationHelper
import com.lazyledger.app.worker.AiReportScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class LazyLedgerApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: LazyLedgerDatabase by lazy {
        LazyLedgerDatabase.getInstance(this)
    }

    val preferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(this)
    }

    val secretStore: SecretStore by lazy {
        SecretStore(this)
    }

    val aiGatewayClient: AiGatewayClient by lazy {
        AiGatewayClient()
    }

    val exchangeRateClient: ExchangeRateClient by lazy {
        ExchangeRateClient()
    }

    val ingestionCoordinator: TransactionIngestionCoordinator by lazy {
        TransactionIngestionCoordinator(
            transactionDao = database.transactionDao(),
            captureLogDao = database.captureLogDao(),
            prefsRepo = preferencesRepository
        )
    }

    override fun onCreate() {
        super.onCreate()
        ReportNotificationHelper.ensureChannel(this)
        applicationScope.launch {
            SampleDataSeeder.seedIfNeeded(database, preferencesRepository)
            val tasks = database.aiScheduledTaskDao().getAllOnce()
            AiReportScheduler.syncAll(this@LazyLedgerApplication, tasks)

            // Auto-refresh live JPY->CNY exchange rate if never fetched or older than 6 hours
            val prefs = preferencesRepository.preferencesFlow.first()
            val stale = (System.currentTimeMillis() - prefs.rateUpdatedEpochMs) > SIX_HOURS_MS
            if (prefs.rateSource != "手动设置" && stale) {
                exchangeRateClient.fetchLatestJpyToCny(prefs.cloudBridgeUrl).onSuccess { live ->
                    preferencesRepository.setJpyToCnyRate(
                        rate = live.jpyToCny,
                        source = live.source,
                        updatedAtMs = live.fetchedAtEpochMs
                    )
                }
            }
        }
    }

    companion object {
        private const val SIX_HOURS_MS = 6L * 3_600_000L
    }
}
