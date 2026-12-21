package com.example.tutorapp

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Один участник занятия: имя, ЛИЧНАЯ стоимость, статус оплаты и пропуск.
 * Используется и в расписании, и в финансах — вид одинаковый.
 */
data class LessonParticipant(
    val studentId: Long,
    val name: String,
    val price: Double,
    val paid: Boolean,
    val frozen: Boolean = false,
    /** тарифицируется ли занятие лично для этого ученика */
    val billable: Boolean = true,
    /** подпись пропуска: «Пропуск: Проспал · списано» */
    val missLabel: String = ""
)

/**
 * Строки «ученик + его цена + кнопка оплаты» внутри карточки занятия.
 * Контейнер лежит в КОРНЕ карточки, поэтому строки идут на всю ширину.
 * Долгий тап по строке — отметить/изменить причину пропуска этого ученика.
 */
object LessonStudentRows {

    /**
     * container   — вертикальный контейнер в корне карточки;
     * showPay     — можно ли ставить оплату (отменённое/личное — нельзя);
     * alwaysShow  — true: строка даже для одного ученика,
     *               false: только для группы;
     * showNames   — false: имя уже в заголовке карточки;
     * onMiss      — долгий тап по строке (причина пропуска ученика).
     */
    fun bind(
        container: LinearLayout,
        participants: List<LessonParticipant>,
        showPay: Boolean,
        alwaysShow: Boolean,
        showNames: Boolean = true,
        onMiss: ((LessonParticipant) -> Unit)? = null,
        onPay: (LessonParticipant) -> Unit
    ) {
        container.removeAllViews()
        val visible = participants.isNotEmpty() && (alwaysShow || participants.size > 1)
        container.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) return

        val ctx = container.context
        val inflater = LayoutInflater.from(ctx)
        participants.forEach { p ->
            val row = inflater.inflate(R.layout.item_lesson_student, container, false)
            row.background = UiKit.roundedInt(UiKit.fieldBg(ctx), 12, ctx)

            val name = row.findViewById<TextView>(R.id.tvRowStudentName)
            name.text = when {
                !showNames -> "Оплата занятия"
                p.frozen -> "${p.name} ❄️"
                else -> p.name
            }
            name.setTextColor(UiKit.textMain(ctx))

            val price = row.findViewById<TextView>(R.id.tvRowStudentPrice)
            price.text = buildString {
                append(UiKit.money(p.price))
                if (p.missLabel.isNotBlank()) append(" · ").append(p.missLabel)
            }
            price.setTextColor(
                if (p.missLabel.isNotBlank() && !p.billable) Color.parseColor(UiKit.GREEN)
                else UiKit.textHint(ctx)
            )

            val btn = row.findViewById<Button>(R.id.btnRowPay)
            val state = row.findViewById<TextView>(R.id.tvRowPayState)
            if (showPay && p.billable) {
                btn.visibility = View.VISIBLE
                state.visibility = View.GONE
                btn.text = if (p.paid) "ОПЛАЧЕНО" else "НЕ ОПЛАЧЕНО"
                btn.setTextColor(Color.WHITE)
                btn.backgroundTintList = ColorStateList.valueOf(
                    Color.parseColor(if (p.paid) UiKit.GREEN else UiKit.ORANGE)
                )
                btn.setOnClickListener { onPay(p) }
            } else {
                btn.visibility = View.GONE
                state.visibility = View.VISIBLE
                state.text = when {
                    p.paid -> "оплачено"
                    p.missLabel.isNotBlank() && !p.billable -> "не списано"
                    else -> "не тарифицируется"
                }
                state.setTextColor(UiKit.textHint(ctx))
            }

            if (onMiss != null) {
                row.isLongClickable = true
                row.setOnLongClickListener { onMiss(p); true }
            } else {
                row.setOnLongClickListener(null)
                row.isLongClickable = false
            }

            container.addView(row)
        }
    }
}