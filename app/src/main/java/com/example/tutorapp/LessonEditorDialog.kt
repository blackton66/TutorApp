package com.example.tutorapp

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

class LessonEditorDialog : DialogFragment() {

    private lateinit var db: AppDatabase
    private var editingId: Long = -1L
    private var editingLesson: LessonEntity? = null

    private val selectedDate: Calendar = Calendar.getInstance()
    private val selectedStudentIds = linkedSetOf<Long>()
    private var studentsList: List<StudentEntity> = emptyList()

    private var startMinutes: Int = 18 * 60
    private var durationMinutes: Int = 60

    private var isRepeating = false
    private var repeatInterval = 1
    private val repeatDays = mutableSetOf<Int>()
    private var repeatEndType = "COUNT"
    private var repeatCount = 4
    private val repeatEndDate: Calendar = Calendar.getInstance().apply { add(Calendar.MONTH, 3) }

    private var isPersonalEvent = false
    private var grade = 0

    private lateinit var tvTitle: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvTimeStart: TextView
    private lateinit var tvTimeEnd: TextView
    private lateinit var btnDur45: TextView
    private lateinit var btnDur60: TextView
    private lateinit var btnDur90: TextView
    private lateinit var btnSelectStudents: TextView
    private lateinit var tvStudentWarning: TextView
    private lateinit var etGroupName: EditText
    private lateinit var groupLabel: TextView
    private lateinit var groupPriceLabel: TextView
    private lateinit var etGroupPrice: EditText
    private lateinit var tvPriceHint: TextView
    private lateinit var btnRepeatSettings: TextView
    private lateinit var etNote: EditText
    private lateinit var btnSave: TextView

    private lateinit var journalBlock: LinearLayout
    private lateinit var etTopic: EditText
    private lateinit var etHomework: EditText
    private lateinit var etPrivateNote: EditText
    private lateinit var gradeRow: LinearLayout
    private lateinit var gradeButtons: MutableList<TextView>
    private lateinit var swPersonal: androidx.appcompat.widget.SwitchCompat
    private lateinit var studentsBlock: LinearLayout

    companion object {
        const val TAG = "LessonEditor"
        fun newInstance(lessonId: Long = -1L): LessonEditorDialog =
            LessonEditorDialog().apply {
                arguments = Bundle().apply { putLong("lesson_id", lessonId) }
            }
        fun newInstanceAt(date: String, minutes: Int): LessonEditorDialog =
            LessonEditorDialog().apply {
                arguments = Bundle().apply {
                    putLong("lesson_id", -1L)
                    putString("preset_date", date)
                    putInt("preset_minutes", minutes)
                }
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, android.R.style.Theme_Material_Light_NoActionBar_Fullscreen)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.dialog_lesson_editor, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = AppDatabase.getDatabase(requireContext())
        val ctx = requireContext()

        tvTitle = view.findViewById(R.id.tvEditorTitle)
        tvDate = view.findViewById(R.id.tvDate)
        tvTimeStart = view.findViewById(R.id.tvTimeStart)
        tvTimeEnd = view.findViewById(R.id.tvTimeEnd)
        btnDur45 = view.findViewById(R.id.btnDur45)
        btnDur60 = view.findViewById(R.id.btnDur60)
        btnDur90 = view.findViewById(R.id.btnDur90)
        btnSelectStudents = view.findViewById(R.id.btnSelectStudents)
        tvStudentWarning = view.findViewById(R.id.tvStudentWarning)
        etGroupName = view.findViewById(R.id.etGroupName)
        groupLabel = view.findViewById(R.id.tvGroupLabel)
        groupPriceLabel = view.findViewById(R.id.tvGroupPriceLabel)
        etGroupPrice = view.findViewById(R.id.etGroupPrice)
        tvPriceHint = view.findViewById(R.id.tvPriceHint)
        btnRepeatSettings = view.findViewById(R.id.btnRepeatSettings)
        etNote = view.findViewById(R.id.etNote)
        btnSave = view.findViewById(R.id.btnSave)

        journalBlock = view.findViewById(R.id.journalBlock)
        etTopic = view.findViewById(R.id.etTopic)
        etHomework = view.findViewById(R.id.etHomework)
        etPrivateNote = view.findViewById(R.id.etPrivateNote)
        gradeRow = view.findViewById(R.id.gradeRow)
        swPersonal = view.findViewById(R.id.swPersonalEvent)
        studentsBlock = view.findViewById(R.id.studentsBlock)

        editingId = arguments?.getLong("lesson_id", -1L) ?: -1L

        view.findViewById<View>(R.id.btnClose).setOnClickListener { dismiss() }
        view.findViewById<View>(R.id.btnSaveIcon).setOnClickListener { save() }
        btnSave.setOnClickListener { save() }
        tvDate.setOnClickListener { pickDate() }
        tvTimeStart.setOnClickListener { showTimePicker(true) }
        tvTimeEnd.setOnClickListener { showTimePicker(false) }
        btnSelectStudents.setOnClickListener { pickStudents() }
        btnRepeatSettings.setOnClickListener { openRepeatSettings() }
        btnDur45.setOnClickListener { setDuration(45) }
        btnDur60.setOnClickListener { setDuration(60) }
        btnDur90.setOnClickListener { setDuration(90) }

        // === оценки ===
        gradeButtons = mutableListOf()
        listOf(0 to "—", 1 to "1", 2 to "2", 3 to "3", 4 to "4", 5 to "5").forEach { (g, label) ->
            val b = TextView(ctx).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, UiKit.dp(ctx, 10), 0, UiKit.dp(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = UiKit.dp(ctx, 4) }
                setOnClickListener { grade = g; paintGrades() }
            }
            gradeButtons.add(b)
            gradeRow.addView(b)
        }
        paintGrades()

        // === личное событие ===
        swPersonal.setOnCheckedChangeListener { _, on ->
            isPersonalEvent = on
            studentsBlock.visibility = if (on) View.GONE else View.VISIBLE
            journalBlock.visibility = if (on || !AppSettings.journalEnabled(ctx)) View.GONE else View.VISIBLE
            tvTitle.text = when {
                on -> "Личное событие"
                editingId > 0 -> "Изменить занятие"
                else -> "Создать занятие"
            }
        }

        val journalOn = AppSettings.journalEnabled(ctx)
        journalBlock.visibility = if (journalOn) View.VISIBLE else View.GONE
        val gradesVisible = journalOn && AppSettings.journalGradesEnabled(ctx)
        gradeRow.visibility = if (gradesVisible) View.VISIBLE else View.GONE
        view.findViewById<View>(R.id.tvGradeLabel).visibility =
            if (gradesVisible) View.VISIBLE else View.GONE

        val presetDate = arguments?.getString("preset_date")
        val presetMin = arguments?.getInt("preset_minutes", -1) ?: -1
        if (presetDate != null) {
            val p = presetDate.split("-")
            if (p.size == 3) selectedDate.set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt())
        }
        startMinutes = if (presetMin >= 0) presetMin else {
            val now = Calendar.getInstance()
            ((now.get(Calendar.HOUR_OF_DAY) + 1) % 24) * 60
        }

        lifecycleScope.launch {
            studentsList = db.studentDao().getAllStudents().first()
                .filter { !it.isDeleted && !it.isArchived }

            if (editingId > 0) {
                val lesson = db.lessonDao().getById(editingId)
                if (lesson != null) { editingLesson = lesson; fillFromLesson(lesson) }
                else {
                    Toast.makeText(context, "Занятие не найдено", Toast.LENGTH_SHORT).show()
                    dismiss(); return@launch
                }
            }
            updateDateUi(); updateTimeUi(); updateStudentsUi(); updateRepeatUi()
        }
    }

    private fun paintGrades() {
        val ctx = requireContext()
        gradeButtons.forEachIndexed { i, b ->
            val selected = i == grade
            if (selected) {
                b.background = UiKit.roundedInt(UiKit.accent(ctx), 10, ctx)
                b.setTextColor(Color.WHITE)
            } else {
                b.background = UiKit.outlined(10, UiKit.textHint(ctx), ctx)
                b.setTextColor(UiKit.textHint(ctx))
            }
        }
    }

    private fun fillFromLesson(l: LessonEntity) {
        tvTitle.text = if (l.isPersonalEvent()) "Личное событие" else "Изменить занятие"
        btnSave.text = "Сохранить изменения"
        val parts = l.date.split("-")
        if (parts.size == 3) selectedDate.set(parts[0].toInt(), parts[1].toInt() - 1, parts[2].toInt())
        startMinutes = minutesOf(l.time) ?: (18 * 60)
        durationMinutes = l.durationMinutes.coerceIn(5, 600)
        etNote.setText(l.note)
        etGroupName.setText(l.groupName ?: "")
        if (l.groupPriceTotal > 0) etGroupPrice.setText(fmtNum(l.groupPriceTotal))
        selectedStudentIds.clear()
        selectedStudentIds.addAll(l.getStudentIdList())

        etTopic.setText(l.topic)
        etHomework.setText(l.homework)
        etPrivateNote.setText(l.privateNote)
        grade = l.grade.coerceIn(0, 5)
        paintGrades()

        if (l.isPersonalEvent()) {
            swPersonal.isChecked = true
            isPersonalEvent = true
            studentsBlock.visibility = View.GONE
            journalBlock.visibility = View.GONE
        }

        if (l.repeatRule.startsWith("REPEAT|")) {
            val p = l.repeatRule.split("|")
            if (p.size >= 5) {
                isRepeating = true
                repeatInterval = p[1].toIntOrNull() ?: 1
                repeatDays.clear()
                p[2].split(",").mapNotNull { it.toIntOrNull() }.forEach { repeatDays.add(it) }
                repeatEndType = p[3]
                if (repeatEndType == "COUNT") repeatCount = p[4].toIntOrNull() ?: 4
                else if (repeatEndType == "DATE") {
                    val d = p[4].split("-")
                    if (d.size == 3) repeatEndDate.set(d[0].toInt(), d[1].toInt() - 1, d[2].toInt())
                }
            }
        }
    }

    private fun fmtNum(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

    private fun fmt(min: Int): String {
        val m = ((min % 1440) + 1440) % 1440
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
    }

    private fun minutesOf(s: String): Int? {
        val p = s.split(":")
        if (p.size != 2) return null
        val h = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private fun updateTimeUi() {
        tvTimeStart.text = fmt(startMinutes)
        tvTimeEnd.text = fmt(startMinutes + durationMinutes)
        paintDuration(btnDur45, durationMinutes == 45)
        paintDuration(btnDur60, durationMinutes == 60)
        paintDuration(btnDur90, durationMinutes == 90)
    }

    private fun paintDuration(tv: TextView, active: Boolean) {
        tv.background = UiKit.roundedInt(
            if (active) UiKit.accent(requireContext()) else UiKit.fieldBg(requireContext()), 12, requireContext())
        tv.setTextColor(if (active) Color.WHITE else UiKit.accent(requireContext()))
    }

    private fun setDuration(min: Int) { durationMinutes = min; updateTimeUi() }

    private fun showTimePicker(isStart: Boolean) {
        val ctx = requireContext()
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val v = LayoutInflater.from(ctx).inflate(R.layout.dialog_time_picker, null)
        dialog.setContentView(v)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        v.findViewById<TextView>(R.id.tvPickerTitle).text =
            if (isStart) "Время начала" else "Время окончания"
        val npHours = v.findViewById<NumberPicker>(R.id.npHours)
        val npMinutes = v.findViewById<NumberPicker>(R.id.npMinutes)

        val base = if (isStart) startMinutes else startMinutes + durationMinutes
        val baseNorm = ((base % 1440) + 1440) % 1440

        npHours.minValue = 0; npHours.maxValue = 23
        npHours.displayedValues = (0..23).map { String.format(Locale.US, "%02d", it) }.toTypedArray()
        npHours.value = baseNorm / 60
        npHours.wrapSelectorWheel = true

        val steps = (0..55 step 5).toList()
        npMinutes.minValue = 0; npMinutes.maxValue = steps.size - 1
        npMinutes.displayedValues = steps.map { String.format(Locale.US, "%02d", it) }.toTypedArray()
        npMinutes.value = steps.indexOfFirst { it >= baseNorm % 60 }.coerceAtLeast(0)
        npMinutes.wrapSelectorWheel = true

        v.findViewById<TextView>(R.id.btnPickerCancel).setOnClickListener { dialog.dismiss() }
        v.findViewById<TextView>(R.id.btnPickerOk).setOnClickListener {
            val chosen = npHours.value * 60 + steps[npMinutes.value]
            if (isStart) startMinutes = chosen
            else {
                var diff = chosen - startMinutes
                if (diff <= 0) diff += 1440
                durationMinutes = diff.coerceIn(5, 600)
            }
            updateTimeUi(); dialog.dismiss()
        }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun updateDateUi() {
        tvDate.text = SimpleDateFormat("d MMMM, EEEE", Locale("ru")).format(selectedDate.time)
    }

    private fun updateStudentsUi() {
        val ctx = requireContext()
        val picked = selectedStudentIds.mapNotNull { id -> studentsList.find { it.id == id } }
        if (picked.isEmpty()) {
            btnSelectStudents.text = "Добавить ученика"
            btnSelectStudents.setTextColor(UiKit.textMain(ctx))
            tvStudentWarning.visibility = View.VISIBLE
        } else {
            btnSelectStudents.text = picked.joinToString(", ") { it.fullName() }
            btnSelectStudents.setTextColor(UiKit.accent(ctx))
            tvStudentWarning.visibility = View.GONE
        }
        val isGroup = picked.size > 1
        groupLabel.visibility = if (isGroup) View.VISIBLE else View.GONE
        etGroupName.visibility = if (isGroup) View.VISIBLE else View.GONE
        groupPriceLabel.visibility = if (isGroup) View.VISIBLE else View.GONE
        etGroupPrice.visibility = if (isGroup) View.VISIBLE else View.GONE

        lifecycleScope.launch {
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(selectedDate.time)
            tvPriceHint.text = if (isGroup) {
                val prices = picked.map { it to PriceManager.groupPrice(db, it, dateStr) }
                "Ставки в группе на эту дату:\n" +
                        prices.joinToString("\n") { "• ${it.first.fullName()} — ${UiKit.money(it.second)}" } +
                        "\nИтого: ${UiKit.money(prices.sumOf { it.second })}"
            } else if (picked.size == 1) {
                val p = PriceManager.soloPrice(db, picked[0], dateStr)
                "Индивидуальная ставка на эту дату: ${UiKit.money(p)}"
            } else ""
            tvPriceHint.visibility = if (tvPriceHint.text.isBlank()) View.GONE else View.VISIBLE
        }
    }

    private fun pickDate() {
        DatePickerDialog(requireContext(), { _, y, m, d ->
            selectedDate.set(y, m, d); updateDateUi(); updateStudentsUi()
        }, selectedDate.get(Calendar.YEAR), selectedDate.get(Calendar.MONTH),
            selectedDate.get(Calendar.DAY_OF_MONTH)).show()
    }

    // ==================== ВЫБОР УЧЕНИКОВ: поиск + стиль приложения ====================

    private fun pickStudents() {
        if (studentsList.isEmpty()) {
            Toast.makeText(context, "Сначала добавьте учеников", Toast.LENGTH_SHORT).show(); return
        }
        val ctx = requireContext()
        fun dp(v: Int) = UiKit.dp(ctx, v)
        // работаем с копией — «Отмена» ничего не меняет
        val chosen = linkedSetOf<Long>().apply { addAll(selectedStudentIds) }

        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(ctx)
        card.addView(UiKit.screenTitle(ctx, "Кто занимается"))

        val counter = TextView(ctx).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(ctx))
            setPadding(0, 0, 0, dp(10))
        }
        card.addView(counter)

        val (searchRow, searchInput, _) = UiKit.fieldRow(
            ctx, android.R.drawable.ic_menu_search,
            "Поиск: имя, родитель, телефон", InputType.TYPE_CLASS_TEXT
        )
        card.addView(searchRow)

        val listBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val listScroll = ScrollView(ctx).apply {
            addView(listBox)
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.42).toInt()
            )
        }
        card.addView(listScroll)

        fun matches(s: StudentEntity, q: String): Boolean =
            q.isBlank() ||
                    s.fullName().lowercase().contains(q) ||
                    s.parentName.lowercase().contains(q) ||
                    s.phone.lowercase().contains(q)

        fun filtered(): List<StudentEntity> {
            val q = searchInput.text.toString().trim().lowercase()
            return studentsList.filter { matches(it, q) }
                .sortedWith(
                    compareByDescending<StudentEntity> { it.id in chosen }
                        .thenBy { it.fullName().lowercase() }
                )
        }

        fun render() {
            val list = filtered()
            counter.text = when {
                chosen.isEmpty() -> "Никто не выбран · найдено: ${list.size}"
                chosen.size == 1 -> "Выбран 1 ученик · найдено: ${list.size}"
                else -> "Выбрано: ${chosen.size} — групповое занятие"
            }
            listBox.removeAllViews()
            if (list.isEmpty()) {
                listBox.addView(TextView(ctx).apply {
                    text = "Никого не найдено. Измените запрос."
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(UiKit.textHint(ctx))
                    setPadding(0, dp(16), 0, dp(16))
                })
                return
            }
            list.forEach { s ->
                val on = s.id in chosen
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.roundedInt(
                        if (on) UiKit.successBg(ctx) else UiKit.fieldBg(ctx), 12, ctx
                    )
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) }
                    setOnClickListener {
                        if (chosen.contains(s.id)) chosen.remove(s.id) else chosen.add(s.id)
                        render()
                    }
                }
                val texts = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                texts.addView(TextView(ctx).apply {
                    text = s.fullName()
                    textSize = 15f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(UiKit.textMain(ctx))
                    maxLines = 2
                })
                texts.addView(TextView(ctx).apply {
                    text = buildString {
                        append(UiKit.money(s.pricePerLesson))
                        if (s.groupPricePerLesson > 0) append(" · группа ${UiKit.money(s.groupPricePerLesson)}")
                        append(" · остаток ${s.remainingLessons()}")
                        if (s.parentName.isNotBlank()) append(" · ${s.parentName}")
                    }
                    textSize = 12f
                    setTextColor(UiKit.textHint(ctx))
                    maxLines = 2
                })
                row.addView(texts)
                row.addView(TextView(ctx).apply {
                    text = if (on) "✓" else ""
                    textSize = 20f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(UiKit.accent(ctx))
                    gravity = Gravity.CENTER
                    minWidth = dp(28)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginStart = dp(8) }
                })
                listBox.addView(row)
            }
        }

        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { render() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        val quick = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        quick.addView(UiKit.secondaryButton(ctx, "＋ Все найденные") {
            filtered().forEach { chosen.add(it.id) }
            render()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(8) }
        })
        quick.addView(UiKit.secondaryButton(ctx, "Сбросить") {
            chosen.clear(); render()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(quick)

        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        buttons.addView(UiKit.secondaryButton(ctx, "Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = dp(10) }
        })
        buttons.addView(UiKit.primaryButton(ctx, "Готово") {
            selectedStudentIds.clear()
            selectedStudentIds.addAll(chosen)
            dialog.dismiss()
            updateStudentsUi()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(buttons)

        render()

        dialog.setContentView(ScrollView(ctx).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun openRepeatSettings() {
        val ctx = requireContext()
        val v = LayoutInflater.from(ctx).inflate(R.layout.dialog_repeat_settings, null)
        val npInterval = v.findViewById<NumberPicker>(R.id.npInterval)
        val npCount = v.findViewById<NumberPicker>(R.id.npCount)
        val rgEnd = v.findViewById<RadioGroup>(R.id.rgEnd)
        val tvEndDate = v.findViewById<TextView>(R.id.tvEndDate)

        npInterval.minValue = 1; npInterval.maxValue = 12; npInterval.value = repeatInterval
        npCount.minValue = 1; npCount.maxValue = 100; npCount.value = repeatCount
        if (repeatDays.isEmpty()) repeatDays.add(selectedDate.get(Calendar.DAY_OF_WEEK))

        val dayViews = listOf(
            Calendar.MONDAY to v.findViewById<TextView>(R.id.btnMon),
            Calendar.TUESDAY to v.findViewById<TextView>(R.id.btnTue),
            Calendar.WEDNESDAY to v.findViewById<TextView>(R.id.btnWed),
            Calendar.THURSDAY to v.findViewById<TextView>(R.id.btnThu),
            Calendar.FRIDAY to v.findViewById<TextView>(R.id.btnFri),
            Calendar.SATURDAY to v.findViewById<TextView>(R.id.btnSat),
            Calendar.SUNDAY to v.findViewById<TextView>(R.id.btnSun)
        )
        fun paint(tv: TextView, on: Boolean) {
            tv.setBackgroundResource(if (on) R.drawable.bg_day_selected else R.drawable.bg_day_unselected)
            tv.setTextColor(if (on) Color.WHITE else UiKit.textHint(ctx))
        }
        dayViews.forEach { (day, tv) ->
            paint(tv, repeatDays.contains(day))
            tv.setOnClickListener {
                if (repeatDays.contains(day)) repeatDays.remove(day) else repeatDays.add(day)
                paint(tv, repeatDays.contains(day))
            }
        }
        val fmtDate = SimpleDateFormat("d MMM yyyy", Locale("ru"))
        tvEndDate.text = fmtDate.format(repeatEndDate.time)
        tvEndDate.setOnClickListener {
            DatePickerDialog(ctx, { _, y, m, d ->
                repeatEndDate.set(y, m, d)
                tvEndDate.text = fmtDate.format(repeatEndDate.time)
                rgEnd.check(R.id.rbDate)
            }, repeatEndDate.get(Calendar.YEAR), repeatEndDate.get(Calendar.MONTH),
                repeatEndDate.get(Calendar.DAY_OF_MONTH)).show()
        }
        when (repeatEndType) {
            "NEVER" -> rgEnd.check(R.id.rbNever)
            "DATE" -> rgEnd.check(R.id.rbDate)
            else -> rgEnd.check(R.id.rbCount)
        }
        AlertDialog.Builder(ctx)
            .setTitle(if (editingId > 0) "Повтор из этого занятия" else "Повтор занятия")
            .setView(v)
            .setPositiveButton("Применить") { _, _ ->
                if (repeatDays.isEmpty()) {
                    Toast.makeText(ctx, "Выберите хотя бы один день", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                isRepeating = true
                repeatInterval = npInterval.value
                repeatCount = npCount.value
                repeatEndType = when (rgEnd.checkedRadioButtonId) {
                    R.id.rbNever -> "NEVER"; R.id.rbDate -> "DATE"; else -> "COUNT"
                }
                updateRepeatUi()
            }
            .setNeutralButton("Не повторять") { _, _ -> isRepeating = false; updateRepeatUi() }
            .setNegativeButton("Отмена", null).show()
    }

    private fun dayShort(d: Int) = when (d) {
        Calendar.MONDAY -> "Пн"; Calendar.TUESDAY -> "Вт"; Calendar.WEDNESDAY -> "Ср"
        Calendar.THURSDAY -> "Чт"; Calendar.FRIDAY -> "Пт"; Calendar.SATURDAY -> "Сб"; else -> "Вс"
    }

    private fun updateRepeatUi() {
        val ctx = requireContext()
        if (!isRepeating || repeatDays.isEmpty()) {
            btnRepeatSettings.text = "Не повторяется"
            btnRepeatSettings.setTextColor(UiKit.textMain(ctx)); return
        }
        val days = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
            Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
            .filter { repeatDays.contains(it) }.joinToString(", ") { dayShort(it) }
        val end = when (repeatEndType) {
            "COUNT" -> "$repeatCount занятий"
            "DATE" -> "до ${SimpleDateFormat("d MMM yyyy", Locale("ru")).format(repeatEndDate.time)}"
            else -> "без ограничения"
        }
        btnRepeatSettings.text = "Каждые $repeatInterval нед. · $days · $end"
        btnRepeatSettings.setTextColor(UiKit.accent(ctx))
    }

    private fun buildRepeatRule(): String {
        if (!isRepeating || repeatDays.isEmpty()) return ""
        val days = repeatDays.sorted().joinToString(",")
        val endVal = when (repeatEndType) {
            "COUNT" -> repeatCount.toString()
            "DATE" -> SimpleDateFormat("yyyy-MM-dd", Locale.US).format(repeatEndDate.time)
            else -> ""
        }
        return "REPEAT|$repeatInterval|$days|$repeatEndType|$endVal"
    }

    private fun save() {
        if (!isPersonalEvent && selectedStudentIds.isEmpty()) {
            tvStudentWarning.visibility = View.VISIBLE
            Toast.makeText(context, "Выберите хотя бы одного ученика", Toast.LENGTH_SHORT).show(); return
        }
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(selectedDate.time)
        val timeStr = fmt(startMinutes)
        val ids = if (isPersonalEvent) emptyList() else selectedStudentIds.toList()
        val isGroup = ids.size > 1
        val groupName = if (isGroup) etGroupName.text.toString().trim().ifBlank { null } else null
        val groupPrice = if (isGroup) etGroupPrice.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0 else 0.0
        val note = etNote.text.toString().trim()
        val rule = buildRepeatRule()

        lifecycleScope.launch {
            if (isPersonalEvent) {
                doSave(dateStr, timeStr, ids, false, null, 0.0, note, rule)
                return@launch
            }
            val sameDay = db.lessonDao().getActiveByDate(dateStr)
            val conflict = sameDay.any { other ->
                other.id != editingId && other.getStudentIdList().any { it in ids } &&
                        overlaps(timeStr, durationMinutes, other.time, other.durationMinutes)
            }
            if (conflict) {
                AlertDialog.Builder(requireContext())
                    .setTitle("Пересечение по времени")
                    .setMessage("У кого-то из выбранных учеников уже есть занятие в это время. Всё равно сохранить?")
                    .setPositiveButton("Сохранить") { _, _ ->
                        doSave(dateStr, timeStr, ids, isGroup, groupName, groupPrice, note, rule)
                    }
                    .setNegativeButton("Отмена", null).show()
            } else doSave(dateStr, timeStr, ids, isGroup, groupName, groupPrice, note, rule)
        }
    }

    private fun overlaps(t1: String, d1: Int, t2: String, d2: Int): Boolean {
        val a = minutesOf(t1) ?: return false
        val b = minutesOf(t2) ?: return false
        return a < b + d2 && b < a + d1
    }

    private fun doSave(
        dateStr: String, timeStr: String, ids: List<Long>, isGroup: Boolean,
        groupName: String?, groupPrice: Double, note: String, rule: String
    ) {
        lifecycleScope.launch {
            val ctx = requireContext()
            val journalOn = AppSettings.journalEnabled(ctx)

            val priceAtDate = if (isPersonalEvent || ids.isEmpty()) 0.0 else {
                val parts = ids.mapNotNull { db.studentDao().getStudentById(it) }
                if (isGroup) parts.sumOf { PriceManager.groupPrice(db, it, dateStr) }
                else parts.firstOrNull()?.let { PriceManager.soloPrice(db, it, dateStr) } ?: 0.0
            }

            val base = LessonEntity(
                studentId = ids.firstOrNull() ?: 0,
                studentIds = ids.joinToString(","),
                date = dateStr, time = timeStr, durationMinutes = durationMinutes,
                isGroup = isGroup, groupName = groupName,
                status = if (isPersonalEvent) 4 else (editingLesson?.status ?: 0),
                note = note, repeatRule = rule, groupPriceTotal = groupPrice,
                topic = if (journalOn) etTopic.text.toString().trim() else (editingLesson?.topic ?: ""),
                homework = if (journalOn) etHomework.text.toString().trim() else (editingLesson?.homework ?: ""),
                grade = if (journalOn) grade else (editingLesson?.grade ?: 0),
                privateNote = if (journalOn) etPrivateNote.text.toString().trim() else (editingLesson?.privateNote ?: ""),
                homeworkSent = editingLesson?.homeworkSent ?: false,
                priceAtDate = priceAtDate,
                updatedAt = SyncQueueManager.nowIso()
            )

            val wantRepeat = isRepeating && repeatDays.isNotEmpty()

            if (editingId > 0) {
                val old = editingLesson!!
                // серию заводим и при редактировании: раньше повтор из текущего занятия не создавался
                val seriesId = when {
                    old.seriesId.isNotBlank() -> old.seriesId
                    wantRepeat -> UUID.randomUUID().toString()
                    else -> ""
                }
                val saved = base.copy(id = old.id, seriesId = seriesId, isAutoGenerated = old.isAutoGenerated)
                db.lessonDao().updateLesson(saved)
                SyncQueueManager.enqueueLesson(db, saved)

                if (old.seriesId.isNotBlank()) {
                    val future = db.lessonDao().getSeriesFrom(old.seriesId, dateStr)
                        .filter { it.id != old.id && it.status == 0 }
                    if (future.isNotEmpty()) {
                        val updated = future.map {
                            it.copy(
                                studentId = ids.firstOrNull() ?: 0, studentIds = ids.joinToString(","),
                                time = timeStr, durationMinutes = durationMinutes,
                                isGroup = isGroup, groupName = groupName,
                                groupPriceTotal = groupPrice, note = note, repeatRule = rule,
                                updatedAt = SyncQueueManager.nowIso()
                            )
                        }
                        db.lessonDao().insertLessons(updated)
                        updated.forEach { SyncQueueManager.enqueueLesson(db, it) }
                    }
                }

                // === ДОСТРАИВАЕМ ПОВТОРЫ ИЗ ТЕКУЩЕГО ЗАНЯТИЯ ===
                var createdCount = 0
                if (wantRepeat) {
                    val busyDates = db.lessonDao().getSeriesFrom(seriesId, dateStr).map { it.date }.toSet()
                    val start = (selectedDate.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
                    val series = generateSeries(
                        base = saved, seriesId = seriesId, start = start,
                        skipDates = busyDates + dateStr, alreadyCreated = 1
                    )
                    if (series.isNotEmpty()) {
                        db.lessonDao().insertLessons(series)
                        series.forEach { SyncQueueManager.enqueueLesson(db, it) }
                        createdCount = series.size
                    }
                }

                recalcBalances(ids + old.getStudentIdList())
                Toast.makeText(context,
                    if (createdCount > 0) "Занятие обновлено · создано повторов: $createdCount"
                    else if (wantRepeat) "Занятие обновлено · новых повторов нет"
                    else "Занятие обновлено",
                    Toast.LENGTH_SHORT).show()
            } else {
                if (!wantRepeat) {
                    val newId = db.lessonDao().insertLesson(base)
                    db.lessonDao().getById(newId)?.let { SyncQueueManager.enqueueLesson(db, it) }
                    Toast.makeText(context,
                        if (isPersonalEvent) "Событие создано" else "Занятие создано",
                        Toast.LENGTH_SHORT).show()
                } else {
                    val list = generateSeries(
                        base = base, seriesId = UUID.randomUUID().toString(),
                        start = selectedDate.clone() as Calendar
                    )
                    if (list.isEmpty()) {
                        val newId = db.lessonDao().insertLesson(base)
                        db.lessonDao().getById(newId)?.let { SyncQueueManager.enqueueLesson(db, it) }
                        Toast.makeText(context,
                            "Повторы не подошли по датам — создано одно занятие",
                            Toast.LENGTH_LONG).show()
                    } else {
                        db.lessonDao().insertLessons(list)
                        list.forEach { SyncQueueManager.enqueueLesson(db, it) }
                        Toast.makeText(context, "Создано занятий: ${list.size}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            TodayWidgetProvider.refreshAll(requireContext())
            parentFragmentManager.setFragmentResult(TAG, Bundle())
            dismiss()
        }
    }

    /**
     * Генерация серии.
     * start          — с какого дня перебираем (для нового занятия = его дата,
     *                  для существующего = следующий день);
     * skipDates      — даты, где занятие уже есть (защита от дублей);
     * alreadyCreated — сколько занятий серии уже существует (для режима «N занятий»).
     */
    private suspend fun generateSeries(
        base: LessonEntity,
        seriesId: String,
        start: Calendar,
        skipDates: Set<String> = emptySet(),
        alreadyCreated: Int = 0
    ): List<LessonEntity> {
        val result = mutableListOf<LessonEntity>()
        val cur = start.clone() as Calendar
        val hardLimit = Calendar.getInstance().apply { add(Calendar.YEAR, 2) }
        val anchorWeek = mondayOf(selectedDate)
        val endDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(repeatEndDate.time)
        var created = alreadyCreated
        var guard = 0
        while (cur.before(hardLimit) && guard < 800) {
            guard++
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cur.time)
            val weekDiff = weeksBetween(anchorWeek, cur)
            if (weekDiff >= 0 && weekDiff % repeatInterval == 0 &&
                repeatDays.contains(cur.get(Calendar.DAY_OF_WEEK))
            ) {
                if (repeatEndType == "DATE" && dateStr > endDateStr) break
                if (repeatEndType == "COUNT" && created >= repeatCount) break
                if (dateStr !in skipDates) {
                    val draft = base.copy(
                        id = 0, date = dateStr, seriesId = seriesId, isAutoGenerated = true,
                        status = if (base.isPersonalEvent()) base.status else 0
                    )
                    val price = if (draft.isPersonalEvent()) 0.0 else PriceManager.lessonTotal(db, draft)
                    result.add(draft.copy(priceAtDate = price, updatedAt = SyncQueueManager.nowIso()))
                }
                created++
            }
            cur.add(Calendar.DAY_OF_YEAR, 1)
        }
        return result
    }

    /** Понедельник недели даты — считаем вручную, чтобы не зависеть от локали. */
    private fun mondayOf(source: Calendar): Calendar {
        val c = source.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        val shift = when (c.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 0; Calendar.TUESDAY -> -1; Calendar.WEDNESDAY -> -2
            Calendar.THURSDAY -> -3; Calendar.FRIDAY -> -4; Calendar.SATURDAY -> -5
            else -> -6
        }
        c.add(Calendar.DAY_OF_YEAR, shift)
        return c
    }

    private fun weeksBetween(anchorMonday: Calendar, current: Calendar): Int {
        val c = mondayOf(current)
        val days = (c.timeInMillis - anchorMonday.timeInMillis) / 86400000.0
        return Math.round(days / 7.0).toInt()
    }

    private suspend fun recalcBalances(ids: List<Long>) {
        ids.distinct().forEach { sid ->
            db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
        }
    }
}