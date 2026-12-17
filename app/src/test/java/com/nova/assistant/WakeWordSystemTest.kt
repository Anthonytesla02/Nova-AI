package com.nova.assistant

import com.nova.assistant.data.preferences.NovaSettings
import com.nova.assistant.wakeword.TimeoutAction
import com.nova.assistant.wakeword.WakeWordAudioProcessor
import com.nova.assistant.wakeword.WakeWordBootRecoveryPolicy
import com.nova.assistant.wakeword.WakeWordKeywordEncoder
import com.nova.assistant.wakeword.WakeWordSensitivity
import com.nova.assistant.wakeword.WakeWordSettings
import com.nova.assistant.wakeword.WakeWordState
import com.nova.assistant.wakeword.WakeWordStateMachine
import com.nova.assistant.wakeword.WakeWordTimeoutController
import com.nova.assistant.wakeword.WakeWordTimeoutPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.sin

class WakeWordSystemTest {

    private fun resolveKwsAssetFile(name: String): File {
        val candidates = listOf(
            File("src/main/assets/kws/$name"),
            File("app/src/main/assets/kws/$name")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate KWS asset file $name in working directory ${File(".").absolutePath}")
    }

    @Test
    fun kwsAssetFilesEncodeHeyNovaAccurately() {
        val tokensText = resolveKwsAssetFile("tokens.txt").readText(Charsets.UTF_8)
        val bpeText = resolveKwsAssetFile("bpe_pieces.tsv").readText(Charsets.UTF_8)
        val keywordsText = resolveKwsAssetFile("keywords.txt").readText(Charsets.UTF_8)

        val validTokens = WakeWordKeywordEncoder.parseTokensTxt(tokensText)
        val pieceScores = WakeWordKeywordEncoder.parseBpePiecesTsv(bpeText)
        val encoder = WakeWordKeywordEncoder(validTokens, pieceScores)

        val encoded = encoder.encodePhraseTokens("Hey Nova").getOrThrow()
        assertEquals(listOf("\u2581HE", "Y", "\u2581NO", "V", "A"), encoded)
        assertTrue(keywordsText.contains("\u2581HE Y \u2581NO V A"))
        assertTrue(keywordsText.contains("@Hey_Nova"))

        val formatted = encoder.formatKeywordLine("Hey Nova", WakeWordSensitivity.BALANCED).getOrThrow()
        assertEquals("\u2581HE Y \u2581NO V A :1.55 #0.24 @Hey_Nova", formatted)
        assertEquals("Hey Nova", WakeWordKeywordEncoder.normalizeDisplayPhrase("Hey_Nova"))
    }

    @Test
    fun encoderViterbiSegmentsCustomPhrasesUsingVocabulary() {
        val tokensText = resolveKwsAssetFile("tokens.txt").readText(Charsets.UTF_8)
        val bpeText = resolveKwsAssetFile("bpe_pieces.tsv").readText(Charsets.UTF_8)
        val encoder = WakeWordKeywordEncoder(
            WakeWordKeywordEncoder.parseTokensTxt(tokensText),
            WakeWordKeywordEncoder.parseBpePiecesTsv(bpeText)
        )

        val streamKeywords = encoder.formatKeywordsStreamOverride(
            listOf("Hey, Nova!"),
            WakeWordSensitivity.HIGH
        ).getOrThrow()

        assertTrue(streamKeywords.contains(":1.85 #0.16"))
        assertTrue(streamKeywords.contains("@Hey_Nova"))
    }

    @Test
    fun audioProcessorComputesZeroAndSineRmsAndAppliesHangoverGate() {
        val processor = WakeWordAudioProcessor(
            sensitivity = WakeWordSensitivity.BALANCED,
            cooldownMs = 3_000L
        )
        val frameSamples = WakeWordAudioProcessor.FRAME_SAMPLES
        val silentPcm = ShortArray(frameSamples) { 0 }
        val loudPcm = ShortArray(frameSamples) { i ->
            (sin(2.0 * PI * 440.0 * i / WakeWordAudioProcessor.SAMPLE_RATE_HZ) * 8_000.0)
                .toInt()
                .toShort()
        }
        val floatBuf = FloatArray(frameSamples)

        val silenceRms = processor.normalizePcm16(silentPcm, frameSamples, floatBuf)
        assertEquals(0f, silenceRms, 0.0001f)
        assertFalse(processor.shouldProcessFrame(silenceRms, nowMs = 1_000L))

        val speechRms = processor.normalizePcm16(loudPcm, frameSamples, floatBuf)
        assertTrue("Expected speech RMS above BALANCED gate", speechRms > 0.15f)
        assertTrue(processor.shouldProcessFrame(speechRms, nowMs = 1_100L))

        // Acoustic hangover drains across HANGOVER_FRAMES before gating out quiet room noise
        assertFalse(processor.consumeSleepStreamReset())
        for (i in 1..WakeWordAudioProcessor.HANGOVER_FRAMES) {
            assertTrue(
                "Expected hangover frame $i to pass",
                processor.shouldProcessFrame(0f, nowMs = 1_100L + i * 100L)
            )
        }
        assertTrue(
            "Expected sleep stream reset signal once hangover completes",
            processor.consumeSleepStreamReset()
        )
        assertFalse(processor.consumeSleepStreamReset())
        assertFalse(
            "Expected silence after hangover drain to be skipped for battery savings",
            processor.shouldProcessFrame(0f, nowMs = 2_500L)
        )
    }

    @Test
    fun audioProcessorEnforcesCooldownAndSelfPlaybackEchoSuppression() {
        val processor = WakeWordAudioProcessor(
            sensitivity = WakeWordSensitivity.BALANCED,
            cooldownMs = 3_500L
        )

        assertTrue(processor.shouldAcceptDetection("Hey Nova", nowMs = 10_000L))
        processor.recordAcceptedDetection(nowMs = 10_000L)

        // Cooldown rejects rapid duplicate triggers
        assertFalse(processor.shouldAcceptDetection("Hey Nova", nowMs = 11_500L))
        assertFalse(processor.shouldAcceptDetection("Hey Nova", nowMs = 13_499L))
        assertTrue(processor.shouldAcceptDetection("Hey Nova", nowMs = 13_500L))

        // Active TTS/Live self-playback and tail window block self-wake loops
        processor.setSelfPlaybackActive(true, tailSuppressionMs = 1_000L, nowMs = 20_000L)
        assertFalse(processor.shouldProcessFrame(0.5f, nowMs = 20_100L))
        assertFalse(processor.shouldAcceptDetection("Hey Nova", nowMs = 20_100L))

        processor.setSelfPlaybackActive(false, tailSuppressionMs = 1_000L, nowMs = 21_000L)
        assertFalse(processor.shouldAcceptDetection("Hey Nova", nowMs = 21_700L))
        assertTrue(processor.shouldAcceptDetection("Hey Nova", nowMs = 22_050L))
    }

    @Test
    fun smartTimeoutControllerPromptsStillThereAndEndsOnSilence() {
        val controller = WakeWordTimeoutController(
            inactivityTimeoutSec = 25,
            gracePeriodSec = 8
        )
        controller.startMonitoring(nowMs = 1_000L)
        assertEquals(WakeWordTimeoutPhase.MONITORING, controller.phase)

        // Active conversation pauses timeout indefinitely
        controller.setConversationBusy(true, nowMs = 20_000L)
        assertEquals(TimeoutAction.NONE, controller.evaluate(nowMs = 50_000L))
        controller.setConversationBusy(false, nowMs = 50_000L)

        // 24s of silence -> still monitoring
        assertEquals(TimeoutAction.NONE, controller.evaluate(nowMs = 74_000L))
        assertEquals(WakeWordTimeoutPhase.MONITORING, controller.phase)

        // 25s of silence -> ask "Still there?"
        assertEquals(TimeoutAction.SPEAK_STILL_THERE_PROMPT, controller.evaluate(nowMs = 75_000L))
        assertEquals(WakeWordTimeoutPhase.PROMPTED_STILL_THERE, controller.phase)

        controller.markStillTherePromptFinished(nowMs = 76_000L)
        assertEquals(WakeWordTimeoutPhase.GRACE_COUNTDOWN, controller.phase)
        assertEquals(TimeoutAction.NONE, controller.evaluate(nowMs = 83_500L))

        // Still silent past 8s grace window -> end conversation cleanly
        assertEquals(TimeoutAction.END_CONVERSATION_AND_RETURN, controller.evaluate(nowMs = 84_000L))
        assertEquals(WakeWordTimeoutPhase.ENDING, controller.phase)
    }

    @Test
    fun smartTimeoutControllerCancelsGraceCountdownWhenUserSpeaks() {
        val controller = WakeWordTimeoutController(
            inactivityTimeoutSec = 15,
            gracePeriodSec = 8
        )
        controller.startMonitoring(nowMs = 0L)
        assertEquals(TimeoutAction.SPEAK_STILL_THERE_PROMPT, controller.evaluate(nowMs = 15_000L))
        controller.markStillTherePromptFinished(nowMs = 16_000L)
        assertEquals(WakeWordTimeoutPhase.GRACE_COUNTDOWN, controller.phase)

        // User answers back during grace window -> resets cleanly to MONITORING
        controller.markUserActivity(nowMs = 19_000L)
        assertEquals(WakeWordTimeoutPhase.MONITORING, controller.phase)
        assertEquals(TimeoutAction.NONE, controller.evaluate(nowMs = 26_000L))
    }

    @Test
    fun stateMachineAndSettingsClampBoundsAccurately() {
        assertTrue(WakeWordStateMachine.canTransition(WakeWordState.DISABLED, WakeWordState.STARTING))
        assertTrue(WakeWordStateMachine.canTransition(WakeWordState.STARTING, WakeWordState.LISTENING))
        assertTrue(WakeWordStateMachine.canTransition(WakeWordState.LISTENING, WakeWordState.WAKE_DETECTED))
        assertTrue(WakeWordStateMachine.canTransition(WakeWordState.WAKE_DETECTED, WakeWordState.CONNECTING))
        assertTrue(WakeWordStateMachine.canTransition(WakeWordState.CONNECTING, WakeWordState.CONVERSATION))
        assertTrue(WakeWordStateMachine.canTransition(WakeWordState.CONVERSATION, WakeWordState.RETURNING_TO_STANDBY))
        assertTrue(WakeWordStateMachine.canTransition(WakeWordState.RETURNING_TO_STANDBY, WakeWordState.LISTENING))
        assertFalse(WakeWordStateMachine.canTransition(WakeWordState.DISABLED, WakeWordState.CONVERSATION))

        val clamped = NovaSettings(
            wakeWordEnabled = true,
            wakeWordPhrase = "  ",
            wakeWordSensitivity = "high",
            wakeWordCooldownMs = 200L,
            wakeWordConversationTimeoutSec = 300,
            wakeWordReturnToStandby = false,
            wakeWordSpeakClosingAck = false
        ).toWakeWordSettings()

        assertTrue(clamped.enabled)
        assertEquals(WakeWordSettings.DEFAULT_WAKE_PHRASE, clamped.wakePhrase)
        assertEquals(WakeWordSensitivity.HIGH, clamped.sensitivity)
        assertEquals(1_000L, clamped.cooldownMs)
        assertEquals(WakeWordSettings.MAX_CONVERSATION_TIMEOUT_SEC, clamped.conversationTimeoutSec)
        assertFalse(clamped.returnToStandbyAfterConversation)
        assertFalse(clamped.speakTimeoutClosingAck)
    }

    @Test
    fun bootRecoveryPolicyFlagsInterruptedStartupOnlyAfterRepeatedFailures() {
        assertFalse(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(WakeWordBootRecoveryPolicy.STATE_STARTING, consecutiveFailures = 0))
        assertFalse(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(WakeWordBootRecoveryPolicy.STATE_STARTING, consecutiveFailures = 1))
        assertTrue(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(WakeWordBootRecoveryPolicy.STATE_STARTING, consecutiveFailures = 2))
        assertTrue(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(WakeWordBootRecoveryPolicy.STATE_STARTING))
        assertFalse(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(WakeWordBootRecoveryPolicy.STATE_HEALTHY, consecutiveFailures = 3))
        assertFalse(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(WakeWordBootRecoveryPolicy.STATE_IDLE, consecutiveFailures = 3))
        assertFalse(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash(null, consecutiveFailures = 3))
        assertFalse(WakeWordBootRecoveryPolicy.didPreviousAttemptCrash("UNKNOWN", consecutiveFailures = 3))
    }

    @Test
    fun audioProcessorPreRollBufferPreservesChronologicalOnsetAndClearsOnSelfPlayback() {
        val processor = WakeWordAudioProcessor(
            sensitivity = WakeWordSensitivity.BALANCED,
            cooldownMs = 3_000L
        )
        val n = WakeWordAudioProcessor.FRAME_SAMPLES

        // Push 4 quiet onset frames into a 3-frame ring buffer while gate is closed; oldest (0.1f) is overwritten
        var ts = 1_000L
        for (marker in listOf(0.1f, 0.2f, 0.3f, 0.4f)) {
            assertFalse(processor.shouldProcessFrame(0.001f, nowMs = ts))
            processor.recordPreRollFrame(FloatArray(n) { marker }, n)
            ts += 100L
        }

        // Before speech opens the gate, nothing should flush
        var beforeGateCount = 0
        assertEquals(0, processor.consumePreRollFrames { _, _ -> beforeGateCount++ })
        assertEquals(0, beforeGateCount)

        // Speech crosses the energy gate -> pending pre-roll flushes in chronological order [0.2f, 0.3f, 0.4f]
        assertTrue(processor.shouldProcessFrame(0.25f, nowMs = ts))
        val flushedMarkers = mutableListOf<Float>()
        val flushedCount = processor.consumePreRollFrames { samples, count ->
            assertEquals(n, count)
            flushedMarkers += samples[0]
        }
        assertEquals(3, flushedCount)
        assertEquals(listOf(0.2f, 0.3f, 0.4f), flushedMarkers)

        // Consuming again yields nothing until the gate closes and new quiet frames arrive
        var secondFlushCount = 0
        assertEquals(0, processor.consumePreRollFrames { _, _ -> secondFlushCount++ })
        assertEquals(0, secondFlushCount)

        // Self-playback suppression clears any buffered pre-roll so TTS echo isn't replayed later
        processor.resetAudioGate()
        processor.recordPreRollFrame(FloatArray(n) { 0.5f }, n)
        processor.setSelfPlaybackActive(true, tailSuppressionMs = 1_000L, nowMs = 5_000L)
        assertFalse(processor.shouldProcessFrame(0.30f, nowMs = 5_100L))
        processor.setSelfPlaybackActive(false, tailSuppressionMs = 0L, nowMs = 5_200L)
        assertTrue(processor.shouldProcessFrame(0.30f, nowMs = 5_300L))
        var afterSelfPlaybackCount = 0
        assertEquals(0, processor.consumePreRollFrames { _, _ -> afterSelfPlaybackCount++ })
        assertEquals(0, afterSelfPlaybackCount)
    }
}
