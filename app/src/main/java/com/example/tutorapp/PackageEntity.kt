package com.example.tutorapp

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Пакет абонемента — шаблон «N занятий / M дней». */
@Entity(tableName = "packages")
data class PackageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val lessonsCount: Int,
    /** 0 = без срока */
    val daysValid: Int,
    /** 0 = считать по ставке ученика */
    val fixedPrice: Double = 0.0,
    val sortOrder: Int = 0
)