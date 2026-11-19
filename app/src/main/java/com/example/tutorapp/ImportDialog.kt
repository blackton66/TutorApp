package com.example.tutorapp

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Импорт CSV: предпросмотр, сопоставление колонок, выбор режима.
 */
object ImportDialog {

    fun show(context: Context, db: AppDatabase, uri: Uri, onDone: () -> Unit) {
        val table = try {
            CsvImporter.read(context, uri)
        } catch (e: Exception) {
            Toast.makeText(context, "Не удалось прочитать файл: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(context)
        dialog.setContentView(ScrollView(context).apply { addView(card) })

        fun dp(v: Int) = UiKit.dp(context, v)

        var mode = CsvImporter.Mode.WITH_LESSONS
        val previewBox = LinearLayout(context)
        lateinit var importButton: TextView

        fun updatePreview() {
            previewBox.removeAllViews()
            val p = CsvImporter.preview(table)
            previewBox.background = UiKit.roundedInt(
                if (p.warnings.isEmpty()) UiKit.successBg(context) else UiKit.warnBg(context),
                14, context
            )
            previewBox.addView(TextView(context).apply {
                text = "Будет создано:"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.textMain(context))
                setPadding(0, 0, 0, dp(6))
            })
            previewBox.addView(UiKit.infoRow(context, "Учеников", "${p.students}"))
            previewBox.addView(UiKit.infoRow(context, "Занятий", "${p.lessons}"))
            previewBox.addView(UiKit.infoRow(context, "Платежей", "${p.payments}"))
            p.warnings.forEach { w ->
                previewBox.addView(TextView(context).apply {
                    text = "⚠ $w"
                    textSize = 12f
                    setTextColor(UiKit.warnText(context))
                    setPadding(0, dp(6), 0, 0)
                })
            }
            val ok = p.students > 0 || p.lessons > 0
            importButton.alpha = if (ok) 1f else 0.45f
            importButton.isEnabled = ok
        }

        // ===== ЗАГОЛОВОК =====
        card.addView(UiKit.screenTitle(context, "Импорт из файла"))
        card.addView(TextView(context).apply {
            text = "Строк: ${table.rows.size} · колонок: ${table.headers.size}\n" +
                    "Разделитель: «${if (table.delimiter == '\t') "TAB" else table.delimiter.toString()}»"
            textSize = 13f
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(12))
        })

        // ===== СОПОСТАВЛЕНИЕ КОЛОНОК =====
        card.addView(UiKit.sectionTitle(context, "Сопоставление колонок"))
        card.addView(TextView(context).apply {
            text = "Проверьте определение полей. Нажмите список, чтобы изменить."
            textSize = 12f
            setTextColor(UiKit.textHint(context))
            setPadding(0, 0, 0, dp(10))
        })

        val fields = CsvImporter.Field.entries.toTypedArray()
        val fieldAdapter = ArrayAdapter(
            context, android.R.layout.simple_spinner_item, fields.map { it.label }
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        val spinners = mutableListOf<Spinner>()
        table.headers.forEachIndexed { i, header ->
            val sample = table.rows.firstOrNull()?.getOrNull(i)?.take(24) ?: ""
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedInt(UiKit.fieldBg(context), 12, context)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            row.addView(TextView(context).apply {
                text = header.ifBlank { "(колонка ${i + 1})" }
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.textMain(context))
            })
            if (sample.isNotBlank()) {
                row.addView(TextView(context).apply {
                    text = "пример: $sample"
                    textSize = 11f
                    setTextColor(UiKit.textHint(context))
                })
            }
            val spinner = Spinner(context).apply {
                adapter = fieldAdapter
                setSelection(fields.indexOf(table.mapping[i] ?: CsvImporter.Field.NONE).coerceAtLeast(0))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
                ).apply { topMargin = dp(6) }
            }
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    val newField = fields[pos]
                    if (newField != CsvImporter.Field.NONE) {
                        // одно поле — одна колонка
                        table.mapping.keys.filter { it != i && table.mapping[it] == newField }
                            .forEach { other ->
                                table.mapping[other] = CsvImporter.Field.NONE
                                spinners.getOrNull(other)?.setSelection(0, false)
                            }
                    }
                    table.mapping[i] = newField
                    updatePreview()
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
            spinners.add(spinner)
            row.addView(spinner)
            card.addView(row)
        }

        // ===== РЕЖИМ =====
        card.addView(UiKit.sectionTitle(context, "Что импортировать"))
        val modeButtons = mutableListOf<TextView>()
        val modes = CsvImporter.Mode.entries.toTypedArray()
        modes.forEach { m ->
            val btn = TextView(context).apply {
                text = m.label
                textSize = 15f
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener {
                    mode = m
                    modeButtons.forEachIndexed { j, b -> paintMode(b, modes[j] == mode, context) }
                    updatePreview()
                }
            }
            paintMode(btn, m == mode, context)
            modeButtons.add(btn)
            card.addView(btn)
        }

        // ===== ПРЕДПРОСМОТР =====
        previewBox.orientation = LinearLayout.VERTICAL
        previewBox.setPadding(dp(14), dp(12), dp(14), dp(12))
        previewBox.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) }
        card.addView(previewBox)

        // ===== КНОПКИ =====
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        buttons.addView(UiKit.secondaryButton(context, "Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(10) }
        })
        importButton = UiKit.primaryButton(context, "Импортировать") {
            importButton.isEnabled = false
            importButton.text = "Импортируем..."
            CoroutineScope(Dispatchers.IO).launch {
                val result = runCatching { CsvImporter.import(db, table, mode) }
                withContext(Dispatchers.Main) {
                    result.onSuccess { r ->
                        dialog.dismiss()
                        TodayWidgetProvider.refreshAll(context)
                        BackgroundTasks.applyAll(context)
                        val msg = buildString {
                            append("Учеников: ${r.students}\n")
                            append("Занятий: ${r.lessons}\n")
                            append("Платежей: ${r.payments}")
                            if (r.warnings.isNotEmpty()) append("\n\n${r.warnings.joinToString("\n")}")
                        }
                        AlertDialog.Builder(context)
                            .setTitle("Импорт завершён")
                            .setMessage(msg)
                            .setPositiveButton("OK", null)
                            .show()
                        onDone()
                    }.onFailure { e ->
                        importButton.isEnabled = true
                        importButton.text = "Импортировать"
                        Toast.makeText(context, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        buttons.addView(importButton)
        card.addView(buttons)

        updatePreview()

        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun paintMode(btn: TextView, selected: Boolean, context: Context) {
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