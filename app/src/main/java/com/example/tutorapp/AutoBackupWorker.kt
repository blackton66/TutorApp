package com.example.tutorapp

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.util.Calendar

/**
 * Ежедневный автобэкап.
 * Запускается системой в удобное время, проверяет час и интервал.
 */
class AutoBackupWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    companion object { private const val TAG = "AutoBackupWorker" }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!AppSettings.autoBackupEnabled(ctx)) return Result.success()

        val now = Calendar.getInstance()
        val targetHour = AppSettings.backupHour(ctx)
        val last = AppSettings.lastBackupAt(ctx)

        // не чаще раза в 20 часов
        if (last > 0 && System.currentTimeMillis() - last < 20L * 3600 * 1000) {
            return Result.success()
        }
        // запускаем только в целевой час или позже (если пропустили)
        if (now.get(Calendar.HOUR_OF_DAY) < targetHour) return Result.retry()

        val db = AppDatabase.getDatabase(ctx)
        val result = AutoBackupManager.run(ctx, db)

        Log.d(TAG, "результат: success=${result.success}, skipped=${result.skipped}")
        return if (result.success) Result.success() else Result.retry()
    }
}