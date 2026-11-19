package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentDao {

    @Query("SELECT * FROM payments WHERE isDeleted = 0 ORDER BY date DESC, id DESC")
    fun getAllPayments(): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE isDeleted = 0 ORDER BY date DESC, id DESC")
    suspend fun getActivePayments(): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE studentId = :studentId AND isDeleted = 0 ORDER BY date DESC, id DESC")
    fun getPaymentsByStudent(studentId: Long): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE studentId = :studentId AND isDeleted = 0 ORDER BY date DESC, id DESC")
    suspend fun getPaymentsByStudentOnce(studentId: Long): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PaymentEntity?

    @Query("SELECT * FROM payments WHERE refundOfId = :paymentId AND isDeleted = 0 ORDER BY date DESC")
    suspend fun getRefundsOf(paymentId: Long): List<PaymentEntity>

    /** Сумма занятий с учётом возвратов (возвраты отрицательные). */
    @Query("SELECT COALESCE(SUM(lessonsCount), 0) FROM payments WHERE studentId = :studentId AND isDeleted = 0")
    suspend fun totalPaidLessons(studentId: Long): Int

    @Query("SELECT COALESCE(SUM(amount), 0) FROM payments WHERE studentId = :studentId AND isDeleted = 0")
    suspend fun totalPaidAmount(studentId: Long): Double

    // === ПАГИНАЦИЯ ===

    @Query("SELECT * FROM payments WHERE isDeleted = 0 ORDER BY date DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun getPage(limit: Int, offset: Int): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE studentId = :studentId AND isDeleted = 0 ORDER BY date DESC, id DESC LIMIT :limit OFFSET :offset")
    suspend fun getPageByStudent(studentId: Long, limit: Int, offset: Int): List<PaymentEntity>

    @Query("SELECT COUNT(*) FROM payments WHERE isDeleted = 0")
    suspend fun countAll(): Int

    // === АГРЕГАТЫ ===

    @Query("SELECT COALESCE(SUM(amount), 0) FROM payments WHERE isDeleted = 0 AND date BETWEEN :from AND :to")
    suspend fun sumAmountInRange(from: String, to: String): Double

    @Query("SELECT COALESCE(SUM(amount), 0) FROM payments WHERE isDeleted = 0 AND studentId = :studentId AND date BETWEEN :from AND :to")
    suspend fun sumAmountInRangeByStudent(studentId: Long, from: String, to: String): Double

    @Query("SELECT * FROM payments WHERE isDeleted = 0 AND date BETWEEN :from AND :to ORDER BY date DESC")
    suspend fun getInRange(from: String, to: String): List<PaymentEntity>

    // === СРОК ДЕЙСТВИЯ ===

    @Query("SELECT * FROM payments WHERE isDeleted = 0 AND kind = 'PAYMENT' AND validUntil != '' ORDER BY validUntil ASC")
    suspend fun getWithExpiry(): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE isDeleted = 0 AND kind = 'PAYMENT' AND validUntil BETWEEN :from AND :to ORDER BY validUntil ASC")
    suspend fun getExpiringBetween(from: String, to: String): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE isDeleted = 0 AND kind = 'PAYMENT' AND validUntil != '' AND validUntil < :today AND expiredLessons = 0")
    suspend fun getExpiredUnprocessed(today: String): List<PaymentEntity>

    @Query("UPDATE payments SET expiredLessons = :count WHERE id = :id")
    suspend fun setExpiredLessons(id: Long, count: Int)

    @Query("UPDATE payments SET validUntil = :validUntil, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setValidUntil(id: Long, validUntil: String, updatedAt: String)

    // === ЗАПИСЬ ===

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(payment: PaymentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPayment(payment: PaymentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(payments: List<PaymentEntity>)

    @Update
    suspend fun update(payment: PaymentEntity)

    @Query("UPDATE payments SET isDeleted = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDeleted(id: Long, updatedAt: String)

    @Query("UPDATE payments SET isDeleted = 0, updatedAt = :updatedAt WHERE id = :id")
    suspend fun restore(id: Long, updatedAt: String)

    @Query("SELECT * FROM payments WHERE isDeleted = 1")
    suspend fun getDeletedPayments(): List<PaymentEntity>

    @Query("DELETE FROM payments WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM payments WHERE studentId = :studentId")
    suspend fun deleteByStudent(studentId: Long)

    @Query("DELETE FROM payments")
    suspend fun clearAll()

    @Query("SELECT * FROM payments ORDER BY date DESC, id DESC")
    suspend fun getAllOnce(): List<PaymentEntity>
}