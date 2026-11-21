package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** История ставок: цена действует с определённой даты. */
@Entity(
    tableName = "price_history",
    indices = [Index("studentId"), Index("validFrom")]
)
data class PriceHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val studentId: Long,
    val price: Double,
    val groupPrice: Double = 0.0,
    /** yyyy-MM-dd — с какой даты действует */
    val validFrom: String,
    val comment: String = "",
    val createdAt: String = "",
    /** кто изменил: телефон / ПК / веб / авто-починка */
    val updatedBy: String = ""
)