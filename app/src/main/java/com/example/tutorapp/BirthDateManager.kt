package com.example.tutorapp

import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import com.example.tutorapp.bank.BankNet
import com.example.tutorapp.bank.BankPayPoster
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Дата рождения ученика: та же колонка birth_date, что и на ПК. */
object BirthDateManager {

    private val main = Handler(Looper.getMainLooper())
    private const val PREFS = "itutor_births"
    private const val PENDING = "pending_"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Мгновенное значение из кэша для предзаполнения полей. */
    fun cachedIso(ctx: Context, studentId: Long): String =
        prefs(ctx).getString("b$studentId", "") ?: ""

    /** Освежает кэш из облака и колбэком на главном потоке отдаёт актуальное значение. */
    fun warm(ctx: Context, studentId: Long, onLoaded: (String) -> Unit) {
        thread {
            val v = getBirth(studentId)
            prefs(ctx).edit().putString("b$studentId", v).apply()
            main.post { onLoaded(v) }
        }
    }

    /** Сохраняет дату существующему ученику сразу в облако. */
    fun saveBirth(ctx: Context, studentId: Long, iso: String, onDone: (Boolean) -> Unit) {
        thread {
            val ok = patchBirth(ctx, studentId, iso)
            if (ok) prefs(ctx).edit().putString("b$studentId", iso).apply()
            main.post { onDone(ok) }
        }
    }

    /** Готовое поле ввода для диалогов. */
    fun input(ctx: Context, initialIso: String = ""): EditText = EditText(ctx).apply {
        hint = "Дата рождения (дд.мм.гггг)"
        inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE
        setSingleLine(true)
        setText(toHuman(initialIso))
    }

    /** Для нового ученика: дата применится автоматически после появления облачного id. */
    fun queuePending(ctx: Context, name: String, phone: String, iso: String) {
        if (iso.isBlank()) return
        val key = PENDING + norm(name) + "|" + phone.filter { it.isDigit() }
        prefs(ctx).edit().putString(key, iso).apply()
    }

    /** Применяет отложенные даты к уже синхронизированным ученикам. */
    fun flushPending(ctx: Context) {
        val all = prefs(ctx).all
        val pending = all.filter { it.key.startsWith(PENDING) }
        if (pending.isEmpty()) return
        thread {
            val rows = runCatching {
                val c = URL("${BankNet.URL}/rest/v1/students?select=id,name,last_name,phone,birth_date&limit=500")
                    .openConnection() as HttpURLConnection
                c.requestMethod = "GET"
                c.connectTimeout = 8000
                c.readTimeout = 15000
                c.setRequestProperty("apikey", BankNet.KEY)
                c.setRequestProperty("Authorization", "Bearer ${BankNet.KEY}")
                JSONArray(c.inputStream.bufferedReader().readText())
            }.getOrNull() ?: return@thread

            pending.forEach { (key, value) ->
                val iso = value as? String ?: return@forEach
                val tail = key.removePrefix(PENDING)
                val pName = tail.substringBefore("|")
                val pPhone = tail.substringAfter("|")
                for (i in 0 until rows.length()) {
                    val o = rows.getJSONObject(i)
                    val full = norm(o.optString("name") + " " + o.optString("last_name"))
                    val ph = o.optString("phone").filter { it.isDigit() }
                    val matchByName = pName.isNotBlank() && (full == pName || full.contains(pName) || pName.contains(full))
                    val matchByPhone = pPhone.length >= 10 && ph.length >= 10 && ph.takeLast(10) == pPhone.takeLast(10)
                    if (matchByName || matchByPhone) {
                        val id = o.optLong("id")
                        if (id > 0 && patchBirth(ctx, id, iso)) {
                            prefs(ctx).edit().remove(key).putString("b$id", iso).apply()
                        }
                        break
                    }
                }
            }
        }
    }

    private fun norm(s: String): String =
        s.lowercase().replace('ё', 'е').replace(Regex("[^a-zа-я0-9]+"), " ").trim()

    /** Заголовок пункта меню с возрастом; заодно прогревает кэш и применяет отложенные даты. */
    fun menuTitle(ctx: Context, studentId: Long): String {
        flushPending(ctx)
        thread {
            val v = getBirth(studentId)
            prefs(ctx).edit().putString("b$studentId", v).apply()
        }
        val iso = cachedIso(ctx, studentId)
        val a = age(iso)
        return if (iso.isBlank() || a == null) "🎂 Дата рождения" else "🎂 Дата рождения · $a лет"
    }

    fun show(ctx: Context, studentId: Long, onSaved: () -> Unit) {
        if (!BankNet.ready()) {
            Toast.makeText(ctx, "Не задан ключ облака (bank/BankNet.kt)", Toast.LENGTH_LONG).show()
            return
        }
        flushPending(ctx)
        thread {
            val current = getBirth(studentId)
            prefs(ctx).edit().putString("b$studentId", current).apply()
            main.post {
                val input = input(ctx, current)
                AlertDialog.Builder(ctx)
                    .setTitle("Дата рождения")
                    .setMessage(ageText(current))
                    .setView(input)
                    .setNegativeButton("Отмена", null)
                    .setNeutralButton("Очистить") { _, _ ->
                        saveBirth(ctx, studentId, "") { ok ->
                            Toast.makeText(ctx, if (ok) "Дата очищена" else "Не удалось очистить", Toast.LENGTH_LONG).show()
                            if (ok) onSaved()
                        }
                    }
                    .setPositiveButton("Сохранить") { _, _ ->
                        val raw = input.text.toString().trim()
                        val iso = toIso(raw)
                        if (raw.isNotBlank() && iso == null) {
                            Toast.makeText(ctx, "Дата в формате дд.мм.гггг", Toast.LENGTH_LONG).show()
                            return@setPositiveButton
                        }
                        saveBirth(ctx, studentId, iso ?: "") { ok ->
                            Toast.makeText(
                                ctx,
                                if (ok) "Сохранено. " + ageText(iso ?: "") else "Не удалось сохранить",
                                Toast.LENGTH_LONG
                            ).show()
                            if (ok) onSaved()
                        }
                    }
                    .show()
            }
        }
    }

    private fun ageText(iso: String): String {
        val a = age(iso) ?: return "Возраст не определён"
        return "Возраст: $a лет" + if (a >= 18) " · совершеннолетний" else ""
    }

    fun age(iso: String): Int? {
        if (iso.isBlank()) return null
        val p = iso.split("-")
        if (p.size != 3) return null
        val y = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        val d = p[2].toIntOrNull() ?: return null
        val now = Calendar.getInstance()
        var a = now.get(Calendar.YEAR) - y
        val monthNow = now.get(Calendar.MONTH) + 1
        val dayNow = now.get(Calendar.DAY_OF_MONTH)
        if (monthNow < m || (monthNow == m && dayNow < d)) a--
        return if (a in 0..120) a else null
    }

    fun toHuman(iso: String): String {
        val p = iso.split("-")
        return if (p.size == 3) "${p[2]}.${p[1]}.${p[0]}" else ""
    }

    fun toIso(human: String): String? {
        val p = human.trim().split(Regex("[./\\-]"))
        if (p.size != 3) return null
        val d = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        val y = p[2].toIntOrNull() ?: return null
        if (d !in 1..31 || m !in 1..12 || y !in 1900..2100) return null
        return "%04d-%02d-%02d".format(y, m, d)
    }

    private fun getBirth(studentId: Long): String = runCatching {
        val c = URL("${BankNet.URL}/rest/v1/students?select=birth_date&id=eq.$studentId&limit=1")
            .openConnection() as HttpURLConnection
        c.requestMethod = "GET"
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setRequestProperty("apikey", BankNet.KEY)
        c.setRequestProperty("Authorization", "Bearer ${BankNet.KEY}")
        val arr = JSONArray(c.inputStream.bufferedReader().readText())
        if (arr.length() == 0) "" else arr.getJSONObject(0).optString("birth_date")
    }.getOrDefault("")

    private fun patchBirth(ctx: Context, studentId: Long, iso: String): Boolean = runCatching {
        val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
        val body = JSONObject()
            .put("birth_date", iso)
            .put("updated_at", stamp)
            .put("updated_by", BankPayPoster.deviceTag(ctx))
            .toString()
        val c = URL("${BankNet.URL}/rest/v1/students?id=eq.$studentId")
            .openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setRequestProperty("apikey", BankNet.KEY)
        c.setRequestProperty("Authorization", "Bearer ${BankNet.KEY}")
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        c.setRequestProperty("Prefer", "return=minimal")
        c.outputStream.use { it.write(body.toByteArray()) }
        c.responseCode in 200..299
    }.getOrDefault(false)
}