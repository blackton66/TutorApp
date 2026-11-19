package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "students",
    indices = [Index("isDeleted"), Index("name"), Index("createdAt")]
)
data class StudentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** текущая индивидуальная ставка (кэш последней из price_history) */
    val pricePerLesson: Double,
    val totalLessonsPaid: Int = 0,
    val totalLessonsSpent: Int = 0,
    val isArchived: Boolean = false,
    var updatedAt: String = "",
    val isDeleted: Boolean = false,
    val phone: String = "",
    val lastName: String = "",
    val parentName: String = "",
    val parentTelegramChatId: String = "",
    val studentTelegramChatId: String = "",
    val parentMaxChatId: String = "",
    val studentMaxChatId: String = "",
    val groupPricePerLesson: Double = 0.0,
    val frozenUntil: String = "",
    val createdAt: String = "",
    /** персональное включение журнала (общий тумблер в настройках) */
    val journalEnabled: Boolean = false,
    /** токен ссылки на онлайн-запись */
    val bookingToken: String = ""
) {
    fun remainingLessons(): Int = totalLessonsPaid - totalLessonsSpent

    fun fullName(): String = if (lastName.isBlank()) name else "$name $lastName".trim()

    fun effectiveGroupPrice(): Double =
        if (groupPricePerLesson > 0) groupPricePerLesson else pricePerLesson

    fun isFrozen(today: String): Boolean = frozenUntil.isNotBlank() && frozenUntil >= today

    fun reportTargets(): List<Pair<String, String>> = buildList {
        if (parentTelegramChatId.isNotBlank()) add("tg" to parentTelegramChatId)
        if (studentTelegramChatId.isNotBlank()) add("tg" to studentTelegramChatId)
        if (parentMaxChatId.isNotBlank()) add("max" to parentMaxChatId)
        if (studentMaxChatId.isNotBlank()) add("max" to studentMaxChatId)
    }

    fun hasAnyMessenger(): Boolean = reportTargets().isNotEmpty()
}