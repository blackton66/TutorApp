package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookingRequestDao {

    @Query("SELECT * FROM booking_requests WHERE status = 'new' ORDER BY date ASC, time ASC")
    fun observeNew(): Flow<List<BookingRequestEntity>>

    @Query("SELECT * FROM booking_requests WHERE status = 'new' ORDER BY date ASC, time ASC")
    suspend fun getNew(): List<BookingRequestEntity>

    @Query("SELECT * FROM booking_requests ORDER BY createdAt DESC LIMIT 100")
    suspend fun getAll(): List<BookingRequestEntity>

    @Query("SELECT COUNT(*) FROM booking_requests WHERE status = 'new'")
    suspend fun countNew(): Int

    @Query("SELECT * FROM booking_requests WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BookingRequestEntity?

    /** Занят ли слот заявкой. */
    @Query("""
        SELECT * FROM booking_requests 
        WHERE date = :date AND time = :time AND status = 'new' LIMIT 1
    """)
    suspend fun findBySlot(date: String, time: String): BookingRequestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: BookingRequestEntity): Long

    @Update
    suspend fun update(item: BookingRequestEntity)

    @Query("UPDATE booking_requests SET status = :status, studentId = :studentId, lessonId = :lessonId WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, studentId: Long, lessonId: Long)

    @Query("DELETE FROM booking_requests WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM booking_requests WHERE status != 'new'")
    suspend fun clearProcessed()

    @Query("DELETE FROM booking_requests")
    suspend fun clearAll()
}