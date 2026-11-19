package com.example.tutorapp

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Analytics {

    data class Dashboard(
        val incomeMonth: Double,
        val incomePrevMonth: Double,
        val lessonsMonth: Int,
        val hoursMonth: Double,
        val avgCheck: Double,
        val forecastNextMonth: Double,
        val plannedNextMonth: Int,
        val activeStudents: Int,
        val totalDebt: Double,
        val debtorsCount: Int,
        val prepaidTotal: Double,
        val earnedMonth: Double = 0.0
    )

    data class HeatCell(val dayOfWeek: Int, val hour: Int, val count: Int)

    data class LostStudent(
        val student: StudentEntity,
        val lastLessonDate: String?,
        val weeksSilent: Int,
        val remaining: Int
    )

    data class Cohort(
        val monthLabel: String,
        val monthKey: String,
        val total: Int,
        val retention: List<Int?>
    )

    private val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun today(): String = fmt.format(Date())

    private fun monthStart(offset: Int = 0): String {
        val c = Calendar.getInstance().apply {
            add(Calendar.MONTH, offset); set(Calendar.DAY_OF_MONTH, 1)
        }
        return fmt.format(c.time)
    }

    private fun monthEnd(offset: Int = 0): String {
        val c = Calendar.getInstance().apply {
            add(Calendar.MONTH, offset)
            set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
        }
        return fmt.format(c.time)
    }

    /** Стоимость занятия: сначала зафиксированная, иначе по ставке на дату. */
    private suspend fun priceOf(db: AppDatabase, l: LessonEntity, students: Map<Long, StudentEntity>): Double {
        if (l.priceAtDate > 0) return l.priceAtDate
        val parts = l.getStudentIdList().mapNotNull { students[it] }
        if (parts.isEmpty()) return 0.0
        return if (l.isGroup) parts.sumOf { PriceManager.groupPrice(db, it, l.date) }
        else PriceManager.soloPrice(db, parts.first(), l.date)
    }

    suspend fun dashboard(db: AppDatabase): Dashboard {
        BalanceCalculator.recalculateAll(db)

        val students = db.studentDao().getActiveOnce()
        val sMap = students.associateBy { it.id }
        val aliveIds = sMap.keys

        val curFrom = monthStart(0); val curTo = monthEnd(0)
        val prevFrom = monthStart(-1); val prevTo = monthEnd(-1)
        val nextFrom = monthStart(1); val nextTo = monthEnd(1)

        val incomeMonth = db.paymentDao().sumAmountInRange(curFrom, curTo)
        val incomePrev = db.paymentDao().sumAmountInRange(prevFrom, prevTo)

        val lessonsMonth = db.lessonDao().countBillableInRange(curFrom, curTo)
        val hoursMonth = db.lessonDao().sumMinutesInRange(curFrom, curTo) / 60.0

        val conductedThisMonth = db.lessonDao().getRange(curFrom, curTo)
            .filter { it.isBillable() && !it.isPersonalEvent() && it.getStudentIdList().any { id -> id in aliveIds } }
        val earnedMonth = conductedThisMonth.sumOf { priceOf(db, it, sMap) }
        val avgCheck = if (lessonsMonth > 0) earnedMonth / lessonsMonth else 0.0

        val plannedNext = db.lessonDao().getPlannedInRange(nextFrom, nextTo)
            .filter { l -> l.getStudentIdList().any { it in aliveIds } }
        val forecast = plannedNext.sumOf { priceOf(db, it, sMap) }

        val active = students.filter { !it.isArchived }
        val debtors = active.filter { it.remainingLessons() < 0 }
        var totalDebt = 0.0
        debtors.forEach { s ->
            totalDebt += -s.remainingLessons() * PriceManager.soloPrice(db, s, today())
        }
        var prepaid = 0.0
        active.filter { it.remainingLessons() > 0 }.forEach { s ->
            prepaid += s.remainingLessons() * PriceManager.soloPrice(db, s, today())
        }

        return Dashboard(
            incomeMonth, incomePrev, lessonsMonth, hoursMonth, avgCheck,
            forecast, plannedNext.size, active.size, totalDebt, debtors.size, prepaid, earnedMonth
        )
    }

    suspend fun heatmap(db: AppDatabase, weeks: Int = 8): List<HeatCell> {
        val from = Calendar.getInstance().apply { add(Calendar.WEEK_OF_YEAR, -weeks) }
        val lessons = db.lessonDao().getRange(fmt.format(from.time), today())
            .filter { it.status != 2 && !it.isPersonalEvent() }

        val map = mutableMapOf<Pair<Int, Int>, Int>()
        lessons.forEach { l ->
            val dow = try {
                val d = fmt.parse(l.date) ?: return@forEach
                Calendar.getInstance().apply { time = d }.get(Calendar.DAY_OF_WEEK)
            } catch (e: Exception) { return@forEach }
            val hour = l.startMinutes() / 60
            val key = dow to hour
            map[key] = (map[key] ?: 0) + 1
        }
        return map.map { (k, v) -> HeatCell(k.first, k.second, v) }
    }

    suspend fun lostStudents(db: AppDatabase, weeksThreshold: Int = 3): List<LostStudent> {
        val students = db.studentDao().getActiveOnce().filter { !it.isArchived }
        val now = System.currentTimeMillis()
        val todayStr = today()

        return students.mapNotNull { s ->
            val future = db.lessonDao().getPageByStudent(s.id, 200, 0)
                .any { it.status == 0 && it.date >= todayStr }
            if (future) return@mapNotNull null

            val last = db.lessonDao().lastConductedDate(s.id)
            val weeks = if (last == null) 999 else {
                val t = fmt.parse(last)?.time ?: return@mapNotNull null
                ((now - t) / (7L * 24 * 60 * 60 * 1000)).toInt()
            }
            if (weeks >= weeksThreshold) LostStudent(s, last, weeks, s.remainingLessons()) else null
        }.sortedByDescending { it.weeksSilent }
    }

    suspend fun cohorts(db: AppDatabase, monthsBack: Int = 6, horizon: Int = 6): List<Cohort> {
        val result = mutableListOf<Cohort>()
        val now = Calendar.getInstance()

        for (offset in -(monthsBack - 1)..0) {
            val startCal = Calendar.getInstance().apply {
                add(Calendar.MONTH, offset); set(Calendar.DAY_OF_MONTH, 1)
            }
            val endCal = startCal.clone() as Calendar
            endCal.set(Calendar.DAY_OF_MONTH, endCal.getActualMaximum(Calendar.DAY_OF_MONTH))
            val from = fmt.format(startCal.time)
            val to = fmt.format(endCal.time)

            val cohortStudents = db.studentDao().getByCreatedRange(from, to).filter { !it.isDeleted }
            if (cohortStudents.isEmpty()) continue

            val label = SimpleDateFormat("LLL yy", Locale("ru"))
                .format(startCal.time).replaceFirstChar { it.uppercase() }

            // один запрос на весь период вместо N
            val horizonEnd = startCal.clone() as Calendar
            horizonEnd.add(Calendar.MONTH, horizon)
            horizonEnd.set(Calendar.DAY_OF_MONTH, horizonEnd.getActualMaximum(Calendar.DAY_OF_MONTH))
            val allLessons = db.lessonDao().getRange(from, fmt.format(horizonEnd.time))
                .filter { it.isBillable() }
            val byStudent = allLessons.flatMap { l -> l.getStudentIdList().map { it to l.date } }
                .groupBy({ it.first }, { it.second })

            val retention = mutableListOf<Int?>()
            for (step in 0..horizon) {
                val checkCal = startCal.clone() as Calendar
                checkCal.add(Calendar.MONTH, step)
                if (checkCal.after(now) && step > 0) { retention.add(null); continue }

                val cFrom = fmt.format(checkCal.time)
                val cEnd = checkCal.clone() as Calendar
                cEnd.set(Calendar.DAY_OF_MONTH, cEnd.getActualMaximum(Calendar.DAY_OF_MONTH))
                val cTo = fmt.format(cEnd.time)

                val activeCount = cohortStudents.count { s ->
                    byStudent[s.id]?.any { d -> d in cFrom..cTo } == true
                }
                retention.add(activeCount)
            }
            result.add(Cohort(label, from.substring(0, 7), cohortStudents.size, retention))
        }
        return result
    }

    /** Заработано по месяцам с учётом ставок на даты. */
    suspend fun monthlyEarned(db: AppDatabase, months: Int): List<Pair<String, Double>> {
        val students = db.studentDao().getActiveOnce().associateBy { it.id }
        val result = mutableListOf<Pair<String, Double>>()
        for (i in (months - 1) downTo 0) {
            val from = monthStart(-i); val to = monthEnd(-i)
            val label = SimpleDateFormat("MMM", Locale("ru")).format(
                fmt.parse(from) ?: Date()
            ).uppercase()
            val list = db.lessonDao().getRange(from, to).filter { it.isBillable() && !it.isPersonalEvent() }
            result.add(label to list.sumOf { priceOf(db, it, students) })
        }
        return result
    }
}