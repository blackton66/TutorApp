package com.example.tutorapp

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Очередь операций для офлайн-синхронизации. */
@Entity(
    tableName = "sync_queue",
    indices = [Index("status"), Index("createdAt")]
)
data class SyncQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** students | lessons | payments */
    val tableName: String,
    /** upsert | delete */
    val operation: String,
    val entityId: Long,
    val payload: String,
    /** pending | sending | failed | done */
    val status: String = "pending",
    val attempts: Int = 0,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val nextAttemptAt: Long = 0
)