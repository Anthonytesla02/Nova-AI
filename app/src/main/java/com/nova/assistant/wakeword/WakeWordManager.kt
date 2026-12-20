package com.nova.assistant.wakeword

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.PowerManager
import com.nova.assistant.data.preferences.NovaSettings
import com.nova.assistant.data.preferences.SettingsRepository
import com.nova.assistant.domain.LiveVoiceState
import com.nova.assistant.domain.VoiceSessionMode
import com.nova.assistant.util.PermissionHelper
import com.nova.assistant.voice.GeminiLiveVoiceProvider
import com.nova.assistant.voice.NovaTextToSpeech
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.sin

/**
 * Central orchestrator for offline "Hey Nova" wake-word standby, safe microphone handoff
 * into the existing Gemini Live voice session, acknowledgement chime/speech, Smart Conversation
 * Timeout ("Still there?"), and return-to-standby lifecycle.
 */
class WakeWordManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val liveVoiceProvider: GeminiLiveVoiceProvider,
    private val textToSpeech: NovaTextToSpeech,
    val wakeWordEngine: WakeWordEngine = SherpaOnnxWakeWordEngine(context),
    private val startLiveConversationFromWake: suspend () -> Unit,
    private val endLiveConversation: () -> Unit,
    private val onWakeVisualFeedback: (isForeground: Boolean) -> Unit,
    private val onRequestOpenVoiceUiIfForeground: () -> Unit
) {
    private val managerExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        onServiceError(throwable.localizedMessage ?: "Unexpected wake-word error.")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + managerExceptionHandler)
    private val handoffMutex = Mutex()

    val audioProcessor = WakeWordAudioProcessor()
    val timeoutController = WakeWordTimeoutController()

    private val _status = MutableStateFlow(
        WakeWordStatusSnapshot(
            modelAssetsReady = wakeWordEngine.areModelAssetsAvailable()
        )
    )
    val status: StateFlow<WakeWordStatusSnapshot> = _status.asStateFlow()

    @Volatile
    private var latestSettings: WakeWordSettings = WakeWordSettings()

    @Volatile
    private var isAppForeground = false

    @Volatile
    private var handsFreeWakeSessionActive = false

    @Volatile
    private var manualExternalVoiceActive = false

    @Volatile
    private var isConnectingLiveFromWake = false

    private val isEndingConversation = AtomicBoolean(false)

    private var handoffJob: Job? = null
    private var timeoutMonitorJob: Job? = null

    init {
        scope.launch {
            var previousSensitivity: WakeWordSensitivity? = null
            var previousPhrase: String? = null

            settingsRepository.settingsFlow.collectLatest { novaSettings ->
                val ww = novaSettings.toWakeWordSettings()
                latestSettings = ww
                audioProcessor.updateSettings(ww.sensitivity, ww.cooldownMs)
                timeoutController.configure(ww.conversationTimeoutSec, ww.timeoutGraceSec)

                val needsEngineReload = previousSensitivity != null &&
                    (previousSensitivity != ww.sensitivity || !previousPhrase.equals(ww.wakePhrase, ignoreCase = true))

                previousSensitivity = ww.sensitivity
                previousPhrase = ww.wakePhrase

                if (needsEngineReload && ww.enabled) {
                    WakeWordService.getActiveService()?.reinitializeEngineForSettings(ww)
                }

                updateStatus {
                    copy(
                        activePhrase = ww.wakePhrase,
                        modelAssetsReady = wakeWordEngine.areModelAssetsAvailable()
                    )
                }
            }
        }

        // Suppress wake-word detection whenever legacy TTS is speaking so Nova never wakes itself
        scope.launch {
            textToSpeech.isSpeaking.collectLatest { speaking ->
                audioProcessor.setSelfPlaybackActive(speaking, tailSuppressionMs = 1_100L)
                updateStatus { copy(isSelfPlaybackSuppressed = speaking) }
            }
        }

        // Observe Gemini Live disconnects cleanly when started from Wake Word OR while standby is enabled
        scope.launch {
            var previousLiveState = LiveVoiceState.DISCONNECTED
            liveVoiceProvider.liveVoiceState.collectLatest { liveState ->
                if (previousLiveState != LiveVoiceState.DISCONNECTED &&
                    liveState == LiveVoiceState.DISCONNECTED
                ) {
                    if (!isEndingConversation.get()) {
                        handleLiveVoiceSessionEnded()
                    }
                } else if (liveState == LiveVoiceState.ERROR &&
                    handsFreeWakeSessionActive &&
                    !isConnectingLiveFromWake
                ) {
                    val err = liveVoiceProvider.errorMessage.value
                        ?: "Nova Live encountered a connection error."
                    endConversationAndReturnIfEnabled(spokenNotice = err, waitShortErrorMs = true)
                }
                previousLiveState = liveState
            }
        }
    }

    fun currentSettings(): WakeWordSettings = latestSettings

    suspend fun awaitLatestSettings(): WakeWordSettings {
        val ww = settingsRepository.settingsFlow.first().toWakeWordSettings()
        latestSettings = ww
        return ww
    }

    fun shouldStandbyBeActive(): Boolean {
        return latestSettings.enabled &&
            !handsFreeWakeSessionActive &&
            !manualExternalVoiceActive &&
            liveVoiceProvider.liveVoiceState.value == LiveVoiceState.DISCONNECTED
    }

    fun isHandsFreeWakeSessionActive(): Boolean = handsFreeWakeSessionActive

    fun setAppForeground(foreground: Boolean) {
        isAppForeground = foreground
    }

    suspend fun handleStartupRecoveryIfNeeded(): Boolean {
        if (!WakeWordBootGuard.consumeInterruptedAttemptOnStartup(context)) {
            return false
        }
        settingsRepository.setWakeWordEnabled(false)
        updateStatus {
            copy(
                state = WakeWordState.ERROR,
                errorMessage = "Wake-word standby was paused after repeated audio interruptions so Nova could open safely. Tap Retry to re-enable.",
                statusMessage = "Standby paused after interruption",
                timeoutPhase = WakeWordTimeoutPhase.NONE,
                serviceRunning = false,
                micHardwareReleased = true
            )
        }
        return true
    }

    suspend fun ensureStandbyHealthyOnForeground() {
        if (handleStartupRecoveryIfNeeded()) {
            return
        }
        val ww = awaitLatestSettings()
        if (!ww.enabled || !PermissionHelper.isMicrophoneGranted(context)) {
            return
        }
        if (liveVoiceProvider.liveVoiceState.value != LiveVoiceState.DISCONNECTED) {
            return
        }

        handsFreeWakeSessionActive = false
        manualExternalVoiceActive = false
        isConnectingLiveFromWake = false
        isEndingConversation.set(false)

        val service = WakeWordService.getActiveService()
        val curState = _status.value.state
        val isHealthy = service != null &&
            service.isActivelyCapturing() &&
            !service.needsPostSleepRefresh() &&
            curState == WakeWordState.LISTENING

        if (isHealthy) {
            return
        }

        if (service != null) {
            updateStatus {
                copy(
                    state = WakeWordState.STARTING,
                    errorMessage = null,
                    statusMessage = "Refreshing \"${ww.wakePhrase}\" listener...",
                    timeoutPhase = WakeWordTimeoutPhase.NONE
                )
            }
            service.refreshCaptureInForeground()
        } else {
            startWakeWordStandby()
        }
    }

    fun startWakeWordStandby(): Boolean {
        val currentPermOk = PermissionHelper.isMicrophoneGranted(context)
        if (!currentPermOk) {
            updateStatus {
                copy(
                    state = WakeWordState.ERROR,
                    errorMessage = "Grant Microphone permission first so Nova can listen locally for \"Hey Nova\".",
                    statusMessage = "Microphone permission needed"
                )
            }
            return false
        }

        if (!wakeWordEngine.areModelAssetsAvailable()) {
            updateStatus {
                copy(
                    state = WakeWordState.ERROR,
                    modelAssetsReady = false,
                    errorMessage = "Offline wake-word model files are missing from app assets.",
                    statusMessage = "Wake-word model missing"
                )
            }
            return false
        }

        isEndingConversation.set(false)
        scope.launch {
            settingsRepository.setWakeWordEnabled(true)
        }

        val liveState = liveVoiceProvider.liveVoiceState.value
        if (liveState != LiveVoiceState.DISCONNECTED) {
            manualExternalVoiceActive = true
            updateStatus {
                copy(
                    state = WakeWordState.CONVERSATION,
                    errorMessage = null,
                    statusMessage = "Standby armed — waiting until current Voice Mode ends."
                )
            }
            return true
        }

        updateStatus {
            copy(
                state = WakeWordState.STARTING,
                errorMessage = null,
                statusMessage = "Starting offline listener for \"${latestSettings.wakePhrase}\"..."
            )
        }

        WakeWordKeepaliveReceiver.scheduleNextPing(context)
        val started = WakeWordService.startStandby(context)
        if (started.isFailure) {
            val err = started.exceptionOrNull()?.localizedMessage
                ?: "Could not start wake-word foreground service."
            onServiceError(err)
            return false
        }
        return true
    }

    suspend fun disableWakeWordStandby() {
        handoffJob?.cancel()
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        handsFreeWakeSessionActive = false
        isConnectingLiveFromWake = false
        isEndingConversation.set(false)
        WakeWordBootGuard.markCleared(context)
        WakeWordKeepaliveReceiver.cancelNextPing(context)
        settingsRepository.setWakeWordEnabled(false)
        WakeWordService.stopStandby(context)
        updateStatus {
            copy(
                state = WakeWordState.DISABLED,
                errorMessage = null,
                statusMessage = "Wake-word standby is off.",
                timeoutPhase = WakeWordTimeoutPhase.NONE,
                serviceRunning = false,
                micHardwareReleased = true
            )
        }
    }

    fun stopWakeWordStandby() {
        scope.launch {
            disableWakeWordStandby()
        }
    }

    /**
     * Called by NovaCoordinator immediately BEFORE starting manual Voice Mode / Translator /
     * legacy SpeechRecognizer so standby releases `AudioRecord` cleanly before mic acquisition.
     */
    fun pauseStandbyForManualVoiceSession() {
        manualExternalVoiceActive = true
        val service = WakeWordService.getActiveService()
        val cur = _status.value.state
        if (service != null && cur != WakeWordState.DISABLED) {
            service.pauseCaptureBlocking()
            updateStatus {
                copy(
                    state = WakeWordState.CONVERSATION,
                    statusMessage = "Standby paused while Voice Mode is active.",
                    micHardwareReleased = true
                )
            }
        }
    }

    /**
     * Restores wake-word standby if a non-Live voice action (e.g., legacy tap-to-talk STT or
     * declined mic grant) finished without an active Gemini Live session.
     */
    fun resumeStandbyIfNeeded() {
        if (handsFreeWakeSessionActive || liveVoiceProvider.liveVoiceState.value != LiveVoiceState.DISCONNECTED) {
            return
        }
        manualExternalVoiceActive = false
        scope.launch {
            delay(140L)
            if (liveVoiceProvider.liveVoiceState.value == LiveVoiceState.DISCONNECTED) {
                restoreStandbyIfConfigured()
            }
        }
    }

    fun onServiceBound(service: WakeWordService) {
        updateStatus {
            copy(
                serviceRunning = true,
                modelAssetsReady = wakeWordEngine.areModelAssetsAvailable()
            )
        }
    }

    fun onServiceUnbound(service: WakeWordService) {
        updateStatus {
            copy(
                serviceRunning = false,
                micHardwareReleased = true
            )
        }
    }

    fun onServiceStoppedCleanly() {
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        updateStatus {
            copy(
                state = WakeWordState.DISABLED,
                errorMessage = null,
                statusMessage = "Wake-word standby stopped.",
                timeoutPhase = WakeWordTimeoutPhase.NONE,
                serviceRunning = false,
                micHardwareReleased = true
            )
        }
    }

    fun markMicHardwareReleased(released: Boolean) {
        updateStatus { copy(micHardwareReleased = released) }
    }

    fun onStandbyListeningActive(phrase: String) {
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        handsFreeWakeSessionActive = false
        manualExternalVoiceActive = false
        isEndingConversation.set(false)
        updateStatus {
            copy(
                state = WakeWordState.LISTENING,
                activePhrase = phrase,
                errorMessage = null,
                statusMessage = "Listening locally for \"$phrase\"",
                timeoutPhase = WakeWordTimeoutPhase.NONE,
                serviceRunning = true,
                micHardwareReleased = false
            )
        }
    }

    fun onStreamTemporarilyInterrupted(message: String, isSilencedByOtherApp: Boolean) {
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        updateStatus {
            copy(
                state = WakeWordState.STARTING,
                errorMessage = null,
                statusMessage = message,
                timeoutPhase = WakeWordTimeoutPhase.NONE,
                micHardwareReleased = !isSilencedByOtherApp || micHardwareReleased
            )
        }
    }

    fun onServiceError(message: String) {
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        handsFreeWakeSessionActive = false
        isConnectingLiveFromWake = false
        WakeWordBootGuard.markCleared(context)
        updateStatus {
            copy(
                state = WakeWordState.ERROR,
                errorMessage = message,
                statusMessage = "Standby paused: $message",
                timeoutPhase = WakeWordTimeoutPhase.NONE,
                micHardwareReleased = true
            )
        }
    }

    fun onWakePhraseDetected(detectedPhrase: String, detectedAtMs: Long = System.currentTimeMillis()) {
        scope.launch {
            handoffMutex.withLock {
                val cur = _status.value.state
                if (cur != WakeWordState.LISTENING &&
                    cur != WakeWordState.STARTING &&
                    cur != WakeWordState.RETURNING_TO_STANDBY &&
                    cur != WakeWordState.ERROR
                ) {
                    return@withLock
                }

                updateStatus {
                    copy(
                        state = WakeWordState.WAKE_DETECTED,
                        lastDetectionTimestampMs = detectedAtMs,
                        lastDetectedPhrase = detectedPhrase,
                        detectionCount = detectionCount + 1,
                        errorMessage = null,
                        statusMessage = "Heard \"$detectedPhrase\" — preparing Nova Live...",
                        micHardwareReleased = true
                    )
                }

                // Extra lockstep verification on IO dispatcher: guarantee standby service mic is released cleanly
                withContext(Dispatchers.IO) {
                    WakeWordService.getActiveService()?.pauseCaptureBlocking()
                }
                onWakeVisualFeedback(isAppForeground)

                handoffJob?.cancel()
                handoffJob = launch {
                    performWakeToLiveHandoff()
                }
            }
        }
    }

    private suspend fun performWakeToLiveHandoff() {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val handoffWakeLock = runCatching {
            powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Nova:WakeHandoff")?.apply {
                setReferenceCounted(false)
                acquire(16_000L)
            }
        }.getOrNull()

        try {
            val settingsSnapshot = settingsRepository.settingsFlow.first()
            val wwSettings = settingsSnapshot.toWakeWordSettings()

            // Allow Android audio HAL a brief settle window after AudioRecord.release()
            delay(45L)

            updateStatus {
                copy(
                    state = WakeWordState.CONNECTING,
                    statusMessage = "Connecting to Gemini Live...",
                    micHardwareReleased = true
                )
            }

            handsFreeWakeSessionActive = true
            if (isAppForeground) {
                onRequestOpenVoiceUiIfForeground()
            }

            var connected = false
            isConnectingLiveFromWake = true
            try {
                startLiveConversationFromWake()

                // Wait up to 14 seconds for Gemini Live WebSocket SetupComplete -> LISTENING (allows Doze radio wake)
                val startMs = System.currentTimeMillis()
                while (System.currentTimeMillis() - startMs < 14_000L) {
                    val state = liveVoiceProvider.liveVoiceState.value
                    if (state == LiveVoiceState.LISTENING || state == LiveVoiceState.SPEAKING) {
                        connected = true
                        break
                    }
                    if (state == LiveVoiceState.ERROR || state == LiveVoiceState.DISCONNECTED) {
                        break
                    }
                    delay(100L)
                }
            } finally {
                isConnectingLiveFromWake = false
            }

            if (!connected) {
                val err = liveVoiceProvider.errorMessage.value
                    ?: "Could not reach Nova Live right now."
                endConversationAndReturnIfEnabled(spokenNotice = err, waitShortErrorMs = false)
                return
            }

            // Play crisp non-echoing "I'm listening." confirmation BEFORE opening Live upstream mic
            speakLiveSafePrompt(wwSettings.acknowledgePhrase, settingsSnapshot, playFallbackChime = true)

            updateStatus {
                copy(
                    state = WakeWordState.CONVERSATION,
                    errorMessage = null,
                    statusMessage = "Hands-free conversation active",
                    timeoutPhase = WakeWordTimeoutPhase.MONITORING
                )
            }

            startSmartTimeoutMonitor(settingsSnapshot, wwSettings)
        } finally {
            runCatching {
                if (handoffWakeLock?.isHeld == true) {
                    handoffWakeLock.release()
                }
            }
        }
    }

    private fun startSmartTimeoutMonitor(
        novaSettings: NovaSettings,
        wwSettings: WakeWordSettings
    ) {
        timeoutMonitorJob?.cancel()
        timeoutController.configure(wwSettings.conversationTimeoutSec, wwSettings.timeoutGraceSec)
        timeoutController.startMonitoring(System.currentTimeMillis())

        timeoutMonitorJob = scope.launch {
            var lastSeenSpeechMs = liveVoiceProvider.getLastSpeechActivityMs()
            while (handsFreeWakeSessionActive &&
                liveVoiceProvider.liveVoiceState.value != LiveVoiceState.DISCONNECTED
            ) {
                delay(500L)
                val now = System.currentTimeMillis()
                val liveState = liveVoiceProvider.liveVoiceState.value
                val newestSpeechMs = liveVoiceProvider.getLastSpeechActivityMs()
                if (newestSpeechMs > lastSeenSpeechMs) {
                    lastSeenSpeechMs = newestSpeechMs
                    timeoutController.markUserActivity(now)
                }

                val isBusy = liveState == LiveVoiceState.SPEAKING ||
                    liveState == LiveVoiceState.THINKING ||
                    liveState == LiveVoiceState.CONNECTING ||
                    liveState == LiveVoiceState.RECONNECTING ||
                    liveVoiceProvider.isPlaybackOrTailActive()

                timeoutController.setConversationBusy(isBusy, now)
                val action = timeoutController.evaluate(now)

                updateStatus {
                    copy(timeoutPhase = timeoutController.phase)
                }

                when (action) {
                    TimeoutAction.NONE -> Unit

                    TimeoutAction.SPEAK_STILL_THERE_PROMPT -> {
                        speakLiveSafePrompt(
                            text = wwSettings.timeoutPromptPhrase,
                            settings = novaSettings,
                            playFallbackChime = false
                        )
                        timeoutController.markStillTherePromptFinished(System.currentTimeMillis())
                        updateStatus {
                            copy(timeoutPhase = timeoutController.phase)
                        }
                    }

                    TimeoutAction.END_CONVERSATION_AND_RETURN -> {
                        val closingText = if (wwSettings.speakTimeoutClosingAck) {
                            wwSettings.closingAckPhrase
                        } else {
                            null
                        }
                        endConversationAndReturnIfEnabled(
                            spokenNotice = closingText,
                            waitShortErrorMs = false
                        )
                        break
                    }
                }
            }
        }
    }

    private suspend fun speakLiveSafePrompt(
        text: String,
        settings: NovaSettings,
        playFallbackChime: Boolean
    ) {
        liveVoiceProvider.setSystemAckSuppressed(true)
        audioProcessor.suppressForMs(2_600L)
        try {
            val spokeTts = textToSpeech.speakAndAwait(
                text = text,
                speechRate = settings.ttsSpeechRate,
                pitch = settings.ttsPitch,
                timeoutMs = 3_000L
            )
            if (!spokeTts && playFallbackChime) {
                playSoftChime()
            }
            // Brief acoustic tail settle so room reverb clears before Gemini mic resumes
            delay(220L)
        } finally {
            liveVoiceProvider.setSystemAckSuppressed(false)
        }
    }

    private fun endConversationAndReturnIfEnabled(
        spokenNotice: String?,
        waitShortErrorMs: Boolean
    ) {
        if (!isEndingConversation.compareAndSet(false, true)) return
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        val wasWakeSession = handsFreeWakeSessionActive
        handsFreeWakeSessionActive = false

        scope.launch {
            try {
                val novaSettings = settingsRepository.settingsFlow.first()
                if (!spokenNotice.isNullOrBlank()) {
                    liveVoiceProvider.setSystemAckSuppressed(true)
                    audioProcessor.suppressForMs(2_800L)
                    textToSpeech.speakAndAwait(
                        text = spokenNotice,
                        speechRate = novaSettings.ttsSpeechRate,
                        pitch = novaSettings.ttsPitch,
                        timeoutMs = 3_200L
                    )
                }
                if (waitShortErrorMs) {
                    delay(180L)
                }
                endLiveConversation()
                if (wasWakeSession) {
                    delay(140L)
                    restoreStandbyIfConfigured()
                }
            } finally {
                isEndingConversation.set(false)
            }
        }
    }

    /**
     * Triggered immediately when the user speaks a sleep phrase ("Nova sleep", "Sleep Nova", etc.)
     * or taps the Sleep icon. Stops active live voice & screen processing cleanly and hands off
     * to ultra-low-power offline "Hey Nova" wake-word standby (if enabled & permitted).
     */
    fun enterVoiceSleepMode(spokenConfirmation: Boolean = true) {
        if (!isEndingConversation.compareAndSet(false, true)) return
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        handsFreeWakeSessionActive = false
        manualExternalVoiceActive = false
        isConnectingLiveFromWake = false

        scope.launch {
            try {
                val ww = settingsRepository.settingsFlow.first().toWakeWordSettings()
                latestSettings = ww
                val canStandby = ww.enabled &&
                    PermissionHelper.isMicrophoneGranted(context) &&
                    wakeWordEngine.areModelAssetsAvailable()

                // Promote WakeWordService (with mic paused) BEFORE ending LiveVoiceForegroundService so
                // Android 14/15 never rejects starting standby from the background over another app.
                if (canStandby && WakeWordService.getActiveService() == null) {
                    WakeWordService.prepareStandbyPaused(context)
                    delay(120L)
                }

                // Immediately terminate cloud audio/video stream so zero background processing continues
                endLiveConversation()
                audioProcessor.suppressForMs(2_600L)

                if (spokenConfirmation) {
                    playSleepChime()
                }
                delay(180L)

                if (canStandby) {
                    updateStatus {
                        copy(
                            state = WakeWordState.RETURNING_TO_STANDBY,
                            errorMessage = null,
                            statusMessage = "Sleeping · Say \"${ww.wakePhrase}\" to wake",
                            timeoutPhase = WakeWordTimeoutPhase.NONE
                        )
                    }
                    val activeService = WakeWordService.getActiveService()
                    if (activeService != null) {
                        activeService.startOrResumeCapture(forceReopen = true)
                    } else {
                        val started = WakeWordService.startStandby(context)
                        if (started.isFailure) {
                            onServiceError(
                                started.exceptionOrNull()?.localizedMessage
                                    ?: "Could not arm wake-word standby while sleeping."
                            )
                        }
                    }
                    updateStatus {
                        copy(
                            statusMessage = "Sleeping · Say \"${ww.wakePhrase}\" to wake"
                        )
                    }
                } else {
                    WakeWordService.stopStandby(context)
                    updateStatus {
                        copy(
                            state = WakeWordState.DISABLED,
                            errorMessage = null,
                            statusMessage = "Sleeping (standby off — tap mic or enable \"Hey Nova\" to wake)",
                            timeoutPhase = WakeWordTimeoutPhase.NONE,
                            serviceRunning = false,
                            micHardwareReleased = true
                        )
                    }
                }
            } finally {
                isEndingConversation.set(false)
            }
        }
    }

    private suspend fun playSleepChime() = withContext(Dispatchers.IO) {
        val sampleRate = 24_000
        val durationSamples = sampleRate / 5 // ~200 ms gentle descending two-note chime
        val samples = ShortArray(durationSamples)
        val half = durationSamples / 2
        for (i in 0 until durationSamples) {
            val freq = if (i < half) 659.25 else 440.0
            val localIdx = if (i < half) i else (i - half)
            val env = sin((localIdx.toDouble() / half) * PI)
            samples[i] = (sin(2.0 * PI * freq * i / sampleRate) * 6200.0 * env).toInt().toShort()
        }
        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            delay(220L)
        } catch (_: Throwable) {
            // Chime playback is best-effort
        } finally {
            runCatching {
                track?.stop()
                track?.release()
            }
        }
    }

    private fun handleLiveVoiceSessionEnded() {
        timeoutMonitorJob?.cancel()
        timeoutController.stopMonitoring()
        val shouldRestore = handsFreeWakeSessionActive || manualExternalVoiceActive
        handsFreeWakeSessionActive = false
        manualExternalVoiceActive = false

        if (!shouldRestore) return
        scope.launch {
            // Allow AndroidLiveAudioEngine hardware teardown to settle before standby re-opens mic
            delay(160L)
            restoreStandbyIfConfigured()
        }
    }

    private suspend fun restoreStandbyIfConfigured() {
        val ww = settingsRepository.settingsFlow.first().toWakeWordSettings()
        latestSettings = ww
        if (!ww.enabled || !ww.returnToStandbyAfterConversation) {
            if (!ww.enabled) {
                WakeWordService.stopStandby(context)
                onServiceStoppedCleanly()
            } else {
                WakeWordService.stopStandby(context)
                updateStatus {
                    copy(
                        state = WakeWordState.DISABLED,
                        statusMessage = "Conversation ended (auto-return to standby is off).",
                        timeoutPhase = WakeWordTimeoutPhase.NONE
                    )
                }
            }
            return
        }

        if (!PermissionHelper.isMicrophoneGranted(context)) {
            onServiceError("Microphone permission revoked; cannot return to standby.")
            return
        }

        updateStatus {
            copy(
                state = WakeWordState.RETURNING_TO_STANDBY,
                errorMessage = null,
                statusMessage = "Returning to \"${ww.wakePhrase}\" standby...",
                timeoutPhase = WakeWordTimeoutPhase.NONE
            )
        }

        val activeService = WakeWordService.getActiveService()
        if (activeService != null) {
            activeService.startOrResumeCapture()
        } else {
            val started = WakeWordService.startStandby(context)
            if (started.isFailure) {
                onServiceError(
                    started.exceptionOrNull()?.localizedMessage
                        ?: "Could not resume wake-word standby service."
                )
            }
        }
    }

    private suspend fun playSoftChime() = withContext(Dispatchers.IO) {
        val sampleRate = 24_000
        val durationSamples = sampleRate / 6 // ~166 ms two-note chime
        val samples = ShortArray(durationSamples)
        val half = durationSamples / 2
        for (i in 0 until durationSamples) {
            val freq = if (i < half) 659.25 else 880.0
            val localIdx = if (i < half) i else (i - half)
            val env = sin((localIdx.toDouble() / half) * PI)
            samples[i] = (sin(2.0 * PI * freq * i / sampleRate) * 7200.0 * env).toInt().toShort()
        }
        var track: AudioTrack? = null
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            delay(190L)
        } catch (_: Throwable) {
            // Chime playback is best-effort
        } finally {
            runCatching {
                track?.stop()
                track?.release()
            }
        }
    }

    private inline fun updateStatus(transform: WakeWordStatusSnapshot.() -> WakeWordStatusSnapshot) {
        _status.value = _status.value.transform()
    }
}
