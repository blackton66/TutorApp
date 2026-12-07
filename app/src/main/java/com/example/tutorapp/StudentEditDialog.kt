package com.example.tutorapp

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Добавление / редактирование ученика.
 * Две ставки: индивидуальная (обязательно) и групповая (необязательно).
 * Дата рождения хранится в облачной колонке birth_date (как на ПК), без миграции Room.
 */
object StudentEditDialog {

    fun show(
        context: Context,
        existing: StudentEntity? = null,
        onSaved: (StudentEntity) -> Unit
    ) {
        fun dp(v: Int) = UiKit.dp(context, v)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        card.addView(UiKit.screenTitle(context, if (existing == null) "Добавить ученика" else "Изменить ученика"))

        // ОБЩАЯ ИНФОРМАЦИЯ
        card.addView(UiKit.sectionTitle(context, "Общая информация"))

        val (nameRow, nameInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_myplaces, "Имя",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            initial = existing?.name ?: "", required = true
        )
        val (lastRow, lastInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_myplaces, "Фамилия",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            initial = existing?.lastName ?: ""
        )
        val (parentRow, parentInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_info_details, "Имя родителя",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            initial = existing?.parentName ?: ""
        )
        card.addView(nameRow); card.addView(lastRow); card.addView(parentRow)

        // ДАТА РОЖДЕНИЯ (та же колонка, что на ПК)
        val birthInitialIso = if (existing != null) BirthDateManager.cachedIso(context, existing.id) else ""
        val (birthRow, birthInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_my_calendar, "Дата рождения (дд.мм.гггг)",
            InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE,
            initial = BirthDateManager.toHuman(birthInitialIso)
        )
        card.addView(birthRow)

        val birthAge = TextView(context).apply {
            textSize = 12f
            setTextColor(UiKit.textHint(context))
            setPadding(dp(4), 0, 0, dp(4))
            text = "Возраст появится после ввода даты"
        }
        card.addView(birthAge)

        fun refreshBirthAge() {
            val iso = BirthDateManager.toIso(birthInput.text.toString().trim())
            val a = BirthDateManager.age(iso ?: "")
            birthAge.text = when {
                birthInput.text.toString().trim().isEmpty() -> "Необязательно. Можно указать позже в меню ученика"
                a == null -> "Дата в формате дд.мм.гггг, например 12.05.2010"
                a >= 18 -> "Возраст: $a лет · совершеннолетний"
                else -> "Возраст: $a лет"
            }
        }
        birthInput.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { refreshBirthAge() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        refreshBirthAge()

        if (existing != null) {
            val shown = BirthDateManager.toHuman(birthInitialIso)
            BirthDateManager.warm(context, existing.id) { fresh ->
                if (birthInput.text.toString() == shown) {
                    birthInput.setText(BirthDateManager.toHuman(fresh))
                    refreshBirthAge()
                }
            }
        }

        // КОНТАКТЫ
        card.addView(UiKit.sectionTitle(context, "Контакты"))
        val (phoneRow, phoneInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_call, "Телефон",
            InputType.TYPE_CLASS_PHONE, initial = existing?.phone ?: ""
        )
        card.addView(phoneRow)

        // ФИНАНСЫ — ДВЕ ЦЕНЫ
        card.addView(UiKit.sectionTitle(context, "Финансы"))
        card.addView(TextView(context).apply {
            text = "Индивидуальное занятие"
            textSize = 13f
            setTextColor(UiKit.textHint(context))
            setPadding(dp(4), 0, 0, dp(4))
        })
        val (priceRow, priceInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_gallery, "Цена за занятие",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = existing?.pricePerLesson?.let { fmtPrice(it) } ?: "",
            required = true, suffix = "₽"
        )
        card.addView(priceRow)

        card.addView(TextView(context).apply {
            text = "Групповое занятие (пусто = как индивидуальное)"
            textSize = 13f
            setTextColor(UiKit.textHint(context))
            setPadding(dp(4), dp(6), 0, dp(4))
        })
        val (groupPriceRow, groupPriceInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_myplaces, "Цена в группе",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = existing?.groupPricePerLesson?.takeIf { it > 0 }?.let { fmtPrice(it) } ?: "",
            suffix = "₽"
        )
        card.addView(groupPriceRow)

        // быстрые пресеты для группы: -20% / -30% / -50% от соло
        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        listOf("-20%" to 0.8, "-30%" to 0.7, "-50%" to 0.5).forEach { (label, k) ->
            presetRow.addView(TextView(context).apply {
                text = label
                gravity = android.view.Gravity.CENTER
                textSize = 13f
                setTextColor(UiKit.accent(context))
                background = UiKit.outlined(12, UiKit.accent(context), context)
                setPadding(0, dp(9), 0, dp(9))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = dp(6) }
                setOnClickListener {
                    val solo = priceInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
                    if (solo > 0) groupPriceInput.setText(fmtPrice(solo * k))
                }
            })
        }
        card.addView(presetRow)

        val errorText = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.parseColor(UiKit.RED))
            gravity = android.view.Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(errorText)

        // КНОПКИ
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
        val save = UiKit.primaryButton(context, if (existing == null) "Добавить" else "Сохранить") {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        buttons.addView(cancel); buttons.addView(save)
        card.addView(buttons)

        fun validate(): Boolean {
            val ok = nameInput.text.toString().trim().isNotEmpty() &&
                    (priceInput.text.toString().replace(',', '.').toDoubleOrNull() ?: -1.0) >= 0.0
            save.alpha = if (ok) 1f else 0.45f
            save.isEnabled = ok
            return ok
        }

        val watcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { errorText.visibility = View.GONE; validate() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        nameInput.addTextChangedListener(watcher)
        priceInput.addTextChangedListener(watcher)
        validate()

        save.setOnClickListener {
            val name = nameInput.text.toString().trim()
            val price = priceInput.text.toString().replace(',', '.').toDoubleOrNull()
            val groupPrice = groupPriceInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            val birthRaw = birthInput.text.toString().trim()
            val birthIso = BirthDateManager.toIso(birthRaw)

            if (name.isEmpty()) {
                errorText.text = "Укажите имя ученика"; errorText.visibility = View.VISIBLE
                nameInput.requestFocus(); return@setOnClickListener
            }
            if (price == null || price < 0) {
                errorText.text = "Укажите корректную цену"; errorText.visibility = View.VISIBLE
                priceInput.requestFocus(); return@setOnClickListener
            }
            if (birthRaw.isNotEmpty() && birthIso == null) {
                errorText.text = "Дата рождения в формате дд.мм.гггг"; errorText.visibility = View.VISIBLE
                birthInput.requestFocus(); return@setOnClickListener
            }

            // Дата рождения: существующему — сразу в облако, новому — в очередь до синхронизации
            if (existing != null) {
                val current = BirthDateManager.cachedIso(context, existing.id)
                val target = birthIso ?: ""
                if (target != current) {
                    BirthDateManager.saveBirth(context, existing.id, target) { }
                }
            } else if (birthIso != null) {
                val fullName = (name + " " + lastInput.text.toString().trim()).trim()
                BirthDateManager.queuePending(context, fullName, phoneInput.text.toString().trim(), birthIso)
            }
            BirthDateManager.flushPending(context)

            val result = (existing ?: StudentEntity(name = name, pricePerLesson = price)).copy(
                name = name,
                lastName = lastInput.text.toString().trim(),
                parentName = parentInput.text.toString().trim(),
                phone = phoneInput.text.toString().trim(),
                pricePerLesson = price,
                groupPricePerLesson = groupPrice.coerceAtLeast(0.0)
            )
            dialog.dismiss()
            onSaved(result)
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

    private fun fmtPrice(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
}