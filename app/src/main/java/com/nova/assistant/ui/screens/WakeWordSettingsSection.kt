package com.nova.assistant.ui.screens

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.data.preferences.NovaSettings
import com.nova.assistant.domain.PermissionSnapshot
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
import com.nova.assistant.wakeword.WakeWordSensitivity
import com.nova.assistant.wakeword.WakeWordSettings
import com.nova.assistant.wakeword.WakeWordState
import com.nova.assistant.wakeword.WakeWordStatusSnapshot
import com.nova.assistant.wakeword.WakeWordTimeoutPhase
import kotlin.math.roundToInt

@Composable
fun WakeWordSettingsSection(
    coordinator: NovaCoordinator,
    settings: NovaSettings,
    permissions: PermissionSnapshot,
    wakeStatus: WakeWordStatusSnapshot,
    hasGeminiAuth: Boolean,
    onRequestMicrophone: () -> Unit,
    onRequestNotifications: () -> Unit
) {
    val context = LocalContext.current
    var showBackgroundDisclosure by remember { mutableStateOf(false) }

    val stateColor = when (wakeStatus.state) {
        WakeWordState.LISTENING -> NovaEmerald
        WakeWordState.WAKE_DETECTED,
        WakeWordState.CONVERSATION -> NovaCyan
        WakeWordState.STARTING,
        WakeWordState.CONNECTING -> NovaIndigo
        WakeWordState.RETURNING_TO_STANDBY -> NovaAmber
        WakeWordState.ERROR -> NovaCoral
        WakeWordState.DISABLED -> NovaTextSecondary
    }

    val isBatteryUnrestricted = permissions.batteryOptimizationIgnored

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Hands-Free Wake Word (\"Hey Nova\")",
            style = MaterialTheme.typography.titleMedium,
            color = NovaTextPrimary
        )
        Text(
            text = "Keep an efficient offline listener ready so saying \"Hey Nova\" launches hands-free Gemini Live voice conversation.",
            style = MaterialTheme.typography.bodyMedium,
            color = NovaTextSecondary
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = NovaSurface,
            border = BorderStroke(
                1.dp,
                if (wakeStatus.state == WakeWordState.DISABLED) NovaSurfaceBorder else stateColor.copy(alpha = 0.5f)
            )
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                // Status + Master Enable Switch
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(stateColor.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Hearing,
                            contentDescription = null,
                            tint = stateColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = wakeStatus.state.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (wakeStatus.state == WakeWordState.ERROR) NovaCoral else NovaTextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        val subLabel = when {
                            wakeStatus.timeoutPhase == WakeWordTimeoutPhase.PROMPTED_STILL_THERE ||
                                wakeStatus.timeoutPhase == WakeWordTimeoutPhase.GRACE_COUNTDOWN ->
                                "Checking if you're still there — speak to continue"
                            else -> wakeStatus.statusMessage
                        }
                        Text(
                            text = subLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )
                    }
                    Switch(
                        checked = settings.wakeWordEnabled,
                        onCheckedChange = { enable ->
                            if (enable && !permissions.microphoneGranted) {
                                showBackgroundDisclosure = true
                            } else {
                                showBackgroundDisclosure = false
                                coordinator.toggleWakeWordStandby(enable)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color(0xFF04101A),
                            checkedTrackColor = NovaCyan
                        )
                    )
                }

                // Clear permission & background listening disclosure when mic permission is missing
                if (!permissions.microphoneGranted && (showBackgroundDisclosure || settings.wakeWordEnabled)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NovaSurfaceElevated,
                        border = BorderStroke(1.dp, NovaAmber.copy(alpha = 0.55f))
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = null,
                                    tint = NovaAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Microphone Access & Background Standby Notice",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NovaAmber,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "When Wake Word Mode is on, Nova displays a persistent notification and listens locally in RAM only for \"Hey Nova\". Standby audio stays completely offline on your device and is never saved or uploaded unless you say \"Hey Nova\".",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextPrimary
                            )
                            Button(
                                onClick = {
                                    coordinator.requestWakeWordStandbyAfterPermissionPrompt()
                                    onRequestMicrophone()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
                            ) {
                                Text(
                                    text = "Allow Microphone & Enable Standby",
                                    color = Color(0xFF04101A),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (!permissions.notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NovaSurfaceElevated,
                        border = BorderStroke(1.dp, NovaAmber.copy(alpha = 0.45f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Notifications,
                                contentDescription = null,
                                tint = NovaAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Allow notifications so Android shows the active \"Hey Nova\" listening indicator cleanly.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(onClick = onRequestNotifications) {
                                Text("Allow", color = NovaCyan)
                            }
                        }
                    }
                }

                if (!hasGeminiAuth) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NovaAmber.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, NovaAmber.copy(alpha = 0.45f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = NovaAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Add a Gemini Live Token Server URL or personal Gemini key above so Nova can start live voice after \"Hey Nova\" triggers.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextPrimary
                            )
                        }
                    }
                }

                if (!wakeStatus.modelAssetsReady) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NovaCoral.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, NovaCoral.copy(alpha = 0.5f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = NovaCoral,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Offline wake-word model files were not bundled into this APK.",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextPrimary
                            )
                        }
                    }
                }

                if (wakeStatus.state == WakeWordState.ERROR && !wakeStatus.errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NovaCoral.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, NovaCoral.copy(alpha = 0.5f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp)
                        ) {
                            Text(
                                text = wakeStatus.errorMessage,
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(onClick = { coordinator.toggleWakeWordStandby(true) }) {
                                Text("Retry", color = NovaCyan)
                            }
                        }
                    }
                }

                // Wake Phrase & Sensitivity
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text(
                            text = "Active Wake Phrase",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )
                        Text(
                            text = "\"${wakeStatus.activePhrase}\" · Offline Zipformer",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaCyan,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (settings.wakeWordEnabled && wakeStatus.state == WakeWordState.DISABLED) {
                        OutlinedButton(onClick = { coordinator.toggleWakeWordStandby(true) }) {
                            Text("Start Standby", color = NovaEmerald)
                        }
                    }
                }

                // Voice-Activated Sleep Mode Phrase
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.DarkMode,
                            contentDescription = null,
                            tint = NovaIndigo,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Voice Sleep Phrase: \"${settings.voiceSleepPhrase}\"",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextPrimary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = "Say \"Nova sleep\" or \"Sleep Nova\" anytime mid-conversation to stop active listening and return to offline \"Hey Nova\" standby.",
                        style = MaterialTheme.typography.labelSmall,
                        color = NovaTextSecondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        val sleepPresets = listOf("Nova sleep", "Sleep Nova", "Go to sleep Nova")
                        sleepPresets.forEach { phrase ->
                            val selected = settings.voiceSleepPhrase.equals(phrase, ignoreCase = true)
                            AssistChip(
                                onClick = { coordinator.setVoiceSleepPhrase(phrase) },
                                label = {
                                    Text(
                                        text = "\"$phrase\"",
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

                val selectedSensitivity = WakeWordSensitivity.fromRaw(settings.wakeWordSensitivity)
                Text(
                    text = "Detection Sensitivity",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextPrimary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    WakeWordSensitivity.entries.forEach { level ->
                        val selected = level == selectedSensitivity
                        AssistChip(
                            onClick = { coordinator.setWakeWordSensitivity(level) },
                            label = {
                                Text(
                                    text = level.label,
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
                Text(
                    text = selectedSensitivity.description,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextSecondary
                )

                // Smart Conversation Timeout Slider
                Column {
                    val timeoutSec = settings.wakeWordConversationTimeoutSec.coerceIn(
                        WakeWordSettings.MIN_CONVERSATION_TIMEOUT_SEC,
                        WakeWordSettings.MAX_CONVERSATION_TIMEOUT_SEC
                    )
                    Text(
                        text = "Smart Inactivity Timeout: ${timeoutSec}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextPrimary
                    )
                    Text(
                        text = "When hands-free speech goes quiet for ${timeoutSec}s, Nova asks \"Still there?\" before closing the live stream.",
                        style = MaterialTheme.typography.labelSmall,
                        color = NovaTextSecondary
                    )
                    Slider(
                        value = timeoutSec.toFloat(),
                        onValueChange = { raw ->
                            val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(
                                WakeWordSettings.MIN_CONVERSATION_TIMEOUT_SEC,
                                WakeWordSettings.MAX_CONVERSATION_TIMEOUT_SEC
                            )
                            coordinator.setWakeWordConversationTimeoutSec(snapped)
                        },
                        valueRange = WakeWordSettings.MIN_CONVERSATION_TIMEOUT_SEC.toFloat()..
                            WakeWordSettings.MAX_CONVERSATION_TIMEOUT_SEC.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = NovaCyan,
                            activeTrackColor = NovaCyan
                        )
                    )
                }

                // Auto-return to standby & closing announcement toggles
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Return to standby after conversation",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaTextPrimary
                        )
                        Text(
                            text = "Automatically re-arms \"Hey Nova\" detection once a voice session ends or times out.",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )
                    }
                    Switch(
                        checked = settings.wakeWordReturnToStandby,
                        onCheckedChange = { coordinator.setWakeWordReturnToStandby(it) }
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Speak closing notice on timeout",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaTextPrimary
                        )
                        Text(
                            text = "Says \"Going back to standby.\" after \"Still there?\" gets no reply.",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )
                    }
                    Switch(
                        checked = settings.wakeWordSpeakClosingAck,
                        onCheckedChange = { coordinator.setWakeWordSpeakClosingAck(it) }
                    )
                }

                // On-Device Privacy & Battery / HONOR MagicOS Guidance
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NovaSurfaceElevated,
                    border = BorderStroke(1.dp, NovaSurfaceBorder)
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = NovaEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Standby Privacy Guarantee",
                                style = MaterialTheme.typography.labelLarge,
                                color = NovaEmerald,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = "Standby audio is processed locally in reused memory buffers via offline sherpa-onnx. Silence frames are skipped early by an energy gate, no standby audio is recorded, and Gemini Live only connects after \"Hey Nova\" is detected.",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isBatteryUnrestricted) Icons.Default.CheckCircle else Icons.Default.BatteryChargingFull,
                                contentDescription = null,
                                tint = if (isBatteryUnrestricted) NovaEmerald else NovaCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isBatteryUnrestricted) {
                                    "Battery optimization is Unrestricted"
                                } else {
                                    "Background Reliability (Android 14+, HiOS/XOS, MagicOS)"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isBatteryUnrestricted) NovaEmerald else NovaCyan,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = if (isBatteryUnrestricted) {
                                "Unrestricted battery is active so \"Hey Nova\" and Skydive stay alive during long sleep and across other apps. On Tecno/Infinix/HONOR phones, also lock Nova in Recent Apps if the OS still kills it overnight."
                            } else {
                                "Tap Allow Unrestricted below so Android, HiOS/XOS, or MagicOS never kills \"Hey Nova\" during long sleep or cuts off Skydive when switching to apps like WhatsApp."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaTextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val directIntent = if (!isBatteryUnrestricted) {
                                        PermissionHelper.buildRequestIgnoreBatteryOptimizationsIntent(context)
                                    } else {
                                        PermissionHelper.buildBatteryOptimizationListIntent()
                                    }
                                    runCatching {
                                        context.startActivity(directIntent)
                                    }.onFailure {
                                        runCatching {
                                            context.startActivity(PermissionHelper.buildBatteryOptimizationListIntent())
                                        }.onFailure {
                                            context.startActivity(PermissionHelper.buildAppDetailsIntent(context))
                                        }
                                    }
                                }
                            ) {
                                Text(
                                    text = if (isBatteryUnrestricted) "Battery Settings" else "Allow Unrestricted",
                                    color = if (isBatteryUnrestricted) NovaEmerald else NovaCyan
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    context.startActivity(PermissionHelper.buildAppDetailsIntent(context))
                                }
                            ) {
                                Text("Nova App Info", color = NovaTextPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}
