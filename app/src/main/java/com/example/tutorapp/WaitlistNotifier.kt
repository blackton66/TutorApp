package com.example.tutorapp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Проверка листа ожидания при освобождении слота.
 * Вызывается после отмены или переноса занятия.
 */
object WaitlistNotifier {

    private const val TAG = "Waitlist"

    fun checkFreedSlot(
        context: Context,
        db: AppDatabase,
        freedLesson: LessonEntity,
        oldDate: String
    ) {
        val ctx = context.applicationContext
        if (!AppSettings.waitlistEnabled(ctx)) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dow = Calendar.getInstance().apply {
                    time = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(oldDate) ?: return@launch
                }.get(Calendar.DAY_OF_WEEK)

                val fromMin = freedLesson.startMinutes()
                val toMin = freedLesson.endMinutes()
                val matches = db.waitlistDao().findMatching(dow, fromMin, toMin)
                if (matches.isEmpty()) return@launch

                val dayName = when (dow) {
                    Calendar.MONDAY -> "понедельник"; Calendar.TUESDAY -> "вторник"
                    Calendar.WEDNESDAY -> "среда"; Calendar.THURSDAY -> "четверг"
                    Calendar.FRIDAY -> "пятница"; Calendar.SATURDAY -> "суббота"
                    else -> "воскресенье"
                }

                matches.forEach { w ->
                    val student = db.studentDao().getStudentById(w.studentId) ?: return@forEach
                    val text = buildString {
                        appendLine("🔔 Освободился слот из листа ожидания")
                        appendLine()
                        appendLine("Кто ждёт: ${student.fullName()}")
                        appendLine("Когда: $dayName ${freedLesson.time}")
                        appendLine("Дата: ${UiKit.humanDate(oldDate)}")
                        if (w.comment.isNotBlank()) appendLine("Пожелание: ${w.comment}")
                        appendLine()
                        append("Откройте расписание, чтобы записать.")
                    }
                    NotificationHelper.showInfo(
                        ctx, "Освободился слот",
                        "${student.fullName()} · $dayName ${freedLesson.time}", text
                    )

                    if (AppSettings.waitlistAutoOffer(ctx) && student.hasAnyMessenger()
                        && MessengerDispatcher.anyMessengerEnabled(ctx)) {
                        val offer = "👋 Здравствуйте!\n\n" +
                                "Освободилось удобное для вас время:\n" +
                                "<b>$dayName, ${UiKit.humanDate(oldDate)} в ${freedLesson.time}</b>\n\n" +
                                "Записать вас на это занятие?"
                        MessengerDispatcher.sendStudentReport(ctx, student, offer)
                    }
                    Log.d(TAG, "слот освобождён для ${student.fullName()}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "checkFreedSlot: ${e.message}")
            }
        }
    }
}