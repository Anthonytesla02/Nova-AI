package com.nova.assistant.wakeword

enum class TimeoutAction {
    NONE,
    SPEAK_STILL_THERE_PROMPT,
    END_CONVERSATION_AND_RETURN
}

/**
 * Pure deterministic Smart Conversation Timeout controller.
 * - Pauses inactivity countdown whenever Nova or the user is actively speaking.
 * - Fires "Still there?" once after [inactivityTimeoutSec] of continuous silence.
 * - Cancels countdown immediately if the user speaks during the [gracePeriodSec] window.
 * - Triggers clean session end & standby return if silence persists past the grace period.
 */
class WakeWordTimeoutController(
    inactivityTimeoutSec: Int = WakeWordSettings.DEFAULT_CONVERSATION_TIMEOUT_SEC,
    gracePeriodSec: Int = WakeWordSettings.DEFAULT_TIMEOUT_GRACE_SEC
) {
    private var inactivityTimeoutMs: Long = inactivityTimeoutSec.coerceIn(
        WakeWordSettings.MIN_CONVERSATION_TIMEOUT_SEC,
        WakeWordSettings.MAX_CONVERSATION_TIMEOUT_SEC
    ) * 1_000L

    private var gracePeriodMs: Long = gracePeriodSec.coerceIn(4, 20) * 1_000L

    var phase: WakeWordTimeoutPhase = WakeWordTimeoutPhase.NONE
        private set

    private var lastActivityMs: Long = 0L
    private var promptCompletedMs: Long = 0L
    private var conversationBusy: Boolean = false

    fun configure(inactivityTimeoutSec: Int, gracePeriodSec: Int) {
        inactivityTimeoutMs = inactivityTimeoutSec.coerceIn(
            WakeWordSettings.MIN_CONVERSATION_TIMEOUT_SEC,
            WakeWordSettings.MAX_CONVERSATION_TIMEOUT_SEC
        ) * 1_000L
        gracePeriodMs = gracePeriodSec.coerceIn(4, 20) * 1_000L
    }

    fun startMonitoring(nowMs: Long) {
        phase = WakeWordTimeoutPhase.MONITORING
        lastActivityMs = nowMs
        promptCompletedMs = 0L
        conversationBusy = false
    }

    fun stopMonitoring() {
        phase = WakeWordTimeoutPhase.NONE
        lastActivityMs = 0L
        promptCompletedMs = 0L
        conversationBusy = false
    }

    fun setConversationBusy(busy: Boolean, nowMs: Long) {
        if (busy) {
            conversationBusy = true
            lastActivityMs = nowMs
        } else {
            if (conversationBusy) {
                lastActivityMs = nowMs
            }
            conversationBusy = false
        }
    }

    fun markUserActivity(nowMs: Long) {
        lastActivityMs = nowMs
        if (phase == WakeWordTimeoutPhase.PROMPTED_STILL_THERE ||
            phase == WakeWordTimeoutPhase.GRACE_COUNTDOWN
        ) {
            phase = WakeWordTimeoutPhase.MONITORING
            promptCompletedMs = 0L
        }
    }

    fun markStillTherePromptFinished(nowMs: Long) {
        if (phase == WakeWordTimeoutPhase.PROMPTED_STILL_THERE) {
            phase = WakeWordTimeoutPhase.GRACE_COUNTDOWN
            promptCompletedMs = nowMs
        }
    }

    fun evaluate(nowMs: Long): TimeoutAction {
        return when (phase) {
            WakeWordTimeoutPhase.NONE,
            WakeWordTimeoutPhase.ENDING,
            WakeWordTimeoutPhase.PROMPTED_STILL_THERE -> TimeoutAction.NONE

            WakeWordTimeoutPhase.MONITORING -> {
                if (conversationBusy) {
                    lastActivityMs = nowMs
                    return TimeoutAction.NONE
                }
                if (nowMs - lastActivityMs >= inactivityTimeoutMs) {
                    phase = WakeWordTimeoutPhase.PROMPTED_STILL_THERE
                    TimeoutAction.SPEAK_STILL_THERE_PROMPT
                } else {
                    TimeoutAction.NONE
                }
            }

            WakeWordTimeoutPhase.GRACE_COUNTDOWN -> {
                if (conversationBusy) {
                    phase = WakeWordTimeoutPhase.MONITORING
                    lastActivityMs = nowMs
                    promptCompletedMs = 0L
                    return TimeoutAction.NONE
                }
                if (promptCompletedMs > 0L && nowMs - promptCompletedMs >= gracePeriodMs) {
                    phase = WakeWordTimeoutPhase.ENDING
                    TimeoutAction.END_CONVERSATION_AND_RETURN
                } else {
                    TimeoutAction.NONE
                }
            }
        }
    }
}
