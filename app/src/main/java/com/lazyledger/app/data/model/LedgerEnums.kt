package com.lazyledger.app.data.model

enum class TransactionType(val label: String) {
    EXPENSE("支出"),
    INCOME("收款/回款")
}

enum class CaptureStatus {
    CONFIRMED,
    SUSPECTED_DUPLICATE,
    IGNORED
}

enum class AiProvider(
    val displayName: String,
    val shortBadge: String,
    val defaultModel: String,
    val endpointHint: String,
    val usesCloudBridge: Boolean
) {
    CLOUD_AGY(
        displayName = "云端 agy",
        shortBadge = "自建云端 · agy",
        defaultModel = "自建 agy 桥接",
        endpointHint = "自建云端桥接 (agy)",
        usesCloudBridge = true
    ),
    CLOUD_CODEX(
        displayName = "云端 codex",
        shortBadge = "自建云端 · codex",
        defaultModel = "自建 codex 桥接",
        endpointHint = "自建云端桥接 (codex)",
        usesCloudBridge = true
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        shortBadge = "DeepSeek API",
        defaultModel = "deepseek-chat",
        endpointHint = "api.deepseek.com (BYOK)",
        usesCloudBridge = false
    ),
    GEMINI(
        displayName = "Gemini",
        shortBadge = "Gemini API",
        defaultModel = "gemini-2.5-flash",
        endpointHint = "generativelanguage.googleapis.com (BYOK)",
        usesCloudBridge = false
    )
}

enum class ScheduleFrequency(val label: String) {
    DAILY("每天"),
    WEEKLY_SUNDAY("每周日"),
    MONTHLY_FIRST("每月1日")
}
