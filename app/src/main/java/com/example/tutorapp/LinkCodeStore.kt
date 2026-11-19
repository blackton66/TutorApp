package com.example.tutorapp

import android.content.Context
import org.json.JSONObject

/**
 * Коды привязки мессенджеров: код → studentId.
 * Живут 24 часа, одноразовые.
 */
class LinkCodeStore(context: Context) {

    private val prefs = context.getSharedPreferences("link_codes", Context.MODE_PRIVATE)
    private val KEY = "codes"
    private val TTL = 24L * 60 * 60 * 1000

    private fun read(): JSONObject =
        runCatching { JSONObject(prefs.getString(KEY, "{}") ?: "{}") }.getOrElse { JSONObject() }

    private fun write(obj: JSONObject) = prefs.edit().putString(KEY, obj.toString()).apply()

    /** Генерирует новый код для ученика (старые его коды удаляются). */
    fun generate(studentId: Long): String {
        val obj = read()
        obj.keys().asSequence().toList().forEach { k ->
            if (obj.optJSONObject(k)?.optLong("studentId") == studentId) obj.remove(k)
        }
        val code = randomCode()
        obj.put(code, JSONObject().apply {
            put("studentId", studentId)
            put("created", System.currentTimeMillis())
        })
        write(obj)
        return code
    }

    fun findStudentByCode(code: String): Long? {
        val obj = read()
        val entry = obj.optJSONObject(code.uppercase()) ?: return null
        if (System.currentTimeMillis() - entry.optLong("created") > TTL) {
            obj.remove(code.uppercase()); write(obj); return null
        }
        return entry.optLong("studentId").takeIf { it > 0 }
    }

    fun consume(code: String) {
        val obj = read()
        obj.remove(code.uppercase())
        write(obj)
    }

    fun activeCodeFor(studentId: Long): String? {
        val obj = read()
        obj.keys().asSequence().forEach { k ->
            val e = obj.optJSONObject(k) ?: return@forEach
            if (e.optLong("studentId") == studentId &&
                System.currentTimeMillis() - e.optLong("created") <= TTL) return k
        }
        return null
    }

    private fun randomCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars.random() }.joinToString("")
    }
}