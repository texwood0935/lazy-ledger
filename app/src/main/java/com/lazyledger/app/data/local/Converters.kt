package com.lazyledger.app.data.local

import androidx.room.TypeConverter
import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.CaptureStatus
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.ScheduleFrequency
import com.lazyledger.app.data.model.TransactionType

class Converters {
    @TypeConverter
    fun fromCurrency(value: CurrencyCode): String = value.name

    @TypeConverter
    fun toCurrency(value: String): CurrencyCode = CurrencyCode.valueOf(value)

    @TypeConverter
    fun fromCategory(value: ExpenseCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): ExpenseCategory = ExpenseCategory.valueOf(value)

    @TypeConverter
    fun fromChannel(value: PaymentChannel?): String? = value?.name

    @TypeConverter
    fun toChannel(value: String?): PaymentChannel? = value?.let { PaymentChannel.valueOf(it) }

    @TypeConverter
    fun fromCaptureStatus(value: CaptureStatus): String = value.name

    @TypeConverter
    fun toCaptureStatus(value: String): CaptureStatus = CaptureStatus.valueOf(value)

    @TypeConverter
    fun fromAiProvider(value: AiProvider): String = value.name

    @TypeConverter
    fun toAiProvider(value: String): AiProvider = AiProvider.valueOf(value)

    @TypeConverter
    fun fromScheduleFrequency(value: ScheduleFrequency): String = value.name

    @TypeConverter
    fun toScheduleFrequency(value: String): ScheduleFrequency = ScheduleFrequency.valueOf(value)

    @TypeConverter
    fun fromCaptureLogOutcome(value: CaptureLogOutcome): String = value.name

    @TypeConverter
    fun toCaptureLogOutcome(value: String): CaptureLogOutcome = CaptureLogOutcome.valueOf(value)

    @TypeConverter
    fun fromTransactionType(value: TransactionType): String = value.name

    @TypeConverter
    fun toTransactionType(value: String): TransactionType =
        runCatching { TransactionType.valueOf(value) }.getOrDefault(TransactionType.EXPENSE)
}
