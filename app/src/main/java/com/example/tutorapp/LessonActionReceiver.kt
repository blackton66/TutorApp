package com.example.tutorapp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class LessonActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val lessonId = intent.getLongExtra(NotificationHelper.EXTRA_LESSON_ID, -1L)
        if (lessonId <= 0) return
        val appContext = context.applicationContext
        SyncQueueManager.appContext = appContext
        val action = intent.action
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(appContext)
                when (action) {
                    NotificationHelper.ACTION_CONDUCT -> {
                        val lesson = db.lessonDao().getById(lessonId)
                        if (lesson != null && lesson.status == 0) {
                            val price = if (lesson.priceAtDate > 0) lesson.priceAtDate
                            else PriceManager.lessonPrice(db, lesson)
                            val saved = lesson.copy(
                                status = 1, priceAtDate = price,
                                updatedAt = SyncQueueManager.nowIso()
                            )
                            db.lessonDao().updateLesson(saved)
                            SyncQueueManager.enqueueLesson(db, saved)
                            lesson.getStudentIdList().forEach { sid ->
                                db.studentDao().getStudentById(sid)?.let {
                                    BalanceCalculator.recalculate(db, it)
                                }
                            }
                            JournalManager.autoSendIfNeeded(appContext, db, saved)
                        }
                        NotificationHelper.markNotified(appContext, lessonId)
                    }
                    NotificationHelper.ACTION_SKIP -> {
                        NotificationHelper.markNotified(appContext, lessonId)
                    }
                }
                NotificationManagerCompat.from(appContext).cancel(lessonId.toInt())
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                pending.finish()
            }
        }
    }
}