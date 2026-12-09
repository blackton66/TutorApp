package com.example.tutorapp

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class StudentsFragment : Fragment() {

    private lateinit var db: AppDatabase
    private lateinit var tabLayout: TabLayout
    private lateinit var searchInput: EditText
    private lateinit var studentsList: RecyclerView
    private lateinit var fabAdd: FloatingActionButton
    private var isArchiveMode = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? =
        inflater.inflate(R.layout.fragment_students, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = AppDatabase.getDatabase(requireContext())
        tabLayout = view.findViewById(R.id.studentTabLayout)
        searchInput = view.findViewById(R.id.searchInput)
        studentsList = view.findViewById(R.id.studentsList)
        fabAdd = view.findViewById(R.id.fabAdd)

        studentsList.layoutManager = LinearLayoutManager(context)

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                isArchiveMode = (tab?.position == 1); loadStudents()
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) { loadStudents() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        lifecycleScope.launch {
            PackageManager.ensureDefaults(db)
            BalanceCalculator.unfreezeExpired(db)
            BalanceCalculator.recalculateAll(db)
            PriceManager.repairFromCards(db)
            ConflictResolver.autoResolveServiceOnly(db)
            reconcileDeletions()
            loadStudents()
        }
        fabAdd.setOnClickListener { openStudentEditor(null) }
        parentFragmentManager.setFragmentResultListener(
            LessonEditorDialog.TAG, viewLifecycleOwner
        ) { _, _ -> loadStudents() }
    }

    override fun onResume() {
        super.onResume()
        if (::db.isInitialized) lifecycleScope.launch {
            BalanceCalculator.unfreezeExpired(db)
            BalanceCalculator.recalculateAll(db)
            ConflictResolver.autoResolveServiceOnly(db)
            reconcileDeletions()
            loadStudents()
        }
    }

    /** ПК удаляет ученика мягко (is_deleted). Телефон такие строки не забирает — сверяем сами. */
    private suspend fun reconcileDeletions() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val c = java.net.URL(
                "${com.example.tutorapp.bank.BankNet.URL}/rest/v1/students?select=id,is_deleted,updated_at&limit=1000"
            ).openConnection() as java.net.HttpURLConnection
            c.requestMethod = "GET"
            c.connectTimeout = 6000
            c.readTimeout = 10000
            c.setRequestProperty("apikey", com.example.tutorapp.bank.BankNet.KEY)
            c.setRequestProperty("Authorization", "Bearer ${com.example.tutorapp.bank.BankNet.KEY}")
            val arr = org.json.JSONArray(c.inputStream.bufferedReader().readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (!o.optBoolean("is_deleted")) continue
                val id = o.optLong("id")
                val local = db.studentDao().getStudentById(id) ?: continue
                if (local.isDeleted) continue
                val cloudAt = o.optString("updated_at")
                // локальная версия свежее облачной — это конфликт, а не удаление
                if (cloudAt.isNotBlank() && local.updatedAt.isNotBlank() && local.updatedAt > cloudAt) continue
                db.studentDao().updateStudent(local.copy(isDeleted = true, updatedAt = cloudAt.ifBlank { nowIso() }))
            }
        }
        Unit
    }

    private fun nowIso(): String = SyncQueueManager.nowIso()
    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun openEditorById(lessonId: Long) {
        LessonEditorDialog.newInstance(lessonId).show(parentFragmentManager, LessonEditorDialog.TAG)
    }

    private fun loadStudents() {
        lifecycleScope.launch {
            val all = db.studentDao().getAllStudents().first()
            val query = searchInput.text.toString().lowercase()
            val filtered = all.filter { s ->
                !s.isDeleted &&
                        (s.fullName().lowercase().contains(query) ||
                                s.parentName.lowercase().contains(query) || s.phone.contains(query)) &&
                        (if (isArchiveMode) s.isArchived else !s.isArchived)
            }
            val balances = filtered.associate { it.id to BalanceCalculator.forStudent(db, it) }
            val expiryMap = mutableMapOf<Long, String>()
            if (AppSettings.expiryEnabled(requireContext())) {
                db.paymentDao().getWithExpiry().forEach { p ->
                    val cur = expiryMap[p.studentId]
                    if (cur == null || p.validUntil < cur) expiryMap[p.studentId] = p.validUntil
                }
            }
            studentsList.adapter = StudentsAdapterNew(
                filtered, balances, expiryMap, today(),
                onMenuClick = { student, anchor -> showStudentMenu(student, anchor) },
                onLongClick = { student, anchor -> showStudentMenu(student, anchor) }
            )
        }
    }

    private fun openStudentEditor(existing: StudentEntity?) {
        StudentEditDialog.show(requireContext(), existing) { result ->
            lifecycleScope.launch {
                val toSave = result.copy(
                    updatedAt = nowIso(),
                    createdAt = existing?.createdAt?.ifBlank { today() } ?: today()
                )
                if (existing == null) {
                    val newId = db.studentDao().insert(toSave)
                    db.studentDao().getStudentById(newId)?.let {
                        PriceManager.ensureHistory(db, it)
                        SyncQueueManager.enqueueStudent(db, it)
                    }
                    Toast.makeText(context, "Ученик добавлен!", Toast.LENGTH_SHORT).show()
                } else {
                    db.studentDao().updateStudent(toSave)
                    PriceManager.syncRatesFromCard(db, toSave, "телефон")
                    SyncQueueManager.enqueueStudent(db, toSave)
                    Toast.makeText(context, "Изменения сохранены", Toast.LENGTH_SHORT).show()
                }
                loadStudents(); triggerSync()
            }
        }
    }

    // ==================== ПОПОЛНЕНИЕ ====================
    private fun openTopUp(student: StudentEntity) {
        lifecycleScope.launch {
            val balance = BalanceCalculator.forStudent(db, student)
            val packages = if (AppSettings.expiryEnabled(requireContext()))
                db.packageDao().getAllOnce() else emptyList()

            TopUpDialog.show(requireContext(), db, student, balance.debtLessons, packages) { res ->
                lifecycleScope.launch {
                    val comment = buildString {
                        if (res.packageName.isNotBlank()) append("[${res.packageName}] ")
                        append(res.comment)
                    }.trim()
                    val pid = db.paymentDao().insert(
                        PaymentEntity(
                            studentId = student.id, amount = res.amount,
                            lessonsCount = res.lessonsCount, type = res.type,
                            date = res.date, comment = comment, updatedAt = nowIso(),
                            validUntil = res.validUntil
                        )
                    )
                    db.paymentDao().getById(pid)?.let { SyncQueueManager.enqueuePayment(db, it) }
                    db.studentDao().getStudentById(student.id)?.let { BalanceCalculator.recalculate(db, it) }
                    TodayWidgetProvider.refreshAll(requireContext())
                    val msg = buildString {
                        append("Оплачено ${res.lessonsCount} зан. на ${UiKit.money(res.amount)}")
                        if (res.validUntil.isNotBlank()) append("\nДействует до ${UiKit.humanDate(res.validUntil)}")
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    loadStudents(); triggerSync()
                    UndoHelper.snackbar(requireActivity(), "Платёж добавлен") {
                        lifecycleScope.launch {
                            db.paymentDao().getById(pid)?.let {
                                val marked = it.copy(isDeleted = true, updatedAt = nowIso())
                                db.paymentDao().update(marked)
                                SyncQueueManager.enqueuePayment(db, marked)
                            }
                            BalanceCalculator.recalculateAll(db)
                            loadStudents(); triggerSync()
                        }
                    }
                }
            }
        }
    }

    // ==================== ВОЗВРАТ / КОРРЕКТИРОВКА ====================
    private fun refundPayment(student: StudentEntity, payment: PaymentEntity) {
        lifecycleScope.launch {
            val refunds = db.paymentDao().getRefundsOf(payment.id)
            val refundedLessons = refunds.sumOf { -it.lessonsCount }
            val refundedAmount = refunds.sumOf { -it.amount }

            RefundDialog.showRefund(requireContext(), payment, refundedLessons, refundedAmount) { res ->
                lifecycleScope.launch {
                    val rid = db.paymentDao().insert(
                        PaymentEntity(
                            studentId = student.id,
                            amount = -res.amount,
                            lessonsCount = -res.lessonsCount,
                            type = res.type,
                            date = today(),
                            kind = "REFUND",
                            refundOfId = payment.id,
                            reason = res.reason,
                            comment = "Возврат по платежу от ${UiKit.humanDate(payment.date)}",
                            updatedAt = nowIso()
                        )
                    )
                    db.paymentDao().getById(rid)?.let { SyncQueueManager.enqueuePayment(db, it) }
                    db.studentDao().getStudentById(student.id)?.let { BalanceCalculator.recalculate(db, it) }
                    TodayWidgetProvider.refreshAll(requireContext())
                    Toast.makeText(context,
                        "Возврат: ${UiKit.money(res.amount)} · ${res.lessonsCount} зан.",
                        Toast.LENGTH_LONG).show()
                    loadStudents(); triggerSync()
                    UndoHelper.snackbar(requireActivity(), "Возврат записан") {
                        lifecycleScope.launch {
                            db.paymentDao().getById(rid)?.let {
                                val marked = it.copy(isDeleted = true, updatedAt = nowIso())
                                db.paymentDao().update(marked)
                                SyncQueueManager.enqueuePayment(db, marked)
                            }
                            BalanceCalculator.recalculateAll(db)
                            loadStudents(); triggerSync()
                        }
                    }
                }
            }
        }
    }

    private fun adjustBalance(student: StudentEntity) {
        RefundDialog.showAdjustment(requireContext(), student) { delta, reason ->
            lifecycleScope.launch {
                val aid = db.paymentDao().insert(
                    PaymentEntity(
                        studentId = student.id, amount = 0.0, lessonsCount = delta,
                        type = TopUpDialog.TYPE_CASH, date = today(),
                        kind = "ADJUSTMENT", reason = reason,
                        comment = "Корректировка баланса", updatedAt = nowIso()
                    )
                )
                db.paymentDao().getById(aid)?.let { SyncQueueManager.enqueuePayment(db, it) }
                db.studentDao().getStudentById(student.id)?.let { BalanceCalculator.recalculate(db, it) }
                TodayWidgetProvider.refreshAll(requireContext())
                Toast.makeText(context,
                    if (delta > 0) "Начислено $delta зан." else "Списано ${-delta} зан.",
                    Toast.LENGTH_LONG).show()
                loadStudents(); triggerSync()
                UndoHelper.snackbar(requireActivity(), "Корректировка применена") {
                    lifecycleScope.launch {
                        db.paymentDao().getById(aid)?.let {
                            val marked = it.copy(isDeleted = true, updatedAt = nowIso())
                            db.paymentDao().update(marked)
                            SyncQueueManager.enqueuePayment(db, marked)
                        }
                        BalanceCalculator.recalculateAll(db)
                        loadStudents(); triggerSync()
                    }
                }
            }
        }
    }

    private fun extendSubscription(student: StudentEntity) {
        lifecycleScope.launch {
            val active = db.paymentDao().getWithExpiry().filter { it.studentId == student.id }
            if (active.isEmpty()) {
                Toast.makeText(context, "Нет абонементов с ограниченным сроком", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val items = active.map { p ->
                StudentMenuPopup.Item(
                    "${UiKit.humanDate(p.date)} · ${p.lessonsCount} зан. · до ${UiKit.humanDate(p.validUntil)}",
                    android.R.drawable.ic_menu_my_calendar
                ) { extendDaysDialog(student, p) }
            }
            StudentMenuPopup.show(requireContext(), studentsList,
                "Продлить абонемент\n${student.fullName()}", items)
        }
    }

    private fun extendDaysDialog(student: StudentEntity, payment: PaymentEntity) {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText("14")
            setTextColor(UiKit.textMain(ctx))
        }
        val pad = UiKit.dp(ctx, 24)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(ctx).apply {
                text = "Текущий срок: до ${UiKit.humanDate(payment.validUntil)}\nНа сколько дней продлить?"
                setTextColor(UiKit.textHint(ctx))
                setPadding(0, 0, 0, UiKit.dp(ctx, 8))
            })
            addView(input)
        }
        AlertDialog.Builder(ctx).setTitle("Продление абонемента").setView(box)
            .setPositiveButton("Продлить") { _, _ ->
                val days = input.text.toString().toIntOrNull() ?: 0
                if (days <= 0) {
                    Toast.makeText(ctx, "Введите число больше нуля", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                lifecycleScope.launch {
                    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val cal = Calendar.getInstance().apply {
                        time = fmt.parse(payment.validUntil) ?: Date()
                        add(Calendar.DAY_OF_YEAR, days)
                    }
                    val newUntil = fmt.format(cal.time)
                    db.paymentDao().setValidUntil(payment.id, newUntil, nowIso())
                    db.paymentDao().setExpiredLessons(payment.id, 0)
                    db.paymentDao().getById(payment.id)?.let { SyncQueueManager.enqueuePayment(db, it) }
                    Toast.makeText(ctx, "Продлено до ${UiKit.humanDate(newUntil)}", Toast.LENGTH_LONG).show()
                    loadStudents(); triggerSync()
                }
            }
            .setNegativeButton("Отмена", null).show()
    }

    // ==================== ИСТОРИЯ ОПЛАТ (денежная разбивка) ====================
    private fun showPaymentHistory(student: StudentEntity) {
        lifecycleScope.launch {
            val balance = BalanceCalculator.recalculate(db, student)
            val payments = db.paymentDao().getPaymentsByStudentOnce(student.id)
            val ctx = requireContext()

            val dialog = android.app.Dialog(ctx)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

            val card = UiKit.card(ctx)
            card.addView(UiKit.screenTitle(ctx, "История оплат"))
            card.addView(TextView(ctx).apply {
                text = student.fullName(); gravity = android.view.Gravity.CENTER
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(UiKit.textHint(ctx))
                setPadding(0, 0, 0, UiKit.dp(ctx, 12))
            })

            val summary = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.roundedInt(UiKit.fieldBg(ctx), 16, ctx)
                setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12))
            }
            val soloToday = PriceManager.soloPrice(db, student, today())
            val groupToday = PriceManager.groupPrice(db, student, today())
            summary.addView(UiKit.infoRow(ctx, "Ставка соло", UiKit.money(soloToday)))
            summary.addView(UiKit.infoRow(ctx, "Ставка в группе", UiKit.money(groupToday)))
            summary.addView(UiKit.infoRow(ctx, "Внесено денег", UiKit.money(balance.moneyPaid), UiKit.GREEN))
            val refunds = payments.filter { it.isRefund() }.sumOf { -it.amount }
            if (refunds > 0) summary.addView(UiKit.infoRow(ctx, "Возвращено", UiKit.money(refunds), UiKit.ORANGE))
            summary.addView(UiKit.infoRow(ctx, "Проведено занятий", "${balance.conductedLessons}"))
            summary.addView(UiKit.infoRow(ctx, "Стоимость проведённых", UiKit.money(balance.moneyEarned)))
            summary.addView(UiKit.infoRow(ctx, "Оплачено занятий (урочно)", "${balance.paidLessons}"))
            if (balance.expiredLessons > 0)
                summary.addView(UiKit.infoRow(ctx, "Сгорело", "${balance.expiredLessons} зан.", UiKit.GRAY))
            summary.addView(UiKit.infoRow(ctx, "Остаток занятий", "${balance.remainingLessons}"))
            val mb = balance.moneyBalance
            summary.addView(UiKit.infoRow(ctx,
                if (mb < 0) "🔴 Задолженность" else "Баланс денег",
                UiKit.money(kotlin.math.abs(mb)),
                if (mb > 0) UiKit.GREEN else if (mb < 0) UiKit.RED else UiKit.GRAY))
            if (student.isFrozen(today()))
                summary.addView(UiKit.infoRow(ctx, "❄️ Заморожен до", UiKit.humanDate(student.frozenUntil)))
            card.addView(summary)

            val actions = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 12) }
            }
            actions.addView(UiKit.primaryButton(ctx, "➕ Пополнить") {
                dialog.dismiss(); openTopUp(student)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = UiKit.dp(ctx, 8) }
            })
            actions.addView(UiKit.secondaryButton(ctx, "⚖️ Корректировка") {
                dialog.dismiss(); adjustBalance(student)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(actions)

            if (payments.isEmpty()) {
                card.addView(TextView(ctx).apply {
                    text = "Платежей пока нет"; gravity = android.view.Gravity.CENTER
                    setTextColor(UiKit.textHint(ctx))
                    setPadding(0, UiKit.dp(ctx, 18), 0, UiKit.dp(ctx, 10))
                })
            } else {
                card.addView(UiKit.sectionTitle(ctx, "Операции"))
                payments.forEach { p ->
                    val isRefund = p.isRefund()
                    val isAdj = p.isAdjustment()
                    val bgColor = when {
                        isRefund -> UiKit.dangerBg(ctx)
                        isAdj -> UiKit.warnBg(ctx)
                        else -> UiKit.fieldBg(ctx)
                    }
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        background = UiKit.roundedInt(bgColor, 14, ctx)
                        setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 10), UiKit.dp(ctx, 14), UiKit.dp(ctx, 10))
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = UiKit.dp(ctx, 8) }
                        setOnClickListener { paymentMenu(student, p, dialog) }
                    }
                    val label = when {
                        isRefund -> "↩️ Возврат · ${UiKit.humanDate(p.date)}"
                        isAdj -> "⚖️ Корректировка · ${UiKit.humanDate(p.date)}"
                        else -> UiKit.humanDate(p.date)
                    }
                    val valueStr = when {
                        isAdj -> "${if (p.lessonsCount > 0) "+" else ""}${p.lessonsCount} зан."
                        else -> UiKit.money(p.amount)
                    }
                    val valueColor = when {
                        isRefund -> UiKit.RED
                        isAdj -> UiKit.ORANGE
                        else -> UiKit.GREEN
                    }
                    row.addView(UiKit.infoRow(ctx, label, valueStr, valueColor))
                    if (!isAdj) {
                        row.addView(UiKit.infoRow(ctx,
                            "${TopUpDialog.typeLabel(p.type)} · ${p.lessonsCount} зан.", ""))
                    }
                    if (p.validUntil.isNotBlank()) {
                        val expired = p.isExpired(today())
                        row.addView(UiKit.infoRow(ctx,
                            if (expired) "⌛ Истёк" else "📅 Действует до",
                            UiKit.humanDate(p.validUntil),
                            if (expired) UiKit.GRAY else UiKit.ACCENT))
                    }
                    if (p.expiredLessons > 0) {
                        row.addView(UiKit.infoRow(ctx, "Сгорело", "${p.expiredLessons} зан.", UiKit.GRAY))
                    }
                    val note = p.reason.ifBlank { p.comment }
                    if (note.isNotBlank()) {
                        row.addView(TextView(ctx).apply {
                            text = note
                            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
                            setTextColor(UiKit.textHint(ctx))
                        })
                    }
                    card.addView(row)
                }
                card.addView(TextView(ctx).apply {
                    text = "Нажмите на операцию — возврат, продление или удаление"
                    gravity = android.view.Gravity.CENTER
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(UiKit.textHint(ctx))
                    setPadding(0, UiKit.dp(ctx, 10), 0, 0)
                })
            }

            card.addView(UiKit.primaryButton(ctx, "📨 Отчёт в мессенджеры") {
                dialog.dismiss(); previewAndSendReport(student)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 14) }
            })
            card.addView(UiKit.secondaryButton(ctx, "Закрыть") { dialog.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = UiKit.dp(ctx, 8) }
            })

            dialog.setContentView(ScrollView(ctx).apply { addView(card) })
            dialog.show()
            dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun paymentMenu(student: StudentEntity, p: PaymentEntity, parentDialog: android.app.Dialog) {
        val ctx = requireContext()
        val items = mutableListOf<StudentMenuPopup.Item>()

        if (!p.isRefund() && !p.isAdjustment()) {
            items.add(StudentMenuPopup.Item("↩️ Вернуть средства", android.R.drawable.ic_menu_revert) {
                parentDialog.dismiss(); refundPayment(student, p)
            })
            if (p.validUntil.isNotBlank()) {
                items.add(StudentMenuPopup.Item("📅 Продлить срок", android.R.drawable.ic_menu_my_calendar) {
                    parentDialog.dismiss(); extendDaysDialog(student, p)
                })
                items.add(StudentMenuPopup.Item("∞ Сделать бессрочным", android.R.drawable.ic_menu_recent_history) {
                    lifecycleScope.launch {
                        db.paymentDao().setValidUntil(p.id, "", nowIso())
                        db.paymentDao().setExpiredLessons(p.id, 0)
                        db.paymentDao().getById(p.id)?.let { SyncQueueManager.enqueuePayment(db, it) }
                        Toast.makeText(ctx, "Абонемент стал бессрочным", Toast.LENGTH_SHORT).show()
                        parentDialog.dismiss(); loadStudents()
                    }
                })
            } else if (AppSettings.expiryEnabled(ctx)) {
                items.add(StudentMenuPopup.Item("📅 Задать срок", android.R.drawable.ic_menu_my_calendar) {
                    parentDialog.dismiss()
                    val days = AppSettings.defaultValidityDays(ctx)
                    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    val cal = Calendar.getInstance().apply {
                        time = fmt.parse(p.date) ?: Date()
                        add(Calendar.DAY_OF_YEAR, if (days > 0) days else 30)
                    }
                    lifecycleScope.launch {
                        db.paymentDao().setValidUntil(p.id, fmt.format(cal.time), nowIso())
                        db.paymentDao().getById(p.id)?.let { SyncQueueManager.enqueuePayment(db, it) }
                        Toast.makeText(ctx, "Срок до ${UiKit.humanDate(fmt.format(cal.time))}", Toast.LENGTH_SHORT).show()
                        loadStudents()
                    }
                })
            }
        }

        items.add(StudentMenuPopup.Item("🗑 Удалить запись", android.R.drawable.ic_menu_delete, danger = true) {
            parentDialog.dismiss()
            UndoManager.deletePayment(requireActivity(), db, p) { loadStudents() }
        })

        val title = buildString {
            append(if (p.isRefund()) "Возврат" else if (p.isAdjustment()) "Корректировка" else "Платёж")
            append(" · ${UiKit.humanDate(p.date)}\n")
            append("${UiKit.money(p.amount)} · ${p.lessonsCount} зан.")
            if (p.validUntil.isNotBlank()) append("\nДо ${UiKit.humanDate(p.validUntil)}")
        }
        StudentMenuPopup.show(ctx, studentsList, title, items)
    }

    // ==================== МЕССЕНДЖЕРЫ ====================
    private fun messengerMenu(student: StudentEntity) {
        val ctx = requireContext()
        val items = mutableListOf<StudentMenuPopup.Item>()
        val tgParent = student.parentTelegramChatId.isNotBlank()
        val tgStudent = student.studentTelegramChatId.isNotBlank()
        val maxParent = student.parentMaxChatId.isNotBlank()
        val maxStudent = student.studentMaxChatId.isNotBlank()

        items.add(StudentMenuPopup.Item(
            if (tgParent) "✈️ TG родителя — привязан" else "✈️ Telegram родителя",
            android.R.drawable.ic_menu_send, enabled = TelegramNotifier.isEnabled(ctx)
        ) { linkDialog(student, "tg", "parent") })
        items.add(StudentMenuPopup.Item(
            if (tgStudent) "✈️ TG ученика — привязан" else "✈️ Telegram ученика",
            android.R.drawable.ic_menu_send, enabled = TelegramNotifier.isEnabled(ctx)
        ) { linkDialog(student, "tg", "student") })
        items.add(StudentMenuPopup.Item(
            if (maxParent) "🅼 MAX родителя — привязан" else "🅼 MAX родителя",
            android.R.drawable.ic_menu_share, enabled = MaxNotifier.isEnabled(ctx)
        ) { linkDialog(student, "max", "parent") })
        items.add(StudentMenuPopup.Item(
            if (maxStudent) "🅼 MAX ученика — привязан" else "🅼 MAX ученика",
            android.R.drawable.ic_menu_share, enabled = MaxNotifier.isEnabled(ctx)
        ) { linkDialog(student, "max", "student") })

        if (student.hasAnyMessenger()) {
            items.add(StudentMenuPopup.Item("Отвязать все", android.R.drawable.ic_menu_close_clear_cancel, danger = true) {
                confirmAction("Отвязать все мессенджеры?", student.fullName(), "Отвязать всё") {
                    lifecycleScope.launch {
                        val fresh = db.studentDao().getStudentById(student.id) ?: student
                        val updated = fresh.copy(
                            parentTelegramChatId = "", studentTelegramChatId = "",
                            parentMaxChatId = "", studentMaxChatId = "", updatedAt = nowIso())
                        db.studentDao().updateStudent(updated)
                        SyncQueueManager.enqueueStudent(db, updated)
                        triggerSync(); loadStudents()
                        Toast.makeText(context, "Все привязки удалены", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        }
        val status = buildString {
            append(student.fullName()).append("\n\nПривязано:")
            append("\n✈️ TG родитель: ").append(if (tgParent) "да" else "нет")
            append("\n✈️ TG ученик: ").append(if (tgStudent) "да" else "нет")
            append("\n🅼 MAX родитель: ").append(if (maxParent) "да" else "нет")
            append("\n🅼 MAX ученик: ").append(if (maxStudent) "да" else "нет")
        }
        StudentMenuPopup.show(ctx, studentsList, status, items)
    }

    private fun linkDialog(student: StudentEntity, channel: String, role: String) {
        val ctx = requireContext()
        val chName = if (channel == "tg") "Telegram" else "MAX"
        val roleName = if (role == "parent") "родителя" else "ученика"
        val prefix = if (role == "parent") "P-" else "S-"
        val store = LinkCodeStore(ctx)
        val code = store.activeCodeFor(student.id) ?: store.generate(student.id)
        val fullCode = prefix + code

        val options = mutableListOf<StudentMenuPopup.Item>()
        options.add(StudentMenuPopup.Item("Скопировать код $fullCode", android.R.drawable.ic_menu_set_as) {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("link code", fullCode))
            AlertDialog.Builder(ctx).setTitle("Код привязки")
                .setMessage("Отправьте ${if (role == "parent") "родителю" else "ученику"}:\n\n" +
                        "1. Открыть бота в $chName, нажать «Начать»\n2. Отправить: /link $fullCode\n\nКод действует 24 часа.")
                .setPositiveButton("Понятно", null).show()
        })
        options.add(StudentMenuPopup.Item("Определить автоматически", android.R.drawable.ic_menu_search) {
            lifecycleScope.launch {
                val result = if (channel == "tg") TelegramNotifier.detectChatId(TelegramNotifier.getToken(ctx))
                else MaxNotifier.detectChatId(MaxNotifier.getToken(ctx))
                result.onSuccess { newId ->
                    AlertDialog.Builder(ctx).setTitle("Найден контакт")
                        .setMessage("ID: $newId\n\nПривязать как $roleName для «${student.fullName()}»?")
                        .setPositiveButton("Привязать") { _, _ ->
                            lifecycleScope.launch {
                                applyLink(student, channel, role, newId)
                                MessengerDispatcher.sendWelcome(ctx, channel, newId, student.fullName(),
                                    if (role == "parent") "родитель" else "ученик")
                                Toast.makeText(ctx, "✅ Привязано", Toast.LENGTH_LONG).show()
                                loadStudents()
                            }
                        }.setNegativeButton("Отмена", null).show()
                }.onFailure { e -> Toast.makeText(ctx, "❌ ${e.message}", Toast.LENGTH_LONG).show() }
            }
        })
        options.add(StudentMenuPopup.Item("Проверить привязки сейчас", android.R.drawable.ic_menu_rotate) {
            BackgroundTasks.runPollNow(ctx)
            Toast.makeText(ctx, "Проверяем сообщения ботов...", Toast.LENGTH_SHORT).show()
        })
        val current = when {
            channel == "tg" && role == "parent" -> student.parentTelegramChatId
            channel == "tg" -> student.studentTelegramChatId
            role == "parent" -> student.parentMaxChatId
            else -> student.studentMaxChatId
        }
        if (current.isNotBlank()) {
            options.add(StudentMenuPopup.Item("Отвязать этот контакт", android.R.drawable.ic_menu_delete, danger = true) {
                confirmAction("Отвязать контакт?", "Отчёты приходить перестанут.", "Отвязать") {
                    lifecycleScope.launch {
                        applyLink(student, channel, role, "")
                        Toast.makeText(context, "Контакт отвязан", Toast.LENGTH_SHORT).show()
                        loadStudents()
                    }
                }
            })
        }
        StudentMenuPopup.show(ctx, studentsList,
            "Привязка $chName $roleName\n${student.fullName()}\n\nКод: $fullCode", options)
    }

    private suspend fun applyLink(student: StudentEntity, channel: String, role: String, chatId: String) {
        val fresh = db.studentDao().getStudentById(student.id) ?: student
        val updated = when {
            channel == "tg" && role == "parent" -> fresh.copy(parentTelegramChatId = chatId, updatedAt = nowIso())
            channel == "tg" -> fresh.copy(studentTelegramChatId = chatId, updatedAt = nowIso())
            role == "parent" -> fresh.copy(parentMaxChatId = chatId, updatedAt = nowIso())
            else -> fresh.copy(studentMaxChatId = chatId, updatedAt = nowIso())
        }
        db.studentDao().updateStudent(updated)
        SyncQueueManager.enqueueStudent(db, updated)
        triggerSync()
    }

    // ==================== ЗАМОРОЗКА ====================
    private fun freezeDialog(student: StudentEntity) {
        val ctx = requireContext()
        if (student.isFrozen(today())) {
            AlertDialog.Builder(ctx).setTitle("Разморозить абонемент?")
                .setMessage("${student.fullName()}\n\nЗаморожен до ${UiKit.humanDate(student.frozenUntil)}.\nОстаток: ${student.remainingLessons()} зан.")
                .setPositiveButton("Разморозить") { _, _ ->
                    lifecycleScope.launch {
                        val updated = student.copy(frozenUntil = "", updatedAt = nowIso())
                        db.studentDao().updateStudent(updated)
                        SyncQueueManager.enqueueStudent(db, updated)
                        Toast.makeText(ctx, "Абонемент разморожен", Toast.LENGTH_SHORT).show()
                        loadStudents(); triggerSync()
                    }
                }.setNegativeButton("Отмена", null).show()
            return
        }
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 14) }
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val human = SimpleDateFormat("dd.MM.yyyy", Locale("ru"))
        val dateView = TextView(ctx).apply {
            text = human.format(cal.time); textSize = 17f
            gravity = android.view.Gravity.CENTER
            setTextColor(UiKit.accent(ctx))
            background = UiKit.roundedInt(UiKit.fieldBg(ctx), 14, ctx)
            setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 14), UiKit.dp(ctx, 14), UiKit.dp(ctx, 14))
            setOnClickListener {
                DatePickerDialog(ctx, { _, y, m, d ->
                    cal.set(y, m, d); this.text = human.format(cal.time)
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
            }
        }
        val quick = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(ctx, 10) }
        }
        listOf(7 to "1 нед", 14 to "2 нед", 30 to "1 мес").forEach { (days, label) ->
            quick.addView(TextView(ctx).apply {
                text = label; gravity = android.view.Gravity.CENTER; textSize = 14f
                setTextColor(UiKit.accent(ctx))
                background = UiKit.outlined(12, UiKit.accent(ctx), ctx)
                setPadding(0, UiKit.dp(ctx, 10), 0, UiKit.dp(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = UiKit.dp(ctx, 6) }
                setOnClickListener {
                    cal.time = Date(); cal.add(Calendar.DAY_OF_YEAR, days)
                    dateView.text = human.format(cal.time)
                }
            })
        }
        val pad = UiKit.dp(ctx, 24)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(ctx).apply {
                text = "${student.fullName()}\nОстаток ${student.remainingLessons()} зан. сохранится.\n\nЗаморозить до:"
                setTextColor(UiKit.textMain(ctx)); setPadding(0, 0, 0, UiKit.dp(ctx, 10))
            })
            addView(dateView); addView(quick)
        }
        AlertDialog.Builder(ctx).setTitle("Заморозить абонемент ❄️").setView(box)
            .setPositiveButton("Заморозить") { _, _ ->
                lifecycleScope.launch {
                    val updated = student.copy(frozenUntil = fmt.format(cal.time), updatedAt = nowIso())
                    db.studentDao().updateStudent(updated)
                    SyncQueueManager.enqueueStudent(db, updated)
                    Toast.makeText(ctx, "Заморожен до ${UiKit.humanDate(fmt.format(cal.time))}", Toast.LENGTH_LONG).show()
                    loadStudents(); triggerSync()
                }
            }.setNegativeButton("Отмена", null).show()
    }

    // ==================== ОЧИСТКА РАСПИСАНИЯ ====================
    private fun clearScheduleDialog(student: StudentEntity) {
        lifecycleScope.launch {
            val lessons = db.lessonDao().getLessonsByStudent(student.id)
            if (lessons.isEmpty()) {
                Toast.makeText(context, "У ${student.fullName()} нет занятий", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val solo = lessons.filter { it.getStudentIdList() == listOf(student.id) }
            val groups = lessons.filter { it.getStudentIdList().size > 1 }
            val futurePlanned = solo.filter { it.date >= today() && it.status == 0 }
            val ctx = requireContext()
            val items = mutableListOf<StudentMenuPopup.Item>()

            items.add(StudentMenuPopup.Item("Удалить будущие планы (${futurePlanned.size})",
                android.R.drawable.ic_menu_my_calendar, enabled = futurePlanned.isNotEmpty()) {
                confirmAction("Удалить будущие планы?", "Будет удалено: ${futurePlanned.size}", "Удалить") {
                    lifecycleScope.launch {
                        softDeleteLessons(futurePlanned)
                        BalanceCalculator.recalculate(db, student)
                        TodayWidgetProvider.refreshAll(ctx); loadStudents(); triggerSync()
                    }
                }
            })
            items.add(StudentMenuPopup.Item("Удалить все личные занятия (${solo.size})",
                android.R.drawable.ic_menu_delete, enabled = solo.isNotEmpty(), danger = true) {
                confirmAction("Удалить все занятия?", "Личных: ${solo.size}. Проведённые тоже удалятся.", "Удалить всё") {
                    lifecycleScope.launch {
                        softDeleteLessons(solo)
                        BalanceCalculator.recalculate(db, student)
                        TodayWidgetProvider.refreshAll(ctx); loadStudents(); triggerSync()
                    }
                }
            })
            items.add(StudentMenuPopup.Item("Убрать из всех групп (${groups.size})",
                android.R.drawable.ic_menu_myplaces, enabled = groups.isNotEmpty()) {
                confirmAction("Убрать из групп?", "Занятия останутся у остальных.", "Убрать") {
                    lifecycleScope.launch {
                        groups.forEach { g ->
                            val rest = g.getStudentIdList().filter { it != student.id }
                            if (rest.isEmpty()) {
                                val marked = g.copy(isDeleted = true, updatedAt = nowIso())
                                db.lessonDao().updateLesson(marked)
                                SyncQueueManager.enqueueLesson(db, marked)
                            } else {
                                val updated = g.copy(
                                    studentId = rest.first(), studentIds = rest.joinToString(","),
                                    isGroup = rest.size > 1,
                                    groupName = if (rest.size > 1) g.groupName else null,
                                    updatedAt = nowIso())
                                db.lessonDao().updateLesson(updated)
                                SyncQueueManager.enqueueLesson(db, updated)
                            }
                        }
                        BalanceCalculator.recalculate(db, student)
                        TodayWidgetProvider.refreshAll(ctx); loadStudents(); triggerSync()
                    }
                }
            })
            StudentMenuPopup.show(ctx, studentsList,
                "Очистка расписания\n${student.fullName()}\nВсего: ${lessons.size}", items)
        }
    }

    private suspend fun softDeleteLessons(list: List<LessonEntity>) {
        list.forEach { l ->
            val marked = l.copy(isDeleted = true, updatedAt = nowIso())
            db.lessonDao().updateLesson(marked)
            SyncQueueManager.enqueueLesson(db, marked)
        }
    }

    private fun confirmAction(title: String, message: String, positiveText: String, action: () -> Unit) {
        AlertDialog.Builder(requireContext()).setTitle(title).setMessage(message)
            .setPositiveButton(positiveText) { _, _ -> action() }
            .setNegativeButton("Отмена", null).show()
    }

    // ==================== ОТЧЁТЫ ====================
    private fun previewAndSendReport(student: StudentEntity) {
        val ctx = requireContext()
        lifecycleScope.launch {
            val text = ReminderBuilder.forStudent(db, student, ctx)
            val plain = text.replace("<b>", "").replace("</b>", "")
                .replace("<i>", "").replace("</i>", "")
                .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            val targets = student.reportTargets()
            val dest = if (targets.isEmpty()) "📨 Только вам" else "📨 Получателей: ${targets.size}"
            AlertDialog.Builder(ctx).setTitle("Отчёт в мессенджеры")
                .setMessage("$dest\n\n$plain")
                .setPositiveButton("Отправить") { _, _ -> sendReport(student) }
                .setNeutralButton("Скопировать") { _, _ ->
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("report", plain))
                    Toast.makeText(ctx, "Скопировано", Toast.LENGTH_SHORT).show()
                }.setNegativeButton("Закрыть", null).show()
        }
    }

    private fun sendReport(student: StudentEntity) {
        val ctx = requireContext()
        if (!MessengerDispatcher.anyMessengerEnabled(ctx)) {
            AlertDialog.Builder(ctx).setTitle("Мессенджеры не настроены")
                .setMessage("Настройки → Telegram или MAX.")
                .setPositiveButton("Понятно", null).show()
            return
        }
        lifecycleScope.launch {
            val text = ReminderBuilder.forStudent(db, student, ctx)
            val b = BalanceCalculator.forStudent(db, student)
            val payBtn = if (b.moneyBalance < 0 || b.debtLessons > 0) {
                val count = if (b.debtLessons > 0) b.debtLessons else 1
                val amount = if (b.debtMoney > 0) b.debtMoney else count * PriceManager.soloPrice(db, student, today())
                "💰 Оплатил ${UiKit.money(amount)}" to "paid|${student.id}|$count|$amount"
            } else null
            MessengerDispatcher.sendStudentReport(ctx, student, text, payBtn)
                .onSuccess { Toast.makeText(ctx, "✅ Отчёт отправлен", Toast.LENGTH_LONG).show() }
                .onFailure { e -> Toast.makeText(ctx, "❌ ${e.message}", Toast.LENGTH_LONG).show() }
        }
    }

    // ==================== МЕНЮ УЧЕНИКА ====================
    private fun showStudentMenu(student: StudentEntity, anchor: View) {
        val ctx = requireContext()
        val hasPhone = student.phone.isNotBlank()
        val frozen = student.isFrozen(today())
        val linked = student.hasAnyMessenger()

        val items = mutableListOf<StudentMenuPopup.Item>()
        items.add(StudentMenuPopup.Item("Позвонить", android.R.drawable.ic_menu_call, hasPhone) { callStudent(student) })
        items.add(StudentMenuPopup.Item("Написать SMS", android.R.drawable.ic_dialog_email, hasPhone) { smsStudent(student) })
        items.add(StudentMenuPopup.Item("Редактировать", android.R.drawable.ic_menu_edit) { openStudentEditor(student) })
        items.add(StudentMenuPopup.Item("Пополнить баланс", android.R.drawable.ic_input_add) { openTopUp(student) })
        items.add(StudentMenuPopup.Item(title = BirthDateManager.menuTitle(ctx, student.id), iconRes = android.R.drawable.ic_menu_my_calendar) {
            BirthDateManager.show(ctx, student.id) { loadStudents() }
        })
        items.add(StudentMenuPopup.Item(title = "💳 Оплата из пуша", iconRes = android.R.drawable.ic_input_add) {
            com.example.tutorapp.bank.BankPushActivity.start(ctx)
        })
        items.add(StudentMenuPopup.Item("История и возвраты", android.R.drawable.ic_menu_recent_history) { showPaymentHistory(student) })

        if (AppSettings.journalEnabled(ctx)) {
            items.add(StudentMenuPopup.Item("📖 Журнал занятий", android.R.drawable.ic_menu_agenda) {
                JournalManager.showJournal(ctx, db, student) { lessonId -> openEditorById(lessonId) }
            })
        }
        items.add(StudentMenuPopup.Item("💰 Изменить ставку", android.R.drawable.ic_menu_edit) {
            PriceManager.showChangeDialog(ctx, db, student) { loadStudents() }
        })
        items.add(StudentMenuPopup.Item("📋 История ставок", android.R.drawable.ic_menu_recent_history) {
            PriceManager.showHistory(ctx, db, student) { loadStudents() }
        })
        items.add(StudentMenuPopup.Item("Корректировка баланса", android.R.drawable.ic_menu_sort_by_size) { adjustBalance(student) })
        items.add(StudentMenuPopup.Item("Отчёт в мессенджеры", android.R.drawable.ic_menu_send) { previewAndSendReport(student) })
        items.add(StudentMenuPopup.Item(
            if (linked) "Мессенджеры (привязано)" else "Привязать Telegram / MAX",
            android.R.drawable.ic_menu_share
        ) { messengerMenu(student) })
        items.add(StudentMenuPopup.Item("👨‍👩‍👦 Кабинет родителя", android.R.drawable.ic_menu_view) {
            ParentLinkManager.showDialog(ctx, db, student)
        })

        if (AppSettings.waitlistEnabled(ctx)) {
            items.add(StudentMenuPopup.Item("⏳ Лист ожидания", android.R.drawable.ic_menu_recent_history) {
                WaitlistManager.showForStudent(ctx, db, student) { loadStudents() }
            })
        }
        if (AppSettings.expiryEnabled(ctx)) {
            items.add(StudentMenuPopup.Item("Продлить абонемент", android.R.drawable.ic_menu_my_calendar) {
                extendSubscription(student)
            })
        }
        items.add(
            if (frozen) StudentMenuPopup.Item("Разморозить абонемент", android.R.drawable.ic_menu_revert) { freezeDialog(student) }
            else StudentMenuPopup.Item("Заморозить абонемент", android.R.drawable.ic_menu_month) { freezeDialog(student) }
        )
        items.add(StudentMenuPopup.Item("Очистить расписание", android.R.drawable.ic_menu_sort_by_size) { clearScheduleDialog(student) })
        items.add(StudentMenuPopup.Item(
            if (student.isArchived) "Вернуть из архива" else "Перенести в архив",
            android.R.drawable.ic_menu_revert
        ) { toggleArchive(student) })
        items.add(StudentMenuPopup.Item("Перейти в финансы", android.R.drawable.ic_menu_gallery) { openPayments() })
        items.add(StudentMenuPopup.Item("Удалить ученика", android.R.drawable.ic_menu_delete, danger = true) {
            UndoManager.deleteStudent(requireActivity(), db, student) { loadStudents() }
        })

        lifecycleScope.launch {
            val solo = PriceManager.soloPrice(db, student, today())
            val group = PriceManager.groupPrice(db, student, today())
            val b = BalanceCalculator.forStudent(db, student)
            val title = buildString {
                append(student.fullName())
                if (student.parentName.isNotBlank()) append("\nРодитель: ${student.parentName}")
                append("\nСоло ${UiKit.money(solo)} · группа ${UiKit.money(group)}")
                append("\nБаланс: ${UiKit.money(b.moneyBalance)} · остаток ${b.remainingLessons} зан.")
                if (frozen) append("\n❄️ до ${UiKit.humanDate(student.frozenUntil)}")
                if (linked) append("\n📨 Привязок: ${student.reportTargets().size}")
            }
            StudentMenuPopup.show(ctx, anchor, title, items)
        }
    }

    private fun callStudent(student: StudentEntity) {
        try { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${student.phone}"))) }
        catch (e: Exception) { Toast.makeText(context, "Не удалось открыть набор номера", Toast.LENGTH_SHORT).show() }
    }

    private fun smsStudent(student: StudentEntity) {
        try { startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${student.phone}"))) }
        catch (e: Exception) { Toast.makeText(context, "Нет приложения для сообщений", Toast.LENGTH_SHORT).show() }
    }

    private fun toggleArchive(student: StudentEntity) {
        lifecycleScope.launch {
            val updated = student.copy(isArchived = !student.isArchived, updatedAt = nowIso())
            db.studentDao().updateStudent(updated)
            SyncQueueManager.enqueueStudent(db, updated)
            Toast.makeText(context, if (student.isArchived) "Возвращён из архива" else "Перенесён в архив", Toast.LENGTH_SHORT).show()
            loadStudents(); triggerSync()
        }
    }

    private fun openPayments() {
        activity?.findViewById<BottomNavigationView>(R.id.bottom_navigation)?.selectedItemId = R.id.nav_stats
    }

    private fun triggerSync() {
        val prefs = requireContext().getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("cloud_sync_enabled", false)) return
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(requireContext()).enqueueUniqueWork("manual_sync", ExistingWorkPolicy.REPLACE, request)
    }
}

// ========== АДАПТЕР (денежный бейдж) ==========
class StudentsAdapterNew(
    private val students: List<StudentEntity>,
    private val balances: Map<Long, BalanceCalculator.Balance>,
    private val expiryMap: Map<Long, String>,
    private val today: String,
    private val onMenuClick: (StudentEntity, View) -> Unit,
    private val onLongClick: (StudentEntity, View) -> Unit
) : RecyclerView.Adapter<StudentsAdapterNew.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.studentName)
        val remaining: TextView = view.findViewById(R.id.studentRemaining)
        val balanceBadge: TextView = view.findViewById(R.id.studentBalanceBadge)
        val menuBtn: ImageView = view.findViewById(R.id.btnStudentMenu)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_student, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val s = students[position]
        val b = balances[s.id]
        val money = b?.moneyBalance ?: 0.0
        val rem = b?.remainingLessons ?: s.remainingLessons()
        val marks = buildString {
            if (s.isFrozen(today)) append(" ❄️")
            if (s.hasAnyMessenger()) append(" 📨")
        }
        holder.name.text = s.fullName() + marks
        holder.remaining.text = buildString {
            append(if (rem >= 0) "Остаток: $rem" else "Долг: ${-rem}")
            if (money < 0) append(" · ${UiKit.money(money)}")
            val until = expiryMap[s.id]
            if (until != null) {
                append(if (until < today) " · ⌛ истёк" else " · до ${UiKit.humanDate(until)}")
            }
            if (s.groupPricePerLesson > 0) append(" · гр. ${UiKit.money(s.groupPricePerLesson)}")
        }
        holder.balanceBadge.text = UiKit.money(kotlin.math.abs(money))
        when {
            money > 0 -> { holder.balanceBadge.setBackgroundResource(R.drawable.bg_balance_green); holder.balanceBadge.setTextColor(Color.WHITE) }
            money < 0 -> { holder.balanceBadge.setBackgroundResource(R.drawable.bg_balance_red); holder.balanceBadge.setTextColor(Color.WHITE) }
            else -> { holder.balanceBadge.setBackgroundResource(R.drawable.bg_balance_gray); holder.balanceBadge.setTextColor(Color.DKGRAY) }
        }
        holder.menuBtn.setOnClickListener { onMenuClick(s, holder.menuBtn) }
        holder.itemView.setOnLongClickListener { onLongClick(s, holder.menuBtn); true }
    }

    override fun getItemCount() = students.size
}