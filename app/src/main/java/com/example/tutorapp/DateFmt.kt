package com.example.tutorapp

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Единый формат дат/времени в интерфейсе: дд.мм.гггг [ЧЧ:мм].
 * Технические ISO-строки в БД и очереди не трогаем.
 */
object DateFmt {

    private fun isoDate() = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private fun isoDateTime() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
    private fun outDate() = SimpleDateFormat("dd.MM.yyyy", Locale.US)
    private fun outDateTime() = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US)

    private fun parse(value: String): Date? {
        val v = value.trim()
        if (v.isBlank()) return null
        return try {
            if (v.contains("T")) isoDateTime().parse(v.take(19))
            else isoDate().parse(v.take(10))
        } catch (_: Exception) {
            null
        }
    }

    /** дд.мм.гггг */
    fun date(value: String): String {
        val d = parse(value) ?: return value
        return outDate().format(d)
    }

    /** дд.мм.гггг ЧЧ:мм */
    fun dateTime(value: String): String {
        val d = parse(value) ?: return value
        return outDateTime().format(d)
    }

    /** дд.мм.гггг ЧЧ:мм из millis */
    fun dateTime(millis: Long): String = outDateTime().format(Date(millis))

    fun today(): String = isoDate().format(Date())
}