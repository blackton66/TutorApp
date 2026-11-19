package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "payments",
    indices = [
        Index("studentId"),
        Index("date"),
        Index("isDeleted"),
        Index("refundOfId")
    ]
)
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val studentId: Long,
    /** положительная для платежа, отрицательная для возврата */
    val amount: Double,
    /** отрицательное для возврата */
    val lessonsCount: Int,
    val type: String = "CASH",
    val date: String,
    val comment: String = "",
    var updatedAt: String = "",
    val isDeleted: Boolean = false,
    /** PAYMENT | REFUND | ADJUSTMENT */
    val kind: String = "PAYMENT",
    val refundOfId: Long = 0,
    val reason: String = "",
    /** до какой даты действует абонемент (пусто = бессрочно) */
    val validUntil: String = "",
    /** сколько занятий сгорело по истечении срока */
    val expiredLessons: Int = 0
) {
    fun isRefund(): Boolean = kind == "REFUND" || amount < 0
    fun isAdjustment(): Boolean = kind == "ADJUSTMENT"

    fun isExpired(today: String): Boolean =
        validUntil.isNotBlank() && validUntil < today && !isRefund()
}