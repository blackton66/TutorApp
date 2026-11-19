package com.example.tutorapp

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * Двусторонняя синхронизация:
 *  1. Отправка локальной очереди в облако (с ретраями)
 *  2. Приём изменений из облака
 */
class SyncWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    companion object { private const val TAG = "SyncWorker" }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("cloud_sync_enabled", false)) return Result.success()

        val db = AppDatabase.getDatabase(ctx)

        val sent = try {
            SyncQueueManager.processQueue(ctx, db)
        } catch (e: Exception) {
            Log.e(TAG, "очередь: ${e.message}")
            0
        }
        Log.d(TAG, "отправлено: $sent")

        val since = prefs.getString("last_pull_at", "") ?: ""
        val pulled = try {
            SupabaseClient.pullChanges(db, since)
        } catch (e: Exception) {
            Log.e(TAG, "приём: ${e.message}")
            false
        }

        if (pulled) {
            prefs.edit().putString("last_pull_at", SyncQueueManager.nowIso()).apply()
            BalanceCalculator.recalculateAll(db)
            TodayWidgetProvider.refreshAll(ctx)
        }

        val pending = db.syncQueueDao().countPending()
        return if (pending > 0 && sent == 0) Result.retry() else Result.success()
    }
}