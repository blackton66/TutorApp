package com.example.tutorapp

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object BackgroundTasks {

    fun applyAll(context: Context) {
        val wm = WorkManager.getInstance(context)
        NotificationHelper.ensureChannel(context)

        // 1. Автопроведение — каждые 15 мин
        if (AppSettings.autoConductEnabled(context)) {
            val req = PeriodicWorkRequestBuilder<AutoConductWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(1, TimeUnit.MINUTES).build()
            wm.enqueueUniquePeriodicWork("auto_conduct", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else wm.cancelUniqueWork("auto_conduct")

        // 2. Абонементы — раз в сутки
        if (AppSettings.expiryEnabled(context)) {
            val req = PeriodicWorkRequestBuilder<SubscriptionWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(5, TimeUnit.MINUTES).build()
            wm.enqueueUniquePeriodicWork("subscriptions", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else wm.cancelUniqueWork("subscriptions")

        // 3. АВТОБЭКАП — проверяем каждые 6 часов, делаем раз в сутки
        if (AppSettings.autoBackupEnabled(context)) {
            val builder = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
            if (AppSettings.backupOnlyCharging(context)) builder.setRequiresCharging(true)
            if (AppSettings.backupToCloud(context) || AppSettings.backupToMessenger(context)) {
                builder.setRequiredNetworkType(NetworkType.CONNECTED)
            }
            val req = PeriodicWorkRequestBuilder<AutoBackupWorker>(6, TimeUnit.HOURS)
                .setConstraints(builder.build())
                .setInitialDelay(10, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork("auto_backup", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else wm.cancelUniqueWork("auto_backup")

        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        // 4. Еженедельная сводка
        val weeklyOn = (AppSettings.tgWeeklyEnabled(context) && TelegramNotifier.isEnabled(context)) ||
                (AppSettings.maxWeeklyEnabled(context) && MaxNotifier.isEnabled(context))
        if (weeklyOn) {
            val req = PeriodicWorkRequestBuilder<WeeklyReportWorker>(1, TimeUnit.HOURS)
                .setConstraints(net).build()
            wm.enqueueUniquePeriodicWork("tg_weekly", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else wm.cancelUniqueWork("tg_weekly")

        // 5. Опрос мессенджеров
        val needPoll =
            (TelegramNotifier.isEnabled(context) &&
                    (AppSettings.tgPaidButtonEnabled(context) || AppSettings.tgWeeklyEnabled(context))) ||
                    (MaxNotifier.isEnabled(context) &&
                            (AppSettings.maxPaidButtonEnabled(context) || AppSettings.maxWeeklyEnabled(context)))
        if (needPoll) {
            val req = PeriodicWorkRequestBuilder<MessengerPollWorker>(15, TimeUnit.MINUTES)
                .setConstraints(net).build()
            wm.enqueueUniquePeriodicWork("messenger_poll", ExistingPeriodicWorkPolicy.UPDATE, req)
            wm.cancelUniqueWork("tg_poll")
        } else {
            wm.cancelUniqueWork("messenger_poll"); wm.cancelUniqueWork("tg_poll")
        }

        // 6. Облачная синхронизация
        val cloudOn = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .getBoolean("cloud_sync_enabled", false)
        if (cloudOn) {
            val req = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS)
                .setConstraints(net).build()
            wm.enqueueUniquePeriodicWork("cloud_sync", ExistingPeriodicWorkPolicy.KEEP, req)
        } else wm.cancelUniqueWork("cloud_sync")
    }

    fun runAutoConductNow(context: Context) {
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<AutoConductWorker>().build())
    }

    fun runPollNow(context: Context) {
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(context).enqueue(
            OneTimeWorkRequestBuilder<MessengerPollWorker>().setConstraints(net).build())
    }

    fun runSubscriptionCheckNow(context: Context) {
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<SubscriptionWorker>().build())
    }

    fun runBackupNow(context: Context) {
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<AutoBackupWorker>().build())
    }
}