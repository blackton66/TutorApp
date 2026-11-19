package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface LessonDao {

    // === БАЗОВЫЕ (фильтруют isDeleted) ===

    @Query("SELECT * FROM lessons WHERE isDeleted = 0 ORDER BY date ASC, time ASC")
    fun getAllLessons(): Flow<List<LessonEntity>>

    @Query("SELECT * FROM lessons WHERE date = :date AND isDeleted = 0 ORDER BY time ASC")
    fun getLessonsByDate(date: String): Flow<List<LessonEntity>>

    @Query("SELECT * FROM lessons WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LessonEntity?

    @Query("SELECT * FROM lessons WHERE (studentId = :studentId OR (',' || studentIds || ',') LIKE '%,' || :studentId || ',%') AND isDeleted = 0 ORDER BY date DESC, time ASC")
    suspend fun getLessonsByStudent(studentId: Long): List<LessonEntity>

    @Query("SELECT COUNT(*) FROM lessons WHERE (studentId = :studentId OR (',' || studentIds || ',') LIKE '%,' || :studentId || ',%') AND status IN (1, 3) AND isDeleted = 0")
    suspend fun countConducted(studentId: Long): Int

    @Query("SELECT * FROM lessons WHERE date = :date AND status != 2 AND isDeleted = 0")
    suspend fun getActiveByDate(date: String): List<LessonEntity>

    @Query("SELECT * FROM lessons WHERE status = 0 AND date <= :today AND isDeleted = 0 ORDER BY date ASC, time ASC")
    suspend fun getFinishedPlanned(today: String): List<LessonEntity>

    // === ПАГИНАЦИЯ ===

    @Query("SELECT * FROM lessons WHERE isDeleted = 0 ORDER BY date DESC, time DESC LIMIT :limit OFFSET :offset")
    suspend fun getPage(limit: Int, offset: Int): List<LessonEntity>

    @Query("SELECT * FROM lessons WHERE isDeleted = 0 AND (studentId = :studentId OR (',' || studentIds || ',') LIKE '%,' || :studentId || ',%') ORDER BY date DESC, time DESC LIMIT :limit OFFSET :offset")
    suspend fun getPageByStudent(studentId: Long, limit: Int, offset: Int): List<LessonEntity>

    @Query("SELECT COUNT(*) FROM lessons WHERE isDeleted = 0")
    suspend fun countAll(): Int

    @Query("SELECT * FROM lessons WHERE date BETWEEN :from AND :to AND isDeleted = 0 ORDER BY date ASC, time ASC")
    suspend fun getRange(from: String, to: String): List<LessonEntity>

    @Query("SELECT DISTINCT date FROM lessons WHERE isDeleted = 0 AND status != 2 AND date >= :from ORDER BY date ASC")
    suspend fun getDatesWithLessons(from: String): List<String>

    // === SQL-АГРЕГАТЫ ===

    @Query("SELECT COUNT(*) FROM lessons WHERE status IN (1,3) AND isDeleted = 0 AND date BETWEEN :from AND :to")
    suspend fun countBillableInRange(from: String, to: String): Int

    @Query("SELECT COALESCE(SUM(durationMinutes), 0) FROM lessons WHERE status IN (1,3) AND isDeleted = 0 AND date BETWEEN :from AND :to")
    suspend fun sumMinutesInRange(from: String, to: String): Int

    @Query("SELECT COUNT(*) FROM lessons WHERE status = 0 AND isDeleted = 0 AND date BETWEEN :from AND :to")
    suspend fun countPlannedInRange(from: String, to: String): Int

    @Query("SELECT * FROM lessons WHERE status = 0 AND isDeleted = 0 AND date BETWEEN :from AND :to ORDER BY date ASC, time ASC")
    suspend fun getPlannedInRange(from: String, to: String): List<LessonEntity>

    @Query("SELECT MAX(date) FROM lessons WHERE (studentId = :studentId OR (',' || studentIds || ',') LIKE '%,' || :studentId || ',%') AND status IN (1,3) AND isDeleted = 0")
    suspend fun lastConductedDate(studentId: Long): String?

    @Query("SELECT MIN(date) FROM lessons WHERE (studentId = :studentId OR (',' || studentIds || ',') LIKE '%,' || :studentId || ',%') AND isDeleted = 0")
    suspend fun firstLessonDate(studentId: Long): String?

    // === ЗАПИСЬ ===

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLesson(lesson: LessonEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLessons(lessons: List<LessonEntity>)

    @Update
    suspend fun updateLesson(lesson: LessonEntity)

    @Delete
    suspend fun deleteLesson(lesson: LessonEntity)

    @Query("DELETE FROM lessons WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE lessons SET isDeleted = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDeleted(id: Long, updatedAt: String)

    @Query("UPDATE lessons SET isDeleted = 0, updatedAt = :updatedAt WHERE id = :id")
    suspend fun restore(id: Long, updatedAt: String)

    @Query("SELECT * FROM lessons WHERE isDeleted = 1")
    suspend fun getSoftDeleted(): List<LessonEntity>

    @Query("DELETE FROM lessons WHERE isDeleted = 1 AND updatedAt < :before")
    suspend fun purgeSoftDeleted(before: String)

    @Query("DELETE FROM lessons WHERE studentId = :studentId AND (studentIds = '' OR studentIds = CAST(:studentId AS TEXT))")
    suspend fun deleteSoloLessonsOfStudent(studentId: Long)

    @Query("DELETE FROM lessons WHERE studentId = :studentId AND (studentIds = '' OR studentIds = CAST(:studentId AS TEXT)) AND date >= :fromDate AND status = 0")
    suspend fun deleteFuturePlannedSolo(studentId: Long, fromDate: String)

    @Query("DELETE FROM lessons WHERE studentId = :studentId")
    suspend fun deleteByStudent(studentId: Long)

    // === СЕРИИ ===

    @Query("SELECT * FROM lessons WHERE seriesId = :seriesId AND date >= :fromDate AND isDeleted = 0 ORDER BY date ASC")
    suspend fun getSeriesFrom(seriesId: String, fromDate: String): List<LessonEntity>

    @Query("DELETE FROM lessons WHERE seriesId = :seriesId AND date >= :fromDate AND status = 0")
    suspend fun deleteFuturePlannedInSeries(seriesId: String, fromDate: String)

    // === ОБСЛУЖИВАНИЕ ===

    @Query("SELECT * FROM lessons WHERE studentId NOT IN (SELECT id FROM students)")
    suspend fun getOrphanLessons(): List<LessonEntity>

    @Query("DELETE FROM lessons WHERE studentId NOT IN (SELECT id FROM students)")
    suspend fun deleteOrphanLessons()

    @Query("DELETE FROM lessons")
    suspend fun clearAll()

    @Query("SELECT * FROM lessons ORDER BY date ASC, time ASC")
    suspend fun getAllOnce(): List<LessonEntity>
}