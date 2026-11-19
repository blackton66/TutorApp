package com.example.tutorapp

import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BalanceCalculator {

    data class Balance(
        val paidLessons: Int,
        val conductedLessons: Int,
        val pricePerLesson: Double,
        val expiredLessons: Int = 0,
        val refundedLessons: Int = 0
    ) {
        val remainingLessons: Int get() = paidLessons - conductedLessons
        val moneyBalance: Double get() = remainingLessons * pricePerLesson
        val debtLessons: Int get() = (conductedLessons - paidLessons).coerceAtLeast(0)
    }

    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    suspend fun forStudent(db: AppDatabase, student: StudentEntity): Balance {
        // SUM учитывает возвраты (отрицательные lessonsCount)
        val paid = db.paymentDao().totalPaidLessons(student.id)
        val conducted = db.lessonDao().countConducted(student.id)
        val payments = db.paymentDao().getPaymentsByStudentOnce(student.id)
        val expired = payments.sumOf { it.expiredLessons }
        val refunded = payments.filter { it.isRefund() }.sumOf { -it.lessonsCount }
        return Balance(paid, conducted, student.pricePerLesson, expired, refunded)
    }

    suspend fun recalculate(db: AppDatabase, student: StudentEntity): Balance {
        val b = forStudent(db, student)
        if (student.totalLessonsPaid != b.paidLessons ||
            student.totalLessonsSpent != b.conductedLessons
        ) {
            db.studentDao().updateStudent(
                student.copy(
                    totalLessonsPaid = b.paidLessons,
                    totalLessonsSpent = b.conductedLessons
                )
            )
        }
        return b
    }

    suspend fun recalculateAll(db: AppDatabase) {
        db.studentDao().getAllStudents().first()
            .filter { !it.isDeleted }
            .forEach { recalculate(db, it) }
    }

    suspend fun unfreezeExpired(db: AppDatabase) {
        val t = today()
        db.studentDao().getAllStudents().first()
            .filter { !it.isDeleted && it.frozenUntil.isNotBlank() && it.frozenUntil < t }
            .forEach { db.studentDao().updateStudent(it.copy(frozenUntil = "")) }
    }

    /**
     * Обработка истёкших абонементов.
     * Вызывается воркером; сжигает неиспользованные занятия, если включено.
     */
    suspend fun processExpiredSubscriptions(db: AppDatabase, context: android.content.Context): Int {
        if (!AppSettings.expiryEnabled(context)) return 0
        val today = today()
        val expired = db.paymentDao().getExpiredUnprocessed(today)
        var burned = 0

        expired.forEach { p ->
            val refunds = db.paymentDao().getRefundsOf(p.id).sumOf { -it.lessonsCount }
            val available = p.lessonsCount - refunds
            if (available <= 0) {
                db.paymentDao().setExpiredLessons(p.id, 0)
                return@forEach
            }
            // сколько занятий ученик реально успел провести после этого платежа
            val student = db.studentDao().getStudentById(p.studentId) ?: return@forEach
            val usedFromThis = minOf(available, maxOf(0, student.totalLessonsSpent))
            val unused = available - usedFromThis

            if (unused > 0 && AppSettings.burnExpired(context)) {
                // записываем корректировку «сгорело»
                db.paymentDao().insert(
                    PaymentEntity(
                        studentId = p.studentId,
                        amount = 0.0,
                        lessonsCount = -unused,
                        type = p.type,
                        date = p.validUntil,
                        kind = "ADJUSTMENT",
                        refundOfId = p.id,
                        reason = "Абонемент истёк ${UiKit.humanDate(p.validUntil)}",
                        updatedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(Date())
                    )
                )
                burned += unused
            }
            db.paymentDao().setExpiredLessons(p.id, unused)
        }

        if (burned > 0) recalculateAll(db)
        return burned
    }
}