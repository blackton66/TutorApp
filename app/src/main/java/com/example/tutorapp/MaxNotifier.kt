package com.example.tutorapp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * MAX Bot API.
 * Базовый адрес: https://platform-api2.max.ru
 * Токен передаётся в заголовке Authorization (без префикса Bearer).
 */
object MaxNotifier {

    private const val TAG = "MaxNotifier"
    private const val BASE = "https://platform-api2.max.ru"
    private const val PREFS = "app_settings"
    private const val KEY_TOKEN = "max_bot_token"
    private const val KEY_CHAT = "max_tutor_chat_id"
    private const val KEY_ENABLED = "max_enabled"
    private const val KEY_COPY_TO_TUTOR = "max_copy_to_tutor"
    private const val MAX_LEN = 3800

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .build()
    }
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun getToken(c: Context): String = prefs(c).getString(KEY_TOKEN, "")?.trim() ?: ""
    fun getTutorId(c: Context): String = prefs(c).getString(KEY_CHAT, "")?.trim() ?: ""

    fun isEnabled(c: Context): Boolean =
        prefs(c).getBoolean(KEY_ENABLED, false) && getToken(c).isNotBlank()

    fun saveSettings(c: Context, token: String, tutorId: String, enabled: Boolean) {
        prefs(c).edit()
            .putString(KEY_TOKEN, token.trim())
            .putString(KEY_CHAT, tutorId.trim())
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        BackgroundTasks.applyAll(c)
    }

    fun copyToTutor(c: Context): Boolean = prefs(c).getBoolean(KEY_COPY_TO_TUTOR, true)
    fun setCopyToTutor(c: Context, v: Boolean) = prefs(c).edit().putBoolean(KEY_COPY_TO_TUTOR, v).apply()

    /** GET /me — проверка токена. */
    suspend fun checkBot(token: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE/me")
                .header("Authorization", token.trim()).get().build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(Exception(parseError(body, resp.code)))
                val o = JSONObject(body)
                val username = o.optString("username").ifBlank { o.optString("first_name", "бот") }
                Result.success("@$username")
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    /** Ищем последний диалог с ботом (bot_started / message_created). */
    suspend fun detectChatId(token: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$BASE/updates?limit=100&timeout=0")
                .header("Authorization", token.trim()).get().build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) return@withContext Result.failure(Exception(parseError(body, resp.code)))
                val arr = JSONObject(body).optJSONArray("updates") ?: JSONArray()
                for (i in arr.length() - 1 downTo 0) {
                    val u = arr.getJSONObject(i)
                    when (u.optString("update_type")) {
                        "bot_started" -> {
                            val uid = u.optJSONObject("user")?.optLong("user_id") ?: 0L
                            if (uid != 0L) return@withContext Result.success(uid.toString())
                        }
                        "message_created" -> {
                            val msg = u.optJSONObject("message") ?: continue
                            val sender = msg.optJSONObject("sender")
                            if (sender?.optBoolean("is_bot") == true) continue
                            val uid = sender?.optLong("user_id") ?: 0L
                            if (uid != 0L) return@withContext Result.success(uid.toString())
                        }
                    }
                }
                Result.failure(Exception("Нет сообщений. Напишите боту «Начать» и повторите"))
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    /** POST /messages?user_id=... — отправка текста с HTML-разметкой. */
    suspend fun sendTo(
        context: Context,
        userIds: List<String>,
        text: String,
        buttons: List<Pair<String, String>>? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val token = getToken(context)
        if (token.isBlank()) return@withContext Result.failure(Exception("Не задан токен MAX"))

        val parts = splitMessage(text)
        var anyOk = false
        var lastErr: Exception? = null

        userIds.distinct().filter { it.isNotBlank() }.forEach { id ->
            parts.forEachIndexed { index, part ->
                try {
                    val payload = JSONObject().apply {
                        put("text", part)
                        put("format", "html")
                        put("notify", true)
                        if (buttons != null && index == parts.lastIndex) {
                            val row = JSONArray()
                            buttons.forEach { (label, data) ->
                                row.put(JSONObject().apply {
                                    put("type", "callback")
                                    put("text", label)
                                    put("payload", data)
                                })
                            }
                            put("attachments", JSONArray().put(JSONObject().apply {
                                put("type", "inline_keyboard")
                                put("payload", JSONObject().put("buttons", JSONArray().put(row)))
                            }))
                        }
                    }
                    val param = if (id.startsWith("-")) "chat_id=$id" else "user_id=$id"
                    val req = Request.Builder()
                        .url("$BASE/messages?$param")
                        .header("Authorization", token)
                        .post(payload.toString().toRequestBody(JSON_MEDIA))
                        .build()
                    http.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        Log.d(TAG, "send $id → ${resp.code}")
                        if (resp.isSuccessful) anyOk = true
                        else lastErr = Exception(parseError(body, resp.code))
                    }
                    // лимит MAX: не более 2 сообщений в секунду в один диалог
                    kotlinx.coroutines.delay(550)
                } catch (e: Exception) {
                    lastErr = e
                    Log.e(TAG, "send $id: ${e.message}")
                }
            }
        }
        if (anyOk) Result.success(Unit) else Result.failure(lastErr ?: Exception("Некому отправлять"))
    }

    suspend fun send(context: Context, text: String): Result<Unit> {
        val me = getTutorId(context)
        return if (me.isBlank()) Result.failure(Exception("Не задан ваш MAX ID"))
        else sendTo(context, listOf(me), text)
    }

    /** GET /updates — для воркера опроса. */
    suspend fun getUpdates(token: String, marker: Long): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = "$BASE/updates?limit=100&timeout=0" + (if (marker > 0) "&marker=$marker" else "")
            val req = Request.Builder().url(url).header("Authorization", token).get().build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) { Log.e(TAG, "updates: ${resp.code}"); null }
                else JSONObject(body)
            }
        } catch (e: Exception) { Log.e(TAG, "updates: ${e.message}"); null }
    }

    /** POST /answers?callback_id=... — ответ на нажатие кнопки. */
    suspend fun answerCallback(token: String, callbackId: String, notification: String) =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("notification", notification)
                val req = Request.Builder()
                    .url("$BASE/answers?callback_id=$callbackId")
                    .header("Authorization", token)
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()
                http.newCall(req).execute().close()
            } catch (e: Exception) { Log.e(TAG, "answer: ${e.message}") }
        }

    private fun parseError(body: String, code: Int): String = try {
        val o = JSONObject(body)
        o.optString("message").ifBlank { o.optString("code").ifBlank { "HTTP $code" } }
    } catch (e: Exception) { "HTTP $code" }

    private fun splitMessage(text: String): List<String> {
        if (text.length <= MAX_LEN) return listOf(text)
        val parts = mutableListOf<String>()
        var cur = StringBuilder()
        text.split("\n").forEach { line ->
            if (cur.length + line.length + 1 > MAX_LEN) { parts.add(cur.toString()); cur = StringBuilder() }
            cur.append(line).append("\n")
        }
        if (cur.isNotEmpty()) parts.add(cur.toString())
        return parts
    }

    fun esc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}