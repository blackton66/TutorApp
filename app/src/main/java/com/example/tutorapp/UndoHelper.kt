package com.example.tutorapp

import android.app.Activity
import com.google.android.material.snackbar.Snackbar

/**
 * Snackbar «Вернуть» для обратимых действий (смена статуса, перенос, оплата).
 * Для удаления используется UndoManager.
 */
object UndoHelper {

    fun snackbar(activity: Activity?, text: String, onUndo: () -> Unit) {
        val act = activity ?: return
        if (act.isFinishing) return
        val ctx = act.applicationContext
        if (!AppSettings.undoEnabled(ctx)) return

        val root = act.findViewById<android.view.View>(android.R.id.content) ?: return
        Snackbar.make(root, text, AppSettings.undoSeconds(ctx) * 1000)
            .setAction("ВЕРНУТЬ") { onUndo() }
            .show()
    }
}