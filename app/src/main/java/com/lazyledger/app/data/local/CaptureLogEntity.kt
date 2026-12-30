package com.lazyledger.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.lazyledger.app.data.model.PaymentChannel

enum class CaptureLogOutcome(val label: String) {
    CAPTURED("已自动入账"),
    AUTO_DEDUPLICATED("已自动去重"),
    SUSPECTED_DUPLICATE("疑似重复拦截"),
    SKIPPED("已过滤跳过")
}

@Entity(tableName = "capture_logs")
data class CaptureLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long,
    val sourcePackage: String,
    val rawText: String,
    val channel: PaymentChannel?,
    val outcome: CaptureLogOutcome,
    val detail: String
)
