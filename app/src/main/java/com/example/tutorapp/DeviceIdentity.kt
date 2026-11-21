package com.example.tutorapp

import android.content.Context
import android.os.Build
import java.util.UUID

/**
 * Идентификация устройства для updated_by и журнала конфликтов.
 */
object DeviceIdentity {

    private const val PREFS = "device_identity"
    private const val KEY_ID = "device_id"
    private const val KEY_LABEL = "device_label"

    fun id(context: Context?): String {
        val ctx = context ?: return "unknown"
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var v = p.getString(KEY_ID, "") ?: ""
        if (v.isBlank()) {
            v = UUID.randomUUID().toString().replace("-", "").take(8)
            p.edit().putString(KEY_ID, v).apply()
        }
        return v
    }

    fun label(context: Context?): String {
        val ctx = context ?: return "Неизвестное устройство"
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val custom = p.getString(KEY_LABEL, "") ?: ""
        if (custom.isNotBlank()) return custom
        return "Телефон ${Build.MODEL ?: "Android"}"
    }

    fun setLabel(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_LABEL, value.trim()).apply()
    }

    /** Метка для updated_by: «Телефон Xiaomi 2109119DG#a1b2c3d4». */
    fun tag(context: Context?): String = "${label(context)}#${id(context)}"
}