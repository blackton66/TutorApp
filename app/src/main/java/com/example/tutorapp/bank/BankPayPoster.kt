package com.example.tutorapp.bank

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Общая отправка платежа в облако: используется и экраном, и приёмником уведомлений. */
object BankPayPoster {

    fun deviceTag(ctx: Context): String =
        ctx.getSharedPreferences("itutor_device", Context.MODE_PRIVATE).getString("tag", null)
            ?: ("Android-" + android.os.Build.MODEL).also {
                ctx.getSharedPreferences("itutor_device", Context.MODE_PRIVATE)
                    .edit().putString("tag", it).apply()
            }

    fun post(
        ctx: Context,
        studentId: Long,
        amount: Double,
        lessons: Int,
        type: String,
        date: String,
        comment: String
    ): Boolean = runCatching {
        if (!BankNet.ready()) return@runCatching false
        val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
        val body = JSONObject()
            .put("student_id", studentId)
            .put("amount", amount)
            .put("lessons_count", lessons)
            .put("type", type)
            .put("date", date)
            .put("comment", comment)
            .put("kind", "PAYMENT")
            .put("refund_of_id", 0)
            .put("reason", "")
            .put("valid_until", "")
            .put("expired_lessons", 0)
            .put("is_deleted", false)
            .put("updated_at", stamp)
            .put("updated_by", deviceTag(ctx))
            .toString()

        val c = URL("${BankNet.URL}/rest/v1/payments").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setRequestProperty("apikey", BankNet.KEY)
        c.setRequestProperty("Authorization", "Bearer ${BankNet.KEY}")
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Prefer", "return=minimal")
        c.outputStream.use { it.write("[$body]".toByteArray()) }
        c.responseCode in 200..299
    }.getOrDefault(false)
}