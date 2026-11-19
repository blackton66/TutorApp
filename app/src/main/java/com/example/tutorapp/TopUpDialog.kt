package com.example.tutorapp

import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Пополнение баланса с выбором пакета и срока действия.
 * Способы оплаты: Наличные и Перевод (безнал).
 */
object TopUpDialog {

    const val TYPE_CASH = "CASH"
    const val TYPE_TRANSFER = "TRANSFER"

    fun typeLabel(t: String): String = when (t) {
        TYPE_TRANSFER, "CARD" -> "Перевод (безнал)"
        else -> "Наличные"
    }

    data class Result(
        val amount: Double,
        val lessonsCount: Int,
        val date: String,
        val type: String,
        val comment: String,
        /** yyyy-MM-dd или пусто = бессрочно */
        val validUntil: String = "",
        val packageName: String = ""
    )

    fun show(
        context: Context,
        student: StudentEntity,
        debtLessons: Int,
        packages: List<PackageEntity> = emptyList(),
        onSaved: (Result) -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val expiryOn = AppSettings.expiryEnabled(context)
        val fmtIso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val fmtHuman = SimpleDateFormat("d MMMM yyyy", Locale("ru"))

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        card.addView(UiKit.screenTitle(context, "Пополнить баланс"))

        // ДАТА ОПЛАТЫ
        val cal = Calendar.getInstance()
        val (dateRow, dateInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_my_calendar,
            "Дата оплаты", InputType.TYPE_NULL, initial = fmtHuman.format(cal.time)
        )
        dateInput.isFocusable = false; dateInput.isClickable = true
        fun pickDate() {
            DatePickerDialog(context, { _, y, m, d ->
                cal.set(y, m, d); dateInput.setText(fmtHuman.format(cal.time))
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        dateInput.setOnClickListener { pickDate() }
        dateRow.setOnClickListener { pickDate() }
        card.addView(dateRow)

        // УЧЕНИК
        card.addView(UiKit.sectionTitle(context, "Ученик"))
        val studentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.roundedInt(UiKit.fieldBg(context), 16, context)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        studentRow.addView(ImageView(context).apply {
            setImageResource(android.R.drawable.ic_menu_myplaces)
            setColorFilter(UiKit.accent(context))
            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) }
        })
        studentRow.addView(TextView(context).apply {
            text = student.fullName()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.textMain(context))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        studentRow.addView(TextView(context).apply {
            text = UiKit.money(student.pricePerLesson)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(UiKit.accent(context))
            background = UiKit.outlined(12, UiKit.accent(context), context)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        })
        card.addView(studentRow)

        // БАЛАНС
        val balanceCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedInt(UiKit.fieldBg(context), 16, context)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        val remaining = student.remainingLessons()
        balanceCard.addView(UiKit.infoRow(context, "Проведено занятий", "${student.totalLessonsSpent}"))
        balanceCard.addView(UiKit.infoRow(context, "Оплачено занятий", "${student.totalLessonsPaid}"))
        balanceCard.addView(UiKit.infoRow(context,
            if (remaining >= 0) "Остаток занятий" else "Долг занятий",
            "${kotlin.math.abs(remaining)}",
            if (remaining > 0) UiKit.GREEN else if (remaining < 0) UiKit.RED else UiKit.GRAY))
        card.addView(balanceCard)

        // СУММА / ЗАНЯТИЯ
        card.addView(UiKit.sectionTitle(context, "Оплата"))
        val (amountRow, amountInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_gallery, "Сумма оплаты",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            required = true, suffix = "₽"
        )
        val (lessonsRow, lessonsInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_agenda, "Количество занятий",
            InputType.TYPE_CLASS_NUMBER, required = true
        )

        if (debtLessons > 0) {
            val hintRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.roundedInt(UiKit.warnBg(context), 14, context)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            hintRow.addView(TextView(context).apply {
                text = "Неоплаченных: $debtLessons (${UiKit.money(debtLessons * student.pricePerLesson)})"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(UiKit.warnText(context))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            hintRow.addView(TextView(context).apply {
                text = "Покрыть"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.accent(context))
                setOnClickListener { amountInput.setText((debtLessons * student.pricePerLesson).toInt().toString()) }
            })
            card.addView(hintRow)
        }
        card.addView(amountRow)
        card.addView(lessonsRow)

        var validityDays = if (expiryOn) AppSettings.defaultValidityDays(context) else 0
        var chosenPackageName = ""
        val price = student.pricePerLesson.coerceAtLeast(0.01)
        var syncing = false

        fun currentAmount(): Double = amountInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
        fun currentLessons(): Int = lessonsInput.text.toString().toIntOrNull() ?: 0

        lateinit var validityValue: TextView
        lateinit var validityInfo: TextView
        lateinit var resultText: TextView
        lateinit var resultCard: LinearLayout
        lateinit var save: TextView

        fun renderValidity() {
            if (!expiryOn) return
            if (validityDays <= 0) {
                validityValue.text = "Бессрочно"
                validityInfo.text = "Занятия не сгорают"
            } else {
                val until = Calendar.getInstance().apply {
                    time = cal.time
                    add(Calendar.DAY_OF_YEAR, validityDays)
                }
                validityValue.text = "$validityDays дн. · до ${fmtHuman.format(until.time)}"
                validityInfo.text = "Неиспользованные занятия сгорят после этой даты"
            }
        }

        fun refreshResult() {
            val add = currentLessons()
            val newRemaining = remaining + add
            resultText.text = when {
                newRemaining > 0 -> "Остаток после оплаты: $newRemaining зан. (переплата ${UiKit.money(newRemaining * price)})"
                newRemaining < 0 -> "Останется долг: ${-newRemaining} зан. (${UiKit.money(-newRemaining * price)})"
                else -> "После оплаты баланс будет нулевым"
            }
            resultCard.background = UiKit.roundedInt(
                when {
                    newRemaining > 0 -> UiKit.successBg(context)
                    newRemaining < 0 -> UiKit.dangerBg(context)
                    else -> UiKit.fieldBg(context)
                }, 16, context
            )
            resultText.setTextColor(
                when {
                    newRemaining > 0 -> UiKit.successText(context)
                    newRemaining < 0 -> UiKit.dangerText(context)
                    else -> UiKit.textMain(context)
                }
            )
            val ok = currentAmount() > 0 && add > 0
            save.alpha = if (ok) 1f else 0.45f
            save.isEnabled = ok
        }

        // ===== ПАКЕТЫ =====
        if (packages.isNotEmpty()) {
            card.addView(UiKit.sectionTitle(context, "Пакеты"))
            val pkgContainer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            packages.forEach { pkg ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.outlined(14, UiKit.accent(context), context)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                row.addView(TextView(context).apply {
                    text = pkg.name
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(UiKit.textMain(context))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                val sum = if (pkg.fixedPrice > 0) pkg.fixedPrice else pkg.lessonsCount * price
                row.addView(TextView(context).apply {
                    text = buildString {
                        append("${pkg.lessonsCount} зан.")
                        if (pkg.daysValid > 0) append(" · ${pkg.daysValid} дн.")
                        append("\n${UiKit.money(sum)}")
                    }
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    gravity = Gravity.END
                    setTextColor(UiKit.accent(context))
                })
                pkgContainer.addView(row)
            }
            card.addView(pkgContainer)
        } else {
            val quickRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            listOf(1, 4, 8, 12).forEach { n ->
                quickRow.addView(TextView(context).apply {
                    text = "$n зан."
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(UiKit.accent(context))
                    background = UiKit.outlined(12, UiKit.accent(context), context)
                    setPadding(0, dp(10), 0, dp(10))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = dp(6) }
                    setOnClickListener { lessonsInput.setText(n.toString()) }
                })
            }
            card.addView(quickRow)
        }

        // ===== СРОК ДЕЙСТВИЯ =====
        if (expiryOn) {
            card.addView(UiKit.sectionTitle(context, "Срок действия"))
            validityValue = TextView(context).apply {
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.accent(context))
                gravity = Gravity.CENTER
                background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            card.addView(validityValue)

            val termRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            listOf(0 to "∞", 30 to "30д", 60 to "60д", 90 to "90д").forEach { (days, label) ->
                termRow.addView(TextView(context).apply {
                    text = label
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(UiKit.accent(context))
                    background = UiKit.outlined(12, UiKit.accent(context), context)
                    setPadding(0, dp(10), 0, dp(10))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = dp(6) }
                    setOnClickListener {
                        validityDays = days; chosenPackageName = ""
                        renderValidity(); refreshResult()
                    }
                })
            }
            card.addView(termRow)

            val customRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }
            customRow.addView(UiKit.secondaryButton(context, "✏️ Своё число дней") {
                val input = EditText(context).apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                    setText(validityDays.toString())
                    setTextColor(UiKit.textMain(context))
                }
                val pad = dp(24)
                val box = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(pad, pad / 2, pad, 0)
                    addView(TextView(context).apply {
                        text = "Сколько дней действует абонемент?\n0 = бессрочно"
                        setTextColor(UiKit.textHint(context))
                        setPadding(0, 0, 0, dp(8))
                    })
                    addView(input)
                }
                android.app.AlertDialog.Builder(context)
                    .setTitle("Срок абонемента")
                    .setView(box)
                    .setPositiveButton("OK") { _, _ ->
                        validityDays = (input.text.toString().toIntOrNull() ?: 0).coerceIn(0, 3650)
                        chosenPackageName = ""
                        renderValidity(); refreshResult()
                    }
                    .setNegativeButton("Отмена", null).show()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(8) }
            })
            customRow.addView(UiKit.secondaryButton(context, "📅 До даты") {
                val target = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 30) }
                DatePickerDialog(context, { _, y, m, d ->
                    target.set(y, m, d)
                    val diff = ((target.timeInMillis - cal.timeInMillis) / 86400000L).toInt()
                    validityDays = diff.coerceAtLeast(0)
                    chosenPackageName = ""
                    renderValidity(); refreshResult()
                }, target.get(Calendar.YEAR), target.get(Calendar.MONTH), target.get(Calendar.DAY_OF_MONTH)).show()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(customRow)

            validityInfo = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(UiKit.textHint(context))
                setPadding(0, 0, 0, dp(10))
            }
            card.addView(validityInfo)
            renderValidity()
        }

        // СПОСОБ ОПЛАТЫ
        var payType = TYPE_CASH
        val typeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6); bottomMargin = dp(6) }
        }
        val typeButtons = mutableListOf<TextView>()
        listOf(TYPE_CASH to "Наличные", TYPE_TRANSFER to "Перевод (безнал)").forEach { (code, label) ->
            val btn = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(6), dp(12), dp(6), dp(12))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(6) }
                setOnClickListener {
                    payType = code
                    typeButtons.forEach { b -> styleType(b, b.text.toString() == label, context) }
                }
            }
            styleType(btn, code == payType, context)
            typeButtons.add(btn); typeRow.addView(btn)
        }
        card.addView(typeRow)

        val (commentRow, commentInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit,
            "Комментарий (необязательно)", InputType.TYPE_CLASS_TEXT
        )
        card.addView(commentRow)

        // ПРОГНОЗ
        resultCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        resultText = TextView(context).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f) }
        resultCard.addView(resultText)
        card.addView(resultCard)

        val errorText = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor(UiKit.RED))
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(errorText)

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val cancel = UiKit.secondaryButton(context, "Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(10) }
        }
        save = UiKit.primaryButton(context, "Пополнить") {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        buttons.addView(cancel); buttons.addView(save)
        card.addView(buttons)

        // привязка кликов пакетов после создания save/resultText
        if (packages.isNotEmpty()) {
            val container = card.findViewWithTag<LinearLayout>("pkgContainer")
            // клики навешиваем ниже отдельным проходом
        }
        var pkgIndex = 0
        fun walk(v: View) {
            if (v is LinearLayout) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        // навешиваем обработчики на строки пакетов
        if (packages.isNotEmpty()) {
            val sectionIdx = (0 until card.childCount).firstOrNull {
                val c = card.getChildAt(it)
                c is LinearLayout && c.childCount == packages.size &&
                        (c.getChildAt(0) as? LinearLayout)?.let { r ->
                            (r.getChildAt(0) as? TextView)?.text == packages[0].name
                        } == true
            }
            if (sectionIdx != null) {
                val container = card.getChildAt(sectionIdx) as LinearLayout
                packages.forEachIndexed { i, pkg ->
                    container.getChildAt(i).setOnClickListener {
                        syncing = true
                        lessonsInput.setText(pkg.lessonsCount.toString())
                        val sum = if (pkg.fixedPrice > 0) pkg.fixedPrice else pkg.lessonsCount * price
                        amountInput.setText(if (sum % 1.0 == 0.0) sum.toInt().toString() else sum.toString())
                        syncing = false
                        validityDays = pkg.daysValid
                        chosenPackageName = pkg.name
                        if (expiryOn) renderValidity()
                        refreshResult()
                    }
                }
            }
        }

        amountInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (syncing) return
                syncing = true
                val amount = currentAmount()
                if (amount > 0) {
                    val n = Math.floor(amount / price).toInt()
                    lessonsInput.setText(if (n > 0) n.toString() else "")
                }
                syncing = false
                errorText.visibility = View.GONE
                refreshResult()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        lessonsInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (syncing) return
                syncing = true
                val n = currentLessons()
                if (n > 0) {
                    val sum = n * price
                    amountInput.setText(if (sum % 1.0 == 0.0) sum.toInt().toString() else sum.toString())
                }
                syncing = false
                errorText.visibility = View.GONE
                refreshResult()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        lessonsInput.setText((if (debtLessons > 0) debtLessons else 4).toString())
        refreshResult()

        save.setOnClickListener {
            val amount = currentAmount()
            val n = currentLessons()
            if (amount <= 0) {
                errorText.text = "Введите сумму больше нуля"; errorText.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (n <= 0) {
                errorText.text = "Укажите количество занятий"; errorText.visibility = View.VISIBLE
                return@setOnClickListener
            }
            val validUntil = if (expiryOn && validityDays > 0) {
                val until = Calendar.getInstance().apply {
                    time = cal.time
                    add(Calendar.DAY_OF_YEAR, validityDays)
                }
                fmtIso.format(until.time)
            } else ""

            dialog.dismiss()
            onSaved(Result(amount, n, fmtIso.format(cal.time), payType,
                commentInput.text.toString().trim(), validUntil, chosenPackageName))
        }

        dialog.setContentView(ScrollView(context).apply {
            addView(card); isVerticalScrollBarEnabled = false
        })
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun styleType(btn: TextView, selected: Boolean, context: Context) {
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
}