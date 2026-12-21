package com.example.tutorapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.biometric.BiometricManager
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class SettingsFragment : Fragment() {

    private lateinit var db: AppDatabase
    private val sections = mutableListOf<Pair<View, View>>()

    private val pickBackupFile = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        try {
            val text = requireContext().contentResolver.openInputStream(uri)?.use {
                it.bufferedReader().readText()
            } ?: throw IllegalStateException("Не удалось прочитать файл")
            confirmImport(text)
        } catch (e: Exception) {
            Toast.makeText(context, "Ошибка чтения: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val pickCsvFile = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        ImportDialog.show(requireContext(), db, uri) {
            view?.findViewById<TextView>(R.id.tvBackupStatus)?.text = "✅ Импорт CSV завершён"
            TodayWidgetProvider.refreshAll(requireContext())
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? =
        inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        db = AppDatabase.getDatabase(requireContext())

        view.findViewById<TextView>(R.id.btnSettingsBack).setOnClickListener { parentFragmentManager.popBackStack() }

        bindSection(view, R.id.headerAppearance, R.id.bodyAppearance)
        bindSection(view, R.id.headerLessons, R.id.bodyLessons)
        bindSection(view, R.id.headerSubscription, R.id.bodySubscription)
        bindSection(view, R.id.headerPrices, R.id.bodyPrices)
        bindSection(view, R.id.headerJournal, R.id.bodyJournal)
        bindSection(view, R.id.headerBooking, R.id.bodyBooking)
        bindSection(view, R.id.headerInterface, R.id.bodyInterface)
        bindSection(view, R.id.headerReports, R.id.bodyReports)
        bindSection(view, R.id.headerNotifications, R.id.bodyNotifications)
        bindSection(view, R.id.headerSync, R.id.bodySync)
        bindSection(view, R.id.headerTelegram, R.id.bodyTelegram)
        bindSection(view, R.id.headerMax, R.id.bodyMax)
        bindSection(view, R.id.headerSecurity, R.id.bodySecurity)
        bindSection(view, R.id.headerWidget, R.id.bodyWidget)
        bindSection(view, R.id.headerBackup, R.id.bodyBackup)
        bindSection(view, R.id.headerMaintenance, R.id.bodyMaintenance)
        bindSection(view, R.id.headerAbout, R.id.bodyAbout)
        toggleSection(0)

        setupAppearance(view)
        setupLessons(view)
        setupSubscription(view)
        setupPrices(view)
        setupJournal(view)
        setupBooking(view)
        setupInterface(view)
        setupReportBlocks(view)
        setupNotifications(view)
        setupSync(view)
        setupTelegram(view)
        setupMax(view)
        setupSecurity(view)
        setupWidget(view)
        setupBackup(view)
        setupMaintenance(view)
        setupFeatures(view)
    }

    private fun bindSection(root: View, headerId: Int, bodyId: Int) {
        val header = root.findViewById<View>(headerId)
        val body = root.findViewById<View>(bodyId)
        val index = sections.size
        sections.add(header to body)
        body.visibility = View.GONE
        header.setOnClickListener { toggleSection(index) }
    }

    private fun toggleSection(index: Int) {
        sections.forEachIndexed { i, (header, body) ->
            val open = i == index && body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            header.findViewWithTag<TextView>("arrow")?.text = if (open) "▲" else "▼"
        }
    }

    // ===== ФУНКЦИИ ПРИЛОЖЕНИЯ =====
    /**
     * Секция строится программно (AppFeatures) и вставляется сразу после «Назад».
     * Разметка fragment_settings.xml не меняется.
     */
    private fun setupFeatures(view: View) {
        val ctx = requireContext()
        val root = view.findViewById<View>(R.id.btnSettingsBack).parent as? LinearLayout ?: return
        val (card, header, body) = AppFeatures.buildCard(ctx) { AppFeatures.applyVisibility(view) }
        root.addView(card, 1)
        val index = sections.size
        sections.add(header to body)
        body.visibility = View.GONE
        header.setOnClickListener { toggleSection(index) }
        AppFeatures.applyVisibility(view)
    }

    private fun numberDialog(
        title: String, hint: String, current: Int, min: Int, max: Int,
        suffix: String = "", onResult: (Int) -> Unit
    ) {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(current.toString())
            this.hint = hint
            setTextColor(UiKit.textMain(ctx))
            setHintTextColor(UiKit.textHint(ctx))
            setSelection(text.length)
        }
        val pad = UiKit.dp(ctx, 24)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(ctx).apply {
                text = "$hint\nДопустимо: $min–$max $suffix"
                setTextColor(UiKit.textHint(ctx))
                setPadding(0, 0, 0, UiKit.dp(ctx, 8))
            })
            addView(input)
        }
        AlertDialog.Builder(ctx).setTitle(title).setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val v = input.text.toString().toIntOrNull()
                if (v == null || v < min || v > max) {
                    Toast.makeText(ctx, "Введите число от $min до $max", Toast.LENGTH_SHORT).show()
                } else onResult(v)
            }
            .setNegativeButton("Отмена", null).show()
    }

    /** Страховочный бэкап перед массовой операцией. */
    private suspend fun backupBeforeMass(label: String) {
        AutoBackupManager.run(requireContext(), db, force = true)
    }

    // ===== ОФОРМЛЕНИЕ =====
    private fun setupAppearance(view: View) {
        val ctx = requireContext()
        val rg = view.findViewById<RadioGroup>(R.id.rgThemeMode)
        when (ThemeHelper.getMode(ctx)) {
            "dark" -> rg.check(R.id.rbThemeDark)
            "system" -> rg.check(R.id.rbThemeSystem)
            else -> rg.check(R.id.rbThemeLight)
        }
        rg.setOnCheckedChangeListener { _, id ->
            ThemeHelper.setMode(ctx, when (id) {
                R.id.rbThemeDark -> "dark"; R.id.rbThemeSystem -> "system"; else -> "light"
            })
        }
    }

    // ===== ЗАНЯТИЯ =====
    private fun setupLessons(view: View) {
        val ctx = requireContext()
        val swAuto = view.findViewById<SwitchCompat>(R.id.switchAutoConduct)
        val rgMode = view.findViewById<RadioGroup>(R.id.rgConductMode)
        val spDelay = view.findViewById<Spinner>(R.id.spinnerAutoDelay)
        val swNotifyMsg = view.findViewById<SwitchCompat>(R.id.switchNotifyOnConduct)
        val status = view.findViewById<TextView>(R.id.tvAutoConductStatus)

        val delays = listOf(0, 5, 15, 30, 60)
        spDelay.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item,
            delays.map { if (it == 0) "сразу после окончания" else "через $it мин" })
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spDelay.setSelection(delays.indexOf(AppSettings.autoConductDelay(ctx)).coerceAtLeast(0))

        if (AppSettings.autoConductMode(ctx) == AppSettings.CONDUCT_NOTIFY)
            rgMode.check(R.id.rbConductNotify) else rgMode.check(R.id.rbConductAuto)

        swAuto.isChecked = AppSettings.autoConductEnabled(ctx)
        swNotifyMsg.isChecked = AppSettings.notifyOnAutoConduct(ctx)

        fun applyEnabled(on: Boolean) {
            rgMode.isEnabled = on
            for (i in 0 until rgMode.childCount) rgMode.getChildAt(i).isEnabled = on
            spDelay.isEnabled = on
            swNotifyMsg.isEnabled = on
            status.text = if (on)
                "Проверка каждые 15 минут. Режим: ${if (AppSettings.autoConductMode(ctx) == AppSettings.CONDUCT_AUTO) "проводить автоматически" else "спрашивать пушем"}"
            else "Автопроведение выключено"
        }
        applyEnabled(swAuto.isChecked)

        swAuto.setOnCheckedChangeListener { _, on ->
            AppSettings.setAutoConduct(ctx, on); applyEnabled(on)
        }
        rgMode.setOnCheckedChangeListener { _, id ->
            AppSettings.setAutoConductMode(ctx,
                if (id == R.id.rbConductNotify) AppSettings.CONDUCT_NOTIFY else AppSettings.CONDUCT_AUTO)
            applyEnabled(swAuto.isChecked)
        }
        spDelay.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                AppSettings.setAutoConductDelay(ctx, delays[pos])
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        swNotifyMsg.setOnCheckedChangeListener { _, on -> AppSettings.setNotifyOnAutoConduct(ctx, on) }
        view.findViewById<Button>(R.id.btnRunAutoConduct).setOnClickListener {
            BackgroundTasks.runAutoConductNow(ctx)
            status.text = "Проверяем занятия..."
            Toast.makeText(ctx, "Запущена проверка", Toast.LENGTH_SHORT).show()
        }

        val swCancel = view.findViewById<SwitchCompat>(R.id.switchCancelRule)
        val tvHours = view.findViewById<TextView>(R.id.tvCancelHoursValue)
        val btnCustom = view.findViewById<Button>(R.id.btnCustomCancelHours)
        val presetRow = view.findViewById<LinearLayout>(R.id.rowCancelPresets)

        fun renderHours() {
            val h = AppSettings.cancelFreeHours(ctx)
            tvHours.text = if (h % 24 == 0 && h >= 24) "$h ч (${h / 24} сут.)" else "$h ч"
        }
        listOf(3, 6, 12, 24, 48, 72).forEach { h ->
            presetRow.addView(TextView(ctx).apply {
                text = if (h >= 24) "${h / 24}с" else "${h}ч"
                gravity = android.view.Gravity.CENTER
                textSize = 13f
                setTextColor(UiKit.accent(ctx))
                background = UiKit.outlined(10, UiKit.accent(ctx), ctx)
                setPadding(0, UiKit.dp(ctx, 9), 0, UiKit.dp(ctx, 9))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginEnd = UiKit.dp(ctx, 4) }
                setOnClickListener {
                    AppSettings.setCancelFreeHours(ctx, h); renderHours()
                    Toast.makeText(ctx, "Окно отмены: $h ч", Toast.LENGTH_SHORT).show()
                }
            })
        }
        renderHours()
        swCancel.isChecked = AppSettings.cancelRuleEnabled(ctx)
        fun cancelEnabled(on: Boolean) {
            tvHours.isEnabled = on; btnCustom.isEnabled = on
            for (i in 0 until presetRow.childCount) presetRow.getChildAt(i).isEnabled = on
        }
        cancelEnabled(swCancel.isChecked)
        swCancel.setOnCheckedChangeListener { _, on ->
            AppSettings.setCancelRule(ctx, on); cancelEnabled(on)
        }
        btnCustom.setOnClickListener {
            numberDialog("Своё окно отмены", "Через сколько часов отмена становится платной?",
                AppSettings.cancelFreeHours(ctx), 1, 720, "часов") { v ->
                AppSettings.setCancelFreeHours(ctx, v); renderHours()
            }
        }
    }

    // ===== АБОНЕМЕНТЫ =====
    private fun setupSubscription(view: View) {
        val ctx = requireContext()
        val sw = view.findViewById<SwitchCompat>(R.id.switchExpiry)
        val tvDays = view.findViewById<TextView>(R.id.tvValidityDays)
        val btnDays = view.findViewById<Button>(R.id.btnSetValidityDays)
        val tvWarn = view.findViewById<TextView>(R.id.tvWarnDays)
        val btnWarn = view.findViewById<Button>(R.id.btnSetWarnDays)
        val swBurn = view.findViewById<SwitchCompat>(R.id.switchBurnExpired)
        val status = view.findViewById<TextView>(R.id.tvSubscriptionStatus)

        fun render() {
            val d = AppSettings.defaultValidityDays(ctx)
            tvDays.text = if (d == 0) "Бессрочно" else "$d дней"
            tvWarn.text = "за ${AppSettings.expiryWarnDays(ctx)} дн."
            status.text = if (sw.isChecked) "Срок включён" else "Абонементы бессрочные"
        }
        sw.isChecked = AppSettings.expiryEnabled(ctx)
        swBurn.isChecked = AppSettings.burnExpired(ctx)
        fun en(on: Boolean) {
            tvDays.isEnabled = on; btnDays.isEnabled = on
            tvWarn.isEnabled = on; btnWarn.isEnabled = on; swBurn.isEnabled = on
        }
        en(sw.isChecked); render()
        lifecycleScope.launch { PackageManager.ensureDefaults(db) }

        sw.setOnCheckedChangeListener { _, on ->
            AppSettings.setExpiryEnabled(ctx, on); en(on); render()
        }
        swBurn.setOnCheckedChangeListener { _, on -> AppSettings.setBurnExpired(ctx, on); render() }
        btnDays.setOnClickListener {
            numberDialog("Срок по умолчанию", "Сколько дней действует абонемент? 0 = бессрочно",
                AppSettings.defaultValidityDays(ctx), 0, 3650, "дней") { v ->
                AppSettings.setDefaultValidityDays(ctx, v); render()
            }
        }
        btnWarn.setOnClickListener {
            numberDialog("Предупреждение", "За сколько дней предупреждать?",
                AppSettings.expiryWarnDays(ctx), 0, 60, "дней") { v ->
                AppSettings.setExpiryWarnDays(ctx, v); render()
            }
        }
        view.findViewById<Button>(R.id.btnManagePackages).setOnClickListener {
            PackageManager.showManager(ctx, db) { render() }
        }
        view.findViewById<Button>(R.id.btnCheckSubscriptions).setOnClickListener {
            BackgroundTasks.runSubscriptionCheckNow(ctx)
            status.text = "Проверяем абонементы..."
        }
    }

    // ===== СТАВКИ =====
    private fun setupPrices(view: View) {
        val ctx = requireContext()
        val sw = view.findViewById<SwitchCompat>(R.id.switchPriceHistory)
        val status = view.findViewById<TextView>(R.id.tvPriceStatus)
        sw.isChecked = AppSettings.priceHistoryEnabled(ctx)
        fun render() {
            status.text = if (sw.isChecked)
                "Ставка привязывается к дате занятия. Повышение цены не меняет прошлые доходы."
            else "Используется текущая ставка для всех занятий"
        }
        render()
        sw.setOnCheckedChangeListener { _, on -> AppSettings.setPriceHistoryEnabled(ctx, on); render() }
        view.findViewById<Button>(R.id.btnRecalcPrices).setOnClickListener {
            lifecycleScope.launch {
                var n = 0
                db.studentDao().getActiveOnce().forEach { s ->
                    PriceManager.ensureHistory(db, s)
                    PriceManager.recalcFutureLessons(db, s.id)
                    n++
                }
                status.text = "✅ Пересчитано для $n учеников"
                Toast.makeText(ctx, "Готово", Toast.LENGTH_SHORT).show()
            }
        }
        view.findViewById<Button>(R.id.btnRepairPrices).setOnClickListener {
            lifecycleScope.launch {
                val changed = PriceManager.repairFromCards(db)
                status.text = "✅ Сверка завершена. Исправлено учеников: $changed"
                Toast.makeText(ctx, "Исправлено: $changed", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ===== ЖУРНАЛ =====
    private fun setupJournal(view: View) {
        val ctx = requireContext()
        val sw = view.findViewById<SwitchCompat>(R.id.switchJournal)
        val swGrades = view.findViewById<SwitchCompat>(R.id.switchJournalGrades)
        val swAutoSend = view.findViewById<SwitchCompat>(R.id.switchJournalAutoSend)
        val swInReminder = view.findViewById<SwitchCompat>(R.id.switchJournalInReminder)
        val status = view.findViewById<TextView>(R.id.tvJournalStatus)

        sw.isChecked = AppSettings.journalEnabled(ctx)
        swGrades.isChecked = AppSettings.journalGradesEnabled(ctx)
        swAutoSend.isChecked = AppSettings.journalAutoSendHomework(ctx)
        swInReminder.isChecked = AppSettings.journalHomeworkInReminder(ctx)

        fun en(on: Boolean) {
            swGrades.isEnabled = on; swAutoSend.isEnabled = on; swInReminder.isEnabled = on
            status.text = if (on)
                "В редакторе занятия появятся поля: тема, ДЗ, оценка, приватная заметка"
            else "Журнал выключен — интерфейс не изменён"
        }
        en(sw.isChecked)
        sw.setOnCheckedChangeListener { _, on -> AppSettings.setJournalEnabled(ctx, on); en(on) }
        swGrades.setOnCheckedChangeListener { _, on -> AppSettings.setJournalGrades(ctx, on) }
        swAutoSend.setOnCheckedChangeListener { _, on -> AppSettings.setJournalAutoSendHomework(ctx, on) }
        swInReminder.setOnCheckedChangeListener { _, on -> AppSettings.setJournalHomeworkInReminder(ctx, on) }
    }

    // ===== ОНЛАЙН-ЗАПИСЬ =====
    private fun setupBooking(view: View) {
        val ctx = requireContext()
        val sw = view.findViewById<SwitchCompat>(R.id.switchBooking)
        val swAutoConfirm = view.findViewById<SwitchCompat>(R.id.switchBookingAutoConfirm)
        val tvSlot = view.findViewById<TextView>(R.id.tvBookingSlot)
        val btnSlot = view.findViewById<Button>(R.id.btnBookingSlot)
        val tvBuffer = view.findViewById<TextView>(R.id.tvBookingBuffer)
        val btnBuffer = view.findViewById<Button>(R.id.btnBookingBuffer)
        val tvAhead = view.findViewById<TextView>(R.id.tvBookingAhead)
        val btnAhead = view.findViewById<Button>(R.id.btnBookingAhead)
        val tvMinHours = view.findViewById<TextView>(R.id.tvBookingMinHours)
        val btnMinHours = view.findViewById<Button>(R.id.btnBookingMinHours)
        val btnHours = view.findViewById<Button>(R.id.btnBookingHours)
        val btnRequests = view.findViewById<Button>(R.id.btnBookingRequests)
        val status = view.findViewById<TextView>(R.id.tvBookingStatus)

        fun render() {
            tvSlot.text = "${AppSettings.bookingSlotMinutes(ctx)} мин"
            tvBuffer.text = "${AppSettings.bookingBufferMinutes(ctx)} мин"
            tvAhead.text = "на ${AppSettings.bookingDaysAhead(ctx)} дн. вперёд"
            tvMinHours.text = "${AppSettings.bookingMinHoursAhead(ctx)} ч"
            lifecycleScope.launch {
                val n = db.bookingRequestDao().countNew()
                status.text = if (sw.isChecked)
                    if (n > 0) "⚠️ Новых заявок: $n" else "Запись включена, заявок нет"
                else "Онлайн-запись выключена"
            }
        }
        sw.isChecked = AppSettings.bookingEnabled(ctx)
        swAutoConfirm.isChecked = AppSettings.bookingAutoConfirm(ctx)
        fun en(on: Boolean) {
            swAutoConfirm.isEnabled = on; tvSlot.isEnabled = on; btnSlot.isEnabled = on
            tvBuffer.isEnabled = on; btnBuffer.isEnabled = on
            tvAhead.isEnabled = on; btnAhead.isEnabled = on
            tvMinHours.isEnabled = on; btnMinHours.isEnabled = on
            btnHours.isEnabled = on; btnRequests.isEnabled = on
        }
        en(sw.isChecked); render()

        sw.setOnCheckedChangeListener { _, on ->
            AppSettings.setBookingEnabled(ctx, on); en(on); render()
            BookingSync.kickoff(ctx)
            lifecycleScope.launch { BookingSync.publishConfig(ctx) }
        }
        swAutoConfirm.setOnCheckedChangeListener { _, on -> AppSettings.setBookingAutoConfirm(ctx, on) }
        btnSlot.setOnClickListener {
            numberDialog("Длительность слота", "Сколько минут длится один слот?",
                AppSettings.bookingSlotMinutes(ctx), 15, 240, "минут") { v ->
                AppSettings.setBookingSlotMinutes(ctx, v); render()
                lifecycleScope.launch { BookingSync.publishConfig(ctx) }
            }
        }
        btnBuffer.setOnClickListener {
            numberDialog("Буфер", "Перерыв между занятиями:",
                AppSettings.bookingBufferMinutes(ctx), 0, 120, "минут") { v ->
                AppSettings.setBookingBufferMinutes(ctx, v); render()
                lifecycleScope.launch { BookingSync.publishConfig(ctx) }
            }
        }
        btnAhead.setOnClickListener {
            numberDialog("Горизонт записи", "На сколько дней вперёд открывать запись?",
                AppSettings.bookingDaysAhead(ctx), 1, 60, "дней") { v ->
                AppSettings.setBookingDaysAhead(ctx, v); render()
                lifecycleScope.launch { BookingSync.publishConfig(ctx) }
            }
        }
        btnMinHours.setOnClickListener {
            numberDialog("Минимум часов до занятия",
                "Насколько заранее можно записаться через страницу?",
                AppSettings.bookingMinHoursAhead(ctx), 1, 168, "часов") { v ->
                AppSettings.setBookingMinHoursAhead(ctx, v); render()
                lifecycleScope.launch { BookingSync.publishConfig(ctx) }
            }
        }
        btnHours.setOnClickListener {
            BookingManager.showWorkHours(ctx) {
                render()
                lifecycleScope.launch { BookingSync.publishConfig(ctx) }
            }
        }
        btnRequests.setOnClickListener { BookingManager.showRequests(ctx, db) { render() } }
    }

    // ===== ИНТЕРФЕЙС =====
    private fun setupInterface(view: View) {
        val ctx = requireContext()
        val swUndo = view.findViewById<SwitchCompat>(R.id.switchUndo)
        val tvSec = view.findViewById<TextView>(R.id.tvUndoSeconds)
        val btnSec = view.findViewById<Button>(R.id.btnSetUndoSeconds)
        val swWait = view.findViewById<SwitchCompat>(R.id.switchWaitlist)
        val swOffer = view.findViewById<SwitchCompat>(R.id.switchWaitlistOffer)

        fun render() { tvSec.text = "${AppSettings.undoSeconds(ctx)} сек" }
        swUndo.isChecked = AppSettings.undoEnabled(ctx)
        swWait.isChecked = AppSettings.waitlistEnabled(ctx)
        swOffer.isChecked = AppSettings.waitlistAutoOffer(ctx)
        tvSec.isEnabled = swUndo.isChecked; btnSec.isEnabled = swUndo.isChecked
        swOffer.isEnabled = swWait.isChecked
        render()
        swUndo.setOnCheckedChangeListener { _, on ->
            AppSettings.setUndoEnabled(ctx, on); tvSec.isEnabled = on; btnSec.isEnabled = on
        }
        btnSec.setOnClickListener {
            numberDialog("Время на возврат", "Сколько секунд показывать «Вернуть»?",
                AppSettings.undoSeconds(ctx), 3, 15, "секунд") { v ->
                AppSettings.setUndoSeconds(ctx, v); render()
            }
        }
        swWait.setOnCheckedChangeListener { _, on ->
            AppSettings.setWaitlistEnabled(ctx, on); swOffer.isEnabled = on
        }
        swOffer.setOnCheckedChangeListener { _, on -> AppSettings.setWaitlistAutoOffer(ctx, on) }
    }

    // ===== СОСТАВ ОТЧЁТА + CSV + ЧЕКИ =====
    private fun setupReportBlocks(view: View) {
        val ctx = requireContext()
        val ids = listOf(
            R.id.swRepContacts to Pair(AppSettings::reportShowContacts, AppSettings::setReportShowContacts),
            R.id.swRepPrices to Pair(AppSettings::reportShowPrices, AppSettings::setReportShowPrices),
            R.id.swRepSubscription to Pair(AppSettings::reportShowSubscription, AppSettings::setReportShowSubscription),
            R.id.swRepFinance to Pair(AppSettings::reportShowFinance, AppSettings::setReportShowFinance),
            R.id.swRepLastLesson to Pair(AppSettings::reportShowLastLesson, AppSettings::setReportShowLastLesson),
            R.id.swRepUpcoming to Pair(AppSettings::reportShowUpcoming, AppSettings::setReportShowUpcoming),
            R.id.swRepStats to Pair(AppSettings::reportShowStats, AppSettings::setReportShowStats),
            R.id.swRepHideFinance to Pair(AppSettings::reportHideFinanceFromStudent, AppSettings::setReportHideFinanceFromStudent)
        )
        ids.forEach { (id, fns) ->
            val sw = view.findViewById<SwitchCompat>(id)
            sw.isChecked = fns.first(ctx)
            sw.setOnCheckedChangeListener { _, on -> fns.second(ctx, on) }
        }

        val status = view.findViewById<TextView>(R.id.tvReportsStatus)
        val spPeriod = view.findViewById<Spinner>(R.id.spinnerReportPeriod)
        val periods = listOf("За месяц", "За 3 месяца", "За 6 месяцев", "За год", "Всё время")
        val months = listOf(1, 3, 6, 12, 0)
        spPeriod.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, periods)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        view.findViewById<Button>(R.id.btnExportCsv).setOnClickListener {
            val idx = spPeriod.selectedItemPosition
            status.text = "Готовим отчёт..."
            lifecycleScope.launch { exportCsv(months[idx], periods[idx], status) }
        }

        view.findViewById<Button>(R.id.btnClearPayments).setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Удалить все платежи?")
                .setMessage("История оплат будет очищена. Балансы пересчитаются.\n\nСначала автоматически делается бэкап.")
                .setPositiveButton("Удалить всё") { _, _ ->
                    lifecycleScope.launch {
                        backupBeforeMass("clear_payments")
                        db.paymentDao().clearAll()
                        BalanceCalculator.recalculateAll(db)
                        TodayWidgetProvider.refreshAll(ctx)
                        status.text = "✅ Платежи удалены (бэкап сохранён)"
                    }
                }
                .setNegativeButton("Отмена", null).show()
        }

        // ===== ЧЕК САМОЗАНЯТОГО =====
        val swReceipt = view.findViewById<SwitchCompat?>(R.id.swReceiptEnabled)
        if (swReceipt != null) {
            swReceipt.isChecked = ReceiptManager.enabled(ctx)
            swReceipt.setOnCheckedChangeListener { _, on ->
                ReceiptManager.setEnabled(ctx, on)
                Toast.makeText(ctx, if (on) "Чеки включены" else "Чеки выключены", Toast.LENGTH_SHORT).show()
            }
        }

        val btnReceipt = view.findViewById<Button?>(R.id.btnReceiptSettings)
        if (btnReceipt != null) {
            btnReceipt.setOnClickListener { showReceiptSettingsDialog() }
        } else {
            Toast.makeText(ctx, "⚠️ Кнопка чека не найдена в разметке", Toast.LENGTH_LONG).show()
        }
    }

    /** Реквизиты чека: имя исполнителя и ИНН. */
    private fun showReceiptSettingsDialog() {
        val ctx = requireContext()
        val nameInput = EditText(ctx).apply {
            hint = "Имя исполнителя (как в чеке)"
            setText(ReceiptManager.name(ctx))
            setTextColor(UiKit.textMain(ctx))
            setHintTextColor(UiKit.textHint(ctx))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val innInput = EditText(ctx).apply {
            hint = "ИНН (10 или 12 цифр, необязательно)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(ReceiptManager.inn(ctx))
            setTextColor(UiKit.textMain(ctx))
            setHintTextColor(UiKit.textHint(ctx))
        }
        val pad = UiKit.dp(ctx, 24)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(TextView(ctx).apply {
                text = "Эти данные попадут в чек самозанятого."
                setTextColor(UiKit.textHint(ctx))
                setPadding(0, 0, 0, UiKit.dp(ctx, 10))
            })
            addView(nameInput)
            addView(innInput)
        }
        AlertDialog.Builder(ctx)
            .setTitle("Реквизиты чека")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val inn = innInput.text.toString().trim()
                if (inn.isNotBlank() && inn.length != 10 && inn.length != 12) {
                    Toast.makeText(ctx, "ИНН: 10 или 12 цифр", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                ReceiptManager.setName(ctx, nameInput.text.toString().trim())
                ReceiptManager.setInn(ctx, inn)
                Toast.makeText(ctx, "✅ Реквизиты сохранены", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private suspend fun exportCsv(monthsBack: Int, periodLabel: String, status: TextView) {
        val ctx = requireContext()
        try {
            val aliveIds = db.studentDao().getAllStudentsOnce().filter { !it.isDeleted }.map { it.id }.toSet()
            var payments = db.paymentDao().getAllOnce().filter { !it.isDeleted && it.studentId in aliveIds }
            if (monthsBack > 0) {
                val from = Calendar.getInstance().apply { add(Calendar.MONTH, -(monthsBack - 1)); set(Calendar.DAY_OF_MONTH, 1) }
                val fromStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(from.time)
                payments = payments.filter { it.date >= fromStr }
            }
            if (payments.isEmpty()) { status.text = "Нет платежей за период"; return }
            val nameMap = db.studentDao().getAllStudentsOnce().associateBy({ it.id }, { it.fullName() })
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
            val sb = StringBuilder()
            sb.append('\ufeff')
            sb.appendLine("Период:;$periodLabel")
            sb.appendLine("Дата;Ученик;Тип;Способ;Сумма;Занятий;Комментарий")
            var total = 0.0; var cash = 0.0; var transfer = 0.0
            payments.sortedByDescending { it.date }.forEach { p ->
                val kindLabel = when {
                    p.isRefund() -> "Возврат"; p.isAdjustment() -> "Корректировка"; else -> "Платёж"
                }
                sb.appendLine("${UiKit.humanDate(p.date)};${nameMap[p.studentId] ?: "—"};$kindLabel;${TopUpDialog.typeLabel(p.type)};${p.amount};${p.lessonsCount};${(p.reason.ifBlank { p.comment }).replace(";", ",")}")
                total += p.amount
                if (p.type == TopUpDialog.TYPE_CASH) cash += p.amount else transfer += p.amount
            }
            sb.appendLine()
            sb.appendLine("ИТОГО;;;;$total;;")
            sb.appendLine("Наличные;;;;$cash;;")
            sb.appendLine("Перевод;;;;$transfer;;")
            sb.appendLine("Записей;;;;${payments.size};;")

            val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
            val file = File(dir, "report_$stamp.csv")
            file.writeText(sb.toString())
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "I.Tutor — отчёт ($periodLabel)")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            status.text = "✅ ${payments.size} записей на ${UiKit.money(total)}"
            startActivity(Intent.createChooser(share, "Отправить отчёт"))
        } catch (e: Exception) { status.text = "❌ ${e.message}" }
    }

    private fun setupNotifications(view: View) {
        val ctx = requireContext()
        val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val sw = view.findViewById<SwitchCompat>(R.id.switchNotifications)
        sw.isChecked = prefs.getBoolean("notifications_enabled", true)
        sw.setOnCheckedChangeListener { _, on ->
            prefs.edit { putBoolean("notifications_enabled", on) }
            BackgroundTasks.applyAll(ctx)
        }
    }

    // ===== СИНХРОНИЗАЦИЯ =====
    private fun setupSync(view: View) {
        val ctx = requireContext()
        val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        val sw = view.findViewById<SwitchCompat>(R.id.switchCloudSync)
        val swConflicts = view.findViewById<SwitchCompat>(R.id.switchConflictDetection)
        val swCascade = view.findViewById<SwitchCompat>(R.id.switchCascadeDelete)
        val status = view.findViewById<TextView>(R.id.tvSyncQueueStatus)
        val btnConflicts = view.findViewById<Button>(R.id.btnResolveConflicts)
        val tvPurgeDays = view.findViewById<TextView>(R.id.tvPurgeDays)
        val btnPurgeDays = view.findViewById<Button>(R.id.btnPurgeDays)

        fun renderPurge() {
            val d = AppSettings.cloudPurgeDays(ctx)
            tvPurgeDays.text = if (d == 0) "чистить сразу" else "$d дней"
        }
        renderPurge()

        fun refreshStatus() {
            lifecycleScope.launch {
                val s = SyncQueueManager.status(ctx, db)
                status.text = buildString {
                    append("В очереди: ${s.pending}")
                    if (s.failed > 0) append(" · ошибок: ${s.failed}")
                    if (s.conflicts > 0) append("\n⚠️ Конфликтов: ${s.conflicts}")
                    if (s.lastSync.isNotBlank()) append("\nОтправлено: ${DateFmt.dateTime(s.lastSync)}")
                    if (!SupabaseClient.isConfigured()) append("\n⚠️ Supabase не настроен в коде")
                }
                btnConflicts.text = if (s.conflicts > 0) "⚠️ Конфликты (${s.conflicts})" else "Конфликтов нет"
                btnConflicts.isEnabled = s.conflicts > 0
            }
        }

        sw.isChecked = prefs.getBoolean("cloud_sync_enabled", false)
        swConflicts.isChecked = AppSettings.conflictDetectionEnabled(ctx)
        swCascade.isChecked = AppSettings.cascadeDeleteEnabled(ctx)

        sw.setOnCheckedChangeListener { _, on ->
            prefs.edit { putBoolean("cloud_sync_enabled", on) }
            BackgroundTasks.applyAll(ctx); refreshStatus()
            if (on) RealtimeManager.start(ctx) else RealtimeManager.stop()
        }
        swConflicts.setOnCheckedChangeListener { _, on -> AppSettings.setConflictDetection(ctx, on) }
        swCascade.setOnCheckedChangeListener { _, on -> AppSettings.setCascadeDelete(ctx, on) }

        view.findViewById<Button>(R.id.btnForceSync).setOnClickListener {
            Toast.makeText(ctx, "Отправляем очередь...", Toast.LENGTH_SHORT).show()
            SyncQueueManager.pushNow()
            status.postDelayed({ refreshStatus() }, 3000)
        }
        view.findViewById<Button>(R.id.btnEnqueueAll).setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Отправить все данные?")
                .setMessage("Все записи будут поставлены в очередь и отправлены в облако.")
                .setPositiveButton("Отправить") { _, _ ->
                    lifecycleScope.launch {
                        val n = SyncQueueManager.enqueueAll(db)
                        Toast.makeText(ctx, "В очередь: $n", Toast.LENGTH_LONG).show()
                        refreshStatus()
                    }
                }.setNegativeButton("Отмена", null).show()
        }
        view.findViewById<Button>(R.id.btnRetryFailed).setOnClickListener {
            lifecycleScope.launch {
                val n = SyncQueueManager.retryFailed(db)
                Toast.makeText(ctx, if (n > 0) "Повторов: $n" else "Неудачных нет", Toast.LENGTH_SHORT).show()
                refreshStatus()
            }
        }
        btnConflicts.setOnClickListener { ConflictResolver.showList(ctx, db) { refreshStatus() } }
        view.findViewById<Button>(R.id.btnPurgeCloud).setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Очистить удалённые в облаке?")
                .setMessage("Записи с is_deleted=true будут удалены физически (срок: ${AppSettings.cloudPurgeDays(ctx)} дн.). Сначала делается бэкап.")
                .setPositiveButton("Очистить") { _, _ ->
                    lifecycleScope.launch {
                        backupBeforeMass("purge")
                        val n = SupabaseClient.purgeOldDeleted(ctx)
                        Toast.makeText(ctx, "Удалено: $n", Toast.LENGTH_LONG).show()
                        refreshStatus()
                    }
                }.setNegativeButton("Отмена", null).show()
        }
        btnPurgeDays.setOnClickListener {
            numberDialog("Срок хранения удалённых",
                "Через сколько дней физически удалять помеченные? 0 = сразу",
                AppSettings.cloudPurgeDays(ctx), 0, 365, "дней") { v ->
                AppSettings.setCloudPurgeDays(ctx, v); renderPurge()
            }
        }
        view.findViewById<Button>(R.id.btnSyncDiagnostics).setOnClickListener {
            SyncDiagnostics.show(ctx, db)
            refreshStatus()
        }
        refreshStatus()
    }

    // ===== TELEGRAM =====
    private fun setupTelegram(view: View) {
        val ctx = requireContext()
        val tokenInput = view.findViewById<EditText>(R.id.inputTgToken)
        val chatInput = view.findViewById<EditText>(R.id.inputTgChatId)
        val switchTg = view.findViewById<SwitchCompat>(R.id.switchTgEnabled)
        val switchCopy = view.findViewById<SwitchCompat>(R.id.switchTgCopyToTutor)
        val switchWeekly = view.findViewById<SwitchCompat>(R.id.switchTgWeekly)
        val switchPaidBtn = view.findViewById<SwitchCompat>(R.id.switchTgPaidButton)
        val spDay = view.findViewById<Spinner>(R.id.spinnerWeeklyDay)
        val spHour = view.findViewById<Spinner>(R.id.spinnerWeeklyHour)
        val status = view.findViewById<TextView>(R.id.tvTgStatus)

        tokenInput.setText(TelegramNotifier.getToken(ctx))
        chatInput.setText(TelegramNotifier.getChatId(ctx))
        switchTg.isChecked = TelegramNotifier.prefs(ctx).getBoolean("tg_enabled", false)
        switchCopy.isChecked = TelegramNotifier.prefs(ctx).getBoolean("tg_copy_to_tutor", true)
        switchWeekly.isChecked = AppSettings.tgWeeklyEnabled(ctx)
        switchPaidBtn.isChecked = AppSettings.tgPaidButtonEnabled(ctx)

        val dayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
        val dayValues = listOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
            Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY)
        spDay.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, dayNames)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spDay.setSelection(dayValues.indexOf(AppSettings.tgWeeklyDay(ctx)).coerceAtLeast(0))
        val hours = (8..23).toList()
        spHour.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item, hours.map { "$it:00" })
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spHour.setSelection(hours.indexOf(AppSettings.tgWeeklyHour(ctx)).coerceAtLeast(0))
        spDay.isEnabled = switchWeekly.isChecked
        spHour.isEnabled = switchWeekly.isChecked

        fun save() {
            TelegramNotifier.saveSettings(ctx, tokenInput.text.toString(), chatInput.text.toString(), switchTg.isChecked)
            TelegramNotifier.prefs(ctx).edit().putBoolean("tg_copy_to_tutor", switchCopy.isChecked).apply()
        }
        switchTg.setOnCheckedChangeListener { _, _ ->
            save(); BackgroundTasks.applyAll(ctx)
            status.text = if (switchTg.isChecked) "Включён" else "Выключен"
        }
        switchCopy.setOnCheckedChangeListener { _, _ -> save() }
        switchWeekly.setOnCheckedChangeListener { _, on ->
            AppSettings.setTgWeekly(ctx, on); spDay.isEnabled = on; spHour.isEnabled = on
        }
        switchPaidBtn.setOnCheckedChangeListener { _, on -> AppSettings.setTgPaidButton(ctx, on) }
        spDay.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                AppSettings.setTgWeeklyDay(ctx, dayValues[pos]); BackgroundTasks.applyAll(ctx)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        spHour.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                AppSettings.setTgWeeklyHour(ctx, hours[pos]); BackgroundTasks.applyAll(ctx)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        view.findViewById<Button>(R.id.btnTgCheck).setOnClickListener {
            save()
            val token = tokenInput.text.toString().trim()
            if (token.isEmpty()) { status.text = "Введите токен"; return@setOnClickListener }
            status.text = "Проверяем..."
            lifecycleScope.launch {
                TelegramNotifier.checkBot(token)
                    .onSuccess { n -> status.text = "✅ Бот: $n" }
                    .onFailure { e -> status.text = "❌ ${e.message}" }
            }
        }
        view.findViewById<Button>(R.id.btnTgDetectChat).setOnClickListener {
            save()
            val token = tokenInput.text.toString().trim()
            if (token.isEmpty()) { status.text = "Сначала токен"; return@setOnClickListener }
            status.text = "Ищем chat_id..."
            lifecycleScope.launch {
                TelegramNotifier.detectChatId(token)
                    .onSuccess { id -> chatInput.setText(id); save(); status.text = "✅ chat_id: $id" }
                    .onFailure { e -> status.text = "❌ ${e.message}" }
            }
        }
        view.findViewById<Button>(R.id.btnTgTest).setOnClickListener {
            save()
            if (!TelegramNotifier.isEnabled(ctx)) { status.text = "Настройте бота"; return@setOnClickListener }
            lifecycleScope.launch {
                TelegramNotifier.send(ctx, "✅ <b>I.Tutor подключён!</b>")
                    .onSuccess { status.text = "✅ Отправлено" }
                    .onFailure { e -> status.text = "❌ ${e.message}" }
            }
        }
        view.findViewById<Button>(R.id.btnTgSendDebtors).setOnClickListener {
            save()
            if (!TelegramNotifier.isEnabled(ctx)) { status.text = "Настройте бота"; return@setOnClickListener }
            lifecycleScope.launch {
                val summary = ReminderBuilder.debtorsSummary(db)
                if (summary == null) { status.text = "✅ Должников нет"; return@launch }
                MessengerDispatcher.sendToTutor(ctx, summary)
                    .onSuccess { status.text = "✅ Сводка отправлена" }
                    .onFailure { e -> status.text = "❌ ${e.message}" }
            }
        }
    }

    // ===== MAX =====
    private fun setupMax(view: View) {
        val ctx = requireContext()
        val tokenInput = view.findViewById<EditText>(R.id.inputMaxToken)
        val idInput = view.findViewById<EditText>(R.id.inputMaxUserId)
        val swMax = view.findViewById<SwitchCompat>(R.id.switchMaxEnabled)
        val swCopy = view.findViewById<SwitchCompat>(R.id.switchMaxCopyToTutor)
        val swWeekly = view.findViewById<SwitchCompat>(R.id.switchMaxWeekly)
        val swPaid = view.findViewById<SwitchCompat>(R.id.switchMaxPaidButton)
        val status = view.findViewById<TextView>(R.id.tvMaxStatus)

        tokenInput.setText(MaxNotifier.getToken(ctx))
        idInput.setText(MaxNotifier.getTutorId(ctx))
        swMax.isChecked = MaxNotifier.prefs(ctx).getBoolean("max_enabled", false)
        swCopy.isChecked = MaxNotifier.copyToTutor(ctx)
        swWeekly.isChecked = AppSettings.maxWeeklyEnabled(ctx)
        swPaid.isChecked = AppSettings.maxPaidButtonEnabled(ctx)

        fun save() = MaxNotifier.saveSettings(ctx, tokenInput.text.toString(), idInput.text.toString(), swMax.isChecked)
        swMax.setOnCheckedChangeListener { _, on -> save(); status.text = if (on) "Включён" else "Выключен" }
        swCopy.setOnCheckedChangeListener { _, on -> MaxNotifier.setCopyToTutor(ctx, on) }
        swWeekly.setOnCheckedChangeListener { _, on -> AppSettings.setMaxWeekly(ctx, on) }
        swPaid.setOnCheckedChangeListener { _, on -> AppSettings.setMaxPaidButton(ctx, on) }

        view.findViewById<Button>(R.id.btnMaxCheck).setOnClickListener {
            save()
            val token = tokenInput.text.toString().trim()
            if (token.isEmpty()) { status.text = "Введите токен"; return@setOnClickListener }
            lifecycleScope.launch {
                MaxNotifier.checkBot(token)
                    .onSuccess { n -> status.text = "✅ Бот: $n" }
                    .onFailure { e -> status.text = "❌ ${e.message}" }
            }
        }
        view.findViewById<Button>(R.id.btnMaxDetectId).setOnClickListener {
            save()
            val token = tokenInput.text.toString().trim()
            if (token.isEmpty()) { status.text = "Сначала токен"; return@setOnClickListener }
            lifecycleScope.launch {
                MaxNotifier.detectChatId(token)
                    .onSuccess { id -> idInput.setText(id); save(); status.text = "✅ ID: $id" }
                    .onFailure { e -> status.text = "❌ ${e.message}" }
            }
        }
        view.findViewById<Button>(R.id.btnMaxTest).setOnClickListener {
            save()
            if (!MaxNotifier.isEnabled(ctx)) { status.text = "Настройте бота"; return@setOnClickListener }
            lifecycleScope.launch {
                MaxNotifier.send(ctx, "✅ <b>I.Tutor подключён к MAX!</b>")
                    .onSuccess { status.text = "✅ Отправлено" }
                    .onFailure { e -> status.text = "❌ ${e.message}" }
            }
        }
        view.findViewById<Button>(R.id.btnMaxPollNow).setOnClickListener {
            save(); BackgroundTasks.runPollNow(ctx)
            status.text = "Проверяем сообщения..."
        }
    }

    // ===== БЕЗОПАСНОСТЬ =====
    private fun setupSecurity(view: View) {
        val ctx = requireContext()
        val swLock = view.findViewById<SwitchCompat>(R.id.switchAppLock)
        val swBio = view.findViewById<SwitchCompat>(R.id.switchBiometric)
        val etPin = view.findViewById<EditText>(R.id.inputPin)
        val status = view.findViewById<TextView>(R.id.tvSecurityStatus)

        swLock.isChecked = AppSettings.lockEnabled(ctx)
        swBio.isChecked = AppSettings.biometricEnabled(ctx)
        etPin.setText(AppSettings.lockPin(ctx))
        etPin.isEnabled = swLock.isChecked
        swBio.isEnabled = swLock.isChecked
        val bioAvailable = BiometricManager.from(ctx).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        ) == BiometricManager.BIOMETRIC_SUCCESS
        status.text = when {
            !swLock.isChecked -> "Блокировка выключена"
            AppSettings.lockPin(ctx).isBlank() -> "⚠️ Задайте PIN"
            !bioAvailable -> "PIN активен, биометрия недоступна"
            else -> "✅ Защита активна"
        }
        swLock.setOnCheckedChangeListener { _, on ->
            AppSettings.setLockEnabled(ctx, on)
            etPin.isEnabled = on; swBio.isEnabled = on
            AppLockManager.resetSession()
            status.text = if (on) "PIN спросит при следующем входе" else "Блокировка выключена"
        }
        swBio.setOnCheckedChangeListener { _, on ->
            AppSettings.setBiometric(ctx, on)
            if (on && !bioAvailable) Toast.makeText(ctx, "Биометрия недоступна", Toast.LENGTH_LONG).show()
        }
        view.findViewById<Button>(R.id.btnSavePin).setOnClickListener {
            val pin = etPin.text.toString().trim()
            if (pin.length !in 4..8 || pin.any { !it.isDigit() }) {
                Toast.makeText(ctx, "PIN: 4–8 цифр", Toast.LENGTH_SHORT).show(); return@setOnClickListener
            }
            AppSettings.setLockPin(ctx, pin)
            AppLockManager.resetSession()
            status.text = "✅ PIN сохранён"
            Toast.makeText(ctx, "PIN сохранён", Toast.LENGTH_SHORT).show()
        }
    }

    // ===== ВИДЖЕТ =====
    private fun setupWidget(view: View) {
        val ctx = requireContext()
        val sw = view.findViewById<SwitchCompat>(R.id.switchWidget)
        val spMode = view.findViewById<Spinner>(R.id.spinnerWidgetMode)
        val status = view.findViewById<TextView>(R.id.tvWidgetStatus)
        val modes = listOf(AppSettings.WIDGET_LESSONS, AppSettings.WIDGET_DEBTORS,
            AppSettings.WIDGET_SUMMARY, AppSettings.WIDGET_AGENDA)
        spMode.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_item,
            modes.map { AppSettings.widgetModeLabel(it) })
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spMode.setSelection(modes.indexOf(AppSettings.widgetMode(ctx)).coerceAtLeast(0))
        sw.isChecked = AppSettings.widgetEnabled(ctx)
        spMode.isEnabled = sw.isChecked
        status.text = "Долгий тап на рабочем столе → Виджеты → I.Tutor"
        sw.setOnCheckedChangeListener { _, on ->
            AppSettings.setWidgetEnabled(ctx, on); spMode.isEnabled = on
        }
        spMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                AppSettings.setWidgetMode(ctx, modes[pos])
                status.text = "Режим: ${AppSettings.widgetModeLabel(modes[pos])}"
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        view.findViewById<Button>(R.id.btnRefreshWidget).setOnClickListener {
            TodayWidgetProvider.refreshAll(ctx)
            Toast.makeText(ctx, "Обновлён", Toast.LENGTH_SHORT).show()
        }
    }

    // ===== БЭКАП =====
    private fun setupBackup(view: View) {
        val ctx = requireContext()
        val status = view.findViewById<TextView>(R.id.tvBackupStatus)
        val autoStatus = view.findViewById<TextView>(R.id.tvAutoBackupStatus)
        val swAuto = view.findViewById<SwitchCompat>(R.id.switchAutoBackup)
        val swCloud = view.findViewById<SwitchCompat>(R.id.switchBackupCloud)
        val swMessenger = view.findViewById<SwitchCompat>(R.id.switchBackupMessenger)
        val swCharging = view.findViewById<SwitchCompat>(R.id.switchBackupCharging)
        val tvKeep = view.findViewById<TextView>(R.id.tvBackupKeep)
        val btnKeep = view.findViewById<Button>(R.id.btnBackupKeep)
        val tvHour = view.findViewById<TextView>(R.id.tvBackupHour)
        val btnHour = view.findViewById<Button>(R.id.btnBackupHour)

        fun renderAuto() {
            tvKeep.text = "${AppSettings.backupKeepCopies(ctx)} копий"
            tvHour.text = "в ${AppSettings.backupHour(ctx)}:00"
            autoStatus.text = AutoBackupManager.statusText(ctx)
        }
        swAuto.isChecked = AppSettings.autoBackupEnabled(ctx)
        swCloud.isChecked = AppSettings.backupToCloud(ctx)
        swMessenger.isChecked = AppSettings.backupToMessenger(ctx)
        swCharging.isChecked = AppSettings.backupOnlyCharging(ctx)
        fun enAuto(on: Boolean) {
            swCloud.isEnabled = on; swMessenger.isEnabled = on; swCharging.isEnabled = on
            tvKeep.isEnabled = on; btnKeep.isEnabled = on; tvHour.isEnabled = on; btnHour.isEnabled = on
        }
        enAuto(swAuto.isChecked); renderAuto()

        swAuto.setOnCheckedChangeListener { _, on ->
            AppSettings.setAutoBackupEnabled(ctx, on); enAuto(on); renderAuto()
        }
        swCloud.setOnCheckedChangeListener { _, on -> AppSettings.setBackupToCloud(ctx, on) }
        swMessenger.setOnCheckedChangeListener { _, on -> AppSettings.setBackupToMessenger(ctx, on) }
        swCharging.setOnCheckedChangeListener { _, on -> AppSettings.setBackupOnlyCharging(ctx, on) }
        btnKeep.setOnClickListener {
            numberDialog("Сколько копий хранить", "Старые копии удаляются автоматически",
                AppSettings.backupKeepCopies(ctx), 1, 30, "копий") { v ->
                AppSettings.setBackupKeepCopies(ctx, v); renderAuto()
            }
        }
        btnHour.setOnClickListener {
            numberDialog("Час запуска", "В каком часу делать бэкап (0–23)",
                AppSettings.backupHour(ctx), 0, 23, "час") { v ->
                AppSettings.setBackupHour(ctx, v); renderAuto()
            }
        }
        view.findViewById<Button>(R.id.btnBackupNow).setOnClickListener {
            autoStatus.text = "Создаём копию..."
            lifecycleScope.launch {
                val r = AutoBackupManager.run(ctx, db, force = true)
                autoStatus.text = when {
                    r.skipped -> "Данные не изменились"
                    r.success -> "✅ ${r.fileName} (${r.sizeKb} КБ)"
                    else -> "❌ ${r.error}"
                }
                renderAuto()
            }
        }
        view.findViewById<Button>(R.id.btnRestoreAuto).setOnClickListener { showAutoBackupList(ctx) }

        view.findViewById<Button>(R.id.btnExportBackup).setOnClickListener {
            status.text = "Готовим бэкап..."
            lifecycleScope.launch {
                try {
                    val json = BackupManager.exportToJson(db)
                    val dir = File(ctx.cacheDir, "backups").apply { mkdirs() }
                    val file = File(dir, BackupManager.fileName())
                    file.writeText(json)
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "I.Tutor — бэкап базы")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    status.text = "✅ ${file.name} (${json.length / 1024} КБ)"
                    startActivity(Intent.createChooser(share, "Сохранить бэкап"))
                } catch (e: Exception) { status.text = "❌ ${e.message}" }
            }
        }
        view.findViewById<Button>(R.id.btnImportBackup).setOnClickListener { pickBackupFile.launch("*/*") }
        view.findViewById<Button>(R.id.btnImportCsv).setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Импорт из другого приложения")
                .setMessage("Поддерживаются CSV-выгрузки:\n• ЯРепетитор\n• Репетитор+\n• Google Calendar\n• любая таблица\n\nКолонки определятся автоматически.")
                .setPositiveButton("Выбрать файл") { _, _ -> pickCsvFile.launch("*/*") }
                .setNegativeButton("Отмена", null).show()
        }
    }

    private fun showAutoBackupList(ctx: Context) {
        val files = AutoBackupManager.listBackups(ctx)
        if (files.isEmpty()) {
            Toast.makeText(ctx, "Автокопий пока нет", Toast.LENGTH_SHORT).show(); return
        }
        val labels = files.map { "${DateFmt.dateTime(it.lastModified())} · ${it.length() / 1024} КБ" }.toTypedArray()
        AlertDialog.Builder(ctx)
            .setTitle("Восстановить из автокопии")
            .setItems(labels) { _, which ->
                val file = files[which]
                AlertDialog.Builder(ctx)
                    .setTitle("Как восстановить?")
                    .setMessage("Файл: ${file.name}")
                    .setPositiveButton("Заменить всё") { _, _ -> restoreAuto(file, true) }
                    .setNeutralButton("Добавить новое") { _, _ -> restoreAuto(file, false) }
                    .setNegativeButton("Отмена", null).show()
            }
            .setNegativeButton("Закрыть", null).show()
    }

    private fun restoreAuto(file: File, replace: Boolean) {
        val ctx = requireContext()
        lifecycleScope.launch {
            try {
                if (replace) backupBeforeMass("restore")
                val msg = AutoBackupManager.restore(ctx, db, file, replace)
                TodayWidgetProvider.refreshAll(ctx)
                AlertDialog.Builder(ctx).setTitle("Восстановлено")
                    .setMessage(msg).setPositiveButton("OK", null).show()
            } catch (e: Exception) {
                Toast.makeText(ctx, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmImport(json: String) {
        val ctx = requireContext()
        val info = try { BackupManager.describe(json) } catch (e: Exception) {
            Toast.makeText(ctx, "Некорректный файл: ${e.message}", Toast.LENGTH_LONG).show(); return
        }
        AlertDialog.Builder(ctx).setTitle("Импорт бэкапа")
            .setMessage("$info\nКак импортировать?")
            .setPositiveButton("Заменить всё") { _, _ -> doImport(json, true) }
            .setNeutralButton("Добавить новое") { _, _ -> doImport(json, false) }
            .setNegativeButton("Отмена", null).show()
    }

    private fun doImport(json: String, replace: Boolean) {
        val ctx = requireContext()
        val status = view?.findViewById<TextView>(R.id.tvBackupStatus)
        status?.text = "Импортируем..."
        lifecycleScope.launch {
            try {
                if (replace) backupBeforeMass("import")
                val r = BackupManager.importFromJson(db, json, replace)
                status?.text = "✅ Учеников ${r.students}, занятий ${r.lessons}, платежей ${r.payments}, ставок ${r.prices}"
                TodayWidgetProvider.refreshAll(ctx)
            } catch (e: Exception) { status?.text = "❌ ${e.message}" }
        }
    }

    // ===== ОБСЛУЖИВАНИЕ =====
    private fun setupMaintenance(view: View) {
        val ctx = requireContext()
        val status = view.findViewById<TextView>(R.id.tvMaintenanceStatus)
        view.findViewById<Button>(R.id.btnScanDb).setOnClickListener {
            status.text = "Проверяем базу..."
            lifecycleScope.launch { status.text = Maintenance.scan(db).asText() }
        }
        view.findViewById<Button>(R.id.btnCleanDb).setOnClickListener {
            AlertDialog.Builder(ctx).setTitle("Очистить мусор?")
                .setMessage("Будут удалены записи без учеников, дубликаты и помеченные на удаление. Сначала делается бэкап.")
                .setPositiveButton("Очистить") { _, _ ->
                    lifecycleScope.launch {
                        backupBeforeMass("clean")
                        val removed = Maintenance.clean(db)
                        status.text = "✅ Удалено: $removed\n\n" + Maintenance.scan(db).asText()
                        TodayWidgetProvider.refreshAll(ctx)
                    }
                }.setNegativeButton("Отмена", null).show()
        }
        view.findViewById<Button>(R.id.btnSafetyCopies).setOnClickListener {
            val copies = SafeBackup.listCopies(ctx)
            if (copies.isEmpty()) {
                Toast.makeText(ctx, "Страховочных копий нет", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val labels = copies.map { "${it.name}\n${DateFmt.dateTime(it.lastModified())} · ${it.length() / 1024} КБ" }.toTypedArray()
            AlertDialog.Builder(ctx)
                .setTitle("Копии перед обновлением")
                .setItems(labels) { _, which ->
                    AlertDialog.Builder(ctx)
                        .setTitle("Восстановить базу?")
                        .setMessage("Текущие данные будут заменены содержимым копии.")
                        .setPositiveButton("Восстановить") { _, _ ->
                            if (SafeBackup.restore(ctx, copies[which])) {
                                Toast.makeText(ctx, "Восстановлено. Перезапустите приложение", Toast.LENGTH_LONG).show()
                                parentFragmentManager.popBackStack()
                            } else Toast.makeText(ctx, "Ошибка восстановления", Toast.LENGTH_LONG).show()
                        }.setNegativeButton("Отмена", null).show()
                }.setNegativeButton("Закрыть", null).show()
        }
    }
}