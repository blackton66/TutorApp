package com.example.tutorapp

import android.content.Context

/**
 * Пересчёт балансов учеников.
 * Основной баланс — денежный (внесено − стоимость проведённых).
 * Урочный баланс оставлен справочно для абонементов/пакетов.
 */
object BalanceCalculator {

    data class Balance(
        val paidLessons: Int,
        val conductedLessons: Int,
        val expiredLessons: Int,
        val remainingLessons: Int,
        val debtLessons: Int,
        val moneyPaid: Double,
        val moneyEarned: Double,
        val moneyBalance: Double,
        val debtMoney: Double
    )

    private suspend fun compute(db: AppDatabase, student: StudentEntity): Balance {
        val payments = db.paymentDao().getPaymentsByStudentOnce(student.id).filter { !it.isDeleted }
        val moneyPaid = payments.sumOf { it.amount }
        val paid = payments.sumOf { it.lessonsCount }
        val expired = payments.sumOf { it.expiredLessons }

        // тарифицируемость проверяем ПЕРСОНАЛЬНО: в группе один мог пропустить
        // по уважительной причине, а остальные занимались
        val conductedList = db.lessonDao().getLessonsByStudent(student.id)
            .filter { !it.isDeleted && student.id in it.getStudentIdList() }
            .filter { MissReasons.isBillableFor(it, student.id) }
        val conducted = conductedList.size
        // В группе списываем ЛИЧНУЮ ставку ученика, а не итог всего занятия.
        val moneyEarned = conductedList.sumOf { PriceManager.lessonPriceForStudent(db, it, student.id) }

        val remaining = paid - expired - conducted
        val moneyBalance = moneyPaid - moneyEarned
        return Balance(
            paidLessons = paid - expired,
            conductedLessons = conducted,
            expiredLessons = expired,
            remainingLessons = remaining,
            debtLessons = if (remaining < 0) -remaining else 0,
            moneyPaid = moneyPaid,
            moneyEarned = moneyEarned,
            moneyBalance = moneyBalance,
            debtMoney = if (moneyBalance < 0) -moneyBalance else 0.0
        )
    }

    suspend fun forStudent(db: AppDatabase, student: StudentEntity): Balance = compute(db, student)

    suspend fun recalculate(db: AppDatabase, student: StudentEntity): Balance {
        val b = compute(db, student)
        val newPaid = b.paidLessons
        val newSpent = b.conductedLessons
        if (student.totalLessonsPaid != newPaid || student.totalLessonsSpent != newSpent) {
            val updated = student.copy(
                totalLessonsPaid = newPaid,
                totalLessonsSpent = newSpent,
                updatedAt = SyncQueueManager.nowIso()
            )
            db.studentDao().updateStudent(updated)
            SyncQueueManager.enqueueStudent(db, updated)
        }
        return b
    }

    suspend fun recalculateAll(db: AppDatabase) {
        db.studentDao().getAllStudentsOnce()
            .filter { !it.isDeleted }
            .forEach { recalculate(db, it) }
    }

    suspend fun unfreezeExpired(db: AppDatabase) {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        db.studentDao().getAllStudentsOnce()
            .filter { !it.isDeleted && it.frozenUntil.isNotBlank() && it.frozenUntil < today }
            .forEach { s ->
                val updated = s.copy(frozenUntil = "", updatedAt = SyncQueueManager.nowIso())
                db.studentDao().updateStudent(updated)
                SyncQueueManager.enqueueStudent(db, updated)
            }
    }

    /**
     * Сжигание неиспользованных занятий по истёкшим абонементам.
     * Проведённые занятия распределяются FIFO по платежам, сгорает только остаток.
     */
    suspend fun processExpiredSubscriptions(db: AppDatabase, context: Context): Int {
        if (!AppSettings.burnExpired(context)) return 0
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        var burned = 0

        db.studentDao().getAllStudentsOnce().filter { !it.isDeleted }.forEach { s ->
            val payments = db.paymentDao().getPaymentsByStudentOnce(s.id)
                .filter { !it.isDeleted && !it.isRefund() && !it.isAdjustment() }
            val expired = payments.filter {
                it.validUntil.isNotBlank() && it.validUntil < today && it.expiredLessons == 0
            }
            if (expired.isEmpty()) return@forEach

            val conducted = db.lessonDao().getLessonsByStudent(s.id)
                .count { !it.isDeleted && s.id in it.getStudentIdList() && MissReasons.isBillableFor(it, s.id) }
            var remainingConducted = conducted

            val unusedMap = mutableMapOf<Long, Int>()
            payments.sortedBy { it.date }.forEach { p ->
                val refunds = db.paymentDao().getRefundsOf(p.id).sumOf { -it.lessonsCount }
                val net = p.lessonsCount - refunds
                val allocated = minOf(net, remainingConducted)
                remainingConducted -= allocated
                unusedMap[p.id] = net - allocated
            }

            expired.forEach { p ->
                val unused = unusedMap[p.id] ?: 0
                if (unused > 0) {
                    val updated = p.copy(expiredLessons = unused, updatedAt = SyncQueueManager.nowIso())
                    db.paymentDao().update(updated)
                    SyncQueueManager.enqueuePayment(db, updated)
                    burned += unused
                }
            }
            recalculate(db, s)
        }
        return burned
    }
}