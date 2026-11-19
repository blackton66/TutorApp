package com.example.tutorapp

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Журнал занятий: темы, ДЗ, оценки, прогресс.
 * Работает только если включён тумблер в настройках.
 */
object JournalManager {

    fun stars(grade: Int): String =
        if (grade <= 0) "—" else "⭐".repeat(grade.coerceIn(1, 5))

    /** Отправка ДЗ всем привязанным получателям. */
    suspend fun sendHomework(context: Context, db: AppDatabase, lesson: LessonEntity): Result<Unit> {
        if (lesson.homework.isBlank()) return Result.failure(Exception("Домашнее задание не заполнено"))
        if (!MessengerDispatcher.anyMessengerEnabled(context))
            return Result.failure(Exception("Мессенджеры не настроены"))

        var anyOk = false
        var lastErr: Exception? = null
        lesson.getStudentIdList().forEach { sid ->
            val s = db.studentDao().getStudentById(sid) ?: return@forEach
            if (!s.hasAnyMessenger()) return@forEach
            val text = ReminderBuilder.homeworkMessage(db, s, lesson)
            MessengerDispatcher.sendStudentReport(context, s, text)
                .onSuccess { anyOk = true }
                .onFailure { lastErr = Exception(it.message) }
        }
        if (anyOk) {
            db.lessonDao().updateLesson(lesson.copy(homeworkSent = true, updatedAt = SyncQueueManager.nowIso()))
            return Result.success(Unit)
        }
        return Result.failure(lastErr ?: Exception("Нет привязанных получателей"))
    }

    /** Автоотправка после проведения, если включена. */
    suspend fun autoSendIfNeeded(context: Context, db: AppDatabase, lesson: LessonEntity) {
        if (!AppSettings.journalEnabled(context)) return
        if (!AppSettings.journalAutoSendHomework(context)) return
        if (lesson.homework.isBlank() || lesson.homeworkSent) return
        runCatching { sendHomework(context, db, lesson) }
    }

    // ==================== ЖУРНАЛ УЧЕНИКА ====================

    fun showJournal(context: Context, db: AppDatabase, student: StudentEntity, onEdit: (Long) -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)
        val gradesOn = AppSettings.journalGradesEnabled(context)

        card.addView(UiKit.screenTitle(context, "Журнал занятий"))
        card.addView(TextView(context).apply {
            text = student.fullName()
            textSize = 15f; gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        CoroutineScope(Dispatchers.IO).launch {
            val lessons = db.lessonDao().getLessonsByStudent(student.id)
                .filter { it.isBillable() }
                .sortedByDescending { it.date + it.time }
            val withContent = lessons.filter {
                it.topic.isNotBlank() || it.homework.isNotBlank() || it.grade > 0 || it.privateNote.isNotBlank()
            }

            withContext(Dispatchers.Main) {
                val summary = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedInt(UiKit.fieldBg(context), 16, context)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(12) }
                }
                summary.addView(UiKit.infoRow(context, "Проведено занятий", "${lessons.size}"))
                summary.addView(UiKit.infoRow(context, "С записями в журнале", "${withContent.size}"))
                val graded = lessons.filter { it.grade > 0 }
                if (gradesOn && graded.isNotEmpty()) {
                    val avg = graded.map { it.grade }.average()
                    summary.addView(UiKit.infoRow(context, "Средняя оценка",
                        String.format("%.1f", avg) + " " + stars(Math.round(avg).toInt()), UiKit.GREEN))
                }
                val hwPending = lessons.count { it.homework.isNotBlank() && !it.homeworkSent }
                if (hwPending > 0)
                    summary.addView(UiKit.infoRow(context, "ДЗ не отправлено", "$hwPending", UiKit.ORANGE))
                val topics = lessons.map { it.topic.trim() }.filter { it.isNotBlank() }.distinct()
                summary.addView(UiKit.infoRow(context, "Тем пройдено", "${topics.size}"))
                card.addView(summary)

                if (lessons.isEmpty()) {
                    card.addView(TextView(context).apply {
                        text = "Проведённых занятий пока нет"
                        gravity = Gravity.CENTER
                        setTextColor(UiKit.textHint(context))
                        setPadding(0, dp(14), 0, dp(14))
                    })
                } else {
                    if (topics.isNotEmpty()) {
                        card.addView(UiKit.primaryButton(context, "📈 Прогресс по темам") {
                            dialog.dismiss(); showTopics(context, db, student)
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(12) }
                        })
                    }

                    card.addView(UiKit.sectionTitle(context, "Записи"))
                    lessons.take(50).forEach { l ->
                        val hasContent = l.topic.isNotBlank() || l.homework.isNotBlank() || l.grade > 0
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            background = UiKit.roundedInt(
                                if (hasContent) UiKit.fieldBg(context) else UiKit.surface(context), 14, context)
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(8) }
                            setOnClickListener { dialog.dismiss(); onEdit(l.id) }
                        }
                        row.addView(UiKit.infoRow(context,
                            "${UiKit.humanDate(l.date)} · ${l.time}",
                            if (gradesOn) stars(l.grade) else "${l.durationMinutes} мин",
                            if (l.grade >= 4) UiKit.GREEN else if (l.grade in 1..2) UiKit.RED else UiKit.GRAY))

                        if (l.topic.isNotBlank()) {
                            row.addView(TextView(context).apply {
                                text = "📖 ${l.topic}"
                                textSize = 14f
                                setTypeface(typeface, Typeface.BOLD)
                                setTextColor(UiKit.textMain(context))
                                setPadding(0, dp(4), 0, 0)
                            })
                        }
                        if (l.homework.isNotBlank()) {
                            row.addView(TextView(context).apply {
                                text = "📝 ${l.homework}"
                                textSize = 13f
                                setTextColor(UiKit.textHint(context))
                                setPadding(0, dp(4), 0, 0)
                            })
                            row.addView(TextView(context).apply {
                                text = if (l.homeworkSent) "✅ ДЗ отправлено" else "⏳ ДЗ не отправлено · нажмите для отправки"
                                textSize = 12f
                                setTextColor(if (l.homeworkSent) Color.parseColor(UiKit.GREEN) else Color.parseColor(UiKit.ORANGE))
                                setPadding(0, dp(4), 0, 0)
                                if (!l.homeworkSent) {
                                    setOnClickListener {
                                        CoroutineScope(Dispatchers.IO).launch {
                                            val res = sendHomework(context, db, l)
                                            withContext(Dispatchers.Main) {
                                                res.onSuccess {
                                                    Toast.makeText(context, "✅ ДЗ отправлено", Toast.LENGTH_SHORT).show()
                                                    dialog.dismiss()
                                                    showJournal(context, db, student, onEdit)
                                                }.onFailure { e ->
                                                    Toast.makeText(context, "❌ ${e.message}", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    }
                                }
                            })
                        }
                        if (l.privateNote.isNotBlank()) {
                            row.addView(TextView(context).apply {
                                text = "🔒 ${l.privateNote}"
                                textSize = 12f
                                setTextColor(Color.parseColor(UiKit.PURPLE))
                                setPadding(0, dp(4), 0, 0)
                            })
                        }
                        if (!hasContent) {
                            row.addView(TextView(context).apply {
                                text = "Нажмите, чтобы добавить тему и ДЗ"
                                textSize = 12f
                                setTextColor(UiKit.accent(context))
                                setPadding(0, dp(4), 0, 0)
                            })
                        }
                        card.addView(row)
                    }
                }

                card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(10) }
                })
            }
        }

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // ==================== ПРОГРЕСС ПО ТЕМАМ ====================

    private fun showTopics(context: Context, db: AppDatabase, student: StudentEntity) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        card.addView(UiKit.screenTitle(context, "Прогресс по темам"))
        card.addView(TextView(context).apply {
            text = student.fullName()
            textSize = 15f; gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        CoroutineScope(Dispatchers.IO).launch {
            val lessons = db.lessonDao().getLessonsByStudent(student.id)
                .filter { it.isBillable() && it.topic.isNotBlank() }
                .sortedBy { it.date }

            data class TopicStat(
                val name: String, var count: Int, var gradeSum: Int, var gradeCount: Int,
                var firstDate: String, var lastDate: String
            )
            val map = linkedMapOf<String, TopicStat>()
            lessons.forEach { l ->
                val key = l.topic.trim()
                val st = map.getOrPut(key.lowercase()) { TopicStat(key, 0, 0, 0, l.date, l.date) }
                st.count++
                if (l.grade > 0) { st.gradeSum += l.grade; st.gradeCount++ }
                st.lastDate = l.date
            }

            withContext(Dispatchers.Main) {
                if (map.isEmpty()) {
                    card.addView(TextView(context).apply {
                        text = "Темы пока не заполнены"
                        gravity = Gravity.CENTER
                        setTextColor(UiKit.textHint(context))
                        setPadding(0, dp(14), 0, dp(14))
                    })
                } else {
                    card.addView(TextView(context).apply {
                        text = "Всего тем: ${map.size} · занятий с темами: ${lessons.size}"
                        textSize = 13f
                        setTextColor(UiKit.textHint(context))
                        setPadding(0, 0, 0, dp(10))
                    })
                    map.values.sortedByDescending { it.count }.forEach { st ->
                        val avg = if (st.gradeCount > 0) st.gradeSum.toDouble() / st.gradeCount else 0.0
                        val color = when {
                            avg >= 4.0 -> UiKit.successBg(context)
                            avg in 1.0..2.9 -> UiKit.dangerBg(context)
                            else -> UiKit.fieldBg(context)
                        }
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            background = UiKit.roundedInt(color, 14, context)
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(8) }
                        }
                        row.addView(UiKit.infoRow(context, st.name, "${st.count} зан.", UiKit.ACCENT))
                        if (avg > 0) {
                            row.addView(UiKit.infoRow(context, "Средняя оценка",
                                String.format("%.1f", avg) + " " + stars(Math.round(avg).toInt()),
                                if (avg >= 4) UiKit.GREEN else if (avg < 3) UiKit.RED else UiKit.ORANGE))
                        }
                        row.addView(TextView(context).apply {
                            text = if (st.firstDate == st.lastDate) UiKit.humanDate(st.firstDate)
                            else "${UiKit.humanDate(st.firstDate)} → ${UiKit.humanDate(st.lastDate)}"
                            textSize = 12f
                            setTextColor(UiKit.textHint(context))
                            setPadding(0, dp(4), 0, 0)
                        })
                        card.addView(row)
                    }
                }
                card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(10) }
                })
            }
        }

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}