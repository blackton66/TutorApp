package com.example.tutorapp

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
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
 * Ставки, действующие с определённой даты.
 * Нулевая ставка = «не задана» (плейсхолдер), перезаписывается задним числом.
 * Каждое изменение версионируется и синхронизируется с облаком.
 */
object PriceManager {

    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun today(): String = fmt.format(Date())

    // ================= ЯДРО =================

    /** Сохраняет ставку с меткой версии и кладёт в очередь синхронизации. */
    private suspend fun saveRate(db: AppDatabase, rate: PriceHistoryEntity): PriceHistoryEntity {
        val stamped = rate.copy(updatedAt = SyncQueueManager.nowIso())
        val id = if (stamped.id > 0) {
            db.priceHistoryDao().update(stamped)
            stamped.id
        } else {
            db.priceHistoryDao().insert(stamped)
        }
        val saved = db.priceHistoryDao().getById(id) ?: stamped.copy(id = id)
        SyncQueueManager.enqueuePrice(db, saved)
        return saved
    }

    suspend fun priceFor(db: AppDatabase, student: StudentEntity, date: String): Pair<Double, Double> {
        if (student.id <= 0) return student.pricePerLesson to student.effectiveGroupPrice()
        val h = db.priceHistoryDao().getForDate(student.id, date)
        return if (h != null) h.price to (if (h.groupPrice > 0) h.groupPrice else h.price)
        else student.pricePerLesson to student.effectiveGroupPrice()
    }

    suspend fun soloPrice(db: AppDatabase, student: StudentEntity, date: String): Double =
        priceFor(db, student, date).first

    suspend fun groupPrice(db: AppDatabase, student: StudentEntity, date: String): Double =
        priceFor(db, student, date).second

    /**
     * ПОЛНАЯ стоимость занятия по ставкам на дату (без учёта зафиксированной цены).
     * Для группы = сумма ставок всех участников.
     * Если ставки нулевые — берём вручную заданный общий итог группы.
     */
    suspend fun lessonTotal(db: AppDatabase, lesson: LessonEntity): Double {
        if (lesson.isPersonalEvent()) return 0.0
        val ids = lesson.getStudentIdList()
        if (ids.isEmpty()) return 0.0
        val parts = ids.mapNotNull { db.studentDao().getStudentById(it) }
        if (parts.isEmpty()) return 0.0
        val sum = if (lesson.isGroup || ids.size > 1) parts.sumOf { groupPrice(db, it, lesson.date) }
        else soloPrice(db, parts.first(), lesson.date)
        return if (sum > 0) sum else lesson.groupPriceTotal
    }

    /** Стоимость занятия целиком: сначала зафиксированная, иначе по ставкам на дату. */
    suspend fun lessonPrice(db: AppDatabase, lesson: LessonEntity): Double {
        if (lesson.priceAtDate > 0) return lesson.priceAtDate
        return lessonTotal(db, lesson)
    }

    /**
     * Доля КОНКРЕТНОГО ученика в занятии.
     * Главное правило: в группе каждый платит СВОЮ ставку, а не итог всего занятия.
     * Solo  — зафиксированная цена или индивидуальная ставка на дату.
     *.Group — личная групповая ставка на дату; если она не задана,
     *         делим общий итог поровну между участниками.
     */
    suspend fun lessonPriceForStudent(db: AppDatabase, lesson: LessonEntity, studentId: Long): Double {
        if (lesson.isPersonalEvent()) return 0.0
        val ids = lesson.getStudentIdList()
        if (studentId <= 0 || studentId !in ids) return 0.0
        val student = db.studentDao().getStudentById(studentId) ?: return 0.0

        if (!lesson.isGroup && ids.size <= 1) {
            return if (lesson.priceAtDate > 0) lesson.priceAtDate
            else soloPrice(db, student, lesson.date)
        }

        val own = groupPrice(db, student, lesson.date)
        if (own > 0) return own

        val total = if (lesson.groupPriceTotal > 0) lesson.groupPriceTotal else lesson.priceAtDate
        return if (total > 0) round2(total / ids.size) else 0.0
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0

    suspend fun ensureHistory(db: AppDatabase, student: StudentEntity, author: String = "телефон") {
        if (student.id <= 0) return
        if (db.priceHistoryDao().countFor(student.id) > 0) return
        saveRate(
            db,
            PriceHistoryEntity(
                studentId = student.id,
                price = student.pricePerLesson,
                groupPrice = student.groupPricePerLesson,
                validFrom = student.createdAt.ifBlank { today() },
                comment = "Начальная ставка",
                createdAt = today(),
                updatedBy = author
            )
        )
    }

    /**
     * Карточка → история.
     * Нулевые (незаданные) ставки перезаписываются задним числом,
     * реальные исторические — только с сегодня.
     */
    suspend fun syncRatesFromCard(db: AppDatabase, student: StudentEntity, author: String = "телефон"): Boolean {
        if (student.id <= 0) return false
        ensureHistory(db, student, author)
        val todayStr = today()
        val newPrice = student.pricePerLesson
        val newGroup = student.groupPricePerLesson
        var changed = false

        if (newPrice > 0) {
            db.priceHistoryDao().getByStudent(student.id)
                .filter { it.price == 0.0 }
                .forEach { z ->
                    saveRate(
                        db,
                        z.copy(
                            price = newPrice, groupPrice = newGroup, updatedBy = author,
                            comment = z.comment.ifBlank { "Ставка задана" }
                        )
                    )
                    changed = true
                }
        }

        val eff = db.priceHistoryDao().getForDate(student.id, todayStr)
        when {
            eff != null && eff.price == newPrice && eff.groupPrice == newGroup -> { /* без изменений */ }
            eff != null && eff.validFrom == todayStr -> {
                saveRate(db, eff.copy(price = newPrice, groupPrice = newGroup, updatedBy = author))
                changed = true
            }
            else -> {
                saveRate(
                    db,
                    PriceHistoryEntity(
                        studentId = student.id, price = newPrice, groupPrice = newGroup,
                        validFrom = todayStr, comment = "Изменение в карточке",
                        createdAt = todayStr, updatedBy = author
                    )
                )
                changed = true
            }
        }

        if (changed) {
            recalcFutureLessons(db, student.id)
            backfillZeroPrices(db, student.id)
        }
        return changed
    }

    /** Доначисляем цену проведённым занятиям, у которых она не зафиксирована. */
    suspend fun backfillZeroPrices(db: AppDatabase, studentId: Long) {
        db.lessonDao().getLessonsByStudent(studentId)
            .filter { !it.isDeleted && it.isBillable() && it.priceAtDate <= 0 }
            .forEach { l ->
                val p = lessonPrice(db, l)
                if (p > 0) {
                    val saved = l.copy(priceAtDate = p, updatedAt = SyncQueueManager.nowIso())
                    db.lessonDao().updateLesson(saved)
                    SyncQueueManager.enqueueLesson(db, saved)
                }
            }
    }

    /** Разовая сверка всех учеников + доначисление цен проведённым занятиям. */
    suspend fun repairFromCards(db: AppDatabase): Int {
        var changed = 0
        db.studentDao().getAllStudentsOnce()
            .filter { !it.isDeleted }
            .forEach { s ->
                if (syncRatesFromCard(db, s, "авто-починка")) changed++
                backfillZeroPrices(db, s.id)
            }
        return changed
    }

    /** Новая ставка с указанной даты. */
    suspend fun addRate(
        db: AppDatabase, student: StudentEntity,
        price: Double, groupPrice: Double, validFrom: String, comment: String,
        author: String = "телефон"
    ) {
        ensureHistory(db, student, author)
        saveRate(
            db,
            PriceHistoryEntity(
                studentId = student.id, price = price, groupPrice = groupPrice,
                validFrom = validFrom, comment = comment, createdAt = today(),
                updatedBy = author
            )
        )
        if (validFrom <= today()) {
            val eff = db.priceHistoryDao().getForDate(student.id, today())
            if (eff != null) {
                val updated = student.copy(
                    pricePerLesson = eff.price,
                    groupPricePerLesson = eff.groupPrice,
                    updatedAt = SyncQueueManager.nowIso()
                )
                db.studentDao().updateStudent(updated)
                SyncQueueManager.enqueueStudent(db, updated)
            }
        }
        recalcFutureLessons(db, student.id)
        backfillZeroPrices(db, student.id)
    }

    /**
     * Пересчёт стоимости будущих занятий.
     * ВАЖНО: в priceAtDate всегда пишется ИТОГ занятия (для группы — сумма участников),
     * а не ставка одного ученика. Доля ученика считается в lessonPriceForStudent().
     */
    suspend fun recalcFutureLessons(db: AppDatabase, studentId: Long) {
        if (db.studentDao().getStudentById(studentId) == null) return
        val todayStr = today()
        db.lessonDao().getLessonsByStudent(studentId)
            .filter { it.date >= todayStr && it.status == 0 && !it.isDeleted }
            .forEach { l ->
                val p = lessonTotal(db, l)
                if (l.priceAtDate != p) {
                    val saved = l.copy(priceAtDate = p, updatedAt = SyncQueueManager.nowIso())
                    db.lessonDao().updateLesson(saved)
                    SyncQueueManager.enqueueLesson(db, saved)
                }
            }
    }

    /** Фиксация цены при проведении. */
    suspend fun freezeLessonPrice(db: AppDatabase, lesson: LessonEntity) {
        if (lesson.priceAtDate > 0) return
        val p = lessonPrice(db, lesson)
        if (p > 0) {
            val saved = lesson.copy(priceAtDate = p, updatedAt = SyncQueueManager.nowIso())
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
        }
    }

    // ================= UI: ИЗМЕНЕНИЕ СТАВКИ =================

    fun showChangeDialog(context: Context, db: AppDatabase, student: StudentEntity, onDone: () -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            ensureHistory(db, student)
            val current = db.priceHistoryDao().getForDate(student.id, today())
            withContext(Dispatchers.Main) { changeDialog(context, db, student, current, onDone) }
        }
    }

    private fun changeDialog(
        context: Context, db: AppDatabase, student: StudentEntity,
        current: PriceHistoryEntity?, onDone: () -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)

        card.addView(UiKit.screenTitle(context, "Изменить ставку"))
        card.addView(TextView(context).apply {
            text = student.fullName()
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        info.addView(UiKit.infoRow(context, "Текущая ставка",
            UiKit.money(current?.price ?: student.pricePerLesson)))
        info.addView(UiKit.infoRow(context, "В группе",
            UiKit.money(current?.groupPrice?.takeIf { it > 0 } ?: student.effectiveGroupPrice())))
        if (current != null) {
            info.addView(UiKit.infoRow(context, "Действует с", UiKit.humanDate(current.validFrom)))
        }
        card.addView(info)

        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val humanFmt = SimpleDateFormat("dd.MM.yyyy", Locale("ru"))

        val (priceRow, priceInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_gallery, "Новая индивидуальная ставка",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = fmtNum(current?.price ?: student.pricePerLesson), suffix = "₽"
        )
        val (groupRow, groupInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_myplaces, "Новая групповая ставка",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = fmtNum(current?.groupPrice ?: student.groupPricePerLesson), suffix = "₽"
        )
        card.addView(priceRow); card.addView(groupRow)

        card.addView(UiKit.sectionTitle(context, "Применить с даты"))
        val dateView = TextView(context).apply {
            text = humanFmt.format(cal.time)
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(UiKit.accent(context))
            background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
            setPadding(dp(12), dp(14), dp(12), dp(14))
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

        val quickRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        listOf("Сегодня" to 0, "С завтра" to 1, "С 1 числа" to -1).forEach { (label, mode) ->
            quickRow.addView(TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 13f
                setTextColor(UiKit.accent(context))
                background = UiKit.outlined(12, UiKit.accent(context), context)
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(6) }
                setOnClickListener {
                    cal.time = Date()
                    when (mode) {
                        0 -> {}
                        1 -> cal.add(Calendar.DAY_OF_YEAR, 1)
                        else -> { cal.add(Calendar.MONTH, 1); cal.set(Calendar.DAY_OF_MONTH, 1) }
                    }
                    dateView.text = humanFmt.format(cal.time)
                }
            })
        }
        card.addView(quickRow)

        val (commentRow, commentInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit,
            "Причина (необязательно)", InputType.TYPE_CLASS_TEXT
        )
        card.addView(commentRow)

        card.addView(TextView(context).apply {
            text = "Прошлые занятия сохранят свою стоимость. Будущие пересчитаются по новой ставке."
            textSize = 12f
            setTextColor(UiKit.textHint(context))
            setPadding(0, dp(4), 0, dp(8))
        })

        val errorText = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.parseColor(UiKit.RED))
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
        buttons.addView(UiKit.primaryButton(context, "Сохранить") {
            val p = priceInput.text.toString().replace(',', '.').toDoubleOrNull()
            val g = groupInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            if (p == null || p < 0) {
                errorText.text = "Введите корректную ставку"
                errorText.visibility = android.view.View.VISIBLE
                return@primaryButton
            }
            val from = fmt.format(cal.time)
            val comment = commentInput.text.toString().trim()
            dialog.dismiss()
            CoroutineScope(Dispatchers.IO).launch {
                addRate(db, student, p, g, from, comment)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context,
                        "Ставка ${UiKit.money(p)} с ${UiKit.humanDate(from)}",
                        Toast.LENGTH_LONG).show()
                    onDone()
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

    // ================= UI: ИСТОРИЯ СТАВОК =================

    fun showHistory(context: Context, db: AppDatabase, student: StudentEntity, onDone: () -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        card.addView(UiKit.screenTitle(context, "История ставок"))
        card.addView(TextView(context).apply {
            text = student.fullName()
            textSize = 15f; gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        CoroutineScope(Dispatchers.IO).launch {
            ensureHistory(db, student)
            val list = db.priceHistoryDao().getByStudent(student.id)
            withContext(Dispatchers.Main) {
                val todayStr = today()
                list.forEachIndexed { i, h ->
                    val isCurrent = h.validFrom <= todayStr && (i == 0 || list[i - 1].validFrom > todayStr)
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        background = UiKit.roundedInt(
                            if (isCurrent) UiKit.successBg(context) else UiKit.fieldBg(context), 14, context)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(8) }
                    }
                    row.addView(UiKit.infoRow(context,
                        if (isCurrent) "✅ Действует сейчас" else "С ${UiKit.humanDate(h.validFrom)}",
                        UiKit.money(h.price), if (isCurrent) UiKit.GREEN else UiKit.ACCENT))
                    if (h.groupPrice > 0) {
                        row.addView(UiKit.infoRow(context, "В группе", UiKit.money(h.groupPrice)))
                    }
                    if (h.updatedBy.isNotBlank()) {
                        row.addView(UiKit.infoRow(context, "Автор", h.updatedBy))
                    }
                    if (h.comment.isNotBlank()) {
                        row.addView(TextView(context).apply {
                            text = h.comment; textSize = 12f
                            setTextColor(UiKit.textHint(context))
                        })
                    }
                    if (list.size > 1) {
                        row.addView(UiKit.secondaryButton(context, "Удалить запись") {
                            AlertDialog.Builder(context)
                                .setTitle("Удалить запись истории?")
                                .setMessage("Ставка ${UiKit.money(h.price)} с ${UiKit.humanDate(h.validFrom)}")
                                .setPositiveButton("Удалить") { _, _ ->
                                    CoroutineScope(Dispatchers.IO).launch {
                                        val stamp = SyncQueueManager.nowIso()
                                        db.priceHistoryDao().markDeleted(h.id, stamp)
                                        db.priceHistoryDao().getById(h.id)?.let {
                                            SyncQueueManager.enqueuePrice(db, it)
                                        }
                                        backfillZeroPrices(db, student.id)
                                        withContext(Dispatchers.Main) {
                                            dialog.dismiss()
                                            showHistory(context, db, student, onDone)
                                        }
                                    }
                                }.setNegativeButton("Отмена", null).show()
                        }.apply {
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(8) }
                        })
                    }
                    card.addView(row)
                }

                card.addView(UiKit.primaryButton(context, "➕ Изменить ставку") {
                    dialog.dismiss(); showChangeDialog(context, db, student, onDone)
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
        }

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun fmtNum(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
}