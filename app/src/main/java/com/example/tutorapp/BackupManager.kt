package com.example.tutorapp

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Полный экспорт/импорт базы в JSON. Версия формата 2.
 */
object BackupManager {

    private const val VERSION = 2

    data class ImportResult(
        val students: Int, val lessons: Int, val payments: Int,
        val prices: Int = 0, val packages: Int = 0, val waitlist: Int = 0
    )

    suspend fun exportToJson(db: AppDatabase): String {
        val students = db.studentDao().getAllStudentsOnce()
        val lessons = db.lessonDao().getAllOnce()
        val payments = db.paymentDao().getAllOnce()
        val prices = db.priceHistoryDao().getAll()
        val packages = db.packageDao().getAllOnce()
        val waitlist = db.waitlistDao().getActive()

        val root = JSONObject().apply {
            put("app", "I.Tutor")
            put("version", VERSION)
            put("createdAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date()))

            put("students", JSONArray().also { arr ->
                students.forEach { s -> arr.put(SyncQueueManager.studentToJson(s)) }
            })
            put("lessons", JSONArray().also { arr ->
                lessons.forEach { l -> arr.put(SyncQueueManager.lessonToJson(l)) }
            })
            put("payments", JSONArray().also { arr ->
                payments.forEach { p -> arr.put(SyncQueueManager.paymentToJson(p)) }
            })
            put("priceHistory", JSONArray().also { arr ->
                prices.forEach { h ->
                    arr.put(JSONObject().apply {
                        put("id", h.id); put("student_id", h.studentId)
                        put("price", h.price); put("group_price", h.groupPrice)
                        put("valid_from", h.validFrom); put("comment", h.comment)
                        put("created_at", h.createdAt)
                    })
                }
            })
            put("packages", JSONArray().also { arr ->
                packages.forEach { p ->
                    arr.put(JSONObject().apply {
                        put("id", p.id); put("name", p.name)
                        put("lessons_count", p.lessonsCount); put("days_valid", p.daysValid)
                        put("fixed_price", p.fixedPrice); put("sort_order", p.sortOrder)
                    })
                }
            })
            put("waitlist", JSONArray().also { arr ->
                waitlist.forEach { w ->
                    arr.put(JSONObject().apply {
                        put("id", w.id); put("student_id", w.studentId)
                        put("day_of_week", w.dayOfWeek)
                        put("from_minutes", w.fromMinutes); put("to_minutes", w.toMinutes)
                        put("comment", w.comment); put("is_active", w.isActive)
                        put("created_at", w.createdAt)
                    })
                }
            })
        }
        return root.toString(2)
    }

    suspend fun importFromJson(db: AppDatabase, json: String, replace: Boolean): ImportResult {
        val root = JSONObject(json)
        if (root.optString("app") != "I.Tutor") throw IllegalArgumentException("Это не бэкап I.Tutor")

        if (replace) {
            db.lessonDao().clearAll()
            db.paymentDao().clearAll()
            db.priceHistoryDao().clearAll()
            db.waitlistDao().clearAll()
            db.packageDao().clearAll()
            db.studentDao().getAllStudentsOnce().forEach { db.studentDao().deleteById(it.id) }
        }

        val existingStudents = db.studentDao().getAllStudentsOnce().map { it.id }.toSet()
        val existingLessons = db.lessonDao().getAllOnce().map { it.id }.toSet()
        val existingPayments = db.paymentDao().getAllOnce().map { it.id }.toSet()

        var sCount = 0; var lCount = 0; var pCount = 0
        var prCount = 0; var pkCount = 0; var wCount = 0

        // УЧЕНИКИ
        val sArr = root.optJSONArray("students") ?: JSONArray()
        for (i in 0 until sArr.length()) {
            val o = sArr.getJSONObject(i)
            val id = o.optLong("id")
            if (!replace && id in existingStudents) continue
            db.studentDao().insert(
                StudentEntity(
                    id = id,
                    name = o.optString("name"),
                    lastName = o.optString("last_name", o.optString("lastName")),
                    parentName = o.optString("parent_name", o.optString("parentName")),
                    phone = o.optString("phone"),
                    pricePerLesson = o.optDouble("price_per_lesson", o.optDouble("pricePerLesson", 0.0)),
                    groupPricePerLesson = o.optDouble("group_price_per_lesson", o.optDouble("groupPricePerLesson", 0.0)),
                    totalLessonsPaid = o.optInt("total_lessons_paid", o.optInt("totalLessonsPaid", 0)),
                    totalLessonsSpent = o.optInt("total_lessons_spent", o.optInt("totalLessonsSpent", 0)),
                    isArchived = o.optBoolean("is_archived", o.optBoolean("isArchived", false)),
                    isDeleted = o.optBoolean("is_deleted", o.optBoolean("isDeleted", false)),
                    parentTelegramChatId = o.optString("parent_telegram_chat_id", o.optString("parentTelegramChatId")),
                    studentTelegramChatId = o.optString("student_telegram_chat_id"),
                    parentMaxChatId = o.optString("parent_max_chat_id"),
                    studentMaxChatId = o.optString("student_max_chat_id"),
                    frozenUntil = o.optString("frozen_until", o.optString("frozenUntil")),
                    createdAt = o.optString("created_at", o.optString("createdAt")),
                    journalEnabled = o.optBoolean("journal_enabled", false),
                    bookingToken = o.optString("booking_token"),
                    updatedAt = o.optString("updated_at", o.optString("updatedAt"))
                )
            )
            sCount++
        }

        // ЗАНЯТИЯ
        val lArr = root.optJSONArray("lessons") ?: JSONArray()
        val lessonBatch = mutableListOf<LessonEntity>()
        for (i in 0 until lArr.length()) {
            val o = lArr.getJSONObject(i)
            val id = o.optLong("id")
            if (!replace && id in existingLessons) continue
            lessonBatch.add(
                LessonEntity(
                    id = id,
                    studentId = o.optLong("student_id", o.optLong("studentId")),
                    studentIds = o.optString("student_ids", o.optString("studentIds")),
                    date = o.optString("date"),
                    time = o.optString("time"),
                    durationMinutes = o.optInt("duration_minutes", o.optInt("durationMinutes", 60)),
                    isGroup = o.optBoolean("is_group", o.optBoolean("isGroup", false)),
                    groupName = o.optString("group_name", o.optString("groupName")).ifBlank { null },
                    status = o.optInt("status", 0),
                    note = o.optString("note"),
                    repeatRule = o.optString("repeat_rule", o.optString("repeatRule")),
                    seriesId = o.optString("series_id", o.optString("seriesId")),
                    isAutoGenerated = o.optBoolean("is_auto_generated", o.optBoolean("isAutoGenerated", false)),
                    groupPriceTotal = o.optDouble("group_price_total", o.optDouble("groupPriceTotal", 0.0)),
                    isDeleted = o.optBoolean("is_deleted", o.optBoolean("isDeleted", false)),
                    topic = o.optString("topic"),
                    homework = o.optString("homework"),
                    grade = o.optInt("grade", 0),
                    privateNote = o.optString("private_note"),
                    homeworkSent = o.optBoolean("homework_sent", false),
                    priceAtDate = o.optDouble("price_at_date", 0.0),
                    updatedAt = o.optString("updated_at", o.optString("updatedAt"))
                )
            )
            lCount++
        }
        if (lessonBatch.isNotEmpty()) db.lessonDao().insertLessons(lessonBatch)

        // ПЛАТЕЖИ
        val pArr = root.optJSONArray("payments") ?: JSONArray()
        for (i in 0 until pArr.length()) {
            val o = pArr.getJSONObject(i)
            val id = o.optLong("id")
            if (!replace && id in existingPayments) continue
            db.paymentDao().insert(
                PaymentEntity(
                    id = id,
                    studentId = o.optLong("student_id", o.optLong("studentId")),
                    amount = o.optDouble("amount", 0.0),
                    lessonsCount = o.optInt("lessons_count", o.optInt("lessonsCount", 0)),
                    type = o.optString("type", "CASH"),
                    date = o.optString("date"),
                    comment = o.optString("comment"),
                    kind = o.optString("kind", "PAYMENT"),
                    refundOfId = o.optLong("refund_of_id", 0),
                    reason = o.optString("reason"),
                    validUntil = o.optString("valid_until"),
                    expiredLessons = o.optInt("expired_lessons", 0),
                    isDeleted = o.optBoolean("is_deleted", o.optBoolean("isDeleted", false)),
                    updatedAt = o.optString("updated_at", o.optString("updatedAt"))
                )
            )
            pCount++
        }

        // ИСТОРИЯ СТАВОК
        val prArr = root.optJSONArray("priceHistory") ?: JSONArray()
        for (i in 0 until prArr.length()) {
            val o = prArr.getJSONObject(i)
            db.priceHistoryDao().insert(
                PriceHistoryEntity(
                    id = if (replace) o.optLong("id") else 0,
                    studentId = o.optLong("student_id"),
                    price = o.optDouble("price", 0.0),
                    groupPrice = o.optDouble("group_price", 0.0),
                    validFrom = o.optString("valid_from"),
                    comment = o.optString("comment"),
                    createdAt = o.optString("created_at")
                )
            )
            prCount++
        }

        // ПАКЕТЫ
        val pkArr = root.optJSONArray("packages") ?: JSONArray()
        for (i in 0 until pkArr.length()) {
            val o = pkArr.getJSONObject(i)
            db.packageDao().insert(
                PackageEntity(
                    id = if (replace) o.optLong("id") else 0,
                    name = o.optString("name"),
                    lessonsCount = o.optInt("lessons_count", 1),
                    daysValid = o.optInt("days_valid", 0),
                    fixedPrice = o.optDouble("fixed_price", 0.0),
                    sortOrder = o.optInt("sort_order", 0)
                )
            )
            pkCount++
        }

        // ЛИСТ ОЖИДАНИЯ
        val wArr = root.optJSONArray("waitlist") ?: JSONArray()
        for (i in 0 until wArr.length()) {
            val o = wArr.getJSONObject(i)
            db.waitlistDao().insert(
                WaitlistEntity(
                    id = if (replace) o.optLong("id") else 0,
                    studentId = o.optLong("student_id"),
                    dayOfWeek = o.optInt("day_of_week", 2),
                    fromMinutes = o.optInt("from_minutes", 1080),
                    toMinutes = o.optInt("to_minutes", 1200),
                    comment = o.optString("comment"),
                    isActive = o.optBoolean("is_active", true),
                    createdAt = o.optString("created_at")
                )
            )
            wCount++
        }

        BalanceCalculator.recalculateAll(db)
        return ImportResult(sCount, lCount, pCount, prCount, pkCount, wCount)
    }

    fun describe(json: String): String {
        val root = JSONObject(json)
        return buildString {
            appendLine("Файл бэкапа I.Tutor")
            appendLine("Формат: v${root.optInt("version", 1)}")
            appendLine("Создан: ${root.optString("createdAt").replace("T", " ")}")
            appendLine()
            appendLine("Учеников: ${root.optJSONArray("students")?.length() ?: 0}")
            appendLine("Занятий: ${root.optJSONArray("lessons")?.length() ?: 0}")
            appendLine("Платежей: ${root.optJSONArray("payments")?.length() ?: 0}")
            appendLine("Ставок в истории: ${root.optJSONArray("priceHistory")?.length() ?: 0}")
            appendLine("Пакетов: ${root.optJSONArray("packages")?.length() ?: 0}")
            appendLine("Лист ожидания: ${root.optJSONArray("waitlist")?.length() ?: 0}")
        }
    }

    fun fileName(): String =
        "itutor_backup_" + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date()) + ".json"
}