package com.example.tutorapp

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class WeeklyReportWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val tgOn = AppSettings.tgWeeklyEnabled(ctx) && TelegramNotifier.isEnabled(ctx)
        val maxOn = AppSettings.maxWeeklyEnabled(ctx) && MaxNotifier.isEnabled(ctx)
        if (!tgOn && !maxOn) return Result.success()

        val now = Calendar.getInstance()
        if (now.get(Calendar.DAY_OF_WEEK) != AppSettings.tgWeeklyDay(ctx)) return Result.success()
        if (now.get(Calendar.HOUR_OF_DAY) != AppSettings.tgWeeklyHour(ctx)) return Result.success()

        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now.time)
        val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        if (prefs.getString("tg_weekly_last", "") == stamp) return Result.success()

        val db = AppDatabase.getDatabase(ctx)
        val summary = ReminderBuilder.debtorsSummary(db)
        val text = summary ?: "✅ <b>Все занятия оплачены</b>\n\nДолжников нет — отличная работа!"

        val result = MessengerDispatcher.sendToTutor(ctx, text)
        return result.fold(
            onSuccess = {
                prefs.edit().putString("tg_weekly_last", stamp).apply()
                Result.success()
            },
            onFailure = { Result.retry() }
        )
    }
}