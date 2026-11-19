package com.example.tutorapp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.MultipartBody

object TelegramNotifier {

    private const val TAG = "Telegram"
    private const val PREFS = "app_settings"
    private const val KEY_TOKEN = "tg_bot_token"
    private const val KEY_CHAT = "tg_chat_id"
    private const val KEY_ENABLED = "tg_enabled"
    private const val KEY_COPY_TO_TUTOR = "tg_copy_to_tutor"
    private const val MAX_LEN = 3800

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false) && getToken(context).isNotBlank()

    fun getToken(context: Context): String = prefs(context).getString(KEY_TOKEN, "")?.trim() ?: ""
    fun getChatId(context: Context): String = prefs(context).getString(KEY_CHAT, "")?.trim() ?: ""

    fun saveSettings(context: Context, token: String, chatId: String, enabled: Boolean) {
        prefs(context).edit()
            .putString(KEY_TOKEN, token.trim())
            .putString(KEY_CHAT, chatId.trim())
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        BackgroundTasks.applyAll(context)
    }

    suspend fun checkBot(token: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.telegram.org/bot${token.trim()}/getMe").get().build()
            http.newCall(request).execute().use { resp ->
                val json = JSONObject(resp.body?.string().orEmpty())
                if (json.optBoolean("ok"))
                    Result.success("@" + json.getJSONObject("result").optString("username"))
                else Result.failure(Exception(json.optString("description", "Неверный токен")))
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun detectChatId(token: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://api.telegram.org/bot${token.trim()}/getUpdates?limit=50").get().build()
            http.newCall(request).execute().use { resp ->
                val json = JSONObject(resp.body?.string().orEmpty())
                if (!json.optBoolean("ok"))
                    return@withContext Result.failure(Exception(json.optString("description", "Ошибка getUpdates")))
                val arr = json.getJSONArray("result")
                for (i in arr.length() - 1 downTo 0) {
                    val upd = arr.getJSONObject(i)
                    val msg = upd.optJSONObject("message") ?: upd.optJSONObject("channel_post") ?: continue
                    if (msg.optJSONObject("from")?.optBoolean("is_bot") == true) continue
                    return@withContext Result.success(msg.getJSONObject("chat").getLong("id").toString())
                }
                Result.failure(Exception("Нет сообщений. Напишите боту /start и повторите"))
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    /** Сырые апдейты для воркера опроса. */
    suspend fun getUpdates(token: String, offset: Long): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = "https://api.telegram.org/bot$token/getUpdates?timeout=0&limit=50" +
                    (if (offset > 0) "&offset=$offset" else "") +
                    "&allowed_updates=%5B%22message%22%2C%22callback_query%22%5D"
            val request = Request.Builder().url(url).get().build()
            http.newCall(request).execute().use { resp ->
                val json = JSONObject(resp.body?.string().orEmpty())
                if (json.optBoolean("ok")) json else null
            }
        } catch (e: Exception) {
            Log.e(TAG, "getUpdates: ${e.message}"); null
        }
    }

    suspend fun answerCallback(token: String, callbackId: String, text: String) =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().apply {
                    put("callback_query_id", callbackId)
                    put("text", text)
                    put("show_alert", false)
                }
                val request = Request.Builder()
                    .url("https://api.telegram.org/bot$token/answerCallbackQuery")
                    .post(payload.toString().toRequestBody(JSON_MEDIA)).build()
                http.newCall(request).execute().close()
            } catch (e: Exception) { Log.e(TAG, "answerCallback: ${e.message}") }
        }

    suspend fun send(context: Context, text: String): Result<Unit> {
        val myChat = getChatId(context)
        return if (myChat.isBlank()) Result.failure(Exception("Не задан chat_id репетитора"))
        else sendTo(context, listOf(myChat), text)
    }

    suspend fun sendTo(context: Context, chatIds: List<String>, text: String): Result<Unit> =
        sendToWithButtons(context, chatIds, text, null)

    /**
     * Отправка с inline-кнопками.
     * buttons: список пар "текст" to "callback_data"
     */
    suspend fun sendToWithButtons(
        context: Context,
        chatIds: List<String>,
        text: String,
        buttons: List<Pair<String, String>>?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val token = getToken(context)
        if (token.isBlank()) return@withContext Result.failure(Exception("Нет токена бота"))

        val parts = splitMessage(text)
        var anySuccess = false
        var lastError: Exception? = null

        chatIds.distinct().filter { it.isNotBlank() }.forEachIndexed { _, chatId ->
            parts.forEachIndexed { index, part ->
                try {
                    val payload = JSONObject().apply {
                        put("chat_id", chatId)
                        put("text", part)
                        put("parse_mode", "HTML")
                        put("disable_web_page_preview", true)
                        // кнопки только к последней части
                        if (buttons != null && index == parts.lastIndex) {
                            val row = JSONArray()
                            buttons.forEach { (label, data) ->
                                row.put(JSONObject().apply {
                                    put("text", label)
                                    put("callback_data", data)
                                })
                            }
                            put("reply_markup", JSONObject().put("inline_keyboard", JSONArray().put(row)))
                        }
                    }
                    val request = Request.Builder()
                        .url("https://api.telegram.org/bot$token/sendMessage")
                        .post(payload.toString().toRequestBody(JSON_MEDIA)).build()
                    http.newCall(request).execute().use { resp ->
                        val json = JSONObject(resp.body?.string().orEmpty())
                        if (json.optBoolean("ok")) anySuccess = true
                        else lastError = Exception(json.optString("description", "HTTP ${resp.code}"))
                    }
                } catch (e: Exception) {
                    lastError = e
                    Log.e(TAG, "send $chatId: ${e.message}")
                }
            }
        }
        if (anySuccess) Result.success(Unit)
        else Result.failure(lastError ?: Exception("Некому отправлять"))
    }

    /** Отчёт по ученику: родителю + копия репетитору, с кнопкой «Оплатил». */
    suspend fun sendReportForStudent(
        context: Context,
        student: StudentEntity,
        text: String,
        payButton: Pair<String, String>? = null
    ): Result<Unit> {
        val targets = mutableListOf<String>()
        if (student.parentTelegramChatId.isNotBlank()) targets.add(student.parentTelegramChatId)
        val copyToTutor = prefs(context).getBoolean(KEY_COPY_TO_TUTOR, true)
        val myChat = getChatId(context)
        if (targets.isEmpty() || (copyToTutor && myChat.isNotBlank())) {
            if (myChat.isNotBlank()) targets.add(myChat)
        }
        if (targets.isEmpty()) return Result.failure(Exception("Не задан chat_id"))

        val buttons = if (payButton != null && AppSettings.tgPaidButtonEnabled(context))
            listOf(payButton) else null
        return sendToWithButtons(context, targets, text, buttons)
    }

    private fun splitMessage(text: String): List<String> {
        if (text.length <= MAX_LEN) return listOf(text)
        val parts = mutableListOf<String>()
        var current = StringBuilder()
        text.split("\n").forEach { line ->
            if (current.length + line.length + 1 > MAX_LEN) {
                parts.add(current.toString()); current = StringBuilder()
            }
            current.append(line).append("\n")
        }
        if (current.isNotEmpty()) parts.add(current.toString())
        return parts
    }
    /** Отправка файла (бэкапа) себе в Telegram. */
    suspend fun sendDocument(context: Context, file: java.io.File, caption: String): Boolean =
        withContext(Dispatchers.IO) {
            val token = getToken(context)
            val chatId = getChatId(context)
            if (token.isBlank() || chatId.isBlank()) return@withContext false
            try {
                val body = okhttp3.MultipartBody.Builder()
                    .setType(okhttp3.MultipartBody.FORM)
                    .addFormDataPart("chat_id", chatId)
                    .addFormDataPart("caption", caption)
                    .addFormDataPart(
                        "document", file.name,
                        file.asRequestBody("application/json".toMediaType())
                    )
                    .build()
                val request = Request.Builder()
                    .url("https://api.telegram.org/bot$token/sendDocument")
                    .post(body).build()
                http.newCall(request).execute().use { resp ->
                    val json = JSONObject(resp.body?.string().orEmpty())
                    Log.d(TAG, "sendDocument → ${resp.code}")
                    json.optBoolean("ok")
                }
            } catch (e: Exception) {
                Log.e(TAG, "sendDocument: ${e.message}")
                false
            }
        }

    fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}