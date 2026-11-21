package com.example.tutorapp

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Обработка абонементов: предупреждение об истечении и сжигание остатков.
 * Запускается раз в сутки.
 */
class SubscriptionWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    companion object { private const val TAG = "SubscriptionWorker" }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        SyncQueueManager.appContext = ctx
        if (!AppSettings.expiryEnabled(ctx)) return Result.success()

        val db = AppDatabase.getDatabase(ctx)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = fmt.format(Date())
        val warnDays = AppSettings.expiryWarnDays(ctx)

        // 1. Предупреждения
        if (warnDays > 0) {
            val until = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, warnDays) }
            val expiring = db.paymentDao().getExpiringBetween(today, fmt.format(until.time))
            val prefs = ctx.getSharedPreferences("notify_state", Context.MODE_PRIVATE)
            val warned = prefs.getStringSet("expiry_warned", emptySet())!!.toMutableSet()
            expiring.forEach { p ->
                val key = "${p.id}_${p.validUntil}"
                if (warned.contains(key)) return@forEach
                val student = db.studentDao().getStudentById(p.studentId) ?: return@forEach
                if (student.isDeleted || student.isArchived) return@forEach
                val refunds = db.paymentDao().getRefundsOf(p.id).sumOf { -it.lessonsCount }
                val left = p.lessonsCount - refunds
                if (left <= 0) return@forEach
                val daysLeft = ((fmt.parse(p.validUntil)?.time ?: 0L) - System.currentTimeMillis()) / 86400000L
                val big = buildString {
                    appendLine("Ученик: ${student.fullName()}")
                    appendLine("Абонемент до: ${UiKit.humanDate(p.validUntil)}")
                    appendLine("Неиспользовано: $left зан.")
                    appendLine()
                    if (AppSettings.burnExpired(ctx))
                        append("После этой даты неиспользованные занятия сгорят.")
                    else append("Занятия сохранятся, но срок истечёт.")
                }
                NotificationHelper.showInfo(ctx, "Абонемент истекает",
                    "${student.fullName()} · через ${daysLeft + 1} дн.", big,
                    notificationId = p.id.toInt() + 700000)
                warned.add(key)
                if (student.hasAnyMessenger() && MessengerDispatcher.anyMessengerEnabled(ctx)) {
                    val text = "⏰ <b>Абонемент заканчивается</b>\n\n" +
                            "Ученик: ${TelegramNotifier.esc(student.fullName())}\n" +
                            "Действует до: <b>${UiKit.humanDate(p.validUntil)}</b>\n" +
                            "Осталось занятий: <b>$left</b>\n\n" +
                            "Успейте использовать или продлите абонемент."
                    MessengerDispatcher.sendStudentReport(ctx, student, text)
                }
            }
            prefs.edit().putStringSet("expiry_warned", warned).apply()
        }

        // 2. Сжигание истёкших (внутри — enqueue платежей и пересчёт балансов)
        val burned = BalanceCalculator.processExpiredSubscriptions(db, ctx)
        if (burned > 0) {
            Log.d(TAG, "сгорело занятий: $burned")
            TodayWidgetProvider.refreshAll(ctx)
            NotificationHelper.showInfo(
                ctx, "Абонементы истекли",
                "Списано занятий: $burned",
                "Неиспользованные занятия по истёкшим абонементам списаны: $burned.\nПодробности в истории оплат учеников.",
                notificationId = 799999
            )
        }
        return Result.success()
    }
}