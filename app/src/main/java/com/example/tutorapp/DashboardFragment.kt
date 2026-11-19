package com.example.tutorapp

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomnavigation.BottomNavigationView
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class DashboardFragment : Fragment() {

    private lateinit var db: AppDatabase
    private lateinit var root: LinearLayout
    private var rendering = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val scroll = ScrollView(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(UiKit.fieldBg(ctx))
            isFillViewport = true
        }
        root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), UiKit.dp(ctx, 32))
        }
        scroll.addView(root)
        return scroll
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = AppDatabase.getDatabase(requireContext())
        parentFragmentManager.setFragmentResultListener(LessonEditorDialog.TAG, viewLifecycleOwner) { _, _ -> render() }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::db.isInitialized) render()
    }

    /** Защита от повторного вызова: контент строится ровно один раз за проход. */
    private fun render() {
        if (rendering) return
        rendering = true
        lifecycleScope.launch {
            try {
                if (!isAdded) return@launch
                buildContent()
            } finally {
                rendering = false
            }
        }
    }

    private suspend fun buildContent() {
        val ctx = requireContext()
        root.removeAllViews()

        val d = Analytics.dashboard(db)

        root.addView(TextView(ctx).apply {
            text = SimpleDateFormat("LLLL yyyy", Locale("ru")).format(java.util.Date())
                .replaceFirstChar { it.uppercase() }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(UiKit.textMain(ctx))
            setPadding(0, 0, 0, UiKit.dp(ctx, 14))
        })

        // ДОХОД
        val incomeCard = UiKit.card(ctx)
        incomeCard.addView(label("Доход за месяц"))
        incomeCard.addView(bigValue(UiKit.money(d.incomeMonth)))
        val diff = d.incomeMonth - d.incomePrevMonth
        val pct = if (d.incomePrevMonth > 0) (diff / d.incomePrevMonth * 100) else 0.0
        incomeCard.addView(TextView(ctx).apply {
            text = if (d.incomePrevMonth > 0)
                "${if (diff >= 0) "▲" else "▼"} ${UiKit.money(kotlin.math.abs(diff))} (${String.format("%.0f", kotlin.math.abs(pct))}%) к прошлому месяцу"
            else "Прошлый месяц: ${UiKit.money(d.incomePrevMonth)}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor(if (diff >= 0) UiKit.GREEN else UiKit.RED))
            setPadding(0, UiKit.dp(ctx, 6), 0, 0)
        })
        root.addView(incomeCard.apply { addMarginBottom(12) })

        // ПЛИТКИ
        root.addView(tilesRow("Занятий", "${d.lessonsMonth}", "Часов", String.format("%.1f", d.hoursMonth)))
        root.addView(tilesRow("Средний чек", UiKit.money(d.avgCheck), "Учеников", "${d.activeStudents}"))

        // ПРОГНОЗ
        val forecastCard = UiKit.card(ctx)
        forecastCard.addView(label("Прогноз на следующий месяц"))
        forecastCard.addView(bigValue(UiKit.money(d.forecastNextMonth)))
        forecastCard.addView(hint("По ${d.plannedNextMonth} запланированным занятиям"))
        root.addView(forecastCard.apply { addMarginBottom(12) })

        // БАЛАНС
        val balanceCard = UiKit.card(ctx)
        balanceCard.addView(UiKit.infoRow(ctx, "Должны мне", UiKit.money(d.totalDebt),
            if (d.totalDebt > 0) UiKit.RED else UiKit.GRAY))
        balanceCard.addView(UiKit.infoRow(ctx, "Должников", "${d.debtorsCount}"))
        balanceCard.addView(UiKit.infoRow(ctx, "Предоплата (аванс)", UiKit.money(d.prepaidTotal), UiKit.GREEN))
        balanceCard.addView(UiKit.primaryButton(ctx, "Перейти в финансы") {
            activity?.findViewById<BottomNavigationView>(R.id.bottom_navigation)?.selectedItemId = R.id.nav_stats
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(ctx, 12) }
        })
        root.addView(balanceCard.apply { addMarginBottom(12) })

        buildHeatmap()
        buildRetention()
        buildTemplates()
        buildCohorts()
    }

    private fun label(text: String) = TextView(requireContext()).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(UiKit.textHint(requireContext()))
    }

    private fun bigValue(text: String) = TextView(requireContext()).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(UiKit.textMain(requireContext()))
        setPadding(0, UiKit.dp(requireContext(), 4), 0, 0)
    }

    private fun hint(text: String) = TextView(requireContext()).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(UiKit.textHint(requireContext()))
        setPadding(0, UiKit.dp(requireContext(), 6), 0, 0)
    }

    private fun sectionHeader(text: String) = TextView(requireContext()).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(UiKit.textMain(requireContext()))
        setPadding(0, UiKit.dp(requireContext(), 10), 0, UiKit.dp(requireContext(), 8))
    }

    private fun View.addMarginBottom(dp: Int) {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = UiKit.dp(requireContext(), dp) }
    }

    private fun tilesRow(l1: String, v1: String, l2: String, v2: String): LinearLayout {
        val ctx = requireContext()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = UiKit.dp(ctx, 12) }
        }
        listOf(l1 to v1, l2 to v2).forEachIndexed { i, (l, v) ->
            val card = UiKit.card(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { if (i == 0) marginEnd = UiKit.dp(ctx, 10) }
                setPadding(UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), UiKit.dp(ctx, 16), UiKit.dp(ctx, 16))
            }
            card.addView(label(l))
            card.addView(TextView(ctx).apply {
                text = v
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.accent(ctx))
                setPadding(0, UiKit.dp(ctx, 4), 0, 0)
            })
            row.addView(card)
        }
        return row
    }

    private suspend fun buildHeatmap() {
        val ctx = requireContext()
        val cells = Analytics.heatmap(db, 8)
        root.addView(sectionHeader("🔥 Загрузка по дням (8 недель)"))
        val card = UiKit.card(ctx)
        if (cells.isEmpty()) {
            card.addView(hint("Пока нет данных о занятиях"))
            root.addView(card.apply { addMarginBottom(12) })
            return
        }
        val maxCount = cells.maxOf { it.count }.coerceAtLeast(1)
        val hours = cells.map { it.hour }.distinct().sorted()
        val days = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
            Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
        val dayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
        val lookup = cells.associateBy { it.dayOfWeek to it.hour }

        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(TextView(ctx).apply {
            text = ""
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(ctx, 34), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        hours.forEach { h ->
            header.addView(TextView(ctx).apply {
                text = "$h"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(UiKit.textHint(ctx))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        days.forEachIndexed { di, dow ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 3) }
            }
            row.addView(TextView(ctx).apply {
                text = dayNames[di]
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(UiKit.textHint(ctx))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(ctx, 34), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            hours.forEach { h ->
                val count = lookup[dow to h]?.count ?: 0
                val intensity = count.toFloat() / maxCount
                row.addView(TextView(ctx).apply {
                    text = if (count > 0) "$count" else ""
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    setTextColor(if (intensity > 0.55f) Color.WHITE else UiKit.textMain(ctx))
                    background = UiKit.roundedInt(heatColor(intensity), 6, ctx)
                    layoutParams = LinearLayout.LayoutParams(0, UiKit.dp(ctx, 26), 1f)
                        .apply { marginEnd = UiKit.dp(ctx, 2) }
                })
            }
            card.addView(row)
        }
        card.addView(hint("Число в клетке — количество занятий за 8 недель"))
        root.addView(card.apply { addMarginBottom(12) })
    }

    private fun heatColor(intensity: Float): Int {
        if (intensity <= 0f) return UiKit.fieldBg(requireContext())
        val start = intArrayOf(227, 240, 251)
        val end = intArrayOf(21, 101, 192)
        return Color.rgb(
            (start[0] + (end[0] - start[0]) * intensity).toInt(),
            (start[1] + (end[1] - start[1]) * intensity).toInt(),
            (start[2] + (end[2] - start[2]) * intensity).toInt()
        )
    }

    private suspend fun buildRetention() {
        val ctx = requireContext()
        val lost = Analytics.lostStudents(db, 3)
        root.addView(sectionHeader("📉 Перестали ходить (${lost.size})"))
        val card = UiKit.card(ctx)
        if (lost.isEmpty()) {
            card.addView(TextView(ctx).apply {
                text = "✅ Все ученики активны"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(Color.parseColor(UiKit.GREEN))
            })
            root.addView(card.apply { addMarginBottom(12) })
            return
        }
        lost.forEach { item ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedInt(UiKit.fieldBg(ctx), 14, ctx)
                setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 8) }
            }
            val lastText = item.lastLessonDate?.let { UiKit.humanDate(it) } ?: "занятий не было"
            row.addView(UiKit.infoRow(ctx, item.student.fullName(),
                if (item.weeksSilent > 100) "давно" else "${item.weeksSilent} нед.", UiKit.ORANGE))
            row.addView(hint("Последнее: $lastText · остаток ${item.remaining} зан."))
            val actions = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 10) }
            }
            actions.addView(UiKit.primaryButton(ctx, "Написать") { contactStudent(item.student) }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = UiKit.dp(ctx, 8) }
            })
            actions.addView(UiKit.secondaryButton(ctx, "Запланировать") {
                LessonEditorDialog.newInstance().show(parentFragmentManager, LessonEditorDialog.TAG)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(actions)
            card.addView(row)
        }
        root.addView(card.apply { addMarginBottom(12) })
    }

    private fun contactStudent(s: StudentEntity) {
        val ctx = requireContext()
        if (TelegramNotifier.isEnabled(ctx) && s.parentTelegramChatId.isNotBlank()) {
            val text = "👋 Здравствуйте! Давно не виделись на занятиях.\n\n" +
                    "Ученик: <b>${TelegramNotifier.esc(s.fullName())}</b>\n" +
                    "Остаток абонемента: ${s.remainingLessons()} зан.\n\nПодберём удобное время?"
            lifecycleScope.launch {
                TelegramNotifier.sendTo(ctx, listOf(s.parentTelegramChatId), text)
                    .onSuccess { Toast.makeText(ctx, "Сообщение отправлено", Toast.LENGTH_SHORT).show() }
                    .onFailure { e -> Toast.makeText(ctx, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show() }
            }
            return
        }
        if (s.phone.isNotBlank()) {
            try {
                startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO,
                    android.net.Uri.parse("smsto:${s.phone}")))
            } catch (e: Exception) {
                Toast.makeText(ctx, "Нет приложения для сообщений", Toast.LENGTH_SHORT).show()
            }
        } else Toast.makeText(ctx, "Нет контактов ученика", Toast.LENGTH_SHORT).show()
    }

    private suspend fun buildCohorts() {
        val ctx = requireContext()
        val cohorts = Analytics.cohorts(db, monthsBack = 6, horizon = 6)
        root.addView(sectionHeader("📊 Удержание по месяцам набора"))

        val card = UiKit.card(ctx)
        if (cohorts.isEmpty()) {
            card.addView(hint("Недостаточно данных. Когорты появятся, когда ученики проработают хотя бы месяц."))
            root.addView(card.apply { addMarginBottom(12) })
            return
        }

        card.addView(hint("Сколько учеников из набора продолжили заниматься через N месяцев"))

        // шапка
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(ctx, 10) }
        }
        header.addView(TextView(ctx).apply {
            text = "Набор"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(UiKit.textHint(ctx))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(ctx, 52), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        header.addView(TextView(ctx).apply {
            text = "Всего"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setTextColor(UiKit.textHint(ctx))
            layoutParams = LinearLayout.LayoutParams(UiKit.dp(ctx, 34), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        for (i in 1..6) {
            header.addView(TextView(ctx).apply {
                text = "+$i"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(UiKit.textHint(ctx))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(header)

        cohorts.forEach { c ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 4) }
            }
            row.addView(TextView(ctx).apply {
                text = c.monthLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.textMain(ctx))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(ctx, 52), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            row.addView(TextView(ctx).apply {
                text = "${c.total}"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(UiKit.textMain(ctx))
                layoutParams = LinearLayout.LayoutParams(UiKit.dp(ctx, 34), ViewGroup.LayoutParams.WRAP_CONTENT)
            })
            for (i in 1..6) {
                val value = c.retention.getOrNull(i)
                val pct = if (value != null && c.total > 0) value.toFloat() / c.total else null
                row.addView(TextView(ctx).apply {
                    text = when {
                        value == null -> "·"
                        else -> "$value"
                    }
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(
                        when {
                            pct == null -> UiKit.textHint(ctx)
                            pct >= 0.7f -> Color.WHITE
                            else -> UiKit.textMain(ctx)
                        }
                    )
                    background = UiKit.roundedInt(cohortColor(pct), 6, ctx)
                    setPadding(0, UiKit.dp(ctx, 6), 0, UiKit.dp(ctx, 6))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = UiKit.dp(ctx, 3) }
                })
            }
            card.addView(row)
        }
        card.addView(hint("Зелёный ≥70% · жёлтый 40–70% · красный <40% · «·» месяц ещё не наступил"))
        root.addView(card.apply { addMarginBottom(12) })
    }

    private fun cohortColor(pct: Float?): Int {
        val ctx = requireContext()
        if (pct == null) return UiKit.fieldBg(ctx)
        return when {
            pct >= 0.7f -> Color.parseColor("#2E9E5B")
            pct >= 0.4f -> Color.parseColor("#EF8C00")
            pct > 0f -> Color.parseColor("#D32F2F")
            else -> UiKit.dangerBg(ctx)
        }
    }
    private suspend fun buildTemplates() {
        val ctx = requireContext()
        root.addView(sectionHeader("📋 Шаблоны недели"))
        val card = UiKit.card(ctx)
        card.addView(hint("Сохраните текущую неделю и примените её к любой другой неделе."))
        card.addView(UiKit.primaryButton(ctx, "💾 Сохранить эту неделю") { saveCurrentWeekAsTemplate() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(ctx, 12) }
        })
        val templates = WeekTemplateStore.list(ctx)
        if (templates.isEmpty()) card.addView(hint("Шаблонов пока нет"))
        else templates.forEach { t ->
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedInt(UiKit.fieldBg(ctx), 14, ctx)
                setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 10) }
            }
            row.addView(UiKit.infoRow(ctx, t.name, "${t.items.size} зан."))
            val btns = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 10) }
            }
            btns.addView(UiKit.primaryButton(ctx, "Применить") { applyTemplateDialog(t) }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = UiKit.dp(ctx, 8) }
            })
            btns.addView(UiKit.secondaryButton(ctx, "Удалить") {
                AlertDialog.Builder(ctx).setTitle("Удалить шаблон?").setMessage(t.name)
                    .setPositiveButton("Удалить") { _, _ ->
                        WeekTemplateStore.delete(ctx, t.name)
                        Toast.makeText(ctx, "Шаблон удалён", Toast.LENGTH_SHORT).show()
                        render()
                    }.setNegativeButton("Отмена", null).show()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(btns)
            card.addView(row)
        }
        root.addView(card.apply { addMarginBottom(12) })
    }

    private fun saveCurrentWeekAsTemplate() {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            hint = "Название шаблона"
            setText("Моя неделя")
            setTextColor(UiKit.textMain(ctx))
            setHintTextColor(UiKit.textHint(ctx))
        }
        val pad = UiKit.dp(ctx, 24)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(ctx).setTitle("Сохранить неделю").setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = input.text.toString().trim().ifBlank { "Моя неделя" }
                lifecycleScope.launch {
                    val cal = Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, Calendar.MONDAY) }
                    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val from = fmt.format(cal.time)
                    cal.add(Calendar.DAY_OF_YEAR, 6)
                    val to = fmt.format(cal.time)
                    val lessons = db.lessonDao().getAllLessons().first()
                        .filter { it.date in from..to && it.status != 2 }
                    if (lessons.isEmpty()) {
                        Toast.makeText(ctx, "На этой неделе нет занятий", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    val items = lessons.map { l ->
                        val dow = Calendar.getInstance().apply {
                            time = fmt.parse(l.date) ?: java.util.Date()
                        }.get(Calendar.DAY_OF_WEEK)
                        WeekTemplateStore.TemplateItem(dow, l.time, l.durationMinutes,
                            l.getStudentIdList(), l.isGroup, l.groupName, l.note)
                    }
                    WeekTemplateStore.save(ctx, WeekTemplateStore.Template(name, items))
                    Toast.makeText(ctx, "Шаблон сохранён: ${items.size} зан.", Toast.LENGTH_SHORT).show()
                    render()
                }
            }.setNegativeButton("Отмена", null).show()
    }

    private fun applyTemplateDialog(template: WeekTemplateStore.Template) {
        val ctx = requireContext()
        val options = listOf("На следующую неделю" to 1, "Через 2 недели" to 2, "Через 3 недели" to 3)
        AlertDialog.Builder(ctx).setTitle("Применить «${template.name}»")
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                val offset = options[which].second
                lifecycleScope.launch {
                    val monday = Calendar.getInstance().apply {
                        set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                        add(Calendar.WEEK_OF_YEAR, offset)
                    }
                    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val created = mutableListOf<LessonEntity>()
                    template.items.forEach { item ->
                        val day = monday.clone() as Calendar
                        val shift = when (item.dayOfWeek) {
                            Calendar.MONDAY -> 0; Calendar.TUESDAY -> 1; Calendar.WEDNESDAY -> 2
                            Calendar.THURSDAY -> 3; Calendar.FRIDAY -> 4; Calendar.SATURDAY -> 5
                            else -> 6
                        }
                        day.add(Calendar.DAY_OF_YEAR, shift)
                        val ids = item.studentIds.filter { db.studentDao().getStudentById(it) != null }
                        if (ids.isEmpty()) return@forEach
                        created.add(LessonEntity(
                            studentId = ids.first(), studentIds = ids.joinToString(","),
                            date = fmt.format(day.time), time = item.time,
                            durationMinutes = item.durationMinutes, isGroup = ids.size > 1,
                            groupName = item.groupName, status = 0, note = item.note
                        ))
                    }
                    if (created.isEmpty()) {
                        Toast.makeText(ctx, "Нечего применять — ученики удалены", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    db.lessonDao().insertLessons(created)
                    Toast.makeText(ctx, "Создано занятий: ${created.size}", Toast.LENGTH_LONG).show()
                    TodayWidgetProvider.refreshAll(ctx)
                    render()
                }
            }.setNegativeButton("Отмена", null).show()
    }
}