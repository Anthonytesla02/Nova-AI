package com.nova.assistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nova.assistant.accessibility.AssistanceResolution
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.LiveWorkflowProgress
import com.nova.assistant.domain.PendingExternalAction
import com.nova.assistant.domain.PendingSkillParameterPrompt
import com.nova.assistant.domain.UserAssistancePrompt
import com.nova.assistant.domain.WorkflowExecutionState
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

@Composable
fun DemonstrationRecordingBar(
    recordingState: DemonstrationRecordingState,
    capturedStepCount: Int,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStopAndReview: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (recordingState != DemonstrationRecordingState.RECORDING &&
        recordingState != DemonstrationRecordingState.PAUSED
    ) {
        return
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = NovaCoral.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, NovaCoral.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.FiberManualRecord,
                contentDescription = null,
                tint = if (recordingState == DemonstrationRecordingState.RECORDING) NovaCoral else NovaAmber,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (recordingState == DemonstrationRecordingState.RECORDING) {
                        "Demonstration Mode • $capturedStepCount step(s)"
                    } else {
                        "Recording Paused • $capturedStepCount step(s)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Perform the task in any app, then tap Stop & Review.",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextSecondary
                )
            }

            IconButton(
                onClick = {
                    if (recordingState == DemonstrationRecordingState.RECORDING) onPause() else onResume()
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = if (recordingState == DemonstrationRecordingState.RECORDING) {
                        Icons.Default.Pause
                    } else {
                        Icons.Default.PlayArrow
                    },
                    contentDescription = if (recordingState == DemonstrationRecordingState.RECORDING) {
                        "Pause recording"
                    } else {
                        "Resume recording"
                    },
                    tint = NovaTextPrimary
                )
            }

            Button(
                onClick = onStopAndReview,
                colors = ButtonDefaults.buttonColors(containerColor = NovaCoral)
            ) {
                Text("Stop", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun LiveWorkflowControlBar(
    progress: LiveWorkflowProgress,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = NovaSurfaceElevated,
        border = BorderStroke(1.dp, NovaIndigo.copy(alpha = 0.7f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${progress.workflowName} (${progress.currentStep}/${progress.totalSteps})",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaCyan,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (progress.executionState == WorkflowExecutionState.PAUSED) {
                        "Paused — ${progress.stepDescription}"
                    } else {
                        progress.stepDescription
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextPrimary
                )
            }

            if (progress.executionState == WorkflowExecutionState.PAUSED) {
                IconButton(onClick = onResume, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Resume workflow", tint = NovaEmerald)
                }
            } else if (progress.executionState == WorkflowExecutionState.RUNNING) {
                IconButton(onClick = onPause, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Pause, contentDescription = "Pause workflow", tint = NovaAmber)
                }
            }

            IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Stop, contentDescription = "Stop workflow", tint = NovaCoral)
            }
        }
    }
}

@Composable
fun SkillParametersDialog(
    prompt: PendingSkillParameterPrompt,
    onDismiss: () -> Unit,
    onRunWithParams: (Map<String, String>) -> Unit
) {
    val values = remember(prompt.skillId) {
        mutableStateMapOf<String, String>().apply {
            prompt.definition.parameters.forEach { param ->
                put(param.key, prompt.prefilledValues[param.key] ?: param.defaultValue)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NovaSurface,
        title = {
            Text(
                text = "Run \"${prompt.skillName}\"",
                color = NovaTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Provide the inputs for this reusable workflow:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaTextSecondary
                )
                prompt.definition.parameters.forEach { param ->
                    OutlinedTextField(
                        value = values[param.key].orEmpty(),
                        onValueChange = { values[param.key] = it },
                        label = { Text(param.label) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NovaTextPrimary,
                            unfocusedTextColor = NovaTextPrimary,
                            focusedBorderColor = NovaCyan,
                            unfocusedBorderColor = NovaSurfaceBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onRunWithParams(values.toMap()) },
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Run Skill", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel", color = NovaTextPrimary)
            }
        }
    )
}

@Composable
fun SkillConfirmationDialog(
    skillName: String,
    purpose: String,
    stepCount: Int,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = NovaSurface,
        title = {
            Text("Confirm Skill Execution", color = NovaAmber, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "\"$skillName\" ($stepCount steps) includes actions marked for confirmation.",
                    color = NovaTextPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (purpose.isNotBlank()) {
                    Text(text = purpose, color = NovaTextSecondary, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Approve & Run", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onCancel) {
                Text("Cancel", color = NovaTextPrimary)
            }
        }
    )
}

@Composable
fun UserAssistanceDialog(
    prompt: UserAssistancePrompt,
    onResolve: (AssistanceResolution) -> Unit
) {
    AlertDialog(
        onDismissRequest = { onResolve(AssistanceResolution.STOP_WORKFLOW) },
        containerColor = NovaSurface,
        title = {
            Text(
                text = "Assistance Needed (Step ${prompt.stepIndex}/${prompt.totalSteps})",
                color = NovaAmber,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = prompt.failureReason,
                    color = NovaTextPrimary,
                    style = MaterialTheme.typography.bodyMedium
                )
                prompt.currentScreenSummary?.let { summary ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = NovaSurfaceElevated,
                        border = BorderStroke(1.dp, NovaSurfaceBorder)
                    ) {
                        Text(
                            text = summary.take(320),
                            color = NovaTextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                Text(
                    text = "You can navigate to the right screen or handle a prompt manually, then choose an option below:",
                    color = NovaTextSecondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { onResolve(AssistanceResolution.STOP_WORKFLOW) }) {
                    Text("Stop", color = NovaCoral)
                }
                OutlinedButton(onClick = { onResolve(AssistanceResolution.SKIP_STEP) }) {
                    Text("Skip", color = NovaTextPrimary)
                }
                Button(
                    onClick = { onResolve(AssistanceResolution.RETRY_STEP) },
                    colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
                ) {
                    Text("Retry", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    )
}

@Composable
fun ExternalActionApprovalDialog(
    action: PendingExternalAction,
    onApproveEmailDraft: (recipient: String, subject: String, body: String) -> Unit,
    onCancel: () -> Unit
) {
    var recipient by remember(action.taskId) { mutableStateOf(action.recipient) }
    var subject by remember(action.taskId) { mutableStateOf(action.subject) }
    var body by remember(action.taskId) { mutableStateOf(action.body) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = NovaTextPrimary,
        unfocusedTextColor = NovaTextPrimary,
        focusedBorderColor = NovaCyan,
        unfocusedBorderColor = NovaSurfaceBorder
    )

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = NovaSurface,
        title = {
            Text(
                text = action.title,
                color = NovaAmber,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = action.reason,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextSecondary
                )
                OutlinedTextField(
                    value = recipient,
                    onValueChange = { recipient = it },
                    label = { Text("Recipient (To)") },
                    placeholder = { Text("name@example.com") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("Subject") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Prepared Email Body") },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onApproveEmailDraft(recipient.trim(), subject.trim(), body.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Open Email Draft", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onCancel) {
                Text("Cancel", color = NovaTextPrimary)
            }
        }
    )
}
