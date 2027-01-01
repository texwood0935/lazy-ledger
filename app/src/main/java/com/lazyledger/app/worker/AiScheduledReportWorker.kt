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
        val nowMs = System.currentTimeMillis()
        val allConfirmed = app.database.transactionDao().getConfirmedOnce()
        val slice = LedgerContextBuilder.sliceForSchedule(
            allTransactions = allConfirmed,
            frequency = task.frequency,
            nowEpochMs = nowMs
        )
        val scopedTransactions = slice.transactions
        val secret = when (task.provider) {
            AiProvider.CLOUD_AGY, AiProvider.CLOUD_CODEX -> app.secretStore.getCloudBridgeToken()
            AiProvider.DEEPSEEK -> app.secretStore.getDeepSeekApiKey()
            AiProvider.GEMINI -> app.secretStore.getGeminiApiKey()
        }

        val summary = if (scopedTransactions.isEmpty()) {
            "**统计区间：${slice.periodLabel}**\n\n该区间内暂无已确认收支记录（零消费），稳稳守住了钱包，继续保持轻松节奏！"
        } else if (secret.isNotBlank()) {
            val contextSummary = LedgerContextBuilder.buildAnonymizedSummary(
                transactions = scopedTransactions,
                displayCurrency = prefs.displayCurrency,
                jpyToCnyRate = prefs.jpyToCnyRate,
                periodLabel = slice.periodLabel,
                nowEpochMs = nowMs
            )
            val fullPrompt = "$contextSummary\n\n【定时分析任务：${task.title}】\n请严格只针对「${slice.periodLabel}」区间内的账单进行分析：${task.promptGoal}"
            when (
                val res = app.aiGatewayClient.ask(
                    provider = task.provider,
                    cloudBridgeUrl = prefs.cloudBridgeUrl,
                    secret = secret,
                    systemPrompt = LedgerContextBuilder.ADVISOR_SYSTEM_PROMPT,
                    userPrompt = fullPrompt
                )
            ) {
                is AiCallResult.Success -> "**统计区间：${slice.periodLabel}（共 ${scopedTransactions.size} 笔）**\n\n${res.text}"
                is AiCallResult.Error -> {
                    Log.w(TAG, "Scheduled AI call failed for task $taskId: ${res.message}")
                    if (runAttemptCount < 2) {
                        return Result.retry()
                    }
                    "【定时任务降级本地摘要 · ${slice.periodLabel}】云端暂不可达（${res.message}）。\n" +
                        LocalInsightEngine.runScheduledTaskPreview(
                            taskTitle = task.title,
                            promptGoal = task.promptGoal,
                            transactions = scopedTransactions,
                            displayCurrency = prefs.displayCurrency,
                            jpyToCnyRate = prefs.jpyToCnyRate,
                            provider = task.provider
                        )
                }
            }
        } else {
            "【统计区间：${slice.periodLabel}】\n" +
                LocalInsightEngine.runScheduledTaskPreview(
                    taskTitle = task.title,
                    promptGoal = task.promptGoal,
                    transactions = scopedTransactions,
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
