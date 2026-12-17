package com.nova.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import com.nova.assistant.accessibility.AssistanceResolution
import com.nova.assistant.accessibility.AutomationExecutor
import com.nova.assistant.accessibility.DemonstrationRecorder
import com.nova.assistant.accessibility.InstalledAppsResolver
import com.nova.assistant.accessibility.NovaAccessibilityService
import com.nova.assistant.accessibility.WorkflowEngine
import com.nova.assistant.ai.GroqClient
import com.nova.assistant.ai.GroqResult
import com.nova.assistant.ai.WebResearchTool
import com.nova.assistant.data.local.ConversationEntity
import com.nova.assistant.data.local.MemoryEntity
import com.nova.assistant.data.local.MessageEntity
import com.nova.assistant.data.local.NoteTaskEntity
import com.nova.assistant.data.local.NovaDatabase
import com.nova.assistant.data.local.SkillEntity
import com.nova.assistant.data.local.SkillExecutionLogEntity
import com.nova.assistant.data.local.TaskHistoryEntity
import com.nova.assistant.data.preferences.NovaSettings
import com.nova.assistant.data.preferences.SecureKeyStore
import com.nova.assistant.data.preferences.SettingsRepository
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.AutomationPlan
import com.nova.assistant.domain.AutomationStep
import com.nova.assistant.domain.AvatarCueType
import com.nova.assistant.domain.AvatarScreenCue
import com.nova.assistant.domain.DemonstratedInteraction
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.DirectNotesCommand
import com.nova.assistant.domain.LiveWorkflowProgress
import com.nova.assistant.domain.MemoryCategory
import com.nova.assistant.domain.MemoryContextBuilder
import com.nova.assistant.domain.MemorySignal
import com.nova.assistant.domain.MessageRole
import com.nova.assistant.domain.NoteTaskType
import com.nova.assistant.domain.NotesTasksHelper
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.domain.OfflineCommandRouter
import com.nova.assistant.domain.OfflineSpeechStatus
import com.nova.assistant.domain.PendingConfirmationTask
import com.nova.assistant.domain.PendingExternalAction
import com.nova.assistant.domain.PendingSkillParameterPrompt
import com.nova.assistant.domain.PermissionSnapshot
import com.nova.assistant.domain.SkillMatcher
import com.nova.assistant.domain.TaskExecutionStatus
import com.nova.assistant.domain.TaskPlan
import com.nova.assistant.domain.TaskStage
import com.nova.assistant.domain.TaskStageType
import com.nova.assistant.domain.UserAssistancePrompt
import com.nova.assistant.domain.WorkflowDefinition
import com.nova.assistant.domain.WorkflowExecutionState
import com.nova.assistant.domain.WorkflowSerializer
import com.nova.assistant.domain.WorkflowStep
import com.nova.assistant.location.LocationWeatherService
import com.nova.assistant.location.WeatherLookupResult
import com.nova.assistant.util.NetworkMonitor
import com.nova.assistant.util.PermissionHelper
import com.nova.assistant.domain.LiveAudioOutputMode
import com.nova.assistant.domain.LiveVoiceState
import com.nova.assistant.domain.PendingSkydiveApproval
import com.nova.assistant.domain.ScrollDirection
import com.nova.assistant.domain.SkydiveActionType
import com.nova.assistant.domain.SkydiveAnnotation
import com.nova.assistant.domain.SkydiveAnnotationKind
import com.nova.assistant.domain.SkydiveCursorPhase
import com.nova.assistant.domain.SkydiveCursorState
import com.nova.assistant.domain.SkydiveEngineHelper
import com.nova.assistant.domain.SkydiveSafetyGuard
import com.nova.assistant.domain.SkydiveScreenAction
import com.nova.assistant.domain.SkydiveSpeedTier
import com.nova.assistant.domain.SkydiveState
import com.nova.assistant.domain.SkydiveStatusSnapshot
import com.nova.assistant.domain.SleepCommandDetector
import com.nova.assistant.domain.SupportedLanguage
import com.nova.assistant.domain.TranslatorDetectionState
import com.nova.assistant.domain.VoiceSessionMode
import com.nova.assistant.domain.VoiceTranscriptEntry
import com.nova.assistant.domain.VoiceTranscriptSpeaker
import com.nova.assistant.skydive.SkydiveHudManager
import com.nova.assistant.voice.GeminiLiveVoiceProvider
import com.nova.assistant.voice.LiveScreenVisionResult
import com.nova.assistant.voice.LiveSessionRequestConfig
import com.nova.assistant.voice.LiveVoiceForegroundService
import com.nova.assistant.voice.NovaSpeechRecognizer
import com.nova.assistant.voice.NovaTextToSpeech
import com.nova.assistant.voice.SkydiveActionOutcome
import com.nova.assistant.voice.SkydiveCapturedFrame
import com.nova.assistant.wakeword.WakeWordManager
import com.nova.assistant.wakeword.WakeWordSensitivity
import com.nova.assistant.wakeword.WakeWordService
import com.nova.assistant.wakeword.WakeWordState
import com.nova.assistant.wakeword.WakeWordStatusSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalCoroutinesApi::class)
class NovaCoordinator(
    private val context: Context,
    private val database: NovaDatabase,
    val settingsRepository: SettingsRepository,
    val secureKeyStore: SecureKeyStore,
    val networkMonitor: NetworkMonitor,
    val speechRecognizer: NovaSpeechRecognizer,
    val textToSpeech: NovaTextToSpeech,
    private val groqClient: GroqClient,
    private val webResearchTool: WebResearchTool = WebResearchTool(),
    private val automationExecutor: AutomationExecutor,
    val demonstrationRecorder: DemonstrationRecorder,
    val workflowEngine: WorkflowEngine,
    private val locationWeatherService: LocationWeatherService = LocationWeatherService(context)
) {
    private val coordinatorExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        _isThinking.value = false
        _isLoadingModels.value = false
        _isAnalyzingDemo.value = false
        _errorBanner.value = throwable.localizedMessage ?: "An unexpected error occurred."
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coordinatorExceptionHandler)

    val liveVoiceProvider: GeminiLiveVoiceProvider by lazy {
        GeminiLiveVoiceProvider(
            context = context,
            onExecuteDeviceCommand = { cmd ->
                executeVoiceRoutedCommand(cmd)
            },
            onInspectUserScreen = { question ->
                inspectUserScreenForLive(question)
            },
            onCheckWeather = { location, timeframe ->
                checkWeatherForConversation(location, timeframe)
            },
            onManageNotesTasks = { args ->
                handleManageNotesTasksArgs(args)
            },
            onRequestSkydiveFrame = { tier ->
                captureSkydiveLiveFrame(tier)
            },
            onSkydiveFrameStreamStats = { sentDelta, skippedDelta, pkg ->
                updateSkydiveFrameStats(sentDelta, skippedDelta, pkg)
            },
            onExecuteSkydiveAction = { args ->
                executeSkydiveActionFromTool(args)
            },
            onInspectSkydiveScreen = { reason ->
                inspectSkydiveScreenForTool(reason)
            },
            onSkydiveAnnotate = { args ->
                handleSkydiveAnnotateFromTool(args)
            },
            onVoiceSleepRequested = { reason ->
                enterVoiceSleepMode(reason)
            }
        )
    }

    val skydiveHudManager: SkydiveHudManager by lazy {
        SkydiveHudManager(
            appContext = context,
            statusFlow = skydiveStatus,
            annotationsFlow = skydiveAnnotations,
            cursorFlow = skydiveCursor,
            pendingApprovalFlow = pendingSkydiveApproval,
            onTogglePause = { toggleSkydivePause() },
            onToggleSpeedTier = { toggleSkydiveSpeedTier() },
            onSteerText = { text -> sendSkydiveTextSteer(text) },
            onApproveAction = { approvePendingSkydiveAction() },
            onDeclineAction = { rejectPendingSkydiveAction() },
            onSleepNova = { enterVoiceSleepMode("Sleep button tapped") },
            onStopSkydive = { stopSkydiveSession() }
        )
    }

    private val conversationDao = database.conversationDao()
    private val messageDao = database.messageDao()
    private val taskHistoryDao = database.taskHistoryDao()
    private val skillDao = database.skillDao()
    private val skillExecutionLogDao = database.skillExecutionLogDao()
    private val memoryDao = database.memoryDao()
    private val noteTaskDao = database.noteTaskDao()

    private val _activeConversationId = MutableStateFlow(-1L)
    val activeConversationId: StateFlow<Long> = _activeConversationId.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    private val _executionProgress = MutableStateFlow<String?>(null)
    val executionProgress: StateFlow<String?> = _executionProgress.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmationTask?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmationTask?> = _pendingConfirmation.asStateFlow()

    private val _overlayRunning = MutableStateFlow(false)
    val overlayRunning: StateFlow<Boolean> = _overlayRunning.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionHelper.snapshot(context))
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _hasApiKey = MutableStateFlow(secureKeyStore.hasConfiguredKey())
    val hasApiKey: StateFlow<Boolean> = _hasApiKey.asStateFlow()

    private val _isUsingCiKey = MutableStateFlow(secureKeyStore.isUsingBuildConfigKey())
    val isUsingCiKey: StateFlow<Boolean> = _isUsingCiKey.asStateFlow()

    private val _maskedKeyPreview = MutableStateFlow(secureKeyStore.getMaskedEffectiveKeyPreview())
    val maskedKeyPreview: StateFlow<String> = _maskedKeyPreview.asStateFlow()

    private val _hasGeminiKey = MutableStateFlow(secureKeyStore.hasGeminiApiKey())
    val hasGeminiKey: StateFlow<Boolean> = _hasGeminiKey.asStateFlow()

    private val _maskedGeminiKeyPreview = MutableStateFlow(secureKeyStore.getMaskedGeminiKeyPreview())
    val maskedGeminiKeyPreview: StateFlow<String> = _maskedGeminiKeyPreview.asStateFlow()

    private val _availableGroqModels = MutableStateFlow<List<String>>(emptyList())
    val availableGroqModels: StateFlow<List<String>> = _availableGroqModels.asStateFlow()

    private val _isLoadingModels = MutableStateFlow(false)
    val isLoadingModels: StateFlow<Boolean> = _isLoadingModels.asStateFlow()

    private val _modelsFetchError = MutableStateFlow<String?>(null)
    val modelsFetchError: StateFlow<String?> = _modelsFetchError.asStateFlow()

    private val _voiceModeOpen = MutableStateFlow(false)
    val voiceModeOpen: StateFlow<Boolean> = _voiceModeOpen.asStateFlow()

    private val _requestedVoiceTabJump = MutableStateFlow<Int?>(null)
    val requestedVoiceTabJump: StateFlow<Int?> = _requestedVoiceTabJump.asStateFlow()

    private var pendingStartLiveAfterMicGrant = false
    private var pendingStartWakeWordAfterMicGrant = false

    val wakeWordManager: WakeWordManager by lazy {
        WakeWordManager(
            context = context,
            settingsRepository = settingsRepository,
            liveVoiceProvider = liveVoiceProvider,
            textToSpeech = textToSpeech,
            startLiveConversationFromWake = { startLiveSessionFromWakeWord() },
            endLiveConversation = { endLiveVoice() },
            onWakeVisualFeedback = { isForeground ->
                triggerAvatarTapReaction()
                if (isForeground) {
                    _voiceModeOpen.value = true
                }
            },
            onRequestOpenVoiceUiIfForeground = {
                _voiceModeOpen.value = true
            }
        )
    }

    val wakeWordStatus: StateFlow<WakeWordStatusSnapshot> by lazy { wakeWordManager.status }

    val settings: StateFlow<NovaSettings> = settingsRepository.settingsFlow.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = NovaSettings()
    )

    val hasGeminiAuthConfigured: StateFlow<Boolean> = combine(
        _hasGeminiKey,
        settings
    ) { hasKey, s ->
        hasKey || GeminiLiveVoiceProvider.normalizeTokenEndpointUrl(s.geminiTokenEndpointUrl) != null
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = secureKeyStore.hasGeminiApiKey()
    )

    val liveVoiceState: StateFlow<LiveVoiceState> = liveVoiceProvider.liveVoiceState
    val voiceSessionMode: StateFlow<VoiceSessionMode> = liveVoiceProvider.sessionMode
    val liveTranscripts: StateFlow<List<VoiceTranscriptEntry>> = liveVoiceProvider.transcripts
    val translatorDetection: StateFlow<TranslatorDetectionState> = liveVoiceProvider.translatorDetection
    val liveConnectionDetail: StateFlow<String?> = liveVoiceProvider.connectionDetail
    val liveErrorMessage: StateFlow<String?> = liveVoiceProvider.errorMessage
    val liveActiveModel: StateFlow<String> = liveVoiceProvider.activeModel
    val isLiveMicMuted: StateFlow<Boolean> = liveVoiceProvider.isMicMuted
    val isLiveAutoMuted: StateFlow<Boolean> = liveVoiceProvider.isAutoMuted

    private val _skydiveStatus = MutableStateFlow(SkydiveStatusSnapshot())
    val skydiveStatus: StateFlow<SkydiveStatusSnapshot> = _skydiveStatus.asStateFlow()

    private val _skydiveAnnotations = MutableStateFlow<List<SkydiveAnnotation>>(emptyList())
    val skydiveAnnotations: StateFlow<List<SkydiveAnnotation>> = _skydiveAnnotations.asStateFlow()

    private val _skydiveCursor = MutableStateFlow(SkydiveCursorState())
    val skydiveCursor: StateFlow<SkydiveCursorState> = _skydiveCursor.asStateFlow()

    private val _pendingSkydiveApproval = MutableStateFlow<PendingSkydiveApproval?>(null)
    val pendingSkydiveApproval: StateFlow<PendingSkydiveApproval?> = _pendingSkydiveApproval.asStateFlow()

    @Volatile
    private var pendingSkydiveApprovalDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var isHostAppInForeground = true

    @Volatile
    private var overlayScreenInteractive = true

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
    val isListening: StateFlow<Boolean> = speechRecognizer.isListening
    val isSpeaking: StateFlow<Boolean> = textToSpeech.isSpeaking
    val partialTranscript: StateFlow<String> = speechRecognizer.partialText
    val voiceRmsLevel: StateFlow<Float> = combine(
        liveVoiceProvider.liveVoiceState,
        liveVoiceProvider.rmsLevel,
        speechRecognizer.rmsLevel
    ) { liveState, liveRms, sttRms ->
        if (liveState != LiveVoiceState.DISCONNECTED) liveRms else sttRms
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = 0f
    )
    val offlineSpeechStatus: StateFlow<OfflineSpeechStatus> = speechRecognizer.offlineStatus
    val offlineTtsAvailable: StateFlow<Boolean> = textToSpeech.offlineVoiceAvailable

    val conversations: StateFlow<List<ConversationEntity>> =
        conversationDao.observeConversations().stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val messages: StateFlow<List<MessageEntity>> = _activeConversationId
        .flatMapLatest { convId ->
            if (convId <= 0L) flowOf(emptyList()) else messageDao.observeMessages(convId)
        }
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val taskHistory: StateFlow<List<TaskHistoryEntity>> =
        taskHistoryDao.observeRecentTasks().stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val skills: StateFlow<List<SkillEntity>> =
        skillDao.observeAllSkills().stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val skillExecutionLogs: StateFlow<List<SkillExecutionLogEntity>> =
        skillExecutionLogDao.observeAllLogs().stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val memories: StateFlow<List<MemoryEntity>> =
        memoryDao.observeAllMemories().stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val notesAndTasks: StateFlow<List<NoteTaskEntity>> =
        noteTaskDao.observeAll().stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _pendingExternalAction = MutableStateFlow<PendingExternalAction?>(null)
    val pendingExternalAction: StateFlow<PendingExternalAction?> = _pendingExternalAction.asStateFlow()

    val demonstrationState: StateFlow<DemonstrationRecordingState> =
        demonstrationRecorder.recordingState
    val capturedDemonstrationSteps: StateFlow<List<DemonstratedInteraction>> =
        demonstrationRecorder.capturedSteps
    val liveWorkflowProgress: StateFlow<LiveWorkflowProgress?> =
        workflowEngine.liveProgress

    private val _isAnalyzingDemo = MutableStateFlow(false)
    val isAnalyzingDemo: StateFlow<Boolean> = _isAnalyzingDemo.asStateFlow()

    private val _synthesizedDraft = MutableStateFlow<Pair<String, WorkflowDefinition>?>(null)
    val synthesizedDraft: StateFlow<Pair<String, WorkflowDefinition>?> = _synthesizedDraft.asStateFlow()

    private val _pendingSkillParams = MutableStateFlow<PendingSkillParameterPrompt?>(null)
    val pendingSkillParams: StateFlow<PendingSkillParameterPrompt?> = _pendingSkillParams.asStateFlow()

    private val _pendingSkillConfirmation = MutableStateFlow<Triple<SkillEntity, WorkflowDefinition, Map<String, String>>?>(null)
    val pendingSkillConfirmation: StateFlow<Triple<SkillEntity, WorkflowDefinition, Map<String, String>>?> =
        _pendingSkillConfirmation.asStateFlow()

    private val _userAssistancePrompt = MutableStateFlow<UserAssistancePrompt?>(null)
    val userAssistancePrompt: StateFlow<UserAssistancePrompt?> = _userAssistancePrompt.asStateFlow()

    private val _avatarScreenCue = MutableStateFlow<AvatarScreenCue?>(null)
    val avatarScreenCue: StateFlow<AvatarScreenCue?> = _avatarScreenCue.asStateFlow()

    private val _overlayCenterScreen = MutableStateFlow<Offset?>(null)
    val overlayCenterScreen: StateFlow<Offset?> = _overlayCenterScreen.asStateFlow()

    private val _isOverlayDragging = MutableStateFlow(false)
    val isOverlayDragging: StateFlow<Boolean> = _isOverlayDragging.asStateFlow()

    private val _overlayDragDelta = MutableStateFlow(Offset.Zero)
    val overlayDragDelta: StateFlow<Offset> = _overlayDragDelta.asStateFlow()

    private val legacyAvatarState = combine(
        isListening,
        _isThinking,
        isSpeaking,
        isOnline,
        _errorBanner
    ) { listening, thinking, speaking, online, error ->
        when {
            listening -> NovaAvatarState.LISTENING
            thinking -> NovaAvatarState.THINKING
            speaking -> NovaAvatarState.SPEAKING
            !error.isNullOrBlank() -> NovaAvatarState.ERROR
            !online -> NovaAvatarState.OFFLINE
            else -> NovaAvatarState.IDLE
        }
    }

    val avatarState: StateFlow<NovaAvatarState> = combine(
        liveVoiceProvider.liveVoiceState,
        legacyAvatarState
    ) { liveState, fallbackState ->
        when (liveState) {
            LiveVoiceState.DISCONNECTED -> fallbackState
            LiveVoiceState.LISTENING -> NovaAvatarState.LISTENING
            LiveVoiceState.CONNECTING,
            LiveVoiceState.THINKING,
            LiveVoiceState.RECONNECTING -> NovaAvatarState.THINKING
            LiveVoiceState.SPEAKING -> NovaAvatarState.SPEAKING
            LiveVoiceState.ERROR -> NovaAvatarState.ERROR
            LiveVoiceState.PAUSED -> NovaAvatarState.IDLE
        }
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = NovaAvatarState.IDLE
    )

    init {
        scope.launch {
            ensureActiveConversation()
        }
        scope.launch {
            demonstrationRecorder.recordingState.collect {
                syncAccessibilityMonitoring()
            }
        }
        scope.launch {
            liveVoiceProvider.liveVoiceState.collect { state ->
                if (state == LiveVoiceState.DISCONNECTED) {
                    LiveVoiceForegroundService.stop(context)
                    resetSkydiveUiState()
                    skydiveHudManager.hideHud()
                }
            }
        }
        scope.launch {
            settings.collect { s ->
                val cur = _skydiveStatus.value
                val newTier = SkydiveSpeedTier.fromRaw(s.skydiveSpeedTier)
                if (cur.speedTier != newTier ||
                    cur.annotationsEnabled != s.skydiveAnnotationsEnabled ||
                    cur.cursorEnabled != s.skydiveCursorEnabled
                ) {
                    _skydiveStatus.value = cur.copy(
                        speedTier = newTier,
                        annotationsEnabled = s.skydiveAnnotationsEnabled,
                        cursorEnabled = s.skydiveCursorEnabled
                    )
                    if (!s.skydiveCursorEnabled) {
                        _skydiveCursor.value = SkydiveCursorState(visible = false, phase = SkydiveCursorPhase.HIDDEN)
                    }
                    liveVoiceProvider.updateSkydiveRuntimeConfig(newTier)
                }
            }
        }
        NovaAccessibilityService.onUserPhysicalInteraction = { reason ->
            if (voiceSessionMode.value == VoiceSessionMode.SKYDIVE_COPILOT &&
                _skydiveStatus.value.state in setOf(
                    SkydiveState.WATCHING,
                    SkydiveState.ACTING,
                    SkydiveState.GUIDING
                ) &&
                !_skydiveStatus.value.isPausedByUser
            ) {
                scope.launch {
                    pauseSkydiveForUserTakeover(reason)
                }
            }
        }
        NovaAccessibilityService.onServiceConnectedCallback = {
            scope.launch {
                refreshPermissions()
                syncAccessibilityMonitoring()
                syncSkydiveHudVisibility()
            }
        }
        NovaAccessibilityService.onServiceDisconnectedCallback = {
            scope.launch {
                skydiveHudManager.hideHud()
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = PermissionHelper.snapshot(context)
        speechRecognizer.refreshCapabilities()
        syncKeyState()
    }

    private fun syncKeyState() {
        _hasApiKey.value = secureKeyStore.hasConfiguredKey()
        _isUsingCiKey.value = secureKeyStore.isUsingBuildConfigKey()
        _maskedKeyPreview.value = secureKeyStore.getMaskedEffectiveKeyPreview()
        _hasGeminiKey.value = secureKeyStore.hasGeminiApiKey()
        _maskedGeminiKeyPreview.value = secureKeyStore.getMaskedGeminiKeyPreview()
    }

    fun refreshGroqModels() {
        val apiKey = secureKeyStore.getEffectiveGroqApiKey()
        if (apiKey.isBlank()) {
            _modelsFetchError.value = "Configure a Groq API key first to load your account's models."
            return
        }
        scope.launch {
            _isLoadingModels.value = true
            _modelsFetchError.value = null
            groqClient.fetchAvailableChatModels(apiKey)
                .onSuccess { models ->
                    _availableGroqModels.value = models
                }
                .onFailure { err ->
                    _modelsFetchError.value = err.localizedMessage ?: "Failed to load models from Groq."
                }
            _isLoadingModels.value = false
        }
    }

    fun setOverlayRunning(running: Boolean) {
        _overlayRunning.value = running
        if (!running) {
            _overlayCenterScreen.value = null
            _isOverlayDragging.value = false
            _overlayDragDelta.value = Offset.Zero
        }
        syncAccessibilityMonitoring()
    }

    fun setOverlayScreenInteractive(interactive: Boolean) {
        overlayScreenInteractive = interactive
        syncAccessibilityMonitoring()
    }

    private fun syncAccessibilityMonitoring() {
        val demoRecording = demonstrationRecorder.recordingState.value == DemonstrationRecordingState.RECORDING
        val overlayActive = _overlayRunning.value && overlayScreenInteractive
        val skydiveActive = voiceSessionMode.value == VoiceSessionMode.SKYDIVE_COPILOT &&
            liveVoiceState.value != LiveVoiceState.DISCONNECTED &&
            liveVoiceState.value != LiveVoiceState.PAUSED &&
            !_skydiveStatus.value.isPausedByUser
        NovaAccessibilityService.updateMonitoringState(
            demoRecording = demoRecording,
            avatarCuesEnabled = demoRecording || overlayActive,
            skydiveTakeoverEnabled = skydiveActive
        )
    }

    fun updateOverlayCenter(centerX: Float, centerY: Float) {
        _overlayCenterScreen.value = Offset(centerX, centerY)
    }

    fun setOverlayDragState(dragging: Boolean, deltaX: Float = 0f, deltaY: Float = 0f) {
        _isOverlayDragging.value = dragging
        _overlayDragDelta.value = if (dragging) Offset(deltaX, deltaY) else Offset.Zero
    }

    fun emitAvatarScreenCue(cue: AvatarScreenCue) {
        // React to live screen gestures whenever Demonstration Mode is recording or overlay is visible on an awake screen
        if (demonstrationRecorder.recordingState.value == DemonstrationRecordingState.RECORDING ||
            (_overlayRunning.value && overlayScreenInteractive)
        ) {
            _avatarScreenCue.value = cue
        }
    }

    fun triggerAvatarTapReaction() {
        _avatarScreenCue.value = AvatarScreenCue(
            id = System.nanoTime(),
            type = AvatarCueType.HAPPY_TAP
        )
    }

    fun dismissError() {
        _errorBanner.value = null
    }

    fun interruptSpeech() {
        textToSpeech.stop()
    }

    fun toggleVoiceInput() {
        if (isListening.value) {
            speechRecognizer.stopListening()
            wakeWordManager.resumeStandbyIfNeeded()
            return
        }

        // Interrupt any active spoken response immediately when the user wants to speak.
        if (isSpeaking.value) {
            textToSpeech.stop()
        }
        _errorBanner.value = null
        wakeWordManager.pauseStandbyForManualVoiceSession()

        val currentSettings = settings.value
        speechRecognizer.startListening(
            preferOffline = currentSettings.preferOfflineSpeech,
            isOnline = isOnline.value,
            onFinalResult = { transcript ->
                wakeWordManager.resumeStandbyIfNeeded()
                submitUserMessage(transcript)
            },
            onError = { errMsg ->
                wakeWordManager.resumeStandbyIfNeeded()
                _errorBanner.value = errMsg
            }
        )
    }

    fun startNewConversation() {
        scope.launch {
            val now = System.currentTimeMillis()
            val id = conversationDao.insertConversation(
                ConversationEntity(
                    title = "New Conversation",
                    createdAt = now,
                    updatedAt = now
                )
            )
            _activeConversationId.value = id
            settingsRepository.setActiveConversationId(id)
            insertWelcomeMessageIfEmpty(id)
        }
    }

    fun selectConversation(conversationId: Long) {
        scope.launch {
            _activeConversationId.value = conversationId
            settingsRepository.setActiveConversationId(conversationId)
        }
    }

    fun deleteConversation(conversationId: Long) {
        scope.launch {
            conversationDao.deleteConversation(conversationId)
            if (_activeConversationId.value == conversationId) {
                val next = conversationDao.getLatestConversation()
                if (next != null) {
                    _activeConversationId.value = next.id
                    settingsRepository.setActiveConversationId(next.id)
                } else {
                    startNewConversation()
                }
            }
        }
    }

    fun saveApiKey(key: String) {
        secureKeyStore.saveGroqApiKey(key)
        syncKeyState()
        _errorBanner.value = null
        _modelsFetchError.value = null
    }

    fun clearApiKey() {
        secureKeyStore.clearGroqApiKey()
        syncKeyState()
        _modelsFetchError.value = null
    }

    fun saveGeminiApiKey(key: String) {
        secureKeyStore.saveGeminiApiKey(key)
        syncKeyState()
    }

    fun clearGeminiApiKey() {
        secureKeyStore.clearGeminiApiKey()
        syncKeyState()
    }

    suspend fun testGeminiTokenEndpoint(url: String): Result<String> {
        return liveVoiceProvider.testTokenEndpoint(url)
    }

    // --- Real-Time Speech-to-Speech Voice Mode & Two-Way Live Translator ---

    fun requestTabJump(tabIndex: Int) {
        if (tabIndex in 0..4) {
            _requestedVoiceTabJump.value = tabIndex
        }
    }

    fun consumeRequestedTabJump() {
        _requestedVoiceTabJump.value = null
    }

    fun attachToActiveVoiceUi() {
        if (liveVoiceState.value != LiveVoiceState.DISCONNECTED || wakeWordManager.isHandsFreeWakeSessionActive()) {
            _voiceModeOpen.value = true
        } else {
            openVoiceMode(VoiceSessionMode.COMPANION)
        }
    }

    fun toggleWakeWordStandby(enabled: Boolean) {
        if (!enabled) {
            pendingStartWakeWordAfterMicGrant = false
            wakeWordManager.stopWakeWordStandby()
            return
        }
        refreshPermissions()
        if (!_permissions.value.microphoneGranted) {
            pendingStartWakeWordAfterMicGrant = true
            wakeWordManager.startWakeWordStandby()
            return
        }
        pendingStartWakeWordAfterMicGrant = false
        wakeWordManager.startWakeWordStandby()
    }

    fun requestWakeWordStandbyAfterPermissionPrompt() {
        pendingStartWakeWordAfterMicGrant = true
    }

    fun setWakeWordSensitivity(sensitivity: WakeWordSensitivity) {
        scope.launch {
            settingsRepository.setWakeWordSensitivity(sensitivity)
        }
    }

    fun setWakeWordConversationTimeoutSec(seconds: Int) {
        scope.launch {
            settingsRepository.setWakeWordConversationTimeoutSec(seconds)
        }
    }

    fun setWakeWordReturnToStandby(enabled: Boolean) {
        scope.launch {
            settingsRepository.setWakeWordReturnToStandby(enabled)
        }
    }

    fun setWakeWordSpeakClosingAck(enabled: Boolean) {
        scope.launch {
            settingsRepository.setWakeWordSpeakClosingAck(enabled)
        }
    }

    fun onHostAppForegrounded() {
        isHostAppInForeground = true
        wakeWordManager.setAppForeground(true)
        refreshPermissions()
        scope.launch {
            wakeWordManager.ensureStandbyHealthyOnForeground()
            syncSkydiveHudVisibility()
        }
    }

    fun onMicrophonePermissionResult(granted: Boolean) {
        refreshPermissions()
        if (!granted) {
            pendingStartLiveAfterMicGrant = false
            pendingStartWakeWordAfterMicGrant = false
            wakeWordManager.resumeStandbyIfNeeded()
            return
        }
        val shouldStartWake = pendingStartWakeWordAfterMicGrant
        pendingStartWakeWordAfterMicGrant = false

        if (pendingStartLiveAfterMicGrant || _voiceModeOpen.value) {
            pendingStartLiveAfterMicGrant = false
            if (shouldStartWake) {
                scope.launch { settingsRepository.setWakeWordEnabled(true) }
            }
            startOrResumeLiveVoice()
        } else if (shouldStartWake) {
            wakeWordManager.startWakeWordStandby()
        } else {
            toggleVoiceInput()
        }
    }

    fun openVoiceMode(mode: VoiceSessionMode = VoiceSessionMode.COMPANION) {
        speechRecognizer.stopListening()
        textToSpeech.stop()
        _errorBanner.value = null
        wakeWordManager.pauseStandbyForManualVoiceSession()
        _voiceModeOpen.value = true

        refreshPermissions()
        val hasMic = _permissions.value.microphoneGranted
        if (!hasMic) {
            pendingStartLiveAfterMicGrant = true
            return
        }
        startLiveSession(mode = mode, resetTranscripts = liveVoiceState.value == LiveVoiceState.DISCONNECTED)
        scope.launch { syncSkydiveHudVisibility() }
    }

    fun closeVoiceMode() {
        pendingStartLiveAfterMicGrant = false
        endLiveVoice()
        _voiceModeOpen.value = false
    }

    fun startOrResumeLiveVoice() {
        refreshPermissions()
        if (!_permissions.value.microphoneGranted) {
            pendingStartLiveAfterMicGrant = true
            return
        }
        wakeWordManager.pauseStandbyForManualVoiceSession()
        if (liveVoiceState.value == LiveVoiceState.PAUSED) {
            liveVoiceProvider.resumeSession()
        } else {
            startLiveSession(
                mode = voiceSessionMode.value,
                resetTranscripts = liveVoiceState.value == LiveVoiceState.DISCONNECTED
            )
        }
    }

    fun pauseLiveVoice() {
        liveVoiceProvider.pauseSession()
        LiveVoiceForegroundService.stop(context)
    }

    fun resumeLiveVoice() {
        scope.launch {
            ensureLiveBackgroundServiceIfNeeded(settings.value, voiceSessionMode.value)
            liveVoiceProvider.resumeSession()
        }
    }

    fun interruptLiveVoice() {
        liveVoiceProvider.interruptResponse()
    }

    fun setLiveMicMuted(muted: Boolean) {
        liveVoiceProvider.setMicMuted(muted)
    }

    fun toggleLiveMicMuted() {
        liveVoiceProvider.toggleMicMuted()
    }

    fun setVoiceAutoMuteOnPause(enabled: Boolean) {
        liveVoiceProvider.setAutoMuteEnabled(enabled)
        scope.launch {
            settingsRepository.setVoiceAutoMuteOnPause(enabled)
        }
    }

    fun setKeepVoiceActiveInBackground(enabled: Boolean) {
        scope.launch {
            settingsRepository.setKeepVoiceActiveInBackground(enabled)
            if (!enabled) {
                LiveVoiceForegroundService.stop(context)
            } else if (liveVoiceState.value != LiveVoiceState.DISCONNECTED &&
                liveVoiceState.value != LiveVoiceState.PAUSED
            ) {
                ensureLiveBackgroundServiceIfNeeded(settings.value.copy(keepVoiceActiveInBackground = true), voiceSessionMode.value)
            }
        }
    }

    fun switchVoiceSessionMode(mode: VoiceSessionMode) {
        if (voiceSessionMode.value == mode && liveVoiceState.value != LiveVoiceState.DISCONNECTED) return
        if (mode != VoiceSessionMode.SKYDIVE_COPILOT) {
            resetSkydiveUiState()
            scope.launch { skydiveHudManager.hideHud() }
        }
        startLiveSession(mode = mode, resetTranscripts = true)
    }

    fun updateTranslatorLanguages(myLanguage: SupportedLanguage, otherLanguage: SupportedLanguage) {
        scope.launch {
            settingsRepository.setTranslatorMyLanguage(myLanguage.code)
            settingsRepository.setTranslatorOtherLanguage(otherLanguage.code)
            if (liveVoiceState.value != LiveVoiceState.DISCONNECTED &&
                voiceSessionMode.value == VoiceSessionMode.LIVE_TRANSLATOR
            ) {
                restartLiveWithLatestSettings()
            }
        }
    }

    fun swapTranslatorLanguages() {
        scope.launch {
            val s = settingsRepository.settingsFlow.first()
            val curMy = SupportedLanguage.fromCode(s.translatorMyLanguage)
            val curOther = SupportedLanguage.fromCode(s.translatorOtherLanguage)
            val nextMy = if (curOther == SupportedLanguage.AUTO) SupportedLanguage.ENGLISH else curOther
            val nextOther = if (curMy == SupportedLanguage.AUTO) SupportedLanguage.FRENCH else curMy
            settingsRepository.setTranslatorMyLanguage(nextMy.code)
            settingsRepository.setTranslatorOtherLanguage(nextOther.code)
            if (liveVoiceState.value != LiveVoiceState.DISCONNECTED &&
                voiceSessionMode.value == VoiceSessionMode.LIVE_TRANSLATOR
            ) {
                restartLiveWithLatestSettings()
            }
        }
    }

    fun toggleTranslatorAutoDetect(enabled: Boolean) {
        scope.launch {
            settingsRepository.setTranslatorAutoDetect(enabled)
            if (liveVoiceState.value != LiveVoiceState.DISCONNECTED &&
                voiceSessionMode.value == VoiceSessionMode.LIVE_TRANSLATOR
            ) {
                restartLiveWithLatestSettings()
            }
        }
    }

    fun setLiveAudioOutputMode(mode: LiveAudioOutputMode) {
        scope.launch {
            settingsRepository.setVoiceAudioOutputMode(mode.name)
            liveVoiceProvider.updateAudioOutputMode(mode)
        }
    }

    fun onHostAppBackgrounded() {
        isHostAppInForeground = false
        wakeWordManager.setAppForeground(false)
        val state = liveVoiceState.value
        val mode = voiceSessionMode.value

        // Skydive Co-Pilot MUST stay alive across third-party apps and show its floating HUD + cursor immediately
        if (mode == VoiceSessionMode.SKYDIVE_COPILOT &&
            state != LiveVoiceState.DISCONNECTED &&
            state != LiveVoiceState.PAUSED
        ) {
            scope.launch {
                if (!LiveVoiceForegroundService.isRunningOrStarting()) {
                    ensureLiveBackgroundServiceIfNeeded(settings.value, mode)
                }
                syncSkydiveHudVisibility()
            }
            return
        }

        if (wakeWordManager.isHandsFreeWakeSessionActive()) {
            // Preserve hands-free "Hey Nova" Gemini Live sessions running across apps
            return
        }

        val canStayAliveAcrossApps = mode == VoiceSessionMode.COMPANION &&
            (LiveVoiceForegroundService.isRunningOrStarting() ||
                (settings.value.keepVoiceActiveInBackground && WakeWordService.getActiveService() != null))
        if (canStayAliveAcrossApps && state != LiveVoiceState.DISCONNECTED && state != LiveVoiceState.PAUSED) {
            return
        }
        if (state != LiveVoiceState.DISCONNECTED && state != LiveVoiceState.PAUSED) {
            liveVoiceProvider.pauseSession("Paused automatically while Nova is in the background")
        }
    }

    fun endLiveVoice() {
        val snapshotTranscripts = liveTranscripts.value
        val modeSnapshot = voiceSessionMode.value
        liveVoiceProvider.endSession()
        LiveVoiceForegroundService.stop(context)
        resetSkydiveUiState()
        syncAccessibilityMonitoring()
        scope.launch { skydiveHudManager.hideHud() }

        if ((modeSnapshot == VoiceSessionMode.COMPANION || modeSnapshot == VoiceSessionMode.SKYDIVE_COPILOT) &&
            snapshotTranscripts.isNotEmpty()
        ) {
            scope.launch {
                val convId = ensureActiveConversation()
                val mergedTurns = mutableListOf<Pair<VoiceTranscriptSpeaker, String>>()
                for (entry in snapshotTranscripts) {
                    if (entry.speaker == VoiceTranscriptSpeaker.SYSTEM || entry.text.isBlank()) continue
                    val clean = entry.text.trim()
                    if (mergedTurns.isNotEmpty() && mergedTurns.last().first == entry.speaker) {
                        val last = mergedTurns.removeAt(mergedTurns.lastIndex)
                        mergedTurns += last.first to "${last.second} $clean".trim()
                    } else {
                        mergedTurns += entry.speaker to clean
                    }
                }
                val recap = mergedTurns
                    .takeLast(6)
                    .joinToString("\n") { (speaker, text) ->
                        val prefix = if (speaker == VoiceTranscriptSpeaker.USER) "You" else "Nova"
                        "$prefix: $text"
                    }
                if (recap.isNotBlank()) {
                    recordAssistantReply(
                        conversationId = convId,
                        text = recap,
                        isOffline = false,
                        actionSummary = if (modeSnapshot == VoiceSessionMode.SKYDIVE_COPILOT) {
                            "Skydive Co-Pilot Session"
                        } else {
                            "Live Voice Session"
                        }
                    )
                }
            }
        }
    }

    // --- ChatGPT Skydive-Style Live Audio-Visual Screen Co-Pilot Controls ---

    fun launchSkydiveOverOtherApps(minimizeNovaUi: Boolean = true) {
        refreshPermissions()
        val canWatchOverApps = _permissions.value.accessibilityEnabled
        // Only minimize Nova to Home if Nova itself is currently in the foreground.
        // If the user is already inside another app (e.g. ColorNote, WhatsApp, Chrome),
        // NEVER press Home — keep their current app open and attach the Skydive HUD right over it!
        val shouldMinimizeToHome = minimizeNovaUi && isHostAppInForeground &&
            _permissions.value.microphoneGranted && canWatchOverApps
        _voiceModeOpen.value = if (canWatchOverApps && _permissions.value.microphoneGranted) false else true
        if (!_permissions.value.microphoneGranted) {
            pendingStartLiveAfterMicGrant = true
            _voiceModeOpen.value = true
            return
        }
        startLiveSession(mode = VoiceSessionMode.SKYDIVE_COPILOT, resetTranscripts = false)
        scope.launch {
            if (canWatchOverApps) {
                skydiveHudManager.showHudIfPermitted()
            }
            if (shouldMinimizeToHome) {
                NovaAccessibilityService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            }
        }
    }

    fun minimizeVoiceModeToSkydiveOverlay() {
        _voiceModeOpen.value = false
        scope.launch {
            skydiveHudManager.showHudIfPermitted()
            NovaAccessibilityService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        }
    }

    fun toggleSkydivePause() {
        if (_skydiveStatus.value.isPausedByUser) {
            resumeSkydiveFromTakeover()
        } else {
            pauseSkydiveForUserTakeover("Paused manually")
        }
    }

    fun pauseSkydiveForUserTakeover(reason: String) {
        pendingSkydiveApprovalDeferred?.complete(false)
        pendingSkydiveApprovalDeferred = null
        _pendingSkydiveApproval.value = null
        liveVoiceProvider.setSkydiveVideoPaused(true)
        _skydiveStatus.value = _skydiveStatus.value.copy(
            state = SkydiveState.PAUSED_USER_TAKEOVER,
            isPausedByUser = true,
            caption = "$reason — You're in control"
        )
        syncAccessibilityMonitoring()
    }

    fun resumeSkydiveFromTakeover() {
        liveVoiceProvider.setSkydiveVideoPaused(false)
        _skydiveStatus.value = _skydiveStatus.value.copy(
            state = SkydiveState.WATCHING,
            isPausedByUser = false,
            caption = "Watching your screen live"
        )
        syncAccessibilityMonitoring()
    }

    fun setSkydiveSpeedTier(tier: SkydiveSpeedTier) {
        scope.launch {
            settingsRepository.setSkydiveSpeedTier(tier)
            liveVoiceProvider.updateSkydiveRuntimeConfig(tier)
            _skydiveStatus.value = _skydiveStatus.value.copy(speedTier = tier)
        }
    }

    fun toggleSkydiveSpeedTier() {
        val next = if (_skydiveStatus.value.speedTier == SkydiveSpeedTier.BALANCED) {
            SkydiveSpeedTier.TURBO
        } else {
            SkydiveSpeedTier.BALANCED
        }
        setSkydiveSpeedTier(next)
    }

    fun setSkydiveAnnotationsEnabled(enabled: Boolean) {
        scope.launch {
            settingsRepository.setSkydiveAnnotationsEnabled(enabled)
            _skydiveStatus.value = _skydiveStatus.value.copy(annotationsEnabled = enabled)
            if (!enabled) {
                _skydiveAnnotations.value = emptyList()
            }
        }
    }

    fun setSkydiveCursorEnabled(enabled: Boolean) {
        scope.launch {
            settingsRepository.setSkydiveCursorEnabled(enabled)
            _skydiveStatus.value = _skydiveStatus.value.copy(cursorEnabled = enabled)
            if (!enabled) {
                _skydiveCursor.value = SkydiveCursorState(visible = false, phase = SkydiveCursorPhase.HIDDEN)
            } else if (voiceSessionMode.value == VoiceSessionMode.SKYDIVE_COPILOT &&
                liveVoiceState.value != LiveVoiceState.DISCONNECTED
            ) {
                _skydiveCursor.value = _skydiveCursor.value.copy(
                    visible = true,
                    phase = SkydiveCursorPhase.IDLE,
                    label = "Ready",
                    actionToken = System.nanoTime()
                )
            }
        }
    }

    fun setVoiceSleepPhrase(phrase: String) {
        val clean = phrase.trim().take(40).ifBlank { "Nova sleep" }
        scope.launch {
            settingsRepository.setVoiceSleepPhrase(clean)
        }
    }

    /**
     * Voice-activated Sleep Mode ("Nova sleep", "Sleep Nova", or Sleep button):
     * Immediately halts Gemini Live listening/processing, dismisses Skydive HUD & cursor,
     * and returns cleanly to offline low-power "Hey Nova" wake-word standby until woken again.
     */
    fun enterVoiceSleepMode(reason: String = "Voice sleep command") {
        speechRecognizer.stopListening()
        pendingStartLiveAfterMicGrant = false
        _voiceModeOpen.value = false
        resetSkydiveUiState()
        syncAccessibilityMonitoring()
        scope.launch {
            skydiveHudManager.hideHud()
        }
        wakeWordManager.enterVoiceSleepMode(spokenConfirmation = true)
    }

    fun sendSkydiveTextSteer(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (SleepCommandDetector.isSleepCommand(clean, settings.value.voiceSleepPhrase)) {
            enterVoiceSleepMode("Sleep command entered")
            return
        }
        if (_skydiveStatus.value.isPausedByUser) {
            resumeSkydiveFromTakeover()
        }
        liveVoiceProvider.sendTextSteerMessage(clean)
        _skydiveStatus.value = _skydiveStatus.value.copy(caption = "Redirecting: ${clean.take(48)}")
    }

    fun approvePendingSkydiveAction() {
        pendingSkydiveApprovalDeferred?.complete(true)
        pendingSkydiveApprovalDeferred = null
        _pendingSkydiveApproval.value = null
    }

    fun rejectPendingSkydiveAction() {
        pendingSkydiveApprovalDeferred?.complete(false)
        pendingSkydiveApprovalDeferred = null
        _pendingSkydiveApproval.value = null
        pauseSkydiveForUserTakeover("Action declined")
    }

    fun stopSkydiveSession() {
        endLiveVoice()
        _voiceModeOpen.value = false
    }

    private fun resetSkydiveUiState() {
        pendingSkydiveApprovalDeferred?.complete(false)
        pendingSkydiveApprovalDeferred = null
        _pendingSkydiveApproval.value = null
        _skydiveAnnotations.value = emptyList()
        _skydiveCursor.value = SkydiveCursorState(visible = false, phase = SkydiveCursorPhase.HIDDEN)
        _skydiveStatus.value = SkydiveStatusSnapshot(
            state = SkydiveState.INACTIVE,
            speedTier = SkydiveSpeedTier.fromRaw(settings.value.skydiveSpeedTier),
            annotationsEnabled = settings.value.skydiveAnnotationsEnabled,
            cursorEnabled = settings.value.skydiveCursorEnabled
        )
    }

    private suspend fun syncSkydiveHudVisibility() {
        val skydiveActive = voiceSessionMode.value == VoiceSessionMode.SKYDIVE_COPILOT &&
            liveVoiceState.value != LiveVoiceState.DISCONNECTED
        val shouldShowFloatingHud = skydiveActive && (!_voiceModeOpen.value || !isHostAppInForeground)
        if (shouldShowFloatingHud) {
            skydiveHudManager.showHudIfPermitted()
        } else if (!skydiveActive) {
            skydiveHudManager.hideHud()
        } else {
            // Inside full-screen VoiceModeScreen on foreground: hide pill cleanly so UI isn't duplicated
            skydiveHudManager.hideHud()
        }
    }

    private suspend fun captureSkydiveLiveFrame(tier: SkydiveSpeedTier): SkydiveCapturedFrame? {
        val accessibility = NovaAccessibilityService.instance ?: return null
        val captured = accessibility.captureSkydiveFrame(
            maxDimensionPx = tier.maxDimensionPx,
            jpegQuality = tier.jpegQuality,
            includeSummary = false
        )
        return SkydiveCapturedFrame(
            jpegBase64 = captured.visualJpegBase64,
            frameHash = captured.frameHash,
            activePackage = captured.activePackage,
            isRateLimited = captured.isRateLimited,
            error = captured.screenshotError
        )
    }

    private fun updateSkydiveFrameStats(sentDelta: Int, skippedDelta: Int, pkg: String?) {
        val cur = _skydiveStatus.value
        val shortPkg = pkg?.substringAfterLast('.')?.takeIf { it.isNotBlank() } ?: cur.activePackageShort
        _skydiveStatus.value = cur.copy(
            framesSent = cur.framesSent + sentDelta,
            framesSkippedDuplicate = cur.framesSkippedDuplicate + skippedDelta,
            activePackageShort = shortPkg
        )
    }

    private suspend fun inspectSkydiveScreenForTool(reason: String?): SkydiveActionOutcome {
        val accessibility = NovaAccessibilityService.instance
            ?: return SkydiveActionOutcome(
                toolResponseText = "Nova Accessibility Service isn't enabled yet. Ask the user to enable Nova UI Automation in Setup -> Accessibility Service.",
                noticeLabel = "Accessibility needed"
            )
        val tier = _skydiveStatus.value.speedTier
        val captured = accessibility.captureSkydiveFrame(
            maxDimensionPx = tier.maxDimensionPx,
            jpegQuality = tier.jpegQuality,
            includeSummary = true
        )
        val shortPkg = captured.activePackage?.substringAfterLast('.') ?: _skydiveStatus.value.activePackageShort
        if (!_skydiveStatus.value.isPausedByUser) {
            _skydiveStatus.value = _skydiveStatus.value.copy(
                activePackageShort = shortPkg,
                caption = reason?.takeIf { it.isNotBlank() }?.take(44) ?: "Inspecting screen elements"
            )
        }
        val toolMsg = buildString {
            append("Fresh screen inspection complete (${captured.indexedElements.size} indexed controls).")
            if (captured.visualJpegBase64 != null) {
                append(" Fresh live screenshot attached.")
            }
            if (!captured.screenSummary.isNullOrBlank()) {
                append("\n")
                append(captured.screenSummary.take(2600))
            }
        }
        return SkydiveActionOutcome(
            toolResponseText = toolMsg,
            freshFrameBase64 = captured.visualJpegBase64,
            noticeLabel = "Inspected screen ($shortPkg)"
        )
    }

    private suspend fun executeSkydiveActionFromTool(args: Map<String, String>): SkydiveActionOutcome {
        val primaryAction = SkydiveEngineHelper.parseSkydiveActionArgs(args)
        if (_skydiveStatus.value.isPausedByUser) {
            return SkydiveActionOutcome(
                toolResponseText = "Skydive is paused because the user took manual control. Wait for them to resume or ask you to continue.",
                noticeLabel = "Paused (user in control)"
            )
        }

        val accessibility = NovaAccessibilityService.instance
            ?: return SkydiveActionOutcome(
                toolResponseText = "Nova Accessibility Service isn't enabled yet. Ask the user to enable Nova UI Automation in Setup -> Accessibility Service.",
                noticeLabel = "Accessibility needed"
            )

        // Ensure the floating HUD + AI mouse cursor are active when acting over third-party apps
        if (voiceSessionMode.value == VoiceSessionMode.SKYDIVE_COPILOT &&
            (!_voiceModeOpen.value || !isHostAppInForeground)
        ) {
            skydiveHudManager.showHudIfPermitted()
        }

        val batchSteps = SkydiveEngineHelper.parseBatchSteps(primaryAction.stepsJson)
        val stepsToRun = if (batchSteps.isNotEmpty()) batchSteps else listOf(primaryAction)

        val stepSummaries = mutableListOf<String>()
        var allSucceeded = true
        var lastCaption = primaryAction.caption ?: "Executing screen action"

        for ((idx, step) in stepsToRun.withIndex()) {
            if (_skydiveStatus.value.isPausedByUser) {
                stepSummaries += "Stopped before step ${idx + 1} because user paused Skydive."
                allSucceeded = false
                break
            }

            // Human-in-the-loop safety checkpoint on high-stakes targets
            val safety = SkydiveSafetyGuard.evaluate(step)
            if (safety.requiresApproval) {
                val approvalId = "safe_${System.nanoTime()}"
                val deferred = CompletableDeferred<Boolean>()
                pendingSkydiveApprovalDeferred?.complete(false)
                pendingSkydiveApprovalDeferred = deferred
                _pendingSkydiveApproval.value = PendingSkydiveApproval(
                    id = approvalId,
                    title = safety.title,
                    reason = safety.reason,
                    actionSummary = step.caption ?: step.targetText ?: step.action.name,
                    action = step
                )
                _skydiveStatus.value = _skydiveStatus.value.copy(
                    state = SkydiveState.AWAITING_SAFETY_APPROVAL,
                    caption = safety.title
                )
                skydiveHudManager.showHudIfPermitted()

                val approved = withTimeoutOrNull(45_000L) { deferred.await() } ?: false
                _pendingSkydiveApproval.value = null
                if (pendingSkydiveApprovalDeferred === deferred) {
                    pendingSkydiveApprovalDeferred = null
                }
                if (!approved) {
                    _skydiveStatus.value = _skydiveStatus.value.copy(
                        state = SkydiveState.PAUSED_USER_TAKEOVER,
                        isPausedByUser = true,
                        caption = "Waiting on user approval"
                    )
                    settleCursorIdle()
                    return SkydiveActionOutcome(
                        toolResponseText = "The user did not approve this sensitive action (${safety.title}). Do not retry it unless they explicitly confirm.",
                        noticeLabel = "Action declined by safety check"
                    )
                }
            }

            val stepCaption = formatSkydiveCaption(step)
            lastCaption = stepCaption
            _skydiveStatus.value = _skydiveStatus.value.copy(
                state = SkydiveState.ACTING,
                caption = if (stepsToRun.size > 1) "(${idx + 1}/${stepsToRun.size}) $stepCaption" else stepCaption
            )

            val (ok, detail) = runSingleSkydiveStep(accessibility, step, stepCaption)
            if (!ok) allSucceeded = false
            stepSummaries += if (stepsToRun.size > 1) {
                "Step ${idx + 1}: ${if (ok) "OK" else "Retry needed"} — $detail"
            } else {
                if (ok) "Succeeded: $detail." else "Action may not have registered: $detail."
            }

            // Brief settle pause between chained batch steps (and refresh element index for subsequent steps)
            if (idx < stepsToRun.lastIndex) {
                val betweenDelay = when (step.action) {
                    SkydiveActionType.OPEN_APP -> 240L
                    SkydiveActionType.TYPE_TEXT -> 260L
                    else -> 280L
                }
                delay(betweenDelay)
                if (!ok) {
                    // Stop batch early so model can inspect fresh screen and adapt
                    break
                }
                accessibility.captureIndexedUiElements(maxElements = 45)
            }
        }

        val tier = _skydiveStatus.value.speedTier
        delay(tier.postActionDelayMs)
        settleCursorIdle()

        // Capture fresh visual frame + indexed UI element map immediately after action(s) complete
        val refreshed = accessibility.captureSkydiveFrame(
            maxDimensionPx = tier.maxDimensionPx,
            jpegQuality = tier.jpegQuality,
            includeSummary = true
        )

        if (!_skydiveStatus.value.isPausedByUser) {
            _skydiveStatus.value = _skydiveStatus.value.copy(
                state = SkydiveState.WATCHING,
                caption = lastCaption,
                activePackageShort = refreshed.activePackage?.substringAfterLast('.') ?: _skydiveStatus.value.activePackageShort
            )
        }

        val toolMsg = buildString {
            append(stepSummaries.joinToString("\n"))
            if (refreshed.visualJpegBase64 != null) {
                append("\nFresh live screenshot attached (${refreshed.indexedElements.size} indexed controls).")
            }
            if (!refreshed.screenSummary.isNullOrBlank()) {
                append("\n")
                append(refreshed.screenSummary.take(2600))
            }
            if (allSucceeded) {
                append("\nContinue immediately with the next required step if the user's goal isn't fully finished yet.")
            } else {
                append("\nInspect the fresh indexed UI map above and retry using the exact elementId or coordinates.")
            }
        }

        return SkydiveActionOutcome(
            toolResponseText = toolMsg,
            freshFrameBase64 = refreshed.visualJpegBase64,
            noticeLabel = lastCaption
        )
    }

    private fun formatSkydiveCaption(action: SkydiveScreenAction): String {
        return action.caption ?: when (action.action) {
            SkydiveActionType.TAP -> "Clicking ${action.targetText ?: action.elementId?.let { "element #$it" } ?: "target"}"
            SkydiveActionType.DOUBLE_TAP -> "Double-clicking target"
            SkydiveActionType.LONG_PRESS -> "Long-pressing target"
            SkydiveActionType.TYPE_TEXT -> "Typing \"${action.text?.take(24).orEmpty()}\""
            SkydiveActionType.SCROLL -> {
                val dist = action.distance?.takeIf { it != "medium" }?.let { "$it " }.orEmpty()
                val rep = if (action.repeat > 1) " x${action.repeat}" else ""
                "Scrolling ${dist}${action.direction?.lowercase() ?: "down"}$rep"
            }
            SkydiveActionType.SCROLL_TO_TEXT -> "Finding \"${(action.targetText ?: action.text).orEmpty().take(24)}\""
            SkydiveActionType.SWIPE -> "Dragging across screen"
            SkydiveActionType.OPEN_APP -> "Opening ${action.appName ?: "app"}"
            SkydiveActionType.PRESS_BACK -> "Navigating back"
            SkydiveActionType.PRESS_HOME -> "Going to Home screen"
            SkydiveActionType.WAIT -> "Waiting for screen update"
        }
    }

    private suspend fun runSingleSkydiveStep(
        accessibility: NovaAccessibilityService,
        action: SkydiveScreenAction,
        stepCaption: String
    ): Pair<Boolean, String> {
        return when (action.action) {
            SkydiveActionType.TAP -> {
                val target = accessibility.resolveTargetNorm(
                    elementId = action.elementId,
                    xNorm = action.xNorm,
                    yNorm = action.yNorm,
                    targetText = action.targetText,
                    targetViewId = action.targetViewId
                )
                if (target != null) {
                    animateCursorTo(target.first, target.second, SkydiveCursorPhase.CLICKING, stepCaption)
                    emitEphemeralTapRipple(target.first, target.second, action.caption)
                }
                val res = accessibility.clickSmartElement(
                    elementId = action.elementId,
                    xNorm = action.xNorm,
                    yNorm = action.yNorm,
                    targetText = action.targetText,
                    targetViewId = action.targetViewId
                )
                if (res.resolvedXNorm != null && res.resolvedYNorm != null && target == null) {
                    animateCursorTo(res.resolvedXNorm, res.resolvedYNorm, SkydiveCursorPhase.CLICKING, stepCaption, glideDelayMs = 90L)
                }
                res.success to res.detail
            }

            SkydiveActionType.DOUBLE_TAP -> {
                val target = accessibility.resolveTargetNorm(
                    elementId = action.elementId,
                    xNorm = action.xNorm,
                    yNorm = action.yNorm,
                    targetText = action.targetText,
                    targetViewId = action.targetViewId
                ) ?: (500f to 500f)
                animateCursorTo(target.first, target.second, SkydiveCursorPhase.DOUBLE_CLICKING, stepCaption)
                emitEphemeralTapRipple(target.first, target.second, action.caption)
                val ok = accessibility.dispatchDoubleTapNorm(target.first, target.second)
                ok to "Double-clicked (${target.first.toInt()}, ${target.second.toInt()})"
            }

            SkydiveActionType.LONG_PRESS -> {
                val target = accessibility.resolveTargetNorm(
                    elementId = action.elementId,
                    xNorm = action.xNorm,
                    yNorm = action.yNorm,
                    targetText = action.targetText,
                    targetViewId = action.targetViewId
                ) ?: (500f to 500f)
                animateCursorTo(target.first, target.second, SkydiveCursorPhase.LONG_PRESSING, stepCaption)
                emitEphemeralTapRipple(target.first, target.second, action.caption)
                val ok = accessibility.dispatchLongPressNorm(target.first, target.second)
                ok to "Long-pressed (${target.first.toInt()}, ${target.second.toInt()})"
            }

            SkydiveActionType.TYPE_TEXT -> {
                val txt = action.text.orEmpty()
                val target = accessibility.resolveTargetNorm(
                    elementId = action.elementId,
                    xNorm = action.xNorm,
                    yNorm = action.yNorm,
                    targetText = action.targetText,
                    targetViewId = action.targetViewId
                )
                if (target != null) {
                    animateCursorTo(target.first, target.second, SkydiveCursorPhase.TYPING, "Typing...")
                } else {
                    updateCursorPhaseOnly(SkydiveCursorPhase.TYPING, "Typing...")
                }
                val res = accessibility.inputTextSmart(
                    elementId = action.elementId,
                    xNorm = action.xNorm,
                    yNorm = action.yNorm,
                    text = txt,
                    targetText = action.targetText,
                    targetViewId = action.targetViewId,
                    submit = action.submit,
                    append = action.append,
                    replace = action.replace
                )
                res.success to res.detail
            }

            SkydiveActionType.SCROLL -> {
                val dir = when (action.direction?.trim()?.uppercase()) {
                    "UP" -> ScrollDirection.UP
                    "LEFT" -> ScrollDirection.LEFT
                    "RIGHT" -> ScrollDirection.RIGHT
                    else -> ScrollDirection.DOWN
                }
                val ok = accessibility.performLongScroll(
                    direction = dir,
                    distance = action.distance ?: "medium",
                    repeat = action.repeat,
                    onStrokeStart = { sx, sy, ex, ey ->
                        animateCursorDrag(sx, sy, ex, ey, stepCaption)
                    }
                )
                val distLabel = action.distance ?: "medium"
                val repeatLabel = if (action.repeat > 1) " x${action.repeat}" else ""
                ok to "Scrolled $distLabel ${dir.name.lowercase()}$repeatLabel"
            }

            SkydiveActionType.SCROLL_TO_TEXT -> {
                val needle = (action.targetText ?: action.text).orEmpty().trim()
                val dir = when (action.direction?.trim()?.uppercase()) {
                    "UP" -> ScrollDirection.UP
                    "LEFT" -> ScrollDirection.LEFT
                    "RIGHT" -> ScrollDirection.RIGHT
                    else -> ScrollDirection.DOWN
                }
                val found = accessibility.scrollUntilTextVisible(
                    targetText = needle,
                    direction = dir,
                    maxScrolls = action.repeat.coerceAtLeast(4),
                    onStrokeStart = { sx, sy, ex, ey ->
                        animateCursorDrag(sx, sy, ex, ey, "Searching \"$needle\"")
                    }
                )
                if (found != null) {
                    animateCursorTo(found.xNorm, found.yNorm, SkydiveCursorPhase.IDLE, "Found [${found.id}]", glideDelayMs = 140L)
                    true to "Found \"${found.label}\" as element [${found.id}] @(${found.xNorm.toInt()},${found.yNorm.toInt()})"
                } else {
                    false to "Scrolled ${dir.name.lowercase()} but didn't find \"$needle\" on screen"
                }
            }

            SkydiveActionType.SWIPE -> {
                val sx = action.xNorm ?: 500f
                val sy = action.yNorm ?: 760f
                val ex = action.endXNorm ?: sx
                val ey = action.endYNorm ?: 220f
                animateCursorDrag(sx, sy, ex, ey, stepCaption)
                val ok = accessibility.dispatchSwipeNorm(sx, sy, ex, ey)
                ok to "Dragged from (${sx.toInt()},${sy.toInt()}) to (${ex.toInt()},${ey.toInt()})"
            }

            SkydiveActionType.OPEN_APP -> {
                val prevPkg = accessibility.activePackageName()
                val resolved = InstalledAppsResolver.resolveApp(context, action.appName, null)
                if (resolved != null) {
                    // Guarantee microphone FGS + floating Skydive HUD & AI cursor are active BEFORE leaving Nova
                    if (!LiveVoiceForegroundService.isRunning()) {
                        ensureLiveBackgroundServiceIfNeeded(settings.value, VoiceSessionMode.SKYDIVE_COPILOT)
                    }
                    skydiveHudManager.showHudIfPermitted()
                    accessibility.markProgrammaticActionWindow(2_600L)
                    val launched = runCatching {
                        context.startActivity(resolved.launchIntent)
                        true
                    }.getOrDefault(false)
                    if (launched) {
                        recordFrequentAppUsage(resolved.label, resolved.packageName)
                        accessibility.waitForAppLaunchReady(
                            expectedPackage = resolved.packageName,
                            previousPackage = prevPkg,
                            timeoutMs = 2_200L
                        )
                    }
                    launched to "Opened ${resolved.label} (${resolved.packageName})"
                } else {
                    false to "App \"${action.appName}\" not found on device"
                }
            }

            SkydiveActionType.PRESS_BACK -> {
                accessibility.markProgrammaticActionWindow()
                val ok = accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                ok to "Pressed Back"
            }

            SkydiveActionType.PRESS_HOME -> {
                accessibility.markProgrammaticActionWindow()
                val ok = accessibility.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                ok to "Pressed Home"
            }

            SkydiveActionType.WAIT -> {
                delay(550L)
                true to "Waited for screen update"
            }
        }
    }

    private suspend fun animateCursorTo(
        xNorm: Float,
        yNorm: Float,
        actionPhase: SkydiveCursorPhase,
        label: String?,
        glideDelayMs: Long = 200L
    ) {
        if (!settings.value.skydiveCursorEnabled) return
        val clampedX = xNorm.coerceIn(0f, 1000f)
        val clampedY = yNorm.coerceIn(0f, 1000f)
        // Glide phase first so user watches the mouse cursor travel smoothly to the button
        _skydiveCursor.value = SkydiveCursorState(
            visible = true,
            xNorm = clampedX,
            yNorm = clampedY,
            phase = SkydiveCursorPhase.MOVING,
            label = label?.take(34),
            actionToken = System.nanoTime()
        )
        if (glideDelayMs > 0L) {
            delay(glideDelayMs)
        }
        // Trigger click / double-click / typing visual feedback right as the touch fires
        _skydiveCursor.value = _skydiveCursor.value.copy(
            visible = true,
            xNorm = clampedX,
            yNorm = clampedY,
            phase = actionPhase,
            label = label?.take(34),
            actionToken = System.nanoTime()
        )
    }

    private suspend fun animateCursorDrag(
        startXNorm: Float,
        startYNorm: Float,
        endXNorm: Float,
        endYNorm: Float,
        label: String?
    ) {
        if (!settings.value.skydiveCursorEnabled) return
        _skydiveCursor.value = SkydiveCursorState(
            visible = true,
            xNorm = startXNorm.coerceIn(0f, 1000f),
            yNorm = startYNorm.coerceIn(0f, 1000f),
            phase = SkydiveCursorPhase.MOVING,
            label = label?.take(34),
            actionToken = System.nanoTime()
        )
        delay(110L)
        _skydiveCursor.value = SkydiveCursorState(
            visible = true,
            xNorm = endXNorm.coerceIn(0f, 1000f),
            yNorm = endYNorm.coerceIn(0f, 1000f),
            phase = SkydiveCursorPhase.DRAGGING,
            label = label?.take(34),
            dragStartXNorm = startXNorm.coerceIn(0f, 1000f),
            dragStartYNorm = startYNorm.coerceIn(0f, 1000f),
            actionToken = System.nanoTime()
        )
    }

    private fun updateCursorPhaseOnly(phase: SkydiveCursorPhase, label: String?) {
        if (!settings.value.skydiveCursorEnabled) return
        val cur = _skydiveCursor.value
        _skydiveCursor.value = cur.copy(
            visible = true,
            phase = phase,
            label = label?.take(34),
            actionToken = System.nanoTime()
        )
    }

    private fun settleCursorIdle() {
        if (!settings.value.skydiveCursorEnabled ||
            voiceSessionMode.value != VoiceSessionMode.SKYDIVE_COPILOT ||
            liveVoiceState.value == LiveVoiceState.DISCONNECTED
        ) {
            _skydiveCursor.value = SkydiveCursorState(visible = false, phase = SkydiveCursorPhase.HIDDEN)
            return
        }
        val cur = _skydiveCursor.value
        _skydiveCursor.value = cur.copy(
            visible = true,
            phase = SkydiveCursorPhase.IDLE,
            label = null,
            dragStartXNorm = null,
            dragStartYNorm = null
        )
    }

    private fun emitEphemeralTapRipple(xNorm: Float, yNorm: Float, label: String?) {
        val now = System.currentTimeMillis()
        val ripple = SkydiveAnnotation(
            id = "ripple_${System.nanoTime()}",
            kind = SkydiveAnnotationKind.TAP_RIPPLE,
            xNorm = xNorm,
            yNorm = yNorm,
            label = null,
            accentHex = 0xFF00E5FFL,
            createdAtMs = now,
            expiresAtMs = now + 1_100L
        )
        val active = _skydiveAnnotations.value.filter { it.expiresAtMs > now }
        _skydiveAnnotations.value = (active + ripple).takeLast(6)
    }

    private suspend fun handleSkydiveAnnotateFromTool(args: Map<String, String>): String {
        val clearAll = args["clear"]?.equals("true", ignoreCase = true) == true ||
            args["kind"]?.equals("CLEAR", ignoreCase = true) == true
        if (clearAll) {
            _skydiveAnnotations.value = emptyList()
            _skydiveStatus.value = _skydiveStatus.value.copy(state = SkydiveState.WATCHING)
            return "Cleared on-screen annotations."
        }

        val now = System.currentTimeMillis()
        val parsed = SkydiveEngineHelper.parseSkydiveAnnotationArgs(args, now)
            ?: return "Provide valid normalized x and y coordinates (0..1000) to place a screen highlight."

        val active = _skydiveAnnotations.value.filter { it.expiresAtMs > now }
        _skydiveAnnotations.value = (active + parsed).takeLast(4)
        _skydiveStatus.value = _skydiveStatus.value.copy(
            state = SkydiveState.GUIDING,
            caption = parsed.label ?: "Guiding on screen"
        )
        skydiveHudManager.showHudIfPermitted()
        return "Highlighted screen at (${parsed.xNorm.toInt()}, ${parsed.yNorm.toInt()})${parsed.label?.let { " with label \"$it\"" }.orEmpty()}."
    }

    private suspend fun startLiveSessionFromWakeWord() {
        speechRecognizer.stopListening()
        textToSpeech.stop()
        val s = settingsRepository.settingsFlow.first()
        val accessibilityReady = PermissionHelper.isAccessibilityServiceEnabled(context) &&
            NovaAccessibilityService.instance != null
        // When woken via "Hey Nova" while the user is already inside a third-party app (not Nova),
        // launch directly in Skydive Co-Pilot so Nova can immediately see and control that app
        // without asking "which app are you using?" or forcing a reconnect.
        val activeExternalPkg = NovaAccessibilityService.instance?.activePackageName()
        val inExternalApp = !isHostAppInForeground &&
            accessibilityReady &&
            !activeExternalPkg.isNullOrBlank() &&
            activeExternalPkg != context.packageName &&
            !activeExternalPkg.contains("launcher", ignoreCase = true)
        val wakeMode = if (inExternalApp) VoiceSessionMode.SKYDIVE_COPILOT else VoiceSessionMode.COMPANION
        val isSkydive = wakeMode == VoiceSessionMode.SKYDIVE_COPILOT

        // Promote dedicated microphone FGS + wake lock while WakeWordService is still active so Android 14/15
        // keeps Live Voice audio alive smoothly even if the screen is locked or another app is in front.
        LiveVoiceForegroundService.startAndAwaitReady(
            context = context,
            screenVisionReady = accessibilityReady,
            isSkydive = isSkydive,
            timeoutMs = 900L
        )
        if (isSkydive) {
            _skydiveAnnotations.value = emptyList()
            _pendingSkydiveApproval.value = null
            _skydiveStatus.value = SkydiveStatusSnapshot(
                state = SkydiveState.WATCHING,
                speedTier = SkydiveSpeedTier.fromRaw(s.skydiveSpeedTier),
                caption = "Streaming screen & cursor live",
                activePackageShort = activeExternalPkg?.substringAfterLast('.'),
                annotationsEnabled = s.skydiveAnnotationsEnabled,
                cursorEnabled = s.skydiveCursorEnabled
            )
            _skydiveCursor.value = SkydiveCursorState(
                visible = s.skydiveCursorEnabled,
                xNorm = 500f,
                yNorm = 520f,
                phase = if (s.skydiveCursorEnabled) SkydiveCursorPhase.IDLE else SkydiveCursorPhase.HIDDEN,
                label = if (s.skydiveCursorEnabled) "Ready" else null,
                actionToken = System.nanoTime()
            )
            skydiveHudManager.showHudIfPermitted()
        }
        syncAccessibilityMonitoring()
        val memorySnapshot = buildMemoryPromptSnapshot()
        liveVoiceProvider.startSession(
            config = LiveSessionRequestConfig(
                mode = wakeMode,
                settings = s,
                memorySnapshot = memorySnapshot,
                tokenEndpointUrl = s.geminiTokenEndpointUrl,
                userGeminiApiKey = secureKeyStore.getUserGeminiApiKey()
            ),
            resetTranscripts = true
        )
    }

    private suspend fun ensureLiveBackgroundServiceIfNeeded(
        settings: NovaSettings,
        mode: VoiceSessionMode
    ) {
        val isSkydive = mode == VoiceSessionMode.SKYDIVE_COPILOT
        val shouldRunForegroundMic = isSkydive ||
            (mode == VoiceSessionMode.COMPANION && settings.keepVoiceActiveInBackground)
        if (!shouldRunForegroundMic) {
            LiveVoiceForegroundService.stop(context)
            return
        }
        // Always start & await LiveVoiceForegroundService BEFORE opening AudioRecord so Android 14/15
        // binds microphone capability to the Foreground Service rather than only to MainActivity.
        LiveVoiceForegroundService.startAndAwaitReady(
            context = context,
            screenVisionReady = PermissionHelper.isAccessibilityServiceEnabled(context),
            isSkydive = isSkydive,
            timeoutMs = 1_400L
        )
    }

    private suspend fun inspectUserScreenForLive(question: String): LiveScreenVisionResult {
        refreshPermissions()
        val accessibility = NovaAccessibilityService.instance
            ?: return LiveScreenVisionResult(
                visualJpegBase64 = null,
                activePackage = null,
                noticeLabel = "Enable Nova Accessibility Service in Setup for screen vision",
                toolResponseText = "Nova Accessibility Service is currently disabled. Tell the user concisely in one sentence to enable 'Nova UI Automation' in Setup -> Accessibility Service so you can see their screen on command."
            )

        val snapshot = accessibility.captureScreenForVision(maxDimensionPx = 960, jpegQuality = 74)
        val pkgName = snapshot.activePackage?.takeIf { it.isNotBlank() } ?: "current screen"
        val cleanQuestion = question.trim()

        val responseText = buildString {
            if (snapshot.visualJpegBase64 != null) {
                append("Live screenshot captured and attached in the video image stream for $pkgName.")
            } else {
                append("Visual screenshot could not be captured (${snapshot.screenshotError ?: "unavailable"}), reading UI elements instead for $pkgName.")
            }
            if (!snapshot.screenSummary.isNullOrBlank()) {
                append("\n\nActive screen text & controls:\n")
                append(snapshot.screenSummary.take(1800))
            } else if (snapshot.visualJpegBase64 == null) {
                append("\nNo accessible text elements were exposed on this window.")
            }
            if (cleanQuestion.isNotEmpty()) {
                append("\n\nUser asked: \"$cleanQuestion\". Answer naturally and concisely from the live screen image and context.")
            } else {
                append("\nDescribe what you visibly see on the screen naturally and concisely.")
            }
        }

        val shortPkg = pkgName.substringAfterLast('.').ifBlank { "screen" }
        val notice = if (snapshot.visualJpegBase64 != null) {
            "Looked at screen ($shortPkg)"
        } else {
            "Inspected screen ($shortPkg)"
        }

        return LiveScreenVisionResult(
            visualJpegBase64 = snapshot.visualJpegBase64,
            activePackage = snapshot.activePackage,
            noticeLabel = notice,
            toolResponseText = responseText
        )
    }

    private fun startLiveSession(mode: VoiceSessionMode, resetTranscripts: Boolean) {
        speechRecognizer.stopListening()
        textToSpeech.stop()
        scope.launch {
            val s = settingsRepository.settingsFlow.first()
            ensureLiveBackgroundServiceIfNeeded(s, mode)
            if (mode == VoiceSessionMode.SKYDIVE_COPILOT) {
                _skydiveAnnotations.value = emptyList()
                _pendingSkydiveApproval.value = null
                _skydiveStatus.value = SkydiveStatusSnapshot(
                    state = SkydiveState.WATCHING,
                    speedTier = SkydiveSpeedTier.fromRaw(s.skydiveSpeedTier),
                    caption = "Streaming screen & cursor live",
                    annotationsEnabled = s.skydiveAnnotationsEnabled,
                    cursorEnabled = s.skydiveCursorEnabled
                )
                _skydiveCursor.value = SkydiveCursorState(
                    visible = s.skydiveCursorEnabled,
                    xNorm = 500f,
                    yNorm = 520f,
                    phase = if (s.skydiveCursorEnabled) SkydiveCursorPhase.IDLE else SkydiveCursorPhase.HIDDEN,
                    label = if (s.skydiveCursorEnabled) "Ready" else null,
                    actionToken = System.nanoTime()
                )
            } else {
                resetSkydiveUiState()
                skydiveHudManager.hideHud()
            }
            syncAccessibilityMonitoring()
            val memorySnapshot = if (mode == VoiceSessionMode.COMPANION || mode == VoiceSessionMode.SKYDIVE_COPILOT) {
                buildMemoryPromptSnapshot()
            } else {
                null
            }
            liveVoiceProvider.startSession(
                config = LiveSessionRequestConfig(
                    mode = mode,
                    settings = s,
                    memorySnapshot = memorySnapshot,
                    tokenEndpointUrl = s.geminiTokenEndpointUrl,
                    userGeminiApiKey = secureKeyStore.getUserGeminiApiKey()
                ),
                resetTranscripts = resetTranscripts
            )
            syncSkydiveHudVisibility()
        }
    }

    private suspend fun restartLiveWithLatestSettings() {
        val s = settingsRepository.settingsFlow.first()
        val mode = voiceSessionMode.value
        ensureLiveBackgroundServiceIfNeeded(s, mode)
        val memorySnapshot = if (mode == VoiceSessionMode.COMPANION || mode == VoiceSessionMode.SKYDIVE_COPILOT) {
            buildMemoryPromptSnapshot()
        } else {
            null
        }
        liveVoiceProvider.updateSessionConfigAndRestart(
            LiveSessionRequestConfig(
                mode = mode,
                settings = s,
                memorySnapshot = memorySnapshot,
                tokenEndpointUrl = s.geminiTokenEndpointUrl,
                userGeminiApiKey = secureKeyStore.getUserGeminiApiKey()
            )
        )
    }

    private suspend fun executeVoiceRoutedCommand(rawCommand: String): String {
        val command = rawCommand.trim()
        if (command.isEmpty()) return "No command was provided."
        val lower = command.lowercase()

        if (lower.contains("saved skill") || lower.contains("open skills") || lower.contains("my skills")) {
            _requestedVoiceTabJump.value = 1
            liveVoiceProvider.pauseSession("Opened your Saved Skills")
            _voiceModeOpen.value = false
            return "Opened your Saved Skills screen in Nova."
        }
        if (lower.contains("open setup") || lower.contains("open settings inside nova")) {
            _requestedVoiceTabJump.value = 4
            liveVoiceProvider.pauseSession("Opened Nova Setup")
            _voiceModeOpen.value = false
            return "Opened Nova Setup."
        }
        if (lower.contains("open memory") || lower.contains("show my memories")) {
            _requestedVoiceTabJump.value = 2
            liveVoiceProvider.pauseSession("Opened Memory")
            _voiceModeOpen.value = false
            return "Opened your Memory screen in Nova."
        }
        if (SleepCommandDetector.isSleepCommand(command, settings.value.voiceSleepPhrase)) {
            enterVoiceSleepMode("Voice sleep command")
            return "Going to sleep now. Say Hey Nova whenever you need me again."
        }
        if (lower.contains("skydive") ||
            lower.contains("co-pilot my screen") ||
            lower.contains("copilot my screen") ||
            lower.contains("guide me on screen") ||
            lower.contains("control my screen")
        ) {
            launchSkydiveOverOtherApps(minimizeNovaUi = isHostAppInForeground && permissions.value.accessibilityEnabled)
            return "Switched to Skydive Co-Pilot mode — I have full AI mouse cursor control and can now see and complete your task on screen."
        }

        val savedSkills = skillDao.getAllSkillsSnapshot()
        val skillMatch = SkillMatcher.findBestMatch(command, savedSkills)
        if (skillMatch != null && (SkillMatcher.hasRunSkillIntent(command) || skillMatch.score >= 82)) {
            LiveVoiceForegroundService.startAndAwaitReady(
                context = context,
                screenVisionReady = PermissionHelper.isAccessibilityServiceEnabled(context),
                isSkydive = voiceSessionMode.value == VoiceSessionMode.SKYDIVE_COPILOT,
                timeoutMs = 900L
            )
            launchSkillWorkflow(skillMatch.skill, skillMatch.extractedParameters)
            return "Started saved skill ${skillMatch.skill.name}. If it needs parameters or confirmation, check the prompt on screen."
        }

        val routed = OfflineCommandRouter.route(command)
        val plan = routed?.automationPlan
        if (plan != null) {
            // Ensure microphone FGS is promoted BEFORE leaving Nova to open another app so live voice never pauses/drops
            LiveVoiceForegroundService.startAndAwaitReady(
                context = context,
                screenVisionReady = PermissionHelper.isAccessibilityServiceEnabled(context),
                isSkydive = voiceSessionMode.value == VoiceSessionMode.SKYDIVE_COPILOT,
                timeoutMs = 900L
            )
            val convId = ensureActiveConversation()
            val s = settingsRepository.settingsFlow.first()
            handleAutomationPlan(convId, command, plan, s)
            return if (plan.requiresConfirmation) {
                plan.confirmationPrompt ?: "Confirmation required on screen before running ${plan.summary}."
            } else {
                "Executed: ${plan.summary}."
            }
        }

        // Do NOT run Groq or Android TextToSpeech in parallel with Gemini Live audio.
        // Return direct spoken guidance back into the Live session instead.
        return "No Android device automation matches \"$command\". Answer the user naturally by voice without opening another planner."
    }

    fun clearTaskHistory() {
        scope.launch {
            taskHistoryDao.clearTasks()
        }
    }

    fun submitUserMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _isThinking.value) return

        if (isSpeaking.value) {
            textToSpeech.stop()
        }
        _errorBanner.value = null

        if (SleepCommandDetector.isSleepCommand(text, settings.value.voiceSleepPhrase)) {
            enterVoiceSleepMode("Voice sleep phrase")
            return
        }

        scope.launch {
            val convId = ensureActiveConversation()
            val now = System.currentTimeMillis()
            messageDao.insertMessage(
                MessageEntity(
                    conversationId = convId,
                    role = MessageRole.USER.name,
                    content = text,
                    timestamp = now
                )
            )

            // Update conversation title from first user message
            val currentConv = conversations.value.firstOrNull { it.id == convId }
            val updatedTitle = if (currentConv == null || currentConv.title == "New Conversation") {
                text.take(44)
            } else {
                currentConv.title
            }
            conversationDao.updateConversationMeta(convId, updatedTitle, now)

            _isThinking.value = true
            try {
                val online = networkMonitor.checkCurrentlyOnline()
                val currentSettings = settingsRepository.settingsFlow.first()

                // Phase 2 & 3: Direct skill match ONLY when it is not a broader multi-step planning request
                val savedSkills = skillDao.getAllSkillsSnapshot()
                val skillMatch = SkillMatcher.findBestMatch(text, savedSkills)
                if (skillMatch != null &&
                    (SkillMatcher.hasRunSkillIntent(text) || skillMatch.score >= 85) &&
                    !looksLikeMultiStepPlanRequest(text)
                ) {
                    val def = WorkflowSerializer.decodeDefinition(skillMatch.skill.workflowJson)
                    val ack = "Found your \"${skillMatch.skill.name}\" skill (${def.steps.size} steps)."
                    recordAssistantReply(convId, ack, isOffline = !online, actionSummary = "Skill: ${skillMatch.skill.name}")
                    speakIfEnabled(ack, currentSettings)
                    launchSkillWorkflow(skillMatch.skill, skillMatch.extractedParameters)
                    return@launch
                }

                val directNotesCmd = if (!looksLikeMultiStepPlanRequest(text)) {
                    NotesTasksHelper.parseDirectCommand(text)
                } else {
                    null
                }
                if (directNotesCmd != null) {
                    val replyText = executeDirectNotesCommand(directNotesCmd)
                    recordAssistantReply(
                        conversationId = convId,
                        text = replyText,
                        isOffline = !online,
                        actionSummary = "Tasks & Notes"
                    )
                    speakIfEnabled(replyText, currentSettings)
                    return@launch
                }

                if (!online) {
                    handleOfflineTurn(convId, text, currentSettings)
                    return@launch
                }

                val apiKey = secureKeyStore.getEffectiveGroqApiKey()
                if (apiKey.isBlank()) {
                    // Try deterministic offline command routing even when online without API key
                    val localCommand = OfflineCommandRouter.route(text)
                    if (localCommand != null) {
                        val assistantMsg = "${localCommand.spokenAndDisplayText} (Executed locally — add a Groq API key in Setup for full AI conversation.)"
                        recordAssistantReply(convId, assistantMsg, isOffline = true, actionSummary = localCommand.automationPlan?.summary)
                        speakIfEnabled(assistantMsg, currentSettings)
                        localCommand.automationPlan?.let { plan ->
                            handleAutomationPlan(convId, text, plan, currentSettings)
                        }
                    } else {
                        val setupMsg = "I need a Groq API key to have full AI conversations. Please add your key in Setup, or try a local command like \"Open Chrome\"."
                        _errorBanner.value = "Groq API key not configured."
                        recordAssistantReply(convId, setupMsg, isOffline = false, actionSummary = null)
                        speakIfEnabled(setupMsg, currentSettings)
                    }
                    return@launch
                }

                val recentHistory = messageDao.getRecentMessages(convId, limit = 16)
                    .reversed()
                    .dropLast(1)
                val screenContext = NovaAccessibilityService.instance?.inspectActiveScreenSummary()
                val memoryContext = buildMemoryPromptSnapshot()

                when (
                    val result = groqClient.generateReply(
                        apiKey = apiKey,
                        model = currentSettings.groqModel,
                        history = recentHistory,
                        userInput = text,
                        activeScreenSummary = screenContext,
                        memoryContext = memoryContext
                    )
                ) {
                    is GroqResult.Success -> {
                        if (!result.resolvedModel.equals(currentSettings.groqModel, ignoreCase = true)) {
                            settingsRepository.setGroqModel(result.resolvedModel)
                        }
                        val reply = result.reply
                        reply.memorySignals.forEach { signal ->
                            persistMemorySignal(signal)
                        }

                        recordAssistantReply(
                            conversationId = convId,
                            text = reply.spokenAndDisplayText,
                            isOffline = false,
                            actionSummary = reply.taskPlan?.summary ?: reply.automationPlan?.summary
                        )
                        speakIfEnabled(reply.spokenAndDisplayText, currentSettings)

                        if (reply.taskPlan != null) {
                            handleTaskPlan(convId, text, reply.taskPlan, currentSettings)
                        } else {
                            reply.automationPlan?.let { plan ->
                                handleAutomationPlan(convId, text, plan, currentSettings)
                            }
                        }
                    }

                    is GroqResult.Failure -> {
                        _errorBanner.value = result.userMessage
                        recordAssistantReply(
                            conversationId = convId,
                            text = result.userMessage,
                            isOffline = false,
                            actionSummary = null
                        )
                    }
                }
            } finally {
                _isThinking.value = false
            }
        }
    }

    fun confirmPendingTask() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        scope.launch {
            val convId = ensureActiveConversation()
            val currentSettings = settingsRepository.settingsFlow.first()
            val pendingTaskPlan = pending.taskPlan
            if (pendingTaskPlan != null) {
                runTaskPlanStages(
                    conversationId = convId,
                    taskId = pending.taskId,
                    originalInstruction = pending.originalInstruction,
                    plan = pendingTaskPlan,
                    settings = currentSettings
                )
            } else {
                runAutomationSteps(
                    conversationId = convId,
                    taskId = pending.taskId,
                    plan = pending.plan,
                    settings = currentSettings
                )
            }
        }
    }

    fun cancelPendingTask() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        scope.launch {
            val convId = ensureActiveConversation()
            val currentSettings = settingsRepository.settingsFlow.first()
            taskHistoryDao.updateTaskStatus(
                id = pending.taskId,
                status = TaskExecutionStatus.CANCELLED.name,
                stepsExecuted = 0,
                feedbackMessage = "Cancelled by user before execution."
            )
            val msg = "Okay, I cancelled \"${pending.plan.summary}\"."
            recordAssistantReply(convId, msg, isOffline = false, actionSummary = null)
            speakIfEnabled(msg, currentSettings)
        }
    }

    fun approveAndLaunchEmailDraft(recipient: String, subject: String, body: String) {
        val pending = _pendingExternalAction.value ?: return
        _pendingExternalAction.value = null
        scope.launch {
            val convId = ensureActiveConversation()
            val currentSettings = settingsRepository.settingsFlow.first()

            val mailUri = Uri.parse(
                "mailto:${Uri.encode(recipient)}?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
            )
            val sendToIntent = Intent(Intent.ACTION_SENDTO, mailUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val fallbackChooser = Intent(Intent.ACTION_SEND).apply {
                type = "message/rfc822"
                if (recipient.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            val launched = runCatching {
                context.startActivity(sendToIntent)
                true
            }.recoverCatching {
                val chooser = Intent.createChooser(fallbackChooser, "Open Email Draft").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
                true
            }.getOrElse { false }

            val feedback = if (launched) {
                recordFrequentAppUsage("Email", null)
                recordPreviousTaskMemory(pending.title, "Prepared email draft \"$subject\"")
                taskHistoryDao.updateTaskStatus(
                    id = pending.taskId,
                    status = TaskExecutionStatus.COMPLETED.name,
                    stepsExecuted = 1,
                    feedbackMessage = "Opened email composer draft: \"$subject\"."
                )
                "Opened your email app with the prepared draft \"$subject\"."
            } else {
                taskHistoryDao.updateTaskStatus(
                    id = pending.taskId,
                    status = TaskExecutionStatus.FAILED.name,
                    stepsExecuted = 0,
                    feedbackMessage = "No email app handled the draft intent."
                )
                "No email app was found on this device to open the draft. Your organized summary is saved above in chat."
            }

            messageDao.insertMessage(
                MessageEntity(
                    conversationId = convId,
                    role = MessageRole.SYSTEM.name,
                    content = feedback,
                    isOfflineResponse = false,
                    actionSummary = if (launched) "Email draft opened" else "Email app unavailable",
                    timestamp = System.currentTimeMillis()
                )
            )
            speakIfEnabled(feedback, currentSettings)
        }
    }

    fun cancelExternalAction() {
        val pending = _pendingExternalAction.value ?: return
        _pendingExternalAction.value = null
        scope.launch {
            val convId = ensureActiveConversation()
            val currentSettings = settingsRepository.settingsFlow.first()
            taskHistoryDao.updateTaskStatus(
                id = pending.taskId,
                status = TaskExecutionStatus.CANCELLED.name,
                stepsExecuted = 0,
                feedbackMessage = "External action cancelled by user."
            )
            val msg = "Cancelled preparing that external email."
            recordAssistantReply(convId, msg, isOffline = false, actionSummary = null)
            speakIfEnabled(msg, currentSettings)
        }
    }

    // --- Phase 2: Demonstration Mode ---

    fun startDemonstrationMode() {
        _errorBanner.value = null
        if (!PermissionHelper.isAccessibilityServiceEnabled(context)) {
            _errorBanner.value = "Enable Nova Accessibility Service in Setup before recording a demonstration."
            return
        }
        _synthesizedDraft.value = null
        demonstrationRecorder.startRecording()
    }

    fun pauseDemonstrationMode() {
        demonstrationRecorder.pauseRecording()
    }

    fun resumeDemonstrationMode() {
        demonstrationRecorder.resumeRecording()
    }

    fun removeCapturedDemonstrationStep(stepId: String) {
        demonstrationRecorder.removeCapturedStep(stepId)
    }

    fun toggleDemoStepParameter(stepId: String, isParam: Boolean, paramKey: String) {
        val current = demonstrationRecorder.capturedSteps.value.firstOrNull { it.id == stepId } ?: return
        demonstrationRecorder.updateCapturedStep(
            current.copy(
                isParameterCandidate = isParam,
                suggestedParamKey = paramKey.trim().ifEmpty { current.suggestedParamKey }
            )
        )
    }

    fun stopDemonstrationAndAnalyze() {
        val steps = demonstrationRecorder.capturedSteps.value
        demonstrationRecorder.stopAndReview()
        if (steps.isEmpty()) {
            _synthesizedDraft.value = "New Workflow" to WorkflowDefinition()
            return
        }

        scope.launch {
            _isAnalyzingDemo.value = true
            try {
                val currentSettings = settingsRepository.settingsFlow.first()
                val apiKey = if (networkMonitor.checkCurrentlyOnline()) {
                    secureKeyStore.getEffectiveGroqApiKey()
                } else {
                    ""
                }
                val draft = groqClient.synthesizeWorkflowFromDemonstration(
                    apiKey = apiKey,
                    model = currentSettings.groqModel,
                    interactions = steps
                )
                _synthesizedDraft.value = draft
            } finally {
                _isAnalyzingDemo.value = false
            }
        }
    }

    fun cancelDemonstration() {
        _synthesizedDraft.value = null
        demonstrationRecorder.cancelRecording()
    }

    fun saveReviewedDemonstrationSkill(
        name: String,
        description: String,
        definition: WorkflowDefinition,
        onSaved: (Long) -> Unit = {}
    ) {
        scope.launch {
            val now = System.currentTimeMillis()
            val cleanName = name.trim().ifEmpty { "Saved Skill" }
            val entity = SkillEntity(
                name = cleanName,
                description = description.trim().ifEmpty { definition.purpose },
                workflowJson = WorkflowSerializer.encodeDefinition(definition),
                triggerPhrasesCsv = definition.triggerPhrases.joinToString(", ").ifBlank { cleanName.lowercase() },
                isFromDemonstration = true,
                createdAt = now,
                updatedAt = now
            )
            val id = skillDao.insertSkill(entity)
            syncWorkflowMemory(cleanName, description.trim().ifEmpty { definition.purpose })
            _synthesizedDraft.value = null
            demonstrationRecorder.cancelRecording()
            onSaved(id)
        }
    }

    // --- Phase 3: Contextual Memory CRUD & Auto-Learning ---

    fun addOrUpdateMemory(
        existingId: Long?,
        category: MemoryCategory,
        title: String,
        content: String,
        importance: Int = 3,
        source: String = "USER"
    ) {
        val cleanTitle = title.trim()
        val cleanContent = content.trim()
        if (cleanTitle.isEmpty() || cleanContent.isEmpty()) return

        scope.launch {
            val now = System.currentTimeMillis()
            val clampedImportance = importance.coerceIn(1, 5)
            if (existingId != null && existingId > 0L) {
                val all = memoryDao.getAllMemoriesSnapshot()
                val existing = all.firstOrNull { it.id == existingId }
                if (existing != null) {
                    memoryDao.updateMemory(
                        existing.copy(
                            category = category.name,
                            title = cleanTitle,
                            content = cleanContent,
                            importance = clampedImportance,
                            source = source,
                            updatedAt = now
                        )
                    )
                    return@launch
                }
            }
            upsertMemoryInternal(category, cleanTitle, cleanContent, clampedImportance, source)
        }
    }

    fun deleteMemory(id: Long) {
        scope.launch {
            memoryDao.deleteMemory(id)
        }
    }

    fun clearMemoryCategory(category: MemoryCategory) {
        scope.launch {
            memoryDao.clearCategory(category.name)
        }
    }

    private suspend fun upsertMemoryInternal(
        category: MemoryCategory,
        title: String,
        content: String,
        importance: Int,
        source: String
    ) {
        val now = System.currentTimeMillis()
        val existing = memoryDao.findByCategoryAndTitle(category.name, title)
        if (existing != null) {
            memoryDao.updateMemory(
                existing.copy(
                    content = content,
                    importance = maxOf(existing.importance, importance).coerceIn(1, 5),
                    usageCount = existing.usageCount + 1,
                    updatedAt = now
                )
            )
        } else {
            memoryDao.insertMemory(
                MemoryEntity(
                    category = category.name,
                    title = title,
                    content = content,
                    source = source,
                    importance = importance.coerceIn(1, 5),
                    usageCount = 1,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    private suspend fun persistMemorySignal(signal: MemorySignal) {
        val cat = MemoryCategory.fromRaw(signal.category)
        val cleanTitle = signal.title.trim().take(60)
        val cleanContent = signal.content.trim().take(280)
        if (cleanTitle.isEmpty() || cleanContent.isEmpty()) return
        upsertMemoryInternal(cat, cleanTitle, cleanContent, signal.importance, source = "AUTO")
    }

    private suspend fun recordFrequentAppUsage(appName: String?, packageName: String?) {
        val label = appName?.trim()?.takeIf { it.isNotEmpty() }
            ?: packageName?.substringAfterLast('.')?.replaceFirstChar { it.uppercase() }
            ?: return
        val existing = memoryDao.findByCategoryAndTitle(MemoryCategory.FREQUENT_APP.name, label)
        val now = System.currentTimeMillis()
        if (existing != null) {
            val nextCount = existing.usageCount + 1
            memoryDao.updateMemory(
                existing.copy(
                    content = "Opened or automated $nextCount time(s)${packageName?.let { " ($it)" }.orEmpty()}.",
                    usageCount = nextCount,
                    updatedAt = now
                )
            )
        } else {
            memoryDao.insertMemory(
                MemoryEntity(
                    category = MemoryCategory.FREQUENT_APP.name,
                    title = label,
                    content = "Opened or automated 1 time(s)${packageName?.let { " ($it)" }.orEmpty()}.",
                    source = "AUTO",
                    importance = 3,
                    usageCount = 1,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    private suspend fun recordPreviousTaskMemory(summary: String, detail: String) {
        val cleanTitle = summary.trim().take(64).ifEmpty { return }
        val cleanDetail = detail.trim().take(220).ifEmpty { cleanTitle }
        upsertMemoryInternal(
            category = MemoryCategory.PREVIOUS_TASK,
            title = cleanTitle,
            content = cleanDetail,
            importance = 3,
            source = "AUTO"
        )
    }

    private suspend fun syncWorkflowMemory(skillName: String, description: String) {
        val cleanName = skillName.trim().take(60).ifEmpty { return }
        val cleanDesc = description.trim().ifEmpty { "Saved reusable workflow." }
        upsertMemoryInternal(
            category = MemoryCategory.SAVED_WORKFLOW,
            title = cleanName,
            content = cleanDesc,
            importance = 4,
            source = "AUTO"
        )
    }

    private suspend fun buildMemoryPromptSnapshot(): String {
        val allMemories = memoryDao.getAllMemoriesSnapshot()
        val allSkills = skillDao.getAllSkillsSnapshot()
        val recentTasks = taskHistoryDao.observeRecentTasks().first()
        val allNotesTasks = noteTaskDao.getAllSnapshot()
        return MemoryContextBuilder.formatMemoryPromptContext(
            memories = allMemories,
            skills = allSkills,
            recentTasks = recentTasks,
            notesTasks = allNotesTasks
        )
    }

    // --- Location & Weather + Notes & Ordered Tasks ---

    suspend fun checkWeatherForConversation(
        explicitLocation: String?,
        timeframeHint: String?
    ): String {
        refreshPermissions()
        return when (val result = locationWeatherService.getWeather(explicitLocation, timeframeHint)) {
            is WeatherLookupResult.Success -> result.spokenSummary
            is WeatherLookupResult.PermissionNeeded -> result.message
            is WeatherLookupResult.Error -> result.message
        }
    }

    fun addTasksBatch(
        items: List<String>,
        category: String = "General",
        dueHint: String? = null
    ) {
        val cleanItems = items.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (cleanItems.isEmpty()) return
        scope.launch {
            insertTasksBatchInternal(cleanItems, category, dueHint)
        }
    }

    fun addOrUpdateNoteTask(
        existingId: Long?,
        entryType: NoteTaskType,
        title: String,
        content: String,
        category: String = "General",
        dueHint: String? = null
    ) {
        val cleanTitle = title.trim()
        val cleanContent = content.trim()
        if (cleanTitle.isEmpty() && cleanContent.isEmpty()) return

        scope.launch {
            val now = System.currentTimeMillis()
            if (existingId != null && existingId > 0L) {
                val existing = noteTaskDao.getAllSnapshot().firstOrNull { it.id == existingId }
                if (existing != null) {
                    noteTaskDao.update(
                        existing.copy(
                            entryType = entryType.name,
                            title = cleanTitle.ifEmpty { cleanContent.take(48) },
                            content = cleanContent,
                            category = category.trim().ifEmpty { "General" },
                            dueHint = dueHint?.trim()?.ifEmpty { null },
                            updatedAt = now
                        )
                    )
                    return@launch
                }
            }

            if (entryType == NoteTaskType.TASK) {
                val nextPos = noteTaskDao.getMaxActiveTaskPosition() + 1
                noteTaskDao.insert(
                    NoteTaskEntity(
                        entryType = NoteTaskType.TASK.name,
                        title = cleanTitle.ifEmpty { cleanContent.take(64) },
                        content = cleanContent,
                        category = category.trim().ifEmpty { "General" },
                        position = nextPos,
                        isCompleted = false,
                        dueHint = dueHint?.trim()?.ifEmpty { null },
                        createdAt = now,
                        updatedAt = now
                    )
                )
            } else {
                noteTaskDao.insert(
                    NoteTaskEntity(
                        entryType = NoteTaskType.NOTE.name,
                        title = cleanTitle.ifEmpty { cleanContent.take(48) },
                        content = cleanContent.ifEmpty { cleanTitle },
                        category = category.trim().ifEmpty { "Notes" },
                        position = 0,
                        isCompleted = false,
                        dueHint = null,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
        }
    }

    fun toggleTaskCompleted(id: Long, completed: Boolean) {
        scope.launch {
            val now = System.currentTimeMillis()
            noteTaskDao.setCompleted(
                id = id,
                completed = completed,
                completedAt = if (completed) now else null,
                updatedAt = now
            )
            resequenceActiveTasks()
        }
    }

    fun deleteNoteTask(id: Long) {
        scope.launch {
            noteTaskDao.deleteById(id)
            resequenceActiveTasks()
        }
    }

    fun clearCompletedTasks() {
        scope.launch {
            noteTaskDao.clearCompletedTasks()
            resequenceActiveTasks()
        }
    }

    fun getInstalledNotesApps(): List<InstalledAppsResolver.NotesAppCandidate> {
        return InstalledAppsResolver.findInstalledNotesApps(context)
    }

    fun shareTasksOrNoteToExternalApp(
        appName: String? = null,
        noteId: Long? = null
    ): String {
        val snapshot = notesAndTasks.value
        val (title, body) = if (noteId != null) {
            val targetNote = snapshot.firstOrNull { it.id == noteId }
            if (targetNote != null) {
                targetNote.title to targetNote.content.ifBlank { targetNote.title }
            } else {
                "Nova Notes & Tasks" to buildExportText(snapshot)
            }
        } else {
            "Nova Tasks & Notes" to buildExportText(snapshot)
        }
        val (launched, label) = InstalledAppsResolver.shareToNotesApp(
            context = context,
            title = title,
            body = body,
            preferredAppName = appName
        )
        return if (launched) {
            "Sent to $label."
        } else {
            "Couldn't find an external notes app installed to open."
        }
    }

    private fun buildExportText(entries: List<NoteTaskEntity>): String {
        val tasks = NotesTasksHelper.activeTasksOrdered(entries)
        val notes = NotesTasksHelper.allNotesOrdered(entries)
        return buildString {
            if (tasks.isNotEmpty()) {
                append("Tasks:\n")
                tasks.forEachIndexed { idx, task ->
                    append("${idx + 1}. ${task.title}")
                    task.dueHint?.takeIf { it.isNotBlank() }?.let { append(" ($it)") }
                    append('\n')
                }
            }
            if (notes.isNotEmpty()) {
                if (isNotEmpty()) append('\n')
                append("Notes:\n")
                notes.forEach { note ->
                    append("- ${note.title}: ${note.content}\n")
                }
            }
        }.trim().ifEmpty { "No tasks or notes yet." }
    }

    private suspend fun insertTasksBatchInternal(
        items: List<String>,
        category: String = "General",
        dueHint: String? = null
    ): Int {
        val existingActive = noteTaskDao.getActiveTasksOrdered()
        val existingTitles = existingActive.map { it.title.trim().lowercase() }.toSet()
        var nextPos = (existingActive.maxOfOrNull { it.position } ?: 0) + 1
        val now = System.currentTimeMillis()
        val toInsert = mutableListOf<NoteTaskEntity>()

        for (rawItem in items) {
            val clean = rawItem.trim()
            if (clean.isEmpty() || clean.lowercase() in existingTitles) continue
            toInsert += NoteTaskEntity(
                entryType = NoteTaskType.TASK.name,
                title = clean,
                content = "",
                category = category,
                position = nextPos++,
                isCompleted = false,
                dueHint = dueHint?.trim()?.ifEmpty { null },
                createdAt = now,
                updatedAt = now
            )
        }
        if (toInsert.isNotEmpty()) {
            noteTaskDao.insertAll(toInsert)
        }
        return toInsert.size
    }

    private suspend fun resequenceActiveTasks() {
        val active = noteTaskDao.getActiveTasksOrdered()
        val now = System.currentTimeMillis()
        val changed = active.mapIndexedNotNull { idx, task ->
            val desiredPos = idx + 1
            if (task.position != desiredPos) {
                task.copy(position = desiredPos, updatedAt = now)
            } else {
                null
            }
        }
        if (changed.isNotEmpty()) {
            noteTaskDao.updateAll(changed)
        }
    }

    private suspend fun executeDirectNotesCommand(cmd: DirectNotesCommand): String {
        val snapshot = noteTaskDao.getAllSnapshot()
        return when (cmd) {
            is DirectNotesCommand.GetTaskByIndex ->
                NotesTasksHelper.formatSingleTaskReply(snapshot, cmd.oneBasedOrLast)
            is DirectNotesCommand.ListActiveTasks ->
                NotesTasksHelper.formatTaskListForVoice(snapshot)
            is DirectNotesCommand.ListNotes ->
                NotesTasksHelper.formatNotesListForVoice(snapshot)
            is DirectNotesCommand.AddTasks -> {
                val added = insertTasksBatchInternal(cmd.items)
                val updated = noteTaskDao.getAllSnapshot()
                if (added == 0) {
                    "Those tasks are already on your list. ${NotesTasksHelper.formatTaskListForVoice(updated)}"
                } else {
                    val activeCount = NotesTasksHelper.activeTasksOrdered(updated).size
                    "Added $added task${if (added == 1) "" else "s"}: ${cmd.items.joinToString(", ")}. You now have $activeCount active task${if (activeCount == 1) "" else "s"}."
                }
            }
            is DirectNotesCommand.SaveNote -> {
                val now = System.currentTimeMillis()
                noteTaskDao.insert(
                    NoteTaskEntity(
                        entryType = NoteTaskType.NOTE.name,
                        title = cmd.title,
                        content = cmd.content,
                        category = "Notes",
                        position = 0,
                        isCompleted = false,
                        createdAt = now,
                        updatedAt = now
                    )
                )
                "Saved note \"${cmd.title}\"."
            }
            is DirectNotesCommand.UpdateNote -> {
                val target = NotesTasksHelper.resolveNoteByIndexOrQuery(
                    entries = snapshot,
                    index = cmd.index,
                    query = cmd.titleQuery,
                    fallbackToLatestIfAmbiguous = true
                )
                if (target == null) {
                    val notesCount = NotesTasksHelper.allNotesOrdered(snapshot).size
                    if (notesCount == 0) {
                        val now = System.currentTimeMillis()
                        val fallbackTitle = cmd.newTitle?.takeIf { it.isNotBlank() }
                            ?: cmd.titleQuery?.replaceFirstChar { it.uppercase() }?.take(48)
                            ?: cmd.newContent.split('.', '\n').firstOrNull()?.take(48)?.trim().orEmpty().ifEmpty { "Quick Note" }
                        noteTaskDao.insert(
                            NoteTaskEntity(
                                entryType = NoteTaskType.NOTE.name,
                                title = fallbackTitle,
                                content = cmd.newContent,
                                category = "Notes",
                                position = 0,
                                isCompleted = false,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                        "You didn't have an existing note yet, so I created \"$fallbackTitle\"."
                    } else {
                        "I couldn't tell which note to update. ${NotesTasksHelper.formatNotesListForVoice(snapshot)}"
                    }
                } else {
                    val mergedContent = NotesTasksHelper.mergeUpdatedNoteContent(
                        existingContent = target.content,
                        incomingText = cmd.newContent,
                        append = cmd.append
                    )
                    val updatedTitle = cmd.newTitle?.trim()?.takeIf { it.isNotEmpty() } ?: target.title
                    noteTaskDao.update(
                        target.copy(
                            title = updatedTitle,
                            content = mergedContent,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    if (cmd.append) {
                        "Added that to your existing note \"$updatedTitle\"."
                    } else {
                        "Updated your existing note \"$updatedTitle\"."
                    }
                }
            }
            is DirectNotesCommand.GetNote -> {
                val target = NotesTasksHelper.resolveNoteByIndexOrQuery(
                    entries = snapshot,
                    index = cmd.index,
                    query = cmd.query,
                    fallbackToLatestIfAmbiguous = true
                )
                if (target == null) {
                    NotesTasksHelper.formatNotesListForVoice(snapshot)
                } else {
                    val body = target.content.takeIf { it.isNotBlank() } ?: "(empty)"
                    "Note \"${target.title}\": $body"
                }
            }
            is DirectNotesCommand.DeleteNote -> {
                val target = NotesTasksHelper.resolveNoteByIndexOrQuery(
                    entries = snapshot,
                    index = cmd.index,
                    query = cmd.query,
                    fallbackToLatestIfAmbiguous = false
                )
                if (target == null) {
                    "I couldn't find that note to remove. ${NotesTasksHelper.formatNotesListForVoice(snapshot)}"
                } else {
                    noteTaskDao.deleteById(target.id)
                    "Deleted note \"${target.title}\"."
                }
            }
            is DirectNotesCommand.CompleteTask -> {
                val target = NotesTasksHelper.resolveTaskByIndexOrQuery(snapshot, cmd.index, cmd.query)
                if (target == null) {
                    "I couldn't find that task. ${NotesTasksHelper.formatTaskListForVoice(snapshot)}"
                } else {
                    val now = System.currentTimeMillis()
                    noteTaskDao.setCompleted(target.id, true, now, now)
                    resequenceActiveTasks()
                    "Marked \"${target.title}\" as completed."
                }
            }
            is DirectNotesCommand.DeleteTask -> {
                val target = NotesTasksHelper.resolveTaskByIndexOrQuery(snapshot, cmd.index, cmd.query)
                if (target == null) {
                    "I couldn't find that task to remove. ${NotesTasksHelper.formatTaskListForVoice(snapshot)}"
                } else {
                    noteTaskDao.deleteById(target.id)
                    resequenceActiveTasks()
                    "Removed task \"${target.title}\"."
                }
            }
            is DirectNotesCommand.ShareToExternalApp -> {
                val (ok, label) = InstalledAppsResolver.shareToNotesApp(
                    context = context,
                    title = "Nova Tasks & Notes",
                    body = buildExportText(snapshot),
                    preferredAppName = cmd.appName
                )
                if (ok) "Shared your tasks and notes to $label." else "No external notes app was found to handle that share request."
            }
        }
    }

    private suspend fun handleManageNotesTasksArgs(args: Map<String, String>): String {
        val action = args["action"]?.trim()?.uppercase().orEmpty()
        val itemsRaw = args["items"].orEmpty()
        val title = args["title"].orEmpty()
        val newTitle = args["newTitle"]?.takeIf { it.isNotBlank() }
        val content = args["content"].orEmpty()
        val appendFlag = args["append"]?.equals("true", ignoreCase = true) == true
        val index = args["index"]?.toIntOrNull()
            ?: NotesTasksHelper.parseOrdinalIndex(title.ifBlank { content })
        val appName = args["appName"]?.takeIf { it.isNotBlank() }

        return when (action) {
            "ADD_TASKS", "ADD_TASK" -> {
                val parsedItems = when {
                    itemsRaw.isNotBlank() -> NotesTasksHelper.splitBatchItems(itemsRaw)
                    title.isNotBlank() -> NotesTasksHelper.splitBatchItems(title)
                    content.isNotBlank() -> NotesTasksHelper.splitBatchItems(content)
                    else -> emptyList()
                }
                if (parsedItems.isEmpty()) {
                    "Tell me which tasks you'd like me to add."
                } else {
                    executeDirectNotesCommand(DirectNotesCommand.AddTasks(parsedItems))
                }
            }
            "ADD_NOTE", "SAVE_NOTE", "CREATE_NOTE" -> {
                val body = content.ifBlank { title }
                val noteTitle = title.ifBlank { body.take(48) }.ifBlank { "Quick Note" }
                if (body.isBlank()) {
                    "What would you like the note to say?"
                } else {
                    executeDirectNotesCommand(DirectNotesCommand.SaveNote(noteTitle, body))
                }
            }
            "UPDATE_NOTE", "EDIT_NOTE", "MODIFY_NOTE", "APPEND_NOTE" -> {
                val isAppend = action == "APPEND_NOTE" || appendFlag
                val body = content.ifBlank { itemsRaw }
                if (body.isBlank() && newTitle == null) {
                    "Tell me what text you want to put in that note."
                } else {
                    executeDirectNotesCommand(
                        DirectNotesCommand.UpdateNote(
                            index = index,
                            titleQuery = title.takeIf { it.isNotBlank() },
                            newTitle = newTitle,
                            newContent = body,
                            append = isAppend
                        )
                    )
                }
            }
            "GET_NOTE", "READ_NOTE" -> {
                executeDirectNotesCommand(
                    DirectNotesCommand.GetNote(
                        index = index,
                        query = title.ifBlank { content }.takeIf { it.isNotBlank() }
                    )
                )
            }
            "DELETE_NOTE", "REMOVE_NOTE" -> {
                executeDirectNotesCommand(
                    DirectNotesCommand.DeleteNote(
                        index = index,
                        query = title.ifBlank { content }.takeIf { it.isNotBlank() }
                    )
                )
            }
            "GET_TASK" -> {
                val targetIndex = index ?: 1
                NotesTasksHelper.formatSingleTaskReply(noteTaskDao.getAllSnapshot(), targetIndex)
            }
            "LIST_TASKS" -> NotesTasksHelper.formatTaskListForVoice(noteTaskDao.getAllSnapshot())
            "LIST_NOTES" -> NotesTasksHelper.formatNotesListForVoice(noteTaskDao.getAllSnapshot())
            "COMPLETE_TASK" -> executeDirectNotesCommand(DirectNotesCommand.CompleteTask(index, title.ifBlank { content }))
            "DELETE_TASK" -> executeDirectNotesCommand(DirectNotesCommand.DeleteTask(index, title.ifBlank { content }))
            "SHARE_EXTERNAL", "OPEN_NOTES_APP" -> {
                val snapshot = noteTaskDao.getAllSnapshot()
                val body = content.takeIf { it.isNotBlank() } ?: buildExportText(snapshot)
                val shareTitle = title.takeIf { it.isNotBlank() } ?: "Nova Tasks & Notes"
                val (ok, label) = InstalledAppsResolver.shareToNotesApp(
                    context = context,
                    title = shareTitle,
                    body = body,
                    preferredAppName = appName
                )
                if (ok) "Opened $label with your note and task items." else "Couldn't open an external notes app on this device."
            }
            else -> NotesTasksHelper.formatTaskListForVoice(noteTaskDao.getAllSnapshot())
        }
    }

    private fun looksLikeMultiStepPlanRequest(text: String): Boolean {
        val lower = text.lowercase()
        val connectors = listOf(" and then ", " then ", " summarize", " summary", " email", " online", " research", " organize", " draft ")
        return connectors.count { lower.contains(it) } >= 2 ||
            (lower.contains("email") && (lower.contains("online") || lower.contains("search") || lower.contains("summar")))
    }

    // --- Phase 2: Skills Library CRUD & Execution ---

    fun saveSkill(
        existingId: Long?,
        name: String,
        description: String,
        triggerPhrasesCsv: String,
        definition: WorkflowDefinition,
        onSaved: () -> Unit = {}
    ) {
        scope.launch {
            val now = System.currentTimeMillis()
            val cleanName = name.trim().ifEmpty { "Untitled Skill" }
            val normalizedDef = definition.copy(
                purpose = description.trim().ifEmpty { definition.purpose },
                triggerPhrases = triggerPhrasesCsv
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            )
            val json = WorkflowSerializer.encodeDefinition(normalizedDef)
            if (existingId != null && existingId > 0L) {
                val prev = skillDao.getSkillById(existingId)
                if (prev != null) {
                    skillDao.updateSkill(
                        prev.copy(
                            name = cleanName,
                            description = normalizedDef.purpose,
                            workflowJson = json,
                            triggerPhrasesCsv = triggerPhrasesCsv.trim(),
                            updatedAt = now
                        )
                    )
                }
            } else {
                skillDao.insertSkill(
                    SkillEntity(
                        name = cleanName,
                        description = normalizedDef.purpose,
                        workflowJson = json,
                        triggerPhrasesCsv = triggerPhrasesCsv.trim().ifEmpty { cleanName.lowercase() },
                        isFromDemonstration = false,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
            syncWorkflowMemory(cleanName, normalizedDef.purpose)
            onSaved()
        }
    }

    fun renameSkill(skillId: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        scope.launch {
            skillDao.renameSkill(skillId, clean, System.currentTimeMillis())
        }
    }

    fun deleteSkill(skillId: Long) {
        scope.launch {
            skillDao.deleteSkill(skillId)
        }
    }

    fun clearSkillLogs() {
        scope.launch {
            skillExecutionLogDao.clearAllLogs()
        }
    }

    fun runSkillById(skillId: Long) {
        scope.launch {
            val skill = skillDao.getSkillById(skillId) ?: return@launch
            launchSkillWorkflow(skill, emptyMap())
        }
    }

    fun launchSkillWorkflow(skill: SkillEntity, prefilledParams: Map<String, String>) {
        val def = WorkflowSerializer.decodeDefinition(skill.workflowJson)
        val missingRequired = def.parameters.filter { param ->
            param.required && prefilledParams[param.key].isNullOrBlank()
        }
        if (missingRequired.isNotEmpty() || (def.parameters.isNotEmpty() && prefilledParams.isEmpty())) {
            val defaults = def.parameters.associate { p ->
                p.key to (prefilledParams[p.key] ?: p.defaultValue)
            }
            _pendingSkillParams.value = PendingSkillParameterPrompt(
                skillId = skill.id,
                skillName = skill.name,
                definition = def,
                prefilledValues = defaults
            )
            return
        }

        if (def.requiresConfirmation || def.steps.any { it.requiresConfirmation }) {
            _pendingSkillConfirmation.value = Triple(skill, def, prefilledParams)
            return
        }

        executeSkillNow(skill, def, prefilledParams)
    }

    fun dismissSkillParameterPrompt() {
        _pendingSkillParams.value = null
    }

    fun submitSkillParametersAndRun(paramValues: Map<String, String>) {
        val prompt = _pendingSkillParams.value ?: return
        _pendingSkillParams.value = null
        scope.launch {
            val skill = skillDao.getSkillById(prompt.skillId) ?: return@launch
            if (prompt.definition.requiresConfirmation || prompt.definition.steps.any { it.requiresConfirmation }) {
                _pendingSkillConfirmation.value = Triple(skill, prompt.definition, paramValues)
            } else {
                executeSkillNow(skill, prompt.definition, paramValues)
            }
        }
    }

    fun confirmPendingSkillExecution() {
        val pending = _pendingSkillConfirmation.value ?: return
        _pendingSkillConfirmation.value = null
        executeSkillNow(pending.first, pending.second, pending.third)
    }

    fun cancelPendingSkillExecution() {
        _pendingSkillConfirmation.value = null
    }

    fun pauseWorkflowExecution() {
        workflowEngine.pause()
    }

    fun resumeWorkflowExecution() {
        workflowEngine.resume()
    }

    fun stopWorkflowExecution() {
        _userAssistancePrompt.value = null
        workflowEngine.stop()
    }

    fun resolveUserAssistance(resolution: AssistanceResolution) {
        _userAssistancePrompt.value = null
        workflowEngine.resolveUserAssistance(resolution)
    }

    private fun executeSkillNow(
        skill: SkillEntity,
        definition: WorkflowDefinition,
        paramValues: Map<String, String>
    ) {
        scope.launch {
            val convId = ensureActiveConversation()
            val currentSettings = settingsRepository.settingsFlow.first()
            val startedAt = System.currentTimeMillis()

            val result = workflowEngine.executeWorkflow(
                workflowName = skill.name,
                definition = definition,
                parameterValues = paramValues,
                onAdaptFailedStep = { step, failureReason, screenSummary ->
                    adaptWorkflowStepWithAi(step, failureReason, screenSummary, currentSettings)
                },
                onRequestUserAssistance = { stepIndex, totalSteps, reason, screenSummary ->
                    _userAssistancePrompt.value = UserAssistancePrompt(
                        skillId = skill.id,
                        workflowName = skill.name,
                        stepIndex = stepIndex,
                        totalSteps = totalSteps,
                        failureReason = reason,
                        currentScreenSummary = screenSummary
                    )
                    speakIfEnabled(
                        "I need a hand on step $stepIndex of ${skill.name}. $reason",
                        currentSettings
                    )
                }
            )

            definition.steps
                .filter { it.action == AutomationActionType.OPEN_APP }
                .forEach { step -> recordFrequentAppUsage(step.appName, step.packageName) }

            val finishedAt = System.currentTimeMillis()
            val finalStatus = result.finalState.name
            skillDao.recordSkillRun(skill.id, finalStatus, finishedAt)
            skillExecutionLogDao.insertLog(
                SkillExecutionLogEntity(
                    skillId = skill.id,
                    skillName = skill.name,
                    status = finalStatus,
                    stepsCompleted = result.stepsCompleted,
                    totalSteps = result.totalSteps,
                    parametersUsedJson = WorkflowSerializer.encodeParams(paramValues),
                    stepLogsJson = WorkflowSerializer.encodeStepLogs(result.stepLogs),
                    summaryMessage = result.summaryMessage,
                    startedAt = startedAt,
                    finishedAt = finishedAt
                )
            )

            if (result.finalState == WorkflowExecutionState.COMPLETED) {
                recordPreviousTaskMemory(skill.name, result.summaryMessage)
            }

            val role = if (result.finalState == WorkflowExecutionState.COMPLETED) {
                MessageRole.SYSTEM
            } else {
                MessageRole.ASSISTANT
            }
            messageDao.insertMessage(
                MessageEntity(
                    conversationId = convId,
                    role = role.name,
                    content = result.summaryMessage,
                    isOfflineResponse = !isOnline.value,
                    actionSummary = "Skill: ${skill.name}",
                    timestamp = finishedAt
                )
            )
            speakIfEnabled(result.summaryMessage, currentSettings)
        }
    }

    private suspend fun adaptWorkflowStepWithAi(
        step: WorkflowStep,
        failureReason: String,
        screenSummary: String?,
        currentSettings: NovaSettings
    ): List<AutomationStep>? {
        if (!networkMonitor.checkCurrentlyOnline() || screenSummary.isNullOrBlank()) return null
        val apiKey = secureKeyStore.getEffectiveGroqApiKey()
        if (apiKey.isBlank()) return null
        val asAutomation = AutomationStep(
            action = step.action,
            appName = step.appName,
            packageName = step.packageName,
            targetText = step.targetText,
            targetDescription = step.targetDescription,
            targetViewId = step.targetViewId,
            inputText = step.inputText,
            direction = step.direction,
            delayMs = step.delayMs
        )
        return groqClient.adaptFailedUiStep(
            apiKey = apiKey,
            model = currentSettings.groqModel,
            failedStep = asAutomation,
            failureReason = failureReason,
            activeScreenSummary = screenSummary
        )
    }

    private suspend fun adaptAutomationStepWithAi(
        step: AutomationStep,
        failureReason: String,
        screenSummary: String?,
        currentSettings: NovaSettings
    ): List<AutomationStep>? {
        if (!networkMonitor.checkCurrentlyOnline() || screenSummary.isNullOrBlank()) return null
        val apiKey = secureKeyStore.getEffectiveGroqApiKey()
        if (apiKey.isBlank()) return null
        return groqClient.adaptFailedUiStep(
            apiKey = apiKey,
            model = currentSettings.groqModel,
            failedStep = step,
            failureReason = failureReason,
            activeScreenSummary = screenSummary
        )
    }

    private suspend fun handleOfflineTurn(
        convId: Long,
        text: String,
        currentSettings: NovaSettings
    ) {
        val directNotesCmd = NotesTasksHelper.parseDirectCommand(text)
        if (directNotesCmd != null) {
            val replyText = executeDirectNotesCommand(directNotesCmd)
            recordAssistantReply(
                conversationId = convId,
                text = replyText,
                isOffline = true,
                actionSummary = "Tasks & Notes (Offline)"
            )
            speakIfEnabled(replyText, currentSettings)
            return
        }

        val localRoute = OfflineCommandRouter.route(text)
        if (localRoute != null) {
            recordAssistantReply(
                conversationId = convId,
                text = localRoute.spokenAndDisplayText,
                isOffline = true,
                actionSummary = localRoute.automationPlan?.summary
            )
            speakIfEnabled(localRoute.spokenAndDisplayText, currentSettings)
            localRoute.automationPlan?.let { plan ->
                handleAutomationPlan(convId, text, plan, currentSettings)
            }
        } else {
            val offlineMsg = "You're currently offline. I can still speak locally, manage your tasks and notes, and run device actions like \"Open Chrome\", \"Scroll down\", or \"Go home\", while conversational AI requires an internet connection."
            recordAssistantReply(convId, offlineMsg, isOffline = true, actionSummary = null)
            speakIfEnabled(offlineMsg, currentSettings)
        }
    }

    private suspend fun handleTaskPlan(
        conversationId: Long,
        instruction: String,
        plan: TaskPlan,
        settings: NovaSettings
    ) {
        val taskId = taskHistoryDao.insertTask(
            TaskHistoryEntity(
                instruction = instruction,
                planSummary = plan.summary,
                status = if (plan.requiresConfirmation) {
                    TaskExecutionStatus.PENDING_CONFIRMATION.name
                } else {
                    TaskExecutionStatus.RUNNING.name
                },
                stepsExecuted = 0,
                totalSteps = plan.stages.size,
                feedbackMessage = if (plan.requiresConfirmation) {
                    "Awaiting user confirmation."
                } else {
                    plan.explanation.ifBlank { "Starting multi-stage plan..." }
                },
                createdAt = System.currentTimeMillis()
            )
        )

        if (plan.requiresConfirmation) {
            val reason = plan.confirmationPrompt
                ?: "Please confirm before Nova runs: ${plan.summary}"
            _pendingConfirmation.value = PendingConfirmationTask(
                taskId = taskId,
                originalInstruction = instruction,
                plan = AutomationPlan(summary = plan.summary, requiresConfirmation = true, confirmationPrompt = reason),
                reason = reason,
                taskPlan = plan
            )
            return
        }

        runTaskPlanStages(conversationId, taskId, instruction, plan, settings)
    }

    private suspend fun runTaskPlanStages(
        conversationId: Long,
        taskId: Long,
        originalInstruction: String,
        plan: TaskPlan,
        settings: NovaSettings
    ) {
        val total = plan.stages.size
        var completed = 0
        val contextVars = mutableMapOf<String, String>()
        var directStageAnswer: String? = null

        for ((index, stage) in plan.stages.withIndex()) {
            val explanation = stage.explanation.ifBlank { stage.type.name.replace('_', ' ').lowercase() }
            _executionProgress.value = "Stage ${index + 1}/$total: $explanation"
            taskHistoryDao.updateTaskStatus(
                id = taskId,
                status = TaskExecutionStatus.RUNNING.name,
                stepsExecuted = completed,
                feedbackMessage = "Stage ${index + 1}/$total: $explanation"
            )

            when (stage.type) {
                TaskStageType.WEB_RESEARCH -> {
                    val query = resolvePlanTemplate(stage.query ?: originalInstruction, contextVars)
                    val researchResult = webResearchTool.searchOnline(query)
                    if (researchResult.findings.isEmpty()) {
                        _executionProgress.value = null
                        val failMsg = researchResult.errorMessage
                            ?: "Couldn't retrieve online sources for \"$query\"."
                        failTaskPlan(conversationId, taskId, completed, failMsg, settings)
                        return
                    }
                    contextVars["research_findings"] = researchResult.combinedContext
                    contextVars["last_result"] = researchResult.combinedContext
                    messageDao.insertMessage(
                        MessageEntity(
                            conversationId = conversationId,
                            role = MessageRole.SYSTEM.name,
                            content = "Collected ${researchResult.findings.size} online source(s) for \"$query\".",
                            isOfflineResponse = false,
                            actionSummary = "Web Research (${index + 1}/$total)",
                            timestamp = System.currentTimeMillis()
                        )
                    )
                    completed++
                }

                TaskStageType.ORGANIZE_SUMMARY -> {
                    val sourceMaterial = listOfNotNull(
                        contextVars["research_findings"]?.takeIf { it.isNotBlank() },
                        contextVars["weather_report"]?.takeIf { it.isNotBlank() },
                        contextVars["notes_result"]?.takeIf { it.isNotBlank() },
                        contextVars["screen_text"]?.takeIf { it.isNotBlank() },
                        contextVars["last_result"]?.takeIf { it.isNotBlank() }
                    ).distinct().joinToString("\n\n---\n\n")

                    if (sourceMaterial.isBlank()) {
                        completed++
                        continue
                    }

                    val apiKey = secureKeyStore.getEffectiveGroqApiKey()
                    val summaryOutcome = if (apiKey.isNotBlank() && networkMonitor.checkCurrentlyOnline()) {
                        groqClient.organizeInformation(
                            apiKey = apiKey,
                            model = settings.groqModel,
                            instruction = stage.summaryInstruction ?: originalInstruction,
                            rawSources = sourceMaterial,
                            memoryContext = buildMemoryPromptSnapshot()
                        )
                    } else {
                        Result.success(sourceMaterial.take(1600))
                    }

                    val summaryText = summaryOutcome.getOrElse { sourceMaterial.take(1600) }
                    contextVars["summary"] = summaryText
                    contextVars["research_summary"] = summaryText
                    contextVars["last_result"] = summaryText

                    messageDao.insertMessage(
                        MessageEntity(
                            conversationId = conversationId,
                            role = MessageRole.ASSISTANT.name,
                            content = summaryText,
                            isOfflineResponse = false,
                            actionSummary = "Organized Summary (${index + 1}/$total)",
                            timestamp = System.currentTimeMillis()
                        )
                    )
                    completed++
                }

                TaskStageType.READ_SCREEN -> {
                    val screen = NovaAccessibilityService.instance?.inspectActiveScreenSummary(maxItems = 24)
                    if (screen.isNullOrBlank()) {
                        _executionProgress.value = null
                        failTaskPlan(
                            conversationId,
                            taskId,
                            completed,
                            "Unable to inspect active screen because Nova Accessibility Service isn't active.",
                            settings
                        )
                        return
                    }
                    contextVars["screen_text"] = screen
                    contextVars["last_result"] = screen
                    completed++
                }

                TaskStageType.CHECK_WEATHER -> {
                    val resolvedLocation = stage.weatherLocation?.let { resolvePlanTemplate(it, contextVars) }
                    val weatherReply = checkWeatherForConversation(resolvedLocation, stage.weatherTimeframe)
                    contextVars["weather_report"] = weatherReply
                    contextVars["last_result"] = weatherReply
                    directStageAnswer = weatherReply
                    recordAssistantReply(
                        conversationId = conversationId,
                        text = weatherReply,
                        isOffline = false,
                        actionSummary = "Local Weather"
                    )
                    completed++
                }

                TaskStageType.MANAGE_NOTES_TASKS -> {
                    val argMap = buildMap<String, String> {
                        stage.notesAction?.takeIf { it.isNotBlank() }?.let { put("action", it) }
                        if (stage.noteItems.isNotEmpty()) {
                            put("items", stage.noteItems.joinToString("\n") { resolvePlanTemplate(it, contextVars) })
                        }
                        stage.noteTitle?.takeIf { it.isNotBlank() }?.let { put("title", resolvePlanTemplate(it, contextVars)) }
                        stage.noteContent?.takeIf { it.isNotBlank() }?.let { put("content", resolvePlanTemplate(it, contextVars)) }
                        stage.noteIndex?.let { put("index", it.toString()) }
                        stage.noteAppName?.takeIf { it.isNotBlank() }?.let { put("appName", it) }
                    }
                    val notesReply = handleManageNotesTasksArgs(argMap)
                    contextVars["notes_result"] = notesReply
                    contextVars["last_result"] = notesReply
                    directStageAnswer = notesReply
                    recordAssistantReply(
                        conversationId = conversationId,
                        text = notesReply,
                        isOffline = !isOnline.value,
                        actionSummary = "Tasks & Notes"
                    )
                    completed++
                }

                TaskStageType.RUN_SKILL -> {
                    val allSkills = skillDao.getAllSkillsSnapshot()
                    val matched = stage.skillName?.let { SkillMatcher.findBestMatch(it, allSkills)?.skill }
                    if (matched == null) {
                        _executionProgress.value = null
                        failTaskPlan(
                            conversationId,
                            taskId,
                            completed,
                            "Could not find saved workflow \"${stage.skillName ?: "unknown"}\".",
                            settings
                        )
                        return
                    }
                    val def = WorkflowSerializer.decodeDefinition(matched.workflowJson)
                    val mergedParams = buildMap {
                        def.parameters.forEach { p -> put(p.key, p.defaultValue) }
                        stage.parameters.forEach { (k, v) -> put(k, resolvePlanTemplate(v, contextVars)) }
                    }
                    val wfResult = workflowEngine.executeWorkflow(
                        workflowName = matched.name,
                        definition = def,
                        parameterValues = mergedParams,
                        onAdaptFailedStep = { step, reason, screen ->
                            adaptWorkflowStepWithAi(step, reason, screen, settings)
                        },
                        onRequestUserAssistance = { sIdx, sTotal, reason, screen ->
                            _userAssistancePrompt.value = UserAssistancePrompt(
                                skillId = matched.id,
                                workflowName = matched.name,
                                stepIndex = sIdx,
                                totalSteps = sTotal,
                                failureReason = reason,
                                currentScreenSummary = screen
                            )
                        }
                    )
                    if (wfResult.finalState != WorkflowExecutionState.COMPLETED) {
                        _executionProgress.value = null
                        failTaskPlan(conversationId, taskId, completed, wfResult.summaryMessage, settings)
                        return
                    }
                    contextVars["last_result"] = wfResult.summaryMessage
                    completed++
                }

                TaskStageType.UI_AUTOMATION -> {
                    val resolvedSteps = stage.uiSteps.map { step ->
                        step.copy(inputText = step.inputText?.let { resolvePlanTemplate(it, contextVars) })
                    }
                    resolvedSteps
                        .filter { it.action == AutomationActionType.OPEN_APP }
                        .forEach { recordFrequentAppUsage(it.appName, it.packageName) }

                    val execResult = automationExecutor.executePlan(
                        plan = AutomationPlan(summary = stage.explanation.ifBlank { plan.summary }, steps = resolvedSteps),
                        onStepProgress = { sIdx, sTotal, desc ->
                            _executionProgress.value = "Stage ${index + 1}/$total • Step $sIdx/$sTotal: $desc"
                        },
                        onAdaptFailedStep = { step, reason, screen ->
                            adaptAutomationStepWithAi(step, reason, screen, settings)
                        }
                    )
                    if (!execResult.success) {
                        _executionProgress.value = null
                        failTaskPlan(conversationId, taskId, completed, execResult.message, settings)
                        return
                    }
                    execResult.screenSummary?.let {
                        contextVars["screen_text"] = it
                        contextVars["last_result"] = it
                    }
                    completed++
                }

                TaskStageType.SAVE_MEMORY -> {
                    persistMemorySignal(
                        MemorySignal(
                            category = stage.memoryCategory ?: MemoryCategory.CONVERSATION_CONTEXT.name,
                            title = stage.memoryTitle ?: plan.summary,
                            content = resolvePlanTemplate(
                                stage.memoryContent ?: contextVars["summary"] ?: contextVars["last_result"].orEmpty(),
                                contextVars
                            ),
                            importance = 4
                        )
                    )
                    completed++
                }

                TaskStageType.PREPARE_EMAIL -> {
                    _executionProgress.value = null
                    val subject = resolvePlanTemplate(
                        stage.emailSubject ?: "Summary: ${plan.summary}",
                        contextVars
                    )
                    val fallbackBody = contextVars["summary"] ?: contextVars["last_result"] ?: plan.summary
                    val rawBody = stage.emailBodyTemplate?.takeIf { it.isNotBlank() }?.let { tpl ->
                        val resolved = resolvePlanTemplate(tpl, contextVars)
                        if (resolved == tpl && contextVars["summary"] != null) {
                            "$resolved\n\n${contextVars["summary"]}"
                        } else {
                            resolved
                        }
                    } ?: fallbackBody

                    taskHistoryDao.updateTaskStatus(
                        id = taskId,
                        status = TaskExecutionStatus.PENDING_CONFIRMATION.name,
                        stepsExecuted = completed,
                        feedbackMessage = "Prepared email draft \"$subject\" — waiting for user approval."
                    )

                    _pendingExternalAction.value = PendingExternalAction(
                        taskId = taskId,
                        title = "Approve Prepared Email",
                        recipient = stage.emailTo.orEmpty(),
                        subject = subject,
                        body = rawBody,
                        reason = "Review or edit the recipient, subject, and summary below before Nova opens your email app."
                    )

                    speakIfEnabled(
                        "I've organized the results and prepared your email draft. Please review and approve it before sending.",
                        settings
                    )
                    return
                }
            }
        }

        _executionProgress.value = null
        val finalMsg = "Completed multi-step task: ${plan.summary}."
        taskHistoryDao.updateTaskStatus(
            id = taskId,
            status = TaskExecutionStatus.COMPLETED.name,
            stepsExecuted = completed,
            feedbackMessage = directStageAnswer ?: finalMsg
        )
        recordPreviousTaskMemory(plan.summary, (contextVars["summary"] ?: directStageAnswer)?.take(180) ?: finalMsg)
        val isSingleDirectAnswerStage = total == 1 && directStageAnswer != null
        if (!isSingleDirectAnswerStage) {
            messageDao.insertMessage(
                MessageEntity(
                    conversationId = conversationId,
                    role = MessageRole.SYSTEM.name,
                    content = finalMsg,
                    isOfflineResponse = false,
                    actionSummary = "Plan completed ($completed/$total)",
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        speakIfEnabled(directStageAnswer ?: finalMsg, settings)
    }

    private suspend fun failTaskPlan(
        conversationId: Long,
        taskId: Long,
        completed: Int,
        reason: String,
        settings: NovaSettings
    ) {
        taskHistoryDao.updateTaskStatus(
            id = taskId,
            status = TaskExecutionStatus.FAILED.name,
            stepsExecuted = completed,
            feedbackMessage = reason
        )
        messageDao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT.name,
                content = reason,
                isOfflineResponse = !isOnline.value,
                actionSummary = "Task needs attention",
                timestamp = System.currentTimeMillis()
            )
        )
        speakIfEnabled(reason, settings)
    }

    private fun resolvePlanTemplate(template: String, vars: Map<String, String>): String {
        var result = template
        vars.forEach { (k, v) ->
            result = result.replace("{{$k}}", v)
        }
        return result
    }

    private suspend fun handleAutomationPlan(
        conversationId: Long,
        instruction: String,
        plan: AutomationPlan,
        settings: NovaSettings
    ) {
        val taskId = taskHistoryDao.insertTask(
            TaskHistoryEntity(
                instruction = instruction,
                planSummary = plan.summary,
                status = if (plan.requiresConfirmation) {
                    TaskExecutionStatus.PENDING_CONFIRMATION.name
                } else {
                    TaskExecutionStatus.RUNNING.name
                },
                stepsExecuted = 0,
                totalSteps = plan.steps.size,
                feedbackMessage = if (plan.requiresConfirmation) {
                    "Awaiting user confirmation."
                } else {
                    "Starting automation..."
                },
                createdAt = System.currentTimeMillis()
            )
        )

        if (plan.requiresConfirmation) {
            val reason = plan.confirmationPrompt
                ?: "Please confirm before Nova runs: ${plan.summary}"
            _pendingConfirmation.value = PendingConfirmationTask(
                taskId = taskId,
                originalInstruction = instruction,
                plan = plan,
                reason = reason
            )
            return
        }

        runAutomationSteps(conversationId, taskId, plan, settings)
    }

    private suspend fun runAutomationSteps(
        conversationId: Long,
        taskId: Long,
        plan: AutomationPlan,
        settings: NovaSettings
    ) {
        taskHistoryDao.updateTaskStatus(
            id = taskId,
            status = TaskExecutionStatus.RUNNING.name,
            stepsExecuted = 0,
            feedbackMessage = "Running ${plan.steps.size} step(s)..."
        )

        plan.steps
            .filter { it.action == AutomationActionType.OPEN_APP }
            .forEach { step -> recordFrequentAppUsage(step.appName, step.packageName) }

        val result = automationExecutor.executePlan(
            plan = plan,
            onStepProgress = { stepIndex, totalSteps, desc ->
                _executionProgress.value = "Step $stepIndex/$totalSteps: $desc"
            },
            onAdaptFailedStep = { step, failureReason, screenSummary ->
                adaptAutomationStepWithAi(step, failureReason, screenSummary, settings)
            }
        )
        _executionProgress.value = null

        val status = if (result.success) {
            TaskExecutionStatus.COMPLETED.name
        } else {
            TaskExecutionStatus.FAILED.name
        }
        taskHistoryDao.updateTaskStatus(
            id = taskId,
            status = status,
            stepsExecuted = result.stepsExecuted,
            feedbackMessage = result.message
        )

        if (result.success) {
            recordPreviousTaskMemory(plan.summary, result.message)
        }

        val feedbackRole = if (result.success) MessageRole.SYSTEM else MessageRole.ASSISTANT
        messageDao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = feedbackRole.name,
                content = result.message,
                isOfflineResponse = !isOnline.value,
                actionSummary = if (result.success) "Action completed" else "Action needs attention",
                timestamp = System.currentTimeMillis()
            )
        )

        if (!result.success) {
            speakIfEnabled(result.message, settings)
        } else if (result.screenSummary != null) {
            speakIfEnabled("Here is what I found on your screen.", settings)
        }
    }

    private suspend fun recordAssistantReply(
        conversationId: Long,
        text: String,
        isOffline: Boolean,
        actionSummary: String?
    ) {
        val now = System.currentTimeMillis()
        messageDao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                role = MessageRole.ASSISTANT.name,
                content = text,
                isOfflineResponse = isOffline,
                actionSummary = actionSummary,
                timestamp = now
            )
        )
        conversationDao.updateConversationMeta(
            id = conversationId,
            title = conversations.value.firstOrNull { it.id == conversationId }?.title ?: "Nova Chat",
            updatedAt = now
        )
    }

    private fun speakIfEnabled(text: String, settings: NovaSettings) {
        if (settings.autoSpeakResponses && liveVoiceState.value == LiveVoiceState.DISCONNECTED) {
            textToSpeech.speak(
                text = text,
                speechRate = settings.ttsSpeechRate,
                pitch = settings.ttsPitch
            )
        }
    }

    private suspend fun ensureActiveConversation(): Long {
        val current = _activeConversationId.value
        if (current > 0L) return current

        val savedId = settingsRepository.settingsFlow.first().activeConversationId
        val existingList = conversationDao.observeConversations().first()
        val chosen = existingList.firstOrNull { it.id == savedId } ?: existingList.firstOrNull()
        if (chosen != null) {
            _activeConversationId.value = chosen.id
            insertWelcomeMessageIfEmpty(chosen.id)
            return chosen.id
        }

        val now = System.currentTimeMillis()
        val newId = conversationDao.insertConversation(
            ConversationEntity(
                title = "New Conversation",
                createdAt = now,
                updatedAt = now
            )
        )
        _activeConversationId.value = newId
        settingsRepository.setActiveConversationId(newId)
        insertWelcomeMessageIfEmpty(newId)
        return newId
    }

    private suspend fun insertWelcomeMessageIfEmpty(conversationId: Long) {
        val existing = messageDao.getRecentMessages(conversationId, 1)
        if (existing.isEmpty()) {
            messageDao.insertMessage(
                MessageEntity(
                    conversationId = conversationId,
                    role = MessageRole.ASSISTANT.name,
                    content = "Hi, I'm Nova. Ask me anything by voice or text, or ask me to open apps, search, and navigate your phone.",
                    isOfflineResponse = false,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
    }
}
