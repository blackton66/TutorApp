package com.example.tutorapp.bank

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Ловит SMS банков (нужно разрешение RECEIVE_SMS). */
class BankSmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (msgs.isEmpty()) return
        val sender = msgs.first().originatingAddress.orEmpty()
        val body = msgs.joinToString("") { it.messageBody.orEmpty() }
        BankPushIntake.onText(context, "sms:$sender", body)
    }
}