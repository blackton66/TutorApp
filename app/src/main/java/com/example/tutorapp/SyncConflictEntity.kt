package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Конфликт синхронизации: локальная и облачная версии разошлись. */
@Entity(
    tableName = "sync_conflicts",
    indices = [Index("resolved"), Index("tableName")]
)
data class SyncConflictEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** students | lessons | payments */
    val tableName: String,
    val entityId: Long,
    val localJson: String,
    val remoteJson: String,
    val localUpdatedAt: String,
    val remoteUpdatedAt: String,
    val detectedAt: String,
    val resolved: Boolean = false,
    /** local | remote | dismissed */
    val resolution: String = ""
)