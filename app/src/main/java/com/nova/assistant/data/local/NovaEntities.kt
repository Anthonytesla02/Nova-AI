package com.nova.assistant.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["conversationId"])]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val conversationId: Long,
    val role: String,
    val content: String,
    val isOfflineResponse: Boolean = false,
    val actionSummary: String? = null,
    val timestamp: Long
)

@Entity(tableName = "task_history")
data class TaskHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val instruction: String,
    val planSummary: String,
    val status: String,
    val stepsExecuted: Int,
    val totalSteps: Int,
    val feedbackMessage: String,
    val createdAt: Long
)

@Entity(tableName = "skills")
data class SkillEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val description: String,
    val workflowJson: String,
    val triggerPhrasesCsv: String,
    val isFromDemonstration: Boolean = false,
    val runCount: Int = 0,
    val lastRunStatus: String? = null,
    val lastRunAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "skill_execution_logs",
    foreignKeys = [
        ForeignKey(
            entity = SkillEntity::class,
            parentColumns = ["id"],
            childColumns = ["skillId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["skillId"])]
)
data class SkillExecutionLogEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val skillId: Long,
    val skillName: String,
    val status: String,
    val stepsCompleted: Int,
    val totalSteps: Int,
    val parametersUsedJson: String,
    val stepLogsJson: String,
    val summaryMessage: String,
    val startedAt: Long,
    val finishedAt: Long
)

@Entity(
    tableName = "contextual_memories",
    indices = [
        Index(value = ["category"]),
        Index(value = ["updatedAt"])
    ]
)
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val category: String,
    val title: String,
    val content: String,
    val source: String = "USER",
    val importance: Int = 3,
    val usageCount: Int = 1,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "notes_tasks",
    indices = [
        Index(value = ["entryType"]),
        Index(value = ["isCompleted", "position"])
    ]
)
data class NoteTaskEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val entryType: String = "TASK",
    val title: String,
    val content: String = "",
    val category: String = "General",
    val position: Int = 1,
    val isCompleted: Boolean = false,
    val dueHint: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long? = null
)
