package com.example.tutorapp

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.cardview.widget.CardView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class CalendarDayItem(
    val date: String, val dayNum: Int, val dayWeek: String,
    val isSelected: Boolean, val hasLessons: Boolean
)

enum class DotKind { SINGLE, GROUP, DONE }

data class MonthCell(
    val date: String, val dayNum: Int, val isSelected: Boolean,
    val isToday: Boolean, val dots: List<DotKind>
)

data class LessonViewItem(
    val id: Long, val time: String, val title: String, val subtitle: String,
    val status: Int, val isGroup: Boolean, val duration: Int,
    val studentIds: List<Long>, val priceTotal: Double
)

class ScheduleFragment : Fragment() {

    private lateinit var db: AppDatabase
    private lateinit var tabLayout: TabLayout
    private lateinit var screenList: LinearLayout
    private lateinit var screenWeek: LinearLayout
    private lateinit var screenCalendar: LinearLayout
    private lateinit var recyclerDays: RecyclerView
    private lateinit var recyclerLessons: RecyclerView
    private lateinit var recyclerMonthGrid: RecyclerView
    private lateinit var recyclerCalendarLessons: RecyclerView
    private lateinit var weekGrid: WeekGridView
    private lateinit var weekScroll: ScrollView
    private lateinit var tvWeekTitle: TextView
    private lateinit var tvWeekStats: TextView
    private lateinit var tvDateTitle: TextView
    private lateinit var tvMonthTitle: TextView
    private lateinit var tvCalendarDayTitle: TextView
    private lateinit var fabAdd: FloatingActionButton

    private var selectedDate = today()
    private val monthCursor: Calendar = Calendar.getInstance()
    private val weekCursor: Calendar = Calendar.getInstance()
    private var dayItems = mutableListOf<CalendarDayItem>()
    private var lessonsMap = mapOf<String, List<LessonEntity>>()
    private var studentsMap = mapOf<Long, StudentEntity>()
    private var movingLessonId: Long? = null
    private var rendering = false

    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    companion object {
        fun today(): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)
    }

    private fun nowIso(): String = SyncQueueManager.nowIso()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_schedule, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = AppDatabase.getDatabase(requireContext())

        tabLayout = view.findViewById(R.id.scheduleTabLayout)
        screenList = view.findViewById(R.id.screenList)
        screenWeek = view.findViewById(R.id.screenWeek)
        screenCalendar = view.findViewById(R.id.screenCalendar)
        recyclerDays = view.findViewById(R.id.recyclerCalendarDays)
        recyclerLessons = view.findViewById(R.id.recyclerLessons)
        recyclerMonthGrid = view.findViewById(R.id.recyclerMonthGrid)
        recyclerCalendarLessons = view.findViewById(R.id.recyclerCalendarLessons)
        weekGrid = view.findViewById(R.id.weekGrid)
        weekScroll = view.findViewById(R.id.weekScroll)
        tvWeekTitle = view.findViewById(R.id.tvWeekTitle)
        tvWeekStats = view.findViewById(R.id.tvWeekStats)
        tvDateTitle = view.findViewById(R.id.tvSelectedDateTitle)
        tvMonthTitle = view.findViewById(R.id.tvMonthTitle)
        tvCalendarDayTitle = view.findViewById(R.id.tvCalendarDayTitle)
        fabAdd = view.findViewById(R.id.btnAddLessonFab)

        recyclerDays.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        recyclerLessons.layoutManager = LinearLayoutManager(context)
        recyclerCalendarLessons.layoutManager = LinearLayoutManager(context)
        recyclerMonthGrid.layoutManager = GridLayoutManager(context, 7)
        recyclerMonthGrid.isNestedScrollingEnabled = false

        monthCursor.set(Calendar.DAY_OF_MONTH, 1)
        setMondayOfWeek(weekCursor, Calendar.getInstance())

        weekGrid.onBlockClick = { id -> openLessonMenuById(id) }
        weekGrid.onBlockLongClick = { id -> startMoveById(id) }
        weekGrid.onEmptyClick = { dayIndex, minutes ->
            val date = dateOfWeekDay(dayIndex)
            LessonEditorDialog.newInstanceAt(date, minutes)
                .show(parentFragmentManager, LessonEditorDialog.TAG)
        }
        view.findViewById<View>(R.id.btnPrevWeek).setOnClickListener {
            weekCursor.add(Calendar.DAY_OF_YEAR, -7); renderWeek()
        }
        view.findViewById<View>(R.id.btnNextWeek).setOnClickListener {
            weekCursor.add(Calendar.DAY_OF_YEAR, 7); renderWeek()
        }
        view.findViewById<View>(R.id.btnWeekToday).setOnClickListener {
            setMondayOfWeek(weekCursor, Calendar.getInstance()); renderWeek()
            weekScroll.post { weekScroll.smoothScrollTo(0, 0) }
        }
        view.findViewById<View>(R.id.btnWeekWaitlist).setOnClickListener {
            WaitlistManager.showAll(requireContext(), db) { student ->
                WaitlistManager.showForStudent(requireContext(), db, student) { reload() }
            }
        }

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) { showScreen(tab?.position ?: 0) }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        view.findViewById<View>(R.id.btnPrevMonth).setOnClickListener {
            monthCursor.add(Calendar.MONTH, -1); renderMonth()
        }
        view.findViewById<View>(R.id.btnNextMonth).setOnClickListener {
            monthCursor.add(Calendar.MONTH, 1); renderMonth()
        }

        fabAdd.setOnClickListener { openEditor(-1L) }
        parentFragmentManager.setFragmentResultListener(
            LessonEditorDialog.TAG, viewLifecycleOwner
        ) { _, _ -> reload() }

        reload()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun setMondayOfWeek(target: Calendar, source: Calendar) {
        target.time = source.time
        val shift = when (target.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 0; Calendar.TUESDAY -> -1; Calendar.WEDNESDAY -> -2
            Calendar.THURSDAY -> -3; Calendar.FRIDAY -> -4; Calendar.SATURDAY -> -5
            else -> -6
        }
        target.add(Calendar.DAY_OF_YEAR, shift)
    }

    private fun dateOfWeekDay(dayIndex: Int): String {
        val c = weekCursor.clone() as Calendar
        c.add(Calendar.DAY_OF_YEAR, dayIndex)
        return fmt.format(c.time)
    }

    private fun openEditor(lessonId: Long) {
        LessonEditorDialog.newInstance(lessonId).show(parentFragmentManager, LessonEditorDialog.TAG)
    }

    private fun showScreen(index: Int) {
        screenList.visibility = if (index == 0) View.VISIBLE else View.GONE
        screenWeek.visibility = if (index == 1) View.VISIBLE else View.GONE
        screenCalendar.visibility = if (index == 2) View.VISIBLE else View.GONE
        when (index) {
            1 -> renderWeek()
            2 -> {
                val p = selectedDate.split("-")
                monthCursor.set(p[0].toInt(), p[1].toInt() - 1, 1)
                renderMonth(); renderLessons()
            }
        }
    }

    private fun reload() {
        if (rendering) return
        rendering = true
        lifecycleScope.launch {
            try {
                if (!isAdded) return@launch
                BalanceCalculator.unfreezeExpired(db)
                BalanceCalculator.recalculateAll(db)
                val from = shiftDate(today(), -60)
                val to = shiftDate(today(), 120)
                lessonsMap = db.lessonDao().getRange(from, to).groupBy { it.date }
                studentsMap = db.studentDao().getAllStudents().first().associateBy { it.id }
                buildDayStrip(); renderMonth(); renderLessons(); renderWeek()
            } finally {
                rendering = false
            }
        }
    }

    private fun shiftDate(date: String, days: Int): String {
        val cal = Calendar.getInstance().apply { time = fmt.parse(date) ?: java.util.Date() }
        cal.add(Calendar.DAY_OF_YEAR, days)
        return fmt.format(cal.time)
    }

    private fun renderWeek() {
        if (!::weekGrid.isInitialized || !isAdded) return
        val labels = mutableListOf<String>()
        val numbers = mutableListOf<String>()
        val dates = mutableListOf<String>()
        for (i in 0..6) {
            val c = weekCursor.clone() as Calendar
            c.add(Calendar.DAY_OF_YEAR, i)
            dates.add(fmt.format(c.time))
            numbers.add(c.get(Calendar.DAY_OF_MONTH).toString())
            labels.add(when (c.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> "Пн"; Calendar.TUESDAY -> "Вт"; Calendar.WEDNESDAY -> "Ср"
                Calendar.THURSDAY -> "Чт"; Calendar.FRIDAY -> "Пт"; Calendar.SATURDAY -> "Сб"
                else -> "Вс"
            })
        }

        val startCal = weekCursor.clone() as Calendar
        val endCal = weekCursor.clone() as Calendar
        endCal.add(Calendar.DAY_OF_YEAR, 6)
        val sameMonth = startCal.get(Calendar.MONTH) == endCal.get(Calendar.MONTH)
        tvWeekTitle.text = if (sameMonth)
            "${startCal.get(Calendar.DAY_OF_MONTH)}–${endCal.get(Calendar.DAY_OF_MONTH)} " +
                    SimpleDateFormat("LLLL", Locale("ru")).format(startCal.time)
        else
            "${SimpleDateFormat("d MMM", Locale("ru")).format(startCal.time)} – " +
                    SimpleDateFormat("d MMM", Locale("ru")).format(endCal.time)

        val weekLessons = dates.flatMap { d -> lessonsMap[d].orEmpty() }
        val blocks = mutableListOf<WeekGridView.Block>()
        var minHour = 24
        var maxHour = 0
        var conflicts = 0

        dates.forEachIndexed { di, date ->
            val dayList = lessonsMap[date].orEmpty()
                .filter { it.status != 2 && !it.isDeleted }
                .sortedBy { it.startMinutes() }
            dayList.forEach { l ->
                val s = l.startMinutes()
                val e = l.endMinutes()
                minHour = minOf(minHour, s / 60)
                maxHour = maxOf(maxHour, (e + 59) / 60)
                val conflict = dayList.any { other ->
                    other.id != l.id &&
                            other.getStudentIdList().any { it in l.getStudentIdList() } &&
                            s < other.endMinutes() && other.startMinutes() < e
                }
                if (conflict) conflicts++
                val names = l.getStudentIdList().mapNotNull { studentsMap[it]?.fullName() }
                val title = when {
                    l.isPersonalEvent() -> "🔒 ${l.note.ifBlank { "Личное" }}"
                    !l.isGroup -> names.firstOrNull() ?: "—"
                    !l.groupName.isNullOrBlank() -> l.groupName!!
                    else -> "Группа (${names.size})"
                }
                blocks.add(
                    WeekGridView.Block(
                        lessonId = l.id, dayIndex = di, startMin = s, endMin = e,
                        title = title, time = l.time, isGroup = l.isGroup,
                        status = l.status, conflict = conflict
                    )
                )
            }
        }

        val from = if (minHour == 24) 8 else (minHour - 1).coerceIn(0, 22)
        val to = if (maxHour == 0) 22 else (maxHour + 1).coerceIn(from + 1, 24)

        weekGrid.setData(from, to, blocks, labels, numbers, dates.indexOf(today()))

        val totalMin = weekLessons.filter { it.status != 2 && !it.isPersonalEvent() }.sumOf { it.durationMinutes }
        tvWeekStats.text = buildString {
            append("Занятий: ${blocks.size} · ${String.format("%.1f", totalMin / 60.0)} ч")
            if (conflicts > 0) append(" · накладок: ${conflicts / 2}")
        }
        tvWeekStats.setTextColor(
            if (conflicts > 0) Color.parseColor(UiKit.RED) else UiKit.textHint(requireContext())
        )
    }

    private fun openLessonMenuById(id: Long) {
        lifecycleScope.launch {
            val l = db.lessonDao().getById(id) ?: return@launch
            showLessonMenu(toViewItem(l))
        }
    }

    private fun startMoveById(id: Long) {
        lifecycleScope.launch {
            val l = db.lessonDao().getById(id) ?: return@launch
            startMove(toViewItem(l))
        }
    }

    private fun toViewItem(l: LessonEntity): LessonViewItem {
        val ids = l.getStudentIdList()
        val names = ids.mapNotNull { studentsMap[it]?.fullName() }
        val frozen = ids.mapNotNull { studentsMap[it] }.any { it.isFrozen(today()) }
        val base = when {
            l.isPersonalEvent() -> "🔒 ${l.note.ifBlank { "Личное событие" }}"
            !l.isGroup -> names.firstOrNull() ?: "Ученик удалён"
            !l.groupName.isNullOrBlank() -> l.groupName!!
            else -> "Групповое занятие"
        }
        val sub = if (l.isGroup) names.joinToString(", ") else UiKit.money(lessonPrice(l))
        return LessonViewItem(
            l.id, l.time, if (frozen) "$base ❄️" else base,
            sub, l.status, l.isGroup, l.durationMinutes, ids, lessonPrice(l)
        )
    }

    private fun buildDayStrip() {
        dayItems.clear()
        val cal = Calendar.getInstance()
        for (i in 0 until 90) {
            val ds = fmt.format(cal.time)
            val dn = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> "Пн"; Calendar.TUESDAY -> "Вт"; Calendar.WEDNESDAY -> "Ср"
                Calendar.THURSDAY -> "Чт"; Calendar.FRIDAY -> "Пт"; Calendar.SATURDAY -> "Сб"
                else -> "Вс"
            }
            dayItems.add(
                CalendarDayItem(ds, cal.get(Calendar.DAY_OF_MONTH), dn, ds == selectedDate,
                    lessonsMap[ds]?.any { it.status != 2 && !it.isDeleted } == true)
            )
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        recyclerDays.adapter = CalendarDayAdapter(dayItems, movingLessonId != null,
            onClick = { onDayTapped(it.date) }, onLongClick = { onDayTapped(it.date) })
        recyclerDays.scrollToPosition(dayItems.indexOfFirst { it.date == selectedDate }.coerceAtLeast(0))
    }

    private fun onDayTapped(date: String) {
        val moving = movingLessonId
        if (moving != null) { confirmMove(moving, date); return }
        selectDate(date)
    }

    private fun selectDate(date: String) {
        selectedDate = date
        dayItems.forEachIndexed { i, item -> dayItems[i] = item.copy(isSelected = item.date == date) }
        recyclerDays.adapter?.notifyDataSetChanged()
        val p = date.split("-")
        if (monthCursor.get(Calendar.YEAR) != p[0].toInt() ||
            monthCursor.get(Calendar.MONTH) != p[1].toInt() - 1
        ) {
            monthCursor.set(p[0].toInt(), p[1].toInt() - 1, 1)
        }
        renderMonth(); renderLessons()
    }

    private fun startMove(item: LessonViewItem) {
        movingLessonId = item.id
        Toast.makeText(context, "Выберите день для переноса", Toast.LENGTH_LONG).show()
        tabLayout.getTabAt(0)?.select()
        buildDayStrip(); renderMonth(); renderLessons()
    }

    private fun cancelMove() {
        movingLessonId = null
        buildDayStrip(); renderMonth(); renderLessons(); renderWeek()
    }

    private fun confirmMove(lessonId: Long, newDate: String) {
        lifecycleScope.launch {
            val l = db.lessonDao().getById(lessonId) ?: run { cancelMove(); return@launch }
            if (l.date == newDate) {
                Toast.makeText(context, "Это тот же день", Toast.LENGTH_SHORT).show()
                cancelMove(); return@launch
            }
            val names = l.getStudentIdList().mapNotNull { studentsMap[it]?.fullName() }.joinToString(", ")
            val targetDay = db.lessonDao().getActiveByDate(newDate)
            val conflict = targetDay.any { other ->
                other.id != l.id && other.getStudentIdList().any { it in l.getStudentIdList() } &&
                        l.startMinutes() < other.endMinutes() && other.startMinutes() < l.endMinutes()
            }
            val msg = buildString {
                append("$names\n${l.time} · ${l.durationMinutes} мин\n\n")
                append("${UiKit.humanDate(l.date)} → ${UiKit.humanDate(newDate)}")
                if (conflict) append("\n\nВ этот день есть пересечение по времени!")
            }
            AlertDialog.Builder(requireContext())
                .setTitle("Перенести занятие?").setMessage(msg)
                .setPositiveButton("Перенести") { _, _ ->
                    lifecycleScope.launch {
                        val oldDate = l.date
                        val moved = l.copy(date = newDate, seriesId = "", isAutoGenerated = false, updatedAt = nowIso())
                        db.lessonDao().updateLesson(moved)
                        SyncQueueManager.enqueueLesson(db, moved)
                        NotificationHelper.clearNotified(requireContext(), l.id)
                        movingLessonId = null
                        selectedDate = newDate
                        TodayWidgetProvider.refreshAll(requireContext())
                        reload()
                        WaitlistNotifier.checkFreedSlot(requireContext(), db, l, oldDate)
                        UndoHelper.snackbar(requireActivity(), "Занятие перенесено") {
                            lifecycleScope.launch {
                                val back = l.copy(date = oldDate, updatedAt = nowIso())
                                db.lessonDao().updateLesson(back)
                                SyncQueueManager.enqueueLesson(db, back)
                                reload()
                            }
                        }
                    }
                }
                .setNegativeButton("Отмена") { _, _ -> cancelMove() }.show()
        }
    }

    private fun renderMonth() {
        tvMonthTitle.text = SimpleDateFormat("LLLL yyyy", Locale("ru"))
            .format(monthCursor.time).replaceFirstChar { it.uppercase() }
        val year = monthCursor.get(Calendar.YEAR)
        val month = monthCursor.get(Calendar.MONTH)
        val first = Calendar.getInstance().apply { set(year, month, 1) }
        val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val offset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7

        val cells = mutableListOf<MonthCell>()
        repeat(offset) { cells.add(MonthCell("", 0, false, false, emptyList())) }
        val todayStr = today()
        for (d in 1..daysInMonth) {
            val ds = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, d)
            val dots = lessonsMap[ds].orEmpty().filter { it.status != 2 && !it.isDeleted }.sortedBy { it.time }
                .map { l ->
                    when {
                        l.isBillable() -> DotKind.DONE
                        l.isGroup -> DotKind.GROUP
                        else -> DotKind.SINGLE
                    }
                }
            cells.add(MonthCell(ds, d, ds == selectedDate, ds == todayStr, dots))
        }
        while (cells.size % 7 != 0) cells.add(MonthCell("", 0, false, false, emptyList()))
        recyclerMonthGrid.adapter = MonthGridAdapter(cells, movingLessonId != null) { cell ->
            if (cell.dayNum > 0) onDayTapped(cell.date)
        }
    }

    /** Цена для отображения: зафиксированная, иначе текущая ставка ученика. */
    private fun lessonPrice(l: LessonEntity): Double {
        if (l.priceAtDate > 0) return l.priceAtDate
        val participants = l.getStudentIdList().mapNotNull { studentsMap[it] }
        return if (l.isGroup) participants.sumOf { it.effectiveGroupPrice() }
        else participants.firstOrNull()?.pricePerLesson ?: 0.0
    }

    private fun renderLessons() {
        val items = lessonsMap[selectedDate].orEmpty()
            .filter { !it.isDeleted }
            .sortedBy { it.time }.map { toViewItem(it) }
        val moving = movingLessonId
        recyclerLessons.adapter = LessonsAdapterNew(items, moving,
            onClick = { showLessonMenu(it) }, onLongClick = { startMove(it) })
        recyclerCalendarLessons.adapter = LessonsAdapterNew(items, moving,
            onClick = { showLessonMenu(it) }, onLongClick = { startMove(it) })

        val p = selectedDate.split("-")
        val cal = Calendar.getInstance().apply { set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt()) }
        val human = "${p[2]}.${p[1]}.${p[0]}, ${SimpleDateFormat("EEEE", Locale("ru")).format(cal.time)}"
        tvDateTitle.text = if (moving != null) "Выберите день для переноса" else human
        tvCalendarDayTitle.text = when {
            moving != null -> "Нажмите на день, куда перенести занятие"
            items.isEmpty() -> "$human — занятий нет"
            else -> "$human · занятий: ${items.size}"
        }
    }

    private fun showLessonMenu(item: LessonViewItem) {
        if (movingLessonId != null) {
            Toast.makeText(context, "Сначала завершите или отмените перенос", Toast.LENGTH_SHORT).show()
            return
        }
        val actions = mutableListOf<StudentMenuPopup.Item>()
        actions.add(StudentMenuPopup.Item("Провести занятие", android.R.drawable.ic_menu_agenda) { markConducted(item) })
        actions.add(StudentMenuPopup.Item("Редактировать", android.R.drawable.ic_menu_edit) { openEditor(item.id) })
        actions.add(StudentMenuPopup.Item("Перенести на другой день", android.R.drawable.ic_menu_directions) { startMove(item) })
        if (item.isGroup) {
            actions.add(StudentMenuPopup.Item("Изменить состав группы", android.R.drawable.ic_menu_myplaces) { editGroupMembers(item) })
            actions.add(StudentMenuPopup.Item("Оплатить всем участникам", android.R.drawable.ic_input_add) { payGroup(item) })
        } else {
            actions.add(StudentMenuPopup.Item("Пополнить баланс", android.R.drawable.ic_input_add) { paySingle(item) })
            val sid = item.studentIds.firstOrNull()
            if (sid != null && AppSettings.waitlistEnabled(requireContext())) {
                actions.add(StudentMenuPopup.Item("Лист ожидания ученика", android.R.drawable.ic_menu_recent_history) {
                    lifecycleScope.launch {
                        db.studentDao().getStudentById(sid)?.let { s ->
                            WaitlistManager.showForStudent(requireContext(), db, s) { reload() }
                        }
                    }
                })
            }
        }
        actions.add(StudentMenuPopup.Item("Отменить занятие", android.R.drawable.ic_menu_close_clear_cancel) { cancelLesson(item) })
        actions.add(StudentMenuPopup.Item("Копировать на дату...", android.R.drawable.ic_menu_set_as) { copyToDate(item) })
        actions.add(StudentMenuPopup.Item("Вернуть в план", android.R.drawable.ic_menu_revert) { setStatus(item, 0) })
        actions.add(StudentMenuPopup.Item("Удалить занятие", android.R.drawable.ic_menu_delete, danger = true) { deleteLesson(item) })

        val title = buildString {
            append(item.title).append(" · ").append(item.time)
            if (item.subtitle.isNotBlank()) append("\n").append(item.subtitle)
            if (item.priceTotal > 0) append("\nСтоимость: ${UiKit.money(item.priceTotal)}")
        }
        StudentMenuPopup.show(requireContext(), recyclerLessons, title, actions)
    }

    private suspend fun findLesson(id: Long): LessonEntity? = db.lessonDao().getById(id)

    private fun markConducted(item: LessonViewItem) {
        lifecycleScope.launch {
            val l = findLesson(item.id) ?: return@launch
            val participants = l.getStudentIdList().mapNotNull { db.studentDao().getStudentById(it) }
            val frozen = participants.filter { it.isFrozen(today()) }
            if (frozen.isNotEmpty()) {
                AlertDialog.Builder(requireContext())
                    .setTitle("Абонемент заморожен")
                    .setMessage("Заморожены: ${frozen.joinToString(", ") { it.fullName() }}\n\nПровести и списать?")
                    .setPositiveButton("Провести и списать") { _, _ -> doConduct(l) }
                    .setNegativeButton("Отмена", null).show()
            } else doConduct(l)
        }
    }

    private fun doConduct(l: LessonEntity) {
        lifecycleScope.launch {
            val prev = l.status
            // фиксируем стоимость на дату занятия (партия A)
            val price = if (l.priceAtDate > 0) l.priceAtDate else PriceManager.lessonPrice(db, l)
            val saved = l.copy(status = 1, priceAtDate = price, updatedAt = nowIso())
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
            l.getStudentIdList().forEach { sid ->
                db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
            }
            JournalManager.autoSendIfNeeded(requireContext(), db, saved)
            val msg = l.getStudentIdList().mapNotNull { sid ->
                db.studentDao().getStudentById(sid)?.let { s ->
                    val rem = s.remainingLessons()
                    "${s.fullName()}: " + if (rem >= 0) "остаток $rem" else "долг ${-rem}"
                }
            }.joinToString("\n")
            Toast.makeText(context, "Проведено\n$msg", Toast.LENGTH_LONG).show()
            TodayWidgetProvider.refreshAll(requireContext())
            reload()
            UndoHelper.snackbar(requireActivity(), "Занятие проведено") {
                lifecycleScope.launch {
                    val back = l.copy(status = prev, updatedAt = nowIso())
                    db.lessonDao().updateLesson(back)
                    SyncQueueManager.enqueueLesson(db, back)
                    l.getStudentIdList().forEach { sid ->
                        db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
                    }
                    reload()
                }
            }
        }
    }

    private fun cancelLesson(item: LessonViewItem) {
        lifecycleScope.launch {
            val ctx = requireContext()
            val l = findLesson(item.id) ?: return@launch
            val ruleOn = AppSettings.cancelRuleEnabled(ctx)
            val freeHours = AppSettings.cancelFreeHours(ctx)
            if (!ruleOn || freeHours <= 0) { applyCancel(l, 2); return@launch }

            val hoursLeft = hoursUntil(l.date, l.time)
            val late = hoursLeft < freeHours
            val options = mutableListOf<StudentMenuPopup.Item>()
            if (late) {
                options.add(StudentMenuPopup.Item("Отменить поздно (тарифицируется)",
                    android.R.drawable.ic_menu_delete, danger = true) { applyCancel(l, 3) })
                options.add(StudentMenuPopup.Item("Отменить бесплатно (исключение)",
                    android.R.drawable.ic_menu_close_clear_cancel) { applyCancel(l, 2) })
            } else {
                options.add(StudentMenuPopup.Item("Отменить бесплатно",
                    android.R.drawable.ic_menu_close_clear_cancel) { applyCancel(l, 2) })
                options.add(StudentMenuPopup.Item("Отменить со списанием",
                    android.R.drawable.ic_menu_delete, danger = true) { applyCancel(l, 3) })
            }
            val info = if (late)
                "До занятия ${fmtHours(hoursLeft)} — меньше окна (${fmtWindow(freeHours)})."
            else "До занятия ${fmtHours(hoursLeft)} — бесплатная отмена доступна."
            StudentMenuPopup.show(ctx, recyclerLessons,
                "Отмена занятия\n${item.title} · ${item.time}\n$info", options)
        }
    }

    private fun applyCancel(l: LessonEntity, status: Int) {
        lifecycleScope.launch {
            val prev = l.status
            val saved = l.copy(status = status, updatedAt = nowIso())
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
            l.getStudentIdList().forEach { sid ->
                db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
            }
            TodayWidgetProvider.refreshAll(requireContext())
            reload()
            UndoHelper.snackbar(requireActivity(),
                if (status == 3) "Отменено поздно — списано" else "Занятие отменено") {
                lifecycleScope.launch {
                    val back = l.copy(status = prev, updatedAt = nowIso())
                    db.lessonDao().updateLesson(back)
                    SyncQueueManager.enqueueLesson(db, back)
                    l.getStudentIdList().forEach { sid ->
                        db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
                    }
                    reload()
                }
            }
            if (status == 2) WaitlistNotifier.checkFreedSlot(requireContext(), db, l, l.date)
        }
    }

    private fun fmtHours(h: Double): String =
        if (h < 0) "уже прошло" else if (h < 1) "${(h * 60).toInt()} мин"
        else String.format("%.1f ч", h)

    private fun fmtWindow(hours: Int): String =
        if (hours % 24 == 0 && hours >= 24) "${hours / 24} сут." else "$hours ч"

    private fun hoursUntil(date: String, time: String): Double = try {
        val dt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("$date $time") ?: return 999.0
        (dt.time - System.currentTimeMillis()) / 3600000.0
    } catch (e: Exception) {
        999.0
    }

    private fun setStatus(item: LessonViewItem, status: Int) {
        lifecycleScope.launch {
            val l = findLesson(item.id) ?: return@launch
            val prev = l.status
            val saved = l.copy(status = status, updatedAt = nowIso())
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
            l.getStudentIdList().forEach { sid ->
                db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
            }
            TodayWidgetProvider.refreshAll(requireContext())
            reload()
            UndoHelper.snackbar(requireActivity(), "Статус изменён") {
                lifecycleScope.launch {
                    val back = l.copy(status = prev, updatedAt = nowIso())
                    db.lessonDao().updateLesson(back)
                    SyncQueueManager.enqueueLesson(db, back)
                    l.getStudentIdList().forEach { sid ->
                        db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
                    }
                    reload()
                }
            }
        }
    }

    private fun deleteLesson(item: LessonViewItem) {
        lifecycleScope.launch {
            val l = findLesson(item.id) ?: return@launch
            UndoManager.deleteLesson(requireActivity(), db, l, item.title) { reload() }
            TodayWidgetProvider.refreshAll(requireContext())
        }
    }

    private fun editGroupMembers(item: LessonViewItem) {
        lifecycleScope.launch {
            val lesson = findLesson(item.id) ?: return@launch
            val all = db.studentDao().getAllStudents().first().filter { !it.isDeleted && !it.isArchived }
            if (all.isEmpty()) return@launch
            val ids = all.map { it.id }
            val labels = all.map { "${it.fullName()} · остаток ${it.remainingLessons()}" }.toTypedArray()
            val current = lesson.getStudentIdList()
            val checked = BooleanArray(ids.size) { ids[it] in current }
            val chosen = current.toMutableSet()
            AlertDialog.Builder(requireContext()).setTitle("Состав группы")
                .setMultiChoiceItems(labels, checked) { _, w, on ->
                    if (on) chosen.add(ids[w]) else chosen.remove(ids[w])
                }
                .setPositiveButton("Сохранить") { _, _ ->
                    if (chosen.isEmpty()) {
                        Toast.makeText(context, "Нужен хотя бы один ученик", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    lifecycleScope.launch {
                        val list = chosen.toList()
                        val updated = lesson.copy(
                            studentId = list.first(), studentIds = list.joinToString(","),
                            isGroup = list.size > 1,
                            groupName = if (list.size > 1) lesson.groupName else null,
                            updatedAt = nowIso())
                        db.lessonDao().updateLesson(updated)
                        SyncQueueManager.enqueueLesson(db, updated)
                        (current + list).distinct().forEach { sid ->
                            db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
                        }
                        reload()
                        UndoHelper.snackbar(requireActivity(), "Состав изменён") {
                            lifecycleScope.launch {
                                val back = lesson.copy(updatedAt = nowIso())
                                db.lessonDao().updateLesson(back)
                                SyncQueueManager.enqueueLesson(db, back)
                                reload()
                            }
                        }
                    }
                }.setNegativeButton("Отмена", null).show()
        }
    }

    private fun payGroup(item: LessonViewItem) {
        lifecycleScope.launch {
            val lesson = findLesson(item.id) ?: return@launch
            val participants = lesson.getStudentIdList().mapNotNull { db.studentDao().getStudentById(it) }
            if (participants.isEmpty()) return@launch
            val ctx = requireContext()
            // ставка НА ДАТУ занятия (партия A)
            val rates = participants.associateWith { PriceManager.groupPrice(db, it, lesson.date) }
            val total = rates.values.sum()
            val input = android.widget.EditText(ctx).apply {
                hint = "Количество занятий"
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText("1")
                setTextColor(UiKit.textMain(ctx))
                setHintTextColor(UiKit.textHint(ctx))
            }
            val pad = UiKit.dp(ctx, 24)
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad / 2, pad, 0)
                addView(TextView(ctx).apply {
                    text = buildString {
                        appendLine("Ставки на ${UiKit.humanDate(lesson.date)}:")
                        participants.forEach {
                            appendLine("• ${it.fullName()} — ${UiKit.money(rates[it] ?: 0.0)}")
                        }
                        append("\nИтого за 1 занятие: ${UiKit.money(total)}")
                    }
                    setTextColor(UiKit.textMain(ctx))
                    setPadding(0, 0, 0, UiKit.dp(ctx, 10))
                })
                addView(input)
            }
            AlertDialog.Builder(ctx).setTitle("Оплатить группе (${participants.size})").setView(box)
                .setPositiveButton("Оплатить") { _, _ ->
                    val count = input.text.toString().toIntOrNull() ?: 0
                    if (count <= 0) return@setPositiveButton
                    lifecycleScope.launch {
                        val now = nowIso()
                        val created = mutableListOf<Long>()
                        var sum = 0.0
                        participants.forEach { s ->
                            val amount = (rates[s] ?: 0.0) * count
                            sum += amount
                            created.add(
                                db.paymentDao().insert(
                                    PaymentEntity(
                                        studentId = s.id, amount = amount, lessonsCount = count,
                                        type = TopUpDialog.TYPE_CASH, date = lesson.date,
                                        comment = "Группа ${lesson.time}", updatedAt = now
                                    )
                                )
                            )
                            BalanceCalculator.recalculate(db, s)
                        }
                        created.forEach { pid ->
                            db.paymentDao().getById(pid)?.let { SyncQueueManager.enqueuePayment(db, it) }
                        }
                        TodayWidgetProvider.refreshAll(ctx)
                        Toast.makeText(ctx, "Оплачено\nВсего: ${UiKit.money(sum)}", Toast.LENGTH_LONG).show()
                        reload()
                        UndoHelper.snackbar(requireActivity(), "Оплата записана") {
                            lifecycleScope.launch {
                                created.forEach { db.paymentDao().deleteById(it) }
                                BalanceCalculator.recalculateAll(db); reload()
                            }
                        }
                    }
                }.setNegativeButton("Отмена", null).show()
        }
    }

    private fun paySingle(item: LessonViewItem) {
        lifecycleScope.launch {
            val sid = item.studentIds.firstOrNull() ?: return@launch
            val student = db.studentDao().getStudentById(sid) ?: return@launch
            val balance = BalanceCalculator.forStudent(db, student)
            val packages = if (AppSettings.expiryEnabled(requireContext()))
                db.packageDao().getAllOnce() else emptyList()
            TopUpDialog.show(requireContext(), db, student, balance.debtLessons, packages) { res ->
                lifecycleScope.launch {
                    val now = nowIso()
                    val pid = db.paymentDao().insert(
                        PaymentEntity(
                            studentId = student.id, amount = res.amount, lessonsCount = res.lessonsCount,
                            type = res.type, date = res.date, comment = res.comment,
                            updatedAt = now, validUntil = res.validUntil
                        )
                    )
                    db.paymentDao().getById(pid)?.let { SyncQueueManager.enqueuePayment(db, it) }
                    BalanceCalculator.recalculate(db, student)
                    TodayWidgetProvider.refreshAll(requireContext())
                    Toast.makeText(context, "Оплачено ${res.lessonsCount} зан.", Toast.LENGTH_SHORT).show()
                    reload()
                    UndoHelper.snackbar(requireActivity(), "Платёж добавлен") {
                        lifecycleScope.launch {
                            db.paymentDao().deleteById(pid)
                            BalanceCalculator.recalculateAll(db); reload()
                        }
                    }
                }
            }
        }
    }

    private fun copyToDate(item: LessonViewItem) {
        val c = Calendar.getInstance()
        DatePickerDialog(requireContext(), { _, y, m, d ->
            lifecycleScope.launch {
                val l = findLesson(item.id) ?: return@launch
                val newDate = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                val copy = l.copy(id = 0, date = newDate, status = 0, seriesId = "", isAutoGenerated = false, updatedAt = nowIso())
                val newId = db.lessonDao().insertLesson(copy)
                db.lessonDao().getById(newId)?.let { SyncQueueManager.enqueueLesson(db, it) }
                selectedDate = newDate
                reload()
                UndoHelper.snackbar(requireActivity(), "Копия создана") {
                    lifecycleScope.launch {
                        val marked = copy.copy(id = newId, isDeleted = true, updatedAt = nowIso())
                        db.lessonDao().updateLesson(marked)
                        SyncQueueManager.enqueueLesson(db, marked)
                        reload()
                    }
                }
            }
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }
}

// ==================== АДАПТЕРЫ ====================

class CalendarDayAdapter(
    private val items: List<CalendarDayItem>,
    private val moveMode: Boolean,
    private val onClick: (CalendarDayItem) -> Unit,
    private val onLongClick: (CalendarDayItem) -> Unit
) : RecyclerView.Adapter<CalendarDayAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val week: TextView = v.findViewById(R.id.tvDayWeek)
        val num: TextView = v.findViewById(R.id.tvDayNum)
        val dot: View = v.findViewById(R.id.viewDot)
        val root: LinearLayout = v.findViewById(R.id.rootLayout)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH =
        VH(LayoutInflater.from(p.context).inflate(R.layout.item_calendar_day, p, false))

    override fun onBindViewHolder(h: VH, pos: Int) {
        val i = items[pos]
        val ctx = h.itemView.context
        h.week.text = i.dayWeek
        h.num.text = i.dayNum.toString()
        h.dot.visibility = if (i.hasLessons) View.VISIBLE else View.INVISIBLE
        when {
            moveMode -> {
                h.root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.status_warn_bg))
                h.week.setTextColor(UiKit.textHint(ctx))
                h.num.setTextColor(Color.parseColor(UiKit.ORANGE))
                h.dot.setBackgroundColor(Color.parseColor(UiKit.ORANGE))
            }
            i.isSelected -> {
                h.root.setBackgroundColor(UiKit.accent(ctx))
                h.week.setTextColor(Color.WHITE)
                h.num.setTextColor(Color.WHITE)
                h.dot.setBackgroundColor(Color.WHITE)
            }
            else -> {
                h.root.setBackgroundColor(Color.TRANSPARENT)
                h.week.setTextColor(UiKit.textHint(ctx))
                h.num.setTextColor(UiKit.textMain(ctx))
                h.dot.setBackgroundColor(UiKit.accent(ctx))
            }
        }
        h.itemView.setOnClickListener { onClick(i) }
        h.itemView.setOnLongClickListener { onLongClick(i); true }
    }

    override fun getItemCount() = items.size
}

class MonthGridAdapter(
    private val cells: List<MonthCell>,
    private val moveMode: Boolean,
    private val onClick: (MonthCell) -> Unit
) : RecyclerView.Adapter<MonthGridAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val num: TextView = v.findViewById(R.id.tvMonthDayNum)
        val dots: LinearLayout = v.findViewById(R.id.dotsContainer)
        val box: LinearLayout = v.findViewById(R.id.dayContainer)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH =
        VH(LayoutInflater.from(p.context).inflate(R.layout.item_month_day, p, false))

    override fun onBindViewHolder(h: VH, pos: Int) {
        val c = cells[pos]
        val ctx = h.itemView.context
        h.dots.removeAllViews()
        if (c.dayNum == 0) {
            h.num.text = ""
            h.box.background = null
            h.itemView.setOnClickListener(null)
            h.itemView.isClickable = false
            return
        }
        h.num.text = c.dayNum.toString()
        c.dots.take(5).forEach { kind ->
            val size = UiKit.dp(ctx, 5)
            val v = View(ctx)
            val lp = LinearLayout.LayoutParams(size, size)
            lp.marginEnd = UiKit.dp(ctx, 2)
            v.layoutParams = lp
            v.setBackgroundResource(R.drawable.bg_dot)
            val color = when (kind) {
                DotKind.SINGLE -> androidx.core.content.ContextCompat.getColor(ctx, R.color.dot_single)
                DotKind.GROUP -> androidx.core.content.ContextCompat.getColor(ctx, R.color.dot_group)
                DotKind.DONE -> androidx.core.content.ContextCompat.getColor(ctx, R.color.dot_done)
            }
            v.background.setColorFilter(color, PorterDuff.Mode.SRC_IN)
            h.dots.addView(v)
        }
        if (c.dots.size > 5) {
            h.dots.addView(TextView(ctx).apply {
                text = "+${c.dots.size - 5}"
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 8f)
                setTextColor(UiKit.textHint(ctx))
            })
        }
        when {
            c.isSelected && !moveMode -> {
                h.box.setBackgroundResource(R.drawable.bg_month_selected)
                h.num.setTextColor(Color.WHITE)
                h.num.setTypeface(null, Typeface.BOLD)
            }
            c.isToday -> {
                h.box.setBackgroundResource(R.drawable.bg_month_today)
                h.num.setTextColor(UiKit.accent(ctx))
                h.num.setTypeface(null, Typeface.BOLD)
            }
            else -> {
                h.box.background = null
                h.num.setTextColor(UiKit.textMain(ctx))
                h.num.setTypeface(null, if (moveMode) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        h.itemView.isClickable = true
        h.itemView.setOnClickListener { onClick(c) }
    }

    override fun getItemCount() = cells.size
}

class LessonsAdapterNew(
    private val items: List<LessonViewItem>,
    private val movingId: Long?,
    private val onClick: (LessonViewItem) -> Unit,
    private val onLongClick: (LessonViewItem) -> Unit
) : RecyclerView.Adapter<LessonsAdapterNew.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: CardView = v.findViewById(R.id.cardLesson)
        val root: LinearLayout = v.findViewById(R.id.rootLayout)
        val time: TextView = v.findViewById(R.id.tvLessonTime)
        val duration: TextView = v.findViewById(R.id.tvLessonDuration)
        val name: TextView = v.findViewById(R.id.tvStudentName)
        val status: TextView = v.findViewById(R.id.tvLessonStatus)
        val group: TextView = v.findViewById(R.id.tvGroupName)
        val btn: Button = v.findViewById(R.id.btnLessonAction)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): VH =
        VH(LayoutInflater.from(p.context).inflate(R.layout.item_lesson_new, p, false))

    override fun onBindViewHolder(h: VH, pos: Int) {
        val i = items[pos]
        val ctx = h.itemView.context
        h.time.text = i.time
        h.time.setTextColor(UiKit.accent(ctx))
        h.duration.text = "${i.duration} мин"
        h.duration.setTextColor(UiKit.textHint(ctx))
        h.name.text = i.title
        h.name.setTextColor(UiKit.textMain(ctx))

        val sub = buildString {
            if (i.subtitle.isNotBlank()) append(i.subtitle)
            if (i.isGroup && i.priceTotal > 0) {
                if (isNotEmpty()) append(" · ")
                append(UiKit.money(i.priceTotal))
            }
        }
        if (sub.isNotBlank()) {
            h.group.visibility = View.VISIBLE
            h.group.text = sub
            h.group.setTextColor(
                if (i.isGroup) androidx.core.content.ContextCompat.getColor(ctx, R.color.group_accent)
                else UiKit.textHint(ctx)
            )
        } else h.group.visibility = View.GONE

        val bg = when {
            movingId == i.id -> androidx.core.content.ContextCompat.getColor(ctx, R.color.status_warn_bg)
            i.isGroup -> UiKit.groupBg(ctx)
            else -> UiKit.surface(ctx)
        }
        h.card.setCardBackgroundColor(bg)
        h.card.cardElevation = if (movingId == i.id) UiKit.dp(ctx, 8).toFloat() else UiKit.dp(ctx, 2).toFloat()
        h.root.setBackgroundColor(Color.TRANSPARENT)
        h.root.alpha = if (movingId != null && movingId != i.id) 0.5f else 1f

        when (i.status) {
            1 -> {
                h.status.text = "Проведено"
                h.status.setTextColor(Color.parseColor(UiKit.GREEN))
                h.btn.text = "OK"
                h.btn.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(UiKit.GREEN))
            }
            2 -> {
                h.status.text = "Отменено"
                h.status.setTextColor(Color.parseColor(UiKit.RED))
                h.btn.text = "X"
                h.btn.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(UiKit.RED))
            }
            3 -> {
                h.status.text = "Отменено поздно · списано"
                h.status.setTextColor(Color.parseColor(UiKit.ORANGE))
                h.btn.text = "ШТРАФ"
                h.btn.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(UiKit.ORANGE))
            }
            4 -> {
                h.status.text = "Личное событие"
                h.status.setTextColor(UiKit.textHint(ctx))
                h.btn.text = "🔒"
                h.btn.backgroundTintList = android.content.res.ColorStateList.valueOf(UiKit.textHint(ctx))
            }
            else -> {
                h.status.text = if (movingId == i.id) "Перенос..." else "Запланировано"
                h.status.setTextColor(Color.parseColor(UiKit.ORANGE))
                h.btn.text = "ПЛАН"
                h.btn.backgroundTintList = android.content.res.ColorStateList.valueOf(UiKit.accent(ctx))
            }
        }
        h.itemView.setOnClickListener { onClick(i) }
        h.btn.setOnClickListener { onClick(i) }
        h.itemView.setOnLongClickListener { onLongClick(i); true }
    }

    override fun getItemCount() = items.size
}