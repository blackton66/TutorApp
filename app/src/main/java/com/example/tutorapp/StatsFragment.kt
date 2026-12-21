package com.example.tutorapp

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.mikephil.charting.charts.BarChart
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class StatsFragment : Fragment() {

    private lateinit var db: AppDatabase
    private var tabLayout: TabLayout? = null
    private var screenLessons: LinearLayout? = null
    private var screenBalance: LinearLayout? = null
    private var screenStats: ScrollView? = null
    private var spinnerStudentFilter: Spinner? = null
    private var recyclerFinanceLessons: RecyclerView? = null
    private var tvTotalBalance: TextView? = null
    private var searchBalanceInput: EditText? = null
    private var recyclerBalanceStudents: RecyclerView? = null
    private var fabTopUp: FloatingActionButton? = null
    private var spinnerStatsPeriod: Spinner? = null
    private var tvStatsTotalIncome: TextView? = null
    private var tvStatsBreakdown: TextView? = null
    private var containerDebtors: LinearLayout? = null
    private var spinnerStatsStudentFilter: Spinner? = null
    private var barChart: BarChart? = null
    private var studentsCache: List<StudentEntity> = emptyList()

    /** живой поиск по ученикам во вкладке «Занятия» */
    private var financeQuery = ""
    private var lastFinanceQuery: String? = null

    /** живой поиск по ученикам во вкладке «Статистика» */
    private var statsQuery = ""

    /**
     * Раскрытые занятия. Живёт во фрагменте, а не в адаптере:
     * адаптер пересоздаётся после каждой оплаты, раскрытие не должно сбрасываться.
     */
    private val expandedGroups = mutableSetOf<Long>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? =
        try { inflater.inflate(R.layout.fragment_stats, container, false) }
        catch (e: Exception) { TextView(requireContext()).apply { text = "Ошибка загрузки: ${e.message}" } }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = AppDatabase.getDatabase(requireContext())
        tabLayout = view.findViewById(R.id.financeTabLayout)
        screenLessons = view.findViewById(R.id.screenFinanceLessons)
        screenBalance = view.findViewById(R.id.screenFinanceBalance)
        screenStats = view.findViewById(R.id.screenFinanceStats)
        spinnerStudentFilter = view.findViewById(R.id.spinnerStudentFilter)
        recyclerFinanceLessons = view.findViewById(R.id.recyclerFinanceLessons)
        tvTotalBalance = view.findViewById(R.id.tvTotalBalance)
        searchBalanceInput = view.findViewById(R.id.searchBalanceInput)
        recyclerBalanceStudents = view.findViewById(R.id.recyclerBalanceStudents)
        fabTopUp = view.findViewById(R.id.fabTopUpBalance)
        spinnerStatsPeriod = view.findViewById(R.id.spinnerStatsPeriod)
        tvStatsTotalIncome = view.findViewById(R.id.tvStatsTotalIncome)
        tvStatsBreakdown = view.findViewById(R.id.tvStatsBreakdown)
        containerDebtors = view.findViewById(R.id.containerDebtors)
        spinnerStatsStudentFilter = view.findViewById(R.id.spinnerStatsStudentFilter)
        barChart = view.findViewById(R.id.barChartIncome)

        recyclerFinanceLessons?.layoutManager = LinearLayoutManager(context)
        recyclerBalanceStudents?.layoutManager = LinearLayoutManager(context)

        // системные спиннеры-фильтры больше не нужны: вместо них живой поиск
        spinnerStudentFilter?.visibility = View.GONE
        spinnerStatsStudentFilter?.visibility = View.GONE
        attachFinanceSearch()
        attachStatsSearch()

        tabLayout?.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) { switchScreen(tab?.position ?: 0) }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        lifecycleScope.launch {
            BalanceCalculator.recalculateAll(db)
            setupSpinners()
            switchScreen(tabLayout?.selectedTabPosition ?: 0)
        }

        searchBalanceInput?.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { loadBalanceScreen() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        fabTopUp?.setOnClickListener { pickStudentForTopUp() }
    }

    /** Поле поиска ученика сверху списка занятий. Печатаете — список сужается. */
    private fun attachFinanceSearch() {
        val ctx = requireContext()
        val host = screenLessons ?: return
        val (row, input, _) = UiKit.fieldRow(
            ctx, android.R.drawable.ic_menu_search,
            "Поиск ученика: имя или родитель", InputType.TYPE_CLASS_TEXT
        )
        (row.layoutParams as? LinearLayout.LayoutParams)?.topMargin = UiKit.dp(ctx, 2)
        (row.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = UiKit.dp(ctx, 10)
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                financeQuery = s?.toString().orEmpty()
                loadFinanceLessons()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        host.addView(row, 0)
    }

    /** Поле поиска ученика сверху экрана статистики. */
    private fun attachStatsSearch() {
        val ctx = requireContext()
        val scroll = screenStats ?: return
        val inner = scroll.getChildAt(0) as? LinearLayout ?: return
        val (row, input, _) = UiKit.fieldRow(
            ctx, android.R.drawable.ic_menu_search,
            "Поиск ученика: имя или родитель", InputType.TYPE_CLASS_TEXT
        )
        (row.layoutParams as? LinearLayout.LayoutParams)?.topMargin = UiKit.dp(ctx, 2)
        (row.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = UiKit.dp(ctx, 10)
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                statsQuery = s?.toString().orEmpty()
                loadStatsScreen()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        inner.addView(row, 0)
    }

    override fun onResume() {
        super.onResume()
        if (::db.isInitialized) lifecycleScope.launch {
            BalanceCalculator.recalculateAll(db)
            switchScreen(tabLayout?.selectedTabPosition ?: 0)
        }
    }

    private fun nowIso(): String = SyncQueueManager.nowIso()

    private fun switchScreen(index: Int) {
        screenLessons?.visibility = if (index == 0) View.VISIBLE else View.GONE
        screenBalance?.visibility = if (index == 1) View.VISIBLE else View.GONE
        screenStats?.visibility = if (index == 2) View.VISIBLE else View.GONE
        when (index) {
            0 -> loadFinanceLessons()
            1 -> loadBalanceScreen()
            2 -> loadStatsScreen()
        }
    }

    private suspend fun setupSpinners() {
        studentsCache = db.studentDao().getAllStudents().first().filter { !it.isDeleted }
        val periods = arrayOf("За 3 месяца", "За 6 месяцев", "За год")
        spinnerStatsPeriod?.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, periods)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spinnerStatsPeriod?.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) { loadStatsScreen() }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
    }

    private fun monthsCount(): Int = when (spinnerStatsPeriod?.selectedItemPosition ?: 0) {
        1 -> 6; 2 -> 12; else -> 3
    }

    // ==================== НАЧАЛО ЗАНЯТИЯ / ДОСТУП К ОПЛАТЕ ====================

    private fun todayStr(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

    private fun lessonStartMillis(l: LessonEntity): Long = try {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("${l.date} ${l.time}")?.time ?: 0L
    } catch (e: Exception) {
        0L
    }

    /** Оплата доступна с момента начала занятия. */
    private fun lessonStarted(l: LessonEntity): Boolean =
        System.currentTimeMillis() >= lessonStartMillis(l)

    private fun payStartLabel(l: LessonEntity): String =
        if (l.date == todayStr()) "Оплата откроется в ${l.time}"
        else "Оплата откроется ${UiKit.humanDate(l.date)} в ${l.time}"

    private fun loadFinanceLessons() {
        lifecycleScope.launch {
            val lessons = db.lessonDao().getAllLessons().first()
            val students = db.studentDao().getAllStudents().first().filter { !it.isDeleted }
            studentsCache = students
            val map = students.associateBy { it.id }
            val alive = lessons.filter { l ->
                val ids = l.getStudentIdList()
                ids.isNotEmpty() && ids.any { map.containsKey(it) }
            }

            // живой поиск: занятия, где есть участник, подходящий под запрос
            val q = financeQuery.trim().lowercase()
            val filtered = if (q.isBlank()) alive else alive.filter { l ->
                l.getStudentIdList().any { sid ->
                    val s = map[sid] ?: return@any false
                    s.fullName().lowercase().contains(q) || s.parentName.lowercase().contains(q)
                }
            }
            val sorted = filtered.sortedWith(
                compareByDescending<LessonEntity> { it.date }.thenByDescending { it.time }
            )

            // участники: имя + ЛИЧНАЯ цена + оплата + личный пропуск + доступ к оплате
            val todayStr = todayStr()
            val paid = LessonPayments.paidMap(db, sorted)
            val parts = HashMap<Long, List<LessonParticipant>>()
            sorted.forEach { l ->
                val started = lessonStarted(l)
                parts[l.id] = l.getStudentIdList().mapNotNull { sid ->
                    val s = map[sid] ?: return@mapNotNull null
                    val miss = MissReasons.missOf(l.note, sid)
                    val excused = miss?.excused == true
                    val allowed = l.status != 2 && !excused && !l.isPersonalEvent()
                    LessonParticipant(
                        studentId = sid,
                        name = s.fullName(),
                        price = PriceManager.lessonPriceForStudent(db, l, sid),
                        paid = paid.containsKey(LessonPayments.key(l.id, sid)),
                        frozen = s.isFrozen(todayStr),
                        billable = MissReasons.isBillableFor(l, sid),
                        missLabel = MissReasons.labelFor(l.note, sid),
                        payAllowed = allowed,
                        payEnabled = allowed && started,
                        payHint = if (allowed && !started) payStartLabel(l) else ""
                    )
                }
            }

            // смена запроса сбрасывает раскрытие; при поиске раскрываем всё найденное
            if (q != lastFinanceQuery) {
                expandedGroups.clear()
                if (q.isNotBlank()) sorted.forEach { l -> expandedGroups.add(l.id) }
                lastFinanceQuery = q
            }

            recyclerFinanceLessons?.adapter = FinanceLessonsAdapter(sorted, map, parts, expandedGroups,
                onTogglePay = { l, p -> toggleFinancePay(l, p) },
                onMiss = { l, p -> markMissedFor(l, p) }) { showFinanceLessonMenu(it, map) }
        }
    }

    /** Кнопка у ученика: оплатить/снять оплату за ЭТО занятие. Без диалогов. */
    private fun toggleFinancePay(l: LessonEntity, p: LessonParticipant) {
        lifecycleScope.launch {
            if (l.isPersonalEvent() || l.status == 2) {
                Toast.makeText(context, "Занятие отменено — оплата не нужна", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (!p.payAllowed) {
                Toast.makeText(context,
                    "${p.name}: пропуск по уважительной причине — не списывается",
                    Toast.LENGTH_LONG).show()
                return@launch
            }
            if (!lessonStarted(l)) {
                Toast.makeText(context, payStartLabel(l), Toast.LENGTH_LONG).show()
                return@launch
            }
            val lesson = db.lessonDao().getById(l.id) ?: return@launch
            val student = db.studentDao().getStudentById(p.studentId) ?: return@launch
            val nowPaid = LessonPayments.toggle(db, lesson, student)
            TodayWidgetProvider.refreshAll(requireContext())
            Toast.makeText(context,
                if (nowPaid) "${student.fullName()}: оплачено ${UiKit.money(p.price)}"
                else "${student.fullName()}: оплата снята",
                Toast.LENGTH_SHORT).show()
            loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
            UndoHelper.snackbar(requireActivity(),
                if (nowPaid) "Оплата записана" else "Оплата снята") {
                lifecycleScope.launch {
                    LessonPayments.toggle(db, lesson, student)
                    TodayWidgetProvider.refreshAll(requireContext())
                    loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
                }
            }
        }
    }

    // ==================== ПРОПУСК КОНКРЕТНОГО УЧЕНИКА ====================

    private fun markMissedFor(l: LessonEntity, p: LessonParticipant) {
        lifecycleScope.launch {
            val lesson = db.lessonDao().getById(l.id) ?: return@launch
            if (lesson.isPersonalEvent()) {
                Toast.makeText(context, "Это личное событие", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val student = db.studentDao().getStudentById(p.studentId) ?: return@launch
            val current = MissReasons.missOf(lesson.note, student.id)
            MissReasons.show(
                context = requireContext(),
                subtitle = "${student.fullName()}\n${UiKit.humanDate(lesson.date)} · ${lesson.time}",
                chargeAmount = PriceManager.lessonPriceForStudent(db, lesson, student.id),
                currentTitle = current?.title ?: "",
                allowClear = current != null,
                onClear = { clearMissedFor(lesson, student) }
            ) { reason, comment, invert -> applyMissedFor(lesson, student, reason, comment, invert) }
        }
    }

    private fun applyMissedFor(
        lesson: LessonEntity, student: StudentEntity,
        reason: MissReasons.Reason, comment: String, invert: Boolean
    ) {
        lifecycleScope.launch {
            val before = lesson.copy()
            val excused = reason.excused xor invert
            val solo = lesson.getStudentIdList().size <= 1
            // одиночное: статус занятия отражает пропуск;
            // группа: занятие состоялось для остальных, статус не трогаем (кроме плана)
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
            TodayWidgetProvider.refreshAll(requireContext())
            val own = PriceManager.lessonPriceForStudent(db, saved, student.id)
            Toast.makeText(context,
                if (excused) "${student.fullName()}: пропуск, деньги не списаны"
                else "${student.fullName()}: пропуск, списано ${UiKit.money(own)}",
                Toast.LENGTH_LONG).show()
            loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
            UndoHelper.snackbar(requireActivity(), "Пропуск отмечен") {
                lifecycleScope.launch {
                    val back = before.copy(updatedAt = nowIso())
                    db.lessonDao().updateLesson(back)
                    SyncQueueManager.enqueueLesson(db, back)
                    BalanceCalculator.recalculate(db, student)
                    TodayWidgetProvider.refreshAll(requireContext())
                    loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
                }
            }
        }
    }

    private fun clearMissedFor(lesson: LessonEntity, student: StudentEntity) {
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
            Toast.makeText(context, "${student.fullName()}: пропуск снят", Toast.LENGTH_SHORT).show()
            loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
            UndoHelper.snackbar(requireActivity(), "Пропуск снят") {
                lifecycleScope.launch {
                    val back = before.copy(updatedAt = nowIso())
                    db.lessonDao().updateLesson(back)
                    SyncQueueManager.enqueueLesson(db, back)
                    BalanceCalculator.recalculate(db, student)
                    loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
                }
            }
        }
    }

    private fun showFinanceLessonMenu(l: LessonEntity, map: Map<Long, StudentEntity>) {
        val names = l.getStudentIdList().mapNotNull { map[it]?.fullName() }.joinToString(", ")
        val title = "${UiKit.humanDate(l.date)} · ${l.time}\n$names"
        val actions = listOf(
            "✅ Проведено" to { setLessonStatus(l, 1) },
            "↩️ Вернуть в план" to { setLessonStatus(l, 0) },
            "❌ Отменить" to { setLessonStatus(l, 2) },
            "🗑 Удалить занятие" to {
                lifecycleScope.launch {
                    val marked = l.copy(isDeleted = true, updatedAt = nowIso())
                    db.lessonDao().updateLesson(marked)
                    SyncQueueManager.enqueueLesson(db, marked)
                    l.getStudentIdList().forEach { sid ->
                        db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
                    }
                    TodayWidgetProvider.refreshAll(requireContext())
                    Toast.makeText(context, "Занятие удалено", Toast.LENGTH_SHORT).show()
                    loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
                }
            }
        )
        AlertDialog.Builder(requireContext())
            .setTitle(title)
            .setItems(actions.map { it.first }.toTypedArray()) { _, w -> actions[w].second() }
            .setNegativeButton("Закрыть", null).show()
    }

    private fun setLessonStatus(l: LessonEntity, status: Int) {
        lifecycleScope.launch {
            val price = if (status == 1 && l.priceAtDate <= 0) PriceManager.lessonPrice(db, l) else l.priceAtDate
            // возврат в план снимает и общие, и персональные причины пропуска
            val note = if (status == 0) MissReasons.strip(l.note) else MissReasons.stripLegacy(l.note)
            val saved = l.copy(status = status, priceAtDate = price, note = note, updatedAt = nowIso())
            db.lessonDao().updateLesson(saved)
            SyncQueueManager.enqueueLesson(db, saved)
            l.getStudentIdList().forEach { sid ->
                db.studentDao().getStudentById(sid)?.let { BalanceCalculator.recalculate(db, it) }
            }
            TodayWidgetProvider.refreshAll(requireContext())
            loadFinanceLessons(); loadBalanceScreen(); loadStatsScreen()
        }
    }

    private fun loadBalanceScreen() {
        lifecycleScope.launch {
            BalanceCalculator.recalculateAll(db)
            val query = searchBalanceInput?.text?.toString()?.lowercase() ?: ""
            val students = db.studentDao().getAllStudents().first()
            val filtered = students.filter {
                !it.isDeleted && !it.isArchived &&
                        (it.fullName().lowercase().contains(query) || it.parentName.lowercase().contains(query))
            }
            val balances = filtered.associate { it.id to BalanceCalculator.forStudent(db, it) }
            val total = balances.values.sumOf { it.moneyBalance }
            tvTotalBalance?.text = UiKit.money(total)
            tvTotalBalance?.setTextColor(
                Color.parseColor(if (total < 0) UiKit.RED else if (total > 0) UiKit.GREEN else UiKit.GRAY)
            )
            recyclerBalanceStudents?.adapter = BalanceStudentsAdapter(filtered, balances) { openTopUp(it) }
        }
    }

    private fun pickStudentForTopUp() {
        lifecycleScope.launch {
            val students = db.studentDao().getAllStudents().first().filter { !it.isDeleted && !it.isArchived }
            if (students.isEmpty()) {
                Toast.makeText(context, "Сначала добавьте ученика", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val ctx = requireContext()
            val dialog = android.app.Dialog(ctx)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            val card = UiKit.card(ctx)
            card.addView(UiKit.screenTitle(ctx, "Кого пополняем?"))
            students.forEach { s ->
                val b = BalanceCalculator.forStudent(db, s)
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    background = UiKit.roundedInt(UiKit.fieldBg(ctx), 14, ctx)
                    setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = UiKit.dp(ctx, 8) }
                    setOnClickListener { dialog.dismiss(); openTopUp(s) }
                }
                row.addView(UiKit.infoRow(ctx, s.fullName(), UiKit.money(b.moneyBalance),
                    if (b.moneyBalance > 0) UiKit.GREEN else if (b.moneyBalance < 0) UiKit.RED else UiKit.GRAY))
                card.addView(row)
            }
            card.addView(UiKit.secondaryButton(ctx, "Отмена") { dialog.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 14) }
            })
            dialog.setContentView(ScrollView(ctx).apply { addView(card) })
            dialog.show()
            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.92).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun openTopUp(student: StudentEntity) {
        lifecycleScope.launch {
            val balance = BalanceCalculator.forStudent(db, student)
            val packages = if (AppSettings.expiryEnabled(requireContext()))
                db.packageDao().getAllOnce() else emptyList()
            TopUpDialog.show(requireContext(), db, student, balance.debtLessons, packages) { res ->
                lifecycleScope.launch {
                    val now = nowIso()
                    val comment = buildString {
                        if (res.packageName.isNotBlank()) append("[${res.packageName}] ")
                        append(res.comment)
                    }.trim()
                    val pid = db.paymentDao().insert(
                        PaymentEntity(
                            studentId = student.id,
                            amount = res.amount,
                            lessonsCount = res.lessonsCount,
                            type = res.type,
                            date = res.date,
                            comment = comment,
                            updatedAt = now,
                            validUntil = res.validUntil
                        )
                    )
                    db.paymentDao().getById(pid)?.let { SyncQueueManager.enqueuePayment(db, it) }
                    db.studentDao().getStudentById(student.id)?.let {
                        BalanceCalculator.recalculate(db, it)
                    }
                    TodayWidgetProvider.refreshAll(requireContext())
                    Toast.makeText(requireContext(),
                        "Оплачено ${res.lessonsCount} зан. на ${UiKit.money(res.amount)}",
                        Toast.LENGTH_LONG).show()
                    loadBalanceScreen(); loadStatsScreen()
                }
            }
        }
    }

    // ==================== СТАТИСТИКА С ЖИВЫМ ПОИСКОМ ====================

    private fun loadStatsScreen() {
        lifecycleScope.launch {
            BalanceCalculator.recalculateAll(db)
            val students = db.studentDao().getAllStudents().first().filter { !it.isDeleted }
            studentsCache = students
            val nameById = students.associateBy { it.id }
            val aliveIds = students.map { it.id }.toSet()
            val allPayments = db.paymentDao().getAllPayments().first()
                .filter { !it.isDeleted && it.studentId in aliveIds }

            // живой поиск: платежи только подходящих учеников
            val q = statsQuery.trim().lowercase()
            val byStudent = if (q.isBlank()) allPayments else allPayments.filter { p ->
                val s = nameById[p.studentId] ?: return@filter false
                s.fullName().lowercase().contains(q) || s.parentName.lowercase().contains(q)
            }

            val months = monthsCount()
            val from = Calendar.getInstance().apply {
                add(Calendar.MONTH, -(months - 1)); set(Calendar.DAY_OF_MONTH, 1)
            }
            val fromStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(from.time)
            val periodPayments = byStudent.filter { it.date >= fromStr }
            tvStatsTotalIncome?.text = UiKit.money(periodPayments.sumOf { it.amount })
            val cash = periodPayments.filter { it.type == TopUpDialog.TYPE_CASH }.sumOf { it.amount }
            val transfer = periodPayments.filter { it.type != TopUpDialog.TYPE_CASH }.sumOf { it.amount }
            tvStatsBreakdown?.text = buildString {
                if (q.isNotBlank()) append("По запросу «$q»:\n")
                append("Наличные: ${UiKit.money(cash)}\nПеревод (безнал): ${UiKit.money(transfer)}\n")
                append("Оплачено занятий: ${periodPayments.sumOf { it.lessonsCount }}")
            }
            setupBarChart(periodPayments, months)
            renderDebtors(q)
        }
    }

    private suspend fun renderDebtors(query: String) {
        val container = containerDebtors ?: return
        while (container.childCount > 1) container.removeViewAt(1)
        val ctx = requireContext()
        val students = db.studentDao().getAllStudents().first()
            .filter { !it.isDeleted && !it.isArchived }
            .filter {
                query.isBlank() ||
                        it.fullName().lowercase().contains(query) ||
                        it.parentName.lowercase().contains(query)
            }
        val withBalance = students.map { it to BalanceCalculator.forStudent(db, it) }
            .filter { (_, b) -> b.moneyBalance < 0 || b.remainingLessons <= 0 }
            .sortedBy { (_, b) -> b.moneyBalance }

        if (withBalance.isEmpty()) {
            container.addView(TextView(ctx).apply {
                text = if (query.isBlank()) "Все занятия оплачены 👍" else "По запросу долгов нет 👍"
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(Color.parseColor(UiKit.GREEN))
            })
            return
        }
        withBalance.forEach { (s, b) ->
            val rem = b.remainingLessons
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedInt(
                    if (b.moneyBalance < 0) UiKit.dangerBg(ctx) else UiKit.warnBg(ctx), 14, ctx)
                setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 10), UiKit.dp(ctx, 14), UiKit.dp(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 8) }
                setOnClickListener { openTopUp(s) }
            }
            val debtValue = if (b.moneyBalance < 0) b.debtMoney else kotlin.math.abs(rem) * s.pricePerLesson
            row.addView(UiKit.infoRow(ctx, s.fullName(), UiKit.money(debtValue),
                if (b.moneyBalance < 0) UiKit.RED else UiKit.ORANGE))
            row.addView(TextView(ctx).apply {
                text = buildString {
                    if (b.moneyBalance < 0) append("Долг ${UiKit.money(b.debtMoney)}")
                    if (rem < 0) { if (isNotEmpty()) append(" · "); append("${-rem} зан.") }
                    if (b.moneyBalance >= 0 && rem <= 0) append("Абонемент закончился")
                    append(" · нажмите для пополнения")
                }
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(UiKit.textHint(ctx))
            })
            container.addView(row)
        }
    }

    private fun setupBarChart(payments: List<PaymentEntity>, months: Int) {
        val chart = barChart ?: return
        val labels = mutableListOf<String>()
        val values = mutableListOf<Float>()
        for (i in (months - 1) downTo 0) {
            val c = Calendar.getInstance().apply { add(Calendar.MONTH, -i) }
            val m = c.get(Calendar.MONTH); val y = c.get(Calendar.YEAR)
            labels.add(SimpleDateFormat("MMM", Locale("ru")).format(c.time).uppercase())
            var sum = 0f
            payments.forEach { p ->
                runCatching {
                    val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(p.date)
                    if (d != null) {
                        val pc = Calendar.getInstance().apply { time = d }
                        if (pc.get(Calendar.MONTH) == m && pc.get(Calendar.YEAR) == y) sum += p.amount.toFloat()
                    }
                }
            }
            values.add(sum)
        }
        val entries = ArrayList<BarEntry>()
        values.forEachIndexed { i, v -> entries.add(BarEntry(i.toFloat(), v)) }
        val textColor = UiKit.textMain(requireContext())
        val hintColor = UiKit.textHint(requireContext())
        val dataSet = BarDataSet(entries, "Доход").apply {
            color = UiKit.accent(requireContext())
            valueTextColor = textColor
            valueTextSize = 11f
            setDrawValues(true)
            valueFormatter = object : com.github.mikephil.charting.formatter.ValueFormatter() {
                override fun getFormattedValue(value: Float) = if (value == 0f) "" else value.toInt().toString()
            }
        }
        chart.data = BarData(dataSet).apply { barWidth = 0.55f }
        chart.description.isEnabled = false
        chart.setDrawGridBackground(false)
        chart.axisRight.isEnabled = false
        chart.legend.isEnabled = false
        chart.setScaleEnabled(false)
        chart.setExtraOffsets(8f, 14f, 8f, 8f)
        chart.setNoDataText("Нет платежей за период")
        chart.setNoDataTextColor(hintColor)
        val maxVal = values.maxOrNull() ?: 0f
        chart.axisLeft.apply {
            axisMinimum = 0f
            axisMaximum = if (maxVal <= 0f) 1000f else maxVal * 1.25f
            setDrawGridLines(true)
            gridColor = Color.argb(60, 143, 166, 188)
            this.textColor = hintColor
            setLabelCount(5, true)
            valueFormatter = object : com.github.mikephil.charting.formatter.ValueFormatter() {
                override fun getFormattedValue(value: Float) = "${value.toInt()}₽"
            }
        }
        chart.xAxis.apply {
            position = XAxis.XAxisPosition.BOTTOM
            granularity = 1f
            setDrawGridLines(false)
            this.textColor = hintColor
            valueFormatter = IndexAxisValueFormatter(labels)
            labelCount = labels.size
        }
        chart.animateY(700)
        chart.invalidate()
    }
}

// ==================== АДАПТЕРЫ ====================

/**
 * Список занятий в финансах — аккордеон для ВСЕХ занятий.
 * Свёрнуто: заголовок, дата, СТАТУС ТЕКСТОМ, сумма и краткая сводка.
 * Тап раскрывает строки учеников с кнопками оплаты.
 * Тап по строке статуса или долгий тап по карточке — меню статусов.
 * Долгий тап по строке ученика — причина пропуска лично ему.
 */
class FinanceLessonsAdapter(
    private val lessons: List<LessonEntity>,
    private val studentMap: Map<Long, StudentEntity>,
    private val participantsMap: Map<Long, List<LessonParticipant>> = emptyMap(),
    /** общее состояние раскрытия — принадлежит фрагменту */
    private val expandedIds: MutableSet<Long> = mutableSetOf(),
    private val onTogglePay: (LessonEntity, LessonParticipant) -> Unit = { _, _ -> },
    private val onMiss: (LessonEntity, LessonParticipant) -> Unit = { _, _ -> },
    private val onClick: (LessonEntity) -> Unit
) : RecyclerView.Adapter<FinanceLessonsAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val header: LinearLayout = view.findViewById(R.id.financeHeaderRow)
        val badge: TextView = view.findViewById(R.id.tvLessonBadge)
        val name: TextView = view.findViewById(R.id.tvStudentNameFinance)
        val time: TextView = view.findViewById(R.id.tvLessonTimeFinance)
        val amount: TextView = view.findViewById(R.id.tvLessonAmount)
        val chevron: TextView = view.findViewById(R.id.tvFinanceChevron)
        val groupHint: TextView = view.findViewById(R.id.tvFinanceGroupHint)
        val students: LinearLayout = view.findViewById(R.id.financeStudentsContainer)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(p.context).inflate(R.layout.item_finance_lesson, p, false))

    override fun onBindViewHolder(h: ViewHolder, pos: Int) {
        val l = lessons[pos]
        val ctx = h.itemView.context
        val participants = l.getStudentIdList().mapNotNull { studentMap[it] }
        val parts = participantsMap[l.id].orEmpty()
        val many = l.isGroup || parts.size > 1
        val collapsible = parts.isNotEmpty()
        val expanded = collapsible && l.id in expandedIds

        h.name.text = when {
            l.isPersonalEvent() -> "🔒 Личное событие"
            participants.isEmpty() -> "—"
            many -> l.groupName?.takeIf { it.isNotBlank() } ?: "Группа (${parts.size})"
            else -> participants.first().fullName()
        }

        h.time.text = "${UiKit.humanDate(l.date)} · ${l.time} · ${l.durationMinutes} мин"

        val price = if (l.priceAtDate > 0) l.priceAtDate
        else if (many) participants.sumOf { it.effectiveGroupPrice() }
        else participants.firstOrNull()?.pricePerLesson ?: 0.0
        h.amount.text = UiKit.money(price)

        // СТАТУС — цветной строкой, кнопки-плашки больше нет
        val paidCount = parts.count { it.paid }
        val statusText: String
        val statusColor: String
        when (l.status) {
            1 -> { statusText = "Проведено"; statusColor = UiKit.GREEN }
            2 -> { statusText = "Отменено · не списывается"; statusColor = UiKit.RED }
            3 -> { statusText = "Пропуск · списано"; statusColor = UiKit.ORANGE }
            4 -> { statusText = "Личное событие"; statusColor = UiKit.GRAY }
            else -> { statusText = "Запланировано"; statusColor = UiKit.ORANGE }
        }
        h.badge.visibility = View.VISIBLE
        h.badge.text = buildString {
            append(statusText)
            if (parts.isNotEmpty() && l.status != 2 && l.status != 4) {
                append(" · оплачено $paidCount/${parts.size}")
            }
        }
        h.badge.setTextColor(Color.parseColor(statusColor))
        h.badge.setOnClickListener { onClick(l) }

        h.chevron.visibility = if (collapsible) View.VISIBLE else View.GONE
        h.chevron.text = if (expanded) "▲" else "▼"
        h.chevron.setTextColor(UiKit.textHint(ctx))

        // сводка свёрнутого занятия
        if (collapsible && !expanded) {
            val unpaid = parts.filter { !it.paid && it.payAllowed }
            val left = unpaid.sumOf { it.price }
            val missed = parts.count { it.missLabel.isNotBlank() }
            h.groupHint.visibility = View.VISIBLE
            h.groupHint.text = buildString {
                if (many) append("👥 ${parts.size} ${peopleWord(parts.size)} · ")
                if (l.status == 2) append("не списывается")
                else if (unpaid.isEmpty()) append("всё оплачено")
                else append("к оплате ${UiKit.money(left)}")
                if (missed > 0) append(" · пропусков: $missed")
            }
            h.groupHint.setTextColor(
                if (l.status != 2 && unpaid.isEmpty()) Color.parseColor(UiKit.GREEN)
                else UiKit.textHint(ctx)
            )
        } else h.groupHint.visibility = View.GONE

        // строки участников: у свёрнутого занятия не инфлейтим вообще
        LessonStudentRows.bind(
            container = h.students,
            participants = if (!collapsible || expanded) parts else emptyList(),
            showPay = l.status != 2 && !l.isPersonalEvent(),
            alwaysShow = true,
            showNames = many,
            onMiss = { p -> onMiss(l, p) },
            onPay = { p -> onTogglePay(l, p) }
        )

        val toggle = {
            val now = h.bindingAdapterPosition
            if (collapsible) {
                if (now != RecyclerView.NO_POSITION) {
                    if (!expandedIds.add(l.id)) expandedIds.remove(l.id)
                    notifyItemChanged(now)
                }
            } else onClick(l)
        }
        h.itemView.setOnClickListener { toggle() }
        h.header.setOnClickListener { toggle() }
        h.chevron.setOnClickListener { toggle() }
        h.itemView.setOnLongClickListener { onClick(l); true }
    }

    private fun peopleWord(n: Int): String {
        val d = n % 10
        val h = n % 100
        return when {
            d == 1 && h != 11 -> "ученик"
            d in 2..4 && (h < 12 || h > 14) -> "ученика"
            else -> "учеников"
        }
    }

    override fun getItemCount() = lessons.size
}

class BalanceStudentsAdapter(
    private val students: List<StudentEntity>,
    private val balances: Map<Long, BalanceCalculator.Balance>,
    private val onClick: (StudentEntity) -> Unit
) : RecyclerView.Adapter<BalanceStudentsAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.studentName)
        val remaining: TextView = view.findViewById(R.id.studentRemaining)
        val balanceBadge: TextView = view.findViewById(R.id.studentBalanceBadge)
        val menuBtn: ImageView = view.findViewById(R.id.btnStudentMenu)
        val root: View = view
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(p.context).inflate(R.layout.item_student, p, false))

    override fun onBindViewHolder(h: ViewHolder, pos: Int) {
        val s = students[pos]
        val b = balances[s.id]
        val rem = b?.remainingLessons ?: s.remainingLessons()
        val money = b?.moneyBalance ?: 0.0
        h.name.text = s.fullName()
        h.remaining.text = buildString {
            append(if (rem >= 0) "Остаток: $rem зан." else "Долг: ${-rem} зан.")
            if (money < 0) append(" · ${UiKit.money(money)}")
        }
        h.balanceBadge.text = UiKit.money(kotlin.math.abs(money))
        when {
            money > 0 -> { h.balanceBadge.setBackgroundResource(R.drawable.bg_balance_green); h.balanceBadge.setTextColor(Color.WHITE) }
            money < 0 -> { h.balanceBadge.setBackgroundResource(R.drawable.bg_balance_red); h.balanceBadge.setTextColor(Color.WHITE) }
            else -> { h.balanceBadge.setBackgroundResource(R.drawable.bg_balance_gray); h.balanceBadge.setTextColor(Color.DKGRAY) }
        }
        h.menuBtn.visibility = View.GONE
        h.root.setOnClickListener { onClick(s) }
    }

    override fun getItemCount() = students.size
}