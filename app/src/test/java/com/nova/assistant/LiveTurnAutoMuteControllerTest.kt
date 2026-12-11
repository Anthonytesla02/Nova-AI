package com.nova.assistant

import com.nova.assistant.voice.LiveTurnAutoMuteController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTurnAutoMuteControllerTest {

    @Test
    fun mutesImmediatelyAfterUserPauseAndUnmutesRightAfterAiPlaybackFinishes() {
        val controller = LiveTurnAutoMuteController(
            initialEnabled = true,
            pauseSilenceMs = 850L
        )

        // Quiet ambient background noise should never trigger speech or mute
        val idleDecision = controller.onAudioFrame(rms = 0.02f, nowMs = 1_000L, isSpeakerphoneBleedWindow = false)
        assertFalse(idleDecision.isAutoMuted)
        assertFalse(idleDecision.shouldSendAudioStreamEnd)

        // User speaks across consecutive frames
        assertFalse(controller.onAudioFrame(rms = 0.09f, nowMs = 1_100L, isSpeakerphoneBleedWindow = false).isAutoMuted)
        assertFalse(controller.onAudioFrame(rms = 0.14f, nowMs = 1_160L, isSpeakerphoneBleedWindow = false).isAutoMuted)

        // Pause < 850ms stays open
        val midPause = controller.onAudioFrame(rms = 0.015f, nowMs = 1_850L, isSpeakerphoneBleedWindow = false)
        assertFalse(midPause.isAutoMuted)
        assertFalse(midPause.shouldSendAudioStreamEnd)

        // Once pause hits >= 850ms, auto-mute engages and requests audioStreamEnd
        val mutedOnPause = controller.onAudioFrame(rms = 0.015f, nowMs = 2_015L, isSpeakerphoneBleedWindow = false)
        assertTrue(mutedOnPause.autoMutedChanged)
        assertTrue(mutedOnPause.isAutoMuted)
        assertTrue(mutedOnPause.shouldSendAudioStreamEnd)

        // Nova starts outputting audio/text -> stays auto-muted
        assertTrue(controller.onAiOutputActivity(nowMs = 2_250L).isAutoMuted)

        // TurnComplete arrives while AudioTrack is still draining -> must remain muted until speaker stops
        val turnDoneWhilePlaying = controller.onTurnComplete(isPlaybackActive = true, nowMs = 3_400L)
        assertTrue(turnDoneWhilePlaying.isAutoMuted)
        assertFalse(turnDoneWhilePlaying.autoMutedChanged)

        // Playback drains cleanly -> unmutes immediately
        val playbackFinished = controller.onPlaybackEnded(nowMs = 3_620L)
        assertTrue(playbackFinished.autoMutedChanged)
        assertFalse(playbackFinished.isAutoMuted)
    }

    @Test
    fun waitsForTurnCompleteBeforeUnmutingBetweenAudioChunks() {
        val controller = LiveTurnAutoMuteController(initialEnabled = true)
        controller.onInputTranscript(nowMs = 1_000L)
        assertTrue(controller.onAiOutputActivity(nowMs = 1_400L).isAutoMuted)

        // Network jitter drains playback queue before TurnComplete arrives -> stay muted
        val briefGap = controller.onPlaybackEnded(nowMs = 2_000L)
        assertTrue(briefGap.isAutoMuted)

        // Final TurnComplete arrives with no active playback -> immediately unmutes
        val done = controller.onTurnComplete(isPlaybackActive = false, nowMs = 2_300L)
        assertTrue(done.autoMutedChanged)
        assertFalse(done.isAutoMuted)
    }

    @Test
    fun toolCallKeepsMicAutoMutedUntilFinalAnswerFinishesPlaying() {
        val controller = LiveTurnAutoMuteController(initialEnabled = true)
        controller.onInputTranscript(nowMs = 500L)
        val pause = controller.onAudioFrame(rms = 0.01f, nowMs = 1_500L, isSpeakerphoneBleedWindow = false)
        assertTrue(pause.isAutoMuted)

        // Tool call (e.g. inspect_user_screen) extends timeout and keeps mic muted
        val tool = controller.onToolCallStarted(nowMs = 1_800L)
        assertTrue(tool.isAutoMuted)

        // Watchdog at 6 seconds must NOT unmute prematurely while tool call + reply runs
        assertTrue(controller.evaluateWatchdog(nowMs = 7_500L, isPlaybackActive = false).isAutoMuted)

        // Nova speaks screen description and finishes
        assertTrue(controller.onAiOutputActivity(nowMs = 8_000L).isAutoMuted)
        assertTrue(controller.onTurnComplete(isPlaybackActive = true, nowMs = 9_500L).isAutoMuted)
        val unmuted = controller.onPlaybackEnded(nowMs = 9_700L)
        assertTrue(unmuted.autoMutedChanged)
        assertFalse(unmuted.isAutoMuted)
    }

    @Test
    fun manualInterruptAndWatchdogRecoveryNeverLeaveUserStuckMuted() {
        val controller = LiveTurnAutoMuteController(
            initialEnabled = true,
            pauseSilenceMs = 850L,
            unansweredTimeoutMs = 4_000L
        )
        controller.onInputTranscript(nowMs = 1_000L)
        assertTrue(controller.onAudioFrame(rms = 0.01f, nowMs = 1_900L, isSpeakerphoneBleedWindow = false).isAutoMuted)

        // If AI stays silent too long after pause, watchdog recovers cleanly
        val recovered = controller.evaluateWatchdog(nowMs = 6_000L, isPlaybackActive = false)
        assertTrue(recovered.autoMutedChanged)
        assertFalse(recovered.isAutoMuted)

        // Manual interrupt during AI speech immediately unmutes and ignores late trailing chunks
        assertTrue(controller.onAiOutputActivity(nowMs = 7_000L).isAutoMuted)
        val interrupted = controller.onManualInterruptOrUnmute(nowMs = 7_500L)
        assertTrue(interrupted.autoMutedChanged)
        assertFalse(interrupted.isAutoMuted)
        assertFalse(controller.onAiOutputActivity(nowMs = 7_700L).isAutoMuted)
    }

    @Test
    fun disablingAutoMuteUnmutesImmediately() {
        val controller = LiveTurnAutoMuteController(initialEnabled = true)
        assertTrue(controller.onAiOutputActivity(nowMs = 1_000L).isAutoMuted)

        val disabled = controller.setEnabled(false)
        assertTrue(disabled.autoMutedChanged)
        assertFalse(disabled.isAutoMuted)
        assertFalse(controller.onAiOutputActivity(nowMs = 1_500L).isAutoMuted)
    }
}
