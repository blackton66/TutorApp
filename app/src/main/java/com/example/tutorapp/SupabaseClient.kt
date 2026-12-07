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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Клиент Supabase: отправка, приём, конфликты, каскад, бэкапы.
 * Приоритет: локальная pending-операция важнее облачной версии.
 */
object SupabaseClient {

    private const val TAG = "Supabase"

    // ⚠️ ПОДСТАВЬ СВОИ ЗНАЧЕНИЯ ИЗ ПАНЕЛИ SUPABASE (Settings → API)
    const val SUPABASE_URL = "https://slsrantwlvtfdgbbfuxd.supabase.co"
    const val SUPABASE_KEY = "sb_publishable_lBSbKX22QiEI6hQp6oscNA_gSuRk9jA"
    private const val BACKUP_BUCKET = "backups"

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
    private val JSON = "application/json; charset=utf-8".toMediaType()

    fun isConfigured(): Boolean =
        !SUPABASE_URL.contains("YOUR_PROJECT") && !SUPABASE_KEY.contains("YOUR_ANON")

    private fun rest(path: String): Request.Builder =
        Request.Builder()
            .url("$SUPABASE_URL/rest/v1/$path")
            .addHeader("apikey", SUPABASE_KEY)
            .addHeader("Authorization", "Bearer $SUPABASE_KEY")
            .addHeader("Content-Type", "application/json")

    private fun nowIso(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())

    // ================= ОТПРАВКА =================

    suspend fun upsert(table: String, payload: JSONObject): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext false
        try {
            val body = JSONArray().put(payload).toString().toRequestBody(JSON)
            val req = rest("$table?on_conflict=id")
                .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(body).build()
            http.newCall(req).execute().use { resp ->
                Log.d(TAG, "upsert $table → ${resp.code}")
                resp.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "upsert $table: ${e.message}"); false
        }
    }

    suspend fun markDeleted(table: String, id: Long, updatedAt: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext false
            try {
                val payload = JSONObject().apply {
                    put("is_deleted", true)
                    put("updated_at", updatedAt)
                    put("updated_by", DeviceIdentity.tag(SyncQueueManager.appContext))
                }
                val req = rest("$table?id=eq.$id")
                    .addHeader("Prefer", "return=minimal")
                    .patch(payload.toString().toRequestBody(JSON)).build()
                http.newCall(req).execute().use { it.isSuccessful }
            } catch (e: Exception) {
                Log.e(TAG, "markDeleted $table: ${e.message}"); false
            }
        }

    suspend fun cascadeDeleteStudent(context: Context, studentId: Long): Boolean =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) return@withContext false
            if (!AppSettings.cascadeDeleteEnabled(context)) return@withContext false
            val stamp = nowIso()
            var ok = true
            try {
                ok = patchFilter("lessons", "student_id=eq.$studentId", stamp) && ok
                ok = patchFilter("payments", "student_id=eq.$studentId", stamp) && ok
                ok = markDeleted("students", studentId, stamp) && ok
                Log.d(TAG, "каскад по ученику $studentId: $ok")
            } catch (e: Exception) {
                Log.e(TAG, "cascade: ${e.message}"); ok = false
            }
            ok
        }

    private fun patchFilter(table: String, filter: String, stamp: String): Boolean {
        val payload = JSONObject().apply {
            put("is_deleted", true)
            put("updated_at", stamp)
            put("updated_by", DeviceIdentity.tag(SyncQueueManager.appContext))
        }
        val req = rest("$table?$filter")
            .addHeader("Prefer", "return=minimal")
            .patch(payload.toString().toRequestBody(JSON)).build()
        return http.newCall(req).execute().use { it.isSuccessful }
    }

    /** Физическое удаление помеченных. days<=0 = удалить все помеченные сейчас. */
    suspend fun purgeOldDeleted(context: Context): Int = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext 0
        val days = AppSettings.cloudPurgeDays(context)
        val cutoff = if (days <= 0) Date()
        else java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -days) }.time
        val cutoffStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(cutoff)
        var removed = 0
        listOf("lessons", "payments", "price_history", "students").forEach { table ->
            try {
                val req = rest("$table?is_deleted=eq.true&updated_at=lt.$cutoffStr")
                    .addHeader("Prefer", "return=representation")
                    .delete().build()
                http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONArray(resp.body?.string().orEmpty())
                        removed += arr.length()
                    }
                }
            } catch (e: Exception) { Log.e(TAG, "purge $table: ${e.message}") }
        }
        Log.d(TAG, "физически удалено из облака: $removed")
        removed
    }

    // ================= БЭКАПЫ =================

    suspend fun uploadBackup(fileName: String, content: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext false
        try {
            val body = content.toRequestBody("application/json".toMediaType())
            val req = Request.Builder()
                .url("$SUPABASE_URL/storage/v1/object/$BACKUP_BUCKET/$fileName")
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer $SUPABASE_KEY")
                .addHeader("x-upsert", "true")
                .post(body).build()
            http.newCall(req).execute().use { resp ->
                Log.d(TAG, "backup upload → ${resp.code}")
                resp.isSuccessful
            }
        } catch (e: Exception) {
            Log.e(TAG, "uploadBackup: ${e.message}"); false
        }
    }

    suspend fun rotateCloudBackups(keep: Int): Unit = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext
        try {
            val payload = JSONObject().apply {
                put("prefix", "")
                put("limit", 200)
                put("sortBy", JSONObject().apply {
                    put("column", "created_at"); put("order", "desc")
                })
            }
            val req = Request.Builder()
                .url("$SUPABASE_URL/storage/v1/object/list/$BACKUP_BUCKET")
                .addHeader("apikey", SUPABASE_KEY)
                .addHeader("Authorization", "Bearer $SUPABASE_KEY")
                .post(payload.toString().toRequestBody(JSON)).build()
            val names = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext
                JSONArray(resp.body?.string().orEmpty()).let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name") }
                }
            }
            names.drop(keep).forEach { name ->
                val del = Request.Builder()
                    .url("$SUPABASE_URL/storage/v1/object/$BACKUP_BUCKET/$name")
                    .addHeader("apikey", SUPABASE_KEY)
                    .addHeader("Authorization", "Bearer $SUPABASE_KEY")
                    .delete().build()
                http.newCall(del).execute().close()
            }
        } catch (e: Exception) { Log.e(TAG, "rotateCloud: ${e.message}") }
    }

    // ================= ПРИЁМ =================

    suspend fun pullChanges(db: AppDatabase, since: String): Boolean = withContext(Dispatchers.IO) {
        if (!isConfigured()) return@withContext false
        var anyOk = false
        try {
            pullStudents(db, since); anyOk = true
            pullLessons(db, since)
            pullPayments(db, since)
            pullPriceHistory(db, since)
        } catch (e: Exception) { Log.e(TAG, "pull: ${e.message}") }
        anyOk
    }

    private fun fetch(table: String, since: String): JSONArray? {
        val filter = if (since.isNotBlank()) "&updated_at=gt.$since" else ""
        val req = rest("$table?select=*$filter&order=updated_at.asc&limit=1000").get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) { Log.e(TAG, "fetch $table → ${resp.code}"); return null }
            return JSONArray(resp.body?.string().orEmpty())
        }
    }

    private suspend fun detectConflict(
        db: AppDatabase, table: String, id: Long,
        localUpdated: String, remoteUpdated: String,
        localJson: JSONObject, remoteJson: JSONObject
    ): Boolean {
        if (localUpdated.isBlank() || remoteUpdated.isBlank()) return false
        if (localUpdated == remoteUpdated) return false
        val diffs = diffFields(localJson, remoteJson)
        if (diffs.isEmpty()) return false
        val existing = db.syncConflictDao().findExisting(table, id)
        if (existing != null) return true
        db.syncConflictDao().insert(
            SyncConflictEntity(
                tableName = table, entityId = id,
                localJson = localJson.toString(),
                remoteJson = remoteJson.toString(),
                localUpdatedAt = localUpdated, remoteUpdatedAt = remoteUpdated,
                detectedAt = nowIso()
            )
        )
        Log.d(TAG, "конфликт: $table#$id, различий: ${diffs.size}")
        return true
    }

    private fun diffFields(local: JSONObject, remote: JSONObject): List<String> {
        val skip = setOf("updated_at", "created_at", "updated_by")
        val keys = mutableSetOf<String>()
        local.keys().forEach { keys.add(it) }
        remote.keys().forEach { keys.add(it) }
        return keys.filter { k ->
            !skip.contains(k) && local.opt(k)?.toString() != remote.opt(k)?.toString()
        }
    }

    private suspend fun pullStudents(db: AppDatabase, since: String) {
        val arr = fetch("students", since) ?: return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optLong("id")
            if (id <= 0) continue
            val remoteUpdated = o.optString("updated_at")
            val remoteDeleted = o.optBoolean("is_deleted", false)
            val local = db.studentDao().getStudentById(id)
            val pending = db.syncQueueDao().findPending("students", id)

            if (remoteDeleted) {
                if (pending == null && local != null) db.studentDao().deleteById(id)
                continue
            }
            if (pending != null) continue
            if (local != null && local.updatedAt > remoteUpdated) continue
            if (local != null && local.updatedAt.isNotBlank()) {
                val localJson = SyncQueueManager.studentToJson(local)
                if (detectConflict(db, "students", id, local.updatedAt, remoteUpdated, localJson, o)) continue
            }

            db.studentDao().insert(
                StudentEntity(
                    id = id,
                    name = o.optString("name"),
                    lastName = o.optString("last_name"),
                    parentName = o.optString("parent_name"),
                    phone = o.optString("phone"),
                    pricePerLesson = o.optDouble("price_per_lesson", 0.0),
                    groupPricePerLesson = o.optDouble("group_price_per_lesson", 0.0),
                    totalLessonsPaid = o.optInt("total_lessons_paid", 0),
                    totalLessonsSpent = o.optInt("total_lessons_spent", 0),
                    isArchived = o.optBoolean("is_archived", false),
                    isDeleted = false,
                    parentTelegramChatId = o.optString("parent_telegram_chat_id"),
                    studentTelegramChatId = o.optString("student_telegram_chat_id"),
                    parentMaxChatId = o.optString("parent_max_chat_id"),
                    studentMaxChatId = o.optString("student_max_chat_id"),
                    frozenUntil = o.optString("frozen_until"),
                    createdAt = o.optString("created_at"),
                    journalEnabled = o.optBoolean("journal_enabled", false),
                    bookingToken = o.optString("booking_token"),
                    updatedAt = remoteUpdated
                )
            )
        }
        Log.d(TAG, "students принято: ${arr.length()}")
    }

    private suspend fun pullLessons(db: AppDatabase, since: String) {
        val arr = fetch("lessons", since) ?: return
        val batch = mutableListOf<LessonEntity>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optLong("id")
            if (id <= 0) continue
            val remoteUpdated = o.optString("updated_at")
            val remoteDeleted = o.optBoolean("is_deleted", false)
            val local = db.lessonDao().getById(id)
            val pending = db.syncQueueDao().findPending("lessons", id)

            if (remoteDeleted) {
                if (pending == null && local != null) db.lessonDao().deleteById(id)
                continue
            }
            if (pending != null) continue
            if (local != null && local.updatedAt > remoteUpdated) continue
            if (local != null && local.updatedAt.isNotBlank()) {
                val localJson = SyncQueueManager.lessonToJson(local)
                if (detectConflict(db, "lessons", id, local.updatedAt, remoteUpdated, localJson, o)) continue
            }

            batch.add(
                LessonEntity(
                    id = id,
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
                    isDeleted = false,
                    topic = o.optString("topic"),
                    homework = o.optString("homework"),
                    grade = o.optInt("grade", 0),
                    privateNote = o.optString("private_note"),
                    homeworkSent = o.optBoolean("homework_sent", false),
                    priceAtDate = o.optDouble("price_at_date", 0.0),
                    updatedAt = remoteUpdated
                )
            )
        }
        if (batch.isNotEmpty()) db.lessonDao().insertLessons(batch)
        Log.d(TAG, "lessons принято: ${batch.size}")
    }

    private suspend fun pullPayments(db: AppDatabase, since: String) {
        val arr = fetch("payments", since) ?: return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optLong("id")
            if (id <= 0) continue
            val remoteUpdated = o.optString("updated_at")
            val remoteDeleted = o.optBoolean("is_deleted", false)
            val local = db.paymentDao().getById(id)
            val pending = db.syncQueueDao().findPending("payments", id)

            if (remoteDeleted) {
                if (pending == null && local != null) db.paymentDao().deleteById(id)
                continue
            }
            if (pending != null) continue
            if (local != null && local.updatedAt > remoteUpdated) continue
            if (local != null && local.updatedAt.isNotBlank()) {
                val localJson = SyncQueueManager.paymentToJson(local)
                if (detectConflict(db, "payments", id, local.updatedAt, remoteUpdated, localJson, o)) continue
            }

            db.paymentDao().insert(
                PaymentEntity(
                    id = id,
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
                    isDeleted = false,
                    updatedAt = remoteUpdated
                )
            )
        }
        Log.d(TAG, "payments принято: ${arr.length()}")
    }

    /** История ставок: LWW по updated_at, без журнала конфликтов (строки почти не редактируются параллельно). */
    private suspend fun pullPriceHistory(db: AppDatabase, since: String) {
        val arr = fetch("price_history", since) ?: return
        var applied = 0
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optLong("id")
            if (id <= 0) continue
            val remoteUpdated = o.optString("updated_at")
            val remoteDeleted = o.optBoolean("is_deleted", false)
            val local = db.priceHistoryDao().getById(id)
            val pending = db.syncQueueDao().findPending("price_history", id)

            if (remoteDeleted) {
                if (pending == null && local != null) db.priceHistoryDao().deleteById(id)
                continue
            }
            if (pending != null) continue
            if (local != null && local.updatedAt > remoteUpdated) continue

            db.priceHistoryDao().insert(
                PriceHistoryEntity(
                    id = id,
                    studentId = o.optLong("student_id"),
                    price = o.optDouble("price", 0.0),
                    groupPrice = o.optDouble("group_price", 0.0),
                    validFrom = o.optString("valid_from"),
                    comment = o.optString("comment"),
                    createdAt = o.optString("created_at"),
                    updatedBy = o.optString("updated_by"),
                    updatedAt = remoteUpdated,
                    isDeleted = false
                )
            )
            applied++
        }
        Log.d(TAG, "price_history принято: $applied")
    }
}