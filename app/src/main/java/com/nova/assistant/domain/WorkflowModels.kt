package com.nova.assistant.domain

import kotlinx.serialization.Serializable

enum class DemonstrationRecordingState {
    IDLE,
    RECORDING,
    PAUSED,
    REVIEWING
}

enum class WorkflowExecutionState {
    IDLE,
    RUNNING,
    PAUSED,
    AWAITING_CONFIRMATION,
    AWAITING_USER_ASSISTANCE,
    COMPLETED,
    FAILED,
    STOPPED
}

@Serializable
enum class ConditionType {
    ALWAYS,
    IF_ELEMENT_EXISTS,
    IF_ELEMENT_NOT_EXISTS,
    IF_ON_SCREEN_TEXT,
    IF_PACKAGE_IS
}

@Serializable
data class StepCondition(
    val type: ConditionType = ConditionType.ALWAYS,
    val targetText: String? = null,
    val targetViewId: String? = null,
    val packageName: String? = null
)

@Serializable
data class WorkflowParameter(
    val key: String,
    val label: String,
    val defaultValue: String = "",
    val required: Boolean = true
)

@Serializable
data class WorkflowStep(
    val id: String,
    val action: AutomationActionType,
    val appName: String? = null,
    val packageName: String? = null,
    val targetText: String? = null,
    val targetDescription: String? = null,
    val targetViewId: String? = null,
    val targetClassName: String? = null,
    val boundsHint: String? = null,
    val inputText: String? = null,
    val parameterKey: String? = null,
    val direction: ScrollDirection? = null,
    val delayMs: Long = 700L,
    val condition: StepCondition = StepCondition(),
    val screenStateHint: String? = null,
    val retryCount: Int = 2,
    val allowScrollRecovery: Boolean = true,
    val requiresConfirmation: Boolean = false
)

@Serializable
data class WorkflowDefinition(
    val purpose: String = "",
    val triggerPhrases: List<String> = emptyList(),
    val parameters: List<WorkflowParameter> = emptyList(),
    val steps: List<WorkflowStep> = emptyList(),
    val requiresConfirmation: Boolean = false
)

@Serializable
data class DemonstratedInteraction(
    val id: String,
    val timestamp: Long,
    val action: AutomationActionType,
    val packageName: String? = null,
    val appName: String? = null,
    val viewId: String? = null,
    val elementText: String? = null,
    val elementDescription: String? = null,
    val className: String? = null,
    val boundsHint: String? = null,
    val inputValue: String? = null,
    val direction: ScrollDirection? = null,
    val screenStateSummary: String? = null,
    val isParameterCandidate: Boolean = false,
    val suggestedParamKey: String? = null
)

@Serializable
data class StepExecutionLogEntry(
    val stepIndex: Int,
    val actionLabel: String,
    val status: String,
    val recoveryAttempted: Boolean = false,
    val detail: String = "",
    val durationMs: Long = 0L
)

data class PendingSkillParameterPrompt(
    val skillId: Long,
    val skillName: String,
    val definition: WorkflowDefinition,
    val prefilledValues: Map<String, String>
)

data class UserAssistancePrompt(
    val skillId: Long?,
    val workflowName: String,
    val stepIndex: Int,
    val totalSteps: Int,
    val failureReason: String,
    val currentScreenSummary: String?
)

data class LiveWorkflowProgress(
    val workflowName: String,
    val currentStep: Int,
    val totalSteps: Int,
    val stepDescription: String,
    val executionState: WorkflowExecutionState
)
