package com.lazyledger.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AiScheduledTaskDao {
    @Query("SELECT * FROM ai_scheduled_tasks ORDER BY id ASC")
    fun observeAll(): Flow<List<AiScheduledTaskEntity>>

    @Query("SELECT * FROM ai_scheduled_tasks ORDER BY id ASC")
    suspend fun getAllOnce(): List<AiScheduledTaskEntity>

    @Query("SELECT * FROM ai_scheduled_tasks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): AiScheduledTaskEntity?

    @Query("SELECT COUNT(*) FROM ai_scheduled_tasks")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: AiScheduledTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<AiScheduledTaskEntity>)

    @Query("UPDATE ai_scheduled_tasks SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query(
        """
        UPDATE ai_scheduled_tasks
        SET title = :title,
            promptGoal = :promptGoal,
            frequency = :frequency,
            hour = :hour,
            minute = :minute,
            provider = :provider
        WHERE id = :id
        """
    )
    suspend fun updateDefinition(
        id: Long,
        title: String,
        promptGoal: String,
        frequency: com.lazyledger.app.data.model.ScheduleFrequency,
        hour: Int,
        minute: Int,
        provider: com.lazyledger.app.data.model.AiProvider
    )

    @Query("UPDATE ai_scheduled_tasks SET lastRunEpochMs = :runTimeMs, lastSummary = :summary WHERE id = :id")
    suspend fun recordRun(id: Long, runTimeMs: Long, summary: String)

    @Query("DELETE FROM ai_scheduled_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)
}
