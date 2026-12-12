package com.nova.assistant

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.VoiceSessionMode
import com.nova.assistant.ui.components.ExternalActionApprovalDialog
import com.nova.assistant.ui.components.NovaSplashScreen
import com.nova.assistant.ui.components.SkillConfirmationDialog
import com.nova.assistant.ui.components.SkillParametersDialog
import com.nova.assistant.ui.components.UserAssistanceDialog
import com.nova.assistant.ui.screens.AssistantScreen
import com.nova.assistant.ui.screens.HistoryScreen
import com.nova.assistant.ui.screens.MemoryScreen
import com.nova.assistant.ui.screens.SettingsAndPermissionsScreen
import com.nova.assistant.ui.screens.SkillsScreen
import com.nova.assistant.ui.screens.VoiceModeScreen
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaObsidian
import com.nova.assistant.ui.theme.NovaSurface
import com.nova.assistant.ui.theme.NovaSurfaceElevated
import com.nova.assistant.ui.theme.NovaTextSecondary
import com.nova.assistant.ui.theme.NovaTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val coordinator = (application as NovaApplication).coordinator
        handleVoiceIntent(intent, coordinator)

        setContent {
            NovaTheme {
                var showSplash by rememberSaveable { mutableStateOf(true) }
                Box(modifier = Modifier.fillMaxSize()) {
                    NovaRootShell(coordinator = coordinator)
                    AnimatedVisibility(
                        visible = showSplash,
                        exit = fadeOut(animationSpec = tween(360)) +
                            scaleOut(targetScale = 1.05f, animationSpec = tween(360))
                    ) {
                        NovaSplashScreen(
                            onFinished = { showSplash = false }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val coordinator = (application as NovaApplication).coordinator
        handleVoiceIntent(intent, coordinator)
    }

    private fun handleVoiceIntent(intent: Intent?, coordinator: NovaCoordinator) {
        if (intent == null) return
        if (intent.hasExtra(EXTRA_OPEN_TAB)) {
            val tabIndex = intent.getIntExtra(EXTRA_OPEN_TAB, -1)
            if (tabIndex in 0..4) {
                coordinator.requestTabJump(tabIndex)
            }
            intent.removeExtra(EXTRA_OPEN_TAB)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_VOICE_MODE, false)) {
            val attachExisting = intent.getBooleanExtra(EXTRA_ATTACH_EXISTING_LIVE, false)
            if (attachExisting) {
                coordinator.attachToActiveVoiceUi()
            } else {
                val modeName = intent.getStringExtra(EXTRA_VOICE_SESSION_MODE)
                val mode = if (modeName == VoiceSessionMode.LIVE_TRANSLATOR.name) {
                    VoiceSessionMode.LIVE_TRANSLATOR
                } else {
                    VoiceSessionMode.COMPANION
                }
                coordinator.openVoiceMode(mode)
            }
            intent.removeExtra(EXTRA_OPEN_VOICE_MODE)
            intent.removeExtra(EXTRA_ATTACH_EXISTING_LIVE)
        }
    }

    companion object {
        const val EXTRA_OPEN_VOICE_MODE = "nova_extra_open_voice_mode"
        const val EXTRA_VOICE_SESSION_MODE = "nova_extra_voice_session_mode"
        const val EXTRA_OPEN_TAB = "nova_extra_open_tab"
        const val EXTRA_ATTACH_EXISTING_LIVE = "nova_extra_attach_existing_live"
    }
}

@Composable
private fun NovaRootShell(coordinator: NovaCoordinator) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current

    val demoState by coordinator.demonstrationState.collectAsState()
    val pendingSkillParams by coordinator.pendingSkillParams.collectAsState()
    val pendingSkillConfirmation by coordinator.pendingSkillConfirmation.collectAsState()
    val userAssistancePrompt by coordinator.userAssistancePrompt.collectAsState()
    val pendingExternalAction by coordinator.pendingExternalAction.collectAsState()
    val voiceModeOpen by coordinator.voiceModeOpen.collectAsState()
    val requestedTabJump by coordinator.requestedVoiceTabJump.collectAsState()

    // Automatically bring user to the Skills review dialog if they stopped Demonstration Mode from the floating overlay
    LaunchedEffect(demoState) {
        if (demoState == DemonstrationRecordingState.REVIEWING) {
            selectedTab = 1
        }
    }

    LaunchedEffect(requestedTabJump) {
        val target = requestedTabJump
        if (target != null) {
            selectedTab = target
            coordinator.consumeRequestedTabJump()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START,
                Lifecycle.Event.ON_RESUME -> coordinator.onHostAppForegrounded()
                Lifecycle.Event.ON_STOP -> coordinator.onHostAppBackgrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        coordinator.onMicrophonePermissionResult(granted)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        coordinator.refreshPermissions()
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        coordinator.refreshPermissions()
    }

    val requestMic = {
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val requestNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val requestLocation = {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        )
    }

    Scaffold(
        containerColor = NovaObsidian,
        bottomBar = {
            NavigationBar(
                containerColor = NovaSurface
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "Nova") },
                    label = { Text("Nova") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = NovaCyan,
                        selectedTextColor = NovaCyan,
                        unselectedIconColor = NovaTextSecondary,
                        unselectedTextColor = NovaTextSecondary,
                        indicatorColor = NovaSurfaceElevated
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Bolt, contentDescription = "Skills") },
                    label = { Text("Skills") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = NovaCyan,
                        selectedTextColor = NovaCyan,
                        unselectedIconColor = NovaTextSecondary,
                        unselectedTextColor = NovaTextSecondary,
                        indicatorColor = NovaSurfaceElevated
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Psychology, contentDescription = "Memory") },
                    label = { Text("Memory") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = NovaCyan,
                        selectedTextColor = NovaCyan,
                        unselectedIconColor = NovaTextSecondary,
                        unselectedTextColor = NovaTextSecondary,
                        indicatorColor = NovaSurfaceElevated
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.History, contentDescription = "History") },
                    label = { Text("History") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = NovaCyan,
                        selectedTextColor = NovaCyan,
                        unselectedIconColor = NovaTextSecondary,
                        unselectedTextColor = NovaTextSecondary,
                        indicatorColor = NovaSurfaceElevated
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = "Setup") },
                    label = { Text("Setup") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = NovaCyan,
                        selectedTextColor = NovaCyan,
                        unselectedIconColor = NovaTextSecondary,
                        unselectedTextColor = NovaTextSecondary,
                        indicatorColor = NovaSurfaceElevated
                    )
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> AssistantScreen(
                coordinator = coordinator,
                onOpenSettingsTab = { selectedTab = 4 },
                onRequestMicrophone = requestMic,
                isVisible = selectedTab == 0 && !voiceModeOpen,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
            1 -> SkillsScreen(
                coordinator = coordinator,
                onOpenSetupTab = { selectedTab = 4 },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
            2 -> MemoryScreen(
                coordinator = coordinator,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
            3 -> HistoryScreen(
                coordinator = coordinator,
                onOpenAssistantTab = { selectedTab = 0 },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
            else -> SettingsAndPermissionsScreen(
                coordinator = coordinator,
                onRequestMicrophone = requestMic,
                onRequestNotifications = requestNotifications,
                onRequestLocation = requestLocation,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            )
        }
    }

    AnimatedVisibility(
        visible = voiceModeOpen,
        enter = fadeIn(animationSpec = tween(240)) + slideInVertically(initialOffsetY = { it / 5 }),
        exit = fadeOut(animationSpec = tween(200)) + slideOutVertically(targetOffsetY = { it / 5 })
    ) {
        VoiceModeScreen(
            coordinator = coordinator,
            onRequestMicrophone = requestMic,
            onRequestLocation = requestLocation,
            onOpenSetup = {
                coordinator.closeVoiceMode()
                selectedTab = 4
            },
            onClose = { coordinator.closeVoiceMode() }
        )
    }

    pendingSkillParams?.let { prompt ->
        SkillParametersDialog(
            prompt = prompt,
            onDismiss = { coordinator.dismissSkillParameterPrompt() },
            onRunWithParams = { values -> coordinator.submitSkillParametersAndRun(values) }
        )
    }

    pendingSkillConfirmation?.let { (skill, def, _) ->
        SkillConfirmationDialog(
            skillName = skill.name,
            purpose = def.purpose,
            stepCount = def.steps.size,
            onConfirm = { coordinator.confirmPendingSkillExecution() },
            onCancel = { coordinator.cancelPendingSkillExecution() }
        )
    }

    pendingExternalAction?.let { action ->
        ExternalActionApprovalDialog(
            action = action,
            onApproveEmailDraft = { recipient, subject, body ->
                coordinator.approveAndLaunchEmailDraft(recipient, subject, body)
            },
            onCancel = { coordinator.cancelExternalAction() }
        )
    }

    userAssistancePrompt?.let { assist ->
        UserAssistanceDialog(
            prompt = assist,
            onResolve = { resolution -> coordinator.resolveUserAssistance(resolution) }
        )
    }
}
