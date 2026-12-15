package com.nova.assistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.data.local.MessageEntity
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.MessageRole
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.domain.SkydiveState
import com.nova.assistant.domain.VoiceSessionMode
import com.nova.assistant.overlay.NovaOverlayService
import com.nova.assistant.ui.components.DemonstrationRecordingBar
import com.nova.assistant.ui.components.LiveWorkflowControlBar
import com.nova.assistant.ui.components.NovaAvatarCanvas
import com.nova.assistant.ui.theme.NovaAmber
import com.nova.assistant.ui.theme.NovaCoral
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaIndigo
import com.nova.assistant.ui.theme.NovaObsidian
import com.nova.assistant.ui.theme.NovaSurface
import com.nova.assistant.ui.theme.NovaSurfaceBorder
import com.nova.assistant.ui.theme.NovaSurfaceElevated
import com.nova.assistant.ui.theme.NovaTextPrimary
import com.nova.assistant.ui.theme.NovaTextSecondary
import com.nova.assistant.util.PermissionHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AssistantScreen(
    coordinator: NovaCoordinator,
    onOpenSettingsTab: () -> Unit,
    onRequestMicrophone: () -> Unit,
    isVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val avatarState by coordinator.avatarState.collectAsState()
    val voiceLevel by coordinator.voiceRmsLevel.collectAsState()
    val isListening by coordinator.isListening.collectAsState()
    val isThinking by coordinator.isThinking.collectAsState()
    val isSpeaking by coordinator.isSpeaking.collectAsState()
    val isOnline by coordinator.isOnline.collectAsState()
    val hasApiKey by coordinator.hasApiKey.collectAsState()
    val messages by coordinator.messages.collectAsState()
    val partialTranscript by coordinator.partialTranscript.collectAsState()
    val errorBanner by coordinator.errorBanner.collectAsState()
    val executionProgress by coordinator.executionProgress.collectAsState()
    val liveWorkflowProgress by coordinator.liveWorkflowProgress.collectAsState()
    val demoState by coordinator.demonstrationState.collectAsState()
    val capturedDemoSteps by coordinator.capturedDemonstrationSteps.collectAsState()
    val pendingConfirmation by coordinator.pendingConfirmation.collectAsState()
    val permissions by coordinator.permissions.collectAsState()
    val overlayRunning by coordinator.overlayRunning.collectAsState()
    val avatarScreenCue by coordinator.avatarScreenCue.collectAsState()
    val skydiveStatus by coordinator.skydiveStatus.collectAsState()

    var headerAvatarCenter by remember { mutableStateOf<Offset?>(null) }
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NovaObsidian)
    ) {
        // Futuristic Header with Animated Avatar & Live Status
        Surface(
            color = NovaSurface,
            border = BorderStroke(1.dp, NovaSurfaceBorder)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                NovaAvatarCanvas(
                    state = avatarState,
                    voiceLevel = voiceLevel,
                    size = 64.dp,
                    isRecordingDemo = demoState == DemonstrationRecordingState.RECORDING,
                    screenCue = avatarScreenCue,
                    avatarScreenCenter = headerAvatarCenter,
                    paused = !isVisible,
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            val rect = coords.boundsInWindow()
                            headerAvatarCenter = Offset(rect.center.x, rect.center.y)
                        }
                        .clickable { coordinator.triggerAvatarTapReaction() }
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Nova",
                            style = MaterialTheme.typography.headlineSmall,
                            color = NovaTextPrimary,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isOnline) NovaEmerald.copy(alpha = 0.16f) else NovaAmber.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = if (isOnline) "ONLINE" else "OFFLINE",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isOnline) NovaEmerald else NovaAmber,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    val subtitle = when (avatarState) {
                        NovaAvatarState.LISTENING -> "Listening to you..."
                        NovaAvatarState.THINKING -> "Thinking..."
                        NovaAvatarState.SPEAKING -> "Speaking"
                        NovaAvatarState.OFFLINE -> "Local voice & automation active"
                        NovaAvatarState.ERROR -> "Check status below"
                        NovaAvatarState.IDLE -> if (permissions.accessibilityEnabled) {
                            "Ready • UI automation enabled"
                        } else {
                            "Ready • Chat & voice active"
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isSpeaking) {
                    IconButton(
                        onClick = { coordinator.interruptSpeech() },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = "Interrupt Nova speaking",
                            tint = NovaCoral
                        )
                    }
                }

                val skydiveActive = skydiveStatus.state != SkydiveState.INACTIVE
                IconButton(
                    onClick = {
                        coordinator.launchSkydiveOverOtherApps(
                            minimizeNovaUi = permissions.accessibilityEnabled && permissions.microphoneGranted
                        )
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = "Launch Skydive Screen Co-Pilot",
                        tint = if (skydiveActive) NovaEmerald else NovaCyan
                    )
                }

                IconButton(
                    onClick = { coordinator.openVoiceMode(VoiceSessionMode.LIVE_TRANSLATOR) },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Translate,
                        contentDescription = "Open Live Translator",
                        tint = NovaCyan
                    )
                }

                IconButton(
                    onClick = {
                        if (!permissions.overlayGranted) {
                            context.startActivity(PermissionHelper.buildOverlaySettingsIntent(context))
                        } else if (overlayRunning) {
                            NovaOverlayService.stop(context)
                        } else {
                            NovaOverlayService.start(context)
                        }
                    },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Layers,
                        contentDescription = if (overlayRunning) "Stop floating avatar" else "Launch floating avatar",
                        tint = if (overlayRunning) NovaCyan else NovaTextSecondary
                    )
                }

                IconButton(
                    onClick = { coordinator.startNewConversation() },
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AddComment,
                        contentDescription = "New conversation",
                        tint = NovaTextSecondary
                    )
                }
            }
        }

        if (isThinking || executionProgress != null) {
            LinearProgressIndicator(
                color = NovaCyan,
                trackColor = NovaSurface,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Configuration or Error Banners
        if (!hasApiKey && isOnline) {
            Surface(
                color = NovaSurfaceElevated,
                border = BorderStroke(1.dp, NovaAmber.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(10.dp)
                ) {
                    Text(
                        text = "Add your Groq API key in Setup to unlock full conversational AI.",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(onClick = onOpenSettingsTab) {
                        Text("Setup", color = NovaCyan)
                    }
                }
            }
        }

        errorBanner?.let { err ->
            Surface(
                color = NovaCoral.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, NovaCoral.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { coordinator.dismissError() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss error",
                            tint = NovaTextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        executionProgress?.let { progress ->
            Surface(
                color = NovaIndigo.copy(alpha = 0.15f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = progress,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaIndigo,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        liveWorkflowProgress?.let { wfProgress ->
            LiveWorkflowControlBar(
                progress = wfProgress,
                onPause = { coordinator.pauseWorkflowExecution() },
                onResume = { coordinator.resumeWorkflowExecution() },
                onStop = { coordinator.stopWorkflowExecution() },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        DemonstrationRecordingBar(
            recordingState = demoState,
            capturedStepCount = capturedDemoSteps.size,
            onPause = { coordinator.pauseDemonstrationMode() },
            onResume = { coordinator.resumeDemonstrationMode() },
            onStopAndReview = { coordinator.stopDemonstrationAndAnalyze() },
            onCancel = { coordinator.cancelDemonstration() },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
        )

        // Conversation Messages
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(message = msg)
            }

            if (messages.size <= 1) {
                item {
                    StarterPromptsRow(
                        onSelectPrompt = { prompt ->
                            coordinator.submitUserMessage(prompt)
                        }
                    )
                }
            }
        }

        // Sensitive Action Confirmation Card
        pendingConfirmation?.let { pending ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = NovaSurfaceElevated,
                border = BorderStroke(1.dp, NovaAmber),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Confirmation Required",
                        style = MaterialTheme.typography.titleMedium,
                        color = NovaAmber
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = pending.reason,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaTextPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { coordinator.confirmPendingTask() },
                            colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Confirm & Run", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { coordinator.cancelPendingTask() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Cancel", color = NovaTextPrimary)
                        }
                    }
                }
            }
        }

        if (partialTranscript.isNotBlank()) {
            Text(
                text = "Heard: \"$partialTranscript\"",
                style = MaterialTheme.typography.labelMedium,
                color = NovaEmerald,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        // Bottom Text + Voice Composer
        Surface(
            color = NovaSurface,
            border = BorderStroke(1.dp, NovaSurfaceBorder)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text("Ask Nova or give an instruction...", color = NovaTextSecondary) },
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank()) {
                                coordinator.submitUserMessage(inputText)
                                inputText = ""
                            }
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = NovaTextPrimary,
                        unfocusedTextColor = NovaTextPrimary,
                        focusedBorderColor = NovaCyan,
                        unfocusedBorderColor = NovaSurfaceBorder
                    ),
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(8.dp))

                if (inputText.isNotBlank()) {
                    IconButton(
                        onClick = {
                            coordinator.submitUserMessage(inputText)
                            inputText = ""
                        },
                        enabled = !isThinking,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(NovaCyan)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Send message",
                            tint = Color(0xFF04101A)
                        )
                    }
                } else {
                    IconButton(
                        onClick = {
                            if (!permissions.microphoneGranted) {
                                if (isOnline) {
                                    coordinator.openVoiceMode(VoiceSessionMode.COMPANION)
                                }
                                onRequestMicrophone()
                            } else if (isOnline && !isListening) {
                                coordinator.openVoiceMode(VoiceSessionMode.COMPANION)
                            } else {
                                coordinator.toggleVoiceInput()
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isListening -> NovaEmerald
                                    isOnline -> NovaCyan.copy(alpha = 0.16f)
                                    else -> NovaSurfaceElevated
                                }
                            )
                    ) {
                        Icon(
                            imageVector = when {
                                isListening -> Icons.Default.Stop
                                isOnline -> Icons.Default.GraphicEq
                                else -> Icons.Default.Mic
                            },
                            contentDescription = when {
                                isListening -> "Stop listening"
                                isOnline -> "Start live voice conversation"
                                else -> "Tap for offline voice input"
                            },
                            tint = if (isListening) Color(0xFF04101A) else NovaCyan
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(message: MessageEntity) {
    val isUser = message.role == MessageRole.USER.name
    val isSystem = message.role == MessageRole.SYSTEM.name
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Box(
        contentAlignment = when {
            isUser -> Alignment.CenterEnd
            else -> Alignment.CenterStart
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = when {
                isUser -> NovaIndigo.copy(alpha = 0.24f)
                isSystem -> NovaEmerald.copy(alpha = 0.14f)
                else -> NovaSurfaceElevated
            },
            border = BorderStroke(
                1.dp,
                when {
                    isUser -> NovaIndigo.copy(alpha = 0.45f)
                    isSystem -> NovaEmerald.copy(alpha = 0.45f)
                    else -> NovaSurfaceBorder
                }
            ),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Text(
                    text = message.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = timeFormat.format(Date(message.timestamp)),
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextSecondary
                    )
                    if (message.isOfflineResponse) {
                        Text(
                            text = "• Offline",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaAmber
                        )
                    }
                    message.actionSummary?.let { summary ->
                        Text(
                            text = "• $summary",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaCyan
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StarterPromptsRow(onSelectPrompt: (String) -> Unit) {
    val prompts = listOf(
        "What's the weather like right now and later today?",
        "Add these to my tasks: buy groceries, call Alex, finish report",
        "What is my third task?",
        "What's on my screen right now?",
        "Find Kotlin 2.1 highlights online, organize a summary, and prepare an email",
        "Open Chrome and search for the latest Android updates"
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 6.dp)
    ) {
        prompts.forEach { prompt ->
            AssistChip(
                onClick = { onSelectPrompt(prompt) },
                label = {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary
                    )
                },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = NovaSurface
                ),
                border = BorderStroke(1.dp, NovaSurfaceBorder)
            )
        }
    }
}
