package com.nova.assistant.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ConversationEntity::class,
        MessageEntity::class,
        TaskHistoryEntity::class,
        SkillEntity::class,
        SkillExecutionLogEntity::class,
        MemoryEntity::class,
        NoteTaskEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class NovaDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun taskHistoryDao(): TaskHistoryDao
    abstract fun skillDao(): SkillDao
    abstract fun skillExecutionLogDao(): SkillExecutionLogDao
    abstract fun memoryDao(): MemoryDao
    abstract fun noteTaskDao(): NoteTaskDao

    companion object {
        @Volatile
        private var INSTANCE: NovaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `skills` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `workflowJson` TEXT NOT NULL,
                        `triggerPhrasesCsv` TEXT NOT NULL,
                        `isFromDemonstration` INTEGER NOT NULL DEFAULT 0,
                        `runCount` INTEGER NOT NULL DEFAULT 0,
                        `lastRunStatus` TEXT,
                        `lastRunAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `skill_execution_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `skillId` INTEGER NOT NULL,
                        `skillName` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `stepsCompleted` INTEGER NOT NULL,
                        `totalSteps` INTEGER NOT NULL,
                        `parametersUsedJson` TEXT NOT NULL,
                        `stepLogsJson` TEXT NOT NULL,
                        `summaryMessage` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `finishedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`skillId`) REFERENCES `skills`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_skill_execution_logs_skillId` ON `skill_execution_logs` (`skillId`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `contextual_memories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `category` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `source` TEXT NOT NULL DEFAULT 'USER',
                        `importance` INTEGER NOT NULL DEFAULT 3,
                        `usageCount` INTEGER NOT NULL DEFAULT 1,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_contextual_memories_category` ON `contextual_memories` (`category`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_contextual_memories_updatedAt` ON `contextual_memories` (`updatedAt`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notes_tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `entryType` TEXT NOT NULL DEFAULT 'TASK',
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL DEFAULT '',
                        `category` TEXT NOT NULL DEFAULT 'General',
                        `position` INTEGER NOT NULL DEFAULT 1,
                        `isCompleted` INTEGER NOT NULL DEFAULT 0,
                        `dueHint` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `completedAt` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notes_tasks_entryType` ON `notes_tasks` (`entryType`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notes_tasks_isCompleted_position` ON `notes_tasks` (`isCompleted`, `position`)"
                )
            }
        }

        fun getInstance(context: Context): NovaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NovaDatabase::class.java,
                    "nova_assistant.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
