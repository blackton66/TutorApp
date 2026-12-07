package com.example.tutorapp.bank

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Действие «Создать оплату» из уведомления о поступлении. */
class BankPayReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val studentId = intent.getLongExtra("student_id", 0L)
        val amount = intent.getDoubleExtra("amount", 0.0)
        val payer = intent.getStringExtra("payer").orEmpty()
        val card = intent.getStringExtra("card").orEmpty()
        if (studentId <= 0 || amount <= 0) return

        val app = context.applicationContext
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val cardPart = if (card.isNotBlank()) " · карта *$card" else ""
        val comment = "Плательщик: $payer$cardPart · из пуша"

        thread {
            val ok = BankPayPoster.post(app, studentId, amount, 0, "TRANSFER", date, comment)
            BankPushIntake.notifyResult(app, ok, amount, payer)
        }
    }
}