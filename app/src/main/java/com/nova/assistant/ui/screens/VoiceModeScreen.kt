package com.nova.assistant.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.domain.LiveVoiceState
import com.nova.assistant.domain.NovaAvatarState
import com.nova.assistant.domain.SkydiveState
import com.nova.assistant.domain.SupportedLanguage
import com.nova.assistant.domain.TranslatorDetectionState
import com.nova.assistant.domain.VoiceSessionMode
import com.nova.assistant.domain.VoiceTranscriptEntry
import com.nova.assistant.domain.VoiceTranscriptSpeaker
import com.nova.assistant.ui.components.NovaAvatarCanvas
import com.nova.assistant.util.PermissionHelper
import com.nova.assistant.wakeword.WakeWordTimeoutPhase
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
import kotlinx.coroutines.launch

@Composable
fun VoiceModeScreen(
    coordinator: NovaCoordinator,
    onRequestMicrophone: () -> Unit,
    onRequestLocation: () -> Unit = {},
    onOpenSetup: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val liveState by coordinator.liveVoiceState.collectAsState()
    val sessionMode by coordinator.voiceSessionMode.collectAsState()
    val rmsLevel by coordinator.voiceRmsLevel.collectAsState()
    val transcripts by coordinator.liveTranscripts.collectAsState()
    val translatorDetection by coordinator.translatorDetection.collectAsState()
    val connectionDetail by coordinator.liveConnectionDetail.collectAsState()
    val errorMessage by coordinator.liveErrorMessage.collectAsState()
    val activeModel by coordinator.liveActiveModel.collectAsState()
    val settings by coordinator.settings.collectAsState()
    val permissions by coordinator.permissions.collectAsState()
    val hasGeminiAuth by coordinator.hasGeminiAuthConfigured.collectAsState()
    val isOnline by coordinator.isOnline.collectAsState()
    val avatarState by coordinator.avatarState.collectAsState()
    val isMicMuted by coordinator.isLiveMicMuted.collectAsState()
    val isAutoMuted by coordinator.isLiveAutoMuted.collectAsState()
    val wakeWordStatus by coordinator.wakeWordStatus.collectAsState()
    val skydiveStatus by coordinator.skydiveStatus.collectAsState()
    val pendingSkydiveApproval by coordinator.pendingSkydiveApproval.collectAsState()

    var skydiveSteerDraft by remember { mutableStateOf("") }
    val isEffectivelyMuted = isMicMuted || isAutoMuted

    BackHandler {
        onClose()
    }

    val myLanguage = SupportedLanguage.fromCode(settings.translatorMyLanguage)
    val otherLanguage = SupportedLanguage.fromCode(settings.translatorOtherLanguage)

    val transcriptListState = rememberLazyListState()
    LaunchedEffect(transcripts.size) {
        if (transcripts.isNotEmpty()) {
            transcriptListState.animateScrollToItem(transcripts.lastIndex)
        }
    }

    val needsHaloPulse = liveState == LiveVoiceState.CONNECTING ||
        liveState == LiveVoiceState.THINKING ||
        liveState == LiveVoiceState.RECONNECTING
    val idlePulse = if (needsHaloPulse) {
        val infiniteTransition = rememberInfiniteTransition(label = "voice_halo")
        val pulse by infiniteTransition.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "idle_pulse"
        )
        pulse
    } else {
        1f
    }

    val effectiveRms = if (isEffectivelyMuted) 0f else rmsLevel.coerceIn(0f, 1f)
    val smoothRms by animateFloatAsState(
        targetValue = effectiveRms,
        animationSpec = tween(durationMillis = 85),
        label = "smooth_rms"
    )
    val haloScale = when (liveState) {
        LiveVoiceState.SPEAKING -> 1f + if (isEffectivelyMuted) 0.10f else smoothRms * 0.28f
        LiveVoiceState.LISTENING -> if (isEffectivelyMuted) 1f else 1f + smoothRms * 0.28f
        LiveVoiceState.CONNECTING, LiveVoiceState.THINKING, LiveVoiceState.RECONNECTING -> idlePulse
        else -> 1f
    }

    val haloColor = when {
        liveState == LiveVoiceState.ERROR -> NovaCoral
        pendingSkydiveApproval != null -> NovaAmber
        skydiveStatus.isPausedByUser && sessionMode == VoiceSessionMode.SKYDIVE_COPILOT -> NovaAmber
        liveState == LiveVoiceState.PAUSED -> NovaAmber
        liveState == LiveVoiceState.SPEAKING -> NovaCyan
        isMicMuted && liveState == LiveVoiceState.LISTENING -> NovaAmber
        isAutoMuted -> NovaIndigo
        sessionMode == VoiceSessionMode.SKYDIVE_COPILOT &&
            skydiveStatus.state == SkydiveState.ACTING -> NovaCyan
        liveState == LiveVoiceState.LISTENING -> NovaEmerald
        liveState == LiveVoiceState.CONNECTING ||
            liveState == LiveVoiceState.THINKING ||
            liveState == LiveVoiceState.RECONNECTING -> NovaIndigo
        else -> NovaTextSecondary
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        NovaObsidian,
                        Color(0xFF0A1424),
                        NovaObsidian
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        // Top Header: Status Badge + Settings + Close
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = haloColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, haloColor.copy(alpha = 0.45f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(haloColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            wakeWordStatus.timeoutPhase == WakeWordTimeoutPhase.PROMPTED_STILL_THERE ||
                                wakeWordStatus.timeoutPhase == WakeWordTimeoutPhase.GRACE_COUNTDOWN ->
                                "Still there? Speak to stay live"
                            isMicMuted && liveState == LiveVoiceState.SPEAKING -> "Mic Muted · Nova Speaking"
                            isMicMuted && liveState == LiveVoiceState.LISTENING -> "Mic Muted · Ready"
                            isAutoMuted && liveState == LiveVoiceState.SPEAKING -> "Auto-muted · Nova Speaking"
                            isAutoMuted -> "Auto-muted · Nova Replying"
                            else -> connectionDetail ?: when (liveState) {
                                LiveVoiceState.LISTENING -> "Live · $activeModel"
                                LiveVoiceState.SPEAKING -> "Speaking · $activeModel"
                                LiveVoiceState.THINKING -> "Thinking"
                                LiveVoiceState.CONNECTING -> "Connecting"
                                LiveVoiceState.RECONNECTING -> "Reconnecting"
                                LiveVoiceState.PAUSED -> "Paused"
                                LiveVoiceState.ERROR -> "Attention needed"
                                LiveVoiceState.DISCONNECTED -> "Ready"
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            IconButton(
                onClick = {
                    scope.launch {
                        coordinator.settingsRepository.setShowVoiceTranscript(!settings.showVoiceTranscript)
                    }
                }
            ) {
                Icon(
                    imageVector = if (settings.showVoiceTranscript) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = if (settings.showVoiceTranscript) "Hide transcript" else "Show transcript",
                    tint = NovaTextSecondary
                )
            }

            IconButton(onClick = onOpenSetup) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Voice settings",
                    tint = NovaTextSecondary
                )
            }

            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Exit Voice Mode",
                    tint = NovaTextPrimary
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Mode Switcher: Companion | Skydive Co-Pilot | Translator
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = NovaSurface,
            border = BorderStroke(1.dp, NovaSurfaceBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(4.dp)) {
                ModeSegmentButton(
                    icon = Icons.Default.GraphicEq,
                    label = "Companion",
                    selected = sessionMode == VoiceSessionMode.COMPANION,
                    onClick = { coordinator.switchVoiceSessionMode(VoiceSessionMode.COMPANION) },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(4.dp))
                ModeSegmentButton(
                    icon = Icons.Default.Bolt,
                    label = "Skydive",
                    selected = sessionMode == VoiceSessionMode.SKYDIVE_COPILOT,
                    onClick = { coordinator.switchVoiceSessionMode(VoiceSessionMode.SKYDIVE_COPILOT) },
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(4.dp))
                ModeSegmentButton(
                    icon = Icons.Default.Translate,
                    label = "Translate",
                    selected = sessionMode == VoiceSessionMode.LIVE_TRANSLATOR,
                    onClick = { coordinator.switchVoiceSessionMode(VoiceSessionMode.LIVE_TRANSLATOR) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Slim Quick Status Strip: Auto-Mute on Pause + Skydive / Vision / Weather
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp)
        ) {
            Surface(
                onClick = { coordinator.setVoiceAutoMuteOnPause(!settings.voiceAutoMuteOnPause) },
                shape = RoundedCornerShape(12.dp),
                color = if (settings.voiceAutoMuteOnPause) NovaCyan.copy(alpha = 0.14f) else NovaSurface,
                border = BorderStroke(
                    1.dp,
                    if (settings.voiceAutoMuteOnPause) NovaCyan.copy(alpha = 0.5f) else NovaSurfaceBorder
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MicOff,
                        contentDescription = null,
                        tint = if (settings.voiceAutoMuteOnPause) NovaCyan else NovaTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (settings.voiceAutoMuteOnPause) "Auto-mute: ON" else "Auto-mute: OFF",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (settings.voiceAutoMuteOnPause) NovaCyan else NovaTextSecondary,
                        maxLines = 1
                    )
                }
            }

            if (sessionMode == VoiceSessionMode.COMPANION || sessionMode == VoiceSessionMode.SKYDIVE_COPILOT) {
                val visionReady = permissions.accessibilityEnabled
                Surface(
                    onClick = {
                        if (!visionReady) {
                            context.startActivity(PermissionHelper.buildAccessibilitySettingsIntent())
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (visionReady) NovaEmerald.copy(alpha = 0.14f) else NovaAmber.copy(alpha = 0.14f),
                    border = BorderStroke(
                        1.dp,
                        if (visionReady) NovaEmerald.copy(alpha = 0.5f) else NovaAmber.copy(alpha = 0.5f)
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = if (visionReady) Icons.Default.CheckCircle else Icons.Default.Visibility,
                            contentDescription = null,
                            tint = if (visionReady) NovaEmerald else NovaAmber,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (visionReady) "Screen vision ready" else "Enable screen vision",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (visionReady) NovaEmerald else NovaAmber,
                            maxLines = 1
                        )
                    }
                }
            }

            if (sessionMode == VoiceSessionMode.SKYDIVE_COPILOT) {
                Surface(
                    onClick = { coordinator.toggleSkydiveSpeedTier() },
                    shape = RoundedCornerShape(12.dp),
                    color = NovaCyan.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, NovaCyan.copy(alpha = 0.5f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = null,
                            tint = NovaCyan,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Tier: ${skydiveStatus.speedTier.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaCyan,
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    onClick = { coordinator.setSkydiveAnnotationsEnabled(!skydiveStatus.annotationsEnabled) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (skydiveStatus.annotationsEnabled) NovaEmerald.copy(alpha = 0.14f) else NovaSurface,
                    border = BorderStroke(
                        1.dp,
                        if (skydiveStatus.annotationsEnabled) NovaEmerald.copy(alpha = 0.5f) else NovaSurfaceBorder
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bolt,
                            contentDescription = null,
                            tint = if (skydiveStatus.annotationsEnabled) NovaEmerald else NovaTextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (skydiveStatus.annotationsEnabled) "HUD: ON" else "HUD: OFF",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (skydiveStatus.annotationsEnabled) NovaEmerald else NovaTextSecondary,
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    onClick = { coordinator.setSkydiveCursorEnabled(!skydiveStatus.cursorEnabled) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (skydiveStatus.cursorEnabled) NovaCyan.copy(alpha = 0.14f) else NovaSurface,
                    border = BorderStroke(
                        1.dp,
                        if (skydiveStatus.cursorEnabled) NovaCyan.copy(alpha = 0.5f) else NovaSurfaceBorder
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.TouchApp,
                            contentDescription = null,
                            tint = if (skydiveStatus.cursorEnabled) NovaCyan else NovaTextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (skydiveStatus.cursorEnabled) "Cursor: ON" else "Cursor: OFF",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (skydiveStatus.cursorEnabled) NovaCyan else NovaTextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }

            if (sessionMode == VoiceSessionMode.COMPANION || sessionMode == VoiceSessionMode.SKYDIVE_COPILOT) {
                Surface(
                    onClick = { coordinator.enterVoiceSleepMode("Sleep chip tapped") },
                    shape = RoundedCornerShape(12.dp),
                    color = NovaIndigo.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, NovaIndigo.copy(alpha = 0.45f))
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DarkMode,
                            contentDescription = null,
                            tint = NovaIndigo,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Sleep",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            if (sessionMode == VoiceSessionMode.COMPANION) {
                val locReady = permissions.locationGranted
                Surface(
                    onClick = {
                        if (!locReady) {
                            onRequestLocation()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (locReady) NovaEmerald.copy(alpha = 0.14f) else NovaSurface,
                    border = BorderStroke(
                        1.dp,
                        if (locReady) NovaEmerald.copy(alpha = 0.5f) else NovaSurfaceBorder
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = if (locReady) NovaEmerald else NovaTextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (locReady) "Weather ready" else "Allow location",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (locReady) NovaEmerald else NovaTextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Translator Language Controls
        AnimatedVisibility(visible = sessionMode == VoiceSessionMode.LIVE_TRANSLATOR) {
            TranslatorControlPanel(
                myLanguage = myLanguage,
                otherLanguage = otherLanguage,
                autoDetect = settings.translatorAutoDetect,
                detectionState = translatorDetection,
                onSelectMyLanguage = { selected ->
                    coordinator.updateTranslatorLanguages(selected, otherLanguage)
                },
                onSelectOtherLanguage = { selected ->
                    coordinator.updateTranslatorLanguages(myLanguage, selected)
                },
                onSwap = { coordinator.swapTranslatorLanguages() },
                onToggleAutoDetect = { coordinator.toggleTranslatorAutoDetect(it) },
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        // Skydive Co-Pilot Cross-App Launch & Live Steer Controls
        AnimatedVisibility(visible = sessionMode == VoiceSessionMode.SKYDIVE_COPILOT) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = NovaSurface,
                border = BorderStroke(1.dp, NovaCyan.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Skydive Live Screen Co-Pilot",
                                style = MaterialTheme.typography.labelLarge,
                                color = NovaCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = skydiveStatus.caption.ifBlank {
                                    "Continuous screen stream + visual guides + hands-free control."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = NovaTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (permissions.accessibilityEnabled) {
                            Button(
                                onClick = { coordinator.minimizeVoiceModeToSkydiveOverlay() },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Layers,
                                    contentDescription = null,
                                    tint = Color(0xFF04101A),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Watch Over Apps",
                                    color = Color(0xFF04101A),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = skydiveSteerDraft,
                            onValueChange = { skydiveSteerDraft = it },
                            placeholder = {
                                Text(
                                    text = "Steer mid-task (e.g. \"skip that, open settings instead\")",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NovaTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(
                                onSend = {
                                    if (skydiveSteerDraft.isNotBlank()) {
                                        coordinator.sendSkydiveTextSteer(skydiveSteerDraft)
                                        skydiveSteerDraft = ""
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
                        IconButton(
                            onClick = {
                                if (skydiveSteerDraft.isNotBlank()) {
                                    coordinator.sendSkydiveTextSteer(skydiveSteerDraft)
                                    skydiveSteerDraft = ""
                                }
                            },
                            enabled = skydiveSteerDraft.isNotBlank(),
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(if (skydiveSteerDraft.isNotBlank()) NovaCyan else NovaSurfaceElevated)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send Skydive redirect",
                                tint = if (skydiveSteerDraft.isNotBlank()) Color(0xFF04101A) else NovaTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Permission or Auth Gate Banners
        if (!permissions.microphoneGranted) {
            VoiceNoticeCard(
                title = "Microphone Permission Needed",
                body = "Grant microphone access to stream real-time voice to Nova.",
                actionLabel = "Allow Mic",
                accent = NovaAmber,
                onAction = onRequestMicrophone,
                modifier = Modifier.padding(top = 10.dp)
            )
        } else if (sessionMode == VoiceSessionMode.SKYDIVE_COPILOT && !permissions.accessibilityEnabled) {
            VoiceNoticeCard(
                title = "Enable Accessibility for Skydive",
                body = "Skydive needs Accessibility Service so Nova can stream your screen, draw guides, and act across other apps.",
                actionLabel = "Enable",
                accent = NovaAmber,
                onAction = { context.startActivity(PermissionHelper.buildAccessibilitySettingsIntent()) },
                modifier = Modifier.padding(top = 10.dp)
            )
        } else if (!hasGeminiAuth) {
            VoiceNoticeCard(
                title = "Connect Gemini Live",
                body = "Add your Ephemeral Token server URL or optional personal Gemini API key in Setup -> Gemini Live Voice & Translator.",
                actionLabel = "Open Setup",
                accent = NovaCyan,
                onAction = onOpenSetup,
                modifier = Modifier.padding(top = 10.dp)
            )
        } else if (!isOnline) {
            VoiceNoticeCard(
                title = "Device Offline",
                body = "Gemini Live requires internet access. Close Voice Mode to use Nova's offline voice commands.",
                actionLabel = "Close",
                accent = NovaAmber,
                onAction = onClose,
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        pendingSkydiveApproval?.let { approval ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = NovaSurfaceElevated,
                border = BorderStroke(1.5.dp, NovaAmber),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(12.dp)
                ) {
                    Text(
                        text = approval.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = NovaAmber,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = approval.reason,
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { coordinator.approvePendingSkydiveAction() },
                            colors = ButtonDefaults.buttonColors(containerColor = NovaEmerald),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Approve", color = Color(0xFF04101A), fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { coordinator.rejectPendingSkydiveAction() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Decline", color = NovaCoral)
                        }
                    }
                }
            }
        }

        errorMessage?.let { err ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = NovaCoral.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, NovaCoral.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = NovaCoral,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { coordinator.startOrResumeLiveVoice() }) {
                        Text("Retry", color = NovaCyan)
                    }
                }
            }
        }

        // Centerpiece 2.5D Nova Character with Reactive Halo
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = if (settings.showVoiceTranscript) 12.dp else 28.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(210.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(188.dp)
                        .scale(haloScale)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    haloColor.copy(alpha = 0.28f),
                                    haloColor.copy(alpha = 0.04f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                NovaAvatarCanvas(
                    state = if (liveState == LiveVoiceState.PAUSED) NovaAvatarState.IDLE else avatarState,
                    voiceLevel = smoothRms,
                    size = 164.dp,
                    modifier = Modifier.clickable {
                        if (liveState == LiveVoiceState.SPEAKING) {
                            coordinator.interruptLiveVoice()
                        } else if (liveState == LiveVoiceState.PAUSED) {
                            coordinator.resumeLiveVoice()
                        } else {
                            coordinator.triggerAvatarTapReaction()
                        }
                    }
                )
            }

            val stateHeadline = when {
                wakeWordStatus.timeoutPhase == WakeWordTimeoutPhase.PROMPTED_STILL_THERE ||
                    wakeWordStatus.timeoutPhase == WakeWordTimeoutPhase.GRACE_COUNTDOWN ->
                    "Still there? Speak anytime to continue"
                sessionMode == VoiceSessionMode.SKYDIVE_COPILOT && pendingSkydiveApproval != null ->
                    "Safety check — confirm action below"
                sessionMode == VoiceSessionMode.SKYDIVE_COPILOT && skydiveStatus.isPausedByUser ->
                    "Skydive paused — you're in control"
                else -> when (liveState) {
                    LiveVoiceState.DISCONNECTED -> "Tap Start to speak with Nova"
                    LiveVoiceState.CONNECTING -> "Connecting to Nova Live..."
                    LiveVoiceState.LISTENING -> when {
                        isMicMuted -> "Mic muted — tap Unmute to speak"
                        isAutoMuted -> "Auto-muted — Nova is replying..."
                        sessionMode == VoiceSessionMode.SKYDIVE_COPILOT -> "Skydive watching & listening live"
                        sessionMode == VoiceSessionMode.LIVE_TRANSLATOR -> "Listening for either speaker..."
                        else -> "Listening — speak naturally"
                    }
                    LiveVoiceState.THINKING -> if (isAutoMuted) {
                        "Auto-muted · Nova is replying..."
                    } else {
                        "Understanding..."
                    }
                    LiveVoiceState.SPEAKING -> when {
                        isMicMuted && sessionMode == VoiceSessionMode.LIVE_TRANSLATOR -> "Interpreting (mic muted)"
                        isMicMuted -> "Nova is speaking (mic muted)"
                        isAutoMuted && sessionMode == VoiceSessionMode.LIVE_TRANSLATOR -> "Interpreting (auto-muted)"
                        isAutoMuted -> "Nova is speaking (auto-muted — tap Interrupt to chime in)"
                        sessionMode == VoiceSessionMode.SKYDIVE_COPILOT -> "Skydive guiding & speaking"
                        sessionMode == VoiceSessionMode.LIVE_TRANSLATOR -> "Interpreting live..."
                        else -> "Nova is speaking (speak or tap to interrupt)"
                    }
                    LiveVoiceState.PAUSED -> "Session paused"
                    LiveVoiceState.RECONNECTING -> "Reconnecting..."
                    LiveVoiceState.ERROR -> "Connection issue"
                }
            }

            Text(
                text = stateHeadline,
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    isMicMuted && (liveState == LiveVoiceState.LISTENING || liveState == LiveVoiceState.SPEAKING) -> NovaAmber
                    isAutoMuted -> NovaCyan
                    else -> NovaTextPrimary
                },
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
        }

        // Optional Compact Live Transcript
        if (settings.showVoiceTranscript) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = NovaSurface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, NovaSurfaceBorder),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (transcripts.isEmpty()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Text(
                            text = when (sessionMode) {
                                VoiceSessionMode.LIVE_TRANSLATOR ->
                                    "Two-way live translations will appear here as each person speaks."
                                VoiceSessionMode.SKYDIVE_COPILOT ->
                                    "Tap 'Watch Over Apps' or speak a multi-step task — Skydive glides its AI mouse cursor to click buttons, type text, and long-scroll across apps. Say \"Nova sleep\" anytime to return to standby."
                                else ->
                                    "Start speaking anytime — Nova responds conversationally and listens continuously. Say \"Nova sleep\" to pause into offline wake-word standby."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaTextSecondary
                        )
                    }
                } else {
                    LazyColumn(
                        state = transcriptListState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(transcripts, key = { it.id }) { entry ->
                            VoiceTranscriptRow(entry = entry)
                        }
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Bottom Controls Dock: Mute Mic | Pause/Resume | Interrupt | End Session
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = NovaSurface,
            border = BorderStroke(1.dp, NovaSurfaceBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            ) {
                val isPaused = liveState == LiveVoiceState.PAUSED
                val isDisconnectedOrError = liveState == LiveVoiceState.DISCONNECTED || liveState == LiveVoiceState.ERROR
                val canMuteToggle = !isDisconnectedOrError

                // Mute / Unmute user microphone without interrupting Nova's speech output
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { coordinator.toggleLiveMicMuted() },
                        enabled = canMuteToggle,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    !canMuteToggle -> NovaSurfaceElevated
                                    isMicMuted -> NovaCoral.copy(alpha = 0.24f)
                                    else -> NovaSurfaceElevated
                                }
                            )
                            .alpha(if (canMuteToggle) 1f else 0.45f)
                    ) {
                        Icon(
                            imageVector = if (isMicMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (isMicMuted) "Unmute microphone" else "Mute microphone",
                            tint = when {
                                !canMuteToggle -> NovaTextSecondary
                                isMicMuted -> NovaCoral
                                else -> NovaCyan
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isMicMuted) "Muted" else "Mute",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (canMuteToggle && isMicMuted) NovaCoral else NovaTextSecondary
                    )
                }

                // Pause / Resume / Start entire live session
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = {
                            when {
                                isDisconnectedOrError -> coordinator.startOrResumeLiveVoice()
                                isPaused -> coordinator.resumeLiveVoice()
                                else -> coordinator.pauseLiveVoice()
                            }
                        },
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isPaused -> NovaEmerald
                                    isDisconnectedOrError -> NovaCyan
                                    else -> NovaSurfaceElevated
                                }
                            )
                    ) {
                        Icon(
                            imageVector = when {
                                isPaused || isDisconnectedOrError -> Icons.Default.PlayArrow
                                else -> Icons.Default.Pause
                            },
                            contentDescription = when {
                                isPaused -> "Resume session"
                                isDisconnectedOrError -> "Start voice session"
                                else -> "Pause session"
                            },
                            tint = if (isPaused || isDisconnectedOrError) Color(0xFF04101A) else NovaAmber
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = when {
                            isPaused -> "Resume"
                            isDisconnectedOrError -> "Start"
                            else -> "Pause"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextSecondary
                    )
                }

                // Interrupt Nova while speaking
                val canInterrupt = liveState == LiveVoiceState.SPEAKING
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { coordinator.interruptLiveVoice() },
                        enabled = canInterrupt,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(if (canInterrupt) NovaAmber.copy(alpha = 0.22f) else NovaSurfaceElevated)
                            .alpha(if (canInterrupt) 1f else 0.45f)
                    ) {
                        Icon(
                            imageVector = if (canInterrupt) Icons.AutoMirrored.Filled.VolumeOff else Icons.Default.PanTool,
                            contentDescription = "Interrupt Nova",
                            tint = if (canInterrupt) NovaAmber else NovaTextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Interrupt",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (canInterrupt) NovaAmber else NovaTextSecondary
                    )
                }

                // End Session cleanly
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(NovaCoral)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "End live session",
                            tint = Color.White
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "End",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaCoral
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) NovaCyan.copy(alpha = 0.18f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, NovaCyan.copy(alpha = 0.55f)) else null,
        modifier = modifier
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 9.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) NovaCyan else NovaTextSecondary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) NovaCyan else NovaTextSecondary,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TranslatorControlPanel(
    myLanguage: SupportedLanguage,
    otherLanguage: SupportedLanguage,
    autoDetect: Boolean,
    detectionState: TranslatorDetectionState,
    onSelectMyLanguage: (SupportedLanguage) -> Unit,
    onSelectOtherLanguage: (SupportedLanguage) -> Unit,
    onSwap: () -> Unit,
    onToggleAutoDetect: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val experimentalNotice = listOfNotNull(
        myLanguage.experimentalSpeechNotice,
        otherLanguage.experimentalSpeechNotice
    ).distinct().firstOrNull()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = NovaSurface,
        border = BorderStroke(1.dp, NovaSurfaceBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                LanguageDropdownChip(
                    caption = "My Language",
                    selected = myLanguage,
                    allowAuto = true,
                    onSelect = onSelectMyLanguage,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onSwap,
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SwapHoriz,
                        contentDescription = "Swap languages",
                        tint = NovaCyan
                    )
                }

                LanguageDropdownChip(
                    caption = "Other Speaker",
                    selected = otherLanguage,
                    allowAuto = false,
                    onSelect = onSelectOtherLanguage,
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
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary
                    )
                    Text(
                        text = detectionState.directionSummary
                            ?: "Bidirectional: ${myLanguage.englishName} ↔ ${otherLanguage.englishName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (detectionState.isUncertain) NovaAmber else NovaCyan
                    )
                }
                Switch(
                    checked = autoDetect,
                    onCheckedChange = onToggleAutoDetect,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(0xFF04101A),
                        checkedTrackColor = NovaCyan
                    )
                )
            }

            if (experimentalNotice != null) {
                Text(
                    text = experimentalNotice,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaAmber
                )
            }

            if (detectionState.isUncertain && !detectionState.uncertaintyMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NovaAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, NovaAmber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(8.dp)
                    ) {
                        Text(
                            text = detectionState.uncertaintyMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (autoDetect) {
                            Spacer(modifier = Modifier.width(6.dp))
                            OutlinedButton(onClick = { onToggleAutoDetect(false) }) {
                                Text("Lock Pair", color = NovaAmber)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageDropdownChip(
    caption: String,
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
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = NovaTextSecondary
                )
                Text(
                    text = selected.englishName,
                    style = MaterialTheme.typography.labelLarge,
                    color = NovaTextPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { lang ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(lang.englishName, fontWeight = FontWeight.Medium)
                            if (lang.nativeLabel != lang.englishName) {
                                Text(
                                    lang.nativeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NovaTextSecondary
                                )
                            }
                        }
                    },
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
private fun VoiceTranscriptRow(entry: VoiceTranscriptEntry) {
    val isUser = entry.speaker == VoiceTranscriptSpeaker.USER
    val isTranslated = entry.speaker == VoiceTranscriptSpeaker.TRANSLATED
    val isSystem = entry.speaker == VoiceTranscriptSpeaker.SYSTEM

    val badgeColor = when (entry.speaker) {
        VoiceTranscriptSpeaker.USER -> NovaIndigo
        VoiceTranscriptSpeaker.NOVA -> NovaCyan
        VoiceTranscriptSpeaker.TRANSLATED -> NovaEmerald
        VoiceTranscriptSpeaker.SYSTEM -> NovaAmber
    }

    val speakerTag = when (entry.speaker) {
        VoiceTranscriptSpeaker.USER -> entry.detectedLanguage?.let { "Heard ($it)" } ?: "Heard"
        VoiceTranscriptSpeaker.TRANSLATED -> entry.targetLanguage?.let { "Translated ($it)" } ?: "Translation"
        VoiceTranscriptSpeaker.NOVA -> "Nova"
        VoiceTranscriptSpeaker.SYSTEM -> "Device Action"
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = when {
            isUser -> NovaIndigo.copy(alpha = 0.16f)
            isTranslated -> NovaEmerald.copy(alpha = 0.14f)
            isSystem -> NovaAmber.copy(alpha = 0.14f)
            else -> NovaSurfaceElevated
        },
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = speakerTag,
                style = MaterialTheme.typography.labelSmall,
                color = badgeColor,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = entry.text,
                style = MaterialTheme.typography.bodyMedium,
                color = NovaTextPrimary
            )
        }
    }
}

@Composable
private fun VoiceNoticeCard(
    title: String,
    body: String,
    actionLabel: String,
    accent: Color,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = NovaSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextPrimary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(containerColor = accent)
            ) {
                Text(actionLabel, color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
