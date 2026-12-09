package com.nova.assistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.data.local.SkillEntity
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.WorkflowDefinition
import com.nova.assistant.domain.WorkflowExecutionState
import com.nova.assistant.domain.WorkflowParameter
import com.nova.assistant.domain.WorkflowSerializer
import com.nova.assistant.domain.WorkflowStep
import com.nova.assistant.overlay.NovaOverlayService
import com.nova.assistant.ui.components.DemonstrationRecordingBar
import com.nova.assistant.ui.components.EditableWorkflowStepRow
import com.nova.assistant.ui.components.LiveWorkflowControlBar
import com.nova.assistant.ui.components.WorkflowParameterEditorModal
import com.nova.assistant.ui.components.WorkflowStepEditorModal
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SkillsScreen(
    coordinator: NovaCoordinator,
    onOpenSetupTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val skills by coordinator.skills.collectAsState()
    val logs by coordinator.skillExecutionLogs.collectAsState()
    val demoState by coordinator.demonstrationState.collectAsState()
    val capturedSteps by coordinator.capturedDemonstrationSteps.collectAsState()
    val isAnalyzingDemo by coordinator.isAnalyzingDemo.collectAsState()
    val synthesizedDraft by coordinator.synthesizedDraft.collectAsState()
    val liveProgress by coordinator.liveWorkflowProgress.collectAsState()
    val permissions by coordinator.permissions.collectAsState()
    val overlayRunning by coordinator.overlayRunning.collectAsState()

    var selectedSubTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var editingSkill by remember { mutableStateOf<SkillEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renamingSkill by remember { mutableStateOf<SkillEntity?>(null) }

    val dateFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NovaObsidian)
    ) {
        TabRow(
            selectedTabIndex = selectedSubTab,
            containerColor = NovaSurface,
            contentColor = NovaCyan
        ) {
            Tab(
                selected = selectedSubTab == 0,
                onClick = { selectedSubTab = 0 },
                text = { Text("Skills (${skills.size})") }
            )
            Tab(
                selected = selectedSubTab == 1,
                onClick = { selectedSubTab = 1 },
                text = { Text("Execution Logs (${logs.size})") }
            )
        }

        liveProgress?.let { progress ->
            LiveWorkflowControlBar(
                progress = progress,
                onPause = { coordinator.pauseWorkflowExecution() },
                onResume = { coordinator.resumeWorkflowExecution() },
                onStop = { coordinator.stopWorkflowExecution() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        DemonstrationRecordingBar(
            recordingState = demoState,
            capturedStepCount = capturedSteps.size,
            onPause = { coordinator.pauseDemonstrationMode() },
            onResume = { coordinator.resumeDemonstrationMode() },
            onStopAndReview = { coordinator.stopDemonstrationAndAnalyze() },
            onCancel = { coordinator.cancelDemonstration() },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )

        if (selectedSubTab == 0) {
            val filteredSkills = remember(skills, searchQuery) {
                val q = searchQuery.trim().lowercase()
                if (q.isEmpty()) skills else skills.filter {
                    it.name.lowercase().contains(q) ||
                        it.description.lowercase().contains(q) ||
                        it.triggerPhrasesCsv.lowercase().contains(q)
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    // Demonstration Mode Launch Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = NovaSurface,
                        border = BorderStroke(1.dp, NovaCyan.copy(alpha = 0.45f))
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Text(
                                text = "Demonstration Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "Perform any task manually across your apps while Nova captures the app identity, accessible element IDs, inputs, and screen states into a reusable Skill.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        if (!permissions.accessibilityEnabled) {
                                            onOpenSetupTab()
                                        } else {
                                            if (permissions.overlayGranted && !overlayRunning) {
                                                NovaOverlayService.start(context)
                                            }
                                            coordinator.startDemonstrationMode()
                                        }
                                    },
                                    enabled = demoState == DemonstrationRecordingState.IDLE,
                                    colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.FiberManualRecord,
                                        contentDescription = null,
                                        tint = Color(0xFF04101A),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (permissions.accessibilityEnabled) "Start Recording" else "Enable Accessibility",
                                        color = Color(0xFF04101A),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                OutlinedButton(
                                    onClick = { showCreateDialog = true }
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = NovaCyan)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("New Skill", color = NovaCyan)
                                }
                            }
                        }
                    }
                }

                if (skills.isNotEmpty()) {
                    item {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search saved skills...", color = NovaTextSecondary) },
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
                } else {
                    item {
                        Text(
                            text = "No skills saved yet. Record a task in Demonstration Mode or tap \"New Skill\" to build a reusable workflow.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaTextSecondary
                        )
                    }
                }

                items(filteredSkills, key = { it.id }) { skill ->
                    val def = remember(skill.workflowJson) {
                        WorkflowSerializer.decodeDefinition(skill.workflowJson)
                    }
                    SkillCard(
                        skill = skill,
                        definition = def,
                        onRun = { coordinator.runSkillById(skill.id) },
                        onEdit = { editingSkill = skill },
                        onRename = { renamingSkill = skill },
                        onDelete = { coordinator.deleteSkill(skill.id) }
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (logs.isNotEmpty()) {
                    item {
                        OutlinedButton(
                            onClick = { coordinator.clearSkillLogs() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = NovaTextSecondary)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Clear Execution Logs", color = NovaTextPrimary)
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "No skill execution logs yet. Run any saved skill to inspect step-by-step timings, recoveries, and outcomes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaTextSecondary
                        )
                    }
                }

                items(logs, key = { it.id }) { log ->
                    val stepEntries = remember(log.stepLogsJson) {
                        WorkflowSerializer.decodeStepLogs(log.stepLogsJson)
                    }
                    val statusColor = when (log.status) {
                        WorkflowExecutionState.COMPLETED.name -> NovaEmerald
                        WorkflowExecutionState.FAILED.name -> NovaCoral
                        WorkflowExecutionState.STOPPED.name -> NovaAmber
                        else -> NovaIndigo
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = NovaSurface,
                        border = BorderStroke(1.dp, NovaSurfaceBorder)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = log.skillName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NovaTextPrimary
                                )
                                Text(
                                    text = log.status,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = statusColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "${log.stepsCompleted}/${log.totalSteps} steps • ${dateFormatter.format(Date(log.startedAt))}",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                            Text(
                                text = log.summaryMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                            if (stepEntries.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    stepEntries.forEach { entry ->
                                        Text(
                                            text = "${entry.stepIndex}. [${entry.status}] ${entry.actionLabel} (${entry.durationMs}ms)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = NovaTextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Demonstration Review & Save Dialog (Fully Editable)
    if (demoState == DemonstrationRecordingState.REVIEWING) {
        DemonstrationReviewDialog(
            capturedSteps = capturedSteps,
            isAnalyzing = isAnalyzingDemo,
            synthesizedDraft = synthesizedDraft,
            onSave = { name, desc, def ->
                coordinator.saveReviewedDemonstrationSkill(name, desc, def)
            },
            onDiscard = { coordinator.cancelDemonstration() }
        )
    }

    // Rename Dialog
    renamingSkill?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renamingSkill = null },
            containerColor = NovaSurface,
            title = { Text("Rename Skill", color = NovaTextPrimary) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Skill Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = NovaTextPrimary,
                        unfocusedTextColor = NovaTextPrimary,
                        focusedBorderColor = NovaCyan,
                        unfocusedBorderColor = NovaSurfaceBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        coordinator.renameSkill(target.id, newName)
                        renamingSkill = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
                ) {
                    Text("Save", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { renamingSkill = null }) {
                    Text("Cancel", color = NovaTextPrimary)
                }
            }
        )
    }

    // Create / Edit Workflow Dialog
    if (showCreateDialog || editingSkill != null) {
        val current = editingSkill
        val initialDef = remember(current) {
            current?.let { WorkflowSerializer.decodeDefinition(it.workflowJson) } ?: WorkflowDefinition()
        }
        WorkflowEditorDialog(
            existingSkill = current,
            initialDefinition = initialDef,
            onDismiss = {
                showCreateDialog = false
                editingSkill = null
            },
            onSave = { name, desc, triggersCsv, def ->
                coordinator.saveSkill(
                    existingId = current?.id,
                    name = name,
                    description = desc,
                    triggerPhrasesCsv = triggersCsv,
                    definition = def
                ) {
                    showCreateDialog = false
                    editingSkill = null
                }
            }
        )
    }
}

@Composable
private fun SkillCard(
    skill: SkillEntity,
    definition: WorkflowDefinition,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = NovaSurface,
        border = BorderStroke(1.dp, NovaSurfaceBorder)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = skill.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = NovaTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${definition.steps.size} steps • ${definition.parameters.size} param(s) • Runs: ${skill.runCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaCyan
                    )
                }
                Button(
                    onClick = onRun,
                    colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Run skill",
                        tint = Color(0xFF04101A),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Run", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                }
            }

            if (skill.description.isNotBlank()) {
                Text(
                    text = skill.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NovaTextSecondary
                )
            }

            if (skill.triggerPhrasesCsv.isNotBlank()) {
                Text(
                    text = "Say: \"${skill.triggerPhrasesCsv.split(',').firstOrNull()?.trim().orEmpty()}\"",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaIndigo
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = NovaTextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Edit Workflow", color = NovaTextPrimary)
                }
                IconButton(onClick = onRename) {
                    Icon(Icons.Default.DriveFileRenameOutline, contentDescription = "Rename skill", tint = NovaTextSecondary)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete skill", tint = NovaCoral)
                }
            }
        }
    }
}

@Composable
private fun DemonstrationReviewDialog(
    capturedSteps: List<com.nova.assistant.domain.DemonstratedInteraction>,
    isAnalyzing: Boolean,
    synthesizedDraft: Pair<String, WorkflowDefinition>?,
    onSave: (String, String, WorkflowDefinition) -> Unit,
    onDiscard: () -> Unit
) {
    val fallback = remember(capturedSteps) {
        WorkflowSerializer.buildFallbackWorkflowFromDemonstration(capturedSteps)
    }

    var hasUserEdited by remember { mutableStateOf(false) }
    var skillName by remember { mutableStateOf(fallback.first) }
    var purpose by remember { mutableStateOf(fallback.second.purpose) }
    var triggersCsv by remember { mutableStateOf(fallback.second.triggerPhrases.joinToString(", ")) }
    var requiresConfirm by remember { mutableStateOf(fallback.second.requiresConfirmation) }
    val parameters = remember {
        mutableStateListOf<WorkflowParameter>().apply { addAll(fallback.second.parameters) }
    }
    val steps = remember {
        mutableStateListOf<WorkflowStep>().apply { addAll(fallback.second.steps) }
    }

    LaunchedEffect(synthesizedDraft) {
        val draft = synthesizedDraft ?: return@LaunchedEffect
        if (!hasUserEdited && draft.second.steps.isNotEmpty()) {
            skillName = draft.first
            purpose = draft.second.purpose
            triggersCsv = draft.second.triggerPhrases.joinToString(", ")
            requiresConfirm = draft.second.requiresConfirmation
            parameters.clear()
            parameters.addAll(draft.second.parameters)
            steps.clear()
            steps.addAll(draft.second.steps)
        }
    }

    var editingStepIndex by remember { mutableStateOf<Int?>(null) }
    var showAddStepDialog by remember { mutableStateOf(false) }
    var editingParamIndex by remember { mutableStateOf<Int?>(null) }
    var showAddParamDialog by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = NovaTextPrimary,
        unfocusedTextColor = NovaTextPrimary,
        focusedBorderColor = NovaCyan,
        unfocusedBorderColor = NovaSurfaceBorder
    )

    AlertDialog(
        onDismissRequest = onDiscard,
        containerColor = NovaSurface,
        title = {
            Text(
                text = "Review & Edit Demonstration",
                color = NovaTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                if (isAnalyzing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = NovaCyan, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Nova is analyzing the task purpose and parameters...",
                            color = NovaCyan,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                OutlinedTextField(
                    value = skillName,
                    onValueChange = {
                        hasUserEdited = true
                        skillName = it
                    },
                    label = { Text("Skill Name") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = purpose,
                    onValueChange = {
                        hasUserEdited = true
                        purpose = it
                    },
                    label = { Text("Purpose") },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = triggersCsv,
                    onValueChange = {
                        hasUserEdited = true
                        triggersCsv = it
                    },
                    label = { Text("Trigger Phrases (comma-separated)") },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = requiresConfirm,
                        onCheckedChange = {
                            hasUserEdited = true
                            requiresConfirm = it
                        }
                    )
                    Text("Ask confirmation before running", style = MaterialTheme.typography.labelMedium, color = NovaTextPrimary)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Reusable Parameters (${parameters.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaEmerald,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(onClick = { showAddParamDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = NovaEmerald, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Param", color = NovaEmerald)
                    }
                }

                parameters.forEachIndexed { pIdx, param ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = NovaSurfaceElevated,
                        border = BorderStroke(1.dp, NovaSurfaceBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${param.label} ({{${param.key}}})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NovaTextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Default: \"${param.defaultValue}\"${if (param.required) " • Required" else ""}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NovaTextSecondary
                                )
                            }
                            IconButton(
                                onClick = { editingParamIndex = pIdx },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit parameter", tint = NovaCyan, modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = {
                                    hasUserEdited = true
                                    parameters.removeAt(pIdx)
                                },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete parameter", tint = NovaCoral, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Workflow Steps (${steps.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(onClick = { showAddStepDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = NovaCyan, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Step", color = NovaCyan)
                    }
                }

                if (steps.isEmpty()) {
                    Text(
                        text = "No steps remaining. Tap \"Add Step\" above or ensure Nova Accessibility Service is enabled during recording.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaAmber
                    )
                } else {
                    steps.forEachIndexed { idx, step ->
                        EditableWorkflowStepRow(
                            index = idx,
                            totalCount = steps.size,
                            step = step,
                            onMoveUp = {
                                if (idx > 0) {
                                    hasUserEdited = true
                                    val moved = steps.removeAt(idx)
                                    steps.add(idx - 1, moved)
                                }
                            },
                            onMoveDown = {
                                if (idx < steps.lastIndex) {
                                    hasUserEdited = true
                                    val moved = steps.removeAt(idx)
                                    steps.add(idx + 1, moved)
                                }
                            },
                            onEdit = { editingStepIndex = idx },
                            onDelete = {
                                hasUserEdited = true
                                steps.removeAt(idx)
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val editedDefinition = WorkflowDefinition(
                        purpose = purpose.trim(),
                        triggerPhrases = triggersCsv
                            .split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() },
                        parameters = parameters.toList(),
                        steps = steps.toList(),
                        requiresConfirmation = requiresConfirm
                    )
                    onSave(skillName, purpose, editedDefinition)
                },
                enabled = skillName.isNotBlank() && steps.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Save Skill", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDiscard) {
                Text("Discard", color = NovaCoral)
            }
        }
    )

    editingStepIndex?.let { idx ->
        if (idx in steps.indices) {
            WorkflowStepEditorModal(
                stepNumber = idx + 1,
                initialStep = steps[idx],
                onDismiss = { editingStepIndex = null },
                onSave = { updated ->
                    hasUserEdited = true
                    steps[idx] = updated
                    syncParameterIfPresent(updated, parameters)
                    editingStepIndex = null
                }
            )
        }
    }

    if (showAddStepDialog) {
        WorkflowStepEditorModal(
            stepNumber = null,
            initialStep = null,
            onDismiss = { showAddStepDialog = false },
            onSave = { added ->
                hasUserEdited = true
                steps.add(added)
                syncParameterIfPresent(added, parameters)
                showAddStepDialog = false
            }
        )
    }

    editingParamIndex?.let { pIdx ->
        if (pIdx in parameters.indices) {
            WorkflowParameterEditorModal(
                initialParam = parameters[pIdx],
                onDismiss = { editingParamIndex = null },
                onSave = { updated ->
                    hasUserEdited = true
                    parameters[pIdx] = updated
                    editingParamIndex = null
                }
            )
        }
    }

    if (showAddParamDialog) {
        WorkflowParameterEditorModal(
            initialParam = null,
            onDismiss = { showAddParamDialog = false },
            onSave = { added ->
                hasUserEdited = true
                if (parameters.none { it.key == added.key }) {
                    parameters.add(added)
                }
                showAddParamDialog = false
            }
        )
    }
}

@Composable
private fun WorkflowEditorDialog(
    existingSkill: SkillEntity?,
    initialDefinition: WorkflowDefinition,
    onDismiss: () -> Unit,
    onSave: (name: String, description: String, triggersCsv: String, definition: WorkflowDefinition) -> Unit
) {
    var name by remember { mutableStateOf(existingSkill?.name ?: "") }
    var description by remember { mutableStateOf(existingSkill?.description ?: initialDefinition.purpose) }
    var triggersCsv by remember {
        mutableStateOf(
            existingSkill?.triggerPhrasesCsv ?: initialDefinition.triggerPhrases.joinToString(", ")
        )
    }
    var requiresConfirmation by remember { mutableStateOf(initialDefinition.requiresConfirmation) }

    val params = remember {
        mutableStateListOf<WorkflowParameter>().apply { addAll(initialDefinition.parameters) }
    }
    val steps = remember {
        mutableStateListOf<WorkflowStep>().apply { addAll(initialDefinition.steps) }
    }

    var editingStepIndex by remember { mutableStateOf<Int?>(null) }
    var showAddStepDialog by remember { mutableStateOf(false) }
    var editingParamIndex by remember { mutableStateOf<Int?>(null) }
    var showAddParamDialog by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = NovaTextPrimary,
        unfocusedTextColor = NovaTextPrimary,
        focusedBorderColor = NovaCyan,
        unfocusedBorderColor = NovaSurfaceBorder
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NovaSurface,
        title = {
            Text(
                text = if (existingSkill == null) "Create Skill Workflow" else "Edit \"${existingSkill.name}\"",
                color = NovaTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Skill Name") },
                    placeholder = { Text("e.g. Daily Data Entry") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Purpose / Description") },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = triggersCsv,
                    onValueChange = { triggersCsv = it },
                    label = { Text("Trigger Phrases (comma-separated)") },
                    placeholder = { Text("daily data entry, run data entry") },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = requiresConfirmation,
                        onCheckedChange = { requiresConfirmation = it }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Require confirmation before running", style = MaterialTheme.typography.labelMedium, color = NovaTextPrimary)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Parameters (${params.size})", style = MaterialTheme.typography.labelMedium, color = NovaEmerald, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = { showAddParamDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = NovaEmerald, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Param", color = NovaEmerald)
                    }
                }

                params.forEachIndexed { pIdx, param ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = NovaSurfaceElevated,
                        border = BorderStroke(1.dp, NovaSurfaceBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${param.label} ({{${param.key}}})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NovaTextPrimary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Default: \"${param.defaultValue}\"",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NovaTextSecondary
                                )
                            }
                            IconButton(
                                onClick = { editingParamIndex = pIdx },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit parameter", tint = NovaCyan, modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = { params.removeAt(pIdx) },
                                modifier = Modifier.size(26.dp)
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete parameter", tint = NovaCoral, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Workflow Steps (${steps.size})", style = MaterialTheme.typography.titleMedium, color = NovaCyan)
                    OutlinedButton(onClick = { showAddStepDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = NovaCyan, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Step", color = NovaCyan)
                    }
                }

                steps.forEachIndexed { idx, step ->
                    EditableWorkflowStepRow(
                        index = idx,
                        totalCount = steps.size,
                        step = step,
                        onMoveUp = {
                            if (idx > 0) {
                                val moved = steps.removeAt(idx)
                                steps.add(idx - 1, moved)
                            }
                        },
                        onMoveDown = {
                            if (idx < steps.lastIndex) {
                                val moved = steps.removeAt(idx)
                                steps.add(idx + 1, moved)
                            }
                        },
                        onEdit = { editingStepIndex = idx },
                        onDelete = { steps.removeAt(idx) }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val def = WorkflowDefinition(
                        purpose = description.trim(),
                        triggerPhrases = triggersCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() },
                        parameters = params.toList(),
                        steps = steps.toList(),
                        requiresConfirmation = requiresConfirmation
                    )
                    onSave(name, description, triggersCsv, def)
                },
                enabled = name.isNotBlank() && steps.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Save Skill", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel", color = NovaTextPrimary)
            }
        }
    )

    editingStepIndex?.let { idx ->
        if (idx in steps.indices) {
            WorkflowStepEditorModal(
                stepNumber = idx + 1,
                initialStep = steps[idx],
                onDismiss = { editingStepIndex = null },
                onSave = { updated ->
                    steps[idx] = updated
                    syncParameterIfPresent(updated, params)
                    editingStepIndex = null
                }
            )
        }
    }

    if (showAddStepDialog) {
        WorkflowStepEditorModal(
            stepNumber = null,
            initialStep = null,
            onDismiss = { showAddStepDialog = false },
            onSave = { added ->
                steps.add(added)
                syncParameterIfPresent(added, params)
                showAddStepDialog = false
            }
        )
    }

    editingParamIndex?.let { pIdx ->
        if (pIdx in params.indices) {
            WorkflowParameterEditorModal(
                initialParam = params[pIdx],
                onDismiss = { editingParamIndex = null },
                onSave = { updated ->
                    params[pIdx] = updated
                    editingParamIndex = null
                }
            )
        }
    }

    if (showAddParamDialog) {
        WorkflowParameterEditorModal(
            initialParam = null,
            onDismiss = { showAddParamDialog = false },
            onSave = { added ->
                if (params.none { it.key == added.key }) {
                    params.add(added)
                }
                showAddParamDialog = false
            }
        )
    }
}

private fun syncParameterIfPresent(
    step: WorkflowStep,
    parameters: androidx.compose.runtime.snapshots.SnapshotStateList<WorkflowParameter>
) {
    val cleanKey = step.parameterKey?.trim().orEmpty()
    if (cleanKey.isNotEmpty() && parameters.none { it.key == cleanKey }) {
        parameters.add(
            WorkflowParameter(
                key = cleanKey,
                label = cleanKey.replace('_', ' ').replaceFirstChar { it.uppercase() },
                defaultValue = step.inputText?.removeSurrounding("{{", "}}")?.takeIf { it != cleanKey }.orEmpty(),
                required = true
            )
        )
    }
}
