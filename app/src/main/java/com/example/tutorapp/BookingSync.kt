package com.example.tutorapp

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Связка приложения с публичной страницей записи.
 * Публикует настройки, забирает заявки, даёт ссылку.
 */
object BookingSync {

    private const val TAG = "BookingSync"
    private const val PREFS = "booking_settings"
    private const val KEY_TOKEN = "booking_token"
    private const val KEY_TUTOR_NAME = "tutor_name"

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .build()
    }
    private val JSON = "application/json; charset=utf-8".toMediaType()

    // ===== токен и имя =====

    fun token(context: Context): String {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var t = p.getString(KEY_TOKEN, "") ?: ""
        if (t.isBlank()) {
            t = UUID.randomUUID().toString().replace("-", "").take(16)
            p.edit().putString(KEY_TOKEN, t).apply()
        }
        return t
    }

    fun tutorName(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_TUTOR_NAME, "")?.takeIf { it.isNotBlank() } ?: "Запись на занятие"

    fun setTutorName(context: Context, name: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TUTOR_NAME, name).apply()

    /** Полная ссылка для учеников. */
    fun link(context: Context): String {
        val base = AppSettings.bookingBaseUrl(context).trimEnd('/')
        if (base.isBlank()) return ""
        return "$base/?t=${token(context)}"
    }

    // ===== публикация настроек в облако =====

    suspend fun publishConfig(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (!SupabaseClient.isConfigured()) return@withContext false
        try {
            // рабочие часы: у JS день 0=Вс..6=Сб, у нас 0=Пн..6=Вс
            val hours = JSONObject()
            for (i in 0..6) {
                val v = AppSettings.bookingWorkHours(context, i)
                if (v.isNotBlank()) hours.put(((i + 1) % 7).toString(), v)
            }
            val payload = JSONObject().apply {
                put("token", token(context))
                put("enabled", AppSettings.bookingEnabled(context))
                put("tutor_name", tutorName(context))
                put("slot_minutes", AppSettings.bookingSlotMinutes(context))
                put("buffer_minutes", AppSettings.bookingBufferMinutes(context))
                put("min_hours_ahead", AppSettings.bookingMinHoursAhead(context))
                put("days_ahead", AppSettings.bookingDaysAhead(context))
                put("work_hours", hours)
                put("updated_at", SyncQueueManager.nowIso())
            }
            val req = Request.Builder()
                .url("${SupabaseClient.SUPABASE_URL}/rest/v1/booking_config?on_conflict=token")
                .addHeader("apikey", SupabaseClient.SUPABASE_KEY)
                .addHeader("Authorization", "Bearer ${SupabaseClient.SUPABASE_KEY}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(JSONArray().put(payload).toString().toRequestBody(JSON))
                .build()
            http.newCall(req).execute().use { resp ->
                Log.d(TAG, "publishConfig → ${resp.code}")
                resp.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "publishConfig: ${e.message}")
            false
        }
    }

    // ===== приём заявок =====

    suspend fun pullRequests(context: Context, db: AppDatabase): Int = withContext(Dispatchers.IO) {
        if (!SupabaseClient.isConfigured()) return@withContext 0
        var added = 0
        try {
            val req = Request.Builder()
                .url("${SupabaseClient.SUPABASE_URL}/rest/v1/booking_requests?status=eq.new&order=created_at.desc&limit=50")
                .addHeader("apikey", SupabaseClient.SUPABASE_KEY)
                .addHeader("Authorization", "Bearer ${SupabaseClient.SUPABASE_KEY}")
                .get().build()
            val arr = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext 0
                JSONArray(resp.body?.string().orEmpty())
            }

            val local = db.bookingRequestDao().getAll()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val name = o.optString("name")
                val date = o.optString("date")
                val time = o.optString("time")
                val createdAt = o.optString("created_at")

                val exists = local.any {
                    it.name == name && it.date == date && it.time == time && it.createdAt == createdAt
                }
                if (exists) continue

                val entity = BookingRequestEntity(
                    name = name,
                    phone = o.optString("phone"),
                    messenger = o.optString("messenger"),
                    date = date,
                    time = time,
                    durationMinutes = o.optInt("duration_minutes", 60),
                    comment = o.optString("comment"),
                    status = "new",
                    createdAt = createdAt
                )
                db.bookingRequestDao().insert(entity)
                added++

                NotificationHelper.showInfo(
                    context, "🗓 Новая заявка на запись",
                    "$name · ${UiKit.humanDate(date)} $time",
                    "Кто: $name\nТелефон: ${entity.phone.ifBlank { "—" }}\n" +
                            "Когда: ${UiKit.humanDate(date)} в $time\n" +
                            "Комментарий: ${entity.comment.ifBlank { "—"}}\n\n" +
                            "Настройки → Онлайн-запись → Заявки",
                    notificationId = (createdAt.hashCode() and 0xFFFF) + 900000
                )

                if (AppSettings.bookingAutoConfirm(context)) {
                    val saved = db.bookingRequestDao().findBySlot(date, time)
                    if (saved != null && saved.status == "new") {
                        BookingManager.confirmRequest(context, db, saved) { }
                    }
                }
            }
            Log.d(TAG, "новых заявок: $added")
        } catch (e: Exception) {
            Log.e(TAG, "pullRequests: ${e.message}")
        }
        added
    }

    // ===== воркер опроса =====

    fun kickoff(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (AppSettings.bookingEnabled(context) && SupabaseClient.isConfigured()) {
            val req = PeriodicWorkRequestBuilder<BookingPollWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(1, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork("booking_poll", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork("booking_poll")
        }
    }
}

class BookingPollWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!AppSettings.bookingEnabled(ctx)) return Result.success()
        BookingSync.pullRequests(ctx, AppDatabase.getDatabase(ctx))
        return Result.success()
    }
}