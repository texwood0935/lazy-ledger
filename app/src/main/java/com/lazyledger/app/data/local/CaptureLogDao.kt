package com.lazyledger.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CaptureLogDao {
    @Query("SELECT * FROM capture_logs ORDER BY timestampEpochMs DESC LIMIT 40")
    fun observeRecent(): Flow<List<CaptureLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: CaptureLogEntity): Long

    @Query("DELETE FROM capture_logs WHERE id NOT IN (SELECT id FROM capture_logs ORDER BY timestampEpochMs DESC LIMIT 60)")
    suspend fun trimOldLogs()

    @Query("DELETE FROM capture_logs")
    suspend fun clearAll()
}
