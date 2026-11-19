package com.example.tutorapp

import kotlinx.coroutines.flow.first

/**
 * Обслуживание базы: поиск и удаление мусора.
 */
object Maintenance {

    data class Report(
        val orphanLessons: Int,
        val orphanPayments: Int,
        val emptyGroupLessons: Int,
        val duplicateLessons: Int,
        val deletedStudents: Int,
        val deletedPayments: Int
    ) {
        val total: Int get() = orphanLessons + orphanPayments + emptyGroupLessons +
                duplicateLessons + deletedStudents + deletedPayments

        fun asText(): String = buildString {
            appendLine("🧹 Проверка базы")
            appendLine()
            appendLine("Занятия без ученика: $orphanLessons")
            appendLine("Платежи без ученика: $orphanPayments")
            appendLine("Занятия с пустой группой: $emptyGroupLessons")
            appendLine("Дубликаты занятий: $duplicateLessons")
            appendLine("Помеченные на удаление ученики: $deletedStudents")
            appendLine("Помеченные на удаление платежи: $deletedPayments")
            appendLine()
            append(if (total == 0) "✅ Мусора не найдено" else "Найдено записей к очистке: $total")
        }
    }

    suspend fun scan(db: AppDatabase): Report {
        val studentIds = db.studentDao().getAllStudents().first().map { it.id }.toSet()
        val lessons = db.lessonDao().getAllLessons().first()
        val payments = db.paymentDao().getAllPayments().first()

        val orphanLessons = lessons.count { l ->
            l.getStudentIdList().isEmpty() || l.getStudentIdList().none { it in studentIds }
        }
        val emptyGroups = lessons.count { it.isGroup && it.getStudentIdList().isEmpty() }
        val orphanPayments = payments.count { it.studentId !in studentIds }

        val seen = mutableSetOf<String>()
        var duplicates = 0
        lessons.sortedBy { it.id }.forEach { l ->
            val key = "${l.date}|${l.time}|${l.getStudentIdList().sorted().joinToString(",")}"
            if (!seen.add(key)) duplicates++
        }

        return Report(
            orphanLessons = orphanLessons,
            orphanPayments = orphanPayments,
            emptyGroupLessons = emptyGroups,
            duplicateLessons = duplicates,
            deletedStudents = db.studentDao().getDeletedStudents().size,
            deletedPayments = db.paymentDao().getDeletedPayments().size
        )
    }

    /** Удаляет мусор, возвращает количество удалённых записей. */
    suspend fun clean(db: AppDatabase): Int {
        val studentIds = db.studentDao().getAllStudents().first().map { it.id }.toSet()
        var removed = 0

        db.lessonDao().getAllLessons().first().forEach { l ->
            val ids = l.getStudentIdList()
            if (ids.isEmpty() || ids.none { it in studentIds }) {
                db.lessonDao().deleteById(l.id); removed++
            }
        }

        val seen = mutableSetOf<String>()
        db.lessonDao().getAllLessons().first().sortedBy { it.id }.forEach { l ->
            val key = "${l.date}|${l.time}|${l.getStudentIdList().sorted().joinToString(",")}"
            if (!seen.add(key)) { db.lessonDao().deleteById(l.id); removed++ }
        }

        db.paymentDao().getAllPayments().first().forEach { p ->
            if (p.studentId !in studentIds) { db.paymentDao().deleteById(p.id); removed++ }
        }

        db.studentDao().getDeletedStudents().forEach { s ->
            db.lessonDao().deleteSoloLessonsOfStudent(s.id)
            db.paymentDao().deleteByStudent(s.id)
            db.studentDao().deleteById(s.id); removed++
        }
        db.paymentDao().getDeletedPayments().forEach { p ->
            db.paymentDao().deleteById(p.id); removed++
        }

        BalanceCalculator.recalculateAll(db)
        return removed
    }
}