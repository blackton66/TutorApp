package com.example.tutorapp

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object WaitlistManager {

    private val dayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
    private val dayValues = listOf(
        Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
        Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY
    )

    fun dayLabel(dow: Int): String {
        val i = dayValues.indexOf(dow)
        return if (i >= 0) dayNames[i] else "?"
    }

    fun fmtMin(m: Int): String = String.format(Locale.US, "%02d:%02d", m / 60, m % 60)

    /** Список пожеланий ученика + добавление. */
    fun showForStudent(context: Context, db: AppDatabase, student: StudentEntity, onChanged: () -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        dialog.setContentView(ScrollView(context).apply { addView(card) })

        fun dp(v: Int) = UiKit.dp(context, v)

        fun render(list: List<WaitlistEntity>) {
            card.removeAllViews()
            card.addView(UiKit.screenTitle(context, "Лист ожидания"))
            card.addView(TextView(context).apply {
                text = "${student.fullName()}\nКогда освободится подходящий слот — придёт уведомление."
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(UiKit.textHint(context))
                setPadding(0, 0, 0, dp(12))
            })

            if (list.isEmpty()) {
                card.addView(TextView(context).apply {
                    text = "Пожеланий пока нет"
                    gravity = Gravity.CENTER
                    setTextColor(UiKit.textHint(context))
                    setPadding(0, dp(12), 0, dp(12))
                })
            }

            list.forEach { w ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                row.addView(UiKit.infoRow(context,
                    dayLabel(w.dayOfWeek),
                    "${fmtMin(w.fromMinutes)} – ${fmtMin(w.toMinutes)}", UiKit.ACCENT))
                if (w.comment.isNotBlank()) {
                    row.addView(TextView(context).apply {
                        text = w.comment
                        textSize = 13f
                        setTextColor(UiKit.textHint(context))
                    })
                }
                row.addView(UiKit.secondaryButton(context, "Удалить") {
                    CoroutineScope(Dispatchers.IO).launch {
                        db.waitlistDao().deleteById(w.id)
                        val fresh = db.waitlistDao().getByStudent(student.id)
                        withContext(Dispatchers.Main) { render(fresh); onChanged() }
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
                })
                card.addView(row)
            }

            card.addView(UiKit.primaryButton(context, "➕ Добавить пожелание") {
                addDialog(context, student) { item ->
                    CoroutineScope(Dispatchers.IO).launch {
                        db.waitlistDao().insert(item)
                        val fresh = db.waitlistDao().getByStudent(student.id)
                        withContext(Dispatchers.Main) { render(fresh); onChanged() }
                    }
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            })
            card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            })
        }

        CoroutineScope(Dispatchers.IO).launch {
            val list = db.waitlistDao().getByStudent(student.id)
            withContext(Dispatchers.Main) { render(list) }
        }
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    /** Диалог: день недели + окно времени + комментарий. */
    fun addDialog(context: Context, student: StudentEntity, onSave: (WaitlistEntity) -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        card.addView(UiKit.screenTitle(context, "Какое время нужно?"))
        card.addView(TextView(context).apply {
            text = student.fullName()
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        card.addView(UiKit.sectionTitle(context, "День недели"))
        var selectedDay = Calendar.MONDAY
        val dayRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val dayButtons = mutableListOf<TextView>()
        dayValues.forEachIndexed { i, dow ->
            val btn = TextView(context).apply {
                text = dayNames[i]
                gravity = Gravity.CENTER
                textSize = 13f
                setPadding(0, dp(11), 0, dp(11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(4) }
                setOnClickListener {
                    selectedDay = dow
                    dayButtons.forEachIndexed { j, b -> paintDay(b, dayValues[j] == selectedDay, context) }
                }
            }
            paintDay(btn, dow == selectedDay, context)
            dayButtons.add(btn); dayRow.addView(btn)
        }
        card.addView(dayRow)

        card.addView(UiKit.sectionTitle(context, "Удобное окно"))
        val pickerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val hours = (6..23).toList()
        val npFrom = NumberPicker(context).apply {
            minValue = 0; maxValue = hours.size - 1
            displayedValues = hours.map { String.format("%02d:00", it) }.toTypedArray()
            value = hours.indexOf(18).coerceAtLeast(0)
            wrapSelectorWheel = false
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(120))
        }
        val npTo = NumberPicker(context).apply {
            minValue = 0; maxValue = hours.size - 1
            displayedValues = hours.map { String.format("%02d:00", it) }.toTypedArray()
            value = hours.indexOf(20).coerceAtLeast(0)
            wrapSelectorWheel = false
            layoutParams = LinearLayout.LayoutParams(dp(80), dp(120))
        }
        pickerRow.addView(npFrom)
        pickerRow.addView(TextView(context).apply {
            text = "—"
            textSize = 20f
            setTextColor(UiKit.accent(context))
            setPadding(dp(12), 0, dp(12), 0)
        })
        pickerRow.addView(npTo)
        card.addView(pickerRow)

        val (commentRow, commentInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit,
            "Комментарий (необязательно)", InputType.TYPE_CLASS_TEXT
        )
        card.addView(commentRow)

        val errorText = TextView(context).apply {
            textSize = 13f
            setTextColor(android.graphics.Color.parseColor(UiKit.RED))
            gravity = Gravity.CENTER
            visibility = android.view.View.GONE
        }
        card.addView(errorText)

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        buttons.addView(UiKit.secondaryButton(context, "Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(10) }
        })
        buttons.addView(UiKit.primaryButton(context, "Добавить") {
            val from = hours[npFrom.value] * 60
            val to = hours[npTo.value] * 60
            if (to <= from) {
                errorText.text = "Конец окна должен быть позже начала"
                errorText.visibility = android.view.View.VISIBLE
                return@primaryButton
            }
            dialog.dismiss()
            onSave(WaitlistEntity(
                studentId = student.id,
                dayOfWeek = selectedDay,
                fromMinutes = from,
                toMinutes = to,
                comment = commentInput.text.toString().trim(),
                createdAt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            ))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(buttons)

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    /** Весь лист ожидания по всем ученикам. */
    fun showAll(context: Context, db: AppDatabase, onPick: (StudentEntity) -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        card.addView(UiKit.screenTitle(context, "Лист ожидания"))

        CoroutineScope(Dispatchers.IO).launch {
            val items = db.waitlistDao().getActive()
            val students = db.studentDao().getActiveOnce().associateBy { it.id }
            withContext(Dispatchers.Main) {
                if (items.isEmpty()) {
                    card.addView(TextView(context).apply {
                        text = "Пока никто не ждёт слотов.\nДобавьте пожелание в меню ученика."
                        gravity = Gravity.CENTER
                        setTextColor(UiKit.textHint(context))
                        setPadding(0, dp(12), 0, dp(12))
                    })
                } else {
                    // группируем по дню
                    dayValues.forEach { dow ->
                        val dayItems = items.filter { it.dayOfWeek == dow }
                        if (dayItems.isEmpty()) return@forEach
                        card.addView(UiKit.sectionTitle(context, dayLabel(dow)))
                        dayItems.sortedBy { it.fromMinutes }.forEach { w ->
                            val s = students[w.studentId] ?: return@forEach
                            val row = LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
                                setPadding(dp(14), dp(12), dp(14), dp(12))
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = dp(8) }
                                setOnClickListener { dialog.dismiss(); onPick(s) }
                            }
                            row.addView(UiKit.infoRow(context, s.fullName(),
                                "${fmtMin(w.fromMinutes)}–${fmtMin(w.toMinutes)}", UiKit.ACCENT))
                            if (w.comment.isNotBlank()) {
                                row.addView(TextView(context).apply {
                                    text = w.comment; textSize = 13f
                                    setTextColor(UiKit.textHint(context))
                                })
                            }
                            card.addView(row)
                        }
                    }
                }
                card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(12) }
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

    private fun paintDay(btn: TextView, selected: Boolean, context: Context) {
        if (selected) {
            btn.background = UiKit.roundedInt(UiKit.accent(context), 10, context)
            btn.setTextColor(android.graphics.Color.WHITE)
            btn.setTypeface(null, Typeface.BOLD)
        } else {
            btn.background = UiKit.outlined(10, UiKit.textHint(context), context)
            btn.setTextColor(UiKit.textHint(context))
            btn.setTypeface(null, Typeface.NORMAL)
        }
    }
}