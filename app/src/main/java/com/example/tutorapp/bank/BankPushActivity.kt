package com.example.tutorapp.bank

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class BankPushActivity : Activity() {

    private data class S(
        val id: Long,
        val name: String,
        val parent: String,
        val phone: String,
        val archived: Boolean
    )

    private lateinit var pushInput: EditText
    private lateinit var amountInput: EditText
    private lateinit var dateInput: EditText
    private lateinit var lessonsInput: EditText
    private lateinit var newPayerInput: EditText
    private lateinit var preview: TextView
    private lateinit var studentSpinner: Spinner
    private lateinit var payerSpinner: Spinner
    private lateinit var newPayerCheck: CheckBox
    private lateinit var cashRadio: RadioButton
    private lateinit var root: LinearLayout
    private var students = listOf<S>()
    private var parsed: ParsedPush? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val dp = resources.displayMetrics.density
        fun d(v: Int) = (v * dp).toInt()

        val scroll = ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(16), d(16), d(16), d(16))
        }
        scroll.addView(root)
        setContentView(scroll)

        root.addView(
            TextView(this).apply {
                text = "Оплата из банковского пуша"
                textSize = 19f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, d(6))
            }
        )
        root.addView(
            TextView(this).apply {
                text = "Вставьте уведомление банка — сумма, плательщик и ученик подставятся сами."
                textSize = 12f
                setPadding(0, 0, 0, d(12))
            }
        )

        pushInput = EditText(this).apply {
            hint = "Текст пуша / SMS о поступлении"
            textSize = 14f
            minLines = 2
            gravity = Gravity.TOP
        }
        root.addView(pushInput)
        pushInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                applyParse(BankPushParser.parse(s?.toString().orEmpty()))
            }
        })

        val pasteRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(pasteRow)
        pasteRow.addView(
            Button(this).apply {
                text = "Вставить из буфера"
                textSize = 13f
                isAllCaps = false
                setOnClickListener {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    pushInput.setText(text)
                }
            }
        )

        preview = TextView(this).apply {
            textSize = 13f
            setPadding(0, d(8), 0, d(8))
        }
        root.addView(preview)

        amountInput = EditText(this).apply { hint = "Сумма, ₽"; textSize = 14f; setSingleLine(true) }
        root.addView(amountInput)

        dateInput = EditText(this).apply { hint = "Дата (дд.мм.гггг)"; textSize = 14f; setSingleLine(true) }
        dateInput.setText(SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date()))
        root.addView(dateInput)

        lessonsInput = EditText(this).apply { hint = "Занятий (0 = только деньги)"; textSize = 14f; setSingleLine(true) }
        lessonsInput.setText("0")
        root.addView(lessonsInput)

        root.addView(
            TextView(this).apply { text = "Ученик"; textSize = 13f; setPadding(0, d(10), 0, d(2)) }
        )
        studentSpinner = Spinner(this)
        root.addView(studentSpinner)
        studentSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                refreshPayers()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        root.addView(
            TextView(this).apply { text = "Плательщик"; textSize = 13f; setPadding(0, d(10), 0, d(2)) }
        )
        payerSpinner = Spinner(this)
        root.addView(payerSpinner)

        newPayerCheck = CheckBox(this).apply { text = "Добавить нового плательщика"; textSize = 13f }
        root.addView(newPayerCheck)

        newPayerInput = EditText(this).apply { hint = "Имя нового плательщика"; textSize = 14f; setSingleLine(true) }
        root.addView(newPayerInput)

        val rg = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val transferRadio = RadioButton(this).apply { text = "Перевод"; isChecked = true; textSize = 13f }
        cashRadio = RadioButton(this).apply { text = "Наличные"; textSize = 13f }
        rg.addView(transferRadio)
        rg.addView(cashRadio)
        root.addView(rg)

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(btnRow)
        btnRow.addView(
            Button(this).apply {
                text = "Создать оплату"
                textSize = 14f
                isAllCaps = false
                setOnClickListener { save() }
            }
        )
        btnRow.addView(
            Button(this).apply {
                text = "Закрыть"
                textSize = 14f
                isAllCaps = false
                setOnClickListener { finish() }
            }
        )

        val autoCheck = CheckBox(this).apply {
            text = "Создавать оплату автоматически, без подтверждения"
            textSize = 13f
            isChecked = BankPushIntake.autoCreate(this@BankPushActivity)
            setOnCheckedChangeListener { _, on ->
                BankPushIntake.setAutoCreate(this@BankPushActivity, on)
            }
        }
        root.addView(autoCheck)

        listenerBtn = Button(this).apply {
            textSize = 13f
            isAllCaps = false
            setOnClickListener {
                if (BankPushPermissions.isListenerEnabled(this@BankPushActivity)) {
                    Toast.makeText(this@BankPushActivity, "Доступ к уведомлениям уже выдан", Toast.LENGTH_SHORT).show()
                } else {
                    BankPushPermissions.openListenerSettings(this@BankPushActivity)
                }
            }
        }
        root.addView(listenerBtn)

        val smsBtn = Button(this).apply {
            text = "Разрешить приём SMS"
            textSize = 13f
            isAllCaps = false
            setOnClickListener { BankPushPermissions.requestSms(this@BankPushActivity, 777) }
        }
        root.addView(smsBtn)

        refreshListenerState()
        BankPushPermissions.requestNotifications(this, 778)
        intent?.getStringExtra("push_text")?.let { pushInput.setText(it) }

        loadStudents()
    }

    private lateinit var listenerBtn: Button

    private fun refreshListenerState() {
        listenerBtn.text = if (BankPushPermissions.isListenerEnabled(this))
            "🔔 Пуши слушаются: доступ выдан"
        else
            "🔔 Разрешить доступ к уведомлениям"
    }

    override fun onResume() {
        super.onResume()
        if (::listenerBtn.isInitialized) refreshListenerState()
    }

    // ================= Логика =================

    private fun currentStudent(): S? =
        studentSpinner.selectedItemPosition.takeIf { it in students.indices }?.let { students[it] }

    private fun refreshPayers() {
        val s = currentStudent() ?: return
        PayersStore.ensureSeed(this, s.id, s.parent, s.name, s.phone)
        val payers = PayersStore.forStudent(this, s.id)
        payerSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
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
                val conn = openGet("students?select=id,name,last_name,parent_name,phone,is_archived,is_deleted&order=id.asc")
                val body = conn.inputStream.bufferedReader().readText()
                val arr = JSONArray(body)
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
                    this,
                    android.R.layout.simple_spinner_dropdown_item,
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
        val card = parsed?.cardTail?.let { " · карта *$it" }.orEmpty()
        val comment = "Плательщик: $payerName$card · из пуша"
        val type = if (cashRadio.isChecked) "CASH" else "TRANSFER"

        thread {
            val ok = postPayment(s.id, amount, lessons, type, dateIso, comment)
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
        val p = s.trim().split(Regex("[./\\-]"))
        if (p.size != 3) return null
        val d = p[0].toIntOrNull()
        val m = p[1].toIntOrNull()
        val y = p[2].toIntOrNull()
        if (d == null || m == null || y == null) return null
        return "%04d-%02d-%02d".format(y, m, d)
    }

    // ================= Облако =================

    private fun openGet(path: String): HttpURLConnection {
        val c = URL("${BankNet.URL}/rest/v1/$path").openConnection() as HttpURLConnection
        c.requestMethod = "GET"
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setRequestProperty("apikey", BankNet.KEY)
        c.setRequestProperty("Authorization", "Bearer ${BankNet.KEY}")
        return c
    }

    private fun deviceTag(): String =
        getSharedPreferences("itutor_device", MODE_PRIVATE).getString("tag", null)
            ?: ("Android-" + android.os.Build.MODEL).also {
                getSharedPreferences("itutor_device", MODE_PRIVATE).edit().putString("tag", it).apply()
            }

    private fun postPayment(
        studentId: Long,
        amount: Double,
        lessons: Int,
        type: String,
        date: String,
        comment: String
    ): Boolean = runCatching {
        val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
        val body = JSONObject()
            .put("student_id", studentId)
            .put("amount", amount)
            .put("lessons_count", lessons)
            .put("type", type)
            .put("date", date)
            .put("comment", comment)
            .put("kind", "PAYMENT")
            .put("refund_of_id", 0)
            .put("reason", "")
            .put("valid_until", "")
            .put("expired_lessons", 0)
            .put("is_deleted", false)
            .put("updated_at", stamp)
            .put("updated_by", deviceTag())
            .toString()

        val c = URL("${BankNet.URL}/rest/v1/payments").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setRequestProperty("apikey", BankNet.KEY)
        c.setRequestProperty("Authorization", "Bearer ${BankNet.KEY}")
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("Prefer", "return=minimal")
        c.outputStream.use { it.write("[$body]".toByteArray()) }
        c.responseCode in 200..299
    }.getOrDefault(false)

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, BankPushActivity::class.java))
        }
    }
}