package com.example.tutorapp

import android.app.Activity
import android.content.Context
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Мягкое удаление с возможностью вернуть.
 * Синхронизирует удаления и восстановления с облаком.
 */
object UndoManager {

    private val scope = CoroutineScope(Dispatchers.IO)
    private val pending = mutableMapOf<String, Job>()

    /** Удалить занятие с отменой. */
    fun deleteLesson(
        activity: Activity, db: AppDatabase, lesson: LessonEntity,
        label: String, onDone: () -> Unit
    ) {
        val ctx = activity.applicationContext
        val key = "lesson_${lesson.id}"
        val stamp = SyncQueueManager.nowIso()

        scope.launch {
            val marked = lesson.copy(isDeleted = true, updatedAt = stamp)
            db.lessonDao().updateLesson(marked)
            SyncQueueManager.enqueueLesson(db, marked)
            recalc(db, lesson.getStudentIdList())

            withContext(Dispatchers.Main) {
                onDone()
                if (AppSettings.undoEnabled(ctx)) {
                    showSnackbar(activity, ctx, "$label — удалено", key) {
                        scope.launch {
                            pending.remove(key)?.cancel()
                            val restored = lesson.copy(isDeleted = false, updatedAt = SyncQueueManager.nowIso())
                            db.lessonDao().updateLesson(restored)
                            SyncQueueManager.enqueueLesson(db, restored)
                            recalc(db, lesson.getStudentIdList())
                            withContext(Dispatchers.Main) { onDone() }
                        }
                    }
                }
            }
        }

        scheduleHardDelete(key, AppSettings.undoSeconds(ctx)) {
            db.lessonDao().deleteById(lesson.id)
        }
    }

    /** Удалить платёж с отменой. */
    fun deletePayment(
        activity: Activity, db: AppDatabase, payment: PaymentEntity, onDone: () -> Unit
    ) {
        val ctx = activity.applicationContext
        val key = "payment_${payment.id}"
        val stamp = SyncQueueManager.nowIso()

        scope.launch {
            val marked = payment.copy(isDeleted = true, updatedAt = stamp)
            db.paymentDao().update(marked)
            SyncQueueManager.enqueuePayment(db, marked)
            db.studentDao().getStudentById(payment.studentId)?.let {
                BalanceCalculator.recalculate(db, it)
            }

            withContext(Dispatchers.Main) {
                onDone()
                if (AppSettings.undoEnabled(ctx)) {
                    showSnackbar(activity, ctx, "Платёж удалён", key) {
                        scope.launch {
                            pending.remove(key)?.cancel()
                            val restored = payment.copy(isDeleted = false, updatedAt = SyncQueueManager.nowIso())
                            db.paymentDao().update(restored)
                            SyncQueueManager.enqueuePayment(db, restored)
                            db.studentDao().getStudentById(payment.studentId)?.let {
                                BalanceCalculator.recalculate(db, it)
                            }
                            withContext(Dispatchers.Main) { onDone() }
                        }
                    }
                }
            }
        }

        scheduleHardDelete(key, AppSettings.undoSeconds(ctx)) {
            db.paymentDao().deleteById(payment.id)
        }
    }

    /** Удалить ученика каскадно, с возможностью вернуть всё. */
    fun deleteStudent(
        activity: Activity, db: AppDatabase, student: StudentEntity, onDone: () -> Unit
    ) {
        val ctx = activity.applicationContext
        val key = "student_${student.id}"
        val seconds = AppSettings.undoSeconds(ctx) + 3

        scope.launch {
            // каскад: помечаем ученика, его занятия и платежи + очередь в облако
            SyncQueueManager.enqueueStudentCascade(ctx, db, student.id)
            db.studentDao().markDeleted(student.id, SyncQueueManager.nowIso())

            withContext(Dispatchers.Main) {
                onDone()
                showSnackbar(activity, ctx, "${student.fullName()} удалён", key, seconds) {
                    scope.launch {
                        pending.remove(key)?.cancel()
                        db.studentDao().restore(student.id, SyncQueueManager.nowIso())
                        SyncQueueManager.enqueueStudentRestore(db, student.id)
                        BalanceCalculator.recalculateAll(db)
                        withContext(Dispatchers.Main) { onDone() }
                    }
                }
            }
        }

        scheduleHardDelete(key, seconds) {
            db.lessonDao().deleteSoloLessonsOfStudent(student.id)
            db.paymentDao().deleteByStudent(student.id)
            db.priceHistoryDao().deleteByStudent(student.id)
            db.waitlistDao().deleteByStudent(student.id)
            db.studentDao().deleteById(student.id)
        }
    }

    private fun scheduleHardDelete(key: String, seconds: Int, action: suspend () -> Unit) {
        pending[key]?.cancel()
        pending[key] = scope.launch {
            delay(seconds * 1000L + 1000L)
            action()
            pending.remove(key)
        }
    }

    private fun showSnackbar(
        activity: Activity, ctx: Context, text: String, key: String,
        seconds: Int = AppSettings.undoSeconds(ctx), onUndo: () -> Unit
    ) {
        if (activity.isFinishing) return
        val root = activity.findViewById<android.view.View>(android.R.id.content) ?: return
        Snackbar.make(root, text, seconds * 1000)
            .setAction("ВЕРНУТЬ") { onUndo() }
            .show()
    }

    private suspend fun recalc(db: AppDatabase, ids: List<Long>) {
        ids.distinct().forEach { sid ->
            db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
        }
    }
}