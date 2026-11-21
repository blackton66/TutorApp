package com.example.tutorapp

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Чек самозанятого (НПД) после оплаты.
 * Отправляется ученику/родителю в мессенджеры + копия репетитору.
 * Включается тумблером в Настройках → Отчёты.
 */
object ReceiptManager {

    private const val PREFS = "receipt_settings"
    private const val KEY_ENABLED = "receipt_enabled"
    private const val KEY_INN = "receipt_inn"
    private const val KEY_NAME = "receipt_name"
    private const val SENT_PREFS = "receipt_sent"

    fun enabled(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)
    fun setEnabled(c: Context, v: Boolean) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, v).apply()
    fun inn(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_INN, "") ?: ""
    fun setInn(c: Context, v: String) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_INN, v).apply()
    fun name(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_NAME, "") ?: ""
    fun setName(c: Context, v: String) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_NAME, v).apply()

    /** Вызывается из enqueuePayment для каждой новой оплаты. */
    suspend fun maybeSend(context: Context?, db: AppDatabase, payment: PaymentEntity) {
        val ctx = context ?: return
        if (!enabled(ctx)) return
        if (payment.kind != "PAYMENT" || payment.amount <= 0 || payment.isDeleted) return
        if (payment.id <= 0) return

        val sent = ctx.getSharedPreferences(SENT_PREFS, Context.MODE_PRIVATE)
        val key = "r_${payment.id}"
        if (sent.getBoolean(key, false)) return
        sent.edit().putBoolean(key, true).apply()

        val student = db.studentDao().getStudentById(payment.studentId) ?: return
        val balance = BalanceCalculator.forStudent(db, student)
        val text = buildReceipt(ctx, student, payment, balance)
        MessengerDispatcher.sendStudentReport(ctx, student, text)
        MessengerDispatcher.sendToTutor(ctx, "🧾 <b>Чек отправлен</b>\n\n${TelegramNotifier.esc(student.fullName())}: ${UiKit.money(payment.amount)}")
    }

    fun buildReceipt(c: Context, student: StudentEntity, p: PaymentEntity, b: BalanceCalculator.Balance): String {
        val tutor = name(c).ifBlank { "Репетитор" }
        val innLine = if (inn(c).isNotBlank()) "\nИНН: ${inn(c)}" else ""
        val num = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) + "-" + p.id
        return buildString {
            appendLine("🧾 <b>ЧЕК № $num</b>")
            appendLine("Самозанятый (НПД)$innLine")
            appendLine("Исполнитель: ${TelegramNotifier.esc(tutor)}")
            appendLine()
            appendLine("Дата: ${UiKit.humanDate(p.date)}")
            appendLine("Ученик: ${TelegramNotifier.esc(student.fullName())}")
            appendLine("Услуга: занятие (${p.lessonsCount} шт.)")
            appendLine("Способ: ${TopUpDialog.typeLabel(p.type)}")
            appendLine()
            appendLine("<b>СУММА: ${UiKit.money(p.amount)}</b>")
            appendLine()
            appendLine("Баланс после оплаты: ${UiKit.money(b.moneyBalance)}")
            appendLine("Остаток занятий: ${b.remainingLessons}")
            appendLine()
            appendLine("<i>Чек сформирован приложением I.Tutor.\nПодтверждает факт оплаты, не является фискальным документом ФНС.</i>")
        }.trim()
    }
}