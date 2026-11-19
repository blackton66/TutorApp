package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface SyncConflictDao {

    @Query("SELECT * FROM sync_conflicts WHERE resolved = 0 ORDER BY detectedAt DESC")
    suspend fun getUnresolved(): List<SyncConflictEntity>

    @Query("SELECT * FROM sync_conflicts ORDER BY detectedAt DESC LIMIT 200")
    suspend fun getAll(): List<SyncConflictEntity>

    @Query("SELECT COUNT(*) FROM sync_conflicts WHERE resolved = 0")
    suspend fun countUnresolved(): Int

    @Query("SELECT * FROM sync_conflicts WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SyncConflictEntity?

    /** Есть ли уже неразрешённый конфликт по этой записи. */
    @Query("""
        SELECT * FROM sync_conflicts 
        WHERE tableName = :table AND entityId = :entityId AND resolved = 0 LIMIT 1
    """)
    suspend fun findExisting(table: String, entityId: Long): SyncConflictEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: SyncConflictEntity): Long

    @Update
    suspend fun update(item: SyncConflictEntity)

    @Query("UPDATE sync_conflicts SET resolved = 1, resolution = :resolution WHERE id = :id")
    suspend fun resolve(id: Long, resolution: String)

    @Query("UPDATE sync_conflicts SET resolved = 1, resolution = 'dismissed' WHERE resolved = 0")
    suspend fun dismissAll()

    @Query("DELETE FROM sync_conflicts WHERE resolved = 1")
    suspend fun clearResolved()

    @Query("DELETE FROM sync_conflicts")
    suspend fun clearAll()
}