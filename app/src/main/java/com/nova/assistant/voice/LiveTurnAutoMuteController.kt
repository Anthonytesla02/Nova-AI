package com.nova.assistant.voice

/**
 * Coordinates low-overhead turn-based auto-muting during Gemini Live voice sessions:
 * - Detects when the user begins speaking and then pauses cleanly.
 * - Immediately signals `autoMuted = true` (plus `audioStreamEnd` once) so upstream Base64/WebSocket
 *   traffic stops and background noise cannot trigger false barge-in while Nova thinks and speaks.
 * - Keeps the microphone muted until BOTH `TurnComplete` and audio playback drain complete,
 *   then unmutes immediately on the next frame/event boundary.
 * - Includes a bounded watchdog timeout so an ignored noise burst never leaves the user muted.
 *
 * Pure Kotlin with zero Android dependencies for fast deterministic JVM testing.
 */
data class AutoMuteDecision(
    val autoMutedChanged: Boolean = false,
    val isAutoMuted: Boolean = false,
    val shouldSendAudioStreamEnd: Boolean = false
)

class LiveTurnAutoMuteController(
    initialEnabled: Boolean = true,
    private val pauseSilenceMs: Long = DEFAULT_PAUSE_SILENCE_MS,
    private val unansweredTimeoutMs: Long = DEFAULT_UNANSWERED_TIMEOUT_MS,
    private val toolCallTimeoutMs: Long = DEFAULT_TOOL_CALL_TIMEOUT_MS
) {
    private var enabled: Boolean = initialEnabled
    private var autoMuted: Boolean = false
    private var userSpeechConfirmed: Boolean = false
    private var consecutiveSpeechFrames: Int = 0
    private var lastSpeechDetectedAtMs: Long = 0L

    private var awaitingAiTurnComplete: Boolean = false
    private var aiActivitySeenSinceMute: Boolean = false
    private var turnCompleteSeen: Boolean = false
    private var autoMutedSinceMs: Long = 0L
    private var expectedTimeoutMs: Long = unansweredTimeoutMs
    private var ignoreAiOutputUntilMs: Long = 0L

    fun isEnabled(): Boolean = enabled

    fun isAutoMuted(): Boolean = autoMuted

    fun setEnabled(enabled: Boolean): AutoMuteDecision {
        this.enabled = enabled
        if (!enabled && autoMuted) {
            return clearAutoMuteState()
        }
        return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = autoMuted)
    }

    fun reset() {
        autoMuted = false
        userSpeechConfirmed = false
        consecutiveSpeechFrames = 0
        lastSpeechDetectedAtMs = 0L
        awaitingAiTurnComplete = false
        aiActivitySeenSinceMute = false
        turnCompleteSeen = false
        autoMutedSinceMs = 0L
        expectedTimeoutMs = unansweredTimeoutMs
        ignoreAiOutputUntilMs = 0L
    }

    fun onAudioFrame(
        rms: Float,
        nowMs: Long,
        isSpeakerphoneBleedWindow: Boolean
    ): AutoMuteDecision {
        if (!enabled || autoMuted) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = autoMuted)
        }

        val effectiveStartThreshold = if (isSpeakerphoneBleedWindow) {
            BLEED_WINDOW_SPEECH_RMS
        } else {
            START_SPEECH_RMS
        }
        val strongImmediateThreshold = if (isSpeakerphoneBleedWindow) {
            BLEED_WINDOW_STRONG_RMS
        } else {
            STRONG_SPEECH_RMS
        }

        if (rms >= strongImmediateThreshold) {
            userSpeechConfirmed = true
            consecutiveSpeechFrames++
            lastSpeechDetectedAtMs = nowMs
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }

        if (rms >= effectiveStartThreshold) {
            consecutiveSpeechFrames++
            lastSpeechDetectedAtMs = nowMs
            if (consecutiveSpeechFrames >= REQUIRED_CONSECUTIVE_SPEECH_FRAMES) {
                userSpeechConfirmed = true
            }
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }

        if (userSpeechConfirmed && rms >= SUSTAIN_SPEECH_RMS && !isSpeakerphoneBleedWindow) {
            lastSpeechDetectedAtMs = nowMs
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }

        // Reset unconfirmed single-frame blips cleanly so micro-clicks never accumulate
        if (!userSpeechConfirmed) {
            consecutiveSpeechFrames = 0
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }

        if (nowMs - lastSpeechDetectedAtMs >= pauseSilenceMs) {
            engageAutoMute(nowMs, fromUserPause = true)
            return AutoMuteDecision(
                autoMutedChanged = true,
                isAutoMuted = true,
                shouldSendAudioStreamEnd = true
            )
        }

        return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
    }

    fun onInputTranscript(nowMs: Long) {
        if (!enabled || autoMuted) return
        userSpeechConfirmed = true
        consecutiveSpeechFrames = REQUIRED_CONSECUTIVE_SPEECH_FRAMES
        lastSpeechDetectedAtMs = nowMs
    }

    fun onAiOutputActivity(nowMs: Long): AutoMuteDecision {
        if (!enabled) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }
        if (nowMs < ignoreAiOutputUntilMs) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = autoMuted)
        }
        aiActivitySeenSinceMute = true
        awaitingAiTurnComplete = true
        turnCompleteSeen = false
        expectedTimeoutMs = AI_REPLY_MAX_STALL_MS

        return if (!autoMuted) {
            engageAutoMute(nowMs, fromUserPause = false)
            AutoMuteDecision(
                autoMutedChanged = true,
                isAutoMuted = true,
                shouldSendAudioStreamEnd = false
            )
        } else {
            AutoMuteDecision(autoMutedChanged = false, isAutoMuted = true)
        }
    }

    fun onToolCallStarted(nowMs: Long): AutoMuteDecision {
        if (!enabled) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }
        aiActivitySeenSinceMute = true
        awaitingAiTurnComplete = true
        turnCompleteSeen = false
        expectedTimeoutMs = toolCallTimeoutMs
        autoMutedSinceMs = nowMs

        return if (!autoMuted) {
            engageAutoMute(nowMs, fromUserPause = false)
            expectedTimeoutMs = toolCallTimeoutMs
            AutoMuteDecision(
                autoMutedChanged = true,
                isAutoMuted = true,
                shouldSendAudioStreamEnd = false
            )
        } else {
            AutoMuteDecision(autoMutedChanged = false, isAutoMuted = true)
        }
    }

    fun onTurnComplete(isPlaybackActive: Boolean, nowMs: Long): AutoMuteDecision {
        turnCompleteSeen = true
        awaitingAiTurnComplete = false
        if (!autoMuted) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }
        if (!isPlaybackActive) {
            return clearAutoMuteState()
        }
        // Wait for playback queue to drain before unmuting; give a generous safety bound
        autoMutedSinceMs = nowMs
        expectedTimeoutMs = AI_PLAYBACK_DRAIN_SAFETY_MS
        return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = true)
    }

    fun onPlaybackEnded(nowMs: Long): AutoMuteDecision {
        if (!autoMuted) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }
        if (turnCompleteSeen || !awaitingAiTurnComplete) {
            return clearAutoMuteState()
        }
        // Playback chunk queue drained while still waiting for TurnComplete
        autoMutedSinceMs = nowMs
        expectedTimeoutMs = POST_DRAIN_TURN_COMPLETE_GRACE_MS
        return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = true)
    }

    fun onInterrupted(nowMs: Long): AutoMuteDecision {
        ignoreAiOutputUntilMs = nowMs + INTERRUPT_COOLDOWN_MS
        return if (autoMuted) {
            clearAutoMuteState()
        } else {
            userSpeechConfirmed = false
            consecutiveSpeechFrames = 0
            turnCompleteSeen = false
            awaitingAiTurnComplete = false
            AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }
    }

    fun onManualInterruptOrUnmute(nowMs: Long): AutoMuteDecision {
        ignoreAiOutputUntilMs = nowMs + INTERRUPT_COOLDOWN_MS
        return if (autoMuted) {
            clearAutoMuteState()
        } else {
            userSpeechConfirmed = false
            consecutiveSpeechFrames = 0
            AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }
    }

    fun evaluateWatchdog(nowMs: Long, isPlaybackActive: Boolean): AutoMuteDecision {
        if (!autoMuted) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = false)
        }
        if (isPlaybackActive) {
            return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = true)
        }
        val elapsed = nowMs - autoMutedSinceMs
        if (elapsed >= expectedTimeoutMs) {
            return clearAutoMuteState()
        }
        return AutoMuteDecision(autoMutedChanged = false, isAutoMuted = true)
    }

    private fun engageAutoMute(nowMs: Long, fromUserPause: Boolean) {
        autoMuted = true
        userSpeechConfirmed = false
        consecutiveSpeechFrames = 0
        awaitingAiTurnComplete = true
        turnCompleteSeen = false
        autoMutedSinceMs = nowMs
        if (fromUserPause) {
            aiActivitySeenSinceMute = false
            expectedTimeoutMs = unansweredTimeoutMs
        } else {
            aiActivitySeenSinceMute = true
            expectedTimeoutMs = AI_REPLY_MAX_STALL_MS
        }
    }

    private fun clearAutoMuteState(): AutoMuteDecision {
        val wasMuted = autoMuted
        autoMuted = false
        userSpeechConfirmed = false
        consecutiveSpeechFrames = 0
        awaitingAiTurnComplete = false
        aiActivitySeenSinceMute = false
        turnCompleteSeen = false
        autoMutedSinceMs = 0L
        expectedTimeoutMs = unansweredTimeoutMs
        return AutoMuteDecision(
            autoMutedChanged = wasMuted,
            isAutoMuted = false,
            shouldSendAudioStreamEnd = false
        )
    }

    companion object {
        const val START_SPEECH_RMS = 0.065f
        const val STRONG_SPEECH_RMS = 0.115f
        const val SUSTAIN_SPEECH_RMS = 0.045f
        const val BLEED_WINDOW_SPEECH_RMS = 0.24f
        const val BLEED_WINDOW_STRONG_RMS = 0.28f
        const val REQUIRED_CONSECUTIVE_SPEECH_FRAMES = 2

        const val DEFAULT_PAUSE_SILENCE_MS = 850L
        const val DEFAULT_UNANSWERED_TIMEOUT_MS = 4_500L
        const val DEFAULT_TOOL_CALL_TIMEOUT_MS = 10_000L
        const val AI_REPLY_MAX_STALL_MS = 12_000L
        const val AI_PLAYBACK_DRAIN_SAFETY_MS = 6_000L
        const val POST_DRAIN_TURN_COMPLETE_GRACE_MS = 1_500L
        const val INTERRUPT_COOLDOWN_MS = 700L
    }
}
