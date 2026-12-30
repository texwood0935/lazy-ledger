package com.lazyledger.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.lazyledger.app.data.model.CaptureStatus
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.TransactionType
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE status = 'CONFIRMED' ORDER BY timestampEpochMs DESC")
    fun observeConfirmed(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE status = 'CONFIRMED' ORDER BY timestampEpochMs DESC")
    suspend fun getConfirmedOnce(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE status = 'SUSPECTED_DUPLICATE' ORDER BY timestampEpochMs DESC")
    fun observeSuspectedDuplicates(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions ORDER BY timestampEpochMs DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT COUNT(*) FROM transactions")
    suspend fun countAll(): Int

    @Query(
        """
        SELECT * FROM transactions
        WHERE status = 'CONFIRMED'
          AND currency = :currency
          AND amountMinor = :amountMinor
          AND ABS(timestampEpochMs - :timestampEpochMs) <= :windowMs
        ORDER BY timestampEpochMs DESC
        LIMIT 1
        """
    )
    suspend fun findPotentialDuplicate(
        currency: CurrencyCode,
        amountMinor: Long,
        timestampEpochMs: Long,
        windowMs: Long
    ): TransactionEntity?

    @Query(
        """
        SELECT * FROM transactions
        WHERE status = 'CONFIRMED'
          AND timestampEpochMs BETWEEN :minTimestampMs AND :maxTimestampMs
        ORDER BY timestampEpochMs DESC
        """
    )
    suspend fun findConfirmedInTimeWindow(
        minTimestampMs: Long,
        maxTimestampMs: Long
    ): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<TransactionEntity>)

    @Query("UPDATE transactions SET category = :category, type = :type WHERE id = :id")
    suspend fun updateCategoryAndType(id: Long, category: ExpenseCategory, type: TransactionType)

    @Query("UPDATE transactions SET merchant = :merchant, category = :category, note = :note WHERE id = :id")
    suspend fun enrichMerchantAndCategory(id: Long, merchant: String, category: ExpenseCategory, note: String)

    @Query("UPDATE transactions SET status = :status, duplicateOfId = NULL WHERE id = :id")
    suspend fun updateStatus(id: Long, status: CaptureStatus)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transactions WHERE merchant IN (:merchants)")
    suspend fun deleteByMerchants(merchants: List<String>)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()

    @Query("DELETE FROM transactions WHERE isSimulated = 1")
    suspend fun deleteSimulatedOnly()
}
