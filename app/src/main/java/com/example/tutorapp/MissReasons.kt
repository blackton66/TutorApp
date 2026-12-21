package com.example.tutorapp

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Причины пропуска занятия — НА КОНКРЕТНОГО УЧЕНИКА.
 *
 * Уважительная   → с этого ученика деньги НЕ списываем
 * Неуважительная → списываем его личную ставку
 *
 * Хранение (без миграции Room):
 *   ⚠️ Пропуск [<studentId>|<1=уваж/0=неуваж>] <причина>[ — комментарий]
 * Строка живёт в note занятия — поле уже синхронизируется и попадает в бэкап.
 * Старый формат «⚠️ Пропуск: …» (на всё занятие) продолжает читаться.
 */
object MissReasons {

    /** Старая метка — причина на всё занятие (оставлена для совместимости). */
    const val MARK = "⚠️ Пропуск: "

    /** Новая метка — причина на ученика. */
    const val MARK_S = "⚠️ Пропуск ["

    data class Reason(val code: String, val title: String, val excused: Boolean)

    /** Пропуск конкретного ученика. excused = true → не списываем. */
    data class Miss(val studentId: Long, val excused: Boolean, val title: String, val comment: String)

    val EXCUSED = listOf(
        Reason("ill", "Болезнь (со слов родителя)", true),
        Reason("ill_doc", "Болезнь со справкой", true),
        Reason("family", "Семейные обстоятельства / форс-мажор", true),
        Reason("warned", "Предупредил заранее", true),
        Reason("school", "Школа / экзамен / олимпиада", true),
        Reason("tutor", "Отмена по инициативе репетитора", true),
        Reason("other_ok", "Другое (уважительная)", true)
    )

    val NOT_EXCUSED = listOf(
        Reason("forgot", "Забыл", false),
        Reason("overslept", "Проспал", false),
        Reason("noshow", "Не пришёл без предупреждения", false),
        Reason("late", "Опоздал / ушёл раньше", false),
        Reason("late_cancel", "Отмена позже окна без причины", false),
        Reason("other_bad", "Другое (неуважительная)", false)
    )

    val ALL = EXCUSED + NOT_EXCUSED

    fun byCode(code: String): Reason? = ALL.firstOrNull { it.code == code }

    private val LINE_RE = Regex("""^⚠️ Пропуск \[(\d+)\|([01])] (.*)$""")

    // ================= ХРАНЕНИЕ =================

    /** Пишем причину ученику (его прежняя строка заменяется). */
    fun writeFor(
        note: String, studentId: Long, reason: Reason, comment: String, excused: Boolean
    ): String {
        val clean = clearFor(note, studentId)
        val tail = reason.title + if (comment.isBlank()) "" else " — $comment"
        val line = "$MARK_S$studentId|${if (excused) 1 else 0}] $tail"
        return if (clean.isBlank()) line else "$clean\n$line"
    }

    /** Убираем причину конкретного ученика. */
    fun clearFor(note: String, studentId: Long): String =
        note.lines().filterNot { raw ->
            val m = LINE_RE.find(raw.trim())
            m != null && m.groupValues[1].toLongOrNull() == studentId
        }.joinToString("\n").trim()

    /** Пропуск ученика (null = не отмечен). */
    fun missOf(note: String, studentId: Long): Miss? {
        note.lines().forEach { raw ->
            val m = LINE_RE.find(raw.trim()) ?: return@forEach
            val sid = m.groupValues[1].toLongOrNull() ?: return@forEach
            if (sid != studentId) return@forEach
            val body = m.groupValues[3]
            val parts = body.split(" — ", limit = 2)
            return Miss(
                studentId = sid,
                excused = m.groupValues[2] == "1",
                title = parts[0].trim(),
                comment = parts.getOrNull(1)?.trim() ?: ""
            )
        }
        return null
    }

    /** Все отмеченные пропуски занятия. */
    fun misses(note: String): List<Miss> = note.lines().mapNotNull { raw ->
        val m = LINE_RE.find(raw.trim()) ?: return@mapNotNull null
        val sid = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
        val parts = m.groupValues[3].split(" — ", limit = 2)
        Miss(sid, m.groupValues[2] == "1", parts[0].trim(), parts.getOrNull(1)?.trim() ?: "")
    }

    /** Подпись для строки ученика: «Пропуск: Проспал · списано». */
    fun labelFor(note: String, studentId: Long): String {
        val m = missOf(note, studentId) ?: return ""
        return buildString {
            append("Пропуск: ").append(m.title)
            if (m.comment.isNotBlank()) append(" — ").append(m.comment)
            append(if (m.excused) " · не списано" else " · списано")
        }
    }

    /**
     * Тарифицируется ли занятие ДЛЯ КОНКРЕТНОГО УЧЕНИКА.
     * Отменённое занятие и личное событие — никогда.
     * Есть personal-пропуск — решает его причина.
     * Иначе — общий статус занятия.
     */
    fun isBillableFor(lesson: LessonEntity, studentId: Long): Boolean {
        if (lesson.isPersonalEvent() || lesson.status == 2) return false
        val m = missOf(lesson.note, studentId)
        if (m != null) return !m.excused
        return lesson.isBillable()
    }

    // ================= СОВМЕСТИМОСТЬ СО СТАРЫМ ФОРМАТОМ =================

    /** Старая запись причины на всё занятие. */
    fun write(note: String, reason: Reason, comment: String): String {
        val clean = strip(note)
        val line = MARK + reason.title + if (comment.isBlank()) "" else " — $comment"
        return if (clean.isBlank()) line else "$clean\n$line"
    }

    /** Убираем ВСЕ строки пропусков (и старые, и по ученикам). */
    fun strip(note: String): String =
        note.lines().filterNot {
            val t = it.trim(); t.startsWith(MARK) || t.startsWith(MARK_S)
        }.joinToString("\n").trim()

    /** Убираем только старую общую строку, причины учеников сохраняем. */
    fun stripLegacy(note: String): String =
        note.lines().filterNot { it.trim().startsWith(MARK) }.joinToString("\n").trim()

    /** Текст причины для карточки: старая строка или сводка по ученикам. */
    fun reasonOf(note: String): String {
        val legacy = note.lines().firstOrNull { it.trim().startsWith(MARK) }
        if (legacy != null) return legacy.trim().removePrefix(MARK).trim()
        val list = misses(note)
        if (list.isEmpty()) return ""
        return list.joinToString("; ") {
            it.title + if (it.excused) " (не списано)" else " (списано)"
        }
    }

    fun hasReason(note: String): Boolean = reasonOf(note).isNotBlank()

    // ================= ДИАЛОГ =================

    /**
     * Диалог выбора причины.
     * chargeAmount — сколько спишется, если причина неуважительная;
     * allowClear/onClear — показать «Снять пропуск»;
     * onResult(причина, комментарий, invert) — invert = «исключение».
     * ВАЖНО: onResult остаётся последним параметром — старые вызовы с
     * trailing-lambda продолжают компилироваться.
     */
    fun show(
        context: Context,
        subtitle: String,
        chargeAmount: Double,
        currentTitle: String = "",
        allowClear: Boolean = false,
        onClear: (() -> Unit)? = null,
        onResult: (Reason, String, Boolean) -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        card.addView(UiKit.screenTitle(context, "Почему пропущено?"))
        card.addView(TextView(context).apply {
            text = subtitle
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(6))
        })

        val rg = RadioGroup(context).apply { orientation = LinearLayout.VERTICAL }
        val byId = mutableMapOf<Int, Reason>()

        fun header(caption: String, color: String) {
            rg.addView(TextView(context).apply {
                text = caption
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(color))
                setPadding(0, dp(12), 0, dp(2))
            })
        }
        fun addReason(r: Reason) {
            val rb = RadioButton(context).apply {
                id = View.generateViewId()
                text = r.title
                textSize = 15f
                setTextColor(UiKit.textMain(context))
                setPadding(dp(2), dp(6), 0, dp(6))
            }
            byId[rb.id] = r
            rg.addView(rb)
            if (currentTitle.isNotBlank() && currentTitle.startsWith(r.title)) rb.isChecked = true
        }
        header("Уважительная — деньги НЕ списываем", UiKit.GREEN)
        EXCUSED.forEach { addReason(it) }
        header("Неуважительная — списываем", UiKit.RED)
        NOT_EXCUSED.forEach { addReason(it) }
        card.addView(rg)

        val comment = EditText(context).apply {
            hint = "Комментарий (необязательно)"
            textSize = 14f
            setTextColor(UiKit.textMain(context))
            setHintTextColor(UiKit.textHint(context))
            background = UiKit.roundedInt(UiKit.fieldBg(context), 12, context)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        card.addView(comment)

        val cbOverride = CheckBox(context).apply {
            text = "Исключение: переопределить списание"
            textSize = 14f
            setTextColor(UiKit.textMain(context))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        card.addView(cbOverride)

        val hint = TextView(context).apply {
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        }
        card.addView(hint)

        fun selected(): Reason? = byId[rg.checkedRadioButtonId]
        fun refresh() {
            val r = selected()
            if (r == null) {
                hint.text = "Выберите причину"
                hint.setTextColor(UiKit.textHint(context))
                cbOverride.isEnabled = false
                return
            }
            cbOverride.isEnabled = true
            cbOverride.text = if (r.excused) "Исключение: всё равно списать"
            else "Исключение: не списывать"
            // ИСПРАВЛЕНО: уважительная = НЕ списываем; галочка переворачивает решение
            val billable = (!r.excused) xor cbOverride.isChecked
            hint.text = if (billable) "Спишется ${UiKit.money(chargeAmount)}"
            else "Деньги НЕ списываются"
            hint.setTextColor(Color.parseColor(if (billable) UiKit.RED else UiKit.GREEN))
        }
        rg.setOnCheckedChangeListener { _, _ -> refresh() }
        cbOverride.setOnCheckedChangeListener { _, _ -> refresh() }
        refresh()

        if (allowClear && onClear != null) {
            card.addView(UiKit.secondaryButton(context, "🧹 Снять пропуск") {
                dialog.dismiss(); onClear()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            })
        }

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        buttons.addView(UiKit.secondaryButton(context, "Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(10) }
        })
        buttons.addView(UiKit.primaryButton(context, "Сохранить") {
            val r = selected()
            if (r == null) {
                Toast.makeText(context, "Выберите причину", Toast.LENGTH_SHORT).show()
                return@primaryButton
            }
            val text = comment.text.toString().trim()
            val invert = cbOverride.isChecked
            dialog.dismiss()
            onResult(r, text, invert)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(buttons)

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}