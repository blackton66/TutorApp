package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PriceHistoryDao {

    @Query("SELECT * FROM price_history WHERE studentId = :studentId ORDER BY validFrom DESC")
    suspend fun getByStudent(studentId: Long): List<PriceHistoryEntity>

    @Query("SELECT * FROM price_history WHERE studentId = :studentId ORDER BY validFrom DESC")
    fun observeByStudent(studentId: Long): Flow<List<PriceHistoryEntity>>

    /** Ставка, действовавшая на конкретную дату. */
    @Query("""
        SELECT * FROM price_history 
        WHERE studentId = :studentId AND validFrom <= :date 
        ORDER BY validFrom DESC LIMIT 1
    """)
    suspend fun getForDate(studentId: Long, date: String): PriceHistoryEntity?

    /** Последняя (текущая) ставка. */
    @Query("SELECT * FROM price_history WHERE studentId = :studentId ORDER BY validFrom DESC LIMIT 1")
    suspend fun getLatest(studentId: Long): PriceHistoryEntity?

    @Query("SELECT * FROM price_history ORDER BY validFrom DESC")
    suspend fun getAll(): List<PriceHistoryEntity>

    @Query("SELECT COUNT(*) FROM price_history WHERE studentId = :studentId")
    suspend fun countFor(studentId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: PriceHistoryEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<PriceHistoryEntity>)

    @Update
    suspend fun update(item: PriceHistoryEntity)

    @Query("DELETE FROM price_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM price_history WHERE studentId = :studentId")
    suspend fun deleteByStudent(studentId: Long)

    @Query("DELETE FROM price_history")
    suspend fun clearAll()
}