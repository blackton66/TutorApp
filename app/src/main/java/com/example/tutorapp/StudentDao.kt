package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface StudentDao {

    @Query("SELECT * FROM students ORDER BY name ASC")
    fun getAllStudents(): Flow<List<StudentEntity>>

    @Query("SELECT * FROM students WHERE isDeleted = 0 ORDER BY name ASC")
    suspend fun getActiveOnce(): List<StudentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(student: StudentEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<StudentEntity>)

    @Update
    suspend fun update(student: StudentEntity)

    @Update
    suspend fun updateStudent(student: StudentEntity)

    @Delete
    suspend fun delete(student: StudentEntity)

    @Query("SELECT * FROM students WHERE id = :id LIMIT 1")
    suspend fun getStudentById(id: Long): StudentEntity?

    @Query("SELECT * FROM students WHERE name = :name LIMIT 1")
    suspend fun getStudentByName(name: String): StudentEntity?

    @Query("UPDATE students SET totalLessonsPaid = totalLessonsPaid + :count WHERE id = :id")
    suspend fun addLessons(id: Long, count: Int)

    // === МЯГКОЕ УДАЛЕНИЕ / UNDO ===

    @Query("UPDATE students SET isDeleted = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDeleted(id: Long, updatedAt: String)

    @Query("UPDATE students SET isDeleted = 0, updatedAt = :updatedAt WHERE id = :id")
    suspend fun restore(id: Long, updatedAt: String)

    @Query("SELECT * FROM students WHERE isDeleted = 1")
    suspend fun getDeletedStudents(): List<StudentEntity>

    @Query("DELETE FROM students WHERE id = :id")
    suspend fun deleteById(id: Long)

    // === МЕССЕНДЖЕРЫ ===

    @Query("UPDATE students SET parentTelegramChatId = :chatId, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setParentTelegramChat(id: Long, chatId: String, updatedAt: String)

    @Query("SELECT * FROM students WHERE isDeleted = 0 AND isArchived = 0 AND (parentTelegramChatId != '' OR studentTelegramChatId != '' OR parentMaxChatId != '' OR studentMaxChatId != '')")
    suspend fun getStudentsWithMessenger(): List<StudentEntity>

    // === КОГОРТЫ ===

    @Query("SELECT * FROM students WHERE createdAt BETWEEN :from AND :to ORDER BY createdAt ASC")
    suspend fun getByCreatedRange(from: String, to: String): List<StudentEntity>

    @Query("UPDATE students SET createdAt = :createdAt WHERE id = :id")
    suspend fun setCreatedAt(id: Long, createdAt: String)

    @Query("SELECT * FROM students ORDER BY name ASC")
    suspend fun getAllStudentsOnce(): List<StudentEntity>
}