package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WaitlistDao {

    @Query("SELECT * FROM waitlist WHERE isActive = 1 ORDER BY dayOfWeek, fromMinutes")
    fun getAllActive(): Flow<List<WaitlistEntity>>

    @Query("SELECT * FROM waitlist WHERE isActive = 1 ORDER BY dayOfWeek, fromMinutes")
    suspend fun getActive(): List<WaitlistEntity>

    @Query("SELECT * FROM waitlist WHERE studentId = :studentId AND isActive = 1 ORDER BY dayOfWeek, fromMinutes")
    suspend fun getByStudent(studentId: Long): List<WaitlistEntity>

    /** Кто ждёт слот в этот день недели, пересекающийся по времени. */
    @Query("""
        SELECT * FROM waitlist 
        WHERE isActive = 1 AND dayOfWeek = :dayOfWeek 
        AND fromMinutes < :toMin AND toMinutes > :fromMin
    """)
    suspend fun findMatching(dayOfWeek: Int, fromMin: Int, toMin: Int): List<WaitlistEntity>

    @Query("SELECT * FROM waitlist WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): WaitlistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: WaitlistEntity): Long

    @Update
    suspend fun update(item: WaitlistEntity)

    @Delete
    suspend fun delete(item: WaitlistEntity)

    @Query("DELETE FROM waitlist WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE waitlist SET isActive = 0 WHERE id = :id")
    suspend fun deactivate(id: Long)

    @Query("DELETE FROM waitlist WHERE studentId = :studentId")
    suspend fun deleteByStudent(studentId: Long)

    @Query("DELETE FROM waitlist")
    suspend fun clearAll()
}