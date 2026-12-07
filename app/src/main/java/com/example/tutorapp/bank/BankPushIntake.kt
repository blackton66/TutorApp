package com.example.tutorapp.bank

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Приём текста пуша/SMS: разбор, дедупликация, уведомление с действиями или автосоздание. */
object BankPushIntake {

    private const val PREFS = "itutor_bank_intake"
    private const val KEY_DUPS = "dups"
    private const val KEY_AUTO = "auto_create"
    private const val CHANNEL = "itutor_bank_push"

    private val BANK_PACKAGES = listOf(
        "sberbank", "sber_bank", "sbank", "vtb", "tinkoff", "tbank", "t-bank",
        "alfa", "alfabank", "gazprombank", "gpb", "raiffeisen", "otp",
        "sovcom", "halva", "mtsbank", "mts_bank", "yoomoney", "yandex.money",
        "postbank", "uralsib", "openbank", "rocketbank", "monobank", "privat"
    )

    private val KEYWORDS = Regex(
        """(?i)(поступлени|зачислени|пополнени|перевод вам|получен перевод|входящий перевод|cash ?in)"""
    )

    fun autoCreate(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AUTO, false)

    fun setAutoCreate(ctx: Context, v: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AUTO, v).apply()
    }

    fun onText(ctx: Context, source: String, text: String) {
        if (text.isBlank()) return
        if (!isBankish(source, text)) return
        val p = BankPushParser.parse(text) ?: return
        if (isDup(ctx, p.raw)) return
        markDup(ctx, p.raw)

        val payer = PayersStore.match(ctx, p.sender)
        val studentId = payer?.studentId ?: 0L
        val payerName = payer?.name ?: p.sender.ifBlank { "неизвестный отправитель" }

        if (autoCreate(ctx) && studentId > 0) {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val card = if (p.cardTail.isNotBlank()) " · карта *${p.cardTail}" else ""
            val ok = BankPayPoster.post(
                ctx, studentId, p.amount, 0, "TRANSFER", date,
                "Плательщик: $payerName$card · из пуша (авто)"
            )
            notifyResult(ctx, ok, p.amount, payerName)
        } else {
            notifyDraft(ctx, p, studentId, payerName)
        }
    }

    fun notifyResult(ctx: Context, ok: Boolean, amount: Double, payer: String) {
        notifySimple(
            ctx,
            if (ok) "✅ Оплата создана: ${amount.toInt()} ₽ · $payer"
            else "⚠️ Не удалось создать оплату ${amount.toInt()} ₽ · $payer"
        )
    }

    private fun isBankish(source: String, text: String): Boolean {
        val pkg = source.lowercase()
        if (BANK_PACKAGES.any { pkg.contains(it) }) return true
        if (pkg.startsWith("sms:")) return true
        return KEYWORDS.containsMatchIn(text)
    }

    private fun isDup(ctx: Context, raw: String): Boolean {
        val set = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_DUPS, emptySet()) ?: emptySet()
        return set.contains(hash(raw))
    }

    private fun markDup(ctx: Context, raw: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = (prefs.getStringSet(KEY_DUPS, emptySet()) ?: emptySet()).toMutableSet()
        set.add(hash(raw))
        while (set.size > 100) set.remove(set.first())
        prefs.edit().putStringSet(KEY_DUPS, set).apply()
    }

    private fun hash(s: String): String = "${s.length}:${s.hashCode()}"

    // ================= Уведомления (совместимо с API 24) =================

    private fun ensureChannel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL,
                        "Банковские поступления",
                        NotificationManager.IMPORTANCE_HIGH
                    )
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun builder(ctx: Context): Notification.Builder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(ctx, CHANNEL)
        else Notification.Builder(ctx)

    private fun notifySimple(ctx: Context, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(nm)
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        nm.notify(
            id,
            builder(ctx)
                .setSmallIcon(android.R.drawable.ic_input_add)
                .setContentTitle("I.Tutor")
                .setContentText(text)
                .setAutoCancel(true)
                .build()
        )
    }

    @Suppress("DEPRECATION")
    private fun notifyDraft(ctx: Context, p: ParsedPush, studentId: Long, payerName: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(nm)
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        val openIntent = Intent(ctx, BankPushActivity::class.java).apply {
            putExtra("push_text", p.raw)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val b = builder(ctx)
            .setSmallIcon(android.R.drawable.ic_input_add)
            .setContentTitle("💳 Поступление ${p.amount.toInt()} ₽")
            .setContentText(
                if (studentId > 0) "$payerName · создать оплату?"
                else "$payerName · ученик не распознан, открыть"
            )
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, id, openIntent, flags))
            .addAction(
                android.R.drawable.ic_menu_edit,
                "Открыть",
                PendingIntent.getActivity(ctx, id + 2, openIntent, flags)
            )

        if (studentId > 0) {
            val createIntent = Intent(ctx, BankPayReceiver::class.java).apply {
                putExtra("student_id", studentId)
                putExtra("amount", p.amount)
                putExtra("payer", payerName)
                putExtra("card", p.cardTail)
            }
            b.addAction(
                android.R.drawable.ic_menu_save,
                "Создать оплату",
                PendingIntent.getBroadcast(ctx, id + 1, createIntent, flags)
            )
        }

        nm.notify(id, b.build())
    }
}