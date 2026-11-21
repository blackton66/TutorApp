package com.example.tutorapp

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Опрос Telegram и MAX: кнопка «Оплатил» и команда /link КОД.
 * Все мутации кладутся в очередь синхронизации.
 */
class MessengerPollWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    companion object { private const val TAG = "MessengerPoll" }

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        SyncQueueManager.appContext = ctx
        val db = AppDatabase.getDatabase(ctx)
        if (TelegramNotifier.isEnabled(ctx)) pollTelegram(ctx, db)
        if (MaxNotifier.isEnabled(ctx)) pollMax(ctx, db)
        return Result.success()
    }

    // ==================== TELEGRAM ====================
    private suspend fun pollTelegram(ctx: Context, db: AppDatabase) {
        val token = TelegramNotifier.getToken(ctx)
        val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val offset = prefs.getLong("tg_update_offset", 0L)
        val updates = TelegramNotifier.getUpdates(token, offset) ?: return
        val arr = updates.optJSONArray("result") ?: return
        var maxOffset = offset

        for (i in 0 until arr.length()) {
            val upd = arr.getJSONObject(i)
            val id = upd.optLong("update_id")
            if (id >= maxOffset) maxOffset = id + 1

            val cb = upd.optJSONObject("callback_query")
            if (cb != null) {
                val data = cb.optString("data")
                val chatId = cb.optJSONObject("message")?.optJSONObject("chat")?.optLong("id")?.toString() ?: ""
                val who = cb.optJSONObject("from")?.optString("first_name", "Родитель") ?: "Родитель"
                val ok = handlePaidPayload(ctx, db, data, "tg", chatId, who)
                TelegramNotifier.answerCallback(token, cb.optString("id"),
                    if (ok) "Оплата записана ✅" else "Не удалось обработать")
                continue
            }
            val msg = upd.optJSONObject("message") ?: continue
            val text = msg.optString("text", "").trim()
            if (text.startsWith("/link", true)) {
                val chatId = msg.optJSONObject("chat")?.optLong("id")?.toString() ?: continue
                handleLink(ctx, db, text, "tg", chatId)
            }
        }
        prefs.edit().putLong("tg_update_offset", maxOffset).apply()
    }

    // ==================== MAX ====================
    private suspend fun pollMax(ctx: Context, db: AppDatabase) {
        val token = MaxNotifier.getToken(ctx)
        val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val marker = prefs.getLong("max_update_marker", 0L)
        val root = MaxNotifier.getUpdates(token, marker) ?: return
        val arr = root.optJSONArray("updates") ?: return
        val nextMarker = root.optLong("marker", 0L)

        for (i in 0 until arr.length()) {
            val u = arr.getJSONObject(i)
            when (u.optString("update_type")) {
                "message_callback" -> {
                    val cb = u.optJSONObject("callback") ?: continue
                    val data = cb.optString("payload")
                    val user = cb.optJSONObject("user")
                    val uid = user?.optLong("user_id")?.toString() ?: ""
                    val who = user?.optString("first_name", "Родитель") ?: "Родитель"
                    val ok = handlePaidPayload(ctx, db, data, "max", uid, who)
                    MaxNotifier.answerCallback(token, cb.optString("callback_id"),
                        if (ok) "Оплата записана ✅" else "Не удалось обработать")
                }
                "bot_started" -> {
                    val uid = u.optJSONObject("user")?.optLong("user_id")?.toString() ?: continue
                    val payload = u.optString("payload", "")
                    if (payload.isNotBlank()) handleLink(ctx, db, "/link $payload", "max", uid)
                    else MaxNotifier.sendTo(ctx, listOf(uid),
                        "👋 Здравствуйте! Это бот I.Tutor.\n\nЧтобы получать отчёты, отправьте команду:\n<code>/link КОД</code>\n\nКод даст репетитор.")
                }
                "message_created" -> {
                    val msg = u.optJSONObject("message") ?: continue
                    val sender = msg.optJSONObject("sender")
                    if (sender?.optBoolean("is_bot") == true) continue
                    val uid = sender?.optLong("user_id")?.toString() ?: continue
                    val text = msg.optJSONObject("body")?.optString("text", "")?.trim() ?: ""
                    if (text.startsWith("/link", true)) handleLink(ctx, db, text, "max", uid)
                }
            }
        }
        if (nextMarker > 0) prefs.edit().putLong("max_update_marker", nextMarker).apply()
    }

    // ==================== ОБЩЕЕ ====================
    /** paid|studentId|count|amount */
    private suspend fun handlePaidPayload(
        ctx: Context, db: AppDatabase, data: String,
        channel: String, chatId: String, who: String
    ): Boolean {
        val parts = data.split("|")
        if (parts.size < 4 || parts[0] != "paid") return false
        val studentId = parts[1].toLongOrNull() ?: return false
        val count = parts[2].toIntOrNull() ?: 1
        val amount = parts[3].toDoubleOrNull() ?: 0.0

        val enabled = if (channel == "tg") AppSettings.tgPaidButtonEnabled(ctx)
        else AppSettings.maxPaidButtonEnabled(ctx)
        if (!enabled) return false

        val student = db.studentDao().getStudentById(studentId) ?: return false
        val marker = "PAY-$studentId-${parts[3]}-${today()}"
        if (db.paymentDao().getPaymentsByStudentOnce(studentId).any { it.comment.contains(marker) }) return false

        val now = SyncQueueManager.nowIso()
        val pid = db.paymentDao().insert(
            PaymentEntity(
                studentId = studentId, amount = amount, lessonsCount = count,
                type = TopUpDialog.TYPE_TRANSFER, date = today(),
                comment = "Оплата через ${if (channel == "tg") "Telegram" else "MAX"} [$marker]",
                updatedAt = now
            )
        )
        db.paymentDao().getById(pid)?.let { SyncQueueManager.enqueuePayment(db, it) }
        BalanceCalculator.recalculate(db, student)
        TodayWidgetProvider.refreshAll(ctx)

        // остаток берём ПОСЛЕ пересчёта
        val fresh = db.studentDao().getStudentById(studentId) ?: student
        val confirm = "✅ <b>Оплата принята</b>\n\n" +
                "Ученик: ${TelegramNotifier.esc(fresh.fullName())}\n" +
                "Сумма: <b>${UiKit.money(amount)}</b>\nЗанятий: $count\n" +
                "Отметил: ${TelegramNotifier.esc(who)}\n\nОстаток: ${fresh.remainingLessons()} зан."
        if (chatId.isNotBlank()) {
            if (channel == "tg") TelegramNotifier.sendTo(ctx, listOf(chatId), confirm)
            else MaxNotifier.sendTo(ctx, listOf(chatId), confirm)
        }
        MessengerDispatcher.sendToTutor(ctx,
            "💰 <b>Оплата через мессенджер</b>\n\n${TelegramNotifier.esc(fresh.fullName())}: " +
                    "${UiKit.money(amount)} за $count зан.\nОтметил: ${TelegramNotifier.esc(who)}")
        Log.d(TAG, "оплата записана: $studentId $amount")
        return true
    }

    /** /link P-ABC123 (родитель) или /link S-ABC123 (ученик) */
    private suspend fun handleLink(ctx: Context, db: AppDatabase, text: String, channel: String, chatId: String) {
        val raw = text.substringAfter(" ", "").trim().uppercase()
        if (raw.isBlank()) {
            val hint = "Введите код вместе с командой:\n<code>/link КОД</code>\n\nКод даст репетитор."
            if (channel == "tg") TelegramNotifier.sendTo(ctx, listOf(chatId), hint)
            else MaxNotifier.sendTo(ctx, listOf(chatId), hint)
            return
        }
        val role = if (raw.startsWith("S-")) "student" else "parent"
        val code = raw.removePrefix("P-").removePrefix("S-")

        val store = LinkCodeStore(ctx)
        val studentId = store.findStudentByCode(code)
        if (studentId == null) {
            val err = "❌ Код не найден или истёк. Попросите новый у репетитора."
            if (channel == "tg") TelegramNotifier.sendTo(ctx, listOf(chatId), err)
            else MaxNotifier.sendTo(ctx, listOf(chatId), err)
            return
        }
        val student = db.studentDao().getStudentById(studentId) ?: return
        val now = SyncQueueManager.nowIso()

        val updated = when {
            channel == "tg" && role == "parent" -> student.copy(parentTelegramChatId = chatId, updatedAt = now)
            channel == "tg" -> student.copy(studentTelegramChatId = chatId, updatedAt = now)
            role == "parent" -> student.copy(parentMaxChatId = chatId, updatedAt = now)
            else -> student.copy(studentMaxChatId = chatId, updatedAt = now)
        }
        db.studentDao().updateStudent(updated)
        SyncQueueManager.enqueueStudent(db, updated)
        store.consume(code)

        val roleLabel = if (role == "parent") "родитель" else "ученик"
        MessengerDispatcher.sendWelcome(ctx, channel, chatId, student.fullName(), roleLabel)
        MessengerDispatcher.sendToTutor(ctx,
            "🔗 Привязан $roleLabel (${if (channel == "tg") "Telegram" else "MAX"}) к ученику <b>${TelegramNotifier.esc(student.fullName())}</b>")
    }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}