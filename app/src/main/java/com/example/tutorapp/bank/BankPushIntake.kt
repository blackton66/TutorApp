package com.example.tutorapp.bank

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Приём распознанного банковского пуша/SMS: дедуп, авто-создание или черновик-уведомление. */
object BankPushIntake {

    private const val PREFS = "itutor_bank_intake"
    private const val KEY_DUPS = "dups"
    private const val CHANNEL = "itutor_bank_push"

    fun autoCreate(ctx: Context): Boolean = BankPushSettings.autoCreate(ctx)

    fun onText(ctx: Context, source: String, text: String) {
        if (text.isBlank()) return
        val s = BankPushSettings
        if (source.startsWith("sms:") && !s.smsEnabled(ctx)) return
        if (s.isIgnored(ctx, text)) return

        val p = BankPushParser.parse(text) ?: return
        if (p.amount < s.minAmount(ctx)) return
        if (!isBankish(ctx, source, text)) return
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

    private fun isBankish(ctx: Context, source: String, text: String): Boolean {
        val src = source.lowercase()
        if (src.startsWith("sms:")) return true
        val s = BankPushSettings
        if (s.isBankPackage(ctx, src)) return true
        return !s.strictPackages(ctx) && s.matchesKeyword(ctx, text)
    }

    // ================= ДЕДУП =================

    private fun isDup(ctx: Context, raw: String): Boolean {
        val set = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_DUPS, emptySet()) ?: emptySet()
        return set.contains(raw.hashCode().toString())
    }

    private fun markDup(ctx: Context, raw: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val base = prefs.getStringSet(KEY_DUPS, emptySet()) ?: emptySet()
        val set = base.toMutableSet()
        set.add(raw.hashCode().toString())
        while (set.size > 300) {
            val oldest = set.firstOrNull() ?: break
            set.remove(oldest)
        }
        prefs.edit().putStringSet(KEY_DUPS, set).apply()
    }

    // ================= УВЕДОМЛЕНИЯ =================

    private fun ensureChannel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Оплаты из пушей", NotificationManager.IMPORTANCE_HIGH)
                )
            }
        }
    }

    private fun builder(ctx: Context): NotificationCompat.Builder =
        NotificationCompat.Builder(ctx, CHANNEL)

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
                android.R.drawable.ic_menu_edit, "Открыть",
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
                android.R.drawable.ic_menu_save, "Создать оплату",
                PendingIntent.getBroadcast(ctx, id + 1, createIntent, flags)
            )
        }

        nm.notify(id, b.build())
    }

    fun notifyResult(ctx: Context, ok: Boolean, amount: Double, payerName: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureChannel(nm)
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        nm.notify(
            id,
            builder(ctx)
                .setSmallIcon(android.R.drawable.ic_menu_save)
                .setContentTitle(if (ok) "✅ Оплата создана" else "❌ Ошибка сохранения")
                .setContentText("${amount.toInt()} ₽ · $payerName")
                .setAutoCancel(true)
                .build()
        )
    }
}