package com.example.tutorapp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Шаблон недели: набор занятий с привязкой к дню недели и времени.
 */
object WeekTemplateStore {

    private const val PREFS = "week_templates"
    private const val KEY = "templates"

    data class TemplateItem(
        val dayOfWeek: Int,      // Calendar.MONDAY..SUNDAY
        val time: String,
        val durationMinutes: Int,
        val studentIds: List<Long>,
        val isGroup: Boolean,
        val groupName: String?,
        val note: String
    )

    data class Template(val name: String, val items: List<TemplateItem>)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readAll(c: Context): JSONArray =
        runCatching { JSONArray(prefs(c).getString(KEY, "[]") ?: "[]") }.getOrElse { JSONArray() }

    private fun writeAll(c: Context, arr: JSONArray) =
        prefs(c).edit().putString(KEY, arr.toString()).apply()

    fun list(c: Context): List<Template> {
        val arr = readAll(c)
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val itemsArr = o.optJSONArray("items") ?: JSONArray()
            val items = (0 until itemsArr.length()).mapNotNull { j ->
                val it = itemsArr.optJSONObject(j) ?: return@mapNotNull null
                TemplateItem(
                    dayOfWeek = it.optInt("dow"),
                    time = it.optString("time"),
                    durationMinutes = it.optInt("dur", 60),
                    studentIds = it.optString("ids").split(",").mapNotNull { s -> s.toLongOrNull() },
                    isGroup = it.optBoolean("group"),
                    groupName = it.optString("gname").ifBlank { null },
                    note = it.optString("note")
                )
            }
            Template(o.optString("name", "Шаблон"), items)
        }
    }

    fun save(c: Context, template: Template) {
        val arr = readAll(c)
        // заменяем одноимённый
        for (i in arr.length() - 1 downTo 0) {
            if (arr.optJSONObject(i)?.optString("name") == template.name) arr.remove(i)
        }
        val itemsArr = JSONArray()
        template.items.forEach { item ->
            itemsArr.put(JSONObject().apply {
                put("dow", item.dayOfWeek)
                put("time", item.time)
                put("dur", item.durationMinutes)
                put("ids", item.studentIds.joinToString(","))
                put("group", item.isGroup)
                put("gname", item.groupName ?: "")
                put("note", item.note)
            })
        }
        arr.put(JSONObject().apply {
            put("name", template.name)
            put("items", itemsArr)
        })
        writeAll(c, arr)
    }

    fun delete(c: Context, name: String) {
        val arr = readAll(c)
        for (i in arr.length() - 1 downTo 0) {
            if (arr.optJSONObject(i)?.optString("name") == name) arr.remove(i)
        }
        writeAll(c, arr)
    }
}