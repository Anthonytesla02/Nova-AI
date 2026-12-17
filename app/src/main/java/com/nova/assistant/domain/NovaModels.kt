package com.nova.assistant.domain

import kotlinx.serialization.Serializable

enum class NovaAvatarState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    OFFLINE,
    ERROR
}

enum class MessageRole {
    USER,
    ASSISTANT,
    SYSTEM
}

enum class OfflineSpeechStatus {
    SUPPORTED_ON_DEVICE,
    SUPPORTED_PREFER_OFFLINE,
    UNAVAILABLE_ON_DEVICE
}

enum class TaskExecutionStatus {
    PENDING_CONFIRMATION,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Serializable
enum class AutomationActionType {
    OPEN_APP,
    FIND_AND_CLICK,
    FIND_AND_INPUT,
    SUBMIT_SEARCH,
    SCROLL,
    SWIPE,
    PRESS_BACK,
    PRESS_HOME,
    WAIT,
    READ_SCREEN
}

@Serializable
enum class ScrollDirection {
    UP,
    DOWN,
    LEFT,
    RIGHT
}

@Serializable
data class AutomationStep(
    val action: AutomationActionType,
    val appName: String? = null,
    val packageName: String? = null,
    val targetText: String? = null,
    val targetDescription: String? = null,
    val targetViewId: String? = null,
    val inputText: String? = null,
    val direction: ScrollDirection? = null,
    val delayMs: Long = 650L
)

@Serializable
data class AutomationPlan(
    val summary: String,
    val requiresConfirmation: Boolean = false,
    val confirmationPrompt: String? = null,
    val steps: List<AutomationStep> = emptyList()
)

data class ParsedAssistantReply(
    val spokenAndDisplayText: String,
    val automationPlan: AutomationPlan?,
    val taskPlan: TaskPlan? = null,
    val memorySignals: List<MemorySignal> = emptyList()
)

data class PendingConfirmationTask(
    val taskId: Long,
    val originalInstruction: String,
    val plan: AutomationPlan,
    val reason: String,
    val taskPlan: TaskPlan? = null
)

data class PermissionSnapshot(
    val microphoneGranted: Boolean,
    val overlayGranted: Boolean,
    val accessibilityEnabled: Boolean,
    val notificationsGranted: Boolean,
    val locationGranted: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false
)

enum class AvatarCueType {
    TAP_LOOK,
    INPUT_TEXT,
    SCROLL,
    APP_SWITCH,
    HAPPY_TAP
}

data class AvatarScreenCue(
    val id: Long,
    val type: AvatarCueType,
    val targetScreenX: Float? = null,
    val targetScreenY: Float? = null,
    val direction: ScrollDirection? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

