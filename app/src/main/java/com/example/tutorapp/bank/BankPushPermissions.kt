package com.example.tutorapp.bank

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

object BankPushPermissions {

    fun isListenerEnabled(ctx: Context): Boolean = runCatching {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
        val me = ComponentName(ctx, BankNotificationListener::class.java).flattenToString()
        val meShort = "${ctx.packageName}/${BankNotificationListener::class.java.name}"
        flat.contains(me) || flat.contains(meShort) || flat.contains(ctx.packageName)
    }.getOrDefault(false)

    fun openListenerSettings(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Карточка приложения: там снимается ограничение «Настройки с ограниченным доступом». */
    fun openAppDetails(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun hasSms(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    fun requestSms(activity: Activity, code: Int) {
        activity.requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), code)
    }

    fun requestNotifications(activity: Activity, code: Int) {
        activity.requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), code)
    }
}