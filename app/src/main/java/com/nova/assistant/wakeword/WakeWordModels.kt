package com.nova.assistant.wakeword

enum class WakeWordState(val label: String) {
    DISABLED("Disabled"),
    STARTING("Starting standby..."),
    LISTENING("Standby · Listening for \"Hey Nova\""),
    WAKE_DETECTED("Heard \"Hey Nova\""),
    CONNECTING("Connecting Nova Live..."),
    CONVERSATION("Live Conversation Active"),
    RETURNING_TO_STANDBY("Returning to standby..."),
    ERROR("Attention needed")
}

enum class WakeWordSensitivity(
    val label: String,
    val description: String,
    val keywordsScore: Float,
    val keywordsThreshold: Float,
    val minRmsGate: Float
) {
    LOW(
        label = "Conservative",
        description = "Fewer false triggers in noisy rooms; requires a clear \"Hey Nova\".",
        keywordsScore = 1.25f,
        keywordsThreshold = 0.34f,
        minRmsGate = 0.0060f
    ),
    BALANCED(
        label = "Balanced",
        description = "Recommended accuracy and battery balance for everyday standby.",
        keywordsScore = 1.55f,
        keywordsThreshold = 0.24f,
        minRmsGate = 0.0035f
    ),
    HIGH(
        label = "Responsive",
        description = "Picks up softer \"Hey Nova\" from farther away.",
        keywordsScore = 1.85f,
        keywordsThreshold = 0.16f,
        minRmsGate = 0.0018f
    );

    companion object {
        fun fromRaw(raw: String?): WakeWordSensitivity {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: BALANCED
        }
    }
}

enum class WakeWordTimeoutPhase {
    NONE,
    MONITORING,
    PROMPTED_STILL_THERE,
    GRACE_COUNTDOWN,
    ENDING
}

data class WakeWordSettings(
    val enabled: Boolean = false,
    val wakePhrase: String = DEFAULT_WAKE_PHRASE,
    val sleepPhrase: String = DEFAULT_SLEEP_PHRASE,
    val sensitivity: WakeWordSensitivity = WakeWordSensitivity.BALANCED,
    val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    val conversationTimeoutSec: Int = DEFAULT_CONVERSATION_TIMEOUT_SEC,
    val timeoutGraceSec: Int = DEFAULT_TIMEOUT_GRACE_SEC,
    val returnToStandbyAfterConversation: Boolean = true,
    val speakTimeoutClosingAck: Boolean = true,
    val acknowledgePhrase: String = "I'm listening.",
    val timeoutPromptPhrase: String = "Still there?",
    val closingAckPhrase: String = "Going back to standby."
) {
    companion object {
        const val DEFAULT_WAKE_PHRASE = "Hey Nova"
        const val DEFAULT_SLEEP_PHRASE = "Nova sleep"
        const val DEFAULT_COOLDOWN_MS = 3_500L
        const val DEFAULT_CONVERSATION_TIMEOUT_SEC = 25
        const val DEFAULT_TIMEOUT_GRACE_SEC = 8
        const val MIN_CONVERSATION_TIMEOUT_SEC = 10
        const val MAX_CONVERSATION_TIMEOUT_SEC = 90
    }
}

data class WakeWordStatusSnapshot(
    val state: WakeWordState = WakeWordState.DISABLED,
    val activePhrase: String = WakeWordSettings.DEFAULT_WAKE_PHRASE,
    val statusMessage: String = "Wake-word standby is off.",
    val errorMessage: String? = null,
    val lastDetectionTimestampMs: Long = 0L,
    val lastDetectedPhrase: String? = null,
    val detectionCount: Int = 0,
    val timeoutPhase: WakeWordTimeoutPhase = WakeWordTimeoutPhase.NONE,
    val serviceRunning: Boolean = false,
    val micHardwareReleased: Boolean = true,
    val isSelfPlaybackSuppressed: Boolean = false,
    val modelAssetsReady: Boolean = false
)

object WakeWordStateMachine {
    fun canTransition(from: WakeWordState, to: WakeWordState): Boolean {
        if (from == to) return true
        return when (from) {
            WakeWordState.DISABLED -> to in setOf(
                WakeWordState.STARTING,
                WakeWordState.ERROR
            )
            WakeWordState.STARTING -> to in setOf(
                WakeWordState.LISTENING,
                WakeWordState.DISABLED,
                WakeWordState.ERROR
            )
            WakeWordState.LISTENING -> to in setOf(
                WakeWordState.WAKE_DETECTED,
                WakeWordState.CONVERSATION,
                WakeWordState.DISABLED,
                WakeWordState.ERROR
            )
            WakeWordState.WAKE_DETECTED -> to in setOf(
                WakeWordState.CONNECTING,
                WakeWordState.RETURNING_TO_STANDBY,
                WakeWordState.DISABLED,
                WakeWordState.ERROR
            )
            WakeWordState.CONNECTING -> to in setOf(
                WakeWordState.CONVERSATION,
                WakeWordState.RETURNING_TO_STANDBY,
                WakeWordState.DISABLED,
                WakeWordState.ERROR
            )
            WakeWordState.CONVERSATION -> to in setOf(
                WakeWordState.RETURNING_TO_STANDBY,
                WakeWordState.LISTENING,
                WakeWordState.DISABLED,
                WakeWordState.ERROR
            )
            WakeWordState.RETURNING_TO_STANDBY -> to in setOf(
                WakeWordState.LISTENING,
                WakeWordState.STARTING,
                WakeWordState.DISABLED,
                WakeWordState.ERROR
            )
            WakeWordState.ERROR -> to in setOf(
                WakeWordState.STARTING,
                WakeWordState.RETURNING_TO_STANDBY,
                WakeWordState.DISABLED
            )
        }
    }
}
