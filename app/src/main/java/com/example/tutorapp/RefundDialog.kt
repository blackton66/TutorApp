package com.example.tutorapp

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Возврат платежа (полный / частичный) и ручная корректировка баланса.
 * Возврат — отдельная запись с отрицательной суммой, история сохраняется.
 */
object RefundDialog {

    data class RefundResult(
        val amount: Double,       // положительное число, вернём со знаком минус
        val lessonsCount: Int,    // положительное число
        val reason: String,
        val type: String
    )

    /** Диалог возврата по конкретному платежу. */
    fun showRefund(
        context: Context,
        payment: PaymentEntity,
        alreadyRefundedLessons: Int,
        alreadyRefundedAmount: Double,
        onConfirm: (RefundResult) -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)

        val availableLessons = (payment.lessonsCount - alreadyRefundedLessons).coerceAtLeast(0)
        val availableAmount = (payment.amount - alreadyRefundedAmount).coerceAtLeast(0.0)

        if (availableLessons <= 0 && availableAmount <= 0) {
            AlertDialog.Builder(context)
                .setTitle("Возврат невозможен")
                .setMessage("По этому платежу уже всё возвращено.")
                .setPositiveButton("Понятно", null).show()
            return
        }

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        card.addView(UiKit.screenTitle(context, "Возврат средств"))

        val info = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedInt(UiKit.fieldBg(context), 16, context)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        info.addView(UiKit.infoRow(context, "Платёж от", UiKit.humanDate(payment.date)))
        info.addView(UiKit.infoRow(context, "Внесено", UiKit.money(payment.amount), UiKit.GREEN))
        info.addView(UiKit.infoRow(context, "Занятий", "${payment.lessonsCount}"))
        if (alreadyRefundedLessons > 0) {
            info.addView(UiKit.infoRow(context, "Уже возвращено",
                "${alreadyRefundedLessons} зан. / ${UiKit.money(alreadyRefundedAmount)}", UiKit.ORANGE))
        }
        info.addView(UiKit.infoRow(context, "Доступно к возврату",
            "$availableLessons зан. / ${UiKit.money(availableAmount)}", UiKit.ACCENT))
        card.addView(info)

        card.addView(UiKit.sectionTitle(context, "Сколько вернуть"))

        val (lessonsRow, lessonsInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_agenda, "Занятий к возврату",
            InputType.TYPE_CLASS_NUMBER, initial = availableLessons.toString(), suffix = "зан."
        )
        val (amountRow, amountInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_gallery, "Сумма к возврату",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = fmt(availableAmount), suffix = "₽"
        )
        card.addView(lessonsRow)
        card.addView(amountRow)

        // быстрые кнопки
        val quickRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        listOf("Всё" to 1.0, "Половина" to 0.5, "1 занятие" to -1.0).forEach { (label, k) ->
            quickRow.addView(TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 13f
                setTextColor(UiKit.accent(context))
                background = UiKit.outlined(12, UiKit.accent(context), context)
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(6) }
                setOnClickListener {
                    if (k < 0) {
                        val perLesson = if (payment.lessonsCount > 0) payment.amount / payment.lessonsCount else 0.0
                        lessonsInput.setText("1")
                        amountInput.setText(fmt(perLesson))
                    } else {
                        lessonsInput.setText(Math.round(availableLessons * k).toString())
                        amountInput.setText(fmt(availableAmount * k))
                    }
                }
            })
        }
        card.addView(quickRow)

        card.addView(UiKit.sectionTitle(context, "Причина возврата"))
        val (reasonRow, reasonInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit,
            "Например: переезд, болезнь, ошибка", InputType.TYPE_CLASS_TEXT
        )
        card.addView(reasonRow)

        // способ возврата
        var refundType = payment.type
        val typeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        val typeButtons = mutableListOf<TextView>()
        listOf(TopUpDialog.TYPE_CASH to "Наличные", TopUpDialog.TYPE_TRANSFER to "Перевод").forEach { (code, label) ->
            val btn = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 14f
                setPadding(dp(6), dp(12), dp(6), dp(12))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(6) }
                setOnClickListener {
                    refundType = code
                    typeButtons.forEach { b -> paint(b, b.text.toString() == label, context) }
                }
            }
            paint(btn, code == refundType, context)
            typeButtons.add(btn); typeRow.addView(btn)
        }
        card.addView(typeRow)

        val errorText = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.parseColor(UiKit.RED))
            gravity = Gravity.CENTER
            visibility = android.view.View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(errorText)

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
        buttons.addView(UiKit.primaryButton(context, "Вернуть") {
            val n = lessonsInput.text.toString().toIntOrNull() ?: 0
            val sum = amountInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            val reason = reasonInput.text.toString().trim()

            when {
                n < 0 || sum < 0 -> {
                    errorText.text = "Значения не могут быть отрицательными"
                    errorText.visibility = android.view.View.VISIBLE
                }
                n == 0 && sum == 0.0 -> {
                    errorText.text = "Укажите занятия или сумму"
                    errorText.visibility = android.view.View.VISIBLE
                }
                n > availableLessons -> {
                    errorText.text = "Доступно только $availableLessons зан."
                    errorText.visibility = android.view.View.VISIBLE
                }
                sum > availableAmount + 0.01 -> {
                    errorText.text = "Доступно только ${UiKit.money(availableAmount)}"
                    errorText.visibility = android.view.View.VISIBLE
                }
                reason.isBlank() -> {
                    errorText.text = "Укажите причину возврата"
                    errorText.visibility = android.view.View.VISIBLE
                }
                else -> {
                    dialog.dismiss()
                    onConfirm(RefundResult(sum, n, reason, refundType))
                }
            }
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

    /** Ручная корректировка баланса (± занятия без денег). */
    fun showAdjustment(
        context: Context,
        student: StudentEntity,
        onConfirm: (lessonsDelta: Int, reason: String) -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        card.addView(UiKit.screenTitle(context, "Корректировка баланса"))
        card.addView(TextView(context).apply {
            text = "${student.fullName()}\nТекущий остаток: ${student.remainingLessons()} зан."
            textSize = 15f
            setTextColor(UiKit.textMain(context))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        })
        card.addView(TextView(context).apply {
            text = "Положительное число — начислить занятия\nОтрицательное — списать\nДеньги не меняются"
            textSize = 13f
            setTextColor(UiKit.textHint(context))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        })

        val (deltaRow, deltaInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit, "Изменение (например +2 или -1)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED, initial = "1"
        )
        card.addView(deltaRow)

        val quickRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        listOf(-2, -1, 1, 2).forEach { d ->
            quickRow.addView(TextView(context).apply {
                text = if (d > 0) "+$d" else "$d"
                gravity = Gravity.CENTER
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (d > 0) Color.parseColor(UiKit.GREEN) else Color.parseColor(UiKit.RED))
                background = UiKit.outlined(12, UiKit.textHint(context), context)
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(6) }
                setOnClickListener { deltaInput.setText(d.toString()) }
            })
        }
        card.addView(quickRow)

        val (reasonRow, reasonInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_info_details,
            "Причина (обязательно)", InputType.TYPE_CLASS_TEXT
        )
        card.addView(reasonRow)

        val errorText = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.parseColor(UiKit.RED))
            gravity = Gravity.CENTER
            visibility = android.view.View.GONE
        }
        card.addView(errorText)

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
        buttons.addView(UiKit.primaryButton(context, "Применить") {
            val delta = deltaInput.text.toString().toIntOrNull() ?: 0
            val reason = reasonInput.text.toString().trim()
            when {
                delta == 0 -> { errorText.text = "Введите ненулевое число"; errorText.visibility = android.view.View.VISIBLE }
                reason.isBlank() -> { errorText.text = "Укажите причину"; errorText.visibility = android.view.View.VISIBLE }
                else -> { dialog.dismiss(); onConfirm(delta, reason) }
            }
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

    private fun paint(btn: TextView, selected: Boolean, context: Context) {
        if (selected) {
            btn.background = UiKit.roundedInt(UiKit.accent(context), 12, context)
            btn.setTextColor(Color.WHITE)
            btn.setTypeface(null, Typeface.BOLD)
        } else {
            btn.background = UiKit.outlined(12, UiKit.textHint(context), context)
            btn.setTextColor(UiKit.textHint(context))
            btn.setTypeface(null, Typeface.NORMAL)
        }
    }

    private fun fmt(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else String.format("%.2f", v)
}