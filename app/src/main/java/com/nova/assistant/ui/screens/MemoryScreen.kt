package com.nova.assistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.data.local.MemoryEntity
import com.nova.assistant.domain.MemoryCategory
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
import kotlin.math.roundToInt

@Composable
fun MemoryScreen(
    coordinator: NovaCoordinator,
    modifier: Modifier = Modifier
) {
    val memories by coordinator.memories.collectAsState()
    var selectedCategory by remember { mutableStateOf<MemoryCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var editingMemory by remember { mutableStateOf<MemoryEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val dateFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    val filteredMemories = remember(memories, selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase()
        memories.filter { item ->
            val catMatch = selectedCategory == null || MemoryCategory.fromRaw(item.category) == selectedCategory
            val qMatch = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.content.lowercase().contains(q) ||
                MemoryCategory.fromRaw(item.category).displayName.lowercase().contains(q)
            catMatch && qMatch
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NovaObsidian)
    ) {
        // Header Card
        Surface(
            color = NovaSurface,
            border = BorderStroke(1.dp, NovaSurfaceBorder)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Psychology,
                            contentDescription = null,
                            tint = NovaCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Contextual Memory",
                                style = MaterialTheme.typography.titleMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "${memories.size} remembered item(s) across conversations",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                        }
                    }

                    Button(
                        onClick = { showCreateDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF04101A), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                    }
                }

                // 6 Category Filter Strip
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${memories.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NovaCyan.copy(alpha = 0.2f),
                            selectedLabelColor = NovaCyan,
                            labelColor = NovaTextSecondary
                        )
                    )
                    MemoryCategory.entries.forEach { category ->
                        val count = memories.count { MemoryCategory.fromRaw(it.category) == category }
                        FilterChip(
                            selected = selectedCategory == category,
                            onClick = { selectedCategory = category },
                            label = { Text("${category.shortLabel} ($count)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NovaCyan.copy(alpha = 0.2f),
                                selectedLabelColor = NovaCyan,
                                labelColor = NovaTextSecondary
                            )
                        )
                    }
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            if (memories.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search stored memories...", color = NovaTextSecondary) },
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

            selectedCategory?.let { cat ->
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = NovaSurfaceElevated,
                        border = BorderStroke(1.dp, NovaSurfaceBorder)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cat.displayName, style = MaterialTheme.typography.labelMedium, color = NovaCyan, fontWeight = FontWeight.SemiBold)
                                Text(cat.description, style = MaterialTheme.typography.labelMedium, color = NovaTextSecondary)
                            }
                            if (filteredMemories.isNotEmpty()) {
                                IconButton(onClick = { coordinator.clearMemoryCategory(cat) }) {
                                    Icon(Icons.Default.DeleteSweep, contentDescription = "Clear category", tint = NovaCoral)
                                }
                            }
                        }
                    }
                }
            }

            if (filteredMemories.isEmpty()) {
                item {
                    Text(
                        text = if (memories.isEmpty()) {
                            "No contextual memories stored yet. Nova automatically learns your preferences, personal context, frequent apps, completed tasks, and saved workflows—or tap \"Add\" to create one."
                        } else {
                            "No memories match this category or search query."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = NovaTextSecondary,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            items(filteredMemories, key = { it.id }) { memory ->
                MemoryCard(
                    memory = memory,
                    formattedTime = dateFormatter.format(Date(memory.updatedAt)),
                    onEdit = { editingMemory = memory },
                    onDelete = { coordinator.deleteMemory(memory.id) }
                )
            }
        }
    }

    if (showCreateDialog || editingMemory != null) {
        val current = editingMemory
        MemoryEditorDialog(
            existing = current,
            defaultCategory = current?.let { MemoryCategory.fromRaw(it.category) }
                ?: selectedCategory
                ?: MemoryCategory.USER_PREFERENCE,
            onDismiss = {
                showCreateDialog = false
                editingMemory = null
            },
            onSave = { category, title, content, importance ->
                coordinator.addOrUpdateMemory(
                    existingId = current?.id,
                    category = category,
                    title = title,
                    content = content,
                    importance = importance,
                    source = current?.source ?: "USER"
                )
                showCreateDialog = false
                editingMemory = null
            }
        )
    }
}

@Composable
private fun MemoryCard(
    memory: MemoryEntity,
    formattedTime: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val category = MemoryCategory.fromRaw(memory.category)
    val badgeColor = when (category) {
        MemoryCategory.USER_PREFERENCE -> NovaCyan
        MemoryCategory.PERSONAL_CONTEXT -> NovaEmerald
        MemoryCategory.FREQUENT_APP -> NovaIndigo
        MemoryCategory.PREVIOUS_TASK -> NovaAmber
        MemoryCategory.SAVED_WORKFLOW -> NovaCyan
        MemoryCategory.CONVERSATION_CONTEXT -> NovaTextSecondary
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = category.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeColor,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = if (memory.source == "AUTO") "Auto" else "Manual",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaTextSecondary
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit memory", tint = NovaCyan, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete memory", tint = NovaCoral, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Text(
                text = memory.title,
                style = MaterialTheme.typography.titleMedium,
                color = NovaTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = memory.content,
                style = MaterialTheme.typography.bodyMedium,
                color = NovaTextSecondary
            )

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Priority ${memory.importance}/5 • Used ${memory.usageCount}x • $formattedTime",
                style = MaterialTheme.typography.labelMedium,
                color = NovaTextSecondary
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoryEditorDialog(
    existing: MemoryEntity?,
    defaultCategory: MemoryCategory,
    onDismiss: () -> Unit,
    onSave: (MemoryCategory, String, String, Int) -> Unit
) {
    var category by remember(existing, defaultCategory) { mutableStateOf(defaultCategory) }
    var categoryExpanded by remember { mutableStateOf(false) }
    var title by remember(existing) { mutableStateOf(existing?.title.orEmpty()) }
    var content by remember(existing) { mutableStateOf(existing?.content.orEmpty()) }
    var importance by remember(existing) { mutableIntStateOf(existing?.importance ?: 3) }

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
                text = if (existing == null) "Add Contextual Memory" else "Edit Memory",
                color = NovaTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = !categoryExpanded }
                ) {
                    OutlinedTextField(
                        value = category.displayName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        colors = fieldColors,
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        MemoryCategory.entries.forEach { entry ->
                            DropdownMenuItem(
                                text = { Text(entry.displayName) },
                                onClick = {
                                    category = entry
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title / Key") },
                    placeholder = { Text("e.g. Preferred email tone") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Details to Remember") },
                    placeholder = { Text("e.g. Keep work emails concise with bulleted action items") },
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                Column {
                    Text(
                        text = "Importance: $importance / 5",
                        style = MaterialTheme.typography.labelMedium,
                        color = NovaCyan
                    )
                    Slider(
                        value = importance.toFloat(),
                        onValueChange = { importance = it.roundToInt().coerceIn(1, 5) },
                        valueRange = 1f..5f,
                        steps = 3,
                        colors = SliderDefaults.colors(
                            thumbColor = NovaCyan,
                            activeTrackColor = NovaCyan
                        )
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(category, title.trim(), content.trim(), importance) },
                enabled = title.isNotBlank() && content.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = NovaCyan)
            ) {
                Text("Save Memory", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel", color = NovaTextPrimary)
            }
        }
    )
}
