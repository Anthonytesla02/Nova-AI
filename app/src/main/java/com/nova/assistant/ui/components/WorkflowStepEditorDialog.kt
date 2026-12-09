package com.nova.assistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.ConditionType
import com.nova.assistant.domain.ScrollDirection
import com.nova.assistant.domain.StepCondition
import com.nova.assistant.domain.WorkflowParameter
import com.nova.assistant.domain.WorkflowStep
import com.nova.assistant.ui.theme.NovaAmber
import com.nova.assistant.ui.theme.NovaCoral
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaSurface
import com.nova.assistant.ui.theme.NovaSurfaceBorder
import com.nova.assistant.ui.theme.NovaSurfaceElevated
import com.nova.assistant.ui.theme.NovaTextPrimary
import com.nova.assistant.ui.theme.NovaTextSecondary
import java.util.UUID

@Composable
fun EditableWorkflowStepRow(
    index: Int,
    totalCount: Int,
    step: WorkflowStep,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = NovaSurfaceElevated,
        border = BorderStroke(1.dp, NovaSurfaceBorder),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${index + 1}. ${step.action.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Move step up",
                        tint = if (index > 0) NovaTextSecondary else NovaSurfaceBorder,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = index < totalCount - 1,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Move step down",
                        tint = if (index < totalCount - 1) NovaTextSecondary else NovaSurfaceBorder,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit step",
                        tint = NovaCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete step",
                        tint = NovaCoral,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            val meta = listOfNotNull(
                step.appName?.takeIf { it.isNotBlank() },
                step.targetViewId?.takeIf { it.isNotBlank() }?.let { "#$it" },
                step.targetText?.takeIf { it.isNotBlank() }?.let { "\"$it\"" },
                step.targetDescription?.takeIf { it.isNotBlank() && it != step.targetText }?.let { "desc:$it" },
                step.inputText?.takeIf { it.isNotBlank() }?.let { "input:\"$it\"" },
                step.direction?.let { "dir:${it.name}" },
                if (step.condition.type != ConditionType.ALWAYS) "if:${step.condition.type.name}" else null
            ).joinToString(" | ")

            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelMedium,
                    color = NovaTextSecondary
                )
            }

            if (!step.parameterKey.isNullOrBlank() || step.requiresConfirmation) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    step.parameterKey?.takeIf { it.isNotBlank() }?.let { key ->
                        Text(
                            text = "param:{{$key}}",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaEmerald
                        )
                    }
                    if (step.requiresConfirmation) {
                        Text(
                            text = "Confirm required",
                            style = MaterialTheme.typography.labelMedium,
                            color = NovaAmber
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkflowStepEditorModal(
    stepNumber: Int?,
    initialStep: WorkflowStep?,
    onDismiss: () -> Unit,
    onSave: (WorkflowStep) -> Unit
) {
    var action by remember(initialStep) {
        mutableStateOf(initialStep?.action ?: AutomationActionType.FIND_AND_CLICK)
    }
    var appName by remember(initialStep) { mutableStateOf(initialStep?.appName.orEmpty()) }
    var packageName by remember(initialStep) { mutableStateOf(initialStep?.packageName.orEmpty()) }
    var targetText by remember(initialStep) { mutableStateOf(initialStep?.targetText.orEmpty()) }
    var targetDescription by remember(initialStep) { mutableStateOf(initialStep?.targetDescription.orEmpty()) }
    var targetViewId by remember(initialStep) { mutableStateOf(initialStep?.targetViewId.orEmpty()) }
    var inputText by remember(initialStep) { mutableStateOf(initialStep?.inputText.orEmpty()) }
    var parameterKey by remember(initialStep) { mutableStateOf(initialStep?.parameterKey.orEmpty()) }
    var direction by remember(initialStep) { mutableStateOf(initialStep?.direction ?: ScrollDirection.DOWN) }
    var delayMsText by remember(initialStep) { mutableStateOf((initialStep?.delayMs ?: 700L).toString()) }
    var conditionType by remember(initialStep) {
        mutableStateOf(initialStep?.condition?.type ?: ConditionType.ALWAYS)
    }
    var conditionTargetText by remember(initialStep) {
        mutableStateOf(initialStep?.condition?.targetText.orEmpty())
    }
    var conditionPackageName by remember(initialStep) {
        mutableStateOf(initialStep?.condition?.packageName.orEmpty())
    }
    var allowScrollRecovery by remember(initialStep) {
        mutableStateOf(initialStep?.allowScrollRecovery ?: true)
    }
    var requiresConfirmation by remember(initialStep) {
        mutableStateOf(initialStep?.requiresConfirmation ?: false)
    }

    var actionMenuOpen by remember { mutableStateOf(false) }
    var directionMenuOpen by remember { mutableStateOf(false) }
    var conditionMenuOpen by remember { mutableStateOf(false) }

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
                text = if (stepNumber != null) "Edit Step $stepNumber" else "Add Workflow Step",
                color = NovaTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                ExposedDropdownMenuBox(
                    expanded = actionMenuOpen,
                    onExpandedChange = { actionMenuOpen = !actionMenuOpen }
                ) {
                    OutlinedTextField(
                        value = action.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Action") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = actionMenuOpen) },
                        colors = fieldColors,
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = actionMenuOpen,
                        onDismissRequest = { actionMenuOpen = false }
                    ) {
                        AutomationActionType.entries.forEach { entry ->
                            DropdownMenuItem(
                                text = { Text(entry.name) },
                                onClick = {
                                    action = entry
                                    actionMenuOpen = false
                                }
                            )
                        }
                    }
                }

                if (action == AutomationActionType.OPEN_APP) {
                    OutlinedTextField(
                        value = appName,
                        onValueChange = { appName = it },
                        label = { Text("App Name (e.g. WhatsApp, Chrome)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = packageName,
                        onValueChange = { packageName = it },
                        label = { Text("Package Name (optional)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (action == AutomationActionType.FIND_AND_CLICK || action == AutomationActionType.FIND_AND_INPUT) {
                    OutlinedTextField(
                        value = targetText,
                        onValueChange = { targetText = it },
                        label = { Text("Target Text / Hint") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = targetDescription,
                        onValueChange = { targetDescription = it },
                        label = { Text("Accessibility Description (optional)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = targetViewId,
                        onValueChange = { targetViewId = it },
                        label = { Text("View ID (optional, without #)") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (action == AutomationActionType.FIND_AND_INPUT) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        label = { Text("Input Value (or {{param_key}})") },
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = parameterKey,
                        onValueChange = { parameterKey = it },
                        label = { Text("Reusable Parameter Key (optional)") },
                        placeholder = { Text("e.g. search_query") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (action == AutomationActionType.SCROLL || action == AutomationActionType.SWIPE) {
                    ExposedDropdownMenuBox(
                        expanded = directionMenuOpen,
                        onExpandedChange = { directionMenuOpen = !directionMenuOpen }
                    ) {
                        OutlinedTextField(
                            value = direction.name,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Direction") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = directionMenuOpen) },
                            colors = fieldColors,
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = directionMenuOpen,
                            onDismissRequest = { directionMenuOpen = false }
                        ) {
                            ScrollDirection.entries.forEach { dir ->
                                DropdownMenuItem(
                                    text = { Text(dir.name) },
                                    onClick = {
                                        direction = dir
                                        directionMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = conditionMenuOpen,
                    onExpandedChange = { conditionMenuOpen = !conditionMenuOpen }
                ) {
                    OutlinedTextField(
                        value = conditionType.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Condition") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = conditionMenuOpen) },
                        colors = fieldColors,
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = conditionMenuOpen,
                        onDismissRequest = { conditionMenuOpen = false }
                    ) {
                        ConditionType.entries.forEach { cond ->
                            DropdownMenuItem(
                                text = { Text(cond.name) },
                                onClick = {
                                    conditionType = cond
                                    conditionMenuOpen = false
                                }
                            )
                        }
                    }
                }

                if (conditionType == ConditionType.IF_ELEMENT_EXISTS ||
                    conditionType == ConditionType.IF_ELEMENT_NOT_EXISTS ||
                    conditionType == ConditionType.IF_ON_SCREEN_TEXT
                ) {
                    OutlinedTextField(
                        value = conditionTargetText,
                        onValueChange = { conditionTargetText = it },
                        label = { Text("Condition Target Text") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (conditionType == ConditionType.IF_PACKAGE_IS) {
                    OutlinedTextField(
                        value = conditionPackageName,
                        onValueChange = { conditionPackageName = it },
                        label = { Text("Expected Package Name") },
                        singleLine = true,
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = delayMsText,
                    onValueChange = { raw -> delayMsText = raw.filter { it.isDigit() } },
                    label = { Text("Wait After Step (ms)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = allowScrollRecovery, onCheckedChange = { allowScrollRecovery = it })
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Auto-scroll if element missing", style = MaterialTheme.typography.labelMedium, color = NovaTextPrimary)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = requiresConfirmation, onCheckedChange = { requiresConfirmation = it })
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Ask confirmation before step", style = MaterialTheme.typography.labelMedium, color = NovaTextPrimary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanParam = parameterKey.trim()
                        .lowercase()
                        .replace(Regex("[^a-z0-9_]+"), "_")
                        .trim('_')
                    val cleanInput = inputText.trim()
                    val resolvedInput = if (cleanParam.isNotEmpty() && cleanInput.isEmpty()) {
                        "{{$cleanParam}}"
                    } else {
                        cleanInput.ifEmpty { null }
                    }
                    val updatedStep = WorkflowStep(
                        id = initialStep?.id ?: UUID.randomUUID().toString(),
                        action = action,
                        appName = appName.trim().ifEmpty { null },
                        packageName = packageName.trim().ifEmpty { null },
                        targetText = targetText.trim().ifEmpty { null },
                        targetDescription = targetDescription.trim().ifEmpty { null },
                        targetViewId = targetViewId.trim().ifEmpty { null },
                        targetClassName = initialStep?.targetClassName,
                        boundsHint = initialStep?.boundsHint,
                        inputText = resolvedInput,
                        parameterKey = cleanParam.ifEmpty { null },
                        direction = if (action == AutomationActionType.SCROLL || action == AutomationActionType.SWIPE) {
                            direction
                        } else {
                            null
                        },
                        delayMs = delayMsText.toLongOrNull()?.coerceIn(150L, 10000L) ?: 700L,
                        condition = StepCondition(
                            type = conditionType,
                            targetText = conditionTargetText.trim().ifEmpty { targetText.trim().ifEmpty { null } },
                            targetViewId = targetViewId.trim().ifEmpty { null },
                            packageName = conditionPackageName.trim().ifEmpty { null }
                        ),
                        screenStateHint = initialStep?.screenStateHint,
                        retryCount = initialStep?.retryCount ?: 2,
                        allowScrollRecovery = allowScrollRecovery,
                        requiresConfirmation = requiresConfirmation
                    )
                    onSave(updatedStep)
                },
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Apply Step", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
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
fun WorkflowParameterEditorModal(
    initialParam: WorkflowParameter?,
    onDismiss: () -> Unit,
    onSave: (WorkflowParameter) -> Unit
) {
    var key by remember(initialParam) { mutableStateOf(initialParam?.key.orEmpty()) }
    var label by remember(initialParam) { mutableStateOf(initialParam?.label.orEmpty()) }
    var defaultValue by remember(initialParam) { mutableStateOf(initialParam?.defaultValue.orEmpty()) }
    var required by remember(initialParam) { mutableStateOf(initialParam?.required ?: true) }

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
                text = if (initialParam == null) "Add Workflow Parameter" else "Edit Parameter",
                color = NovaTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("Parameter Key (e.g. contact_name)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Prompt Label (e.g. Contact Name)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = defaultValue,
                    onValueChange = { defaultValue = it },
                    label = { Text("Default Value") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = required, onCheckedChange = { required = it })
                    Text("Required when running workflow", style = MaterialTheme.typography.labelMedium, color = NovaTextPrimary)
                }
            }
        },
        confirmButton = {
            val cleanKey = key.trim().lowercase().replace(Regex("[^a-z0-9_]+"), "_").trim('_')
            Button(
                onClick = {
                    val cleanLabel = label.trim().ifEmpty {
                        cleanKey.replace('_', ' ').replaceFirstChar { it.uppercase() }
                    }
                    onSave(
                        WorkflowParameter(
                            key = cleanKey,
                            label = cleanLabel,
                            defaultValue = defaultValue.trim(),
                            required = required
                        )
                    )
                },
                enabled = cleanKey.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Save Parameter", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel", color = NovaTextPrimary)
            }
        }
    )
}
