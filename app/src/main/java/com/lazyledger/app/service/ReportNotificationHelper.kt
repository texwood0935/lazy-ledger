package com.lazyledger.app.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lazyledger.app.MainActivity
import com.lazyledger.app.R
import com.lazyledger.app.data.local.AiScheduledTaskEntity
import com.lazyledger.app.ui.components.MarkdownSanitizer

object ReportNotificationHelper {
    const val CHANNEL_ID = "lazyledger_ai_reports"
    const val EXTRA_OPEN_TASK_ID = "extra_open_ai_report_task_id"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "AI 定时消费报告",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "接收懒账本每日/每周/每月定时 AI 消费分析摘要，点击直达报告详情"
        }
        manager.createNotificationChannel(channel)
    }

    fun hasPostNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun showReportNotification(
        context: Context,
        task: AiScheduledTaskEntity,
        summary: String
    ): Boolean {
        ensureChannel(context)
        if (!hasPostNotificationPermission(context)) return false

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TASK_ID, task.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            task.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cleanSummary = MarkdownSanitizer.toPlainText(summary)
        val previewLine = cleanSummary.replace("\n", " ").take(90)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("懒账本 · ${task.title}")
            .setContentText(previewLine)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(cleanSummary)
                    .setSummaryText("${task.provider.displayName} · 点击查看完整报告")
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return runCatching {
            NotificationManagerCompat.from(context).notify(
                NOTIFICATION_ID_BASE + task.id.toInt(),
                notification
            )
            true
        }.getOrDefault(false)
    }

    private const val NOTIFICATION_ID_BASE = 4100
}
