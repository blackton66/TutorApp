package com.example.tutorapp

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Кабинет родителя: персональная ссылка на расписание, баланс и журнал ученика.
 * Данные отдаёт edge-функция parent, страница parent.html на Netlify.
 */
object ParentLinkManager {

    private const val PREFS = "parent_links"

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .build()
    }
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun token(c: Context, studentId: Long): String {
        val p = prefs(c)
        var t = p.getString("token_$studentId", "") ?: ""
        if (t.isBlank()) {
            t = UUID.randomUUID().toString().replace("-", "").take(16)
            p.edit().putString("token_$studentId", t).apply()
        }
        return t
    }

    fun financeShown(c: Context, studentId: Long): Boolean =
        prefs(c).getBoolean("finance_$studentId", !AppSettings.reportHideFinanceFromStudent(c))

    fun setFinanceShown(c: Context, studentId: Long, v: Boolean) =
        prefs(c).edit().putBoolean("finance_$studentId", v).apply()

    fun accessEnabled(c: Context, studentId: Long): Boolean =
        prefs(c).getBoolean("enabled_$studentId", true)

    fun setAccessEnabled(c: Context, studentId: Long, v: Boolean) =
        prefs(c).edit().putBoolean("enabled_$studentId", v).apply()

    fun link(c: Context, studentId: Long): String {
        val base = AppSettings.bookingBaseUrl(c).trimEnd('/')
        if (base.isBlank()) return ""
        return "$base/parent.html?t=${token(c, studentId)}"
    }

    /** Публикует (или обновляет) строку доступа в облаке. */
    /** Текст последней ошибки публикации (для показа в UI). */
    var lastError: String = ""
        private set

    /** Публикует (или обновляет) строку доступа в облаке. */
    suspend fun publish(context: Context, student: StudentEntity): Boolean = withContext(Dispatchers.IO) {
        lastError = ""
        if (!SupabaseClient.isConfigured()) {
            lastError = "Supabase не настроен в коде (SUPABASE_URL / KEY)"
            return@withContext false
        }
        try {
            val now = SyncQueueManager.nowIso()
            val payload = JSONObject().apply {
                put("token", token(context, student.id))
                put("student_id", student.id)
                put("enabled", accessEnabled(context, student.id))
                put("show_finance", financeShown(context, student.id))
                put("tutor_name", BookingSync.tutorName(context))
                put("created_at", now)
                put("updated_at", now)
                put("updated_by", DeviceIdentity.tag(context))
            }
            val req = Request.Builder()
                .url("${SupabaseClient.SUPABASE_URL}/rest/v1/parent_access?on_conflict=token")
                .addHeader("apikey", SupabaseClient.SUPABASE_KEY)
                .addHeader("Authorization", "Bearer ${SupabaseClient.SUPABASE_KEY}")
                .addHeader("Content-Type", "application/json")
                .addHeader("Prefer", "resolution=merge-duplicates,return=minimal")
                .post(JSONArray().put(payload).toString().toRequestBody(JSON_TYPE))
                .build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    true
                } else {
                    lastError = "HTTP ${resp.code}: ${body.take(220)}"
                    false
                }
            }
        } catch (e: Exception) {
            lastError = e.message ?: "Ошибка сети"
            false
        }
    }

    // ==================== UI ====================

    fun showDialog(context: Context, db: AppDatabase, student: StudentEntity) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)

        card.addView(UiKit.screenTitle(context, "Кабинет родителя"))
        card.addView(TextView(context).apply {
            text = student.fullName()
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        val status = TextView(context).apply {
            textSize = 13f
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(10))
        }
        card.addView(status)

        val linkView = TextView(context).apply {
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.accent(context))
            gravity = Gravity.CENTER
            background = UiKit.roundedInt(UiKit.fieldBg(context), 12, context)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextIsSelectable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        card.addView(linkView)

        val swFinance = SwitchCompat(context)
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            addView(TextView(context).apply {
                text = "Показывать финансы"
                textSize = 15f
                setTextColor(UiKit.textMain(context))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(swFinance)
        })

        val swAccess = SwitchCompat(context)
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            addView(TextView(context).apply {
                text = "Доступ открыт"
                textSize = 15f
                setTextColor(UiKit.textMain(context))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(swAccess)
        })

        val btnPublish = UiKit.primaryButton(context, "☁️ Опубликовать настройки") {}
        card.addView(btnPublish.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val btnCopy = UiKit.secondaryButton(context, "📋 Копировать") {}
        val btnOpen = UiKit.secondaryButton(context, "🌐 Открыть") {}
        row.addView(btnCopy.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(8) }
        })
        row.addView(btnOpen.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(row)

        val btnShare = UiKit.secondaryButton(context, "📨 Отправить ссылку") {}
        card.addView(btnShare.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        val btnClose = UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }
        card.addView(btnClose)

        // ===== лямбды =====
        val refreshLink = {
            val l = link(context, student.id)
            linkView.text = l.ifBlank {
                "Сначала укажи адрес страницы:\nНастройки → Онлайн-запись → Заявки → 🔗 Ссылка"
            }
        }

        val publishNow = {
            status.text = "Публикуем доступ..."
            CoroutineScope(Dispatchers.IO).launch {
                val ok = publish(context, student)
                withContext(Dispatchers.Main) {
                    status.text = if (ok)
                        "✅ Доступ опубликован. Ссылка работает."
                    else
                        "❌ ${lastError.ifBlank { "Не удалось опубликовать" }}"
                    refreshLink()
                }
            }
        }

        // ===== значения и листенеры =====
        swFinance.isChecked = financeShown(context, student.id)
        swAccess.isChecked = accessEnabled(context, student.id)

        swFinance.setOnCheckedChangeListener { _, on ->
            setFinanceShown(context, student.id, on)
            publishNow()
        }
        swAccess.setOnCheckedChangeListener { _, on ->
            setAccessEnabled(context, student.id, on)
            publishNow()
            Toast.makeText(
                context,
                if (on) "Доступ открыт" else "Доступ закрыт — ссылка перестанет работать",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnPublish.setOnClickListener { publishNow() }

        btnCopy.setOnClickListener {
            val l = link(context, student.id)
            if (l.isBlank()) {
                Toast.makeText(context, "Сначала укажи адрес страницы", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("parent link", l))
            Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
        }

        btnOpen.setOnClickListener {
            val l = link(context, student.id)
            if (l.isBlank()) {
                Toast.makeText(context, "Сначала укажи адрес страницы", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l))) }
        }

        btnShare.setOnClickListener {
            val l = link(context, student.id)
            if (l.isBlank()) {
                Toast.makeText(context, "Сначала укажи адрес страницы", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Здравствуйте! Здесь расписание, баланс и домашние задания ${student.fullName()}:\n$l"
                )
            }
            context.startActivity(Intent.createChooser(share, "Отправить ссылку"))
        }

        refreshLink()
        publishNow()

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}