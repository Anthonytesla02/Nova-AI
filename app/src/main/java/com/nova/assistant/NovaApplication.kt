package com.nova.assistant

import android.app.Application
import com.nova.assistant.accessibility.AutomationExecutor
import com.nova.assistant.accessibility.DemonstrationRecorder
import com.nova.assistant.accessibility.NovaAccessibilityService
import com.nova.assistant.accessibility.WorkflowEngine
import com.nova.assistant.ai.GroqClient
import com.nova.assistant.ai.WebResearchTool
import com.nova.assistant.data.local.NovaDatabase
import com.nova.assistant.data.preferences.SecureKeyStore
import com.nova.assistant.data.preferences.SettingsRepository
import com.nova.assistant.location.LocationWeatherService
import com.nova.assistant.util.NetworkMonitor
import com.nova.assistant.voice.NovaSpeechRecognizer
import com.nova.assistant.voice.NovaTextToSpeech

class NovaApplication : Application() {

    lateinit var coordinator: NovaCoordinator
        private set

    override fun onCreate() {
        super.onCreate()

        val database = NovaDatabase.getInstance(this)
        val settingsRepository = SettingsRepository(this)
        val secureKeyStore = SecureKeyStore(this)
        val networkMonitor = NetworkMonitor(this)
        val speechRecognizer = NovaSpeechRecognizer(this)
        val textToSpeech = NovaTextToSpeech(this)
        val groqClient = GroqClient()
        val webResearchTool = WebResearchTool()
        val automationExecutor = AutomationExecutor(this)
        val demonstrationRecorder = DemonstrationRecorder(this)
        val workflowEngine = WorkflowEngine(this)
        val locationWeatherService = LocationWeatherService(this)

        NovaAccessibilityService.demonstrationRecorder = demonstrationRecorder

        coordinator = NovaCoordinator(
            context = this,
            database = database,
            settingsRepository = settingsRepository,
            secureKeyStore = secureKeyStore,
            networkMonitor = networkMonitor,
            speechRecognizer = speechRecognizer,
            textToSpeech = textToSpeech,
            groqClient = groqClient,
            webResearchTool = webResearchTool,
            automationExecutor = automationExecutor,
            demonstrationRecorder = demonstrationRecorder,
            workflowEngine = workflowEngine,
            locationWeatherService = locationWeatherService
        )

        NovaAccessibilityService.onScreenInteractionCue = { cue ->
            coordinator.emitAvatarScreenCue(cue)
        }
    }
}
