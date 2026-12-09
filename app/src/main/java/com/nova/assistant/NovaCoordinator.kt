package com.nova.assistant

import android.content.Context
import androidx.compose.ui.geometry.Offset
import com.nova.assistant.accessibility.AssistanceResolution
import com.nova.assistant.accessibility.AutomationExecutor
import com.nova.assistant.accessibility.DemonstrationRecorder
import com.nova.assistant.accessibility.NovaAccessibilityService
import com.nova.assistant.accessibility.WorkflowEngine
import com.nova.assistant.ai.GroqClient
import com.nova.assistant.ai.GroqResult
import com.nova.assistant.data.local.ConversationEntity
import com.nova.assistant.data.local.MessageEntity
import com.nova.assistant.data.local.NovaDatabase
import com.nova.assistant.data.local.SkillEntity
import com.nova.assistant.data.local.SkillExecutionLogEntity
import com.nova.assistant.data.local.TaskHistoryEntity
import com.nova.assistant.data.preferences.NovaSettings
import com.nova.assistant.data.preferences.SecureKeyStore
import com.nova.assistant.data.preferences.SettingsRepository
import com.nova.assistant.domain.AutomationPlan
import com.nova.assistant.domain.AvatarCueType
import com.nova.assistant.domain.AvatarScreenCue
import com.nova.assistant.domain.DemonstratedInteraction
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.LiveWorkflowProgress
import com.nova.assistant.domain.MessageRole
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.domain.OfflineCommandRouter
import com.nova.assistant.domain.OfflineSpeechStatus
import com.nova.assistant.domain.PendingConfirmationTask
import com.nova.assistant.domain.PendingSkillParameterPrompt
import com.nova.assistant.domain.PermissionSnapshot
import com.nova.assistant.domain.SkillMatcher
import com.nova.assistant.domain.TaskExecutionStatus
import com.nova.assistant.domain.UserAssistancePrompt
import com.nova.assistant.domain.WorkflowDefinition
import com.nova.assistant.domain.WorkflowExecutionState
import com.nova.assistant.domain.WorkflowSerializer
import com.nova.assistant.util.NetworkMonitor
import com.nova.assistant.util.PermissionHelper
import com.nova.assistant.voice.NovaSpeechRecognizer
import com.nova.assistant.voice.NovaTextToSpeech
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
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
    private val automationExecutor: AutomationExecutor,
    val demonstrationRecorder: DemonstrationRecorder,
    val workflowEngine: WorkflowEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val conversationDao = database.conversationDao()
    private val messageDao = database.messageDao()
    private val taskHistoryDao = database.taskHistoryDao()
    private val skillDao = database.skillDao()
    private val skillExecutionLogDao = database.skillExecutionLogDao()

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

    private val _availableGroqModels = MutableStateFlow<List<String>>(emptyList())
    val availableGroqModels: StateFlow<List<String>> = _availableGroqModels.asStateFlow()

    private val _isLoadingModels = MutableStateFlow(false)
    val isLoadingModels: StateFlow<Boolean> = _isLoadingModels.asStateFlow()

    private val _modelsFetchError = MutableStateFlow<String?>(null)
    val modelsFetchError: StateFlow<String?> = _modelsFetchError.asStateFlow()

    val settings: StateFlow<NovaSettings> = settingsRepository.settingsFlow.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = NovaSettings()
    )

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
    val isListening: StateFlow<Boolean> = speechRecognizer.isListening
    val isSpeaking: StateFlow<Boolean> = textToSpeech.isSpeaking
    val partialTranscript: StateFlow<String> = speechRecognizer.partialText
    val voiceRmsLevel: StateFlow<Float> = speechRecognizer.rmsLevel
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
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val skills: StateFlow<List<SkillEntity>> =
        skillDao.observeAllSkills().stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val skillExecutionLogs: StateFlow<List<SkillExecutionLogEntity>> =
        skillExecutionLogDao.observeAllLogs().stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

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

    val avatarState: StateFlow<NovaAvatarState> = combine(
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
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = NovaAvatarState.IDLE
    )

    init {
        scope.launch {
            ensureActiveConversation()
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
    }

    fun updateOverlayCenter(centerX: Float, centerY: Float) {
        _overlayCenterScreen.value = Offset(centerX, centerY)
    }

    fun setOverlayDragState(dragging: Boolean, deltaX: Float = 0f, deltaY: Float = 0f) {
        _isOverlayDragging.value = dragging
        _overlayDragDelta.value = if (dragging) Offset(deltaX, deltaY) else Offset.Zero
    }

    fun emitAvatarScreenCue(cue: AvatarScreenCue) {
        // React to live screen gestures whenever Demonstration Mode is recording or overlay is floating
        if (demonstrationRecorder.recordingState.value == DemonstrationRecordingState.RECORDING ||
            _overlayRunning.value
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
            return
        }

        // Interrupt any active spoken response immediately when the user wants to speak.
        if (isSpeaking.value) {
            textToSpeech.stop()
        }
        _errorBanner.value = null

        val currentSettings = settings.value
        speechRecognizer.startListening(
            preferOffline = currentSettings.preferOfflineSpeech,
            isOnline = isOnline.value,
            onFinalResult = { transcript ->
                submitUserMessage(transcript)
            },
            onError = { errMsg ->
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

                // Phase 2: Check whether user is invoking a saved skill by natural language
                val savedSkills = skillDao.getAllSkillsSnapshot()
                val skillMatch = SkillMatcher.findBestMatch(text, savedSkills)
                if (skillMatch != null && (SkillMatcher.hasRunSkillIntent(text) || skillMatch.score >= 85)) {
                    val def = WorkflowSerializer.decodeDefinition(skillMatch.skill.workflowJson)
                    val ack = "Found your \"${skillMatch.skill.name}\" skill (${def.steps.size} steps)."
                    recordAssistantReply(convId, ack, isOffline = !online, actionSummary = "Skill: ${skillMatch.skill.name}")
                    speakIfEnabled(ack, currentSettings)
                    launchSkillWorkflow(skillMatch.skill, skillMatch.extractedParameters)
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

                when (
                    val result = groqClient.generateReply(
                        apiKey = apiKey,
                        model = currentSettings.groqModel,
                        history = recentHistory,
                        userInput = text,
                        activeScreenSummary = screenContext
                    )
                ) {
                    is GroqResult.Success -> {
                        if (!result.resolvedModel.equals(currentSettings.groqModel, ignoreCase = true)) {
                            settingsRepository.setGroqModel(result.resolvedModel)
                        }
                        val reply = result.reply
                        recordAssistantReply(
                            conversationId = convId,
                            text = reply.spokenAndDisplayText,
                            isOffline = false,
                            actionSummary = reply.automationPlan?.summary
                        )
                        speakIfEnabled(reply.spokenAndDisplayText, currentSettings)

                        reply.automationPlan?.let { plan ->
                            handleAutomationPlan(convId, text, plan, currentSettings)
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
            runAutomationSteps(
                conversationId = convId,
                taskId = pending.taskId,
                plan = pending.plan,
                settings = currentSettings
            )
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
            _synthesizedDraft.value = null
            demonstrationRecorder.cancelRecording()
            onSaved(id)
        }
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

    private suspend fun handleOfflineTurn(
        convId: Long,
        text: String,
        currentSettings: NovaSettings
    ) {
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
            val offlineMsg = "You're currently offline. I can still speak locally and run device actions like \"Open Chrome\", \"Scroll down\", or \"Go home\", while conversational AI requires an internet connection."
            recordAssistantReply(convId, offlineMsg, isOffline = true, actionSummary = null)
            speakIfEnabled(offlineMsg, currentSettings)
        }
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

        val result = automationExecutor.executePlan(plan) { stepIndex, totalSteps, desc ->
            _executionProgress.value = "Step $stepIndex/$totalSteps: $desc"
        }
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
        if (settings.autoSpeakResponses) {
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
