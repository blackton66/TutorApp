package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Запись в листе ожидания: ученик хочет определённый слот. */
@Entity(
    tableName = "waitlist",
    indices = [Index("studentId"), Index("dayOfWeek"), Index("isActive")]
)
data class WaitlistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val studentId: Long,
    /** Calendar.MONDAY..SUNDAY */
    val dayOfWeek: Int,
    /** желаемое окно в минутах от 00:00 */
    val fromMinutes: Int,
    val toMinutes: Int,
    val comment: String = "",
    val isActive: Boolean = true,
    val createdAt: String = ""
)