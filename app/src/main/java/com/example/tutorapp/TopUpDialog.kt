package com.example.tutorapp

import android.app.DatePickerDialog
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Пополнение баланса: пакеты, ставка на дату платежа, срок абонемента.
 */
object TopUpDialog {

    const val TYPE_CASH = "CASH"
    const val TYPE_TRANSFER = "TRANSFER"

    fun typeLabel(type: String): String =
        if (type == TYPE_CASH) "Наличные" else "Перевод"

    data class Result(
        val amount: Double,
        val lessonsCount: Int,
        val type: String,
        val date: String,
        val comment: String,
        val validUntil: String,
        val packageName: String
    )

    /** Старая сигнатура — для совместимости со старыми вызовами. */
    fun show(
        context: Context, student: StudentEntity, debtLessons: Int,
        packages: List<PackageEntity>, onResult: (Result) -> Unit
    ) = show(context, AppDatabase.getDatabase(context), student, debtLessons, packages, onResult)

    fun show(
        context: Context, db: AppDatabase, student: StudentEntity, debtLessons: Int,
        packages: List<PackageEntity>, onResult: (Result) -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val humanFmt = SimpleDateFormat("dd.MM.yyyy", Locale("ru"))
        val scope = CoroutineScope(Dispatchers.IO)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)

        // ===== состояние =====
        var lessons = if (debtLessons > 0) debtLessons else 4
        var amountTouched = false
        var selectedPackage: PackageEntity? = null
        var type = TYPE_CASH
        var validityDays = 0
        var uiSuppress = false
        val cal = Calendar.getInstance()

        // ===== создаём виды (листнеры навесим позже) =====
        card.addView(UiKit.screenTitle(context, "Пополнение баланса"))
        card.addView(TextView(context).apply {
            text = student.fullName()
            textSize = 15f; gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(10))
        })

        val debtChip = TextView(context).apply {
            text = "🔴 Долг: $debtLessons зан. Нажмите, чтобы погасить"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(UiKit.RED))
            gravity = Gravity.CENTER
            background = UiKit.roundedInt(UiKit.dangerBg(context), 12, context)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        if (debtLessons > 0) card.addView(debtChip)

        val pkgButtons = mutableListOf<TextView>()
        if (packages.isNotEmpty()) {
            card.addView(UiKit.sectionTitle(context, "Пакеты"))
            val pkgRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            packages.forEach { pkg ->
                val b = TextView(context).apply {
                    text = "${pkg.name}\n${pkg.lessonsCount} зан."
                    gravity = Gravity.CENTER
                    textSize = 12f
                    setPadding(dp(6), dp(9), dp(6), dp(9))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = dp(5) }
                }
                paintSel(b, false, context)
                pkgButtons.add(b)
                pkgRow.addView(b)
            }
            card.addView(pkgRow)
        }

        val (lessonsRow, lessonsInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_agenda, "Количество занятий",
            InputType.TYPE_CLASS_NUMBER, initial = lessons.toString()
        )
        val (amountRow, amountInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_gallery, "Сумма",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = "0", suffix = "₽"
        )
        card.addView(lessonsRow); card.addView(amountRow)

        card.addView(UiKit.sectionTitle(context, "Способ оплаты"))
        val typeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val cashBtn = TextView(context).apply {
            text = "💵 Наличные"; gravity = Gravity.CENTER; textSize = 14f
            setPadding(0, dp(11), 0, dp(11))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(6) }
        }
        val transferBtn = TextView(context).apply {
            text = "💳 Перевод"; gravity = Gravity.CENTER; textSize = 14f
            setPadding(0, dp(11), 0, dp(11))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        typeRow.addView(cashBtn); typeRow.addView(transferBtn)
        card.addView(typeRow)

        card.addView(UiKit.sectionTitle(context, "Дата платежа"))
        val dateView = TextView(context).apply {
            text = humanFmt.format(cal.time)
            textSize = 16f; gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.accent(context))
            background = UiKit.roundedInt(UiKit.fieldBg(context), 12, context)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        card.addView(dateView)

        card.addView(UiKit.sectionTitle(context, "Срок абонемента"))
        val validityRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        val validityOptions = listOf("∞" to 0, "30 дн" to 30, "60 дн" to 60, "90 дн" to 90)
        val validityButtons = mutableListOf<TextView>()
        validityOptions.forEach { (label, _) ->
            val b = TextView(context).apply {
                text = label; gravity = Gravity.CENTER; textSize = 13f
                setPadding(0, dp(10), 0, dp(10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(5) }
            }
            validityButtons.add(b)
            validityRow.addView(b)
        }
        card.addView(validityRow)

        val validityHint = TextView(context).apply {
            textSize = 12f
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(10))
        }
        card.addView(validityHint)

        val (commentRow, commentInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit, "Комментарий", InputType.TYPE_CLASS_TEXT
        )
        card.addView(commentRow)

        val summary = TextView(context).apply {
            textSize = 13f
            setTextColor(UiKit.textHint(context))
            background = UiKit.roundedInt(UiKit.fieldBg(context), 12, context)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        card.addView(summary)

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val cancelBtn = UiKit.secondaryButton(context, "Отмена") { dialog.dismiss() }
        val saveBtn = UiKit.primaryButton(context, "Сохранить") { /* навесим ниже */ }
        buttons.addView(cancelBtn.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(10) }
        })
        buttons.addView(saveBtn.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(buttons)

        // ===== лямбды (объявлены ДО листенеров) =====
        val paintType = {
            paintSel(cashBtn, type == TYPE_CASH, context)
            paintSel(transferBtn, type == TYPE_TRANSFER, context)
        }
        val paintValidity = {
            validityButtons.forEachIndexed { i, b ->
                paintSel(b, validityOptions[i].second == validityDays, context)
            }
        }
        val paintPackages = {
            pkgButtons.forEachIndexed { i, b ->
                paintSel(b, packages.getOrNull(i)?.id == selectedPackage?.id && selectedPackage != null, context)
            }
        }
        val recompute = {
            val dateStr = fmt.format(cal.time)
            scope.launch {
                val rate = PriceManager.soloPrice(db, student, dateStr)
                withContext(Dispatchers.Main) {
                    if (!amountTouched) {
                        uiSuppress = true
                        amountInput.setText(fmtNum(rate * lessons))
                        uiSuppress = false
                    }
                    val until = if (validityDays > 0) {
                        val c = cal.clone() as Calendar
                        c.add(Calendar.DAY_OF_YEAR, validityDays)
                        fmt.format(c.time)
                    } else ""
                    validityHint.text = if (until.isBlank()) "Абонемент бессрочный"
                    else "Действует до ${UiKit.humanDate(until)}"
                    summary.setTextColor(UiKit.textHint(context))
                    summary.text = "Ставка на ${UiKit.humanDate(dateStr)}: ${UiKit.money(rate)}\n" +
                            "$lessons зан. × ${UiKit.money(rate)} = ${UiKit.money(rate * lessons)}" +
                            (selectedPackage?.let { "\nПакет: ${it.name}" } ?: "")
                }
            }
        }

        // ===== листенеры =====
        debtChip.setOnClickListener {
            uiSuppress = true
            lessonsInput.setText(debtLessons.toString())
            uiSuppress = false
            lessons = debtLessons
            amountTouched = false
            selectedPackage = null
            paintPackages()
            recompute()
        }

        pkgButtons.forEachIndexed { i, b ->
            b.setOnClickListener {
                val pkg = packages[i]
                selectedPackage = pkg
                lessons = pkg.lessonsCount
                validityDays = pkg.daysValid
                uiSuppress = true
                lessonsInput.setText(lessons.toString())
                if (pkg.fixedPrice > 0) {
                    amountTouched = true
                    amountInput.setText(fmtNum(pkg.fixedPrice))
                } else {
                    amountTouched = false
                }
                uiSuppress = false
                paintPackages()
                paintValidity()
                recompute()
            }
        }

        lessonsInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                if (uiSuppress) return
                lessons = s.toString().toIntOrNull() ?: 0
                amountTouched = false
                selectedPackage = null
                paintPackages()
                recompute()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        amountInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                if (uiSuppress) return
                amountTouched = true
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        cashBtn.setOnClickListener { type = TYPE_CASH; paintType() }
        transferBtn.setOnClickListener { type = TYPE_TRANSFER; paintType() }

        dateView.setOnClickListener {
            DatePickerDialog(context, { _, y, m, d ->
                cal.set(y, m, d)
                dateView.text = humanFmt.format(cal.time)
                recompute()
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }

        validityButtons.forEachIndexed { i, b ->
            b.setOnClickListener {
                validityDays = validityOptions[i].second
                selectedPackage = null
                paintPackages()
                paintValidity()
                recompute()
            }
        }

        saveBtn.setOnClickListener {
            val count = lessonsInput.text.toString().toIntOrNull() ?: 0
            val amount = amountInput.text.toString().replace(',', '.').toDoubleOrNull() ?: -1.0
            if (count <= 0 || amount < 0) {
                summary.text = "⚠️ Укажите количество занятий и сумму"
                summary.setTextColor(Color.parseColor(UiKit.RED))
                return@setOnClickListener
            }
            val dateStr = fmt.format(cal.time)
            val until = if (validityDays > 0) {
                val c = cal.clone() as Calendar
                c.add(Calendar.DAY_OF_YEAR, validityDays)
                fmt.format(c.time)
            } else ""
            dialog.dismiss()
            onResult(
                Result(
                    amount = amount, lessonsCount = count, type = type,
                    date = dateStr, comment = commentInput.text.toString().trim(),
                    validUntil = until, packageName = selectedPackage?.name ?: ""
                )
            )
        }

        // ===== начальная отрисовка =====
        paintType()
        paintValidity()
        paintPackages()
        recompute()

        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun paintSel(tv: TextView, selected: Boolean, context: Context) {
        if (selected) {
            tv.background = UiKit.roundedInt(UiKit.accent(context), 12, context)
            tv.setTextColor(Color.WHITE)
            tv.setTypeface(null, Typeface.BOLD)
        } else {
            tv.background = UiKit.outlined(12, UiKit.accent(context), context)
            tv.setTextColor(UiKit.accent(context))
            tv.setTypeface(null, Typeface.NORMAL)
        }
    }

    private fun fmtNum(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
}