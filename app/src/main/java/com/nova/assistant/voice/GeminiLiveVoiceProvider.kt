package com.nova.assistant.voice

import android.content.Context
import android.util.Base64
import com.nova.assistant.data.preferences.NovaSettings
import com.nova.assistant.domain.FrameStreamDecision
import com.nova.assistant.domain.LiveAudioOutputMode
import com.nova.assistant.domain.LivePromptBuilder
import com.nova.assistant.domain.LiveVoiceState
import com.nova.assistant.domain.SkydiveFrameStreamPolicy
import com.nova.assistant.domain.SkydiveSpeedTier
import com.nova.assistant.domain.SleepCommandDetector
import com.nova.assistant.domain.SupportedLanguage
import com.nova.assistant.domain.TranslatorDetectionState
import com.nova.assistant.domain.VoiceSessionMode
import com.nova.assistant.domain.VoiceTranscriptEntry
import com.nova.assistant.domain.VoiceTranscriptSpeaker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class LiveSessionRequestConfig(
    val mode: VoiceSessionMode,
    val settings: NovaSettings,
    val memorySnapshot: String?,
    val tokenEndpointUrl: String,
    val userGeminiApiKey: String
)

data class LiveScreenVisionResult(
    val visualJpegBase64: String? = null,
    val activePackage: String? = null,
    val noticeLabel: String? = null,
    val toolResponseText: String
)

data class SkydiveCapturedFrame(
    val jpegBase64: String? = null,
    val frameHash: Long = 0L,
    val activePackage: String? = null,
    val isRateLimited: Boolean = false,
    val error: String? = null
)

data class SkydiveActionOutcome(
    val toolResponseText: String,
    val freshFrameBase64: String? = null,
    val noticeLabel: String? = null
)

class GeminiLiveVoiceProvider(
    context: Context,
    private val onExecuteDeviceCommand: suspend (String) -> String,
    private val onInspectUserScreen: (suspend (String) -> LiveScreenVisionResult)? = null,
    private val onCheckWeather: (suspend (location: String?, timeframe: String?) -> String)? = null,
    private val onManageNotesTasks: (suspend (Map<String, String>) -> String)? = null,
    private val onRequestSkydiveFrame: (suspend (SkydiveSpeedTier) -> SkydiveCapturedFrame?)? = null,
    private val onSkydiveFrameStreamStats: ((sentDelta: Int, skippedDelta: Int, pkg: String?) -> Unit)? = null,
    private val onExecuteSkydiveAction: (suspend (Map<String, String>) -> SkydiveActionOutcome)? = null,
    private val onInspectSkydiveScreen: (suspend (String?) -> SkydiveActionOutcome)? = null,
    private val onSkydiveAnnotate: (suspend (Map<String, String>) -> String)? = null,
    private val onVoiceSleepRequested: ((String) -> Unit)? = null
) {
    private val liveExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (!endedExplicitly) {
            audioEngine.stopAll()
            _errorMessage.value = throwable.localizedMessage ?: "Unexpected Gemini Live error."
            _connectionDetail.value = "Connection error"
            _liveVoiceState.value = LiveVoiceState.ERROR
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + liveExceptionHandler)
    private val audioEngine = AndroidLiveAudioEngine(context.applicationContext)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val _liveVoiceState = MutableStateFlow(LiveVoiceState.DISCONNECTED)
    val liveVoiceState: StateFlow<LiveVoiceState> = _liveVoiceState.asStateFlow()

    private val _sessionMode = MutableStateFlow(VoiceSessionMode.COMPANION)
    val sessionMode: StateFlow<VoiceSessionMode> = _sessionMode.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _transcripts = MutableStateFlow<List<VoiceTranscriptEntry>>(emptyList())
    val transcripts: StateFlow<List<VoiceTranscriptEntry>> = _transcripts.asStateFlow()

    private val _translatorDetection = MutableStateFlow(TranslatorDetectionState())
    val translatorDetection: StateFlow<TranslatorDetectionState> = _translatorDetection.asStateFlow()

    private val _connectionDetail = MutableStateFlow<String?>(null)
    val connectionDetail: StateFlow<String?> = _connectionDetail.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _activeModel = MutableStateFlow(GeminiLiveProtocol.DEFAULT_LIVE_MODEL)
    val activeModel: StateFlow<String> = _activeModel.asStateFlow()

    private val _isMicMuted = MutableStateFlow(false)
    val isMicMuted: StateFlow<Boolean> = _isMicMuted.asStateFlow()

    private val _isAutoMuted = MutableStateFlow(false)
    val isAutoMuted: StateFlow<Boolean> = _isAutoMuted.asStateFlow()

    private val sessionGen = AtomicLong(0L)
    private var activeWebSocket: WebSocket? = null
    private var connectJob: Job? = null
    private var reconnectJob: Job? = null
    private var autoMuteWatchdogJob: Job? = null
    private var skydiveStreamJob: Job? = null

    private val skydiveFrameLock = Any()
    private val skydiveFramePolicy = SkydiveFrameStreamPolicy()

    @Volatile
    private var skydiveVideoPaused: Boolean = false

    private val autoMuteLock = Any()
    private val autoMuteController = LiveTurnAutoMuteController(initialEnabled = true)
    private val zeroFrame1920 = ByteArray(1920)

    @Volatile
    private var currentConfig: LiveSessionRequestConfig? = null

    @Volatile
    private var resumptionHandle: String? = null

    @Volatile
    private var setupCompleted = false

    @Volatile
    private var isPaused = false

    @Volatile
    private var isModelAudioPlaying = false

    @Volatile
    private var endedExplicitly = true

    @Volatile
    private var reconnectAttempts = 0

    private val attemptedModels = mutableSetOf<String>()
    private var discoveredLiveModels: List<String> = emptyList()

    private var lastOutputSnippet: String = ""
    private var lastOutputTimestampMs: Long = 0L

    @Volatile
    private var isSystemAckSuppressed = false

    @Volatile
    private var lastSpeechActivityMs: Long = 0L

    private var activeInputEntryId: String? = null
    private var activeOutputEntryId: String? = null

    @Volatile
    private var sleepAlreadyTriggeredForSession: Boolean = false

    init {
        audioEngine.onMicLevelUpdated = { rms ->
            _rmsLevel.value = rms
        }
        audioEngine.onPlaybackStateChanged = { playing ->
            isModelAudioPlaying = playing
            val now = System.currentTimeMillis()
            if (playing && !isPaused && setupCompleted && !endedExplicitly) {
                _liveVoiceState.value = LiveVoiceState.SPEAKING
                val decision = synchronized(autoMuteLock) {
                    autoMuteController.onAiOutputActivity(now)
                }
                if (decision.autoMutedChanged) {
                    applyAutoMuteDecision(decision, sendStreamEndIfNeeded = false)
                }
            } else if (!playing) {
                val decision = synchronized(autoMuteLock) {
                    autoMuteController.onPlaybackEnded(now)
                }
                if (decision.autoMutedChanged) {
                    applyAutoMuteDecision(decision, sendStreamEndIfNeeded = false)
                }
                if (!isPaused && setupCompleted && !endedExplicitly &&
                    _liveVoiceState.value == LiveVoiceState.SPEAKING
                ) {
                    _liveVoiceState.value = LiveVoiceState.LISTENING
                }
            }
        }
        audioEngine.onAudioChunkCaptured = { pcmBytes, rms ->
            val ws = activeWebSocket
            if (ws != null && setupCompleted && !isPaused && !_isMicMuted.value && !_isAutoMuted.value && !isSystemAckSuppressed && !endedExplicitly) {
                val now = System.currentTimeMillis()
                val isSpeakerphoneBleedWindow =
                    audioEngine.isPlaybackOrTailActive() && !audioEngine.hasExternalHeadsetConnected()
                val isClearNearFieldSpeech = rms >= 0.08f && (!isSpeakerphoneBleedWindow || rms >= 0.24f)
                if (isClearNearFieldSpeech) {
                    lastSpeechActivityMs = now
                }
                val outboundBytes = if (isSpeakerphoneBleedWindow && rms < 0.24f) {
                    // Send silent PCM for quiet loudspeaker echo tail so server VAD only triggers on real near-field barge-in speech
                    if (pcmBytes.size == zeroFrame1920.size) zeroFrame1920 else ByteArray(pcmBytes.size)
                } else {
                    pcmBytes
                }

                val b64 = Base64.encodeToString(outboundBytes, Base64.NO_WRAP)
                ws.send(GeminiLiveProtocol.buildRealtimeAudioFrame(b64))

                val decision = synchronized(autoMuteLock) {
                    autoMuteController.onAudioFrame(rms, now, isSpeakerphoneBleedWindow)
                }
                if (decision.autoMutedChanged || decision.shouldSendAudioStreamEnd) {
                    applyAutoMuteDecision(decision, sendStreamEndIfNeeded = true)
                }
            }
        }
        audioEngine.onAudioFocusLost = {
            if (!isPaused && !endedExplicitly) {
                pauseSession("Paused automatically because another app took audio focus.")
            }
        }
        audioEngine.onAudioError = { msg ->
            if (!endedExplicitly) {
                _errorMessage.value = msg
                _liveVoiceState.value = LiveVoiceState.ERROR
            }
        }
    }

    fun startSession(config: LiveSessionRequestConfig, resetTranscripts: Boolean = false) {
        val hasEndpoint = config.tokenEndpointUrl.isNotBlank()
        val hasDirectKey = config.userGeminiApiKey.isNotBlank()
        if (!hasEndpoint && !hasDirectKey) {
            _errorMessage.value =
                "Gemini Live isn't configured yet. Add your Ephemeral Token Endpoint or optional Gemini API key in Setup -> Gemini Live Voice & Translator."
            _connectionDetail.value = "Auth required"
            _liveVoiceState.value = LiveVoiceState.ERROR
            return
        }

        if (resetTranscripts) {
            _transcripts.value = emptyList()
            _translatorDetection.value = TranslatorDetectionState()
            activeInputEntryId = null
            activeOutputEntryId = null
            _isMicMuted.value = false
        }

        endedExplicitly = false
        isPaused = false
        reconnectAttempts = 0
        attemptedModels.clear()
        resumptionHandle = null
        currentConfig = config
        synchronized(autoMuteLock) {
            autoMuteController.reset()
            autoMuteController.setEnabled(config.settings.voiceAutoMuteOnPause)
        }
        _isAutoMuted.value = false
        autoMuteWatchdogJob?.cancel()
        autoMuteWatchdogJob = null
        _sessionMode.value = config.mode
        _errorMessage.value = null

        val chosenModel = GeminiLiveProtocol.normalizeModelId(config.settings.geminiLiveModel)
        _activeModel.value = chosenModel
        _connectionDetail.value = "Connecting to $chosenModel..."
        _liveVoiceState.value = LiveVoiceState.CONNECTING

        connectWebSocketInternal(config = config, modelId = chosenModel, isReconnect = false)
    }

    fun updateSessionConfigAndRestart(config: LiveSessionRequestConfig) {
        currentConfig = config
        _sessionMode.value = config.mode
        if (_liveVoiceState.value == LiveVoiceState.DISCONNECTED) {
            return
        }
        resumptionHandle = null
        startSession(config, resetTranscripts = false)
    }

    fun pauseSession(reason: String? = null) {
        if (endedExplicitly || _liveVoiceState.value == LiveVoiceState.DISCONNECTED) return
        isPaused = true
        skydiveStreamJob?.cancel()
        skydiveStreamJob = null
        synchronized(autoMuteLock) {
            autoMuteController.reset()
        }
        _isAutoMuted.value = false
        autoMuteWatchdogJob?.cancel()
        autoMuteWatchdogJob = null
        audioEngine.setMicPaused(true)
        audioEngine.flushPlayback()
        runCatching {
            activeWebSocket?.send(GeminiLiveProtocol.buildAudioStreamEndFrame())
        }
        _connectionDetail.value = reason ?: "Microphone paused"
        _liveVoiceState.value = LiveVoiceState.PAUSED
    }

    fun setMicMuted(muted: Boolean) {
        if (_isMicMuted.value == muted) return
        _isMicMuted.value = muted
        syncMicPauseState()
        if (muted && setupCompleted && !isPaused && !endedExplicitly) {
            // End current user audio turn cleanly so Nova keeps speaking without interruption
            runCatching {
                activeWebSocket?.send(GeminiLiveProtocol.buildAudioStreamEndFrame())
            }
        }
    }

    fun setAutoMuteEnabled(enabled: Boolean) {
        val decision = synchronized(autoMuteLock) {
            autoMuteController.setEnabled(enabled)
        }
        if (decision.autoMutedChanged) {
            applyAutoMuteDecision(decision, sendStreamEndIfNeeded = false)
        }
    }

    fun setSystemAckSuppressed(suppressed: Boolean) {
        isSystemAckSuppressed = suppressed
        syncMicPauseState()
    }

    fun getLastSpeechActivityMs(): Long = lastSpeechActivityMs

    fun isPlaybackOrTailActive(): Boolean = isModelAudioPlaying || audioEngine.isPlaybackOrTailActive()

    fun toggleMicMuted() {
        setMicMuted(!_isMicMuted.value)
    }

    fun resumeSession() {
        val cfg = currentConfig ?: return
        if (endedExplicitly || activeWebSocket == null || !setupCompleted) {
            startSession(cfg, resetTranscripts = false)
            return
        }
        isPaused = false
        synchronized(autoMuteLock) {
            autoMuteController.reset()
        }
        _isAutoMuted.value = false
        autoMuteWatchdogJob?.cancel()
        autoMuteWatchdogJob = null
        syncMicPauseState()
        _errorMessage.value = null
        _connectionDetail.value = "Live · ${_activeModel.value}"
        _liveVoiceState.value = if (isModelAudioPlaying) LiveVoiceState.SPEAKING else LiveVoiceState.LISTENING
        if (cfg.mode == VoiceSessionMode.SKYDIVE_COPILOT && !skydiveVideoPaused) {
            ensureSkydiveFrameStreamRunning(cfg)
        }
    }

    fun setSkydiveVideoPaused(paused: Boolean) {
        skydiveVideoPaused = paused
        if (paused) {
            skydiveStreamJob?.cancel()
            skydiveStreamJob = null
        } else {
            val cfg = currentConfig
            if (cfg != null && cfg.mode == VoiceSessionMode.SKYDIVE_COPILOT && setupCompleted && !isPaused && !endedExplicitly) {
                synchronized(skydiveFrameLock) {
                    skydiveFramePolicy.requestImmediateRefresh(
                        System.currentTimeMillis(),
                        SkydiveSpeedTier.fromRaw(cfg.settings.skydiveSpeedTier)
                    )
                }
                ensureSkydiveFrameStreamRunning(cfg)
            }
        }
    }

    fun requestSkydiveImmediateRefresh() {
        val cfg = currentConfig ?: return
        synchronized(skydiveFrameLock) {
            skydiveFramePolicy.requestImmediateRefresh(
                System.currentTimeMillis(),
                SkydiveSpeedTier.fromRaw(cfg.settings.skydiveSpeedTier)
            )
        }
    }

    fun updateSkydiveRuntimeConfig(tier: SkydiveSpeedTier) {
        val cfg = currentConfig ?: return
        currentConfig = cfg.copy(
            settings = cfg.settings.copy(skydiveSpeedTier = tier.name)
        )
    }

    fun sendTextSteerMessage(text: String): Boolean {
        val clean = text.trim()
        val ws = activeWebSocket
        if (clean.isEmpty() || ws == null || !setupCompleted || endedExplicitly) {
            return false
        }
        val sent = runCatching {
            ws.send(GeminiLiveProtocol.buildClientTextTurnFrame(clean))
        }.getOrDefault(false)
        if (sent) {
            upsertTranscript(
                isUserInput = true,
                rawText = clean,
                isFinished = true,
                mode = _sessionMode.value,
                languageHint = null
            )
            if (!isModelAudioPlaying && !isPaused) {
                _liveVoiceState.value = LiveVoiceState.THINKING
            }
        }
        return sent
    }

    fun interruptResponse() {
        audioEngine.flushPlayback()
        val decision = synchronized(autoMuteLock) {
            autoMuteController.onManualInterruptOrUnmute(System.currentTimeMillis())
        }
        applyAutoMuteDecision(decision, sendStreamEndIfNeeded = false)
        if (!endedExplicitly && setupCompleted) {
            _liveVoiceState.value = if (isPaused) LiveVoiceState.PAUSED else LiveVoiceState.LISTENING
        }
    }

    fun updateAudioOutputMode(mode: LiveAudioOutputMode) {
        audioEngine.updateOutputMode(mode)
    }

    fun endSession() {
        endedExplicitly = true
        isPaused = false
        skydiveVideoPaused = false
        isSystemAckSuppressed = false
        _isMicMuted.value = false
        skydiveStreamJob?.cancel()
        skydiveStreamJob = null
        synchronized(skydiveFrameLock) {
            skydiveFramePolicy.reset()
        }
        synchronized(autoMuteLock) {
            autoMuteController.reset()
        }
        _isAutoMuted.value = false
        autoMuteWatchdogJob?.cancel()
        autoMuteWatchdogJob = null
        setupCompleted = false
        reconnectJob?.cancel()
        reconnectJob = null
        connectJob?.cancel()
        connectJob = null
        sessionGen.incrementAndGet()
        resumptionHandle = null

        runCatching {
            activeWebSocket?.send(GeminiLiveProtocol.buildAudioStreamEndFrame())
            activeWebSocket?.close(1000, "Session ended")
        }
        activeWebSocket = null
        audioEngine.stopAll()
        _rmsLevel.value = 0f
        _connectionDetail.value = null
        _errorMessage.value = null
        _liveVoiceState.value = LiveVoiceState.DISCONNECTED
    }

    private fun syncMicPauseState() {
        audioEngine.setMicPaused(
            isPaused || _isMicMuted.value || _isAutoMuted.value || isSystemAckSuppressed
        )
    }

    private fun applyAutoMuteDecision(
        decision: AutoMuteDecision,
        sendStreamEndIfNeeded: Boolean
    ) {
        if (sendStreamEndIfNeeded && decision.shouldSendAudioStreamEnd && setupCompleted && !isPaused && !endedExplicitly) {
            runCatching {
                activeWebSocket?.send(GeminiLiveProtocol.buildAudioStreamEndFrame())
            }
        }
        _isAutoMuted.value = decision.isAutoMuted
        syncMicPauseState()
        if (decision.isAutoMuted) {
            ensureAutoMuteWatchdogRunning()
        } else {
            autoMuteWatchdogJob?.cancel()
            autoMuteWatchdogJob = null
        }
    }

    private fun ensureSkydiveFrameStreamRunning(config: LiveSessionRequestConfig) {
        if (config.mode != VoiceSessionMode.SKYDIVE_COPILOT || onRequestSkydiveFrame == null) return
        if (skydiveStreamJob?.isActive == true) return
        skydiveStreamJob = scope.launch {
            while (!endedExplicitly && !isPaused && !skydiveVideoPaused && setupCompleted) {
                val activeCfg = currentConfig ?: break
                if (activeCfg.mode != VoiceSessionMode.SKYDIVE_COPILOT) break
                val tier = SkydiveSpeedTier.fromRaw(activeCfg.settings.skydiveSpeedTier)

                val waitMs = synchronized(skydiveFrameLock) {
                    skydiveFramePolicy.computeNextDelayMs(System.currentTimeMillis(), tier)
                }
                delay(waitMs)
                if (endedExplicitly || isPaused || skydiveVideoPaused || !setupCompleted) break

                val ws = activeWebSocket ?: break
                val captured = runCatching { onRequestSkydiveFrame.invoke(tier) }.getOrNull()
                if (captured == null) continue

                val now = System.currentTimeMillis()
                if (captured.isRateLimited) {
                    synchronized(skydiveFrameLock) {
                        skydiveFramePolicy.onRateLimited(now)
                    }
                    continue
                }

                val b64 = captured.jpegBase64
                if (!b64.isNullOrBlank()) {
                    val decision = synchronized(skydiveFrameLock) {
                        skydiveFramePolicy.evaluateCapturedFrame(captured.frameHash, now)
                    }
                    if (decision == FrameStreamDecision.SEND_FRAME) {
                        ws.send(GeminiLiveProtocol.buildRealtimeVideoFrame(b64))
                        onSkydiveFrameStreamStats?.invoke(1, 0, captured.activePackage)
                    } else {
                        onSkydiveFrameStreamStats?.invoke(0, 1, captured.activePackage)
                    }
                }
            }
        }
    }

    private fun ensureAutoMuteWatchdogRunning() {
        if (autoMuteWatchdogJob?.isActive == true) return
        autoMuteWatchdogJob = scope.launch {
            while (!endedExplicitly && _isAutoMuted.value) {
                delay(750L)
                val decision = synchronized(autoMuteLock) {
                    autoMuteController.evaluateWatchdog(
                        nowMs = System.currentTimeMillis(),
                        isPlaybackActive = isPlaybackOrTailActive()
                    )
                }
                if (decision.autoMutedChanged) {
                    applyAutoMuteDecision(decision, sendStreamEndIfNeeded = false)
                    break
                }
            }
        }
    }

    suspend fun testTokenEndpoint(rawUrl: String): Result<String> = withContext(Dispatchers.IO) {
        val normalized = normalizeTokenEndpointUrl(rawUrl)
            ?: return@withContext Result.failure(IllegalArgumentException("Enter a valid https:// or http:// server URL."))
        mintEphemeralToken(normalized, GeminiLiveProtocol.DEFAULT_LIVE_MODEL).map { minted ->
            "Endpoint ready (model: ${minted.model})"
        }
    }

    private fun connectWebSocketInternal(
        config: LiveSessionRequestConfig,
        modelId: String,
        isReconnect: Boolean
    ) {
        connectJob?.cancel()
        reconnectJob?.cancel()
        val gen = sessionGen.incrementAndGet()
        setupCompleted = false
        attemptedModels += modelId

        runCatching {
            activeWebSocket?.close(1000, "Reconfiguring session")
        }
        activeWebSocket = null

        connectJob = scope.launch {
            if (!isReconnect) {
                runCatching { httpClient.connectionPool.evictAll() }
                val audioResult = audioEngine.startDuplexAudio(
                    outputMode = LiveAudioOutputMode.fromRaw(config.settings.voiceAudioOutputMode),
                    playbackSpeed = config.settings.geminiLiveSpeed
                )
                if (audioResult.isFailure) {
                    val err = audioResult.exceptionOrNull()?.localizedMessage
                        ?: "Could not start full-duplex microphone & speaker stream."
                    _errorMessage.value = err
                    _liveVoiceState.value = LiveVoiceState.ERROR
                    return@launch
                }
            }

            val wsUrlResult = resolveWebSocketUrl(config, modelId)
            if (wsUrlResult.isFailure) {
                if (gen != sessionGen.get() || endedExplicitly) return@launch
                val msg = wsUrlResult.exceptionOrNull()?.localizedMessage
                    ?: "Failed to prepare Gemini Live connection."
                _errorMessage.value = msg
                _connectionDetail.value = "Connection failed"
                _liveVoiceState.value = LiveVoiceState.ERROR
                audioEngine.stopAll()
                return@launch
            }

            val (wsUrl, resolvedModel) = wsUrlResult.getOrThrow()
            _activeModel.value = resolvedModel

            val request = Request.Builder().url(wsUrl).build()
            val listener = createWebSocketListener(gen, config, resolvedModel)
            activeWebSocket = httpClient.newWebSocket(request, listener)
        }
    }

    private suspend fun resolveWebSocketUrl(
        config: LiveSessionRequestConfig,
        modelId: String
    ): Result<Pair<String, String>> {
        val endpoint = normalizeTokenEndpointUrl(config.tokenEndpointUrl)
        if (endpoint != null) {
            return mintEphemeralToken(endpoint, modelId).map { minted ->
                val baseWs = minted.wsEndpoint.ifBlank { GeminiLiveProtocol.CONSTRAINED_WS_URL }
                val sep = if (baseWs.contains("?")) "&" else "?"
                "$baseWs${sep}access_token=${minted.token}" to minted.model
            }
        }
        val key = config.userGeminiApiKey.trim()
        if (key.isEmpty()) {
            return Result.failure(IllegalStateException("Missing both Ephemeral Token Endpoint and Gemini API key."))
        }
        return Result.success(GeminiLiveProtocol.buildDirectWebSocketUrl(key) to modelId)
    }

    private data class MintedToken(
        val token: String,
        val wsEndpoint: String,
        val model: String
    )

    private fun mintEphemeralToken(endpointUrl: String, modelId: String): Result<MintedToken> {
        return runCatching {
            val payload = buildJsonObject {
                put("model", modelId)
            }.toString()
            val req = Request.Builder()
                .url(endpointUrl)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errMsg = runCatching {
                        json.parseToJsonElement(bodyStr).jsonObject["error"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull() ?: "Token endpoint returned HTTP ${resp.code}."
                    throw IllegalStateException(errMsg)
                }
                val root = json.parseToJsonElement(bodyStr).jsonObject
                val token = root["token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (token.isBlank()) {
                    throw IllegalStateException("Token endpoint response did not contain a valid token.")
                }
                val ws = root["wsEndpoint"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val model = root["model"]?.jsonPrimitive?.contentOrNull ?: modelId
                MintedToken(token = token, wsEndpoint = ws, model = model)
            }
        }
    }

    private fun createWebSocketListener(
        gen: Long,
        config: LiveSessionRequestConfig,
        modelId: String
    ): WebSocketListener = object : WebSocketListener() {

        override fun onOpen(webSocket: WebSocket, response: Response) {
            if (gen != sessionGen.get() || endedExplicitly) {
                webSocket.close(1000, "Stale socket")
                return
            }

            val instruction = buildInstructionForConfig(config)
            val setupFrame = GeminiLiveProtocol.buildSetupFrame(
                modelId = modelId,
                voiceName = config.settings.geminiVoiceName,
                systemInstruction = instruction,
                enableDeviceTool = config.mode != VoiceSessionMode.LIVE_TRANSLATOR,
                resumptionHandle = resumptionHandle,
                enableSkydiveTools = config.mode == VoiceSessionMode.SKYDIVE_COPILOT
            )
            webSocket.send(setupFrame)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (gen != sessionGen.get() || endedExplicitly) return
            handleServerEvents(webSocket, config, modelId, GeminiLiveProtocol.parseServerMessage(text))
        }

        override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
            if (gen != sessionGen.get() || endedExplicitly) return
            handleServerEvents(webSocket, config, modelId, GeminiLiveProtocol.parseServerMessage(bytes.utf8()))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, reason)
            if (gen != sessionGen.get() || endedExplicitly) return
            handleDisconnect(config, modelId, "Live session closed ($code): ${reason.ifBlank { "connection ended" }}")
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            if (gen != sessionGen.get() || endedExplicitly) return
            val detail = response?.message?.takeIf { it.isNotBlank() }
                ?: t.localizedMessage
                ?: "WebSocket connection failed"
            handleDisconnect(config, modelId, detail)
        }
    }

    private fun handleServerEvents(
        webSocket: WebSocket,
        config: LiveSessionRequestConfig,
        modelId: String,
        events: List<LiveServerEvent>
    ) {
        for (event in events) {
            when (event) {
                is LiveServerEvent.SetupComplete -> {
                    setupCompleted = true
                    reconnectAttempts = 0
                    sleepAlreadyTriggeredForSession = false
                    lastSpeechActivityMs = System.currentTimeMillis()
                    synchronized(autoMuteLock) {
                        autoMuteController.reset()
                    }
                    synchronized(skydiveFrameLock) {
                        skydiveFramePolicy.reset()
                    }
                    _isAutoMuted.value = false
                    autoMuteWatchdogJob?.cancel()
                    autoMuteWatchdogJob = null
                    syncMicPauseState()
                    _errorMessage.value = null
                    _connectionDetail.value = if (config.mode == VoiceSessionMode.SKYDIVE_COPILOT) {
                        "Skydive Live · $modelId"
                    } else {
                        "Live · $modelId"
                    }
                    _liveVoiceState.value = if (isPaused) LiveVoiceState.PAUSED else LiveVoiceState.LISTENING
                    if (config.mode == VoiceSessionMode.SKYDIVE_COPILOT && !isPaused && !skydiveVideoPaused) {
                        ensureSkydiveFrameStreamRunning(config)
                    }
                }

                is LiveServerEvent.AudioChunk -> {
                    if (isPaused || endedExplicitly) continue
                    val aiDecision = synchronized(autoMuteLock) {
                        autoMuteController.onAiOutputActivity(System.currentTimeMillis())
                    }
                    if (aiDecision.autoMutedChanged) {
                        applyAutoMuteDecision(aiDecision, sendStreamEndIfNeeded = false)
                    }
                    val pcmBytes = runCatching { Base64.decode(event.pcmBase64, Base64.DEFAULT) }.getOrNull()
                    if (pcmBytes != null && pcmBytes.isNotEmpty()) {
                        audioEngine.enqueuePlaybackPcm(pcmBytes)
                    }
                }

                is LiveServerEvent.InputTranscript -> {
                    if (isLikelySelfEcho(event.text, config.mode)) continue
                    val now = System.currentTimeMillis()
                    lastSpeechActivityMs = now
                    synchronized(autoMuteLock) {
                        autoMuteController.onInputTranscript(now)
                    }
                    upsertTranscript(
                        isUserInput = true,
                        rawText = event.text,
                        isFinished = event.isFinished,
                        mode = config.mode,
                        languageHint = event.languageCode
                    )
                    val latestUserText = _transcripts.value
                        .lastOrNull { it.id == activeInputEntryId || it.speaker == VoiceTranscriptSpeaker.USER }
                        ?.text ?: event.text
                    if (config.mode != VoiceSessionMode.LIVE_TRANSLATOR &&
                        !sleepAlreadyTriggeredForSession &&
                        SleepCommandDetector.isSleepCommand(latestUserText, config.settings.voiceSleepPhrase)
                    ) {
                        sleepAlreadyTriggeredForSession = true
                        appendSystemNotice("Sleep phrase heard — entering standby")
                        onVoiceSleepRequested?.invoke("Sleep phrase: \"$latestUserText\"")
                        return
                    }
                    if (config.mode == VoiceSessionMode.LIVE_TRANSLATOR) {
                        val myLang = SupportedLanguage.fromCode(config.settings.translatorMyLanguage)
                        val otherLang = SupportedLanguage.fromCode(config.settings.translatorOtherLanguage)
                        val inferred = LivePromptBuilder.inferDetectionFromTranscript(
                            transcript = latestUserText,
                            myLanguage = myLang,
                            otherLanguage = otherLang,
                            apiLanguageCode = event.languageCode
                        )
                        _translatorDetection.value = inferred
                    }
                    if (!isModelAudioPlaying && !isPaused) {
                        _liveVoiceState.value = LiveVoiceState.THINKING
                    }
                }

                is LiveServerEvent.OutputTranscript -> {
                    val now = System.currentTimeMillis()
                    val aiDecision = synchronized(autoMuteLock) {
                        autoMuteController.onAiOutputActivity(now)
                    }
                    if (aiDecision.autoMutedChanged) {
                        applyAutoMuteDecision(aiDecision, sendStreamEndIfNeeded = false)
                    }
                    lastOutputSnippet = GeminiLiveProtocol.mergeTranscriptChunk(lastOutputSnippet, event.text)
                    lastOutputTimestampMs = now
                    upsertTranscript(
                        isUserInput = false,
                        rawText = event.text,
                        isFinished = event.isFinished,
                        mode = config.mode,
                        languageHint = null
                    )
                }

                is LiveServerEvent.TurnComplete -> {
                    finalizeActiveEntries()
                    activeInputEntryId = null
                    activeOutputEntryId = null
                    val turnDecision = synchronized(autoMuteLock) {
                        autoMuteController.onTurnComplete(
                            isPlaybackActive = isPlaybackOrTailActive(),
                            nowMs = System.currentTimeMillis()
                        )
                    }
                    if (turnDecision.autoMutedChanged) {
                        applyAutoMuteDecision(turnDecision, sendStreamEndIfNeeded = false)
                    }
                    if (!isModelAudioPlaying && !isPaused && !endedExplicitly) {
                        _liveVoiceState.value = LiveVoiceState.LISTENING
                    }
                }

                is LiveServerEvent.Interrupted -> {
                    finalizeActiveEntries()
                    activeOutputEntryId = null
                    audioEngine.flushPlayback()
                    val intDecision = synchronized(autoMuteLock) {
                        autoMuteController.onInterrupted(System.currentTimeMillis())
                    }
                    if (intDecision.autoMutedChanged) {
                        applyAutoMuteDecision(intDecision, sendStreamEndIfNeeded = false)
                    }
                    if (!isPaused && !endedExplicitly) {
                        _liveVoiceState.value = LiveVoiceState.LISTENING
                    }
                }

                is LiveServerEvent.ToolCallRequest -> {
                    val toolDecision = synchronized(autoMuteLock) {
                        autoMuteController.onToolCallStarted(System.currentTimeMillis())
                    }
                    if (toolDecision.autoMutedChanged) {
                        applyAutoMuteDecision(toolDecision, sendStreamEndIfNeeded = false)
                    }
                    scope.launch {
                        for (call in event.calls) {
                            when {
                                call.name == GeminiLiveProtocol.TOOL_INSPECT_USER_SCREEN ||
                                    (call.name == GeminiLiveProtocol.TOOL_DEVICE_COMMAND &&
                                        isScreenVisionQuery(call.commandArgument)) -> {
                                    val vision = runCatching {
                                        onInspectUserScreen?.invoke(call.commandArgument)
                                            ?: LiveScreenVisionResult(
                                                toolResponseText = "Screen vision is unavailable right now."
                                            )
                                    }.getOrElse { err ->
                                        LiveScreenVisionResult(
                                            toolResponseText = "Could not capture screen: ${err.localizedMessage ?: "unknown error"}"
                                        )
                                    }

                                    vision.visualJpegBase64?.takeIf { it.isNotBlank() }?.let { jpegB64 ->
                                        webSocket.send(GeminiLiveProtocol.buildRealtimeVideoFrame(jpegB64))
                                    }
                                    vision.noticeLabel?.takeIf { it.isNotBlank() }?.let { label ->
                                        appendSystemNotice(label)
                                    }
                                    webSocket.send(
                                        GeminiLiveProtocol.buildToolResponseFrame(
                                            callId = call.id,
                                            name = call.name,
                                            resultMessage = vision.toolResponseText
                                        )
                                    )
                                }

                                call.name == GeminiLiveProtocol.TOOL_CHECK_WEATHER -> {
                                    val weatherReply = runCatching {
                                        onCheckWeather?.invoke(
                                            call.arguments["location"],
                                            call.arguments["timeframe"]
                                        ) ?: "Local weather lookup is unavailable right now."
                                    }.getOrElse { err ->
                                        "Couldn't check the weather right now: ${err.localizedMessage ?: "unknown error"}"
                                    }
                                    appendSystemNotice("Checked weather")
                                    webSocket.send(
                                        GeminiLiveProtocol.buildToolResponseFrame(
                                            callId = call.id,
                                            name = call.name,
                                            resultMessage = weatherReply
                                        )
                                    )
                                }

                                call.name == GeminiLiveProtocol.TOOL_MANAGE_NOTES_TASKS -> {
                                    val notesReply = runCatching {
                                        onManageNotesTasks?.invoke(call.arguments)
                                            ?: "Notes and tasks manager is unavailable right now."
                                    }.getOrElse { err ->
                                        "Couldn't update tasks right now: ${err.localizedMessage ?: "unknown error"}"
                                    }
                                    appendSystemNotice(notesReply.take(72))
                                    webSocket.send(
                                        GeminiLiveProtocol.buildToolResponseFrame(
                                            callId = call.id,
                                            name = call.name,
                                            resultMessage = notesReply
                                        )
                                    )
                                }

                                call.name == GeminiLiveProtocol.TOOL_PUT_NOVA_TO_SLEEP -> {
                                    if (!sleepAlreadyTriggeredForSession) {
                                        sleepAlreadyTriggeredForSession = true
                                        appendSystemNotice("Entering sleep standby")
                                        webSocket.send(
                                            GeminiLiveProtocol.buildToolResponseFrame(
                                                callId = call.id,
                                                name = call.name,
                                                resultMessage = "Nova is going to sleep now."
                                            )
                                        )
                                        onVoiceSleepRequested?.invoke(call.arguments["reason"] ?: "Sleep command")
                                    }
                                    return@launch
                                }

                                call.name == GeminiLiveProtocol.TOOL_SKYDIVE_INSPECT -> {
                                    val inspected = runCatching {
                                        onInspectSkydiveScreen?.invoke(call.arguments["reason"])
                                            ?: SkydiveActionOutcome(toolResponseText = "Skydive screen inspection is unavailable.")
                                    }.getOrElse { err ->
                                        SkydiveActionOutcome(
                                            toolResponseText = "Screen inspect error: ${err.localizedMessage ?: "unknown error"}"
                                        )
                                    }
                                    inspected.freshFrameBase64?.takeIf { it.isNotBlank() }?.let { b64 ->
                                        webSocket.send(GeminiLiveProtocol.buildRealtimeVideoFrame(b64))
                                        onSkydiveFrameStreamStats?.invoke(1, 0, null)
                                    }
                                    inspected.noticeLabel?.takeIf { it.isNotBlank() }?.let { label ->
                                        appendSystemNotice(label)
                                    }
                                    webSocket.send(
                                        GeminiLiveProtocol.buildToolResponseFrame(
                                            callId = call.id,
                                            name = call.name,
                                            resultMessage = inspected.toolResponseText
                                        )
                                    )
                                }

                                call.name == GeminiLiveProtocol.TOOL_SKYDIVE_ACT -> {
                                    val outcome = runCatching {
                                        onExecuteSkydiveAction?.invoke(call.arguments)
                                            ?: SkydiveActionOutcome(toolResponseText = "Skydive screen action is unavailable.")
                                    }.getOrElse { err ->
                                        SkydiveActionOutcome(
                                            toolResponseText = "Action error: ${err.localizedMessage ?: "unknown error"}"
                                        )
                                    }
                                    outcome.freshFrameBase64?.takeIf { it.isNotBlank() }?.let { b64 ->
                                        webSocket.send(GeminiLiveProtocol.buildRealtimeVideoFrame(b64))
                                        onSkydiveFrameStreamStats?.invoke(1, 0, null)
                                    }
                                    outcome.noticeLabel?.takeIf { it.isNotBlank() }?.let { label ->
                                        appendSystemNotice(label)
                                    }
                                    val tier = SkydiveSpeedTier.fromRaw(config.settings.skydiveSpeedTier)
                                    synchronized(skydiveFrameLock) {
                                        skydiveFramePolicy.requestImmediateRefresh(System.currentTimeMillis(), tier)
                                    }
                                    webSocket.send(
                                        GeminiLiveProtocol.buildToolResponseFrame(
                                            callId = call.id,
                                            name = call.name,
                                            resultMessage = outcome.toolResponseText
                                        )
                                    )
                                }

                                call.name == GeminiLiveProtocol.TOOL_SKYDIVE_ANNOTATE -> {
                                    val annReply = runCatching {
                                        onSkydiveAnnotate?.invoke(call.arguments)
                                            ?: "Annotation updated."
                                    }.getOrElse { err ->
                                        "Annotation failed: ${err.localizedMessage ?: "unknown error"}"
                                    }
                                    webSocket.send(
                                        GeminiLiveProtocol.buildToolResponseFrame(
                                            callId = call.id,
                                            name = call.name,
                                            resultMessage = annReply
                                        )
                                    )
                                }

                                call.name == GeminiLiveProtocol.TOOL_DEVICE_COMMAND -> {
                                    val outcome = runCatching {
                                        onExecuteDeviceCommand(call.commandArgument)
                                    }.getOrElse { err ->
                                        "Could not execute command: ${err.localizedMessage ?: "unknown error"}"
                                    }
                                    appendSystemNotice(outcome)
                                    webSocket.send(
                                        GeminiLiveProtocol.buildToolResponseFrame(
                                            callId = call.id,
                                            name = call.name,
                                            resultMessage = outcome
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                is LiveServerEvent.SessionResumptionUpdate -> {
                    if (event.resumable) {
                        resumptionHandle = event.handle
                    }
                }

                is LiveServerEvent.GoAway -> {
                    _connectionDetail.value = "Refreshing live session..."
                    scheduleReconnect(config, modelId, immediate = true)
                }

                is LiveServerEvent.ServerError -> {
                    handleDisconnect(config, modelId, event.message)
                }

                is LiveServerEvent.Ignored -> Unit
            }
        }
    }

    private fun handleDisconnect(config: LiveSessionRequestConfig, failedModel: String, reason: String) {
        if (endedExplicitly) return

        // Try fallback model first when model ID is unavailable on current API account
        if (GeminiLiveProtocol.shouldRetryWithFallbackModel(reason)) {
            scope.launch {
                if (discoveredLiveModels.isEmpty() && config.userGeminiApiKey.isNotBlank()) {
                    discoveredLiveModels = fetchAvailableLiveModels(config.userGeminiApiKey)
                }
                val fallback = GeminiLiveProtocol.pickFallbackLiveModel(
                    failedModel = failedModel,
                    discoveredLiveModels = discoveredLiveModels
                )
                if (fallback != null && !attemptedModels.contains(fallback)) {
                    _connectionDetail.value = "Switching to $fallback..."
                    _liveVoiceState.value = LiveVoiceState.RECONNECTING
                    connectWebSocketInternal(config, fallback, isReconnect = true)
                    return@launch
                }
                audioEngine.stopAll()
                _errorMessage.value = reason
                _connectionDetail.value = "Model unavailable"
                _liveVoiceState.value = LiveVoiceState.ERROR
            }
            return
        }

        // Bounded automatic reconnection for transient mobile network drops
        if (reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
            scheduleReconnect(config, failedModel, immediate = false)
        } else {
            audioEngine.stopAll()
            _errorMessage.value = "$reason Please check your network connection and tap Retry."
            _connectionDetail.value = "Disconnected"
            _liveVoiceState.value = LiveVoiceState.ERROR
        }
    }

    private fun scheduleReconnect(
        config: LiveSessionRequestConfig,
        modelId: String,
        immediate: Boolean
    ) {
        if (endedExplicitly) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            reconnectAttempts++
            _liveVoiceState.value = LiveVoiceState.RECONNECTING
            _connectionDetail.value = "Reconnecting ($reconnectAttempts/$MAX_RECONNECT_ATTEMPTS)..."
            val delayMs = if (immediate) 250L else (800L * reconnectAttempts).coerceAtMost(2800L)
            delay(delayMs)
            if (!endedExplicitly) {
                connectWebSocketInternal(config, modelId, isReconnect = true)
            }
        }
    }

    private fun fetchAvailableLiveModels(apiKey: String): List<String> {
        return runCatching {
            val req = Request.Builder()
                .url("${GeminiLiveProtocol.MODELS_REST_URL}?key=${apiKey.trim()}&pageSize=100")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val body = resp.body?.string().orEmpty()
                GeminiLiveProtocol.rankDiscoveredLiveModels(body)
            }
        }.getOrDefault(emptyList())
    }

    private fun buildInstructionForConfig(config: LiveSessionRequestConfig): String {
        return when (config.mode) {
            VoiceSessionMode.COMPANION -> LivePromptBuilder.buildCompanionInstruction(
                preferredLanguage = SupportedLanguage.fromCode(config.settings.geminiPreferredLanguage),
                memorySnapshot = config.memorySnapshot
            )
            VoiceSessionMode.SKYDIVE_COPILOT -> LivePromptBuilder.buildSkydiveCopilotInstruction(
                preferredLanguage = SupportedLanguage.fromCode(config.settings.geminiPreferredLanguage),
                speedTier = SkydiveSpeedTier.fromRaw(config.settings.skydiveSpeedTier),
                annotationsEnabled = config.settings.skydiveAnnotationsEnabled,
                memorySnapshot = config.memorySnapshot
            )
            VoiceSessionMode.LIVE_TRANSLATOR -> LivePromptBuilder.buildTranslatorInstruction(
                myLanguage = SupportedLanguage.fromCode(config.settings.translatorMyLanguage),
                otherLanguage = SupportedLanguage.fromCode(config.settings.translatorOtherLanguage),
                autoDetect = config.settings.translatorAutoDetect
            )
        }
    }

    private fun isLikelySelfEcho(inputText: String, mode: VoiceSessionMode): Boolean {
        val cleanIn = inputText.trim()
        if (cleanIn.isEmpty()) return true
        val inTailWindow = audioEngine.isPlaybackOrTailActive() ||
            (System.currentTimeMillis() - lastOutputTimestampMs <= 2000L)
        if (!inTailWindow) return false
        if (lastOutputSnippet.length < 4) return false

        val normalizedIn = cleanIn.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), "").trim()
        val normalizedOut = lastOutputSnippet.lowercase().replace(Regex("[^\\p{L}\\p{N}\\s]"), "").trim()
        if (normalizedIn.length < 2) return true
        if (mode == VoiceSessionMode.LIVE_TRANSLATOR && normalizedIn.length >= 4 &&
            (normalizedOut.contains(normalizedIn) || normalizedIn.contains(normalizedOut))
        ) {
            return true
        }
        return normalizedIn.length >= 5 && normalizedOut.contains(normalizedIn)
    }

    private fun finalizeActiveEntries() {
        val current = _transcripts.value
        if (current.none { !it.isFinal }) return
        _transcripts.value = current.map { entry ->
            if (entry.isFinal) entry else entry.copy(isFinal = true)
        }
    }

    private fun upsertTranscript(
        isUserInput: Boolean,
        rawText: String,
        isFinished: Boolean,
        mode: VoiceSessionMode,
        languageHint: String?
    ) {
        val clean = rawText.trim()
        if (clean.isEmpty()) return

        // Close opposing speaker turn cleanly when conversation alternates
        if (isUserInput && activeOutputEntryId != null) {
            activeOutputEntryId = null
            lastOutputSnippet = ""
        } else if (!isUserInput && activeInputEntryId != null) {
            activeInputEntryId = null
        }

        val speaker = when {
            isUserInput -> VoiceTranscriptSpeaker.USER
            mode == VoiceSessionMode.LIVE_TRANSLATOR -> VoiceTranscriptSpeaker.TRANSLATED
            else -> VoiceTranscriptSpeaker.NOVA
        }
        val currentList = _transcripts.value.map { entry ->
            if ((isUserInput && entry.speaker != VoiceTranscriptSpeaker.USER && !entry.isFinal) ||
                (!isUserInput && entry.speaker == VoiceTranscriptSpeaker.USER && !entry.isFinal)
            ) {
                entry.copy(isFinal = true)
            } else {
                entry
            }
        }.toMutableList()

        val existingId = if (isUserInput) activeInputEntryId else activeOutputEntryId
        val idx = existingId?.let { id -> currentList.indexOfFirst { it.id == id } } ?: -1

        val det = if (mode == VoiceSessionMode.LIVE_TRANSLATOR) _translatorDetection.value else null

        if (idx >= 0) {
            val prev = currentList[idx]
            val merged = GeminiLiveProtocol.mergeTranscriptChunk(prev.text, rawText)
            currentList[idx] = prev.copy(
                text = merged,
                detectedLanguage = languageHint ?: det?.detectedSourceLanguage ?: prev.detectedLanguage,
                targetLanguage = det?.activeTargetLanguage ?: prev.targetLanguage,
                isFinal = isFinished
            )
        } else {
            val newId = "${if (isUserInput) "in" else "out"}_${System.nanoTime()}"
            if (isUserInput) {
                activeInputEntryId = newId
            } else {
                activeOutputEntryId = newId
            }
            currentList += VoiceTranscriptEntry(
                id = newId,
                speaker = speaker,
                text = clean,
                detectedLanguage = languageHint ?: det?.detectedSourceLanguage,
                targetLanguage = det?.activeTargetLanguage,
                isFinal = isFinished
            )
        }

        if (isFinished) {
            if (isUserInput) activeInputEntryId = null else activeOutputEntryId = null
        }

        _transcripts.value = currentList.takeLast(MAX_TRANSCRIPT_ITEMS)
    }

    private fun appendSystemNotice(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val updated = (_transcripts.value + VoiceTranscriptEntry(
            id = "sys_${System.nanoTime()}",
            speaker = VoiceTranscriptSpeaker.SYSTEM,
            text = clean,
            isFinal = true
        )).takeLast(MAX_TRANSCRIPT_ITEMS)
        _transcripts.value = updated
    }

    private fun isScreenVisionQuery(raw: String): Boolean {
        val lower = raw.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower.contains("screen") ||
            lower.contains("looking at") ||
            lower.contains("what do you see") ||
            lower.contains("what am i viewing") ||
            lower.contains("read this")
    }

    companion object {
        private const val MAX_RECONNECT_ATTEMPTS = 3
        private const val MAX_TRANSCRIPT_ITEMS = 40

        fun normalizeTokenEndpointUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            if (!trimmed.startsWith("https://", ignoreCase = true) &&
                !trimmed.startsWith("http://", ignoreCase = true)
            ) {
                return null
            }
            val clean = trimmed.trimEnd('/')
            return if (clean.endsWith("/api/gemini-live/token", ignoreCase = true)) {
                clean
            } else {
                "$clean/api/gemini-live/token"
            }
        }
    }
}
