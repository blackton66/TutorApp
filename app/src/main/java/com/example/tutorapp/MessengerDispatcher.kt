package com.example.tutorapp

import android.content.Context

/**
 * Единая отправка отчётов в Telegram и MAX.
 * Получатели: родитель и/или ученик, плюс копия репетитору.
 */
object MessengerDispatcher {

    suspend fun sendStudentReport(
        context: Context,
        student: StudentEntity,
        text: String,
        payButton: Pair<String, String>? = null
    ): Result<Unit> {
        val tgTargets = mutableListOf<String>()
        val maxTargets = mutableListOf<String>()

        if (student.parentTelegramChatId.isNotBlank()) tgTargets.add(student.parentTelegramChatId)
        if (student.studentTelegramChatId.isNotBlank()) tgTargets.add(student.studentTelegramChatId)
        if (student.parentMaxChatId.isNotBlank()) maxTargets.add(student.parentMaxChatId)
        if (student.studentMaxChatId.isNotBlank()) maxTargets.add(student.studentMaxChatId)

        val hasRecipients = tgTargets.isNotEmpty() || maxTargets.isNotEmpty()

        if (!hasRecipients || TelegramNotifier.prefs(context).getBoolean("tg_copy_to_tutor", true)) {
            val me = TelegramNotifier.getChatId(context)
            if (me.isNotBlank()) tgTargets.add(me)
        }
        if (!hasRecipients || MaxNotifier.copyToTutor(context)) {
            val me = MaxNotifier.getTutorId(context)
            if (me.isNotBlank()) maxTargets.add(me)
        }

        var anyOk = false
        var lastError: Exception? = null

        if (tgTargets.isNotEmpty() && TelegramNotifier.isEnabled(context)) {
            val buttons = if (payButton != null && AppSettings.tgPaidButtonEnabled(context)) listOf(payButton) else null
            TelegramNotifier.sendToWithButtons(context, tgTargets, text, buttons)
                .onSuccess { anyOk = true }
                .onFailure { lastError = Exception(it.message) }
        }
        if (maxTargets.isNotEmpty() && MaxNotifier.isEnabled(context)) {
            val buttons = if (payButton != null && AppSettings.maxPaidButtonEnabled(context)) listOf(payButton) else null
            MaxNotifier.sendTo(context, maxTargets, text, buttons)
                .onSuccess { anyOk = true }
                .onFailure { lastError = Exception(it.message) }
        }

        return when {
            anyOk -> Result.success(Unit)
            tgTargets.isEmpty() && maxTargets.isEmpty() ->
                Result.failure(Exception("Нет получателей: привяжите Telegram или MAX"))
            else -> Result.failure(lastError ?: Exception("Ни один мессенджер не настроен"))
        }
    }

    suspend fun sendToTutor(context: Context, text: String): Result<Unit> {
        var anyOk = false
        var lastError: Exception? = null

        if (TelegramNotifier.isEnabled(context)) {
            TelegramNotifier.send(context, text)
                .onSuccess { anyOk = true }
                .onFailure { lastError = Exception(it.message) }
        }
        if (MaxNotifier.isEnabled(context)) {
            MaxNotifier.send(context, text)
                .onSuccess { anyOk = true }
                .onFailure { lastError = Exception(it.message) }
        }
        return if (anyOk) Result.success(Unit)
        else Result.failure(lastError ?: Exception("Мессенджеры не настроены"))
    }

    suspend fun sendWelcome(context: Context, channel: String, chatId: String, studentName: String, role: String) {
        val text = "👋 Здравствуйте! Вы подключены к отчётам.\n\n" +
                "Ученик: <b>${TelegramNotifier.esc(studentName)}</b>\nРоль: $role\n\n" +
                "Сюда будут приходить уведомления об оплатах и занятиях."
        if (channel == "tg") TelegramNotifier.sendTo(context, listOf(chatId), text)
        else MaxNotifier.sendTo(context, listOf(chatId), text)
    }

    fun anyMessengerEnabled(context: Context): Boolean =
        TelegramNotifier.isEnabled(context) || MaxNotifier.isEnabled(context)
}