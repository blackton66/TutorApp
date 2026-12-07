package com.example.tutorapp.bank

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Payer(
    val id: String,
    val studentId: Long,
    val name: String,
    val aliases: List<String>,
    val phone: String,
    val isPrimary: Boolean
)

/** Локальный реестр плательщиков: за одного ученика могут платить несколько человек. */
object PayersStore {

    private const val PREFS = "itutor_payers"
    private const val KEY = "payers"

    fun list(ctx: Context): List<Payer> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Payer(
                    o.optString("id"),
                    o.optLong("student_id"),
                    o.optString("name"),
                    (o.optJSONArray("aliases")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()),
                    o.optString("phone"),
                    o.optBoolean("is_primary")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun save(ctx: Context, items: List<Payer>) {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("student_id", p.studentId)
                    .put("name", p.name)
                    .put("aliases", JSONArray(p.aliases))
                    .put("phone", p.phone)
                    .put("is_primary", p.isPrimary)
            )
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun forStudent(ctx: Context, studentId: Long): List<Payer> =
        list(ctx).filter { it.studentId == studentId }

    fun ensureSeed(ctx: Context, studentId: Long, parentName: String, studentName: String, phone: String) {
        if (forStudent(ctx, studentId).isNotEmpty()) return
        val name = parentName.ifBlank { studentName }
        if (name.isBlank()) return
        save(
            ctx,
            list(ctx) + Payer(newId(), studentId, name, listOf(studentName), phone, true)
        )
    }

    fun add(ctx: Context, studentId: Long, name: String, aliases: List<String>, phone: String, primary: Boolean): Payer {
        val p = Payer(newId(), studentId, name.trim(), aliases.filter { it.isNotBlank() }, phone.trim(), primary)
        save(ctx, list(ctx) + p)
        return p
    }

    fun remove(ctx: Context, id: String) {
        save(ctx, list(ctx).filter { it.id != id })
    }

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(10)

    // ================= СОПОСТАВЛЕНИЕ =================

    fun norm(s: String): String =
        s.lowercase().replace('ё', 'е')
            .replace(Regex("[^a-zа-я0-9]+"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun tokens(s: String): Set<String> = norm(s).split(" ").filter { it.length > 2 }.toSet()

    fun match(ctx: Context, sender: String, phone: String = ""): Payer? {
        val items = list(ctx)
        val pd = phone.filter { it.isDigit() }
        if (pd.length >= 10) {
            items.firstOrNull { p ->
                val x = p.phone.filter { it.isDigit() }
                x.length >= 10 && (x.endsWith(pd.takeLast(10)) || pd.endsWith(x.takeLast(10)))
            }?.let { return it }
        }
        val sn = norm(sender)
        val st = tokens(sender)
        if (sn.isBlank()) return null
        return items.map { p ->
            val names = listOf(p.name) + p.aliases
            var best = 0
            names.forEach { n ->
                val nn = norm(n); val nt = tokens(n)
                when {
                    nn == sn -> best = maxOf(best, 100)
                    nn.contains(sn) || sn.contains(nn) -> best = maxOf(best, 75)
                    nt.size >= 2 && st.size >= 2 && nt.intersect(st).size >= 2 -> best = maxOf(best, 65)
                }
            }
            p to best
        }.filter { it.second >= 60 }.maxByOrNull { it.second }?.first
    }

    fun primaryFor(ctx: Context, studentId: Long): Payer? {
        val l = forStudent(ctx, studentId)
        return l.firstOrNull { it.isPrimary } ?: l.firstOrNull()
    }
}