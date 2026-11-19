package com.example.tutorapp

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Виджет с выбором режима:
 * lessons  — ближайшие занятия сегодня
 * debtors  — должники
 * summary  — сводка за месяц
 * agenda   — занятия + долги
 */
class TodayWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateWidget(context, manager, it) }
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val views = RemoteViews(context.packageName, R.layout.widget_today)

        val openIntent = Intent(context, MainActivity::class.java)
        views.setOnClickPendingIntent(
            R.id.widgetRoot,
            PendingIntent.getActivity(context, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        val switchIntent = Intent(context, TodayWidgetProvider::class.java).apply {
            action = ACTION_SWITCH_MODE
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        }
        views.setOnClickPendingIntent(
            R.id.tvWidgetMode,
            PendingIntent.getBroadcast(context, widgetId + 1000, switchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )

        if (!AppSettings.widgetEnabled(context)) {
            views.setTextViewText(R.id.tvWidgetTitle, "I.Tutor")
            views.setTextViewText(R.id.tvWidgetDate, "Виджет отключён в настройках")
            views.setTextViewText(R.id.tvWidgetMode, "")
            hideRows(views)
            views.setViewVisibility(R.id.tvWidgetEmpty, View.VISIBLE)
            views.setTextViewText(R.id.tvWidgetEmpty, "Включите виджет в настройках приложения")
            manager.updateAppWidget(widgetId, views)
            return
        }

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context.applicationContext)
                val mode = AppSettings.widgetMode(context)
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

                val students = db.studentDao().getAllStudents().first()
                    .filter { !it.isDeleted && !it.isArchived }
                val sMap = students.associateBy { it.id }

                views.setTextViewText(R.id.tvWidgetDate,
                    SimpleDateFormat("d MMMM, EEEE", Locale("ru")).format(Date()))

                val lines = mutableListOf<Pair<String, String>>()
                var title = "I.Tutor"
                var emptyText = ""

                when (mode) {
                    AppSettings.WIDGET_DEBTORS -> {
                        title = "I.Tutor · должники"
                        BalanceCalculator.recalculateAll(db)
                        students.filter { it.remainingLessons() < 0 }
                            .sortedBy { it.remainingLessons() }
                            .take(3)
                            .forEach { s ->
                                lines.add(s.fullName() to UiKit.money(-s.remainingLessons() * s.pricePerLesson))
                            }
                        emptyText = "✅ Должников нет"
                    }
                    AppSettings.WIDGET_SUMMARY -> {
                        title = "I.Tutor · сводка"
                        val d = Analytics.dashboard(db)
                        lines.add("Доход месяца" to UiKit.money(d.incomeMonth))
                        lines.add("Занятий / часов" to "${d.lessonsMonth} / ${String.format("%.1f", d.hoursMonth)}")
                        lines.add("Должны мне" to UiKit.money(d.totalDebt))
                        emptyText = "Нет данных"
                    }
                    AppSettings.WIDGET_AGENDA -> {
                        title = "I.Tutor · день и долги"
                        val nowMin = Calendar.getInstance().let {
                            it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
                        }
                        val lessons = db.lessonDao().getLessonsByDate(today).first()
                            .filter { it.status == 0 }.sortedBy { it.time }
                        lessons.filter { l ->
                            val p = l.time.split(":")
                            val m = (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
                            m + l.durationMinutes >= nowMin
                        }.take(2).forEach { l -> lines.add(l.time to lessonTitle(l, sMap)) }

                        BalanceCalculator.recalculateAll(db)
                        val debt = students.filter { it.remainingLessons() < 0 }
                        if (debt.isNotEmpty()) {
                            val sum = debt.sumOf { -it.remainingLessons() * it.pricePerLesson }
                            lines.add("⚠️ Долги (${debt.size})" to UiKit.money(sum))
                        }
                        emptyText = "Занятий нет, долгов нет ✅"
                    }
                    else -> {
                        title = "I.Tutor · сегодня"
                        val nowMin = Calendar.getInstance().let {
                            it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
                        }
                        val lessons = db.lessonDao().getLessonsByDate(today).first()
                            .filter { it.status == 0 }.sortedBy { it.time }
                        val upcoming = lessons.filter { l ->
                            val p = l.time.split(":")
                            val m = (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
                            m + l.durationMinutes >= nowMin
                        }
                        upcoming.take(3).forEach { l -> lines.add(l.time to lessonTitle(l, sMap)) }
                        emptyText = if (lessons.isEmpty()) "На сегодня занятий нет"
                        else "Все занятия на сегодня завершены"
                    }
                }

                views.setTextViewText(R.id.tvWidgetTitle, title)
                views.setTextViewText(R.id.tvWidgetMode, "⟳")

                val rows = listOf(
                    Triple(R.id.row1, R.id.tvRow1Time, R.id.tvRow1Name),
                    Triple(R.id.row2, R.id.tvRow2Time, R.id.tvRow2Name),
                    Triple(R.id.row3, R.id.tvRow3Time, R.id.tvRow3Name)
                )
                rows.forEachIndexed { i, (rowId, leftId, rightId) ->
                    val line = lines.getOrNull(i)
                    if (line == null) views.setViewVisibility(rowId, View.GONE)
                    else {
                        views.setViewVisibility(rowId, View.VISIBLE)
                        views.setTextViewText(leftId, line.first)
                        views.setTextViewText(rightId, line.second)
                    }
                }
                views.setViewVisibility(R.id.tvWidgetEmpty, if (lines.isEmpty()) View.VISIBLE else View.GONE)
                views.setTextViewText(R.id.tvWidgetEmpty, emptyText)

                manager.updateAppWidget(widgetId, views)
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                pending.finish()
            }
        }
    }

    private fun lessonTitle(l: LessonEntity, map: Map<Long, StudentEntity>): String {
        val names = l.getStudentIdList().mapNotNull { map[it]?.fullName() }
        return when {
            names.isEmpty() -> "Занятие"
            l.isGroup -> l.groupName?.takeIf { it.isNotBlank() } ?: "Группа (${names.size})"
            else -> names.first()
        }
    }

    private fun hideRows(views: RemoteViews) {
        views.setViewVisibility(R.id.row1, View.GONE)
        views.setViewVisibility(R.id.row2, View.GONE)
        views.setViewVisibility(R.id.row3, View.GONE)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_SWITCH_MODE) {
            val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
            AppSettings.setWidgetMode(context, AppSettings.nextWidgetMode(AppSettings.widgetMode(context)))
            if (id != -1) updateWidget(context, AppWidgetManager.getInstance(context), id)
            else refreshAll(context)
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_SWITCH_MODE = "com.example.tutorapp.WIDGET_SWITCH_MODE"

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val intent = Intent(context, TodayWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(intent)
        }
    }
}