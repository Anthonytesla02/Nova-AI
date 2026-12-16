package com.nova.assistant.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.data.preferences.NovaSettings
import com.nova.assistant.domain.GeminiVoicePreset
import com.nova.assistant.domain.LiveAudioOutputMode
import com.nova.assistant.domain.OfflineSpeechStatus
import com.nova.assistant.domain.SkydiveSpeedTier
import com.nova.assistant.domain.SupportedLanguage
import com.nova.assistant.overlay.NovaOverlayService
import com.nova.assistant.ui.theme.NovaAmber
import com.nova.assistant.ui.theme.NovaCoral
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaIndigo
import com.nova.assistant.ui.theme.NovaSurface
import com.nova.assistant.ui.theme.NovaSurfaceBorder
import com.nova.assistant.ui.theme.NovaSurfaceElevated
import com.nova.assistant.ui.theme.NovaTextPrimary
import com.nova.assistant.ui.theme.NovaTextSecondary
import com.nova.assistant.util.PermissionHelper
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsAndPermissionsScreen(
    coordinator: NovaCoordinator,
    onRequestMicrophone: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestLocation: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val permissions by coordinator.permissions.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val overlayRunning by coordinator.overlayRunning.collectAsState()
    val offlineSpeechStatus by coordinator.offlineSpeechStatus.collectAsState()
    val offlineTtsAvailable by coordinator.offlineTtsAvailable.collectAsState()
    val hasApiKey by coordinator.hasApiKey.collectAsState()
    val isUsingCiKey by coordinator.isUsingCiKey.collectAsState()
    val maskedKeyPreview by coordinator.maskedKeyPreview.collectAsState()
    val availableGroqModels by coordinator.availableGroqModels.collectAsState()
    val isLoadingModels by coordinator.isLoadingModels.collectAsState()
    val modelsFetchError by coordinator.modelsFetchError.collectAsState()
    val hasGeminiKey by coordinator.hasGeminiKey.collectAsState()
    val maskedGeminiKeyPreview by coordinator.maskedGeminiKeyPreview.collectAsState()
    val hasGeminiAuthConfigured by coordinator.hasGeminiAuthConfigured.collectAsState()
    val wakeWordStatus by coordinator.wakeWordStatus.collectAsState()

    var apiKeyDraft by remember { mutableStateOf(coordinator.secureKeyStore.getUserGroqApiKey()) }
    var showApiKey by remember { mutableStateOf(false) }
    var showKeyOverrideEditor by remember(hasApiKey, isUsingCiKey) { mutableStateOf(!hasApiKey) }
    var apiKeySavedFeedback by remember { mutableStateOf<String?>(null) }
    var modelDraft by remember(settings.groqModel) { mutableStateOf(settings.groqModel) }
    var modelSavedFeedback by remember { mutableStateOf<String?>(null) }

    var tokenEndpointDraft by remember(settings.geminiTokenEndpointUrl) { mutableStateOf(settings.geminiTokenEndpointUrl) }
    var tokenTestStatus by remember { mutableStateOf<String?>(null) }
    var isTestingEndpoint by remember { mutableStateOf(false) }
    var geminiKeyDraft by remember { mutableStateOf(coordinator.secureKeyStore.getUserGeminiApiKey()) }
    var showGeminiKey by remember { mutableStateOf(false) }
    var geminiKeyFeedback by remember { mutableStateOf<String?>(null) }
    var geminiModelDraft by remember(settings.geminiLiveModel) { mutableStateOf(settings.geminiLiveModel) }
    var geminiModelFeedback by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = "Permissions & Android Integration",
                style = MaterialTheme.typography.titleMedium,
                color = NovaTextPrimary
            )
            Text(
                text = "Grant only the capabilities you want Nova to use. All sensitive device actions always ask for confirmation.",
                style = MaterialTheme.typography.bodyMedium,
                color = NovaTextSecondary
            )
        }

        item {
            PermissionCard(
                icon = Icons.Default.Mic,
                title = "Microphone Access",
                description = "Enables tap-to-talk speech recognition inside Nova and the floating bubble.",
                granted = permissions.microphoneGranted,
                actionLabel = if (permissions.microphoneGranted) "Granted" else "Allow Microphone",
                onAction = {
                    if (permissions.microphoneGranted) {
                        context.startActivity(PermissionHelper.buildAppDetailsIntent(context))
                    } else {
                        onRequestMicrophone()
                    }
                }
            )
        }

        item {
            PermissionCard(
                icon = Icons.Default.Layers,
                title = "Display Over Other Apps",
                description = "Lets Nova show the draggable talking-head avatar on top of other Android apps.",
                granted = permissions.overlayGranted,
                actionLabel = if (permissions.overlayGranted) "Configure" else "Grant Overlay",
                onAction = {
                    context.startActivity(PermissionHelper.buildOverlaySettingsIntent(context))
                }
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = NovaSurface,
                border = BorderStroke(1.dp, NovaSurfaceBorder)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Floating Avatar Overlay",
                            style = MaterialTheme.typography.titleMedium,
                            color = NovaTextPrimary
                        )
                        Text(
                            text = if (permissions.overlayGranted) {
                                "Show Nova's draggable floating head above other apps."
                            } else {
                                "Grant Display Over Other Apps above to launch the floating bubble."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )
                    }
                    Switch(
                        checked = overlayRunning,
                        enabled = permissions.overlayGranted,
                        onCheckedChange = { shouldRun ->
                            if (shouldRun) {
                                NovaOverlayService.start(context)
                            } else {
                                NovaOverlayService.stop(context)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF04101A),
                            checkedTrackColor = NovaCyan
                        )
                    )
                }
            }
        }

        item {
            PermissionCard(
                icon = Icons.Default.AccessibilityNew,
                title = "Accessibility Service (Screen Vision & UI Automation)",
                description = "Lets Nova visually see and read your active screen on command during conversation, plus tap, scroll, and type when you instruct it.",
                granted = permissions.accessibilityEnabled,
                actionLabel = if (permissions.accessibilityEnabled) "Manage Service" else "Enable Service",
                onAction = {
                    context.startActivity(PermissionHelper.buildAccessibilitySettingsIntent())
                }
            )
        }

        item {
            PermissionCard(
                icon = Icons.Default.Notifications,
                title = "Notifications",
                description = "Required on Android 13+ to keep Nova's floating overlay running reliably.",
                granted = permissions.notificationsGranted,
                actionLabel = if (permissions.notificationsGranted) "Granted" else "Allow Notifications",
                onAction = {
                    if (!permissions.notificationsGranted) {
                        onRequestNotifications()
                    }
                }
            )
        }

        item {
            PermissionCard(
                icon = Icons.Default.LocationOn,
                title = "Location Access (Local Weather)",
                description = "Only checked on-demand when you ask Nova about current or upcoming weather in your area — zero background GPS polling.",
                granted = permissions.locationGranted,
                actionLabel = if (permissions.locationGranted) "Granted" else "Allow Location",
                onAction = {
                    if (permissions.locationGranted) {
                        context.startActivity(PermissionHelper.buildAppDetailsIntent(context))
                    } else {
                        onRequestLocation()
                    }
                }
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Voice & Offline Capabilities",
                style = MaterialTheme.typography.titleMedium,
                color = NovaTextPrimary
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = NovaSurface,
                border = BorderStroke(1.dp, NovaSurfaceBorder)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    val sttText = when (offlineSpeechStatus) {
                        OfflineSpeechStatus.SUPPORTED_ON_DEVICE ->
                            "On-device offline speech recognition is supported on this Android version."
                        OfflineSpeechStatus.SUPPORTED_PREFER_OFFLINE ->
                            "Prefer-offline speech recognition is supported if an offline language pack is downloaded."
                        OfflineSpeechStatus.UNAVAILABLE_ON_DEVICE ->
                            "Offline speech recognition engine is unavailable on this device. Text input still works offline."
                    }
                    val ttsText = if (offlineTtsAvailable) {
                        "Offline Text-to-Speech voice is ready."
                    } else {
                        "Device Text-to-Speech may require downloading a local voice pack in Android TTS settings."
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.RecordVoiceOver,
                            contentDescription = null,
                            tint = NovaCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = sttText,
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextPrimary
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = ttsText,
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Speak responses automatically",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Uses Android TextToSpeech (works offline when voice pack is installed).",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.autoSpeakResponses,
                            onCheckedChange = { enabled ->
                                scope.launch { coordinator.settingsRepository.setAutoSpeak(enabled) }
                            }
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Prefer offline speech recognition",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Use on-device speech recognition when supported.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.preferOfflineSpeech,
                            enabled = offlineSpeechStatus != OfflineSpeechStatus.UNAVAILABLE_ON_DEVICE,
                            onCheckedChange = { enabled ->
                                scope.launch { coordinator.settingsRepository.setPreferOfflineSpeech(enabled) }
                            }
                        )
                    }

                    Column {
                        val rateRounded = ((settings.ttsSpeechRate * 100f).roundToInt() / 100f)
                        Text(
                            text = "Voice Speed: ${rateRounded}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextPrimary
                        )
                        Slider(
                            value = settings.ttsSpeechRate,
                            onValueChange = { value ->
                                scope.launch { coordinator.settingsRepository.setTtsSpeechRate(value) }
                            },
                            valueRange = 0.7f..1.5f,
                            colors = SliderDefaults.colors(
                                thumbColor = NovaCyan,
                                activeTrackColor = NovaCyan
                            )
                        )
                        OutlinedButton(
                            onClick = {
                                coordinator.textToSpeech.speak(
                                    text = "Hi, I'm Nova. My voice speed is set to $rateRounded.",
                                    speechRate = settings.ttsSpeechRate,
                                    pitch = settings.ttsPitch
                                )
                            }
                        ) {
                            Text("Test Nova Voice", color = NovaCyan)
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            WakeWordSettingsSection(
                coordinator = coordinator,
                settings = settings,
                permissions = permissions,
                wakeStatus = wakeWordStatus,
                hasGeminiAuth = hasGeminiAuthConfigured,
                onRequestMicrophone = onRequestMicrophone,
                onRequestNotifications = onRequestNotifications
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Groq AI Configuration",
                style = MaterialTheme.typography.titleMedium,
                color = NovaTextPrimary
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = NovaSurface,
                border = BorderStroke(
                    1.dp,
                    if (hasApiKey) NovaEmerald.copy(alpha = 0.45f) else NovaSurfaceBorder
                )
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = if (hasApiKey) Icons.Default.CheckCircle else Icons.Default.Key,
                            contentDescription = null,
                            tint = if (hasApiKey) NovaEmerald else NovaAmber
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    hasApiKey && isUsingCiKey ->
                                        "Codemagic CI Groq API key active ($maskedKeyPreview)"
                                    hasApiKey ->
                                        "Device Groq API key saved securely ($maskedKeyPreview)"
                                    else ->
                                        "No Groq API key configured yet"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (hasApiKey) NovaTextPrimary else NovaAmber
                            )
                            Text(
                                text = when {
                                    hasApiKey && isUsingCiKey ->
                                        "Built into this APK — no key entry required."
                                    hasApiKey ->
                                        "Stored locally in EncryptedSharedPreferences."
                                    else ->
                                        "Paste your gsk_... key below (stored encrypted locally)."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        if (hasApiKey) {
                            OutlinedButton(onClick = { showKeyOverrideEditor = !showKeyOverrideEditor }) {
                                Text(
                                    text = if (showKeyOverrideEditor) "Hide" else "Override",
                                    color = NovaCyan
                                )
                            }
                        }
                    }

                    if (showKeyOverrideEditor) {
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = {
                                apiKeyDraft = it
                                apiKeySavedFeedback = null
                            },
                            label = {
                                Text(if (isUsingCiKey) "Optional Override Key" else "Groq API Key")
                            },
                            placeholder = {
                                Text(
                                    if (isUsingCiKey) {
                                        "Leave blank to keep Codemagic CI key"
                                    } else {
                                        "Paste your gsk_... Groq API key"
                                    }
                                )
                            },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showApiKey) "Hide API key" else "Show API key"
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = NovaTextPrimary,
                                unfocusedTextColor = NovaTextPrimary,
                                focusedBorderColor = NovaCyan,
                                unfocusedBorderColor = NovaSurfaceBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    coordinator.saveApiKey(apiKeyDraft)
                                    apiKeySavedFeedback = if (apiKeyDraft.isBlank()) {
                                        "Cleared device override key."
                                    } else {
                                        "Saved securely to EncryptedSharedPreferences."
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Save Key", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = {
                                    apiKeyDraft = ""
                                    coordinator.clearApiKey()
                                    apiKeySavedFeedback = if (coordinator.secureKeyStore.isUsingBuildConfigKey()) {
                                        "Reverted to built-in Codemagic CI key."
                                    } else {
                                        "Removed saved API key."
                                    }
                                }
                            ) {
                                Text("Clear", color = NovaTextPrimary)
                            }
                        }
                    }

                    apiKeySavedFeedback?.let { feedback ->
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaEmerald
                        )
                    }

                    OutlinedTextField(
                        value = modelDraft,
                        onValueChange = {
                            modelDraft = it
                            modelSavedFeedback = null
                        },
                        label = { Text("Groq Model") },
                        placeholder = { Text(NovaSettings.DEFAULT_GROQ_MODEL) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NovaTextPrimary,
                            unfocusedTextColor = NovaTextPrimary,
                            focusedBorderColor = NovaIndigo,
                            unfocusedBorderColor = NovaSurfaceBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        OutlinedButton(
                            onClick = {
                                modelDraft = NovaSettings.DEFAULT_GROQ_MODEL
                                scope.launch {
                                    coordinator.settingsRepository.setGroqModel(modelDraft)
                                    modelSavedFeedback = "Active model: $modelDraft"
                                }
                            }
                        ) {
                            Text("GPT-OSS 120B", color = NovaTextSecondary)
                        }
                        OutlinedButton(
                            onClick = {
                                modelDraft = NovaSettings.FAST_GROQ_MODEL
                                scope.launch {
                                    coordinator.settingsRepository.setGroqModel(modelDraft)
                                    modelSavedFeedback = "Active model: $modelDraft"
                                }
                            }
                        ) {
                            Text("Llama 3.1 8B", color = NovaTextSecondary)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    coordinator.settingsRepository.setGroqModel(modelDraft)
                                    modelSavedFeedback = "Active model: ${modelDraft.trim().ifEmpty { NovaSettings.DEFAULT_GROQ_MODEL }}"
                                }
                            }
                        ) {
                            Text("Apply", color = NovaIndigo)
                        }
                        OutlinedButton(
                            onClick = { coordinator.refreshGroqModels() },
                            enabled = !isLoadingModels && hasApiKey
                        ) {
                            if (isLoadingModels) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = NovaCyan
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = NovaCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Fetch Models", color = NovaCyan)
                        }
                    }

                    modelSavedFeedback?.let { feedback ->
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaEmerald
                        )
                    }

                    modelsFetchError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaCoral
                        )
                    }

                    if (availableGroqModels.isNotEmpty()) {
                        Text(
                            text = "Available chat models on your Groq account (tap to select):",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                        ) {
                            availableGroqModels.forEach { modelId ->
                                val selected = settings.groqModel.equals(modelId, ignoreCase = true)
                                AssistChip(
                                    onClick = {
                                        modelDraft = modelId
                                        scope.launch {
                                            coordinator.settingsRepository.setGroqModel(modelId)
                                            modelSavedFeedback = "Active model: $modelId"
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = modelId,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selected) NovaCyan else NovaTextPrimary
                                        )
                                    },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = if (selected) NovaCyan.copy(alpha = 0.14f) else NovaSurfaceElevated
                                    ),
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) NovaCyan else NovaSurfaceBorder
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Gemini Live Voice & Translator",
                style = MaterialTheme.typography.titleMedium,
                color = NovaTextPrimary
            )
            Text(
                text = "Real-time bidirectional speech-to-speech & live two-way interpreter (preserves Groq for text chat).",
                style = MaterialTheme.typography.bodyMedium,
                color = NovaTextSecondary
            )
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = NovaSurface,
                border = BorderStroke(
                    1.dp,
                    if (hasGeminiAuthConfigured) NovaCyan.copy(alpha = 0.45f) else NovaSurfaceBorder
                )
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (hasGeminiAuthConfigured) Icons.Default.CheckCircle else Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = if (hasGeminiAuthConfigured) NovaCyan else NovaAmber
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    settings.geminiTokenEndpointUrl.isNotBlank() ->
                                        "Ephemeral Token Backend configured"
                                    hasGeminiKey ->
                                        "Device Gemini API key active ($maskedGeminiKeyPreview)"
                                    else ->
                                        "Configure Gemini Live authentication"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (hasGeminiAuthConfigured) NovaTextPrimary else NovaAmber
                            )
                            Text(
                                text = "Use a server URL hosting /api/gemini-live/token (recommended) or enter a personal Gemini key stored in EncryptedSharedPreferences.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                    }

                    OutlinedTextField(
                        value = tokenEndpointDraft,
                        onValueChange = {
                            tokenEndpointDraft = it
                            tokenTestStatus = null
                        },
                        label = { Text("Ephemeral Token Server URL") },
                        placeholder = { Text("https://your-nova-server.example.com") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NovaTextPrimary,
                            unfocusedTextColor = NovaTextPrimary,
                            focusedBorderColor = NovaCyan,
                            unfocusedBorderColor = NovaSurfaceBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    coordinator.settingsRepository.setGeminiTokenEndpointUrl(tokenEndpointDraft)
                                    tokenTestStatus = if (tokenEndpointDraft.isBlank()) {
                                        "Cleared token server URL."
                                    } else {
                                        "Saved token server URL."
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save URL", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            enabled = !isTestingEndpoint && tokenEndpointDraft.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    isTestingEndpoint = true
                                    tokenTestStatus = null
                                    val result = coordinator.testGeminiTokenEndpoint(tokenEndpointDraft)
                                    tokenTestStatus = result.getOrElse { err ->
                                        "Error: ${err.localizedMessage ?: "Connection failed"}"
                                    }
                                    isTestingEndpoint = false
                                }
                            }
                        ) {
                            if (isTestingEndpoint) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = NovaCyan
                                )
                            } else {
                                Text("Test Endpoint", color = NovaCyan)
                            }
                        }
                    }

                    tokenTestStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (status.startsWith("Error:")) NovaCoral else NovaEmerald
                        )
                    }

                    OutlinedTextField(
                        value = geminiKeyDraft,
                        onValueChange = {
                            geminiKeyDraft = it
                            geminiKeyFeedback = null
                        },
                        label = { Text("Optional Personal Gemini API Key") },
                        placeholder = { Text("AIza... (only if not using token backend)") },
                        singleLine = true,
                        visualTransformation = if (showGeminiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showGeminiKey = !showGeminiKey }) {
                                Icon(
                                    imageVector = if (showGeminiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showGeminiKey) "Hide Gemini API key" else "Show Gemini API key"
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NovaTextPrimary,
                            unfocusedTextColor = NovaTextPrimary,
                            focusedBorderColor = NovaCyan,
                            unfocusedBorderColor = NovaSurfaceBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                coordinator.saveGeminiApiKey(geminiKeyDraft)
                                geminiKeyFeedback = if (geminiKeyDraft.isBlank()) {
                                    "Cleared Gemini key."
                                } else {
                                    "Saved Gemini key to EncryptedSharedPreferences."
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save Gemini Key", color = NovaCyan)
                        }
                        OutlinedButton(
                            onClick = {
                                geminiKeyDraft = ""
                                coordinator.clearGeminiApiKey()
                                geminiKeyFeedback = "Cleared Gemini key."
                            }
                        ) {
                            Text("Clear", color = NovaTextPrimary)
                        }
                    }

                    geminiKeyFeedback?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaEmerald
                        )
                    }

                    OutlinedTextField(
                        value = geminiModelDraft,
                        onValueChange = {
                            geminiModelDraft = it
                            geminiModelFeedback = null
                        },
                        label = { Text("Gemini Live Model") },
                        placeholder = { Text(NovaSettings.DEFAULT_GEMINI_LIVE_MODEL) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NovaTextPrimary,
                            unfocusedTextColor = NovaTextPrimary,
                            focusedBorderColor = NovaIndigo,
                            unfocusedBorderColor = NovaSurfaceBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        val liveModels = listOf(
                            NovaSettings.DEFAULT_GEMINI_LIVE_MODEL,
                            NovaSettings.FALLBACK_GEMINI_LIVE_MODEL,
                            NovaSettings.TRANSLATE_GEMINI_LIVE_MODEL
                        )
                        liveModels.forEach { preset ->
                            val selected = settings.geminiLiveModel.equals(preset, ignoreCase = true)
                            AssistChip(
                                onClick = {
                                    geminiModelDraft = preset
                                    scope.launch {
                                        coordinator.settingsRepository.setGeminiLiveModel(preset)
                                        geminiModelFeedback = "Live model: $preset"
                                    }
                                },
                                label = {
                                    Text(
                                        text = preset,
                                        color = if (selected) NovaCyan else NovaTextPrimary
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (selected) NovaCyan.copy(alpha = 0.14f) else NovaSurfaceElevated
                                ),
                                border = BorderStroke(1.dp, if (selected) NovaCyan else NovaSurfaceBorder)
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    coordinator.settingsRepository.setGeminiLiveModel(geminiModelDraft)
                                    geminiModelFeedback = "Live model: ${NovaSettings.normalizeGeminiLiveModel(geminiModelDraft)}"
                                }
                            }
                        ) {
                            Text("Apply", color = NovaIndigo)
                        }
                    }

                    geminiModelFeedback?.let { feedback ->
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaEmerald
                        )
                    }

                    Text(
                        text = "Nova Live Voice Preset",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        GeminiVoicePreset.entries.forEach { preset ->
                            val selected = settings.geminiVoiceName.equals(preset.voiceId, ignoreCase = true)
                            AssistChip(
                                onClick = {
                                    scope.launch { coordinator.settingsRepository.setGeminiVoiceName(preset.voiceId) }
                                },
                                label = {
                                    Text(
                                        text = "${preset.displayName} · ${preset.tagline}",
                                        color = if (selected) NovaCyan else NovaTextPrimary
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (selected) NovaCyan.copy(alpha = 0.14f) else NovaSurfaceElevated
                                ),
                                border = BorderStroke(1.dp, if (selected) NovaCyan else NovaSurfaceBorder)
                            )
                        }
                    }

                    SettingsLanguageSelector(
                        label = "Preferred Conversation Language",
                        selected = SupportedLanguage.fromCode(settings.geminiPreferredLanguage),
                        allowAuto = true,
                        onSelect = { lang ->
                            scope.launch { coordinator.settingsRepository.setGeminiPreferredLanguage(lang.code) }
                        }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsLanguageSelector(
                            label = "Translator: My Language",
                            selected = SupportedLanguage.fromCode(settings.translatorMyLanguage),
                            allowAuto = true,
                            onSelect = { lang ->
                                scope.launch { coordinator.settingsRepository.setTranslatorMyLanguage(lang.code) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        SettingsLanguageSelector(
                            label = "Translator: Other Person",
                            selected = SupportedLanguage.fromCode(settings.translatorOtherLanguage),
                            allowAuto = false,
                            onSelect = { lang ->
                                scope.launch { coordinator.settingsRepository.setTranslatorOtherLanguage(lang.code) }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-detect speaker language",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Switches interpretation direction automatically in two-way dialogue.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.translatorAutoDetect,
                            onCheckedChange = { enabled ->
                                scope.launch { coordinator.settingsRepository.setTranslatorAutoDetect(enabled) }
                            }
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Show live voice transcript",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Displays compact dialogue & translations inside Voice Mode.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.showVoiceTranscript,
                            onCheckedChange = { show ->
                                scope.launch { coordinator.settingsRepository.setShowVoiceTranscript(show) }
                            }
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-mute after pause",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Mutes your mic automatically once you finish speaking so background noise won't interrupt Nova, and unmutes immediately after Nova replies.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.voiceAutoMuteOnPause,
                            onCheckedChange = { enabled ->
                                coordinator.setVoiceAutoMuteOnPause(enabled)
                            }
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Keep live voice active across apps",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Lets you switch to other apps mid-conversation and ask Nova what's on your screen without tapping a button.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.keepVoiceActiveInBackground,
                            onCheckedChange = { enabled ->
                                coordinator.setKeepVoiceActiveInBackground(enabled)
                            }
                        )
                    }

                    Text(
                        text = "Skydive Screen Co-Pilot Speed Tier",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary
                    )
                    val activeSkydiveTier = SkydiveSpeedTier.fromRaw(settings.skydiveSpeedTier)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        SkydiveSpeedTier.entries.forEach { tier ->
                            val selected = tier == activeSkydiveTier
                            AssistChip(
                                onClick = { coordinator.setSkydiveSpeedTier(tier) },
                                label = {
                                    Text(
                                        text = if (tier == SkydiveSpeedTier.TURBO) {
                                            "Turbo (Fastest · ~0.6s)"
                                        } else {
                                            "Balanced (Battery Safe · ~1.0s)"
                                        },
                                        color = if (selected) NovaCyan else NovaTextPrimary
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (selected) NovaCyan.copy(alpha = 0.14f) else NovaSurfaceElevated
                                ),
                                border = BorderStroke(1.dp, if (selected) NovaCyan else NovaSurfaceBorder)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Skydive on-screen visual annotations",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Draws target rings, highlight boxes, swipe arrows, and callouts directly over apps while guiding you.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.skydiveAnnotationsEnabled,
                            onCheckedChange = { enabled ->
                                coordinator.setSkydiveAnnotationsEnabled(enabled)
                            }
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Skydive AI mouse cursor",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Shows a live mouse-like pointer that glides to buttons, clicks, drags on long scrolls, and indicates typing across apps.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                        Switch(
                            checked = settings.skydiveCursorEnabled,
                            onCheckedChange = { enabled ->
                                coordinator.setSkydiveCursorEnabled(enabled)
                            }
                        )
                    }

                    Column {
                        val liveSpeedRounded = ((settings.geminiLiveSpeed * 100f).roundToInt() / 100f)
                        Text(
                            text = "Live Voice Playback Speed: ${liveSpeedRounded}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextPrimary
                        )
                        Slider(
                            value = settings.geminiLiveSpeed,
                            onValueChange = { valSpeed ->
                                scope.launch { coordinator.settingsRepository.setGeminiLiveSpeed(valSpeed) }
                            },
                            valueRange = 0.85f..1.25f,
                            colors = SliderDefaults.colors(
                                thumbColor = NovaCyan,
                                activeTrackColor = NovaCyan
                            )
                        )
                    }

                    Text(
                        text = "Live Audio Output Route",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        val curRoute = LiveAudioOutputMode.fromRaw(settings.voiceAudioOutputMode)
                        LiveAudioOutputMode.entries.forEach { mode ->
                            val selected = mode == curRoute
                            AssistChip(
                                onClick = { coordinator.setLiveAudioOutputMode(mode) },
                                label = {
                                    Text(
                                        text = mode.label,
                                        color = if (selected) NovaCyan else NovaTextPrimary
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (selected) NovaCyan.copy(alpha = 0.14f) else NovaSurfaceElevated
                                ),
                                border = BorderStroke(1.dp, if (selected) NovaCyan else NovaSurfaceBorder)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsLanguageSelector(
    label: String,
    selected: SupportedLanguage,
    allowAuto: Boolean,
    onSelect: (SupportedLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val options = remember(allowAuto) {
        if (allowAuto) SupportedLanguage.entries else SupportedLanguage.selectableConcreteLanguages
    }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(12.dp),
            color = NovaSurfaceElevated,
            border = BorderStroke(1.dp, NovaSurfaceBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = NovaTextSecondary
                )
                Text(
                    text = "${selected.englishName} (${selected.nativeLabel})",
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaTextPrimary
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { lang ->
                DropdownMenuItem(
                    text = { Text("${lang.englishName} (${lang.nativeLabel})") },
                    onClick = {
                        expanded = false
                        onSelect(lang)
                    }
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = NovaSurface,
        border = BorderStroke(1.dp, if (granted) NovaEmerald.copy(alpha = 0.45f) else NovaSurfaceBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(NovaSurfaceElevated)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (granted) NovaEmerald else NovaCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = NovaTextPrimary
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (granted) NovaEmerald else NovaAmber,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (granted) "Enabled" else "Action needed",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (granted) NovaEmerald else NovaAmber
                        )
                    }
                }
                OutlinedButton(onClick = onAction) {
                    Text(
                        text = actionLabel,
                        color = if (granted) NovaTextPrimary else NovaCyan
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = NovaTextSecondary
            )
        }
    }
}
