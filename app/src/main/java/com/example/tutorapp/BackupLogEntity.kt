package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Журнал автобэкапов. */
@Entity(tableName = "backup_log", indices = [Index("createdAt")])
data class BackupLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val createdAt: Long,
    /** local | cloud | messenger */
    val destination: String,
    val success: Boolean = true,
    val error: String = ""
)