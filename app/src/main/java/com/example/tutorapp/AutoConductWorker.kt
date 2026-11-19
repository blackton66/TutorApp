package com.example.tutorapp

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Автопроведение занятий.
 * Режимы: "auto" — проводит и списывает, "notify" — только пуш.
 */
class AutoConductWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    companion object { private const val TAG = "AutoConduct" }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!AppSettings.autoConductEnabled(ctx)) return Result.success()

        val db = AppDatabase.getDatabase(ctx)
        val delayMin = AppSettings.autoConductDelay(ctx)
        val mode = AppSettings.autoConductMode(ctx)
        val now = System.currentTimeMillis()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val today = fmt.format(Date())
        val notifOn = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .getBoolean("notifications_enabled", true)

        BalanceCalculator.unfreezeExpired(db)
        val students = db.studentDao().getAllStudents().first().associateBy { it.id }
        val candidates = db.lessonDao().getFinishedPlanned(today)
        Log.d(TAG, "кандидатов: ${candidates.size}, режим=$mode")

        var conducted = 0
        var notified = 0
        val conductedLessons = mutableListOf<LessonEntity>()

        candidates.forEach { l ->
            if (l.isPersonalEvent()) return@forEach

            val endMillis = try {
                val start = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                    .parse("${l.date} ${l.time}")?.time ?: return@forEach
                start + l.durationMinutes * 60_000L
            } catch (e: Exception) { return@forEach }

            if (now < endMillis + delayMin * 60_000L) return@forEach
            if (now > endMillis + 7L * 24 * 60 * 60 * 1000) return@forEach

            val ids = l.getStudentIdList()
            if (ids.isEmpty()) return@forEach
            val participants = ids.mapNotNull { students[it] }
            if (participants.isEmpty()) return@forEach

            val title = when {
                l.isGroup -> l.groupName?.takeIf { it.isNotBlank() } ?: "Группа (${participants.size})"
                else -> participants.first().fullName()
            }

            if (mode == AppSettings.CONDUCT_AUTO) {
                val frozen = participants.filter { it.isFrozen(today) }
                if (frozen.isNotEmpty()) {
                    if (notifOn && !NotificationHelper.alreadyNotified(ctx, l.id)) {
                        NotificationHelper.showConductPrompt(ctx, l.id, "$title ❄️", l.time)
                        notified++
                    }
                    return@forEach
                }

                // фиксируем стоимость на дату занятия
                val price = if (l.priceAtDate > 0) l.priceAtDate else PriceManager.lessonPrice(db, l)
                val saved = l.copy(status = 1, priceAtDate = price, updatedAt = SyncQueueManager.nowIso())
                db.lessonDao().updateLesson(saved)
                SyncQueueManager.enqueueLesson(db, saved)

                ids.forEach { sid ->
                    db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
                }
                NotificationHelper.markNotified(ctx, l.id)
                conducted++
                conductedLessons.add(saved)
                Log.d(TAG, "автопроведено: ${l.id} $title")

                if (notifOn) NotificationHelper.showConductedInfo(ctx, l.id, title, l.time, participants)
            } else {
                if (!notifOn) return@forEach
                if (NotificationHelper.alreadyNotified(ctx, l.id)) return@forEach
                NotificationHelper.showConductPrompt(ctx, l.id, title, l.time)
                notified++
            }
        }

        if (conducted > 0) {
            TodayWidgetProvider.refreshAll(ctx)

            // автоотправка ДЗ
            conductedLessons.forEach { l ->
                JournalManager.autoSendIfNeeded(ctx, db, l)
            }

            // уведомления о проведении
            if (AppSettings.notifyOnAutoConduct(ctx) && MessengerDispatcher.anyMessengerEnabled(ctx)) {
                notifyMessengers(ctx, db, conductedLessons)
            }
        }
        Log.d(TAG, "итог: проведено=$conducted, пушей=$notified")
        return Result.success()
    }

    private suspend fun notifyMessengers(ctx: Context, db: AppDatabase, lessons: List<LessonEntity>) {
        val prefs = ctx.getSharedPreferences("notify_state", Context.MODE_PRIVATE)
        val sent = prefs.getStringSet("auto_notified_ids", emptySet())!!.toMutableSet()

        lessons.forEach { l ->
            if (sent.contains(l.id.toString())) return@forEach
            l.getStudentIdList().forEach { sid ->
                val s = db.studentDao().getStudentById(sid) ?: return@forEach
                if (!s.hasAnyMessenger()) return@forEach
                // если ДЗ уже ушло отдельным сообщением — не дублируем его в отчёте
                val text = ReminderBuilder.conductedMessage(db, s, l, ctx)
                MessengerDispatcher.sendStudentReport(ctx, s, text)
            }
            sent.add(l.id.toString())
        }
        // чистим старые id, оставляем последние 500
        val trimmed = if (sent.size > 500) sent.toList().takeLast(500).toSet() else sent
        prefs.edit().putStringSet("auto_notified_ids", trimmed).apply()
    }
}