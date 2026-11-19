package com.example.tutorapp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Автобэкап с ротацией.
 * Локально — всегда, в облако и мессенджер — опционально.
 */
object AutoBackupManager {

    private const val TAG = "AutoBackup"
    private const val MAX_SIZE_BYTES = 10L * 1024 * 1024   // 10 МБ

    data class Result(
        val success: Boolean,
        val fileName: String = "",
        val sizeKb: Int = 0,
        val skipped: Boolean = false,
        val error: String = ""
    )

    private fun dir(context: Context): File =
        File(context.filesDir, "auto_backups").apply { mkdirs() }

    /** Основная процедура. force=true игнорирует проверку «не менялось». */
    suspend fun run(context: Context, db: AppDatabase, force: Boolean = false): Result =
        withContext(Dispatchers.IO) {
            try {
                val json = BackupManager.exportToJson(db)
                val bytes = json.toByteArray(Charsets.UTF_8)

                if (bytes.size > MAX_SIZE_BYTES) {
                    return@withContext Result(false, error = "База слишком большая: ${bytes.size / 1024 / 1024} МБ")
                }

                val hash = md5(bytes)
                if (!force && hash == AppSettings.lastBackupHash(context)) {
                    Log.d(TAG, "данные не изменились — пропускаем")
                    return@withContext Result(true, skipped = true)
                }

                val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
                val name = "auto_$stamp.json"
                val file = File(dir(context), name)
                file.writeBytes(bytes)

                db.backupLogDao().insert(
                    BackupLogEntity(
                        fileName = name,
                        filePath = file.absolutePath,
                        sizeBytes = bytes.size.toLong(),
                        createdAt = System.currentTimeMillis(),
                        destination = "local",
                        success = true
                    )
                )

                rotate(context, db)
                AppSettings.setLastBackupAt(context, System.currentTimeMillis())
                AppSettings.setLastBackupHash(context, hash)

                // опциональные направления
                if (AppSettings.backupToCloud(context)) sendToCloud(context, db, file, name)
                if (AppSettings.backupToMessenger(context)) sendToMessenger(context, db, file)

                Log.d(TAG, "бэкап создан: $name (${bytes.size / 1024} КБ)")
                Result(true, name, bytes.size / 1024)
            } catch (e: Exception) {
                Log.e(TAG, "бэкап: ${e.message}")
                runCatching {
                    db.backupLogDao().insert(
                        BackupLogEntity(
                            fileName = "", filePath = "", sizeBytes = 0,
                            createdAt = System.currentTimeMillis(),
                            destination = "local", success = false, error = e.message ?: "ошибка"
                        )
                    )
                }
                Result(false, error = e.message ?: "Неизвестная ошибка")
            }
        }

    /** Удаляем старые копии сверх лимита. */
    private suspend fun rotate(context: Context, db: AppDatabase) {
        val keep = AppSettings.backupKeepCopies(context)
        val files = dir(context).listFiles { f -> f.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() } ?: return
        files.drop(keep).forEach { f ->
            Log.d(TAG, "ротация: удаляем ${f.name}")
            f.delete()
        }
        db.backupLogDao().rotate(keep * 3)
    }

    private suspend fun sendToCloud(context: Context, db: AppDatabase, file: File, name: String) {
        val ok = runCatching { SupabaseClient.uploadBackup(name, file.readText()) }.getOrDefault(false)
        db.backupLogDao().insert(
            BackupLogEntity(
                fileName = name, filePath = file.absolutePath,
                sizeBytes = file.length(), createdAt = System.currentTimeMillis(),
                destination = "cloud", success = ok,
                error = if (ok) "" else "Не удалось отправить в облако"
            )
        )
    }

    private suspend fun sendToMessenger(context: Context, db: AppDatabase, file: File) {
        val ok = runCatching { TelegramNotifier.sendDocument(context, file, "🗄 Автобэкап I.Tutor") }
            .getOrDefault(false)
        db.backupLogDao().insert(
            BackupLogEntity(
                fileName = file.name, filePath = file.absolutePath,
                sizeBytes = file.length(), createdAt = System.currentTimeMillis(),
                destination = "messenger", success = ok,
                error = if (ok) "" else "Не удалось отправить в Telegram"
            )
        )
    }

    fun listBackups(context: Context): List<File> =
        dir(context).listFiles { f -> f.name.endsWith(".json") }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    /** Восстановление из автобэкапа. */
    suspend fun restore(context: Context, db: AppDatabase, file: File, replace: Boolean): String {
        val json = file.readText(Charsets.UTF_8)
        val r = BackupManager.importFromJson(db, json, replace)
        AppSettings.setLastBackupHash(context, md5(json.toByteArray(Charsets.UTF_8)))
        return "Учеников: ${r.students}, занятий: ${r.lessons}, платежей: ${r.payments}"
    }

    private fun md5(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("MD5").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun statusText(context: Context): String {
        val last = AppSettings.lastBackupAt(context)
        val count = listBackups(context).size
        return buildString {
            append("Копий: $count из ${AppSettings.backupKeepCopies(context)}")
            if (last > 0) {
                val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                append("\nПоследний: ${fmt.format(Date(last))}")
            } else append("\nЕщё не выполнялся")
        }
    }
}