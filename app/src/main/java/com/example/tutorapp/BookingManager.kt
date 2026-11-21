package com.example.tutorapp

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.InputType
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Онлайн-запись: рабочие часы, свободные слоты, заявки, публичная ссылка.
 */
object BookingManager {

    private val DAY_NAMES = listOf("Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье")
    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun minutesOf(hhmm: String): Int {
        val p = hhmm.split(":")
        return (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
    }

    fun hhmm(min: Int): String = String.format(Locale.US, "%02d:%02d", min / 60, min % 60)

    fun dayIndex(dow: Int): Int = when (dow) {
        Calendar.MONDAY -> 0; Calendar.TUESDAY -> 1; Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3; Calendar.FRIDAY -> 4; Calendar.SATURDAY -> 5
        else -> 6
    }

    // ==================== РАБОЧИЕ ЧАСЫ ====================

    fun showWorkHours(context: Context, onDone: () -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        fun render() {
            card.removeAllViews()
            card.addView(UiKit.screenTitle(context, "Рабочие часы"))
            card.addView(TextView(context).apply {
                text = "Когда вы принимаете занятия. Пусто = выходной."
                textSize = 13f
                setTextColor(UiKit.textHint(context))
                setPadding(0, 0, 0, dp(12))
            })

            for (i in 0..6) {
                val value = AppSettings.bookingWorkHours(context, i)
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.roundedInt(UiKit.fieldBg(context), 12, context)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                    setOnClickListener { editDay(context, i) { render(); onDone() } }
                }
                row.addView(TextView(context).apply {
                    text = DAY_NAMES[i]
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(UiKit.textMain(context))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(TextView(context).apply {
                    text = value.ifBlank { "выходной" }
                    textSize = 14f
                    setTextColor(if (value.isBlank()) UiKit.textHint(context) else UiKit.accent(context))
                })
                card.addView(row)
            }

            card.addView(UiKit.secondaryButton(context, "Скопировать всем Пн–Пт") {
                val v = AppSettings.bookingWorkHours(context, 0)
                for (i in 0..4) AppSettings.setBookingWorkHours(context, i, v)
                render(); onDone()
                Toast.makeText(context, "Применено к Пн–Пт", Toast.LENGTH_SHORT).show()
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

        render()
        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun editDay(context: Context, dayIndex: Int, onDone: () -> Unit) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val current = AppSettings.bookingWorkHours(context, dayIndex)
        val from = if (current.isNotBlank()) current.substringBefore("-") else "15:00"
        val to = if (current.isNotBlank()) current.substringAfter("-") else "21:00"

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)

        card.addView(UiKit.screenTitle(context, DAY_NAMES[dayIndex]))

        val (fromRow, fromInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_recent_history, "Начало (ЧЧ:ММ)",
            InputType.TYPE_CLASS_DATETIME, initial = from
        )
        val (toRow, toInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_recent_history, "Окончание (ЧЧ:ММ)",
            InputType.TYPE_CLASS_DATETIME, initial = to
        )
        card.addView(fromRow); card.addView(toRow)

        val quick = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        listOf("09-15", "12-18", "15-21", "10-20").forEach { range ->
            quick.addView(TextView(context).apply {
                text = range.replace("-", "–")
                gravity = Gravity.CENTER
                textSize = 13f
                setTextColor(UiKit.accent(context))
                background = UiKit.outlined(10, UiKit.accent(context), context)
                setPadding(0, dp(9), 0, dp(9))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(4) }
                setOnClickListener {
                    fromInput.setText(range.substringBefore("-") + ":00")
                    toInput.setText(range.substringAfter("-") + ":00")
                }
            })
        }
        card.addView(quick)

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        buttons.addView(UiKit.secondaryButton(context, "Выходной") {
            AppSettings.setBookingWorkHours(context, dayIndex, "")
            dialog.dismiss(); onDone()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(8) }
        })
        buttons.addView(UiKit.primaryButton(context, "Сохранить") {
            val f = fromInput.text.toString().trim()
            val t = toInput.text.toString().trim()
            if (minutesOf(t) <= minutesOf(f)) {
                Toast.makeText(context, "Окончание должно быть позже начала", Toast.LENGTH_SHORT).show()
                return@primaryButton
            }
            AppSettings.setBookingWorkHours(context, dayIndex, "$f-$t")
            dialog.dismiss(); onDone()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(buttons)

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.92).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // ==================== СВОБОДНЫЕ СЛОТЫ ====================

    data class Slot(val date: String, val time: String, val dayIndex: Int)

    suspend fun freeSlots(context: Context, db: AppDatabase): List<Slot> {
        if (!AppSettings.bookingEnabled(context)) return emptyList()

        val slotMin = AppSettings.bookingSlotMinutes(context)
        val buffer = AppSettings.bookingBufferMinutes(context)
        val daysAhead = AppSettings.bookingDaysAhead(context)
        val minHours = AppSettings.bookingMinHoursAhead(context)
        val earliest = System.currentTimeMillis() + minHours * 3600_000L

        val today = Calendar.getInstance()
        val to = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, daysAhead) }
        val busy = db.lessonDao().getRange(fmt.format(today.time), fmt.format(to.time))
            .filter { it.status != 2 && !it.isDeleted }
        val pending = db.bookingRequestDao().getNew()

        val result = mutableListOf<Slot>()
        val cal = Calendar.getInstance()

        for (d in 0 until daysAhead) {
            val di = dayIndex(cal.get(Calendar.DAY_OF_WEEK))
            val hours = AppSettings.bookingWorkHours(context, di)
            if (hours.isBlank()) { cal.add(Calendar.DAY_OF_YEAR, 1); continue }

            val dateStr = fmt.format(cal.time)
            val startMin = minutesOf(hours.substringBefore("-"))
            val endMin = minutesOf(hours.substringAfter("-"))
            val dayBusy = busy.filter { it.date == dateStr }
            val dayPending = pending.filter { it.date == dateStr }

            var cursor = startMin
            while (cursor + slotMin <= endMin) {
                val slotEnd = cursor + slotMin
                val timeStr = hhmm(cursor)

                val slotStartMs = (cal.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, cursor / 60)
                    set(Calendar.MINUTE, cursor % 60)
                    set(Calendar.SECOND, 0)
                }.timeInMillis
                if (slotStartMs < earliest) { cursor += slotMin + buffer; continue }

                val conflict = dayBusy.any { l ->
                    cursor < l.endMinutes() + buffer && l.startMinutes() - buffer < slotEnd
                }
                val taken = dayPending.any { p ->
                    val pm = minutesOf(p.time)
                    cursor < pm + p.durationMinutes && pm < slotEnd
                }
                if (!conflict && !taken) result.add(Slot(dateStr, timeStr, di))
                cursor += slotMin + buffer
            }
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return result
    }

    suspend fun slotsText(context: Context, db: AppDatabase): String {
        val slots = freeSlots(context, db)
        if (slots.isEmpty()) return "Свободных слотов пока нет. Напишите мне, подберём время."

        val human = SimpleDateFormat("d MMMM (EEE)", Locale("ru"))
        val grouped = slots.groupBy { it.date }
        return buildString {
            appendLine("🗓 <b>Свободное время для занятий</b>")
            appendLine()
            grouped.entries.take(10).forEach { (date, list) ->
                val d = fmt.parse(date) ?: Date()
                appendLine("<b>${human.format(d)}</b>")
                appendLine(list.joinToString(", ") { it.time })
                appendLine()
            }
            append("Длительность: ${AppSettings.bookingSlotMinutes(context)} мин.\nНапишите удобное время — запишу.")
        }
    }

    // ==================== ЗАЯВКИ ====================

    fun showRequests(context: Context, db: AppDatabase, onDone: () -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        fun render() {
            card.removeAllViews()
            card.addView(UiKit.screenTitle(context, "Заявки на занятие"))

            CoroutineScope(Dispatchers.IO).launch {
                BookingSync.pullRequests(context, db)
                val list = db.bookingRequestDao().getNew()
                val slots = freeSlots(context, db)
                withContext(Dispatchers.Main) {
                    if (list.isEmpty()) {
                        card.addView(TextView(context).apply {
                            text = "Новых заявок нет\n\nСвободных слотов: ${slots.size}"
                            gravity = Gravity.CENTER
                            textSize = 14f
                            setTextColor(UiKit.textHint(context))
                            setPadding(0, dp(14), 0, dp(14))
                        })
                    } else {
                        list.forEach { req ->
                            val row = LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                background = UiKit.roundedInt(UiKit.warnBg(context), 14, context)
                                setPadding(dp(14), dp(12), dp(14), dp(12))
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = dp(8) }
                            }
                            row.addView(UiKit.infoRow(context, req.name,
                                "${UiKit.humanDate(req.date)} ${req.time}", UiKit.ORANGE))
                            if (req.phone.isNotBlank())
                                row.addView(UiKit.infoRow(context, "Телефон", req.phone))
                            if (req.messenger.isNotBlank())
                                row.addView(UiKit.infoRow(context, "Мессенджер", req.messenger))
                            if (req.comment.isNotBlank())
                                row.addView(TextView(context).apply {
                                    text = req.comment; textSize = 13f
                                    setTextColor(UiKit.textHint(context))
                                })

                            val btns = LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { topMargin = dp(10) }
                            }
                            btns.addView(UiKit.primaryButton(context, "Принять") {
                                CoroutineScope(Dispatchers.IO).launch {
                                    confirmRequest(context, db, req) { render(); onDone() }
                                }
                            }.apply {
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                                    .apply { marginEnd = dp(8) }
                            })
                            btns.addView(UiKit.secondaryButton(context, "Отклонить") {
                                CoroutineScope(Dispatchers.IO).launch {
                                    db.bookingRequestDao().setStatus(req.id, "rejected", 0, 0)
                                    withContext(Dispatchers.Main) { render(); onDone() }
                                }
                            }.apply {
                                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            })
                            row.addView(btns)
                            card.addView(row)
                        }
                    }

                    card.addView(UiKit.primaryButton(context, "🔗 Ссылка и публикация настроек") {
                        dialog.dismiss()
                        showLinkDialog(context, db, onDone)
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(10) }
                    })
                    card.addView(UiKit.primaryButton(context, "📤 Отправить свободные слоты") {
                        dialog.dismiss()
                        sendSlots(context, db)
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                    })
                    card.addView(UiKit.secondaryButton(context, "➕ Добавить заявку вручную") {
                        addRequestDialog(context, db) { render(); onDone() }
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                    })
                    card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                    })
                }
            }
        }

        render()
        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // ==================== ССЫЛКА И ПУБЛИКАЦИЯ ====================

    fun showLinkDialog(context: Context, db: AppDatabase, onDone: () -> Unit) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)

        card.addView(UiKit.screenTitle(context, "Публичная ссылка"))

        val statusText = TextView(context).apply {
            textSize = 13f
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        }
        card.addView(statusText)

        val (baseRow, baseInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit,
            "Адрес страницы (Netlify / свой хостинг)", InputType.TYPE_CLASS_TEXT,
            initial = AppSettings.bookingBaseUrl(context)
        )
        baseInput.hint = "https://имя.netlify.app"
        card.addView(baseRow)

        val (nameRow, nameInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_myplaces,
            "Ваше имя на странице", InputType.TYPE_CLASS_TEXT,
            initial = BookingSync.tutorName(context)
        )
        card.addView(nameRow)

        val linkView = TextView(context).apply {
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.accent(context))
            gravity = Gravity.CENTER
            background = UiKit.roundedInt(UiKit.fieldBg(context), 12, context)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setTextIsSelectable(true)
        }
        card.addView(linkView)

        fun refresh() {
            val base = baseInput.text.toString().trim()
            AppSettings.setBookingBaseUrl(context, base)
            val link = BookingSync.link(context)
            linkView.text = link.ifBlank { "Укажите адрес страницы выше" }
            statusText.text = "Эту ссылку отправляйте ученикам.\nТокен: ${BookingSync.token(context)}"
        }
        baseInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { refresh() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        refresh()

        card.addView(UiKit.primaryButton(context, "☁️ Опубликовать настройки на сервер") {
            BookingSync.setTutorName(context, nameInput.text.toString().trim())
            AppSettings.setBookingBaseUrl(context, baseInput.text.toString().trim())
            CoroutineScope(Dispatchers.IO).launch {
                val ok = BookingSync.publishConfig(context)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context,
                        if (ok) "✅ Настройки опубликованы" else "❌ Не удалось (проверьте Supabase в коде)",
                        Toast.LENGTH_LONG).show()
                    refresh(); onDone()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        row.addView(UiKit.secondaryButton(context, "📋 Копировать") {
            val link = BookingSync.link(context)
            if (link.isBlank()) {
                Toast.makeText(context, "Сначала укажите адрес", Toast.LENGTH_SHORT).show()
                return@secondaryButton
            }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("booking link", link))
            Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(8) }
        })
        row.addView(UiKit.secondaryButton(context, "🌐 Открыть") {
            val link = BookingSync.link(context)
            if (link.isBlank()) {
                Toast.makeText(context, "Сначала укажите адрес", Toast.LENGTH_SHORT).show()
                return@secondaryButton
            }
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(row)

        card.addView(UiKit.secondaryButton(context, "📨 Поделиться") {
            val link = BookingSync.link(context)
            if (link.isBlank()) {
                Toast.makeText(context, "Сначала укажите адрес", Toast.LENGTH_SHORT).show()
                return@secondaryButton
            }
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT,
                    "Здравствуйте! Записывайтесь на занятие самостоятельно:\n$link")
            }
            context.startActivity(Intent.createChooser(share, "Отправить ссылку"))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    // ==================== ПОДТВЕРЖДЕНИЕ ====================

    suspend fun confirmRequest(
        context: Context, db: AppDatabase, req: BookingRequestEntity, onDone: () -> Unit
    ) {
        val existing = db.studentDao().getAllStudentsOnce()
            .firstOrNull { it.fullName().equals(req.name, ignoreCase = true) && !it.isDeleted }
        val studentId = existing?.id ?: db.studentDao().insert(
            StudentEntity(
                name = req.name.substringBefore(" "),
                lastName = req.name.substringAfter(" ", ""),
                pricePerLesson = 0.0,
                phone = req.phone,
                createdAt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
                updatedAt = SyncQueueManager.nowIso()
            )
        )
        val lessonId = db.lessonDao().insertLesson(
            LessonEntity(
                studentId = studentId, studentIds = studentId.toString(),
                date = req.date, time = req.time,
                durationMinutes = req.durationMinutes,
                status = 0, note = req.comment,
                updatedAt = SyncQueueManager.nowIso()
            )
        )
        db.bookingRequestDao().setStatus(req.id, "confirmed", studentId, lessonId)
        db.studentDao().getStudentById(studentId)?.let {
            PriceManager.ensureHistory(db, it)
            SyncQueueManager.enqueueStudent(db, it)
        }
        db.lessonDao().getById(lessonId)?.let { SyncQueueManager.enqueueLesson(db, it) }

        withContext(Dispatchers.Main) {
            TodayWidgetProvider.refreshAll(context)
            Toast.makeText(context,
                if (existing == null) "Создан ученик и занятие" else "Занятие добавлено",
                Toast.LENGTH_LONG).show()
            onDone()
        }
    }

    private fun addRequestDialog(context: Context, db: AppDatabase, onDone: () -> Unit) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)

        card.addView(UiKit.screenTitle(context, "Новая заявка"))

        val (nameRow, nameInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_myplaces, "Имя", InputType.TYPE_CLASS_TEXT
        )
        val (phoneRow, phoneInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_call, "Телефон", InputType.TYPE_CLASS_PHONE
        )
        card.addView(nameRow); card.addView(phoneRow)

        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val humanFmt = SimpleDateFormat("d MMMM yyyy", Locale("ru"))
        val dateView = TextView(context).apply {
            text = humanFmt.format(cal.time)
            textSize = 16f; gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.accent(context))
            background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener {
                DatePickerDialog(context, { _, y, m, d ->
                    cal.set(y, m, d); this.text = humanFmt.format(cal.time)
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        card.addView(dateView)

        val (timeRow, timeInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_recent_history, "Время (ЧЧ:ММ)",
            InputType.TYPE_CLASS_DATETIME, initial = "18:00"
        )
        card.addView(timeRow)

        val (commentRow, commentInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit, "Комментарий", InputType.TYPE_CLASS_TEXT
        )
        card.addView(commentRow)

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
            val name = nameInput.text.toString().trim()
            if (name.isBlank()) {
                Toast.makeText(context, "Введите имя", Toast.LENGTH_SHORT).show()
                return@primaryButton
            }
            val req = BookingRequestEntity(
                name = name,
                phone = phoneInput.text.toString().trim(),
                date = fmt.format(cal.time),
                time = timeInput.text.toString().trim(),
                durationMinutes = AppSettings.bookingSlotMinutes(context),
                comment = commentInput.text.toString().trim(),
                createdAt = SyncQueueManager.nowIso()
            )
            dialog.dismiss()
            CoroutineScope(Dispatchers.IO).launch {
                db.bookingRequestDao().insert(req)
                withContext(Dispatchers.Main) {
                    if (AppSettings.bookingAutoConfirm(context)) {
                        val saved = db.bookingRequestDao().findBySlot(req.date, req.time)
                        if (saved != null) confirmRequest(context, db, saved, onDone) else onDone()
                    } else {
                        NotificationHelper.showInfo(context, "Новая заявка",
                            "$name · ${UiKit.humanDate(req.date)} ${req.time}",
                            "Заявка на занятие от $name\n${UiKit.humanDate(req.date)} в ${req.time}\n\nНастройки → Онлайн-запись → Заявки")
                        onDone()
                    }
                }
            }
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

    private fun sendSlots(context: Context, db: AppDatabase) {
        CoroutineScope(Dispatchers.IO).launch {
            val text = slotsText(context, db)
            val plain = text.replace("<b>", "").replace("</b>", "")
            withContext(Dispatchers.Main) {
                AlertDialog.Builder(context)
                    .setTitle("Свободные слоты")
                    .setMessage(plain)
                    .setPositiveButton("Отправить себе") { _, _ ->
                        CoroutineScope(Dispatchers.IO).launch {
                            MessengerDispatcher.sendToTutor(context, text)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "Отправлено", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .setNeutralButton("Скопировать") { _, _ ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("slots", plain))
                        Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Закрыть", null).show()
            }
        }
    }
}