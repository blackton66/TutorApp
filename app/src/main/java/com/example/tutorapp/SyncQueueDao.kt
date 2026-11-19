package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface SyncQueueDao {

    @Query("SELECT * FROM sync_queue WHERE status IN ('pending','failed') AND nextAttemptAt <= :now ORDER BY createdAt ASC LIMIT :limit")
    suspend fun getReady(now: Long, limit: Int = 50): List<SyncQueueEntity>

    @Query("SELECT * FROM sync_queue ORDER BY createdAt ASC")
    suspend fun getAll(): List<SyncQueueEntity>

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status IN ('pending','failed')")
    suspend fun countPending(): Int

    @Query("SELECT COUNT(*) FROM sync_queue WHERE status = 'failed'")
    suspend fun countFailed(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: SyncQueueEntity): Long

    @Update
    suspend fun update(item: SyncQueueEntity)

    @Query("UPDATE sync_queue SET status = :status, attempts = :attempts, lastError = :error, nextAttemptAt = :nextAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, attempts: Int, error: String, nextAt: Long)

    @Query("DELETE FROM sync_queue WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM sync_queue WHERE status = 'done'")
    suspend fun clearDone()

    @Query("DELETE FROM sync_queue WHERE tableName = :table AND entityId = :entityId AND status = 'pending'")
    suspend fun removePendingFor(table: String, entityId: Long)

    @Query("DELETE FROM sync_queue")
    suspend fun clearAll()
}