package com.example.tutorapp.bank

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Ловит пуши ТОЛЬКО банковских приложений.
 * Порядок фильтров: свой пакет → групповые сводки → пустой текст →
 * строгий режим (только список пакетов) или список пакетов + ключевики.
 */
class BankNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val ctx = applicationContext ?: return
        val pkg = sbn?.packageName ?: return
        if (pkg == ctx.packageName) return

        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val combined = "$title $text $big".trim()
        if (combined.isBlank()) return

        val s = BankPushSettings
        if (s.isIgnored(ctx, combined)) return

        val knownPkg = s.isBankPackage(ctx, pkg)
        val byKeyword = s.matchesKeyword(ctx, combined)
        val allow = if (s.strictPackages(ctx)) knownPkg else (knownPkg || byKeyword)
        if (!allow) return

        BankPushIntake.onText(ctx, pkg, combined)
    }
}