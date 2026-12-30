package com.lazyledger.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.lazyledger.app.data.local.AiScheduledTaskEntity
import com.lazyledger.app.data.model.ScheduleFrequency
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * Schedules self-rescheduling WorkManager jobs for Daily, Weekly Sunday, and Monthly 1st AI reports.
 */
object AiReportScheduler {
    const val KEY_TASK_ID = "ai_task_id"

    fun uniqueWorkName(taskId: Long): String = "lazyledger_ai_report_task_$taskId"

    fun computeInitialDelayMillis(
        frequency: ScheduleFrequency,
        hour: Int,
        minute: Int,
        now: ZonedDateTime = ZonedDateTime.now()
    ): Long {
        val safeHour = hour.coerceIn(0, 23)
        val safeMinute = minute.coerceIn(0, 59)
        val minTrigger = now.plusSeconds(30)

        val nextTrigger = when (frequency) {
            ScheduleFrequency.DAILY -> {
                val todayTarget = now.withHour(safeHour).withMinute(safeMinute).withSecond(0).withNano(0)
                if (todayTarget.isAfter(minTrigger)) todayTarget else todayTarget.plusDays(1)
            }

            ScheduleFrequency.WEEKLY_SUNDAY -> {
                val candidate = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
                    .withHour(safeHour).withMinute(safeMinute).withSecond(0).withNano(0)
                if (candidate.isAfter(minTrigger)) candidate else candidate.plusWeeks(1)
            }

            ScheduleFrequency.MONTHLY_FIRST -> {
                val thisMonthFirst = now.withDayOfMonth(1)
                    .withHour(safeHour).withMinute(safeMinute).withSecond(0).withNano(0)
                if (thisMonthFirst.isAfter(minTrigger)) {
                    thisMonthFirst
                } else {
                    thisMonthFirst.plusMonths(1)
                }
            }
        }

        return Duration.between(now, nextTrigger).toMillis().coerceAtLeast(30_000L)
    }

    fun scheduleTask(context: Context, task: AiScheduledTaskEntity) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!task.enabled) {
            wm.cancelUniqueWork(uniqueWorkName(task.id))
            return
        }

        val delayMs = computeInitialDelayMillis(task.frequency, task.hour, task.minute)
        val input = Data.Builder()
            .putLong(KEY_TASK_ID, task.id)
            .build()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<AiScheduledReportWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(input)
            .setConstraints(constraints)
            .addTag("lazyledger_ai_report")
            .build()

        wm.enqueueUniqueWork(
            uniqueWorkName(task.id),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelTask(context: Context, taskId: Long) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(uniqueWorkName(taskId))
    }

    fun syncAll(context: Context, tasks: List<AiScheduledTaskEntity>) {
        tasks.forEach { task -> scheduleTask(context, task) }
    }
}
