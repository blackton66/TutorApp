package com.example.tutorapp

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Формирование отчётов для мессенджеров.
 * Состав блоков настраивается в Настройках → Отчёты.
 */
object ReminderBuilder {

    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val humanFmt = SimpleDateFormat("d MMMM (EEE)", Locale("ru"))

    private fun today(): String = fmt.format(Date())
    private fun esc(s: String) = TelegramNotifier.esc(s)
    private fun money(v: Double) = UiKit.money(v)
    private fun stars(grade: Int): String =
        if (grade <= 0) "" else "⭐".repeat(grade.coerceIn(1, 5))

    /** Полный отчёт по ученику с учётом настроек блоков. */
    suspend fun forStudent(
        db: AppDatabase,
        student: StudentEntity,
        context: Context? = null,
        forStudentRecipient: Boolean = false
    ): String {
        val ctx = context
        val showContacts = ctx?.let { AppSettings.reportShowContacts(it) } ?: true
        val showPrices = ctx?.let { AppSettings.reportShowPrices(it) } ?: true
        val showSubs = ctx?.let { AppSettings.reportShowSubscription(it) } ?: true
        var showFinance = ctx?.let { AppSettings.reportShowFinance(it) } ?: true
        val showLast = ctx?.let { AppSettings.reportShowLastLesson(it) } ?: true
        val showUpcoming = ctx?.let { AppSettings.reportShowUpcoming(it) } ?: true
        val showStats = ctx?.let { AppSettings.reportShowStats(it) } ?: false
        val journalOn = ctx?.let { AppSettings.journalEnabled(it) } ?: false
        val gradesOn = ctx?.let { AppSettings.journalGradesEnabled(it) } ?: true

        if (forStudentRecipient && ctx != null && AppSettings.reportHideFinanceFromStudent(ctx)) {
            showFinance = false
        }

        val balance = BalanceCalculator.forStudent(db, student)
        val payments = db.paymentDao().getPaymentsByStudentOnce(student.id)
        val lessons = db.lessonDao().getLessonsByStudent(student.id)
        val todayStr = today()

        val soloPrice = PriceManager.soloPrice(db, student, todayStr)
        val groupPrice = PriceManager.groupPrice(db, student, todayStr)

        val sb = StringBuilder()
        sb.appendLine("📊 <b>ОТЧЁТ ПО УЧЕНИКУ</b>")
        sb.appendLine()

        // === ДАННЫЕ ===
        if (showContacts) {
            sb.appendLine("👤 Ученик: <b>${esc(student.fullName())}</b>")
            if (student.parentName.isNotBlank())
                sb.appendLine("👨‍👩‍👦 Родитель: ${esc(student.parentName)}")
            if (student.phone.isNotBlank())
                sb.appendLine("📱 Телефон: ${esc(student.phone)}")
            sb.appendLine()
        } else {
            sb.appendLine("👤 <b>${esc(student.fullName())}</b>")
            sb.appendLine()
        }

        // === СТАВКИ ===
        if (showPrices) {
            sb.appendLine("💰 <b>СТАВКИ</b>")
            sb.appendLine("Индивидуально: ${money(soloPrice)}")
            sb.appendLine("В группе: ${money(groupPrice)}")
            val history = db.priceHistoryDao().getByStudent(student.id)
            if (history.size > 1) {
                val prev = history.getOrNull(1)
                if (prev != null) sb.appendLine("<i>до ${UiKit.humanDate(history[0].validFrom)}: ${money(prev.price)}</i>")
            }
            sb.appendLine()
        }

        // === АБОНЕМЕНТ ===
        if (showSubs) {
            sb.appendLine("🎫 <b>АБОНЕМЕНТ</b>")
            sb.appendLine("Оплачено занятий: ${balance.paidLessons}")
            sb.appendLine("Проведено занятий: ${balance.conductedLessons}")
            val rem = balance.remainingLessons
            if (rem >= 0) sb.appendLine("Остаток: <b>$rem</b> зан.")
            else sb.appendLine("🔴 Долг: <b>${-rem}</b> зан.")
            if (balance.expiredLessons > 0)
                sb.appendLine("Сгорело по сроку: ${balance.expiredLessons} зан.")

            val withExpiry = payments.filter { it.validUntil.isNotBlank() && !it.isRefund() }
                .sortedBy { it.validUntil }
            val active = withExpiry.firstOrNull { it.validUntil >= todayStr }
            if (active != null) {
                val daysLeft = ((fmt.parse(active.validUntil)?.time ?: 0L) - System.currentTimeMillis()) / 86400000L
                sb.appendLine("Действует до: <b>${UiKit.humanDate(active.validUntil)}</b> (${daysLeft + 1} дн.)")
            } else if (withExpiry.isNotEmpty()) {
                sb.appendLine("⌛ Срок абонемента истёк ${UiKit.humanDate(withExpiry.last().validUntil)}")
            }
            if (student.isFrozen(todayStr))
                sb.appendLine("❄️ Заморожен до ${UiKit.humanDate(student.frozenUntil)}")
            sb.appendLine()
        }

        // === ФИНАНСЫ ===
        if (showFinance) {
            val gross = payments.filter { !it.isRefund() && !it.isAdjustment() }.sumOf { it.amount }
            val refunds = payments.filter { it.isRefund() }.sumOf { -it.amount }
            val conductedCost = lessons.filter { it.isBillable() }
                .sumOf { l -> if (l.priceAtDate > 0) l.priceAtDate else PriceManager.lessonPrice(db, l) }
            val moneyBalance = balance.remainingLessons * soloPrice

            sb.appendLine("💵 <b>ФИНАНСЫ</b>")
            sb.appendLine("Внесено всего: ${money(gross)}")
            if (refunds > 0) sb.appendLine("Возвращено: ${money(refunds)}")
            sb.appendLine("Стоимость проведённых: ${money(conductedCost)}")
            when {
                moneyBalance > 0 -> sb.appendLine("Баланс: <b>+${money(moneyBalance)}</b> (предоплата)")
                moneyBalance < 0 -> sb.appendLine("🔴 Задолженность: <b>${money(-moneyBalance)}</b>")
                else -> sb.appendLine("Баланс: 0 ₽")
            }
            sb.appendLine()
        }

        // === ПОСЛЕДНЕЕ ЗАНЯТИЕ ===
        if (showLast) {
            val last = lessons.filter { it.isBillable() && it.date <= todayStr }
                .maxByOrNull { it.date + it.time }
            if (last != null) {
                sb.appendLine("📚 <b>ПОСЛЕДНЕЕ ЗАНЯТИЕ</b>")
                sb.appendLine("${UiKit.humanDate(last.date)}, ${last.time} · ${last.durationMinutes} мин")
                if (journalOn) {
                    if (last.topic.isNotBlank()) sb.appendLine("Тема: ${esc(last.topic)}")
                    if (gradesOn && last.grade > 0) sb.appendLine("Оценка: ${stars(last.grade)}")
                    if (last.homework.isNotBlank()) sb.appendLine("📝 ДЗ: ${esc(last.homework)}")
                }
                sb.appendLine()
            }
        }

        // === БЛИЖАЙШИЕ ===
        if (showUpcoming) {
            val upcoming = lessons.filter { it.status == 0 && it.date >= todayStr }
                .sortedBy { it.date + it.time }.take(3)
            if (upcoming.isNotEmpty()) {
                sb.appendLine("🗓 <b>БЛИЖАЙШИЕ ЗАНЯТИЯ</b>")
                upcoming.forEach { l ->
                    val d = fmt.parse(l.date) ?: Date()
                    val kind = if (l.isGroup) (l.groupName ?: "группа") else "индивидуально"
                    sb.appendLine("${humanFmt.format(d)} ${l.time} — $kind")
                }
                sb.appendLine()
            }
        }

        // === СТАТИСТИКА ===
        if (showStats) {
            val monthStart = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
            val from = fmt.format(monthStart.time)
            val monthLessons = lessons.filter { it.date >= from && it.date <= todayStr }
            val conducted = monthLessons.count { it.isBillable() }
            val cancelled = monthLessons.count { it.status == 2 }
            val late = monthLessons.count { it.status == 3 }
            val hours = monthLessons.filter { it.isBillable() }.sumOf { it.durationMinutes } / 60.0
            val total = conducted + cancelled + late
            val attendance = if (total > 0) conducted * 100 / total else 100

            sb.appendLine("📈 <b>ЗА МЕСЯЦ</b>")
            sb.appendLine("Занятий: $conducted · ${String.format("%.1f", hours)} ч")
            sb.appendLine("Посещаемость: $attendance%")
            if (late > 0) sb.appendLine("Отменено поздно: $late")
            if (cancelled > 0) sb.appendLine("Отменено бесплатно: $cancelled")
            sb.appendLine()
        }

        sb.append("<i>Обновлено: ${SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())}</i>")
        return sb.toString().trim()
    }

    /** Сообщение о проведении занятия. */
    suspend fun conductedMessage(db: AppDatabase, student: StudentEntity, lesson: LessonEntity, context: Context?): String {
        val journalOn = context?.let { AppSettings.journalEnabled(it) } ?: false
        val gradesOn = context?.let { AppSettings.journalGradesEnabled(it) } ?: true
        val balance = BalanceCalculator.forStudent(db, student)
        val rem = balance.remainingLessons

        return buildString {
            appendLine("✅ <b>Занятие проведено</b>")
            appendLine()
            appendLine("Ученик: ${esc(student.fullName())}")
            appendLine("Дата: ${UiKit.humanDate(lesson.date)} в ${lesson.time}")
            appendLine("Длительность: ${lesson.durationMinutes} мин")
            if (journalOn && lesson.topic.isNotBlank()) appendLine("Тема: ${esc(lesson.topic)}")
            if (journalOn && gradesOn && lesson.grade > 0) appendLine("Оценка: ${stars(lesson.grade)}")
            appendLine()
            if (rem >= 0) appendLine("Остаток абонемента: <b>$rem</b> зан.")
            else appendLine("🔴 Долг: <b>${-rem}</b> зан. (${UiKit.money(-rem * student.pricePerLesson)})")
            if (journalOn && lesson.homework.isNotBlank()) {
                appendLine()
                appendLine("📝 <b>Домашнее задание:</b>")
                appendLine(esc(lesson.homework))
            }
        }.trim()
    }

    /** Отдельное сообщение с ДЗ. */
    suspend fun homeworkMessage(db: AppDatabase, student: StudentEntity, lesson: LessonEntity): String {
        val next = db.lessonDao().getLessonsByStudent(student.id)
            .filter { it.status == 0 && it.date > lesson.date }
            .minByOrNull { it.date + it.time }

        return buildString {
            appendLine("📝 <b>ДОМАШНЕЕ ЗАДАНИЕ</b>")
            appendLine()
            appendLine("Ученик: ${esc(student.fullName())}")
            appendLine("Занятие: ${UiKit.humanDate(lesson.date)}")
            if (lesson.topic.isNotBlank()) appendLine("Тема: ${esc(lesson.topic)}")
            appendLine()
            appendLine("<b>Задание:</b>")
            appendLine(esc(lesson.homework))
            if (next != null) {
                appendLine()
                appendLine("К следующему занятию: ${UiKit.humanDate(next.date)} в ${next.time}")
            }
        }.trim()
    }

    /** Напоминание перед занятием с ДЗ прошлого урока. */
    suspend fun reminderMessage(db: AppDatabase, student: StudentEntity, lesson: LessonEntity, context: Context?): String {
        val journalOn = context?.let { AppSettings.journalEnabled(it) } ?: false
        val hwInReminder = context?.let { AppSettings.journalHomeworkInReminder(it) } ?: true

        val prevHw = if (journalOn && hwInReminder) {
            db.lessonDao().getLessonsByStudent(student.id)
                .filter { it.isBillable() && it.date < lesson.date && it.homework.isNotBlank() }
                .maxByOrNull { it.date + it.time }?.homework ?: ""
        } else ""

        return buildString {
            appendLine("⏰ <b>Напоминание о занятии</b>")
            appendLine()
            appendLine("Ученик: ${esc(student.fullName())}")
            appendLine("Когда: ${UiKit.humanDate(lesson.date)} в ${lesson.time}")
            appendLine("Длительность: ${lesson.durationMinutes} мин")
            if (lesson.isGroup && !lesson.groupName.isNullOrBlank())
                appendLine("Группа: ${esc(lesson.groupName!!)}")
            val rem = student.remainingLessons()
            if (rem <= 1) {
                appendLine()
                if (rem <= 0) appendLine("⚠️ Абонемент закончился. Пополните баланс.")
                else appendLine("⚠️ Осталось последнее занятие по абонементу.")
            }
            if (prevHw.isNotBlank()) {
                appendLine()
                appendLine("📝 <b>Не забудьте домашнее задание:</b>")
                appendLine(esc(prevHw))
            }
        }.trim()
    }

    /** Сводка должников для репетитора. */
    suspend fun debtorsSummary(db: AppDatabase): String? {
        val students = db.studentDao().getActiveOnce()
            .filter { !it.isArchived && it.remainingLessons() < 0 }
            .sortedBy { it.remainingLessons() }
        if (students.isEmpty()) return null

        var total = 0.0
        val sb = StringBuilder()
        sb.appendLine("💳 <b>ДОЛЖНИКИ</b>")
        sb.appendLine()
        students.forEach { s ->
            val debt = -s.remainingLessons()
            val price = PriceManager.soloPrice(db, s, today())
            val sum = debt * price
            total += sum
            sb.appendLine("<b>${esc(s.fullName())}</b> — $debt зан. · ${money(sum)}")
            if (s.parentName.isNotBlank()) sb.appendLine("   родитель: ${esc(s.parentName)}")
        }
        sb.appendLine()
        sb.appendLine("<b>Итого к получению: ${money(total)}</b>")
        sb.appendLine("Должников: ${students.size}")
        return sb.toString()
    }

    /** Расписание на день для репетитора. */
    suspend fun daySchedule(db: AppDatabase, date: String): String? {
        val lessons = db.lessonDao().getActiveByDate(date).sortedBy { it.time }
        if (lessons.isEmpty()) return null
        val students = db.studentDao().getAllStudentsOnce().associateBy { it.id }

        val sb = StringBuilder()
        sb.appendLine("🗓 <b>РАСПИСАНИЕ НА ${UiKit.humanDate(date)}</b>")
        sb.appendLine()
        var totalMin = 0
        lessons.forEach { l ->
            val names = l.getStudentIdList().mapNotNull { students[it]?.fullName() }
            val title = when {
                l.isPersonalEvent() -> "🔒 ${l.note.ifBlank { "Личное" }}"
                l.isGroup -> l.groupName?.takeIf { it.isNotBlank() } ?: "Группа (${names.size})"
                else -> names.firstOrNull() ?: "—"
            }
            val mark = when (l.status) {
                1 -> "✅"; 2 -> "❌"; 3 -> "⚠️"; else -> "•"
            }
            sb.appendLine("$mark <b>${l.time}</b> ${esc(title)} · ${l.durationMinutes} мин")
            if (l.isGroup && names.size > 1) sb.appendLine("   ${esc(names.joinToString(", "))}")
            if (l.status != 2 && !l.isPersonalEvent()) totalMin += l.durationMinutes
        }
        sb.appendLine()
        sb.appendLine("Занятий: ${lessons.count { !it.isPersonalEvent() }} · ${String.format("%.1f", totalMin / 60.0)} ч")
        return sb.toString()
    }
}