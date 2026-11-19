package com.example.tutorapp

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/**
 * Единая точка управления темой.
 * Режимы: light | dark | system.
 */
object ThemeHelper {

    private const val PREFS = "app_settings"
    private const val KEY_MODE = "theme_mode"
    private const val KEY_LEGACY = "dark_mode"

    fun getMode(context: Context): String {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getString(KEY_MODE, null)?.let { return it }
        val legacy = if (p.getBoolean(KEY_LEGACY, false)) "dark" else "light"
        p.edit().putString(KEY_MODE, legacy).apply()
        return legacy
    }

    fun setMode(context: Context, mode: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, mode)
            .putBoolean(KEY_LEGACY, mode == "dark")
            .apply()
        apply(mode)
    }

    fun applyFromPrefs(context: Context) = apply(getMode(context))

    fun apply(mode: String) {
        AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                "system" -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_NO
            }
        )
    }
}