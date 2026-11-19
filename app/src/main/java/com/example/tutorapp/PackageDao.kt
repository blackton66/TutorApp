package com.example.tutorapp

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PackageDao {

    @Query("SELECT * FROM packages ORDER BY sortOrder ASC, lessonsCount ASC")
    fun getAll(): Flow<List<PackageEntity>>

    @Query("SELECT * FROM packages ORDER BY sortOrder ASC, lessonsCount ASC")
    suspend fun getAllOnce(): List<PackageEntity>

    @Query("SELECT * FROM packages WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PackageEntity?

    @Query("SELECT COUNT(*) FROM packages")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(pkg: PackageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(list: List<PackageEntity>)

    @Update
    suspend fun update(pkg: PackageEntity)

    @Delete
    suspend fun delete(pkg: PackageEntity)

    @Query("DELETE FROM packages WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM packages")
    suspend fun clearAll()
}