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
        MessageTemplate::class, TemplateValue::class, SentMessage::class, Reminder::class,
        Tag::class, ConversationTag::class, MessageTag::class, AutoReply::class, AutoReplySent::class,
        SavedPlace::class,
    ],
    version = 15,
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

        /** Adds message templates and saved placeholder values. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `templates` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`body` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `template_values` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`value` TEXT NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_template_values_name` ON `template_values` (`name`)")
            }
        }

        /** Adds the searchable history of scheduled sends. */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sent_messages` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`scheduleId` INTEGER NOT NULL, " +
                        "`scheduleName` TEXT NOT NULL, " +
                        "`at` INTEGER NOT NULL, " +
                        "`recipients` TEXT NOT NULL, " +
                        "`numbers` TEXT NOT NULL, " +
                        "`text` TEXT NOT NULL, " +
                        "`isGroup` INTEGER NOT NULL, " +
                        "`isTest` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sent_messages_at` ON `sent_messages` (`at`)")
            }
        }

        /** Adds reply reminders and to-dos. */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reminders` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`threadId` INTEGER, " +
                        "`title` TEXT NOT NULL, " +
                        "`note` TEXT NOT NULL, " +
                        "`at` INTEGER NOT NULL, " +
                        "`done` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reminders_at` ON `reminders` (`at`)")
            }
        }

        /** Adds tags for conversations and single messages. */
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tags` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `conversation_tags` (" +
                        "`threadId` INTEGER NOT NULL, " +
                        "`tagId` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`threadId`, `tagId`), " +
                        "FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversation_tags_tagId` ON `conversation_tags` (`tagId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `message_tags` (" +
                        "`messageId` INTEGER NOT NULL, " +
                        "`isMms` INTEGER NOT NULL, " +
                        "`tagId` INTEGER NOT NULL, " +
                        "`threadId` INTEGER NOT NULL, " +
                        "`body` TEXT NOT NULL, " +
                        "`date` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`messageId`, `isMms`, `tagId`), " +
                        "FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_message_tags_tagId` ON `message_tags` (`tagId`)")
            }
        }

        /** Lets a schedule tag the texts it sends. */
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `schedules` ADD COLUMN `tag` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Adds auto-reply rules and their per-person cooldown. */
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `auto_replies` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, " +
                        "`matchKind` TEXT NOT NULL, " +
                        "`pattern` TEXT NOT NULL, " +
                        "`daysMask` INTEGER NOT NULL, " +
                        "`startMinute` INTEGER NOT NULL, " +
                        "`endMinute` INTEGER NOT NULL, " +
                        "`reply` TEXT NOT NULL, " +
                        "`cooldownMinutes` INTEGER NOT NULL, " +
                        "`contactsOnly` INTEGER NOT NULL, " +
                        "`position` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `auto_reply_sent` (" +
                        "`ruleId` INTEGER NOT NULL, " +
                        "`number` TEXT NOT NULL, " +
                        "`at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`ruleId`, `number`))"
                )
            }
        }

        /** Adds the "only while driving" option to auto-replies. */
        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `auto_replies` ADD COLUMN `whileDriving` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds location replies: people filter, delay, away-from-home and not-driving. */
        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `auto_replies` ADD COLUMN `notDriving` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `auto_replies` ADD COLUMN `awayFromHome` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `auto_replies` ADD COLUMN `delayMinutes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `auto_replies` ADD COLUMN `fromPeople` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Adds per-folder auto-delete of old texts. */
        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `folders` ADD COLUMN `autoDeleteDays` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds places you name yourself for location auto-replies. */
        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_places` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`latitude` REAL NOT NULL, " +
                        "`longitude` REAL NOT NULL, " +
                        "`radiusM` REAL NOT NULL)"
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "scheduled-texts.db",
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15).build().also { instance = it }
            }
    }
}
