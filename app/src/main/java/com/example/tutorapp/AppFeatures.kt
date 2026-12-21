package com.example.tutorapp

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.cardview.widget.CardView

/**
 * «🧩 Функции приложения» — мастер-тумблеры неиспользуемых разделов.
 *
 * Секция строится программно и вставляется в существующий контейнер настроек,
 * поэтому fragment_settings.xml не меняется.
 *
 * Тумблер управляет РЕАЛЬНЫМ флагом функции (он уже проверяется по всему
 * приложению) и скрывает соответствующий раздел настроек.
 * Данные при выключении не удаляются.
 *
 * Автопроведение больше не функция: занятия проводятся по окончании
 * в расписании, поэтому его блок здесь прячется навсегда.
 */
object AppFeatures {

    private const val PREFS = "app_settings"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Раздел настроек, который скрывается вместе с функцией (0 = не скрывать). */
    data class Feature(
        val key: String,
        val title: String,
        val hint: String,
        val headerId: Int,
        val get: (Context) -> Boolean,
        val set: (Context, Boolean) -> Unit
    )

    // флаги, у которых раньше не было своего ключа
    fun reportsEnabled(c: Context) = prefs(c).getBoolean("feature_reports", true)
    fun setReportsEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean("feature_reports", v).apply()
    fun telegramEnabled(c: Context) = prefs(c).getBoolean("feature_telegram", true)
    fun setTelegramEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean("feature_telegram", v).apply()
    fun maxEnabled(c: Context) = prefs(c).getBoolean("feature_max", true)
    fun setMaxEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean("feature_max", v).apply()

    private fun notificationsEnabled(c: Context) = prefs(c).getBoolean("notifications_enabled", true)
    private fun setNotificationsEnabled(c: Context, v: Boolean) {
        prefs(c).edit().putBoolean("notifications_enabled", v).apply()
        BackgroundTasks.applyAll(c)
    }

    fun list(): List<Feature> = listOf(
        Feature("journal", "📖 Журнал занятий", "Темы, ДЗ, оценки в редакторе занятия",
            R.id.headerJournal, AppSettings::journalEnabled, AppSettings::setJournalEnabled),
        Feature("booking", "🗓 Онлайн-запись", "Публичная страница слотов и заявки",
            R.id.headerBooking, AppSettings::bookingEnabled, AppSettings::setBookingEnabled),
        Feature("packages", "🎫 Абонементы и пакеты", "Срок действия, сгорание, пакеты занятий",
            R.id.headerSubscription, AppSettings::expiryEnabled, AppSettings::setExpiryEnabled),
        Feature("prices", "💰 Ставки на дату", "История цен: прошлые занятия не дорожают",
            R.id.headerPrices, AppSettings::priceHistoryEnabled, AppSettings::setPriceHistoryEnabled),
        Feature("waitlist", "⏳ Лист ожидания", "Очередь на освободившиеся слоты",
            0, AppSettings::waitlistEnabled, AppSettings::setWaitlistEnabled),
        Feature("notifications", "🔔 Уведомления", "Напоминания о занятиях",
            R.id.headerNotifications, ::notificationsEnabled, ::setNotificationsEnabled),
        Feature("reports", "📊 Отчёты, CSV и чеки", "Состав отчёта, выгрузка, чек самозанятого",
            R.id.headerReports, ::reportsEnabled, ::setReportsEnabled),
        Feature("telegram", "✈️ Telegram", "Отчёты родителям и кнопка «Оплатил»",
            R.id.headerTelegram, ::telegramEnabled, ::setTelegramEnabled),
        Feature("max", "🅼 MAX", "Российский мессенджер",
            R.id.headerMax, ::maxEnabled, ::setMaxEnabled),
        Feature("widget", "📌 Виджет", "Занятия и долги на рабочем столе",
            R.id.headerWidget, AppSettings::widgetEnabled, AppSettings::setWidgetEnabled),
        Feature("autobackup", "💾 Автобэкап", "Ежедневная копия базы",
            0, AppSettings::autoBackupEnabled, AppSettings::setAutoBackupEnabled)
    )

    /**
     * Карточка секции. Возвращает (карточка, шапка, тело) —
     * шапка и тело регистрируются в общий аккордеон настроек.
     */
    fun buildCard(ctx: Context, onChanged: () -> Unit): Triple<CardView, View, View> {
        fun dp(v: Int) = UiKit.dp(ctx, v)

        val card = CardView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            radius = dp(16).toFloat()
            cardElevation = dp(2).toFloat()
            setCardBackgroundColor(UiKit.surface(ctx))
        }

        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        card.addView(column)

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            val tv = android.util.TypedValue()
            if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                setBackgroundResource(tv.resourceId)
            }
        }
        val headerTexts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerTexts.addView(TextView(ctx).apply {
            text = "🧩 Функции приложения"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.textMain(ctx))
        })
        headerTexts.addView(TextView(ctx).apply {
            text = "Включайте только то, чем пользуетесь"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(UiKit.textHint(ctx))
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(headerTexts)
        header.addView(TextView(ctx).apply {
            tag = "arrow"
            text = "▼"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(UiKit.textHint(ctx))
        })
        column.addView(header)

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            visibility = View.GONE
        }
        body.addView(TextView(ctx).apply {
            text = "Выключенная функция исчезает из настроек и перестаёт работать. Данные не удаляются — включите обратно в любой момент."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(UiKit.textHint(ctx))
            setPadding(0, 0, 0, dp(10))
        })

        list().forEach { f ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            val texts = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(TextView(ctx).apply {
                text = f.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.textMain(ctx))
            })
            texts.addView(TextView(ctx).apply {
                text = f.hint
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(UiKit.textHint(ctx))
            })
            row.addView(texts)
            val sw = SwitchCompat(ctx).apply {
                isChecked = f.get(ctx)
                setOnCheckedChangeListener { _, on ->
                    f.set(ctx, on)
                    onChanged()
                }
            }
            row.addView(sw)
            body.addView(row)
        }

        column.addView(body)
        return Triple(card, header, body)
    }

    /** Показывает/скрывает карточки разделов согласно тумблерам. */
    fun applyVisibility(root: View) {
        val ctx = root.context
        list().forEach { f ->
            if (f.headerId == 0) return@forEach
            val header = root.findViewById<View>(f.headerId) ?: return@forEach
            // header → внутренний LinearLayout → CardView
            val inner = header.parent as? View ?: return@forEach
            val card = inner.parent as? View ?: return@forEach
            card.visibility = if (f.get(ctx)) View.VISIBLE else View.GONE
        }
        hideAutoConductBlock(root)
    }

    /**
     * Автопроведение удалено как функция — прячем его блок в «Занятиях».
     * Разметка не меняется, скрываем по id и соседям.
     */
    private fun hideAutoConductBlock(root: View) {
        val sw = root.findViewById<View>(R.id.switchAutoConduct) ?: return
        (sw.parent as? View)?.visibility = View.GONE
        root.findViewById<View>(R.id.rgConductMode)?.visibility = View.GONE

        val sp = root.findViewById<View>(R.id.spinnerAutoDelay)
        if (sp != null) {
            // подпись «Когда обрабатывать занятие:» — сосед сверху
            val parent = sp.parent as? LinearLayout
            val idx = parent?.indexOfChild(sp) ?: -1
            if (parent != null && idx > 0) parent.getChildAt(idx - 1).visibility = View.GONE
            sp.visibility = View.GONE
        }
        val swNotify = root.findViewById<View>(R.id.switchNotifyOnConduct)
        (swNotify?.parent as? View)?.visibility = View.GONE
        root.findViewById<View>(R.id.btnRunAutoConduct)?.visibility = View.GONE
        root.findViewById<View>(R.id.tvAutoConductStatus)?.visibility = View.GONE
    }
}