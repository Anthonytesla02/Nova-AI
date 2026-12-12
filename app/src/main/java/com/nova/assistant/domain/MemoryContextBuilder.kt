package com.nova.assistant.domain

import com.nova.assistant.data.local.MemoryEntity
import com.nova.assistant.data.local.NoteTaskEntity
import com.nova.assistant.data.local.SkillEntity
import com.nova.assistant.data.local.TaskHistoryEntity
import kotlinx.serialization.json.Json

object MemoryContextBuilder {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val memoryTagRegex = Regex(
        pattern = "<nova_memory>\\s*([\\s\\S]*?)\\s*</nova_memory>",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    fun extractMemorySignals(rawModelOutput: String): Pair<String, List<MemorySignal>> {
        val matches = memoryTagRegex.findAll(rawModelOutput).toList()
        if (matches.isEmpty()) {
            return rawModelOutput to emptyList()
        }

        val extracted = mutableListOf<MemorySignal>()
        for (match in matches) {
            val payload = match.groupValues.getOrNull(1)
                ?.trim()
                ?.removePrefix("```json")
                ?.removePrefix("```")
                ?.removeSuffix("```")
                ?.trim()
                .orEmpty()
            if (payload.isEmpty()) continue

            val asList = runCatching { json.decodeFromString<List<MemorySignal>>(payload) }.getOrNull()
            if (asList != null) {
                extracted += asList.filter { it.title.isNotBlank() && it.content.isNotBlank() }
            } else {
                val single = runCatching { json.decodeFromString<MemorySignal>(payload) }.getOrNull()
                if (single != null && single.title.isNotBlank() && single.content.isNotBlank()) {
                    extracted += single
                }
            }
        }

        val stripped = rawModelOutput.replace(memoryTagRegex, "").trim()
        return stripped to extracted
    }

    fun formatMemoryPromptContext(
        memories: List<MemoryEntity>,
        skills: List<SkillEntity>,
        recentTasks: List<TaskHistoryEntity>,
        maxPerCategory: Int = 5,
        notesTasks: List<NoteTaskEntity> = emptyList()
    ): String {
        val sections = mutableListOf<String>()

        val activeTasks = NotesTasksHelper.activeTasksOrdered(notesTasks)
        val savedNotes = NotesTasksHelper.allNotesOrdered(notesTasks)
        if (activeTasks.isNotEmpty() || savedNotes.isNotEmpty()) {
            val lines = mutableListOf<String>()
            activeTasks.take(12).forEachIndexed { idx, task ->
                val duePart = task.dueHint?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                lines += "- Task #${idx + 1}: ${task.title}$duePart"
            }
            savedNotes.take(5).forEach { note ->
                val snippet = note.content.take(90)
                if (snippet.isNotBlank() && !snippet.equals(note.title, ignoreCase = true)) {
                    lines += "- Note \"${note.title}\": $snippet"
                } else {
                    lines += "- Note: ${note.title}"
                }
            }
            sections += "[Active Tasks & Notes]\n${lines.joinToString("\n")}"
        }

        val byCategory = memories.groupBy { MemoryCategory.fromRaw(it.category) }

        val orderedCategories = listOf(
            MemoryCategory.USER_PREFERENCE,
            MemoryCategory.PERSONAL_CONTEXT,
            MemoryCategory.FREQUENT_APP,
            MemoryCategory.CONVERSATION_CONTEXT,
            MemoryCategory.PREVIOUS_TASK,
            MemoryCategory.SAVED_WORKFLOW
        )

        for (category in orderedCategories) {
            val entries = byCategory[category]
                .orEmpty()
                .sortedWith(compareByDescending<MemoryEntity> { it.importance }.thenByDescending { it.updatedAt })
                .take(maxPerCategory)

            val lines = mutableListOf<String>()
            entries.forEach { item ->
                lines += "- ${item.title}: ${item.content}"
            }

            if (category == MemoryCategory.SAVED_WORKFLOW) {
                val existingTitles = entries.map { it.title.lowercase() }.toSet()
                skills
                    .filter { it.name.lowercase() !in existingTitles }
                    .take(maxPerCategory)
                    .forEach { skill ->
                        val def = WorkflowSerializer.decodeDefinition(skill.workflowJson)
                        val paramList = if (def.parameters.isEmpty()) {
                            ""
                        } else {
                            " [params: ${def.parameters.joinToString(", ") { it.key }}]"
                        }
                        lines += "- Skill \"${skill.name}\"$paramList: ${skill.description.ifBlank { def.purpose }}"
                    }
            }

            if (category == MemoryCategory.PREVIOUS_TASK && lines.isEmpty()) {
                recentTasks
                    .filter { it.status == TaskExecutionStatus.COMPLETED.name }
                    .take(3)
                    .forEach { task ->
                        lines += "- ${task.planSummary} (\"${task.instruction.take(60)}\")"
                    }
            }

            if (lines.isNotEmpty()) {
                sections += "[${category.displayName}]\n${lines.joinToString("\n")}"
            }
        }

        return sections.joinToString("\n\n")
    }
}
