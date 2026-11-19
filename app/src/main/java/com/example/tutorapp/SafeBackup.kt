package com.example.tutorapp

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Страховка данных при обновлении схемы.
 * Копирует файл базы ДО миграции, сохраняет сломанную базу при ошибке.
 */
object SafeBackup {

    private const val TAG = "SafeBackup"
    private const val DB_NAME = "tutor_database"
    private const val KEEP_COPIES = 5

    private fun dir(context: Context): File =
        File(context.filesDir, "db_safety").apply { mkdirs() }

    /** Копия файла базы перед миграцией. Вызывается до открытия Room. */
    fun beforeMigration(context: Context) {
        try {
            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.exists() || dbFile.length() < 1024) return

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val target = File(dir(context), "pre_migration_$stamp.db")
            dbFile.copyTo(target, overwrite = true)

            // копируем WAL и SHM, если есть
            listOf("-wal", "-shm").forEach { suffix ->
                val extra = File(dbFile.parent, DB_NAME + suffix)
                if (extra.exists()) extra.copyTo(File(dir(context), "pre_migration_$stamp.db$suffix"), true)
            }

            Log.d(TAG, "страховочная копия: ${target.name} (${target.length() / 1024} КБ)")
            rotate(context)
        } catch (e: Exception) {
            Log.e(TAG, "не удалось сделать копию: ${e.message}")
        }
    }

    /** Сохраняем сломанную базу для ручного восстановления. */
    fun preserveBrokenDatabase(context: Context) {
        try {
            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.exists()) return
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val target = File(dir(context), "broken_$stamp.db")
            dbFile.copyTo(target, overwrite = true)
            Log.e(TAG, "сломанная база сохранена: ${target.absolutePath}")
            context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).edit()
                .putString("broken_db_path", target.absolutePath)
                .putString("broken_db_at", stamp)
                .apply()
        } catch (e: Exception) {
            Log.e(TAG, "preserve: ${e.message}")
        }
    }

    /** Оставляем только последние N копий. */
    private fun rotate(context: Context) {
        val files = dir(context).listFiles { f -> f.name.startsWith("pre_migration_") && f.name.endsWith(".db") }
            ?.sortedByDescending { it.lastModified() } ?: return
        files.drop(KEEP_COPIES).forEach { f ->
            f.delete()
            listOf("-wal", "-shm").forEach { File(f.absolutePath + it).delete() }
        }
    }

    fun listCopies(context: Context): List<File> =
        dir(context).listFiles { f -> f.name.endsWith(".db") }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** Восстановление базы из копии. Приложение нужно перезапустить. */
    fun restore(context: Context, source: File): Boolean {
        return try {
            AppDatabase.resetInstance()
            val dbFile = context.getDatabasePath(DB_NAME)
            // убираем WAL/SHM текущей базы
            listOf("-wal", "-shm").forEach { File(dbFile.absolutePath + it).delete() }
            source.copyTo(dbFile, overwrite = true)
            listOf("-wal", "-shm").forEach { suffix ->
                val extra = File(source.absolutePath + suffix)
                if (extra.exists()) extra.copyTo(File(dbFile.absolutePath + suffix), true)
                else File(dbFile.absolutePath + suffix).delete()
            }
            context.getSharedPreferences("app_settings", Context.MODE_PRIVATE).edit()
                .remove("broken_db_path").remove("broken_db_at").apply()
            AppDatabase.migrationError = null
            Log.d(TAG, "база восстановлена из ${source.name}")
            true
        } catch (e: Exception) {
            Log.e(TAG, "restore: ${e.message}")
            false
        }
    }

    fun hasProblem(context: Context): Boolean =
        AppDatabase.migrationError != null ||
                context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                    .getString("broken_db_path", "")?.isNotBlank() == true
}