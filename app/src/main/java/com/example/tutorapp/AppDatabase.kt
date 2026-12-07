package com.example.tutorapp

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        StudentEntity::class,
        LessonEntity::class,
        PaymentEntity::class,
        WaitlistEntity::class,
        PackageEntity::class,
        SyncQueueEntity::class,
        PriceHistoryEntity::class,
        SyncConflictEntity::class,
        BackupLogEntity::class,
        BookingRequestEntity::class
    ],
    version = 16,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun studentDao(): StudentDao
    abstract fun lessonDao(): LessonDao
    abstract fun paymentDao(): PaymentDao
    abstract fun waitlistDao(): WaitlistDao
    abstract fun packageDao(): PackageDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun priceHistoryDao(): PriceHistoryDao
    abstract fun syncConflictDao(): SyncConflictDao
    abstract fun backupLogDao(): BackupLogDao
    abstract fun bookingRequestDao(): BookingRequestDao

    companion object {
        private const val TAG = "AppDatabase"
        @Volatile private var INSTANCE: AppDatabase? = null
        @Volatile var migrationError: String? = null

        private fun columns(db: SupportSQLiteDatabase, table: String): Set<String> {
            val set = mutableSetOf<String>()
            db.query("PRAGMA table_info($table)").use { c ->
                val idx = c.getColumnIndex("name")
                while (c.moveToNext()) if (idx >= 0) set.add(c.getString(idx))
            }
            return set
        }

        private fun exists(db: SupportSQLiteDatabase, table: String): Boolean =
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'")
                .use { it.moveToFirst() }

        // ---------- STUDENTS ----------
        private fun upgradeStudents(db: SupportSQLiteDatabase) {
            if (!exists(db, "students")) return
            val cols = columns(db, "students")
            fun add(n: String, ddl: String) { if (!cols.contains(n)) db.execSQL(ddl) }
            add("totalLessonsPaid", "ALTER TABLE students ADD COLUMN totalLessonsPaid INTEGER NOT NULL DEFAULT 0")
            add("totalLessonsSpent", "ALTER TABLE students ADD COLUMN totalLessonsSpent INTEGER NOT NULL DEFAULT 0")
            add("isArchived", "ALTER TABLE students ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
            add("updatedAt", "ALTER TABLE students ADD COLUMN updatedAt TEXT NOT NULL DEFAULT ''")
            add("isDeleted", "ALTER TABLE students ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
            add("phone", "ALTER TABLE students ADD COLUMN phone TEXT NOT NULL DEFAULT ''")
            add("lastName", "ALTER TABLE students ADD COLUMN lastName TEXT NOT NULL DEFAULT ''")
            add("parentName", "ALTER TABLE students ADD COLUMN parentName TEXT NOT NULL DEFAULT ''")
            add("parentTelegramChatId", "ALTER TABLE students ADD COLUMN parentTelegramChatId TEXT NOT NULL DEFAULT ''")
            add("studentTelegramChatId", "ALTER TABLE students ADD COLUMN studentTelegramChatId TEXT NOT NULL DEFAULT ''")
            add("parentMaxChatId", "ALTER TABLE students ADD COLUMN parentMaxChatId TEXT NOT NULL DEFAULT ''")
            add("studentMaxChatId", "ALTER TABLE students ADD COLUMN studentMaxChatId TEXT NOT NULL DEFAULT ''")
            add("groupPricePerLesson", "ALTER TABLE students ADD COLUMN groupPricePerLesson REAL NOT NULL DEFAULT 0")
            add("frozenUntil", "ALTER TABLE students ADD COLUMN frozenUntil TEXT NOT NULL DEFAULT ''")
            add("createdAt", "ALTER TABLE students ADD COLUMN createdAt TEXT NOT NULL DEFAULT ''")
            add("journalEnabled", "ALTER TABLE students ADD COLUMN journalEnabled INTEGER NOT NULL DEFAULT 0")
            add("bookingToken", "ALTER TABLE students ADD COLUMN bookingToken TEXT NOT NULL DEFAULT ''")
            if (exists(db, "lessons")) {
                db.execSQL("""UPDATE students SET createdAt = COALESCE(
                    (SELECT MIN(date) FROM lessons WHERE lessons.studentId = students.id), date('now')
                ) WHERE createdAt = ''""")
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS index_students_isDeleted ON students(isDeleted)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_students_name ON students(name)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_students_createdAt ON students(createdAt)")
        }

        // ---------- LESSONS ----------
        private fun upgradeLessons(db: SupportSQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS `lessons_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `studentId` INTEGER NOT NULL DEFAULT 0,
                `studentIds` TEXT NOT NULL DEFAULT '',
                `date` TEXT NOT NULL,
                `time` TEXT NOT NULL,
                `durationMinutes` INTEGER NOT NULL DEFAULT 60,
                `isGroup` INTEGER NOT NULL DEFAULT 0,
                `groupName` TEXT,
                `status` INTEGER NOT NULL DEFAULT 0,
                `note` TEXT NOT NULL DEFAULT '',
                `repeatRule` TEXT NOT NULL DEFAULT '',
                `seriesId` TEXT NOT NULL DEFAULT '',
                `isAutoGenerated` INTEGER NOT NULL DEFAULT 0,
                `groupPriceTotal` REAL NOT NULL DEFAULT 0,
                `isDeleted` INTEGER NOT NULL DEFAULT 0,
                `updatedAt` TEXT NOT NULL DEFAULT '',
                `topic` TEXT NOT NULL DEFAULT '',
                `homework` TEXT NOT NULL DEFAULT '',
                `grade` INTEGER NOT NULL DEFAULT 0,
                `privateNote` TEXT NOT NULL DEFAULT '',
                `homeworkSent` INTEGER NOT NULL DEFAULT 0,
                `priceAtDate` REAL NOT NULL DEFAULT 0
            )""")
            if (exists(db, "lessons")) {
                val old = columns(db, "lessons")
                fun col(n: String, f: String) = if (old.contains(n)) "`$n`" else f
                val select = listOf(
                    col("id", "0"), col("studentId", "0"), col("studentIds", "''"),
                    col("date", "''"), col("time", "''"), col("durationMinutes", "60"),
                    col("isGroup", "0"), col("groupName", "NULL"), col("status", "0"),
                    col("note", "''"), col("repeatRule", "''"), col("seriesId", "''"),
                    col("isAutoGenerated", "0"), col("groupPriceTotal", "0"),
                    col("isDeleted", "0"), col("updatedAt", "''"),
                    col("topic", "''"), col("homework", "''"), col("grade", "0"),
                    col("privateNote", "''"), col("homeworkSent", "0"), col("priceAtDate", "0")
                ).joinToString(", ")
                db.execSQL("""INSERT INTO `lessons_new`
                    (id, studentId, studentIds, date, time, durationMinutes, isGroup, groupName,
                     status, note, repeatRule, seriesId, isAutoGenerated, groupPriceTotal,
                     isDeleted, updatedAt, topic, homework, grade, privateNote, homeworkSent, priceAtDate)
                    SELECT $select FROM `lessons`""")
                db.execSQL("UPDATE `lessons_new` SET studentIds = CAST(studentId AS TEXT) WHERE studentIds = '' AND studentId > 0")
                db.execSQL("DROP TABLE `lessons`")
            }
            db.execSQL("ALTER TABLE `lessons_new` RENAME TO `lessons`")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lessons_date ON lessons(date)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lessons_studentId ON lessons(studentId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lessons_seriesId ON lessons(seriesId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lessons_date_status ON lessons(date, status)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lessons_isDeleted ON lessons(isDeleted)")
        }

        // ---------- PAYMENTS ----------
        private fun upgradePayments(db: SupportSQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS `payments_new` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `studentId` INTEGER NOT NULL,
                `amount` REAL NOT NULL,
                `lessonsCount` INTEGER NOT NULL DEFAULT 0,
                `type` TEXT NOT NULL DEFAULT 'CASH',
                `date` TEXT NOT NULL DEFAULT '',
                `comment` TEXT NOT NULL DEFAULT '',
                `updatedAt` TEXT NOT NULL DEFAULT '',
                `isDeleted` INTEGER NOT NULL DEFAULT 0,
                `kind` TEXT NOT NULL DEFAULT 'PAYMENT',
                `refundOfId` INTEGER NOT NULL DEFAULT 0,
                `reason` TEXT NOT NULL DEFAULT '',
                `validUntil` TEXT NOT NULL DEFAULT '',
                `expiredLessons` INTEGER NOT NULL DEFAULT 0
            )""")
            if (exists(db, "payments")) {
                val old = columns(db, "payments")
                fun col(n: String, f: String) = if (old.contains(n)) "`$n`" else f
                val select = listOf(
                    col("id", "0"), col("studentId", "0"), col("amount", "0"),
                    col("lessonsCount", "0"), col("type", "'CASH'"), col("date", "''"),
                    col("comment", "''"), col("updatedAt", "''"), col("isDeleted", "0"),
                    col("kind", "'PAYMENT'"), col("refundOfId", "0"), col("reason", "''"),
                    col("validUntil", "''"), col("expiredLessons", "0")
                ).joinToString(", ")
                db.execSQL("""INSERT INTO `payments_new`
                    (id, studentId, amount, lessonsCount, type, date, comment, updatedAt, isDeleted,
                     kind, refundOfId, reason, validUntil, expiredLessons)
                    SELECT $select FROM `payments`""")
                db.execSQL("DROP TABLE `payments`")
            }
            db.execSQL("ALTER TABLE `payments_new` RENAME TO `payments`")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_payments_studentId ON payments(studentId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_payments_date ON payments(date)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_payments_isDeleted ON payments(isDeleted)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_payments_refundOfId ON payments(refundOfId)")
        }

        // ---------- ТАБЛИЦЫ ЭТАПА 5 ----------
        private fun createStage5Tables(db: SupportSQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS `waitlist` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `studentId` INTEGER NOT NULL,
                `dayOfWeek` INTEGER NOT NULL,
                `fromMinutes` INTEGER NOT NULL,
                `toMinutes` INTEGER NOT NULL,
                `comment` TEXT NOT NULL DEFAULT '',
                `isActive` INTEGER NOT NULL DEFAULT 1,
                `createdAt` TEXT NOT NULL DEFAULT ''
            )""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_waitlist_studentId ON waitlist(studentId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_waitlist_dayOfWeek ON waitlist(dayOfWeek)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_waitlist_isActive ON waitlist(isActive)")

            db.execSQL("""CREATE TABLE IF NOT EXISTS `packages` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `lessonsCount` INTEGER NOT NULL,
                `daysValid` INTEGER NOT NULL DEFAULT 0,
                `fixedPrice` REAL NOT NULL DEFAULT 0,
                `sortOrder` INTEGER NOT NULL DEFAULT 0
            )""")

            db.execSQL("""CREATE TABLE IF NOT EXISTS `sync_queue` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `tableName` TEXT NOT NULL,
                `operation` TEXT NOT NULL,
                `entityId` INTEGER NOT NULL,
                `payload` TEXT NOT NULL,
                `status` TEXT NOT NULL DEFAULT 'pending',
                `attempts` INTEGER NOT NULL DEFAULT 0,
                `lastError` TEXT NOT NULL DEFAULT '',
                `createdAt` INTEGER NOT NULL DEFAULT 0,
                `nextAttemptAt` INTEGER NOT NULL DEFAULT 0
            )""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_queue_status ON sync_queue(status)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_queue_createdAt ON sync_queue(createdAt)")
        }

        // ---------- ТАБЛИЦЫ ЭТАПА 6+ ----------
        private fun createNewTables(db: SupportSQLiteDatabase) {
            db.execSQL("""CREATE TABLE IF NOT EXISTS `price_history` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `studentId` INTEGER NOT NULL,
                `price` REAL NOT NULL,
                `groupPrice` REAL NOT NULL DEFAULT 0,
                `validFrom` TEXT NOT NULL,
                `comment` TEXT NOT NULL DEFAULT '',
                `createdAt` TEXT NOT NULL DEFAULT '',
                `updatedBy` TEXT NOT NULL DEFAULT '',
                `updatedAt` TEXT NOT NULL DEFAULT '',
                `isDeleted` INTEGER NOT NULL DEFAULT 0
            )""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_price_history_studentId ON price_history(studentId)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_price_history_validFrom ON price_history(validFrom)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_price_history_updatedAt ON price_history(updatedAt)")

            db.execSQL("""CREATE TABLE IF NOT EXISTS `sync_conflicts` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `tableName` TEXT NOT NULL,
                `entityId` INTEGER NOT NULL,
                `localJson` TEXT NOT NULL,
                `remoteJson` TEXT NOT NULL,
                `localUpdatedAt` TEXT NOT NULL DEFAULT '',
                `remoteUpdatedAt` TEXT NOT NULL DEFAULT '',
                `detectedAt` TEXT NOT NULL DEFAULT '',
                `resolved` INTEGER NOT NULL DEFAULT 0,
                `resolution` TEXT NOT NULL DEFAULT ''
            )""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_conflicts_resolved ON sync_conflicts(resolved)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_sync_conflicts_tableName ON sync_conflicts(tableName)")

            db.execSQL("""CREATE TABLE IF NOT EXISTS `backup_log` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `fileName` TEXT NOT NULL,
                `filePath` TEXT NOT NULL,
                `sizeBytes` INTEGER NOT NULL DEFAULT 0,
                `createdAt` INTEGER NOT NULL DEFAULT 0,
                `destination` TEXT NOT NULL DEFAULT 'local',
                `success` INTEGER NOT NULL DEFAULT 1,
                `error` TEXT NOT NULL DEFAULT ''
            )""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_backup_log_createdAt ON backup_log(createdAt)")

            db.execSQL("""CREATE TABLE IF NOT EXISTS `booking_requests` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `phone` TEXT NOT NULL DEFAULT '',
                `messenger` TEXT NOT NULL DEFAULT '',
                `date` TEXT NOT NULL,
                `time` TEXT NOT NULL,
                `durationMinutes` INTEGER NOT NULL DEFAULT 60,
                `comment` TEXT NOT NULL DEFAULT '',
                `status` TEXT NOT NULL DEFAULT 'new',
                `studentId` INTEGER NOT NULL DEFAULT 0,
                `lessonId` INTEGER NOT NULL DEFAULT 0,
                `createdAt` TEXT NOT NULL DEFAULT ''
            )""")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_booking_requests_status ON booking_requests(status)")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_booking_requests_date ON booking_requests(date)")
        }

        /** Доводка price_history до версии 16. */
        private fun upgradePriceHistory(db: SupportSQLiteDatabase) {
            if (!exists(db, "price_history")) return
            val cols = columns(db, "price_history")
            if (!cols.contains("updatedBy"))
                db.execSQL("ALTER TABLE price_history ADD COLUMN updatedBy TEXT NOT NULL DEFAULT ''")
            if (!cols.contains("updatedAt"))
                db.execSQL("ALTER TABLE price_history ADD COLUMN updatedAt TEXT NOT NULL DEFAULT ''")
            if (!cols.contains("isDeleted"))
                db.execSQL("ALTER TABLE price_history ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE price_history SET updatedAt = createdAt WHERE updatedAt = '' AND createdAt != ''")
            db.execSQL("UPDATE price_history SET updatedAt = datetime('now') WHERE updatedAt = ''")
            db.execSQL("CREATE INDEX IF NOT EXISTS index_price_history_updatedAt ON price_history(updatedAt)")
        }

        private fun seedPriceHistory(db: SupportSQLiteDatabase) {
            if (!exists(db, "students")) return
            db.execSQL("""
                INSERT INTO price_history (studentId, price, groupPrice, validFrom, comment, createdAt, updatedAt)
                SELECT s.id, s.pricePerLesson, s.groupPricePerLesson,
                       CASE WHEN s.createdAt != '' THEN s.createdAt ELSE date('now') END,
                       'Начальная ставка', date('now'), datetime('now')
                FROM students s
                WHERE s.id NOT IN (SELECT studentId FROM price_history)
            """)
        }

        private fun upgrade(db: SupportSQLiteDatabase) {
            upgradeStudents(db)
            upgradeLessons(db)
            upgradePayments(db)
            createStage5Tables(db)
            createNewTables(db)
            upgradePriceHistory(db)
            seedPriceHistory(db)
        }

        private fun migration(from: Int) = object : Migration(from, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    upgrade(db)
                    Log.d(TAG, "миграция $from → 16 успешна")
                } catch (e: Exception) {
                    Log.e(TAG, "миграция $from → 16 провалилась: ${e.message}")
                    migrationError = e.message
                    throw e
                }
            }
        }

        /** 15 → 16: версионирование истории ставок. */
        private val migration15to16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                upgradePriceHistory(db)
            }
        }

        fun getDatabase(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context).also { INSTANCE = it }
            }

        private fun build(context: Context): AppDatabase {
            SafeBackup.beforeMigration(context)
            return try {
                Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "tutor_database")
                    .addMigrations(
                        migration(1), migration(2), migration(3), migration(4), migration(5),
                        migration(6), migration(7), migration(8), migration(9), migration(10),
                        migration(11), migration(12), migration(13), migration(14), migration(15),
                        migration15to16
                    )
                    .build()
            } catch (e: Exception) {
                Log.e(TAG, "не удалось открыть базу: ${e.message}")
                migrationError = e.message
                SafeBackup.preserveBrokenDatabase(context)
                throw e
            }
        }

        fun resetInstance() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}