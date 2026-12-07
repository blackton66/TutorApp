package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface PriceHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PriceHistoryEntity): Long

    @Update
    suspend fun update(item: PriceHistoryEntity)

    @Query("SELECT * FROM price_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PriceHistoryEntity?

    @Query("SELECT * FROM price_history WHERE studentId = :studentId AND isDeleted = 0 ORDER BY validFrom DESC, id DESC")
    suspend fun getByStudent(studentId: Long): List<PriceHistoryEntity>

    @Query("SELECT * FROM price_history WHERE studentId = :studentId AND isDeleted = 0 AND validFrom <= :date ORDER BY validFrom DESC, id DESC LIMIT 1")
    suspend fun getForDate(studentId: Long, date: String): PriceHistoryEntity?

    @Query("SELECT * FROM price_history WHERE studentId = :studentId AND isDeleted = 0 ORDER BY validFrom DESC, id DESC LIMIT 1")
    suspend fun getLatest(studentId: Long): PriceHistoryEntity?

    @Query("SELECT COUNT(*) FROM price_history WHERE studentId = :studentId AND isDeleted = 0")
    suspend fun countFor(studentId: Long): Int

    @Query("SELECT * FROM price_history ORDER BY studentId, validFrom")
    suspend fun getAll(): List<PriceHistoryEntity>

    @Query("UPDATE price_history SET isDeleted = 1, updatedAt = :stamp WHERE id = :id")
    suspend fun markDeleted(id: Long, stamp: String)

    @Query("DELETE FROM price_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM price_history WHERE studentId = :studentId")
    suspend fun deleteByStudent(studentId: Long)

    @Query("DELETE FROM price_history")
    suspend fun clearAll()
}