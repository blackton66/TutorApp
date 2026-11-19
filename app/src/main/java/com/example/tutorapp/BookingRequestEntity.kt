package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Заявка на онлайн-запись. */
@Entity(tableName = "booking_requests", indices = [Index("status"), Index("date")])
data class BookingRequestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val messenger: String = "",
    val date: String,
    val time: String,
    val durationMinutes: Int = 60,
    val comment: String = "",
    /** new | confirmed | rejected */
    val status: String = "new",
    val studentId: Long = 0,
    val lessonId: Long = 0,
    val createdAt: String = ""
)