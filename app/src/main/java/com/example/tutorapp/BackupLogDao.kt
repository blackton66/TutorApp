package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface BackupLogDao {

    @Query("SELECT * FROM backup_log ORDER BY createdAt DESC LIMIT 50")
    suspend fun getRecent(): List<BackupLogEntity>

    @Query("SELECT * FROM backup_log WHERE destination = :dest ORDER BY createdAt DESC")
    suspend fun getByDestination(dest: String): List<BackupLogEntity>

    @Query("SELECT * FROM backup_log ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLast(): BackupLogEntity?

    @Query("SELECT * FROM backup_log WHERE success = 1 ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLastSuccess(): BackupLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: BackupLogEntity): Long

    /** Ротация: удаляем записи старше N последних. */
    @Query("""
        DELETE FROM backup_log WHERE id NOT IN (
            SELECT id FROM backup_log ORDER BY createdAt DESC LIMIT :keep
        )
    """)
    suspend fun rotate(keep: Int)

    @Query("DELETE FROM backup_log")
    suspend fun clearAll()
}