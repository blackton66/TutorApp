package com.example.tutorapp.bank

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.example.tutorapp.UiKit
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Экран «Оплата из пуша» в общем стиле приложения + тонкая настройка ловли. */
class BankPushActivity : Activity() {

    private data class S(val id: Long, val name: String, val parent: String, val phone: String, val archived: Boolean)

    private lateinit var pushInput: EditText
    private lateinit var amountInput: TextView
    private lateinit var dateInput: TextView
    private lateinit var lessonsInput: TextView
    private lateinit var newPayerInput: TextView
    private lateinit var preview: TextView
    private lateinit var studentSpinner: Spinner
    private lateinit var payerSpinner: Spinner
    private lateinit var newPayerCheck: CheckBox
    private lateinit var listenerBtn: TextView
    private lateinit var card: LinearLayout

    private var students = listOf<S>()
    private var parsed: ParsedPush? = null
    private var isCash = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawableResource(android.R.color.transparent)

        card = UiKit.card(this)
        card.addView(UiKit.screenTitle(this, "💳 Оплата из пуша"))
        card.addView(TextView(this).apply {
            text = "Вставьте уведомление банка — сумма, плательщик и ученик подставятся сами."
            textSize = 12f
            setTextColor(UiKit.textHint(this@BankPushActivity))
            setPadding(0, 0, 0, UiKit.dp(this@BankPushActivity, 12))
        })

        // ---------- ПУШ ----------
        card.addView(UiKit.sectionTitle(this, "Текст поступления"))
        pushInput = EditText(this).apply {
            hint = "Текст пуша или SMS о поступлении"
            textSize = 14f
            minLines = 2
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = UiKit.roundedInt(UiKit.fieldBg(this@BankPushActivity), 12, this@BankPushActivity)
            setPadding(
                UiKit.dp(this@BankPushActivity, 12), UiKit.dp(this@BankPushActivity, 10),
                UiKit.dp(this@BankPushActivity, 12), UiKit.dp(this@BankPushActivity, 10)
            )
            setTextColor(UiKit.textMain(this@BankPushActivity))
        }
        card.addView(pushInput)
        pushInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                applyParse(BankPushParser.parse(s?.toString().orEmpty()))
            }
        })

        val pasteRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(this@BankPushActivity, 8) }
        }
        pasteRow.addView(UiKit.secondaryButton(this, "📋 Вставить из буфера") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            pushInput.setText(cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty())
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(pasteRow)

        preview = TextView(this).apply {
            textSize = 13f
            setTextColor(UiKit.accent(this@BankPushActivity))
            setPadding(0, UiKit.dp(this@BankPushActivity, 8), 0, UiKit.dp(this@BankPushActivity, 4))
        }
        card.addView(preview)

        // ---------- ОПЛАТА ----------
        card.addView(UiKit.sectionTitle(this, "Оплата"))
        val (amountRow, amountField, _) = UiKit.fieldRow(
            this, android.R.drawable.ic_menu_gallery, "Сумма, ₽",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, suffix = "₽"
        )
        amountInput = amountField
        card.addView(amountRow)

        val (dateRow, dateField, _) = UiKit.fieldRow(
            this, android.R.drawable.ic_menu_today, "Дата (дд.мм.гггг)",
            InputType.TYPE_CLASS_DATETIME,
            initial = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date())
        )
        dateInput = dateField
        card.addView(dateRow)

        val (lessonsRow, lessonsField, _) = UiKit.fieldRow(
            this, android.R.drawable.ic_menu_agenda, "Занятий (0 = только деньги)",
            InputType.TYPE_CLASS_NUMBER, initial = "0"
        )
        lessonsInput = lessonsField
        card.addView(lessonsRow)

        card.addView(spinnerLabel("Ученик"))
        studentSpinner = styledSpinner()
        card.addView(studentSpinner)
        studentSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) { refreshPayers() }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        card.addView(spinnerLabel("Плательщик"))
        payerSpinner = styledSpinner()
        card.addView(payerSpinner)

        newPayerCheck = CheckBox(this).apply {
            text = "Добавить нового плательщика"
            textSize = 13f
            setTextColor(UiKit.textMain(this@BankPushActivity))
        }
        card.addView(newPayerCheck)

        val (newPayerRow, newPayerField, _) = UiKit.fieldRow(
            this, android.R.drawable.ic_menu_myplaces, "Имя нового плательщика",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        )
        newPayerInput = newPayerField
        card.addView(newPayerRow)

        val typeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(this@BankPushActivity, 6) }
        }
        val transferBtn = typeChip("Перевод", true)
        val cashBtn = typeChip("Наличные", false)
        transferBtn.setOnClickListener { isCash = false; paintChips(transferBtn, cashBtn) }
        cashBtn.setOnClickListener { isCash = true; paintChips(transferBtn, cashBtn) }
        typeRow.addView(transferBtn); typeRow.addView(cashBtn)
        card.addView(typeRow)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(this@BankPushActivity, 14) }
        }
        btnRow.addView(UiKit.primaryButton(this, "Создать оплату") { save() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginEnd = UiKit.dp(this@BankPushActivity, 10) }
        })
        btnRow.addView(UiKit.secondaryButton(this, "Закрыть") { finish() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(btnRow)

        // ---------- АВТОМАТИКА И ЛОВЛЯ ----------
        card.addView(UiKit.sectionTitle(this, "Ловля пушей и SMS"))

        listenerBtn = UiKit.secondaryButton(this, "") {
            if (BankPushPermissions.isListenerEnabled(this@BankPushActivity)) {
                Toast.makeText(this@BankPushActivity, "Доступ к уведомлениям уже выдан", Toast.LENGTH_SHORT).show()
            } else {
                BankPushPermissions.openListenerSettings(this@BankPushActivity)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = UiKit.dp(this@BankPushActivity, 8) }
        }
        card.addView(listenerBtn)

        card.addView(UiKit.secondaryButton(this, "❓ Не открывается доступ — инструкция") {
            showAccessHelp()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = UiKit.dp(this@BankPushActivity, 10) }
        })

        card.addView(switchRow("Строго только банки из списка", BankPushSettings.strictPackages(this)) {
            BankPushSettings.setStrictPackages(this, it)
        })
        card.addView(switchRow("Принимать SMS о поступлении", BankPushSettings.smsEnabled(this)) {
            BankPushSettings.setSmsEnabled(this, it)
        })
        card.addView(switchRow("Создавать оплату автоматически", BankPushSettings.autoCreate(this)) {
            BankPushSettings.setAutoCreate(this, it)
        })

        val (minRow, minField, _) = UiKit.fieldRow(
            this, android.R.drawable.ic_menu_gallery, "Минимальная сумма, ₽ (0 = любая)",
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = fmtNum(BankPushSettings.minAmount(this))
        )
        card.addView(minRow)

        card.addView(listEditor(
            "Пакеты банков (через запятую)",
            BankPushSettings.packages(this).joinToString(", "),
        ) { BankPushSettings.setPackages(this, it) })

        card.addView(listEditor(
            "Ключевые слова поступления",
            BankPushSettings.keywords(this).joinToString(", "),
        ) { BankPushSettings.setKeywords(this, it) })

        card.addView(listEditor(
            "Игнорировать, если есть слова",
            BankPushSettings.ignoreWords(this).joinToString(", "),
        ) { BankPushSettings.setIgnoreWords(this, it) })

        card.addView(UiKit.secondaryButton(this, "Сбросить списки к стандартным") {
            BankPushSettings.resetDefaults(this)
            recreate()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(this@BankPushActivity, 8) }
        })

        setContentView(ScrollView(this).apply {
            addView(card); isVerticalScrollBarEnabled = false
        })
        window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        refreshListenerState()
        BankPushPermissions.requestNotifications(this, 778)
        intent?.getStringExtra("push_text")?.let { pushInput.setText(it) }
        loadStudents()
    }

    override fun onResume() {
        super.onResume()
        if (::listenerBtn.isInitialized) refreshListenerState()
    }

    // ================= ИНСТРУКЦИЯ ПО ДОСТУПУ =================

    private fun showAccessHelp() {
        AlertDialog.Builder(this)
            .setTitle("Как разрешить доступ к уведомлениям")
            .setMessage(
                "Android ограничивает доступ для приложений, установленных не из Play Store.\n\n" +
                        "1. Нажмите «Открыть карточку приложения» ниже.\n" +
                        "2. В карточке нажмите ⋮ (три точки) сверху → «Разрешить ограниченные настройки» " +
                        "(может попросить PIN или отпечаток). Если пункта нет — ограничение уже снято.\n" +
                        "3. Вернитесь в I.Tutor → «Оплата из пуша» → «Разрешить доступ к уведомлениям».\n" +
                        "4. Включите тумблер I.Tutor в списке слушателей.\n\n" +
                        "На Xiaomi/HyperOS путь тот же: Настройки → Приложения → Все приложения → I.Tutor → ⋮."
            )
            .setPositiveButton("Открыть карточку приложения") { _, _ ->
                BankPushPermissions.openAppDetails(this)
            }
            .setNegativeButton("Закрыть", null)
            .show()
    }

    // ================= ВИДЖЕТЫ =================

    private fun spinnerLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(UiKit.textHint(this@BankPushActivity))
        setPadding(0, UiKit.dp(this@BankPushActivity, 10), 0, UiKit.dp(this@BankPushActivity, 2))
    }

    private fun styledSpinner() = Spinner(this).apply {
        background = UiKit.roundedInt(UiKit.fieldBg(this@BankPushActivity), 12, this@BankPushActivity)
        setPadding(UiKit.dp(this@BankPushActivity, 8), 0, UiKit.dp(this@BankPushActivity, 8), 0)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun typeChip(text: String, selected: Boolean) = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = 13f
        setPadding(0, UiKit.dp(this@BankPushActivity, 10), 0, UiKit.dp(this@BankPushActivity, 10))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = UiKit.dp(this@BankPushActivity, 6) }
        tag = selected
        paintChip(this)
    }

    private fun paintChip(v: TextView) {
        val on = v.tag == true
        v.setTextColor(if (on) android.graphics.Color.WHITE else UiKit.accent(this))
        v.background = if (on) UiKit.roundedInt(UiKit.accent(this), 12, this)
        else UiKit.outlined(12, UiKit.accent(this), this)
    }

    private fun paintChips(a: TextView, b: TextView) {
        a.tag = true; b.tag = false
        paintChip(a); paintChip(b)
    }

    private fun switchRow(label: String, initial: Boolean, onChange: (Boolean) -> Unit) =
        CheckBox(this).apply {
            text = label
            textSize = 13f
            isChecked = initial
            setTextColor(UiKit.textMain(this@BankPushActivity))
            setOnCheckedChangeListener { _, on -> onChange(on) }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

    private fun listEditor(
        label: String,
        initial: String,
        onSave: (Set<String>) -> Unit
    ): LinearLayout {
        val ctx = this
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(ctx, 10) }
        }
        box.addView(TextView(ctx).apply {
            text = label
            textSize = 12f
            setTextColor(UiKit.textHint(ctx))
        })
        val input = EditText(ctx).apply {
            setText(initial)
            textSize = 12f
            minLines = 2
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            background = UiKit.roundedInt(UiKit.fieldBg(ctx), 12, ctx)
            setTextColor(UiKit.textMain(ctx))
            setPadding(UiKit.dp(ctx, 10), UiKit.dp(ctx, 8), UiKit.dp(ctx, 10), UiKit.dp(ctx, 8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(ctx, 4) }
        }
        box.addView(input)
        box.addView(UiKit.secondaryButton(ctx, "Сохранить список") {
            val set = input.text.toString()
                .split(Regex("[,;\n]"))
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toSet()
            if (set.isEmpty()) {
                Toast.makeText(ctx, "Список не может быть пустым", Toast.LENGTH_SHORT).show()
                return@secondaryButton
            }
            onSave(set)
            Toast.makeText(ctx, "Сохранено: ${set.size} элем.", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = UiKit.dp(ctx, 6) }
        })
        return box
    }

    private fun refreshListenerState() {
        listenerBtn.text = if (BankPushPermissions.isListenerEnabled(this))
            "🔔 Пуши слушаются: доступ выдан"
        else
            "🔔 Разрешить доступ к уведомлениям"
    }

    // ================= ЛОГИКА =================

    private fun currentStudent(): S? =
        studentSpinner.selectedItemPosition.takeIf { it in students.indices }?.let { students[it] }

    private fun refreshPayers() {
        val s = currentStudent() ?: return
        PayersStore.ensureSeed(this, s.id, s.parent, s.name, s.phone)
        val payers = PayersStore.forStudent(this, s.id)
        payerSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            payers.map { it.name + if (it.isPrimary) " ★" else "" }
        )
    }

    private fun applyParse(p: ParsedPush?) {
        parsed = p
        if (p == null) {
            preview.text = ""
            return
        }
        amountInput.setText(p.amount.toInt().toString())
        val matched = PayersStore.match(this, p.sender)
        if (matched != null) {
            val idx = students.indexOfFirst { it.id == matched.studentId }
            if (idx >= 0) studentSpinner.setSelection(idx)
            newPayerCheck.isChecked = false
            preview.text = "Распознано: ${p.amount.toInt()} ₽ · ${matched.name}"
        } else {
            newPayerInput.setText(p.sender)
            preview.text = "Распознано: ${p.amount.toInt()} ₽ · отправитель «${p.sender}» не найден — будет добавлен"
        }
    }

    private fun loadStudents() {
        if (!BankNet.ready()) {
            preview.text = "Не задан ключ облака: откройте bank/BankNet.kt и вставьте KEY."
            return
        }
        thread {
            val list = mutableListOf<S>()
            runCatching {
                val c = java.net.URL("${BankNet.URL}/rest/v1/students?select=id,name,last_name,parent_name,phone,is_archived,is_deleted&order=id.asc")
                    .openConnection() as java.net.HttpURLConnection
                c.requestMethod = "GET"
                c.connectTimeout = 8000
                c.readTimeout = 15000
                c.setRequestProperty("apikey", BankNet.KEY)
                c.setRequestProperty("Authorization", "Bearer ${BankNet.KEY}")
                val arr = JSONArray(c.inputStream.bufferedReader().readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optBoolean("is_deleted")) continue
                    list.add(
                        S(
                            o.optLong("id"),
                            (o.optString("name") + " " + o.optString("last_name")).trim(),
                            o.optString("parent_name"),
                            o.optString("phone"),
                            o.optBoolean("is_archived")
                        )
                    )
                }
            }
            runOnUiThread {
                students = list.filter { !it.archived }
                studentSpinner.adapter = ArrayAdapter(
                    this, android.R.layout.simple_spinner_dropdown_item,
                    students.map { it.name }
                )
                refreshPayers()
            }
        }
    }

    private fun save() {
        if (!BankNet.ready()) {
            Toast.makeText(this, "Сначала вставьте ключ в bank/BankNet.kt", Toast.LENGTH_LONG).show()
            return
        }
        val s = currentStudent()
        val amount = amountInput.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
        val dateIso = parseDate(dateInput.text.toString())
        val lessons = lessonsInput.text.toString().toIntOrNull() ?: 0
        if (s == null || amount <= 0 || dateIso == null) {
            Toast.makeText(this, "Проверьте ученика, сумму и дату", Toast.LENGTH_LONG).show()
            return
        }
        val payers = PayersStore.forStudent(this, s.id)
        val payerName = if (newPayerCheck.isChecked && newPayerInput.text.isNotBlank()) {
            PayersStore.add(this, s.id, newPayerInput.text.toString(), listOf(parsed?.sender ?: ""), "", payers.isEmpty()).name
        } else {
            val idx = payerSpinner.selectedItemPosition
            payers.getOrNull(idx)?.name ?: s.parent.ifBlank { s.name }
        }
        val cardTail = parsed?.cardTail?.let { " · карта *$it" }.orEmpty()
        val comment = "Плательщик: $payerName$cardTail · из пуша"
        val type = if (isCash) "CASH" else "TRANSFER"

        thread {
            val ok = BankPayPoster.post(this, s.id, amount, lessons, type, dateIso, comment)
            runOnUiThread {
                Toast.makeText(
                    this,
                    if (ok) "Оплата создана: ${amount.toInt()} ₽ · ${s.name}" else "Не удалось сохранить",
                    Toast.LENGTH_LONG
                ).show()
                if (ok) finish()
            }
        }
    }

    private fun parseDate(s: String): String? {
        val p = s.trim().split(Regex("[./-]"))
        if (p.size != 3) return null
        val d = p[0].toIntOrNull(); val m = p[1].toIntOrNull(); val y = p[2].toIntOrNull()
        if (d == null || m == null || y == null) return null
        return "%04d-%02d-%02d".format(y, m, d)
    }

    private fun fmtNum(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, BankPushActivity::class.java))
        }
    }
}