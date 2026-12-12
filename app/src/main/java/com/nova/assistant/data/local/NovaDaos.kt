package com.nova.assistant.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestConversation(): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Query("UPDATE conversations SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateConversationMeta(id: Long, title: String, updatedAt: Long)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)
}

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp ASC, id ASC")
    fun observeMessages(conversationId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun getRecentMessages(conversationId: Long, limit: Int): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun clearConversationMessages(conversationId: Long)
}

@Dao
interface TaskHistoryDao {
    @Query("SELECT * FROM task_history ORDER BY createdAt DESC LIMIT 50")
    fun observeRecentTasks(): Flow<List<TaskHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: TaskHistoryEntity): Long

    @Query(
        """
        UPDATE task_history 
        SET status = :status, stepsExecuted = :stepsExecuted, feedbackMessage = :feedbackMessage 
        WHERE id = :id
        """
    )
    suspend fun updateTaskStatus(
        id: Long,
        status: String,
        stepsExecuted: Int,
        feedbackMessage: String
    )

    @Query("DELETE FROM task_history")
    suspend fun clearTasks()
}

@Dao
interface SkillDao {
    @Query("SELECT * FROM skills ORDER BY updatedAt DESC")
    fun observeAllSkills(): Flow<List<SkillEntity>>

    @Query("SELECT * FROM skills ORDER BY updatedAt DESC")
    suspend fun getAllSkillsSnapshot(): List<SkillEntity>

    @Query("SELECT * FROM skills WHERE id = :id")
    suspend fun getSkillById(id: Long): SkillEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkill(skill: SkillEntity): Long

    @Update
    suspend fun updateSkill(skill: SkillEntity)

    @Query("UPDATE skills SET name = :name, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameSkill(id: Long, name: String, updatedAt: Long)

    @Query("UPDATE skills SET runCount = runCount + 1, lastRunStatus = :status, lastRunAt = :runAt WHERE id = :id")
    suspend fun recordSkillRun(id: Long, status: String, runAt: Long)

    @Query("DELETE FROM skills WHERE id = :id")
    suspend fun deleteSkill(id: Long)
}

@Dao
interface SkillExecutionLogDao {
    @Query("SELECT * FROM skill_execution_logs ORDER BY startedAt DESC LIMIT 100")
    fun observeAllLogs(): Flow<List<SkillExecutionLogEntity>>

    @Query("SELECT * FROM skill_execution_logs WHERE skillId = :skillId ORDER BY startedAt DESC LIMIT 30")
    fun observeLogsForSkill(skillId: Long): Flow<List<SkillExecutionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: SkillExecutionLogEntity): Long

    @Query("DELETE FROM skill_execution_logs")
    suspend fun clearAllLogs()
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM contextual_memories ORDER BY importance DESC, updatedAt DESC")
    fun observeAllMemories(): Flow<List<MemoryEntity>>

    @Query("SELECT * FROM contextual_memories ORDER BY importance DESC, updatedAt DESC")
    suspend fun getAllMemoriesSnapshot(): List<MemoryEntity>

    @Query("SELECT * FROM contextual_memories WHERE category = :category AND LOWER(title) = LOWER(:title) LIMIT 1")
    suspend fun findByCategoryAndTitle(category: String, title: String): MemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(memory: MemoryEntity): Long

    @Update
    suspend fun updateMemory(memory: MemoryEntity)

    @Query("UPDATE contextual_memories SET usageCount = usageCount + 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun incrementUsage(id: Long, updatedAt: Long)

    @Query("DELETE FROM contextual_memories WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    @Query("DELETE FROM contextual_memories WHERE category = :category")
    suspend fun clearCategory(category: String)

    @Query("DELETE FROM contextual_memories")
    suspend fun clearAllMemories()
}

@Dao
interface NoteTaskDao {
    @Query("SELECT * FROM notes_tasks ORDER BY isCompleted ASC, position ASC, createdAt ASC")
    fun observeAll(): Flow<List<NoteTaskEntity>>

    @Query("SELECT * FROM notes_tasks ORDER BY isCompleted ASC, position ASC, createdAt ASC")
    suspend fun getAllSnapshot(): List<NoteTaskEntity>

    @Query("SELECT * FROM notes_tasks WHERE entryType = 'TASK' AND isCompleted = 0 ORDER BY position ASC, createdAt ASC")
    suspend fun getActiveTasksOrdered(): List<NoteTaskEntity>

    @Query("SELECT COALESCE(MAX(position), 0) FROM notes_tasks WHERE entryType = 'TASK' AND isCompleted = 0")
    suspend fun getMaxActiveTaskPosition(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: NoteTaskEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<NoteTaskEntity>): List<Long>

    @Update
    suspend fun update(entry: NoteTaskEntity)

    @Update
    suspend fun updateAll(entries: List<NoteTaskEntity>)

    @Query("UPDATE notes_tasks SET isCompleted = :completed, completedAt = :completedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setCompleted(id: Long, completed: Boolean, completedAt: Long?, updatedAt: Long)

    @Query("DELETE FROM notes_tasks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM notes_tasks WHERE entryType = 'TASK' AND isCompleted = 1")
    suspend fun clearCompletedTasks()
}
