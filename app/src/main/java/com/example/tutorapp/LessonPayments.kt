package com.example.tutorapp

/**
 * Привязка «оплата ↔ конкретное занятие и конкретный ученик».
 *
 * Связь хранится меткой [L<lessonId>] в поле comment платежа.
 * Почему так, а не новой колонкой:
 *  • не трогаем схему Room (версия остаётся 16) — нет риска миграции;
 *  • comment уже синхронизируется с Supabase и попадает в JSON-бэкап;
 *  • откат — мягкое удаление платежа (isDeleted), баланс пересчитывается сам.
 *
 * Сумма платежа = ЛИЧНАЯ доля ученика (PriceManager.lessonPriceForStudent),
 * поэтому в группе с одного человека списывается его ставка, а не итог занятия.
 */
object LessonPayments {

    private val TAG_RE = Regex("""\[L(\d+)]""")

    /** Метка занятия для поля comment. */
    fun tag(lessonId: Long): String = "[L$lessonId]"

    /** id занятия из комментария платежа (0 = платёж не привязан к занятию). */
    fun lessonIdOf(comment: String): Long =
        TAG_RE.find(comment)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

    /** Комментарий без служебной метки — для показа человеку. */
    fun cleanComment(comment: String): String =
        comment.replace(TAG_RE, "").trim().trimEnd('·', '-', ' ').trim()

    fun key(lessonId: Long, studentId: Long): String = "$lessonId:$studentId"

    /** Платёж, которым закрыто участие ученика в занятии (null = не оплачено). */
    suspend fun paymentFor(db: AppDatabase, lessonId: Long, studentId: Long): PaymentEntity? {
        if (lessonId <= 0 || studentId <= 0) return null
        return db.paymentDao().getPaymentsByStudentOnce(studentId)
            .firstOrNull { !it.isDeleted && !it.isRefund() && lessonIdOf(it.comment) == lessonId }
    }

    suspend fun isPaid(db: AppDatabase, lessonId: Long, studentId: Long): Boolean =
        paymentFor(db, lessonId, studentId) != null

    /**
     * Карта оплат для списка занятий: ключ "lessonId:studentId" → платёж.
     * Один поход в БД на ученика, дальше всё в памяти — списки не тормозят.
     */
    suspend fun paidMap(db: AppDatabase, lessons: List<LessonEntity>): Map<String, PaymentEntity> {
        val studentIds = lessons.flatMap { it.getStudentIdList() }.distinct()
        if (studentIds.isEmpty()) return emptyMap()
        val result = HashMap<String, PaymentEntity>()
        studentIds.forEach { sid ->
            db.paymentDao().getPaymentsByStudentOnce(sid)
                .filter { !it.isDeleted && !it.isRefund() }
                .forEach { p ->
                    val lid = lessonIdOf(p.comment)
                    if (lid > 0) {
                        val k = key(lid, sid)
                        if (!result.containsKey(k)) result[k] = p
                    }
                }
        }
        return result
    }

    /** Сколько стоит участие ученика в занятии (его личная доля). */
    suspend fun priceFor(db: AppDatabase, lesson: LessonEntity, studentId: Long): Double =
        PriceManager.lessonPriceForStudent(db, lesson, studentId)

    /**
     * Отметить «оплачено»: создаёт платёж на 1 занятие по личной ставке.
     * Повторный вызов не плодит дубли — возвращает id уже существующего платежа.
     * Возвращает 0, если отметить нельзя (личное событие / ученик не в составе).
     */
    suspend fun markPaid(
        db: AppDatabase,
        lesson: LessonEntity,
        student: StudentEntity,
        type: String = TopUpDialog.TYPE_CASH
    ): Long {
        if (lesson.isPersonalEvent()) return 0L
        if (student.id !in lesson.getStudentIdList()) return 0L
        paymentFor(db, lesson.id, student.id)?.let { return it.id }

        val amount = PriceManager.lessonPriceForStudent(db, lesson, student.id)
        val payment = PaymentEntity(
            studentId = student.id,
            amount = amount,
            lessonsCount = 1,
            type = type,
            date = lesson.date,
            comment = "Занятие ${lesson.date} ${lesson.time} ${tag(lesson.id)}",
            updatedAt = SyncQueueManager.nowIso(),
            kind = "PAYMENT"
        )
        val id = db.paymentDao().insert(payment)
        db.paymentDao().getById(id)?.let { SyncQueueManager.enqueuePayment(db, it) }
        BalanceCalculator.recalculate(db, student)
        return id
    }

    /** Снять «оплачено»: мягко удаляем привязанный платёж и пересчитываем баланс. */
    suspend fun unmarkPaid(db: AppDatabase, lessonId: Long, studentId: Long): Boolean {
        val p = paymentFor(db, lessonId, studentId) ?: return false
        db.paymentDao().markDeleted(p.id, SyncQueueManager.nowIso())
        db.paymentDao().getById(p.id)?.let { SyncQueueManager.enqueuePayment(db, it) }
        db.studentDao().getStudentById(studentId)?.let { BalanceCalculator.recalculate(db, it) }
        return true
    }

    /** Переключатель для кнопки в списке: было оплачено → снять, не было → отметить. */
    suspend fun toggle(
        db: AppDatabase,
        lesson: LessonEntity,
        student: StudentEntity,
        type: String = TopUpDialog.TYPE_CASH
    ): Boolean {
        val wasPaid = isPaid(db, lesson.id, student.id)
        if (wasPaid) unmarkPaid(db, lesson.id, student.id)
        else markPaid(db, lesson, student, type)
        return !wasPaid
    }
}