package com.example.tutorapp

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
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
    val studentIds: List<Long>, val priceTotal: Double,
    /** участники с личной ценой, оплатой и пропуском — для построчного показа */
    val participants: List<LessonParticipant> = emptyList(),
    /** сводка причин пропуска, пусто = причин нет */
    val cancelReason: String = ""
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

    /** Пока активен режим переноса, «Назад» отменяет перенос, а не закрывает экран. */
    private var moveBackCallback: OnBackPressedCallback? = null

    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    companion object {
        /** окно ленты дней в каждую сторону от выбранной даты */
        private const val DAY_WINDOW = 120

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

        // долгий тап по дате — вернуться к сегодня;
        // в режиме переноса обычный тап по дате ОТМЕНЯЕТ перенос
        tvDateTitle.setOnLongClickListener { selectDate(today()); true }
        tvDateTitle.setOnClickListener { if (movingLessonId != null) cancelMove() }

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

    override fun onDestroyView() {
        moveBackCallback?.remove()
        moveBackCallback = null
        super.onDestroyView()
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
                // занятие считается проведённым по окончании — доводим статусы
                conductFinished()
                BalanceCalculator.recalculateAll(db)
                val from = shiftDate(selectedDate, -DAY_WINDOW)
                val to = shiftDate(selectedDate, DAY_WINDOW)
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

    // ==================== АВТОПРОВЕДЕНИЕ ПО ОКОНЧАНИИ ====================

    private fun lessonStartMillis(l: LessonEntity): Long = try {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("${l.date} ${l.time}")?.time ?: 0L
    } catch (e: Exception) {
        0L
    }

    /** Оплата доступна с момента начала занятия. */
    private fun lessonStarted(l: LessonEntity): Boolean =
        System.currentTimeMillis() >= lessonStartMillis(l)

    private fun payStartLabel(l: LessonEntity): String =
        if (l.date == today()) "Оплата откроется в ${l.time}"
        else "Оплата откроется ${UiKit.humanDate(l.date)} в ${l.time}"

    /**
     * Занятие из расписания по окончании считается проведённым.
     * Исключения оформляются через «Пропуск (причина)»: уважительная — не списывается.
     */
    private suspend fun conductFinished() {
        val now = System.currentTimeMillis()
        val candidates = db.lessonDao().getFinishedPlanned(today())
        var count = 0
        candidates.forEach { l ->
            if (l.isPersonalEvent()) return@forEach
            val ids = l.getStudentIdList()
            if (ids.isEmpty()) return@forEach
            val end = lessonStartMillis(l) + l.durationMinutes * 60_000L
            if (end <= 0L || now < end) return@forEach

            val price = if (l.priceAtDate > 0) l.priceAtDate else PriceManager.lessonPrice(db, l)
            // личные причины пропуска сохраняем, старую общую строку убираем
            val saved = l.copy(
                status = 1, priceAtDate = price,
                note = MissReasons.stripLegacy(l.note), updatedAt = nowIso()
            )
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
            ids.forEach { sid ->
                db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
            }
            NotificationHelper.markNotified(requireContext(), l.id)
            JournalManager.autoSendIfNeeded(requireContext(), db, saved)
            count++
        }
        if (count > 0) {
            TodayWidgetProvider.refreshAll(requireContext())
            Toast.makeText(context, "Проведено по расписанию: $count", Toast.LENGTH_SHORT).show()
        }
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
                    l.isPersonalEvent() -> "🔒 ${MissReasons.strip(l.note).ifBlank { "Личное" }}"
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
            showLessonMenu(toViewItem(l, LessonPayments.paidMap(db, listOf(l))))
        }
    }

    private fun startMoveById(id: Long) {
        lifecycleScope.launch {
            val l = db.lessonDao().getById(id) ?: return@launch
            startMove(toViewItem(l, LessonPayments.paidMap(db, listOf(l))))
        }
    }

    private suspend fun toViewItem(
        l: LessonEntity,
        paid: Map<String, PaymentEntity>
    ): LessonViewItem {
        val ids = l.getStudentIdList()
        val students = ids.mapNotNull { studentsMap[it] }
        val names = students.map { it.fullName() }
        val frozen = students.any { it.isFrozen(today()) }
        val many = l.isGroup || ids.size > 1
        val started = lessonStarted(l)
        val base = when {
            l.isPersonalEvent() -> "🔒 ${MissReasons.strip(l.note).ifBlank { "Личное событие" }}"
            !many -> names.firstOrNull() ?: "Ученик удалён"
            !l.groupName.isNullOrBlank() -> l.groupName!!
            else -> "Группа (${ids.size})"
        }
        // имена группы больше не склеиваем в одну строку — они идут построчно ниже
        val sub = if (many) "" else UiKit.money(lessonPrice(l))
        val participants = if (l.isPersonalEvent()) emptyList() else ids.map { sid ->
            val s = studentsMap[sid]
            val miss = MissReasons.missOf(l.note, sid)
            val excused = miss?.excused == true
            val allowed = l.status != 2 && !excused
            LessonParticipant(
                studentId = sid,
                name = s?.fullName() ?: "Ученик удалён",
                price = PriceManager.lessonPriceForStudent(db, l, sid),
                paid = paid.containsKey(LessonPayments.key(l.id, sid)),
                frozen = s?.isFrozen(today()) == true,
                billable = MissReasons.isBillableFor(l, sid),
                missLabel = MissReasons.labelFor(l.note, sid),
                payAllowed = allowed,
                payEnabled = allowed && started,
                payHint = if (allowed && !started) payStartLabel(l) else ""
            )
        }
        // сводка причин: в группе — с именами, у соло — просто причина
        val missList = MissReasons.misses(l.note)
        val reasonText = when {
            missList.isNotEmpty() && many -> missList.joinToString("; ") { m ->
                val n = studentsMap[m.studentId]?.fullName() ?: "ученик"
                "$n — ${m.title}" + if (m.excused) " (не списано)" else " (списано)"
            }
            missList.isNotEmpty() -> missList.first().title +
                    if (missList.first().excused) " (не списано)" else " (списано)"
            else -> MissReasons.reasonOf(l.note)
        }
        return LessonViewItem(
            l.id, l.time, if (frozen) "$base ❄️" else base,
            sub, l.status, many, l.durationMinutes, ids, lessonPrice(l), participants,
            reasonText
        )
    }

    /** Лента дней: ±DAY_WINDOW вокруг выбранной даты — крутится и назад, и вперёд. */
    private fun buildDayStrip() {
        dayItems.clear()
        val cal = Calendar.getInstance().apply {
            time = fmt.parse(selectedDate) ?: java.util.Date()
            add(Calendar.DAY_OF_YEAR, -DAY_WINDOW)
        }
        repeat(DAY_WINDOW * 2 + 1) {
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
        centerSelectedDay()
    }

    /** Ставим выбранный день в центр ленты. */
    private fun centerSelectedDay() {
        val idx = dayItems.indexOfFirst { it.date == selectedDate }
        if (idx < 0) return
        recyclerDays.post {
            if (!isAdded) return@post
            val lm = recyclerDays.layoutManager as? LinearLayoutManager ?: return@post
            val offset = (recyclerDays.width / 2) - UiKit.dp(requireContext(), 30)
            lm.scrollToPositionWithOffset(idx, offset.coerceAtLeast(0))
        }
    }

    private fun onDayTapped(date: String) {
        val moving = movingLessonId
        if (moving != null) { confirmMove(moving, date); return }
        selectDate(date)
    }

    private fun selectDate(date: String) {
        selectedDate = date
        val p = date.split("-")
        if (p.size == 3 &&
            (monthCursor.get(Calendar.YEAR) != p[0].toInt() ||
                    monthCursor.get(Calendar.MONTH) != p[1].toInt() - 1)
        ) {
            monthCursor.set(p[0].toInt(), p[1].toInt() - 1, 1)
        }
        if (dayItems.none { it.date == date }) {
            // дата вне окна — перестраиваем ленту вокруг неё
            lifecycleScope.launch {
                lessonsMap = db.lessonDao()
                    .getRange(shiftDate(date, -DAY_WINDOW), shiftDate(date, DAY_WINDOW))
                    .groupBy { it.date }
                buildDayStrip(); renderMonth(); renderLessons()
            }
            return
        }
        dayItems.forEachIndexed { i, item -> dayItems[i] = item.copy(isSelected = item.date == date) }
        recyclerDays.adapter?.notifyDataSetChanged()
        centerSelectedDay()
        renderMonth(); renderLessons()
    }

    // ==================== РЕЖИМ ПЕРЕНОСА: вход и выход ====================

    private fun startMove(item: LessonViewItem) {
        // повторный долгий тап по тому же занятию отменяет перенос
        if (movingLessonId == item.id) { cancelMove(); return }
        movingLessonId = item.id
        enterMoveMode("Выберите день для переноса")
    }

    private fun enterMoveMode(message: String) {
        Toast.makeText(context, "$message · «Назад» или тап по дате — отмена", Toast.LENGTH_LONG).show()
        tabLayout.getTabAt(0)?.select()
        registerMoveBack()
        buildDayStrip(); renderMonth(); renderLessons()
    }

    private fun registerMoveBack() {
        moveBackCallback?.remove()
        val cb = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { cancelMove() }
        }
        moveBackCallback = cb
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, cb)
    }

    private fun cancelMove() {
        if (movingLessonId == null) return
        movingLessonId = null
        moveBackCallback?.remove()
        moveBackCallback = null
        Toast.makeText(context, "Перенос отменён", Toast.LENGTH_SHORT).show()
        buildDayStrip(); renderMonth(); renderLessons(); renderWeek()
    }

    private fun confirmMove(lessonId: Long, newDate: String) {
        lifecycleScope.launch {
            val l = db.lessonDao().getById(lessonId) ?: run { cancelMove(); return@launch }
            if (l.date == newDate) {
                Toast.makeText(context, "Это тот же день — перенос отменён", Toast.LENGTH_SHORT).show()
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
                        moveBackCallback?.remove(); moveBackCallback = null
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

    /** Цена занятия ЦЕЛИКОМ для отображения: зафиксированная, иначе по ставкам. */
    private fun lessonPrice(l: LessonEntity): Double {
        if (l.priceAtDate > 0) return l.priceAtDate
        val participants = l.getStudentIdList().mapNotNull { studentsMap[it] }
        return if (l.isGroup || participants.size > 1) participants.sumOf { it.effectiveGroupPrice() }
        else participants.firstOrNull()?.pricePerLesson ?: 0.0
    }

    private fun renderLessons() {
        val date = selectedDate
        val moving = movingLessonId
        lifecycleScope.launch {
            if (!isAdded) return@launch
            val dayLessons = lessonsMap[date].orEmpty().filter { !it.isDeleted }.sortedBy { it.time }
            val paid = LessonPayments.paidMap(db, dayLessons)
            val items = dayLessons.map { toViewItem(it, paid) }

            recyclerLessons.adapter = LessonsAdapterNew(items, moving,
                onClick = { showLessonMenu(it) }, onLongClick = { startMove(it) },
                onPayStudent = { item, p -> toggleStudentPayment(item, p) },
                onMissStudent = { item, p -> missForParticipant(item, p) })
            recyclerCalendarLessons.adapter = LessonsAdapterNew(items, moving,
                onClick = { showLessonMenu(it) }, onLongClick = { startMove(it) },
                onPayStudent = { item, p -> toggleStudentPayment(item, p) },
                onMissStudent = { item, p -> missForParticipant(item, p) })

            val p = date.split("-")
            val cal = Calendar.getInstance().apply { set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt()) }
            val human = "${p[2]}.${p[1]}.${p[0]}, ${SimpleDateFormat("EEEE", Locale("ru")).format(cal.time)}"
            tvDateTitle.text = if (moving != null)
                "✋ Перенос: выберите день · тап сюда — отменить" else human
            tvDateTitle.setTextColor(
                if (moving != null) Color.parseColor(UiKit.ORANGE) else UiKit.textMain(requireContext())
            )
            tvCalendarDayTitle.text = when {
                moving != null -> "Перенос: нажмите на день · «Назад» или тап по дате сверху — отмена"
                items.isEmpty() -> "$human — занятий нет"
                else -> "$human · занятий: ${items.size}"
            }
        }
    }

    /** Кнопка у конкретного ученика: отметить/снять оплату за ЭТО занятие. */
    private fun toggleStudentPayment(item: LessonViewItem, p: LessonParticipant) {
        lifecycleScope.launch {
            val lesson = db.lessonDao().getById(item.id) ?: return@launch
            val student = db.studentDao().getStudentById(p.studentId) ?: return@launch
            if (lesson.isPersonalEvent() || lesson.status == 2) {
                Toast.makeText(context, "Занятие отменено — оплата не нужна", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (!p.payAllowed) {
                Toast.makeText(context,
                    "${student.fullName()}: пропуск по уважительной причине — не списывается",
                    Toast.LENGTH_LONG).show()
                return@launch
            }
            if (!lessonStarted(lesson)) {
                Toast.makeText(context, payStartLabel(lesson), Toast.LENGTH_LONG).show()
                return@launch
            }
            val nowPaid = LessonPayments.toggle(db, lesson, student)
            TodayWidgetProvider.refreshAll(requireContext())
            reload()
            Toast.makeText(context,
                if (nowPaid) "${student.fullName()}: оплачено ${UiKit.money(p.price)}"
                else "${student.fullName()}: оплата снята",
                Toast.LENGTH_SHORT).show()
            UndoHelper.snackbar(requireActivity(),
                if (nowPaid) "Оплата записана" else "Оплата снята") {
                lifecycleScope.launch {
                    LessonPayments.toggle(db, lesson, student)
                    TodayWidgetProvider.refreshAll(requireContext())
                    reload()
                }
            }
        }
    }

    // ==================== АДАПТИВНОЕ МЕНЮ ====================

    private fun showLessonMenu(item: LessonViewItem) {
        if (movingLessonId != null) {
            // тап по переносимому занятию отменяет перенос вместо ругани
            if (movingLessonId == item.id) { cancelMove(); return }
            Toast.makeText(context, "Сначала завершите или отмените перенос", Toast.LENGTH_SHORT).show()
            return
        }
        val personal = item.status == 4
        val many = item.isGroup || item.studentIds.size > 1
        val actions = mutableListOf<StudentMenuPopup.Item>()

        actions.add(StudentMenuPopup.Item("Редактировать", android.R.drawable.ic_menu_edit) { openEditor(item.id) })
        actions.add(StudentMenuPopup.Item("Перенести на другой день", android.R.drawable.ic_menu_directions) { startMove(item) })

        if (!personal && item.studentIds.isNotEmpty()) {
            if (many) {
                // группа: состав + пропуск конкретного ученика
                actions.add(StudentMenuPopup.Item("Состав занятия (ученики)", android.R.drawable.ic_menu_myplaces) { editGroupMembers(item) })
                actions.add(StudentMenuPopup.Item("Пропуск ученика (причина)", android.R.drawable.ic_menu_help) { markMissedFlow(item) })
            } else {
                // соло: состава нет, оплата построчно, абонемент — по желанию
                actions.add(StudentMenuPopup.Item("Отметить пропуск (причина)", android.R.drawable.ic_menu_help) { markMissedFlow(item) })
                actions.add(StudentMenuPopup.Item("Пополнить баланс (абонемент)", android.R.drawable.ic_input_add) { paySingle(item) })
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
        }

        actions.add(StudentMenuPopup.Item("Копировать на дату...", android.R.drawable.ic_menu_set_as) { copyToDate(item) })
        if (!personal && item.status != 0) {
            actions.add(StudentMenuPopup.Item("Вернуть в план", android.R.drawable.ic_menu_revert) { setStatus(item, 0) })
        }
        actions.add(StudentMenuPopup.Item("Удалить занятие", android.R.drawable.ic_menu_delete, danger = true) { deleteLesson(item) })

        val title = buildString {
            append(item.title).append(" · ").append(item.time)
            if (item.subtitle.isNotBlank()) append("\n").append(item.subtitle)
            if (item.priceTotal > 0) append("\nСтоимость: ${UiKit.money(item.priceTotal)}")
            if (item.cancelReason.isNotBlank()) append("\nПропуски: ${item.cancelReason}")
            if (!personal) append(
                if (many) "\nОплата и пропуск — по строке ученика"
                else "\nПроводится автоматически по окончании"
            )
        }
        StudentMenuPopup.show(requireContext(), recyclerLessons, title, actions)
    }

    private suspend fun findLesson(id: Long): LessonEntity? = db.lessonDao().getById(id)

    // ==================== ПРОПУСК КОНКРЕТНОГО УЧЕНИКА ====================

    /** Соло — сразу диалог; группа — сначала выбираем, кто именно пропустил. */
    private fun markMissedFlow(item: LessonViewItem) {
        lifecycleScope.launch {
            val l = findLesson(item.id) ?: return@launch
            if (l.isPersonalEvent()) {
                Toast.makeText(context, "Это личное событие", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val ids = l.getStudentIdList()
            if (ids.isEmpty()) {
                Toast.makeText(context, "В занятии нет учеников", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (ids.size == 1) {
                db.studentDao().getStudentById(ids.first())?.let { showMissDialog(l, it) }
            } else {
                pickMissedStudent(l, ids)
            }
        }
    }

    private fun pickMissedStudent(l: LessonEntity, ids: List<Long>) {
        val ctx = requireContext()
        val labels = ids.map { sid ->
            val name = studentsMap[sid]?.fullName() ?: "Ученик удалён"
            val m = MissReasons.missOf(l.note, sid)
            when {
                m == null -> name
                m.excused -> "$name — ${m.title} (не списано)"
                else -> "$name — ${m.title} (списано)"
            }
        }.toTypedArray()
        AlertDialog.Builder(ctx)
            .setTitle("Кто пропустил занятие?")
            .setItems(labels) { _, w ->
                lifecycleScope.launch {
                    db.studentDao().getStudentById(ids[w])?.let { showMissDialog(l, it) }
                }
            }
            .setNegativeButton("Отмена", null).show()
    }

    /** Долгий тап по строке ученика — сразу его причина. */
    private fun missForParticipant(item: LessonViewItem, p: LessonParticipant) {
        lifecycleScope.launch {
            val l = findLesson(item.id) ?: return@launch
            if (l.isPersonalEvent()) return@launch
            db.studentDao().getStudentById(p.studentId)?.let { showMissDialog(l, it) }
        }
    }

    private suspend fun showMissDialog(l: LessonEntity, s: StudentEntity) {
        val current = MissReasons.missOf(l.note, s.id)
        MissReasons.show(
            context = requireContext(),
            subtitle = "${s.fullName()}\n${UiKit.humanDate(l.date)} · ${l.time}",
            chargeAmount = PriceManager.lessonPriceForStudent(db, l, s.id),
            currentTitle = current?.title ?: "",
            allowClear = current != null,
            onClear = { clearMissFor(l, s) }
        ) { reason, comment, invert -> applyMissFor(l, s, reason, comment, invert) }
    }

    private fun applyMissFor(
        lesson: LessonEntity, student: StudentEntity,
        reason: MissReasons.Reason, comment: String, invert: Boolean
    ) {
        lifecycleScope.launch {
            val before = lesson.copy()
            val excused = reason.excused xor invert
            val solo = lesson.getStudentIdList().size <= 1
            // соло: статус занятия отражает пропуск;
            // группа: занятие состоялось для остальных — статус не меняем (кроме плана)
            val newStatus = when {
                solo -> if (excused) 2 else 3
                lesson.status == 0 -> 1
                else -> lesson.status
            }
            val price = if (lesson.priceAtDate > 0) lesson.priceAtDate
            else PriceManager.lessonPrice(db, lesson)
            val saved = lesson.copy(
                status = newStatus,
                note = MissReasons.writeFor(lesson.note, student.id, reason, comment, excused),
                priceAtDate = if (!excused && price > 0) price else lesson.priceAtDate,
                updatedAt = nowIso()
            )
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
            BalanceCalculator.recalculate(db, student)
            NotificationHelper.clearNotified(requireContext(), lesson.id)
            TodayWidgetProvider.refreshAll(requireContext())
            reload()
            val own = PriceManager.lessonPriceForStudent(db, saved, student.id)
            Toast.makeText(context,
                if (excused) "${student.fullName()}: пропуск\nДеньги не списаны"
                else "${student.fullName()}: пропуск\nСписано ${UiKit.money(own)}",
                Toast.LENGTH_LONG).show()
            UndoHelper.snackbar(requireActivity(), "Пропуск отмечен") {
                lifecycleScope.launch {
                    val back = before.copy(updatedAt = nowIso())
                    db.lessonDao().updateLesson(back)
                    SyncQueueManager.enqueueLesson(db, back)
                    BalanceCalculator.recalculate(db, student)
                    TodayWidgetProvider.refreshAll(requireContext())
                    reload()
                }
            }
        }
    }

    private fun clearMissFor(lesson: LessonEntity, student: StudentEntity) {
        lifecycleScope.launch {
            val before = lesson.copy()
            val solo = lesson.getStudentIdList().size <= 1
            val saved = lesson.copy(
                status = if (solo) 0 else lesson.status,
                note = MissReasons.clearFor(lesson.note, student.id),
                updatedAt = nowIso()
            )
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
            BalanceCalculator.recalculate(db, student)
            TodayWidgetProvider.refreshAll(requireContext())
            reload()
            Toast.makeText(context, "${student.fullName()}: пропуск снят", Toast.LENGTH_SHORT).show()
            UndoHelper.snackbar(requireActivity(), "Пропуск снят") {
                lifecycleScope.launch {
                    val back = before.copy(updatedAt = nowIso())
                    db.lessonDao().updateLesson(back)
                    SyncQueueManager.enqueueLesson(db, back)
                    BalanceCalculator.recalculate(db, student)
                    TodayWidgetProvider.refreshAll(requireContext())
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
            options.add(StudentMenuPopup.Item("Пропуск ученика (причина)",
                android.R.drawable.ic_menu_help) { markMissedFlow(item) })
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
            // возврат в план снимает все причины пропуска
            val note = if (status == 0) MissReasons.strip(l.note) else MissReasons.stripLegacy(l.note)
            val saved = l.copy(status = status, note = note, updatedAt = nowIso())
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

    // ==================== СОСТАВ ЗАНЯТИЯ ====================

    private fun editGroupMembers(item: LessonViewItem) {
        lifecycleScope.launch {
            val lesson = db.lessonDao().getById(item.id) ?: return@launch
            val all = db.studentDao().getAllStudents().first()
                .filter { !it.isDeleted && !it.isArchived }
            if (all.isEmpty()) {
                Toast.makeText(context, "Сначала добавьте учеников", Toast.LENGTH_SHORT).show()
                return@launch
            }
            showCompositionDialog(lesson, all)
        }
    }

    private fun showCompositionDialog(lesson: LessonEntity, all: List<StudentEntity>) {
        val ctx = requireContext()
        fun dp(v: Int) = UiKit.dp(ctx, v)
        val chosen = lesson.getStudentIdList().toMutableList()

        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val card = UiKit.card(ctx)
        card.addView(UiKit.screenTitle(ctx, "Состав занятия"))
        card.addView(TextView(ctx).apply {
            text = "${UiKit.humanDate(lesson.date)} · ${lesson.time} · ${lesson.durationMinutes} мин"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(UiKit.textHint(ctx))
            setPadding(0, 0, 0, dp(10))
        })

        val listBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        card.addView(listBox)

        val hint = TextView(ctx).apply {
            textSize = 12f
            setTextColor(UiKit.textHint(ctx))
            setPadding(0, dp(8), 0, dp(4))
        }
        card.addView(hint)

        card.addView(UiKit.secondaryButton(ctx, "➕ Добавить ученика") {
            val ids = all.map { it.id }
            val labels = all.map { s ->
                (if (s.id in chosen) "✓ " else "") +
                        "${s.fullName()} · ${UiKit.money(s.effectiveGroupPrice())}"
            }.toTypedArray()
            val checked = BooleanArray(ids.size) { ids[it] in chosen }
            AlertDialog.Builder(ctx)
                .setTitle("Кто занимается")
                .setMultiChoiceItems(labels, checked) { _, w, on ->
                    if (on) { if (ids[w] !in chosen) chosen.add(ids[w]) } else chosen.remove(ids[w])
                }
                .setPositiveButton("Готово") { _, _ -> compositionRows(ctx, listBox, hint, chosen, all) }
                .setNegativeButton("Отмена", null).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        })

        card.addView(View(ctx).apply {
            setBackgroundColor(UiKit.divider(ctx))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                .apply { topMargin = dp(14); bottomMargin = dp(10) }
        })
        card.addView(UiKit.sectionTitle(ctx, "Применить изменения к"))

        val rg = RadioGroup(ctx).apply { orientation = LinearLayout.VERTICAL }
        val rbOne = RadioButton(ctx).apply {
            id = View.generateViewId()
            text = "Только этому занятию"
            textSize = 15f
            setTextColor(UiKit.textMain(ctx))
            isChecked = true
        }
        val rbSame = RadioButton(ctx).apply {
            id = View.generateViewId()
            text = "Этому и всем будущим с таким же составом"
            textSize = 15f
            setTextColor(UiKit.textMain(ctx))
        }
        val rbSeries = RadioButton(ctx).apply {
            id = View.generateViewId()
            text = "Этому и всем будущим занятиям серии"
            textSize = 15f
            setTextColor(UiKit.textMain(ctx))
        }
        rg.addView(rbOne)
        rg.addView(rbSame)
        if (lesson.seriesId.isNotBlank()) rg.addView(rbSeries)
        card.addView(rg)

        card.addView(TextView(ctx).apply {
            text = "Прошедшие проведённые занятия не меняются. У каждого ученика списывается его личная ставка."
            textSize = 12f
            setTextColor(UiKit.textHint(ctx))
            setPadding(0, dp(8), 0, dp(6))
        })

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
        buttons.addView(UiKit.primaryButton(ctx, "Сохранить") {
            if (chosen.isEmpty()) {
                Toast.makeText(ctx, "Нужен хотя бы один ученик", Toast.LENGTH_SHORT).show()
                return@primaryButton
            }
            val scope = when (rg.checkedRadioButtonId) {
                rbSeries.id -> "SERIES"
                rbSame.id -> "SAME"
                else -> "ONE"
            }
            dialog.dismiss()
            applyComposition(lesson, chosen.toList(), scope)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(buttons)

        compositionRows(ctx, listBox, hint, chosen, all)

        dialog.setContentView(ScrollView(ctx).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun compositionRows(
        ctx: Context, box: LinearLayout, hint: TextView,
        chosen: MutableList<Long>, all: List<StudentEntity>
    ) {
        fun dp(v: Int) = UiKit.dp(ctx, v)
        val byId = all.associateBy { it.id }
        box.removeAllViews()
        chosen.forEachIndexed { index, sid ->
            val s = byId[sid]
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.roundedInt(UiKit.fieldBg(ctx), 12, ctx)
                setPadding(dp(12), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            row.addView(TextView(ctx).apply {
                text = s?.fullName() ?: "Ученик удалён"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(UiKit.textMain(ctx))
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(TextView(ctx).apply {
                text = "Заменить"
                textSize = 13f
                setTextColor(UiKit.accent(ctx))
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener { replaceCompositionMember(ctx, box, hint, chosen, all, index) }
            })
            row.addView(TextView(ctx).apply {
                text = "✕"
                textSize = 17f
                setTextColor(Color.parseColor(UiKit.RED))
                setPadding(dp(10), dp(4), dp(6), dp(4))
                setOnClickListener {
                    chosen.removeAt(index)
                    compositionRows(ctx, box, hint, chosen, all)
                }
            })
            box.addView(row)
        }
        hint.text = when {
            chosen.isEmpty() -> "Состав пуст — добавьте хотя бы одного ученика"
            chosen.size == 1 -> "Индивидуальное занятие. Добавьте второго — станет группой."
            else -> "Группа: ${chosen.size} чел. Каждый платит свою ставку."
        }
    }

    private fun replaceCompositionMember(
        ctx: Context, box: LinearLayout, hint: TextView,
        chosen: MutableList<Long>, all: List<StudentEntity>, index: Int
    ) {
        val candidates = all.filter { it.id !in chosen }
        if (candidates.isEmpty()) {
            Toast.makeText(ctx, "Нет свободных учеников для замены", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(ctx)
            .setTitle("Кого поставить вместо")
            .setItems(candidates.map { it.fullName() }.toTypedArray()) { _, w ->
                chosen[index] = candidates[w].id
                compositionRows(ctx, box, hint, chosen, all)
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun sameMembers(a: LessonEntity, b: LessonEntity): Boolean =
        a.getStudentIdList().toSet() == b.getStudentIdList().toSet()

    private fun applyComposition(lesson: LessonEntity, ids: List<Long>, scope: String) {
        lifecycleScope.launch {
            val targets = when (scope) {
                "SERIES" -> db.lessonDao().getSeriesFrom(lesson.seriesId, lesson.date)
                    .filter { it.id == lesson.id || it.status == 0 }
                "SAME" -> db.lessonDao().getRange(lesson.date, shiftDate(lesson.date, 730))
                    .filter { !it.isDeleted && (it.id == lesson.id || (it.status == 0 && sameMembers(it, lesson))) }
                else -> listOf(lesson)
            }
            if (targets.isEmpty()) return@launch

            val before = targets.map { it.copy() }
            val stamp = nowIso()
            val updated = targets.map { l ->
                val draft = l.copy(
                    studentId = ids.first(),
                    studentIds = ids.joinToString(","),
                    isGroup = ids.size > 1,
                    groupName = if (ids.size > 1) l.groupName else null,
                    groupPriceTotal = if (ids.size > 1) l.groupPriceTotal else 0.0,
                    updatedAt = stamp
                )
                draft.copy(
                    priceAtDate = if (draft.isPersonalEvent()) 0.0 else PriceManager.lessonTotal(db, draft)
                )
            }
            db.lessonDao().insertLessons(updated)
            updated.forEach { SyncQueueManager.enqueueLesson(db, it) }

            val affected = (before.flatMap { it.getStudentIdList() } + ids).distinct()
            affected.forEach { sid ->
                db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
            }
            TodayWidgetProvider.refreshAll(requireContext())
            reload()
            Toast.makeText(context,
                "Состав изменён · занятий: ${updated.size}", Toast.LENGTH_LONG).show()

            UndoHelper.snackbar(requireActivity(), "Состав изменён") {
                lifecycleScope.launch {
                    val back = before.map { it.copy(updatedAt = nowIso()) }
                    db.lessonDao().insertLessons(back)
                    back.forEach { SyncQueueManager.enqueueLesson(db, it) }
                    affected.forEach { sid ->
                        db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
                    }
                    TodayWidgetProvider.refreshAll(requireContext())
                    reload()
                }
            }
        }
    }

    // ==================== ОПЛАТА АБОНЕМЕНТА (СОЛО) ====================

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
                val copy = l.copy(id = 0, date = newDate, status = 0, seriesId = "",
                    isAutoGenerated = false, note = MissReasons.strip(l.note), updatedAt = nowIso())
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
    private val onLongClick: (LessonViewItem) -> Unit,
    private val onPayStudent: (LessonViewItem, LessonParticipant) -> Unit = { _, _ -> },
    private val onMissStudent: (LessonViewItem, LessonParticipant) -> Unit = { _, _ -> }
) : RecyclerView.Adapter<LessonsAdapterNew.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: CardView = v.findViewById(R.id.cardLesson)
        val root: LinearLayout = v.findViewById(R.id.rootLayout)
        val time: TextView = v.findViewById(R.id.tvLessonTime)
        val duration: TextView = v.findViewById(R.id.tvLessonDuration)
        val name: TextView = v.findViewById(R.id.tvStudentName)
        val status: TextView = v.findViewById(R.id.tvLessonStatus)
        val group: TextView = v.findViewById(R.id.tvGroupName)
        val students: LinearLayout = v.findViewById(R.id.studentsContainer)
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

        val many = i.isGroup || i.participants.size > 1
        val sub = buildString {
            if (i.subtitle.isNotBlank()) append(i.subtitle)
            if (many && i.priceTotal > 0) {
                if (isNotEmpty()) append(" · ")
                append("Итого: ${UiKit.money(i.priceTotal)}")
            }
            // у соло причина видна в строке ученика — не дублируем
            if (many && i.cancelReason.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append("Пропуски: ${i.cancelReason}")
            }
        }
        if (sub.isNotBlank()) {
            h.group.visibility = View.VISIBLE
            h.group.text = sub
            h.group.setTextColor(
                if (many) androidx.core.content.ContextCompat.getColor(ctx, R.color.group_accent)
                else UiKit.textHint(ctx)
            )
        } else h.group.visibility = View.GONE

        // строка с кнопкой оплаты есть у КАЖДОГО ученика, включая одиночное занятие
        LessonStudentRows.bind(
            container = h.students,
            participants = i.participants,
            showPay = i.status != 2 && i.status != 4,
            alwaysShow = true,
            showNames = many,
            onMiss = { p -> onMissStudent(i, p) },
            onPay = { p -> onPayStudent(i, p) }
        )

        val bg = when {
            movingId == i.id -> androidx.core.content.ContextCompat.getColor(ctx, R.color.status_warn_bg)
            many -> UiKit.groupBg(ctx)
            else -> UiKit.surface(ctx)
        }
        h.card.setCardBackgroundColor(bg)
        h.card.cardElevation = if (movingId == i.id) UiKit.dp(ctx, 8).toFloat() else UiKit.dp(ctx, 2).toFloat()
        h.root.setBackgroundColor(Color.TRANSPARENT)
        h.root.alpha = if (movingId != null && movingId != i.id) 0.5f else 1f

        // статус — только текстом, кнопки-плашки нет
        when (i.status) {
            1 -> {
                h.status.text = "Проведено"
                h.status.setTextColor(Color.parseColor(UiKit.GREEN))
            }
            2 -> {
                h.status.text = if (i.cancelReason.isNotBlank()) "Пропуск · без списания" else "Отменено"
                h.status.setTextColor(Color.parseColor(UiKit.RED))
            }
            3 -> {
                h.status.text = "Пропуск · списано"
                h.status.setTextColor(Color.parseColor(UiKit.ORANGE))
            }
            4 -> {
                h.status.text = "Личное событие"
                h.status.setTextColor(UiKit.textHint(ctx))
            }
            else -> {
                h.status.text = if (movingId == i.id) "Перенос..." else "Запланировано"
                h.status.setTextColor(Color.parseColor(UiKit.ORANGE))
            }
        }
        h.itemView.setOnClickListener { onClick(i) }
        h.itemView.setOnLongClickListener { onLongClick(i); true }
    }

    override fun getItemCount() = items.size
}