package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SyncQueueDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: SyncQueueEntity): Long

    @Query("DELETE FROM sync_queue WHERE tableName = :table AND entityId = :entityId AND status IN ('pending','sending')")
    suspend fun removePendingFor(table: String, entityId: Long)

    @Query("SELECT * FROM sync_queue WHERE tableName = :table AND entityId = :entityId AND status IN ('pending','sending') LIMIT 1")
    suspend fun findPending(table: String, entityId: Long): SyncQueueEntity?

    @Query("SELECT * FROM sync_queue WHERE status = 'pending' AND nextAttemptAt <= :now ORDER BY createdAt ASC LIMIT :limit")
    suspend fun getReady(now: Long, limit: Int): List<SyncQueueEntity>

    @Query("UPDATE sync_queue SET status = :status, attempts = :attempts, lastError = :error, nextAttemptAt = :nextAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, attempts: Int, error: String, nextAt: Long)

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'pending'")
    suspend fun countPending(): Int

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'failed'")
    suspend fun countFailed(): Int

    @Query("SELECT * FROM sync_queue ORDER BY createdAt DESC LIMIT 200")
    suspend fun getAll(): List<SyncQueueEntity>

    @Query("DELETE FROM sync_queue WHERE status = 'done'")
    suspend fun clearDone()

    @Query("DELETE FROM sync_queue")
    suspend fun clearAll()
}