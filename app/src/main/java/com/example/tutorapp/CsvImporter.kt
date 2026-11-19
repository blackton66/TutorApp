package com.example.tutorapp

import android.content.Context
import android.net.Uri
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Универсальный импорт CSV.
 * Поддерживает выгрузки ЯРепетитор, Репетитор+, Google Calendar, Excel-CSV.
 */
object CsvImporter {

    enum class Field(val label: String, val aliases: List<String>) {
        NONE("— не использовать —", emptyList()),
        STUDENT_NAME("Имя ученика", listOf("ученик", "имя", "name", "student", "фио", "клиент")),
        STUDENT_LAST("Фамилия", listOf("фамилия", "lastname", "last_name", "surname")),
        PHONE("Телефон", listOf("телефон", "phone", "тел", "mobile")),
        PARENT("Родитель", listOf("родитель", "parent", "мама", "папа")),
        PRICE("Ставка", listOf("стоимость", "цена", "price", "ставка", "cost")),
        DATE("Дата", listOf("дата", "date", "день", "start", "начало")),
        TIME("Время", listOf("время", "time", "час")),
        DURATION("Длительность", listOf("длительность", "duration", "минут", "minutes")),
        STATUS("Статус", listOf("статус", "status", "проведено", "state")),
        AMOUNT("Сумма оплаты", listOf("оплата", "сумма", "amount", "платёж", "payment", "внесено")),
        LESSONS_COUNT("Кол-во занятий", listOf("занятий", "количество", "lessons", "count", "уроков")),
        NOTE("Заметка", listOf("заметка", "комментарий", "note", "comment", "примечание", "тема"))
    }

    data class Table(
        val headers: List<String>,
        val rows: List<List<String>>,
        val mapping: MutableMap<Int, Field>,
        val delimiter: Char
    )

    data class Preview(
        val students: Int,
        val lessons: Int,
        val payments: Int,
        val warnings: List<String>
    )

    enum class Mode(val label: String) {
        STUDENTS_ONLY("Только ученики"),
        WITH_LESSONS("Ученики + занятия"),
        ALL("Всё включая оплаты")
    }

    fun read(context: Context, uri: Uri): Table {
        val lines = mutableListOf<String>()
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                var line = reader.readLine()
                while (line != null && lines.size < 20000) {
                    if (line.isNotBlank()) lines.add(line.removePrefix("\uFEFF"))
                    line = reader.readLine()
                }
            }
        }
        if (lines.isEmpty()) throw IllegalArgumentException("Файл пуст")

        val delim = detectDelimiter(lines.first())
        val headers = splitLine(lines.first(), delim).map { it.trim() }
        val rows = lines.drop(1).map { splitLine(it, delim) }
            .filter { row -> row.any { it.isNotBlank() } }

        val mapping = mutableMapOf<Int, Field>()
        headers.forEachIndexed { i, h -> mapping[i] = guessField(h) }
        return Table(headers, rows, mapping, delim)
    }

    private fun detectDelimiter(header: String): Char {
        val candidates = listOf(';', ',', '\t', '|')
        return candidates.maxByOrNull { d -> header.count { it == d } } ?: ';'
    }

    private fun splitLine(line: String, delim: Char): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"'); i++
                    } else inQuotes = !inQuotes
                }
                c == delim && !inQuotes -> { result.add(cur.toString()); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        result.add(cur.toString())
        return result.map { it.trim() }
    }

    private fun guessField(header: String): Field {
        val h = header.lowercase().trim()
        if (h.isBlank()) return Field.NONE
        Field.values().forEach { f ->
            if (f == Field.NONE) return@forEach
            if (f.aliases.any { h.contains(it) }) return f
        }
        return Field.NONE
    }

    fun preview(table: Table): Preview {
        val names = mutableSetOf<String>()
        var lessons = 0
        var payments = 0
        val warnings = mutableListOf<String>()

        val nameIdx = idxOf(table, Field.STUDENT_NAME)
        val lastIdx = idxOf(table, Field.STUDENT_LAST)
        val dateIdx = idxOf(table, Field.DATE)
        val amountIdx = idxOf(table, Field.AMOUNT)
        val priceIdx = idxOf(table, Field.PRICE)

        if (nameIdx == null) warnings.add("Не выбрана колонка «Имя ученика» — импорт невозможен")

        table.rows.forEach { row ->
            val name = buildName(row, nameIdx, lastIdx)
            if (name.isNotBlank()) names.add(name.lowercase())
            if (dateIdx != null && parseDate(row.getOrNull(dateIdx) ?: "") != null) lessons++
            val amount = amountIdx?.let { parseMoney(row.getOrNull(it) ?: "") }
            if (amount != null && amount > 0) payments++
        }

        if (dateIdx == null) warnings.add("Колонка «Дата» не выбрана — занятия не импортируются")
        if (priceIdx == null && amountIdx == null)
            warnings.add("Нет колонок со ставкой/суммой — ученики будут с ценой 0")
        if (names.isEmpty() && nameIdx != null) warnings.add("В файле не найдено ни одного имени")

        return Preview(names.size, lessons, payments, warnings)
    }

    private fun idxOf(table: Table, field: Field): Int? =
        table.mapping.entries.firstOrNull { it.value == field }?.key

    private fun buildName(row: List<String>, nameIdx: Int?, lastIdx: Int?): String {
        val n = nameIdx?.let { row.getOrNull(it)?.trim() } ?: ""
        val l = lastIdx?.let { row.getOrNull(it)?.trim() } ?: ""
        return listOf(n, l).filter { it.isNotBlank() }.joinToString(" ")
    }

    fun parseDate(raw: String): String? {
        val s = raw.trim().substringBefore(" ").substringBefore("T")
        if (s.isBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd", "dd.MM.yyyy", "dd/MM/yyyy", "MM/dd/yyyy",
            "dd.MM.yy", "dd-MM-yyyy", "yyyy/MM/dd", "d MMM yyyy", "dd MMMM yyyy"
        )
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale("ru"))
                fmt.isLenient = false
                val d = fmt.parse(s) ?: continue
                return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d)
            } catch (_: Exception) { }
        }
        s.toDoubleOrNull()?.let { num ->
            if (num in 20000.0..60000.0) {
                val cal = Calendar.getInstance().apply {
                    set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
                    add(Calendar.DAY_OF_YEAR, num.toInt())
                }
                return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
            }
        }
        return null
    }

    fun parseTime(raw: String): String? {
        val s = raw.trim()
        if (s.isBlank()) return null
        Regex("""(\d{1,2})[:.](\d{2})""").find(s)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].toIntOrNull() ?: return null
            var hour = h
            if (s.contains("pm", true) && hour < 12) hour += 12
            if (s.contains("am", true) && hour == 12) hour = 0
            if (hour in 0..23 && min in 0..59)
                return String.format(Locale.US, "%02d:%02d", hour, min)
        }
        return null
    }

    fun parseMoney(raw: String): Double? {
        val cleaned = raw.replace(Regex("[^\\d,.\\-]"), "").replace(",", ".")
        if (cleaned.isBlank()) return null
        return cleaned.toDoubleOrNull()
    }

    fun parseInt(raw: String): Int? = raw.replace(Regex("[^\\d\\-]"), "").toIntOrNull()

    fun parseStatus(raw: String): Int {
        val s = raw.lowercase()
        return when {
            s.contains("провед") || s.contains("done") || s.contains("выполн") ||
                    s.contains("оплач") || s == "1" || s.contains("completed") -> 1
            s.contains("отмен") || s.contains("cancel") || s == "2" -> 2
            s.contains("штраф") || s.contains("поздн") || s == "3" -> 3
            else -> 0
        }
    }

    suspend fun import(db: AppDatabase, table: Table, mode: Mode): Preview {
        val nameIdx = idxOf(table, Field.STUDENT_NAME)
            ?: throw IllegalArgumentException("Не выбрана колонка «Имя ученика»")
        val lastIdx = idxOf(table, Field.STUDENT_LAST)
        val phoneIdx = idxOf(table, Field.PHONE)
        val parentIdx = idxOf(table, Field.PARENT)
        val priceIdx = idxOf(table, Field.PRICE)
        val dateIdx = idxOf(table, Field.DATE)
        val timeIdx = idxOf(table, Field.TIME)
        val durIdx = idxOf(table, Field.DURATION)
        val statusIdx = idxOf(table, Field.STATUS)
        val amountIdx = idxOf(table, Field.AMOUNT)
        val countIdx = idxOf(table, Field.LESSONS_COUNT)
        val noteIdx = idxOf(table, Field.NOTE)

        val existing = db.studentDao().getAllStudentsOnce()
            .associateBy { it.fullName().lowercase() }
        val created = mutableMapOf<String, Long>()
        val now = SyncQueueManager.nowIso()
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())

        var studentsCount = 0
        var lessonsCount = 0
        var paymentsCount = 0
        val warnings = mutableListOf<String>()

        table.rows.forEach { row ->
            val fullName = buildName(row, nameIdx, lastIdx)
            if (fullName.isBlank()) return@forEach
            val key = fullName.lowercase()

            val studentId = created[key] ?: existing[key]?.id ?: run {
                val price = priceIdx?.let { parseMoney(row.getOrNull(it) ?: "") } ?: 0.0
                val parts = fullName.split(" ", limit = 2)
                val newId = db.studentDao().insert(
                    StudentEntity(
                        name = parts[0],
                        lastName = parts.getOrNull(1) ?: "",
                        pricePerLesson = price,
                        phone = phoneIdx?.let { row.getOrNull(it)?.trim() } ?: "",
                        parentName = parentIdx?.let { row.getOrNull(it)?.trim() } ?: "",
                        createdAt = today,
                        updatedAt = now
                    )
                )
                created[key] = newId
                studentsCount++
                newId
            }

            val date = dateIdx?.let { parseDate(row.getOrNull(it) ?: "") }
            if (date != null && mode != Mode.STUDENTS_ONLY) {
                val rawTime = timeIdx?.let { row.getOrNull(it) ?: "" } ?: ""
                val time = parseTime(rawTime)
                    ?: parseTime(dateIdx.let { row.getOrNull(it) ?: "" })
                    ?: "18:00"
                val duration = durIdx?.let { parseInt(row.getOrNull(it) ?: "") } ?: 60
                val status = statusIdx?.let { parseStatus(row.getOrNull(it) ?: "") } ?: 0
                val note = noteIdx?.let { row.getOrNull(it)?.trim() } ?: ""

                val lessonId = db.lessonDao().insertLesson(
                    LessonEntity(
                        studentId = studentId,
                        studentIds = studentId.toString(),
                        date = date,
                        time = time,
                        durationMinutes = duration.coerceIn(5, 600),
                        status = status,
                        note = note,
                        updatedAt = now
                    )
                )
                db.lessonDao().getById(lessonId)?.let { SyncQueueManager.enqueueLesson(db, it) }
                lessonsCount++
            }

            val amount = amountIdx?.let { parseMoney(row.getOrNull(it) ?: "") }
            if (amount != null && amount > 0 && mode == Mode.ALL) {
                val count = countIdx?.let { parseInt(row.getOrNull(it) ?: "") }
                    ?: run {
                        val price = db.studentDao().getStudentById(studentId)?.pricePerLesson ?: 0.0
                        if (price > 0) (amount / price).toInt().coerceAtLeast(1) else 1
                    }
                val pid = db.paymentDao().insert(
                    PaymentEntity(
                        studentId = studentId,
                        amount = amount,
                        lessonsCount = count,
                        type = TopUpDialog.TYPE_CASH,
                        date = date ?: today,
                        comment = "Импорт из файла",
                        updatedAt = now
                    )
                )
                db.paymentDao().getById(pid)?.let { SyncQueueManager.enqueuePayment(db, it) }
                paymentsCount++
            }
        }

        created.values.forEach { id ->
            db.studentDao().getStudentById(id)?.let { SyncQueueManager.enqueueStudent(db, it) }
        }

        BalanceCalculator.recalculateAll(db)
        if (studentsCount == 0 && lessonsCount == 0)
            warnings.add("Ничего не импортировано — проверьте сопоставление колонок")

        return Preview(studentsCount, lessonsCount, paymentsCount, warnings)
    }
}