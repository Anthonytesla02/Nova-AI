package com.nova.assistant.domain

import kotlinx.serialization.Serializable

@Serializable
enum class TaskStageType {
    WEB_RESEARCH,
    ORGANIZE_SUMMARY,
    RUN_SKILL,
    PREPARE_EMAIL,
    UI_AUTOMATION,
    READ_SCREEN,
    SAVE_MEMORY,
    CHECK_WEATHER,
    MANAGE_NOTES_TASKS
}

@Serializable
data class TaskStage(
    val id: String = "",
    val type: TaskStageType,
    val explanation: String = "",
    val query: String? = null,
    val summaryInstruction: String? = null,
    val skillName: String? = null,
    val parameters: Map<String, String> = emptyMap(),
    val emailTo: String? = null,
    val emailSubject: String? = null,
    val emailBodyTemplate: String? = null,
    val uiSteps: List<AutomationStep> = emptyList(),
    val memoryCategory: String? = null,
    val memoryTitle: String? = null,
    val memoryContent: String? = null,
    val weatherLocation: String? = null,
    val weatherTimeframe: String? = null,
    val notesAction: String? = null,
    val noteItems: List<String> = emptyList(),
    val noteTitle: String? = null,
    val noteContent: String? = null,
    val noteIndex: Int? = null,
    val noteAppName: String? = null,
    val requiresApproval: Boolean = false
)

@Serializable
data class TaskPlan(
    val summary: String,
    val explanation: String = "",
    val requiresConfirmation: Boolean = false,
    val confirmationPrompt: String? = null,
    val stages: List<TaskStage> = emptyList()
)

data class PendingExternalAction(
    val taskId: Long,
    val title: String,
    val recipient: String,
    val subject: String,
    val body: String,
    val reason: String
)
