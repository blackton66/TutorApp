package com.example.tutorapp

import android.app.AlertDialog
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
import org.json.JSONObject

/**
 * Экран разрешения конфликтов синхронизации.
 * Служебные колонки (updated_by, birth_date, updated_at, created_at) расхождением
 * не считаются: локальная сущность их не хранит, поэтому они всегда «пусты» на телефоне.
 */
object ConflictResolver {

    private val SERVICE_KEYS = setOf("updated_by", "birth_date", "updated_at", "created_at")

    private val LABELS = mapOf(
        "name" to "Имя", "last_name" to "Фамилия", "phone" to "Телефон",
        "parent_name" to "Родитель", "price_per_lesson" to "Ставка",
        "group_price_per_lesson" to "Групповая ставка",
        "total_lessons_paid" to "Оплачено занятий", "total_lessons_spent" to "Проведено",
        "is_archived" to "В архиве", "is_deleted" to "Удалено",
        "frozen_until" to "Заморожен до",
        "date" to "Дата", "time" to "Время", "duration_minutes" to "Длительность",
        "status" to "Статус", "note" to "Заметка", "group_name" to "Группа",
        "student_ids" to "Состав", "topic" to "Тема", "homework" to "ДЗ",
        "grade" to "Оценка", "price_at_date" to "Стоимость",
        "amount" to "Сумма", "lessons_count" to "Занятий", "type" to "Способ",
        "comment" to "Комментарий", "kind" to "Тип операции",
        "valid_until" to "Действует до", "reason" to "Причина"
    )

    private fun tableLabel(t: String) = when (t) {
        "students" -> "Ученик"
        "lessons" -> "Занятие"
        "payments" -> "Платёж"
        else -> t
    }

    private fun statusLabel(v: String) = when (v) {
        "0" -> "Запланировано"; "1" -> "Проведено"
        "2" -> "Отменено"; "3" -> "Отменено поздно"; "4" -> "Личное событие"
        else -> v
    }

    private fun pretty(key: String, value: String?): String {
        if (value.isNullOrBlank() || value == "null") return "—"
        return when (key) {
            "status" -> statusLabel(value)
            "is_archived", "is_deleted", "homework_sent", "journal_enabled" ->
                if (value == "true") "да" else "нет"
            "date", "valid_until", "frozen_until" ->
                if (value.length == 10) UiKit.humanDate(value) else value
            "price_per_lesson", "group_price_per_lesson", "amount", "price_at_date" ->
                value.toDoubleOrNull()?.let { UiKit.money(it) } ?: value
            else -> value
        }
    }

    /** Авто-закрытие ложных конфликтов: расхождения только в служебных колонках. */
    suspend fun autoResolveServiceOnly(db: AppDatabase): Int {
        val list = db.syncConflictDao().getUnresolved()
        var n = 0
        list.forEach { c ->
            if (countDiffs(c) == 0) {
                applyResolution(db, c, "remote")
                n++
            }
        }
        return n
    }

    fun showList(context: Context, db: AppDatabase, onResolved: () -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        card.addView(UiKit.screenTitle(context, "Конфликты данных"))

        CoroutineScope(Dispatchers.IO).launch {
            autoResolveServiceOnly(db)
            val list = db.syncConflictDao().getUnresolved()
            withContext(Dispatchers.Main) {
                if (list.isEmpty()) {
                    card.addView(TextView(context).apply {
                        text = "✅ Конфликтов нет\n\nВсе данные синхронизированы."
                        gravity = Gravity.CENTER
                        textSize = 15f
                        setTextColor(UiKit.textHint(context))
                        setPadding(0, dp(16), 0, dp(16))
                    })
                } else {
                    card.addView(TextView(context).apply {
                        text = "Найдено расхождений: ${list.size}\nВыберите, какая версия верна."
                        textSize = 13f
                        setTextColor(UiKit.textHint(context))
                        setPadding(0, 0, 0, dp(12))
                    })
                    list.forEach { c ->
                        val row = LinearLayout(context).apply {
                            orientation = LinearLayout.VERTICAL
                            background = UiKit.roundedInt(UiKit.warnBg(context), 14, context)
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { bottomMargin = dp(8) }
                            setOnClickListener {
                                dialog.dismiss()
                                showDetail(context, db, c) {
                                    onResolved()
                                    showList(context, db, onResolved)
                                }
                            }
                        }
                        row.addView(UiKit.infoRow(context,
                            "${tableLabel(c.tableName)} #${c.entityId}",
                            "различий: ${countDiffs(c)}", UiKit.ORANGE))
                        row.addView(TextView(context).apply {
                            text = "📱 ${fmtTime(c.localUpdatedAt)}  ·  ☁️ ${fmtTime(c.remoteUpdatedAt)}"
                            textSize = 12f
                            setTextColor(UiKit.textHint(context))
                        })
                        row.addView(TextView(context).apply {
                            text = "Нажмите, чтобы сравнить"
                            textSize = 12f
                            setTypeface(typeface, Typeface.BOLD)
                            setTextColor(UiKit.accent(context))
                            setPadding(0, dp(6), 0, 0)
                        })
                        card.addView(row)
                    }
                    card.addView(UiKit.secondaryButton(context, "Отклонить все (оставить телефон)") {
                        AlertDialog.Builder(context)
                            .setTitle("Отклонить все конфликты?")
                            .setMessage("Для всех записей будет оставлена локальная версия и она уйдёт в облако.")
                            .setPositiveButton("Применить") { _, _ ->
                                CoroutineScope(Dispatchers.IO).launch {
                                    list.forEach { applyResolution(db, it, "local") }
                                    withContext(Dispatchers.Main) {
                                        dialog.dismiss(); onResolved()
                                        Toast.makeText(context, "Оставлены локальные версии", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }.setNegativeButton("Отмена", null).show()
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(10) }
                    })
                }
                card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(8) }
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

    private fun showDetail(
        context: Context, db: AppDatabase, conflict: SyncConflictEntity, onDone: () -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)

        val local = JSONObject(conflict.localJson)
        val remote = JSONObject(conflict.remoteJson)

        card.addView(UiKit.screenTitle(context, tableLabel(conflict.tableName)))
        card.addView(TextView(context).apply {
            text = "Запись #${conflict.entityId}\nИзменена и на телефоне, и в облаке"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        val remoteAuthor = remote.optString("updated_by", "")
        card.addView(UiKit.infoRow(context, "Автор локальной версии", DeviceIdentity.tag(context)))
        if (remoteAuthor.isNotBlank()) {
            card.addView(UiKit.infoRow(context, "Автор облачной версии", remoteAuthor))
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        header.addView(TextView(context).apply {
            text = "Поле"
            textSize = 12f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.textHint(context))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(context).apply {
            text = "📱 Телефон"
            textSize = 12f; setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(UiKit.accent(context))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
        })
        header.addView(TextView(context).apply {
            text = "☁️ Облако"
            textSize = 12f; setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(UiKit.PURPLE))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
        })
        card.addView(header)

        val keys = mutableSetOf<String>()
        local.keys().forEach { keys.add(it) }
        remote.keys().forEach { keys.add(it) }
        val skip = setOf(
            "id", "student_id", "series_id", "repeat_rule", "is_auto_generated",
            "refund_of_id", "booking_token",
            "parent_telegram_chat_id", "student_telegram_chat_id",
            "parent_max_chat_id", "student_max_chat_id", "private_note",
            "updated_by", "birth_date", "updated_at", "created_at"
        )
        keys.filter { !skip.contains(it) }.sortedBy { LABELS[it] ?: it }.forEach { key ->
            val lv = local.opt(key)?.toString()
            val rv = remote.opt(key)?.toString()
            val differs = lv != rv
            if (!differs && (lv.isNullOrBlank() || lv == "null" || lv == "0" || lv == "false")) return@forEach
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                if (differs) background = UiKit.roundedInt(UiKit.warnBg(context), 8, context)
                setPadding(dp(6), dp(7), dp(6), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(3) }
            }
            row.addView(TextView(context).apply {
                text = LABELS[key] ?: key
                textSize = 12f
                setTypeface(null, if (differs) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (differs) UiKit.textMain(context) else UiKit.textHint(context))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(context).apply {
                text = pretty(key, lv)
                textSize = 12f; gravity = Gravity.CENTER
                setTypeface(null, if (differs) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (differs) UiKit.accent(context) else UiKit.textHint(context))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
            })
            row.addView(TextView(context).apply {
                text = pretty(key, rv)
                textSize = 12f; gravity = Gravity.CENTER
                setTypeface(null, if (differs) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (differs) Color.parseColor(UiKit.PURPLE) else UiKit.textHint(context))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
            })
            card.addView(row)
        }

        card.addView(TextView(context).apply {
            text = "📱 изменено: ${fmtTime(conflict.localUpdatedAt)}\n☁️ изменено: ${fmtTime(conflict.remoteUpdatedAt)}"
            textSize = 12f
            setTextColor(UiKit.textHint(context))
            setPadding(0, dp(10), 0, dp(10))
        })

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        buttons.addView(UiKit.primaryButton(context, "📱 Оставить версию телефона") {
            dialog.dismiss()
            CoroutineScope(Dispatchers.IO).launch {
                applyResolution(db, conflict, "local")
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Локальная версия отправится в облако", Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })
        buttons.addView(UiKit.primaryButton(context, "☁️ Взять версию из облака") {
            dialog.dismiss()
            CoroutineScope(Dispatchers.IO).launch {
                applyResolution(db, conflict, "remote")
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Облачная версия применена", Toast.LENGTH_SHORT).show()
                    onDone()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })
        buttons.addView(UiKit.secondaryButton(context, "Решить позже") { dialog.dismiss(); onDone() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
        card.addView(buttons)

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private suspend fun applyResolution(db: AppDatabase, c: SyncConflictEntity, resolution: String) {
        val json = if (resolution == "local") JSONObject(c.localJson) else JSONObject(c.remoteJson)
        val stamp = SyncQueueManager.nowIso()
        when (c.tableName) {
            "students" -> {
                val s = studentFromJson(json, stamp)
                db.studentDao().insert(s)
                if (resolution == "local") SyncQueueManager.enqueueStudent(db, s)
            }
            "lessons" -> {
                val l = lessonFromJson(json, stamp)
                // записи может не быть локально (создана на ПК) — тогда вставляем, а не обновляем
                if (db.lessonDao().getById(l.id) == null) db.lessonDao().insertLesson(l)
                else db.lessonDao().updateLesson(l)
                if (resolution == "local") SyncQueueManager.enqueueLesson(db, l)
            }
            "payments" -> {
                val p = paymentFromJson(json, stamp)
                if (db.paymentDao().getById(p.id) == null) db.paymentDao().insert(p)
                else db.paymentDao().update(p)
                if (resolution == "local") SyncQueueManager.enqueuePayment(db, p)
            }
        }
        db.syncConflictDao().resolve(c.id, resolution)
        BalanceCalculator.recalculateAll(db)
    }

    private fun studentFromJson(o: JSONObject, stamp: String) = StudentEntity(
        id = o.optLong("id"),
        name = o.optString("name"),
        lastName = o.optString("last_name"),
        parentName = o.optString("parent_name"),
        phone = o.optString("phone"),
        pricePerLesson = o.optDouble("price_per_lesson", 0.0),
        groupPricePerLesson = o.optDouble("group_price_per_lesson", 0.0),
        totalLessonsPaid = o.optInt("total_lessons_paid", 0),
        totalLessonsSpent = o.optInt("total_lessons_spent", 0),
        isArchived = o.optBoolean("is_archived", false),
        isDeleted = o.optBoolean("is_deleted", false),
        parentTelegramChatId = o.optString("parent_telegram_chat_id"),
        studentTelegramChatId = o.optString("student_telegram_chat_id"),
        parentMaxChatId = o.optString("parent_max_chat_id"),
        studentMaxChatId = o.optString("student_max_chat_id"),
        frozenUntil = o.optString("frozen_until"),
        createdAt = o.optString("created_at"),
        journalEnabled = o.optBoolean("journal_enabled", false),
        bookingToken = o.optString("booking_token"),
        updatedAt = stamp
    )

    private fun lessonFromJson(o: JSONObject, stamp: String) = LessonEntity(
        id = o.optLong("id"),
        studentId = o.optLong("student_id"),
        studentIds = o.optString("student_ids"),
        date = o.optString("date"),
        time = o.optString("time"),
        durationMinutes = o.optInt("duration_minutes", 60),
        isGroup = o.optBoolean("is_group", false),
        groupName = o.optString("group_name").ifBlank { null },
        status = o.optInt("status", 0),
        note = o.optString("note"),
        repeatRule = o.optString("repeat_rule"),
        seriesId = o.optString("series_id"),
        isAutoGenerated = o.optBoolean("is_auto_generated", false),
        groupPriceTotal = o.optDouble("group_price_total", 0.0),
        isDeleted = o.optBoolean("is_deleted", false),
        topic = o.optString("topic"),
        homework = o.optString("homework"),
        grade = o.optInt("grade", 0),
        privateNote = o.optString("private_note"),
        homeworkSent = o.optBoolean("homework_sent", false),
        priceAtDate = o.optDouble("price_at_date", 0.0),
        updatedAt = stamp
    )

    private fun paymentFromJson(o: JSONObject, stamp: String) = PaymentEntity(
        id = o.optLong("id"),
        studentId = o.optLong("student_id"),
        amount = o.optDouble("amount", 0.0),
        lessonsCount = o.optInt("lessons_count", 0),
        type = o.optString("type", "CASH"),
        date = o.optString("date"),
        comment = o.optString("comment"),
        kind = o.optString("kind", "PAYMENT"),
        refundOfId = o.optLong("refund_of_id", 0),
        reason = o.optString("reason"),
        validUntil = o.optString("valid_until"),
        expiredLessons = o.optInt("expired_lessons", 0),
        isDeleted = o.optBoolean("is_deleted", false),
        updatedAt = stamp
    )

    /** Число содержательных различий: служебные колонки не учитываются. */
    private fun countDiffs(c: SyncConflictEntity): Int {
        val l = JSONObject(c.localJson)
        val r = JSONObject(c.remoteJson)
        val keys = mutableSetOf<String>()
        l.keys().forEach { keys.add(it) }
        r.keys().forEach { keys.add(it) }
        return keys.count { k ->
            !SERVICE_KEYS.contains(k) && l.opt(k)?.toString() != r.opt(k)?.toString()
        }
    }

    private fun fmtTime(iso: String): String = DateFmt.dateTime(iso)
}