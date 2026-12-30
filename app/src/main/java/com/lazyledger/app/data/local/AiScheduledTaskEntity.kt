package com.lazyledger.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.ScheduleFrequency

@Entity(tableName = "ai_scheduled_tasks")
data class AiScheduledTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val promptGoal: String,
    val frequency: ScheduleFrequency,
    val hour: Int,
    val minute: Int,
    val provider: AiProvider,
    val enabled: Boolean = true,
    val lastRunEpochMs: Long? = null,
    val lastSummary: String? = null
) {
    fun formattedSchedule(): String =
        "${frequency.label} %02d:%02d".format(hour, minute)
}
