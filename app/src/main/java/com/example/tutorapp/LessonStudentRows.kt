package com.example.tutorapp

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Один участник занятия: имя, ЛИЧНАЯ стоимость, кнопка оплаты и пропуск.
 * Используется и в расписании, и в финансах — вид одинаковый.
 */
data class LessonParticipant(
    val studentId: Long,
    val name: String,
    val price: Double,
    val paid: Boolean,
    val frozen: Boolean = false,
    /** списывается ли занятие с этого ученика (влияет только на подсветку) */
    val billable: Boolean = true,
    /** подпись пропуска: «Пропуск: Проспал · списано» */
    val missLabel: String = "",
    /** показывать ли кнопку оплаты (нет у отменённого и уважительного пропуска) */
    val payAllowed: Boolean = true,
    /** кнопка активна — занятие уже началось */
    val payEnabled: Boolean = true,
    /** подсказка под ценой: «Оплата откроется в 13:00» */
    val payHint: String = ""
)

/**
 * Строки «ученик + его цена + кнопка оплаты» внутри карточки занятия.
 * Контейнер лежит в КОРНЕ карточки, поэтому строки идут на всю ширину.
 * Долгий тап по строке — отметить/изменить причину пропуска этого ученика.
 */
object LessonStudentRows {

    /**
     * container   — вертикальный контейнер в корне карточки;
     * showPay     — занятие вообще допускает оплату (не отменено, не личное);
     * alwaysShow  — true: строка даже для одного ученика;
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

            val payHint = row.findViewById<TextView>(R.id.tvRowPayHint)
            if (p.payHint.isNotBlank()) {
                payHint.visibility = View.VISIBLE
                payHint.text = p.payHint
                payHint.setTextColor(UiKit.textHint(ctx))
            } else payHint.visibility = View.GONE

            val btn = row.findViewById<Button>(R.id.btnRowPay)
            val state = row.findViewById<TextView>(R.id.tvRowPayState)

            if (showPay && p.payAllowed) {
                btn.visibility = View.VISIBLE
                state.visibility = View.GONE
                btn.text = if (p.paid) "ОПЛАЧЕНО" else "НЕ ОПЛАЧЕНО"
                btn.setTextColor(Color.WHITE)
                btn.isEnabled = p.payEnabled
                btn.isClickable = p.payEnabled
                btn.alpha = if (p.payEnabled) 1f else 0.45f
                btn.backgroundTintList = ColorStateList.valueOf(
                    when {
                        !p.payEnabled -> Color.parseColor(UiKit.GRAY)
                        p.paid -> Color.parseColor(UiKit.GREEN)
                        else -> Color.parseColor(UiKit.ORANGE)
                    }
                )
                btn.setOnClickListener(if (p.payEnabled) View.OnClickListener { onPay(p) } else null)
            } else {
                btn.visibility = View.GONE
                btn.setOnClickListener(null)
                state.visibility = View.VISIBLE
                state.text = when {
                    p.paid -> "оплачено"
                    p.missLabel.isNotBlank() && !p.billable -> "пропуск\nне списывается"
                    else -> "занятие отменено"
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