package com.example.tutorapp

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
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

/**
 * Управление пакетами абонементов: «N занятий / M дней».
 */
object PackageManager {

    /** Создаёт стартовые пакеты, если их ещё нет. */
    suspend fun ensureDefaults(db: AppDatabase) {
        if (db.packageDao().count() > 0) return
        db.packageDao().insertAll(
            listOf(
                PackageEntity(name = "Пробное", lessonsCount = 1, daysValid = 0, sortOrder = 1),
                PackageEntity(name = "Стандарт", lessonsCount = 4, daysValid = 30, sortOrder = 2),
                PackageEntity(name = "Оптимальный", lessonsCount = 8, daysValid = 60, sortOrder = 3),
                PackageEntity(name = "Максимальный", lessonsCount = 12, daysValid = 90, sortOrder = 4)
            )
        )
    }

    fun showManager(context: Context, db: AppDatabase, onChanged: () -> Unit) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        dialog.setContentView(ScrollView(context).apply { addView(card) })

        fun dp(v: Int) = UiKit.dp(context, v)

        fun render(list: List<PackageEntity>) {
            card.removeAllViews()
            card.addView(UiKit.screenTitle(context, "Пакеты абонементов"))
            card.addView(TextView(context).apply {
                text = "Пакет задаёт количество занятий и срок. При пополнении выбирается одним тапом."
                textSize = 13f
                setTextColor(UiKit.textHint(context))
                setPadding(0, 0, 0, dp(12))
            })

            if (list.isEmpty()) {
                card.addView(TextView(context).apply {
                    text = "Пакетов пока нет"
                    gravity = Gravity.CENTER
                    setTextColor(UiKit.textHint(context))
                    setPadding(0, dp(12), 0, dp(12))
                })
            }

            list.forEach { pkg ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }
                row.addView(UiKit.infoRow(context, pkg.name, "${pkg.lessonsCount} зан."))
                row.addView(UiKit.infoRow(context, "Срок",
                    if (pkg.daysValid > 0) "${pkg.daysValid} дней" else "бессрочно"))
                if (pkg.fixedPrice > 0) {
                    row.addView(UiKit.infoRow(context, "Фикс. цена", UiKit.money(pkg.fixedPrice), UiKit.GREEN))
                }

                val btns = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(10) }
                }
                btns.addView(UiKit.secondaryButton(context, "Изменить") {
                    editDialog(context, pkg) { updated ->
                        CoroutineScope(Dispatchers.IO).launch {
                            db.packageDao().update(updated)
                            val fresh = db.packageDao().getAllOnce()
                            withContext(Dispatchers.Main) { render(fresh); onChanged() }
                        }
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = dp(8) }
                })
                btns.addView(UiKit.secondaryButton(context, "Удалить") {
                    AlertDialog.Builder(context)
                        .setTitle("Удалить пакет?").setMessage(pkg.name)
                        .setPositiveButton("Удалить") { _, _ ->
                            CoroutineScope(Dispatchers.IO).launch {
                                db.packageDao().deleteById(pkg.id)
                                val fresh = db.packageDao().getAllOnce()
                                withContext(Dispatchers.Main) { render(fresh); onChanged() }
                            }
                        }
                        .setNegativeButton("Отмена", null).show()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(btns)
                card.addView(row)
            }

            card.addView(UiKit.primaryButton(context, "➕ Добавить пакет") {
                editDialog(context, null) { created ->
                    CoroutineScope(Dispatchers.IO).launch {
                        db.packageDao().insert(created)
                        val fresh = db.packageDao().getAllOnce()
                        withContext(Dispatchers.Main) { render(fresh); onChanged() }
                    }
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            })
            card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            })
        }

        CoroutineScope(Dispatchers.IO).launch {
            val list = db.packageDao().getAllOnce()
            withContext(Dispatchers.Main) { render(list) }
        }

        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun editDialog(context: Context, existing: PackageEntity?, onSave: (PackageEntity) -> Unit) {
        fun dp(v: Int) = UiKit.dp(context, v)
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        card.addView(UiKit.screenTitle(context, if (existing == null) "Новый пакет" else "Изменить пакет"))

        val (nameRow, nameInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_edit, "Название пакета",
            InputType.TYPE_CLASS_TEXT, initial = existing?.name ?: ""
        )
        val (countRow, countInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_agenda, "Количество занятий",
            InputType.TYPE_CLASS_NUMBER, initial = (existing?.lessonsCount ?: 8).toString()
        )
        val (daysRow, daysInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_my_calendar, "Срок в днях (0 = бессрочно)",
            InputType.TYPE_CLASS_NUMBER, initial = (existing?.daysValid ?: 30).toString()
        )
        val (priceRow, priceInput, _) = UiKit.fieldRow(
            context, android.R.drawable.ic_menu_gallery, "Фикс. цена (0 = по ставке ученика)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = existing?.fixedPrice?.let {
                if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
            } ?: "0"
        )
        card.addView(nameRow); card.addView(countRow); card.addView(daysRow); card.addView(priceRow)

        card.addView(TextView(context).apply {
            text = "Фиксированная цена удобна для скидочных пакетов: например 8 занятий за 6000 ₽ вместо 6400 ₽."
            textSize = 12f
            setTextColor(UiKit.textHint(context))
            setPadding(0, dp(4), 0, dp(8))
        })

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
            ).apply { topMargin = dp(10) }
        }
        buttons.addView(UiKit.secondaryButton(context, "Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(10) }
        })
        buttons.addView(UiKit.primaryButton(context, "Сохранить") {
            val name = nameInput.text.toString().trim()
            val count = countInput.text.toString().toIntOrNull() ?: 0
            val days = daysInput.text.toString().toIntOrNull() ?: 0
            val price = priceInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
            when {
                name.isBlank() -> { errorText.text = "Введите название"; errorText.visibility = android.view.View.VISIBLE }
                count <= 0 -> { errorText.text = "Занятий должно быть больше нуля"; errorText.visibility = android.view.View.VISIBLE }
                days < 0 || days > 3650 -> { errorText.text = "Срок: 0–3650 дней"; errorText.visibility = android.view.View.VISIBLE }
                price < 0 -> { errorText.text = "Цена не может быть отрицательной"; errorText.visibility = android.view.View.VISIBLE }
                else -> {
                    dialog.dismiss()
                    onSave((existing ?: PackageEntity(name = name, lessonsCount = count, daysValid = days)).copy(
                        name = name, lessonsCount = count, daysValid = days, fixedPrice = price
                    ))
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
}