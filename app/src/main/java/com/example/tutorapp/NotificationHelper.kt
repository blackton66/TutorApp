package com.example.tutorapp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit

object NotificationHelper {

    const val CHANNEL_LESSONS = "lessons_channel"
    private const val PREFS = "notify_state"
    private const val KEY_NOTIFIED = "notified_lesson_ids"

    const val ACTION_CONDUCT = "com.example.tutorapp.ACTION_CONDUCT"
    const val ACTION_SKIP = "com.example.tutorapp.ACTION_SKIP"
    const val EXTRA_LESSON_ID = "lesson_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_LESSONS, "Занятия", NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Напоминания о проведении занятий" }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun alreadyNotified(c: Context, lessonId: Long): Boolean =
        prefs(c).getStringSet(KEY_NOTIFIED, emptySet())!!.contains(lessonId.toString())

    fun markNotified(c: Context, lessonId: Long) {
        val set = prefs(c).getStringSet(KEY_NOTIFIED, emptySet())!!.toMutableSet()
        set.add(lessonId.toString())
        prefs(c).edit { putStringSet(KEY_NOTIFIED, set) }
    }

    fun clearNotified(c: Context, lessonId: Long) {
        val set = prefs(c).getStringSet(KEY_NOTIFIED, emptySet())!!.toMutableSet()
        set.remove(lessonId.toString())
        prefs(c).edit { putStringSet(KEY_NOTIFIED, set) }
    }

    fun showConductPrompt(context: Context, lessonId: Long, title: String, time: String) {
        ensureChannel(context)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        val conductPi = PendingIntent.getBroadcast(context, lessonId.toInt() * 2,
            Intent(context, LessonActionReceiver::class.java).apply {
                action = ACTION_CONDUCT
                putExtra(EXTRA_LESSON_ID, lessonId)
            }, flags)
        val skipPi = PendingIntent.getBroadcast(context, lessonId.toInt() * 2 + 1,
            Intent(context, LessonActionReceiver::class.java).apply {
                action = ACTION_SKIP
                putExtra(EXTRA_LESSON_ID, lessonId)
            }, flags)
        val openPi = PendingIntent.getActivity(context, lessonId.toInt(),
            Intent(context, MainActivity::class.java), flags)

        val n = NotificationCompat.Builder(context, CHANNEL_LESSONS)
            .setSmallIcon(android.R.drawable.ic_menu_agenda)
            .setContentTitle("Провести занятие?")
            .setContentText("$title · $time")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "Занятие закончилось: $title в $time.\nОтметить как проведённое и списать занятие?"))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.checkbox_on_background, "Провести", conductPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Не сейчас", skipPi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(lessonId.toInt(), n)
            markNotified(context, lessonId)
        } catch (_: SecurityException) { }
    }

    fun showConductedInfo(
        context: Context, lessonId: Long, title: String, time: String,
        participants: List<StudentEntity>
    ) {
        val details = participants.joinToString("\n") { s ->
            val rem = s.remainingLessons()
            "${s.fullName()}: " + if (rem >= 0) "остаток $rem зан." else "долг ${-rem} зан."
        }
        showInfo(context, "Занятие проведено автоматически", "$title · $time",
            "$title в $time\n\n$details", notificationId = lessonId.toInt() + 500000)
    }

    /** Универсальный информационный пуш. */
    fun showInfo(
        context: Context,
        title: String,
        short: String,
        bigText: String,
        notificationId: Int = (System.currentTimeMillis() % 100000).toInt()
    ) {
        ensureChannel(context)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPi = PendingIntent.getActivity(context, notificationId,
            Intent(context, MainActivity::class.java), flags)

        val n = NotificationCompat.Builder(context, CHANNEL_LESSONS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(short)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bigText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, n)
        } catch (_: SecurityException) { }
    }
}