package org.fossify.messages.scheduled.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Source::class, RecipientGroup::class, Member::class, Schedule::class, LogEntry::class,
        SentTo::class, Folder::class, FolderRule::class, ThreadFolder::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        /** Adds the Activity log table without touching existing sources, groups or schedules. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `log` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`at` INTEGER NOT NULL, " +
                        "`scheduleId` INTEGER, " +
                        "`scheduleName` TEXT NOT NULL, " +
                        "`level` TEXT NOT NULL, " +
                        "`message` TEXT NOT NULL)"
                )
            }
        }

        /** Adds the "send as group" option; existing schedules keep sending one text per number. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `schedules` ADD COLUMN `sendAsGroup` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds reply tracking and conversation folders. */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sent_to` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`scheduleId` INTEGER NOT NULL, " +
                        "`number` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`at` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sent_to_number` ON `sent_to` (`number`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `folders` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`position` INTEGER NOT NULL, " +
                        "`notify` INTEGER NOT NULL, " +
                        "`markRead` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `folder_rules` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`folderId` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "`value` TEXT NOT NULL, " +
                        "FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_folder_rules_folderId` ON `folder_rules` (`folderId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `thread_folders` (" +
                        "`threadId` INTEGER NOT NULL, " +
                        "`folderId` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`threadId`), " +
                        "FOREIGN KEY(`folderId`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_thread_folders_folderId` ON `thread_folders` (`folderId`)")
            }
        }

        /** Rules get their own priority order; existing rules keep the order they were created in. */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `folder_rules` ADD COLUMN `position` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `folder_rules` SET `position` = `id`")
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "scheduled-texts.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build().also { instance = it }
            }
    }
}
