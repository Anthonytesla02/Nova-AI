package com.nova.assistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nova.assistant.NovaCoordinator
import com.nova.assistant.domain.TaskExecutionStatus
import com.nova.assistant.ui.theme.NovaAmber
import com.nova.assistant.ui.theme.NovaCoral
import com.nova.assistant.ui.theme.NovaCyan
import com.nova.assistant.ui.theme.NovaEmerald
import com.nova.assistant.ui.theme.NovaIndigo
import com.nova.assistant.ui.theme.NovaSurface
import com.nova.assistant.ui.theme.NovaSurfaceBorder
import com.nova.assistant.ui.theme.NovaTextPrimary
import com.nova.assistant.ui.theme.NovaTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    coordinator: NovaCoordinator,
    onOpenAssistantTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val conversations by coordinator.conversations.collectAsState()
    val activeId by coordinator.activeConversationId.collectAsState()
    val tasks by coordinator.taskHistory.collectAsState()
    var selectedSubTab by remember { mutableIntStateOf(0) }
    val formatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = selectedSubTab,
            containerColor = NovaSurface,
            contentColor = NovaCyan
        ) {
            Tab(
                selected = selectedSubTab == 0,
                onClick = { selectedSubTab = 0 },
                text = { Text("Conversations (${conversations.size})") }
            )
            Tab(
                selected = selectedSubTab == 1,
                onClick = { selectedSubTab = 1 },
                text = { Text("Task Log (${tasks.size})") }
            )
        }

        if (selectedSubTab == 0) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item {
                    Button(
                        onClick = {
                            coordinator.startNewConversation()
                            onOpenAssistantTab()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NovaCyan),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color(0xFF04101A))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start New Conversation", color = Color(0xFF04101A), fontWeight = FontWeight.SemiBold)
                    }
                }

                items(conversations, key = { it.id }) { conv ->
                    val isActive = conv.id == activeId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = NovaSurface,
                        border = BorderStroke(
                            1.dp,
                            if (isActive) NovaCyan else NovaSurfaceBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                coordinator.selectConversation(conv.id)
                                onOpenAssistantTab()
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = conv.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NovaTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Updated ${formatter.format(Date(conv.updatedAt))}" +
                                        if (isActive) " • Active" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isActive) NovaCyan else NovaTextSecondary
                                )
                            }
                            IconButton(onClick = { coordinator.deleteConversation(conv.id) }) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete conversation",
                                    tint = NovaTextSecondary
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (tasks.isNotEmpty()) {
                    item {
                        OutlinedButton(
                            onClick = { coordinator.clearTaskHistory() },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = NovaTextSecondary)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Clear Task Log", color = NovaTextPrimary)
                        }
                    }
                } else {
                    item {
                        Text(
                            text = "No device automation tasks recorded yet. Try asking Nova to open Chrome and search for Android updates.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NovaTextSecondary,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                }

                items(tasks, key = { it.id }) { task ->
                    val statusColor = when (task.status) {
                        TaskExecutionStatus.COMPLETED.name -> NovaEmerald
                        TaskExecutionStatus.FAILED.name -> NovaCoral
                        TaskExecutionStatus.PENDING_CONFIRMATION.name -> NovaAmber
                        TaskExecutionStatus.RUNNING.name -> NovaIndigo
                        else -> NovaTextSecondary
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = NovaSurface,
                        border = BorderStroke(1.dp, NovaSurfaceBorder)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = task.status.replace('_', ' '),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = statusColor,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${task.stepsExecuted}/${task.totalSteps} steps • ${formatter.format(Date(task.createdAt))}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NovaTextSecondary
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = task.planSummary,
                                style = MaterialTheme.typography.titleMedium,
                                color = NovaTextPrimary
                            )
                            Text(
                                text = "\"${task.instruction}\"",
                                style = MaterialTheme.typography.labelMedium,
                                color = NovaTextSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = task.feedbackMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaTextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
