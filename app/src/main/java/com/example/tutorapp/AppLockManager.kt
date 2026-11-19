package com.example.tutorapp

import android.content.Context

/**
 * Блокировка приложения.
 * Спрашиваем PIN при холодном старте и при возврате из фона дольше GRACE_MS.
 */
object AppLockManager {

    private const val PREFS = "lock_state"
    private const val KEY_LAST_BG = "last_background_at"
    private const val GRACE_MS = 30_000L   // 30 секунд

    /** Разрешено ли показывать контент. */
    @Volatile
    var unlocked: Boolean = false

    /** Чтобы не запускать LockActivity повторно, пока она уже открыта. */
    @Volatile
    var lockScreenShowing: Boolean = false

    fun isEnabled(context: Context): Boolean =
        AppSettings.lockEnabled(context) && AppSettings.lockPin(context).isNotBlank()

    fun shouldLock(context: Context): Boolean {
        if (!isEnabled(context)) return false
        if (lockScreenShowing) return false
        if (unlocked) return false

        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = p.getLong(KEY_LAST_BG, 0L)
        if (last == 0L) return true
        return System.currentTimeMillis() - last > GRACE_MS
    }

    fun onBackground(context: Context) {
        if (lockScreenShowing) return
        unlocked = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_BG, System.currentTimeMillis()).apply()
    }

    fun onUnlocked(context: Context) {
        unlocked = true
        lockScreenShowing = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_BG, System.currentTimeMillis()).apply()
    }

    fun resetSession() {
        unlocked = false
        lockScreenShowing = false
    }

    fun checkPin(context: Context, pin: String): Boolean =
        pin.isNotBlank() && pin == AppSettings.lockPin(context)
}