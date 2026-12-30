package com.lazyledger.app.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.lazyledger.app.LazyLedgerApplication
import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.remote.AiCallResult
import com.lazyledger.app.domain.LedgerContextBuilder
import com.lazyledger.app.domain.LocalInsightEngine
import com.lazyledger.app.service.ReportNotificationHelper
import kotlinx.coroutines.flow.first

class AiScheduledReportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong(AiReportScheduler.KEY_TASK_ID, -1L)
        if (taskId <= 0L) return Result.failure()

        val app = applicationContext as? LazyLedgerApplication ?: return Result.failure()
        val taskDao = app.database.aiScheduledTaskDao()
        val task = taskDao.getById(taskId) ?: return Result.success()
        if (!task.enabled) return Result.success()

        val prefs = app.preferencesRepository.preferencesFlow.first()
        val transactions = app.database.transactionDao().getConfirmedOnce()
        val secret = when (task.provider) {
            AiProvider.CLOUD_AGY, AiProvider.CLOUD_CODEX -> app.secretStore.getCloudBridgeToken()
            AiProvider.DEEPSEEK -> app.secretStore.getDeepSeekApiKey()
            AiProvider.GEMINI -> app.secretStore.getGeminiApiKey()
        }

        val summary = if (secret.isNotBlank()) {
            val contextSummary = LedgerContextBuilder.buildAnonymizedSummary(
                transactions = transactions,
                displayCurrency = prefs.displayCurrency,
                jpyToCnyRate = prefs.jpyToCnyRate
            )
            val fullPrompt = "$contextSummary\n\n【定时分析任务：${task.title}】\n${task.promptGoal}"
            when (
                val res = app.aiGatewayClient.ask(
                    provider = task.provider,
                    cloudBridgeUrl = prefs.cloudBridgeUrl,
                    secret = secret,
                    systemPrompt = LedgerContextBuilder.ADVISOR_SYSTEM_PROMPT,
                    userPrompt = fullPrompt
                )
            ) {
                is AiCallResult.Success -> res.text
                is AiCallResult.Error -> {
                    Log.w(TAG, "Scheduled AI call failed for task $taskId: ${res.message}")
                    if (runAttemptCount < 2) {
                        return Result.retry()
                    }
                    "【定时任务降级本地摘要】云端暂不可达（${res.message}）。\n" +
                        LocalInsightEngine.runScheduledTaskPreview(
                            taskTitle = task.title,
                            promptGoal = task.promptGoal,
                            transactions = transactions,
                            displayCurrency = prefs.displayCurrency,
                            jpyToCnyRate = prefs.jpyToCnyRate,
                            provider = task.provider
                        )
                }
            }
        } else {
            LocalInsightEngine.runScheduledTaskPreview(
                taskTitle = task.title,
                promptGoal = task.promptGoal,
                transactions = transactions,
                displayCurrency = prefs.displayCurrency,
                jpyToCnyRate = prefs.jpyToCnyRate,
                provider = task.provider
            )
        }

        taskDao.recordRun(task.id, System.currentTimeMillis(), summary)
        ReportNotificationHelper.showReportNotification(applicationContext, task, summary)

        // Re-schedule next occurrence cleanly
        AiReportScheduler.scheduleTask(applicationContext, task)
        return Result.success()
    }

    companion object {
        private const val TAG = "AiScheduledReportWorker"
    }
}
