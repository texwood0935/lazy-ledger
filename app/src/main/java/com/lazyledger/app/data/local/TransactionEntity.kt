package com.lazyledger.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.lazyledger.app.data.model.CaptureStatus
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.TransactionType

@Entity(tableName = "transactions")
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /**
     * Minor units in original currency:
     * - JPY: 1 yen = 1L (e.g. 380L => ¥380)
     * - CNY: 1 fen = 1L (e.g. 1650L => CN¥16.50)
     */
    val amountMinor: Long,
    val currency: CurrencyCode,
    val merchant: String,
    val category: ExpenseCategory,
    val channel: PaymentChannel,
    val timestampEpochMs: Long,
    val note: String = "",
    val rawNotificationText: String? = null,
    val sourcePackage: String? = null,
    val status: CaptureStatus = CaptureStatus.CONFIRMED,
    val duplicateOfId: Long? = null,
    val isSimulated: Boolean = false,
    val type: TransactionType = TransactionType.EXPENSE
)
