package com.example.tutorapp

import android.content.Context
import java.util.Calendar

/**
 * Все настройки приложения. Финальная версия — включает этапы 6–9.
 */
object AppSettings {

    private const val PREFS = "app_settings"

    const val WIDGET_LESSONS = "lessons"
    const val WIDGET_DEBTORS = "debtors"
    const val WIDGET_SUMMARY = "summary"
    const val WIDGET_AGENDA = "agenda"

    const val CONDUCT_AUTO = "auto"
    const val CONDUCT_NOTIFY = "notify"

    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ===== автопроведение =====
    fun autoConductEnabled(c: Context) = p(c).getBoolean("auto_conduct_enabled", false)
    fun setAutoConduct(c: Context, v: Boolean) {
        p(c).edit().putBoolean("auto_conduct_enabled", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun autoConductDelay(c: Context) = p(c).getInt("auto_conduct_delay_min", 0)
    fun setAutoConductDelay(c: Context, v: Int) {
        p(c).edit().putInt("auto_conduct_delay_min", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun autoConductMode(c: Context) = p(c).getString("auto_conduct_mode", CONDUCT_AUTO) ?: CONDUCT_AUTO
    fun setAutoConductMode(c: Context, v: String) {
        p(c).edit().putString("auto_conduct_mode", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun notifyOnAutoConduct(c: Context) = p(c).getBoolean("notify_on_auto_conduct", true)
    fun setNotifyOnAutoConduct(c: Context, v: Boolean) = p(c).edit().putBoolean("notify_on_auto_conduct", v).apply()

    // ===== правило отмены =====
    fun cancelRuleEnabled(c: Context) = p(c).getBoolean("cancel_rule_enabled", false)
    fun setCancelRule(c: Context, v: Boolean) = p(c).edit().putBoolean("cancel_rule_enabled", v).apply()
    fun cancelFreeHours(c: Context) = p(c).getInt("cancel_free_hours", 24)
    fun setCancelFreeHours(c: Context, v: Int) = p(c).edit().putInt("cancel_free_hours", v.coerceIn(1, 720)).apply()

    // ===== абонементы =====
    fun expiryEnabled(c: Context) = p(c).getBoolean("subscription_expiry_enabled", false)
    fun setExpiryEnabled(c: Context, v: Boolean) {
        p(c).edit().putBoolean("subscription_expiry_enabled", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun defaultValidityDays(c: Context) = p(c).getInt("default_validity_days", 30)
    fun setDefaultValidityDays(c: Context, v: Int) = p(c).edit().putInt("default_validity_days", v.coerceIn(0, 3650)).apply()
    fun expiryWarnDays(c: Context) = p(c).getInt("expiry_warn_days", 5)
    fun setExpiryWarnDays(c: Context, v: Int) = p(c).edit().putInt("expiry_warn_days", v.coerceIn(0, 60)).apply()
    fun burnExpired(c: Context) = p(c).getBoolean("burn_expired_lessons", true)
    fun setBurnExpired(c: Context, v: Boolean) = p(c).edit().putBoolean("burn_expired_lessons", v).apply()

    // ===== интерфейс =====
    fun undoEnabled(c: Context) = p(c).getBoolean("undo_enabled", true)
    fun setUndoEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("undo_enabled", v).apply()
    fun undoSeconds(c: Context) = p(c).getInt("undo_seconds", 6)
    fun setUndoSeconds(c: Context, v: Int) = p(c).edit().putInt("undo_seconds", v.coerceIn(3, 15)).apply()
    fun waitlistEnabled(c: Context) = p(c).getBoolean("waitlist_enabled", true)
    fun setWaitlistEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("waitlist_enabled", v).apply()
    fun waitlistAutoOffer(c: Context) = p(c).getBoolean("waitlist_auto_offer", false)
    fun setWaitlistAutoOffer(c: Context, v: Boolean) = p(c).edit().putBoolean("waitlist_auto_offer", v).apply()

    // ===== АВТОБЭКАП =====
    fun autoBackupEnabled(c: Context) = p(c).getBoolean("auto_backup_enabled", true)
    fun setAutoBackupEnabled(c: Context, v: Boolean) {
        p(c).edit().putBoolean("auto_backup_enabled", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun backupKeepCopies(c: Context) = p(c).getInt("backup_keep_copies", 7)
    fun setBackupKeepCopies(c: Context, v: Int) = p(c).edit().putInt("backup_keep_copies", v.coerceIn(1, 30)).apply()
    fun backupHour(c: Context) = p(c).getInt("backup_hour", 3)
    fun setBackupHour(c: Context, v: Int) = p(c).edit().putInt("backup_hour", v.coerceIn(0, 23)).apply()
    fun backupToCloud(c: Context) = p(c).getBoolean("backup_to_cloud", false)
    fun setBackupToCloud(c: Context, v: Boolean) = p(c).edit().putBoolean("backup_to_cloud", v).apply()
    fun backupToMessenger(c: Context) = p(c).getBoolean("backup_to_messenger", false)
    fun setBackupToMessenger(c: Context, v: Boolean) = p(c).edit().putBoolean("backup_to_messenger", v).apply()
    fun backupOnlyCharging(c: Context) = p(c).getBoolean("backup_only_charging", false)
    fun setBackupOnlyCharging(c: Context, v: Boolean) {
        p(c).edit().putBoolean("backup_only_charging", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun lastBackupAt(c: Context) = p(c).getLong("last_backup_at", 0L)
    fun setLastBackupAt(c: Context, v: Long) = p(c).edit().putLong("last_backup_at", v).apply()
    fun lastBackupHash(c: Context) = p(c).getString("last_backup_hash", "") ?: ""
    fun setLastBackupHash(c: Context, v: String) = p(c).edit().putString("last_backup_hash", v).apply()

    // ===== СИНХРОНИЗАЦИЯ / КОНФЛИКТЫ =====
    fun conflictDetectionEnabled(c: Context) = p(c).getBoolean("conflict_detection", true)
    fun setConflictDetection(c: Context, v: Boolean) = p(c).edit().putBoolean("conflict_detection", v).apply()
    fun cascadeDeleteEnabled(c: Context) = p(c).getBoolean("cascade_delete_cloud", true)
    fun setCascadeDelete(c: Context, v: Boolean) = p(c).edit().putBoolean("cascade_delete_cloud", v).apply()
    fun cloudPurgeDays(c: Context) = p(c).getInt("cloud_purge_days", 30)
    fun setCloudPurgeDays(c: Context, v: Int) = p(c).edit().putInt("cloud_purge_days", v.coerceIn(0, 365)).apply()

    // ===== СТАВКИ НА ДАТУ =====
    fun priceHistoryEnabled(c: Context) = p(c).getBoolean("price_history_enabled", true)
    fun setPriceHistoryEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("price_history_enabled", v).apply()

    // ===== СОСТАВ ОТЧЁТА =====
    fun reportShowContacts(c: Context) = p(c).getBoolean("report_contacts", true)
    fun setReportShowContacts(c: Context, v: Boolean) = p(c).edit().putBoolean("report_contacts", v).apply()
    fun reportShowPrices(c: Context) = p(c).getBoolean("report_prices", true)
    fun setReportShowPrices(c: Context, v: Boolean) = p(c).edit().putBoolean("report_prices", v).apply()
    fun reportShowSubscription(c: Context) = p(c).getBoolean("report_subscription", true)
    fun setReportShowSubscription(c: Context, v: Boolean) = p(c).edit().putBoolean("report_subscription", v).apply()
    fun reportShowFinance(c: Context) = p(c).getBoolean("report_finance", true)
    fun setReportShowFinance(c: Context, v: Boolean) = p(c).edit().putBoolean("report_finance", v).apply()
    fun reportShowLastLesson(c: Context) = p(c).getBoolean("report_last_lesson", true)
    fun setReportShowLastLesson(c: Context, v: Boolean) = p(c).edit().putBoolean("report_last_lesson", v).apply()
    fun reportShowUpcoming(c: Context) = p(c).getBoolean("report_upcoming", true)
    fun setReportShowUpcoming(c: Context, v: Boolean) = p(c).edit().putBoolean("report_upcoming", v).apply()
    fun reportShowStats(c: Context) = p(c).getBoolean("report_stats", false)
    fun setReportShowStats(c: Context, v: Boolean) = p(c).edit().putBoolean("report_stats", v).apply()
    fun reportHideFinanceFromStudent(c: Context) = p(c).getBoolean("report_hide_finance_student", false)
    fun setReportHideFinanceFromStudent(c: Context, v: Boolean) =
        p(c).edit().putBoolean("report_hide_finance_student", v).apply()

    // ===== ЖУРНАЛ ЗАНЯТИЙ =====
    fun journalEnabled(c: Context) = p(c).getBoolean("journal_enabled", false)
    fun setJournalEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("journal_enabled", v).apply()
    fun journalGradesEnabled(c: Context) = p(c).getBoolean("journal_grades", true)
    fun setJournalGrades(c: Context, v: Boolean) = p(c).edit().putBoolean("journal_grades", v).apply()
    fun journalAutoSendHomework(c: Context) = p(c).getBoolean("journal_auto_send_hw", false)
    fun setJournalAutoSendHomework(c: Context, v: Boolean) = p(c).edit().putBoolean("journal_auto_send_hw", v).apply()
    fun journalHomeworkInReminder(c: Context) = p(c).getBoolean("journal_hw_in_reminder", true)
    fun setJournalHomeworkInReminder(c: Context, v: Boolean) =
        p(c).edit().putBoolean("journal_hw_in_reminder", v).apply()

    // ===== ОНЛАЙН-ЗАПИСЬ =====
    fun bookingEnabled(c: Context) = p(c).getBoolean("booking_enabled", false)
    fun setBookingEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("booking_enabled", v).apply()
    fun bookingSlotMinutes(c: Context) = p(c).getInt("booking_slot_min", 60)
    fun setBookingSlotMinutes(c: Context, v: Int) = p(c).edit().putInt("booking_slot_min", v.coerceIn(15, 240)).apply()
    fun bookingBufferMinutes(c: Context) = p(c).getInt("booking_buffer_min", 15)
    fun setBookingBufferMinutes(c: Context, v: Int) = p(c).edit().putInt("booking_buffer_min", v.coerceIn(0, 120)).apply()
    fun bookingMinHoursAhead(c: Context) = p(c).getInt("booking_min_hours", 12)
    fun setBookingMinHoursAhead(c: Context, v: Int) = p(c).edit().putInt("booking_min_hours", v.coerceIn(0, 168)).apply()
    fun bookingDaysAhead(c: Context) = p(c).getInt("booking_days_ahead", 14)
    fun setBookingDaysAhead(c: Context, v: Int) = p(c).edit().putInt("booking_days_ahead", v.coerceIn(1, 60)).apply()
    fun bookingAutoConfirm(c: Context) = p(c).getBoolean("booking_auto_confirm", false)
    fun setBookingAutoConfirm(c: Context, v: Boolean) = p(c).edit().putBoolean("booking_auto_confirm", v).apply()
    /** рабочие часы: "15:00-21:00" или "" = выходной, индекс 0=Пн..6=Вс */
    fun bookingWorkHours(c: Context, dayIndex: Int): String =
        p(c).getString("booking_hours_$dayIndex", if (dayIndex < 5) "15:00-21:00" else "") ?: ""
    fun setBookingWorkHours(c: Context, dayIndex: Int, value: String) =
        p(c).edit().putString("booking_hours_$dayIndex", value).apply()
    fun bookingBaseUrl(c: Context) = p(c).getString("booking_base_url", "") ?: ""
    fun setBookingBaseUrl(c: Context, v: String) = p(c).edit().putString("booking_base_url", v.trim()).apply()

    // ===== Telegram =====
    fun tgWeeklyEnabled(c: Context) = p(c).getBoolean("tg_weekly_enabled", false)
    fun setTgWeekly(c: Context, v: Boolean) {
        p(c).edit().putBoolean("tg_weekly_enabled", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun tgWeeklyDay(c: Context) = p(c).getInt("tg_weekly_day", Calendar.SUNDAY)
    fun setTgWeeklyDay(c: Context, v: Int) = p(c).edit().putInt("tg_weekly_day", v).apply()
    fun tgWeeklyHour(c: Context) = p(c).getInt("tg_weekly_hour", 20)
    fun setTgWeeklyHour(c: Context, v: Int) = p(c).edit().putInt("tg_weekly_hour", v).apply()
    fun tgPaidButtonEnabled(c: Context) = p(c).getBoolean("tg_paid_button_enabled", true)
    fun setTgPaidButton(c: Context, v: Boolean) {
        p(c).edit().putBoolean("tg_paid_button_enabled", v).apply(); BackgroundTasks.applyAll(c)
    }

    // ===== MAX =====
    fun maxWeeklyEnabled(c: Context) = p(c).getBoolean("max_weekly_enabled", false)
    fun setMaxWeekly(c: Context, v: Boolean) {
        p(c).edit().putBoolean("max_weekly_enabled", v).apply(); BackgroundTasks.applyAll(c)
    }
    fun maxPaidButtonEnabled(c: Context) = p(c).getBoolean("max_paid_button_enabled", true)
    fun setMaxPaidButton(c: Context, v: Boolean) {
        p(c).edit().putBoolean("max_paid_button_enabled", v).apply(); BackgroundTasks.applyAll(c)
    }

    // ===== безопасность =====
    fun lockEnabled(c: Context) = p(c).getBoolean("app_lock_enabled", false)
    fun setLockEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("app_lock_enabled", v).apply()
    fun lockPin(c: Context) = p(c).getString("app_lock_pin", "") ?: ""
    fun setLockPin(c: Context, v: String) = p(c).edit().putString("app_lock_pin", v).apply()
    fun biometricEnabled(c: Context) = p(c).getBoolean("app_lock_biometric", false)
    fun setBiometric(c: Context, v: Boolean) = p(c).edit().putBoolean("app_lock_biometric", v).apply()

    // ===== виджет =====
    fun widgetEnabled(c: Context) = p(c).getBoolean("widget_enabled", true)
    fun setWidgetEnabled(c: Context, v: Boolean) {
        p(c).edit().putBoolean("widget_enabled", v).apply(); TodayWidgetProvider.refreshAll(c)
    }
    fun widgetMode(c: Context) = p(c).getString("widget_mode", WIDGET_LESSONS) ?: WIDGET_LESSONS
    fun setWidgetMode(c: Context, v: String) {
        p(c).edit().putString("widget_mode", v).apply(); TodayWidgetProvider.refreshAll(c)
    }
    fun nextWidgetMode(current: String): String = when (current) {
        WIDGET_LESSONS -> WIDGET_DEBTORS
        WIDGET_DEBTORS -> WIDGET_SUMMARY
        WIDGET_SUMMARY -> WIDGET_AGENDA
        else -> WIDGET_LESSONS
    }
    fun widgetModeLabel(mode: String): String = when (mode) {
        WIDGET_DEBTORS -> "Должники"
        WIDGET_SUMMARY -> "Сводка за месяц"
        WIDGET_AGENDA -> "Занятия + долги"
        else -> "Занятия на сегодня"
    }
}