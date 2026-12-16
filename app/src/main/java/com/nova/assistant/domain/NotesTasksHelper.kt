package com.nova.assistant.domain

import com.nova.assistant.data.local.NoteTaskEntity

enum class NoteTaskType {
    TASK,
    NOTE;

    companion object {
        fun fromRaw(raw: String?): NoteTaskType {
            return if (raw.equals("NOTE", ignoreCase = true)) NOTE else TASK
        }
    }
}

sealed class DirectNotesCommand {
    data class GetTaskByIndex(val oneBasedOrLast: Int) : DirectNotesCommand()
    data object ListActiveTasks : DirectNotesCommand()
    data object ListNotes : DirectNotesCommand()
    data class GetNote(val index: Int?, val query: String?) : DirectNotesCommand()
    data class AddTasks(val items: List<String>) : DirectNotesCommand()
    data class SaveNote(val title: String, val content: String) : DirectNotesCommand()
    data class UpdateNote(
        val index: Int?,
        val titleQuery: String?,
        val newTitle: String? = null,
        val newContent: String,
        val append: Boolean = false
    ) : DirectNotesCommand()
    data class DeleteNote(val index: Int?, val query: String?) : DirectNotesCommand()
    data class CompleteTask(val index: Int?, val query: String?) : DirectNotesCommand()
    data class DeleteTask(val index: Int?, val query: String?) : DirectNotesCommand()
    data class ShareToExternalApp(val appName: String?, val query: String?) : DirectNotesCommand()
}

object NotesTasksHelper {

    private val ordinalWords = mapOf(
        "first" to 1, "1st" to 1, "one" to 1,
        "second" to 2, "2nd" to 2, "two" to 2,
        "third" to 3, "3rd" to 3, "three" to 3,
        "fourth" to 4, "4th" to 4, "four" to 4,
        "fifth" to 5, "5th" to 5, "five" to 5,
        "sixth" to 6, "6th" to 6, "six" to 6,
        "seventh" to 7, "7th" to 7, "seven" to 7,
        "eighth" to 8, "8th" to 8, "eight" to 8,
        "ninth" to 9, "9th" to 9, "nine" to 9,
        "tenth" to 10, "10th" to 10, "ten" to 10,
        "last" to -1, "latest" to -1, "final" to -1, "recent" to -1
    )

    fun parseOrdinalIndex(raw: String?): Int? {
        val text = raw?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return null

        val numericHash = Regex("""#(\d+)\b""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (numericHash != null && numericHash > 0) return numericHash

        val numericOrd = Regex("""\b(\d+)(?:st|nd|rd|th)?\b""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (numericOrd != null && numericOrd > 0) return numericOrd

        for ((word, value) in ordinalWords) {
            if (Regex("""\b${Regex.escape(word)}\b""").containsMatchIn(text)) {
                return value
            }
        }
        return null
    }

    fun splitBatchItems(raw: String): List<String> {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return emptyList()

        // Preserve items split by newlines, semicolons, commas, or " and "
        val normalized = cleaned
            .replace("\r\n", "\n")
            .replace(Regex("""(?i)\s*,\s*and\s+"""), "\n")
            .replace(Regex("""(?i)\s+and\s+then\s+"""), "\n")
            .replace(Regex("""[;\n]+"""), "\n")
            .replace(",", "\n")
            .replace(Regex("""(?i)\s+and\s+(?=[a-z0-9])"""), "\n")

        return normalized
            .split('\n')
            .map { line ->
                line.trim()
                    .removePrefix("-")
                    .removePrefix("•")
                    .removePrefix("*")
                    .replace(Regex("""^\d+[.)]\s*"""), "")
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
    }

    fun resolveTaskByIndexOrQuery(
        entries: List<NoteTaskEntity>,
        index: Int?,
        query: String? = null
    ): NoteTaskEntity? {
        val ordered = activeTasksOrdered(entries)
        if (ordered.isEmpty()) return null

        if (index != null) {
            return when {
                index == -1 -> ordered.lastOrNull()
                index in 1..ordered.size -> ordered[index - 1]
                else -> null
            }
        }

        val cleanQuery = query?.trim()?.lowercase().orEmpty()
        if (cleanQuery.isEmpty()) return null

        return ordered.firstOrNull { it.title.lowercase() == cleanQuery }
            ?: ordered.firstOrNull { it.title.lowercase().contains(cleanQuery) || cleanQuery.contains(it.title.lowercase()) }
            ?: ordered.firstOrNull { it.content.lowercase().contains(cleanQuery) }
    }

    /**
     * Resolves an existing NOTE for in-place editing, appending, reading, or deleting.
     * Notes are ordered most-recently-updated first (`allNotesOrdered`), so index 1 or -1
     * ("latest"/"last"/"my note") cleanly resolves to the most recent note when no title is specified.
     */
    fun resolveNoteByIndexOrQuery(
        entries: List<NoteTaskEntity>,
        index: Int?,
        query: String? = null,
        fallbackToLatestIfAmbiguous: Boolean = false
    ): NoteTaskEntity? {
        val notes = allNotesOrdered(entries)
        if (notes.isEmpty()) return null

        if (index != null) {
            return when {
                index == -1 -> notes.firstOrNull()
                index in 1..notes.size -> notes[index - 1]
                else -> null
            }
        }

        val cleanQuery = cleanNoteReferenceQuery(query)
        if (cleanQuery.isEmpty()) {
            return if (fallbackToLatestIfAmbiguous) notes.firstOrNull() else null
        }

        // Exact title match -> substring title match -> token overlap -> content match
        val exact = notes.firstOrNull { it.title.trim().lowercase() == cleanQuery }
        if (exact != null) return exact

        val titleContains = notes.firstOrNull {
            val t = it.title.trim().lowercase()
            t.contains(cleanQuery) || (t.length >= 3 && cleanQuery.contains(t))
        }
        if (titleContains != null) return titleContains

        val queryTokens = cleanQuery.split(' ').filter { it.length >= 2 }
        if (queryTokens.isNotEmpty()) {
            val tokenBest = notes.maxByOrNull { note ->
                val hay = "${note.title} ${note.content}".lowercase()
                queryTokens.count { tok -> hay.contains(tok) }
            }
            if (tokenBest != null) {
                val hay = "${tokenBest.title} ${tokenBest.content}".lowercase()
                if (queryTokens.any { hay.contains(it) }) {
                    return tokenBest
                }
            }
        }

        val contentMatch = notes.firstOrNull { it.content.lowercase().contains(cleanQuery) }
        if (contentMatch != null) return contentMatch

        return if (fallbackToLatestIfAmbiguous && notes.size == 1) notes.first() else null
    }

    fun mergeUpdatedNoteContent(
        existingContent: String,
        incomingText: String,
        append: Boolean
    ): String {
        val cleanIncoming = incomingText.trim()
        if (!append) return cleanIncoming
        val existing = existingContent.trim()
        if (existing.isEmpty()) return cleanIncoming
        if (cleanIncoming.isEmpty()) return existing
        if (existing.endsWith(cleanIncoming, ignoreCase = true)) return existing
        return "$existing\n$cleanIncoming"
    }

    private fun cleanNoteReferenceQuery(raw: String?): String {
        val base = raw?.trim()?.lowercase().orEmpty()
            .replace(Regex("""^(?:my|the|that|this|existing|current)\s+"""), "")
            .replace(Regex("""\b(?:note|notes)\b"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (base in setOf("", "last", "latest", "recent", "current", "existing")) return ""
        return base
    }

    fun activeTasksOrdered(entries: List<NoteTaskEntity>): List<NoteTaskEntity> {
        return entries
            .filter { NoteTaskType.fromRaw(it.entryType) == NoteTaskType.TASK && !it.isCompleted }
            .sortedWith(compareBy<NoteTaskEntity> { it.position }.thenBy { it.createdAt })
    }

    fun allNotesOrdered(entries: List<NoteTaskEntity>): List<NoteTaskEntity> {
        return entries
            .filter { NoteTaskType.fromRaw(it.entryType) == NoteTaskType.NOTE }
            .sortedByDescending { it.updatedAt }
    }

    fun formatSingleTaskReply(entries: List<NoteTaskEntity>, indexOrLast: Int): String {
        val active = activeTasksOrdered(entries)
        if (active.isEmpty()) {
            return "You don't have any active tasks right now."
        }
        val resolved = resolveTaskByIndexOrQuery(entries, index = indexOrLast)
            ?: return if (active.size == 1) {
                "You only have one task right now: ${active[0].title}."
            } else {
                "You have ${active.size} active tasks, so there is no task number $indexOrLast. ${formatTaskListForVoice(entries)}"
            }

        val actualNumber = active.indexOf(resolved) + 1
        val detail = resolved.content.takeIf { it.isNotBlank() && !it.equals(resolved.title, ignoreCase = true) }
            ?.let { " — $it" }
            .orEmpty()
        val due = resolved.dueHint?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return "Your task number $actualNumber is ${resolved.title}$detail$due."
    }

    fun formatTaskListForVoice(entries: List<NoteTaskEntity>, maxItems: Int = 8): String {
        val active = activeTasksOrdered(entries)
        if (active.isEmpty()) {
            return "Your task list is currently clear."
        }
        val listed = active.take(maxItems).mapIndexed { idx, task ->
            "${idx + 1}. ${task.title}"
        }.joinToString(", ")
        val extra = if (active.size > maxItems) " (plus ${active.size - maxItems} more)" else ""
        return "You have ${active.size} active task${if (active.size == 1) "" else "s"}: $listed$extra."
    }

    fun formatNotesListForVoice(entries: List<NoteTaskEntity>, maxItems: Int = 5): String {
        val notes = allNotesOrdered(entries)
        if (notes.isEmpty()) {
            return "You don't have any saved notes in Nova yet."
        }
        val summary = notes.take(maxItems).mapIndexed { idx, note ->
            val snippet = note.content.take(70)
            if (snippet.isNotBlank() && !snippet.equals(note.title, ignoreCase = true)) {
                "${idx + 1}. ${note.title}: $snippet"
            } else {
                "${idx + 1}. ${note.title}"
            }
        }.joinToString("; ")
        return "You have ${notes.size} note${if (notes.size == 1) "" else "s"}: $summary."
    }

    fun parseDirectCommand(rawText: String): DirectNotesCommand? {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()

        // 1. Query ordinal task: "what is my third task", "what's task 2", "tell me my last task"
        val asksOrdinalTask = (lower.contains("task") || lower.contains("to-do") || lower.contains("todo")) &&
            (lower.startsWith("what") || lower.contains("what is") || lower.contains("what's") ||
                lower.contains("tell me") || lower.contains("read my") || lower.contains("check my"))
        if (asksOrdinalTask) {
            val idx = parseOrdinalIndex(lower)
            if (idx != null) {
                return DirectNotesCommand.GetTaskByIndex(idx)
            }
        }

        // 2. List all tasks / notes
        if (Regex("""^(?:nova\s+)?(?:what are|list|show|read|check)\s+my\s+(?:tasks|to-dos|todos|todo list|task list)\??$""").matches(lower)) {
            return DirectNotesCommand.ListActiveTasks
        }
        if (Regex("""^(?:nova\s+)?(?:what are|list|show|read|check)\s+my\s+notes\??$""").matches(lower)) {
            return DirectNotesCommand.ListNotes
        }

        // 2b. Append to existing note: "add eggs and milk to my shopping note", "append ... to my last note"
        val appendToNoteMatch = Regex(
            """^(?:nova\s+)?(?:append|add)\s+(.+?)\s+(?:to|into|onto)\s+(?:my\s+|the\s+)?(.+?\bnote\b(?:\s*#?\d+)?|\bnote\s+#?\d+)$""",
            RegexOption.IGNORE_CASE
        ).find(trimmed)
        if (appendToNoteMatch != null) {
            val incoming = appendToNoteMatch.groupValues[1].trim().removeSurrounding("\"").trim()
            val targetRef = appendToNoteMatch.groupValues[2].trim()
            if (incoming.isNotEmpty()) {
                val idx = parseOrdinalIndex(targetRef)
                val titleQuery = cleanNoteReferenceQuery(targetRef).takeIf { it.isNotEmpty() }
                return DirectNotesCommand.UpdateNote(
                    index = idx,
                    titleQuery = titleQuery,
                    newContent = incoming,
                    append = true
                )
            }
        }

        // 2c. Update/edit/change/replace existing note:
        // "update my shopping note with eggs", "edit my last note to say Mom is coming back",
        // "update note 2: pick up dry cleaning", "change my groceries note to buy apples"
        val updateNoteMatch = Regex(
            """^(?:nova\s+)?(?:update|edit|change|modify|replace|rewrite)\s+(?:my\s+|the\s+)?(.+?\bnote\b(?:\s*#?\d+)?|\bnote\s+#?\d+)\s*(?:with|to\s+say|to\s+be|to|:)\s*(.+)$""",
            RegexOption.IGNORE_CASE
        ).find(trimmed)
        if (updateNoteMatch != null) {
            val targetRef = updateNoteMatch.groupValues[1].trim()
            val incoming = updateNoteMatch.groupValues[2].trim().removeSurrounding("\"").trim()
            if (incoming.isNotEmpty()) {
                val idx = parseOrdinalIndex(targetRef)
                val titleQuery = cleanNoteReferenceQuery(targetRef).takeIf { it.isNotEmpty() }
                val isReplace = lower.startsWith("replace") || lower.startsWith("rewrite") || lower.startsWith("change")
                return DirectNotesCommand.UpdateNote(
                    index = idx,
                    titleQuery = titleQuery,
                    newContent = incoming,
                    append = !isReplace && lower.contains(" with ") && lower.contains("add")
                )
            }
        }

        // 2d. Delete note: "delete my shopping note", "remove note 2"
        val deleteNoteMatch = Regex(
            """^(?:nova\s+)?(?:delete|remove)\s+(?:my\s+|the\s+)?(.+?\bnote\b(?:\s*#?\d+)?|\bnote\s+#?\d+)$""",
            RegexOption.IGNORE_CASE
        ).find(trimmed)
        if (deleteNoteMatch != null) {
            val targetRef = deleteNoteMatch.groupValues[1].trim()
            return DirectNotesCommand.DeleteNote(
                index = parseOrdinalIndex(targetRef),
                query = cleanNoteReferenceQuery(targetRef).takeIf { it.isNotEmpty() }
            )
        }

        // 2e. Read specific note: "read my shopping note", "what's in my last note"
        val readNoteMatch = Regex(
            """^(?:nova\s+)?(?:read|open|show|what(?:'s| is)\s+in)\s+(?:my\s+|the\s+)?(.+?\bnote\b(?:\s*#?\d+)?|\bnote\s+#?\d+)\??$""",
            RegexOption.IGNORE_CASE
        ).find(trimmed)
        if (readNoteMatch != null) {
            val targetRef = readNoteMatch.groupValues[1].trim()
            return DirectNotesCommand.GetNote(
                index = parseOrdinalIndex(targetRef),
                query = cleanNoteReferenceQuery(targetRef).takeIf { it.isNotEmpty() }
            )
        }

        // 3. Complete task: "mark task 3 done", "complete my second task", "finish buying milk"
        val completeMatch = Regex("""^(?:nova\s+)?(?:mark|complete|finish|check off|done with)\s+(?:my\s+)?(.+?)(?:\s+(?:as\s+)?(?:done|completed|finished|complete))?$""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (completeMatch != null && (lower.contains("task") || lower.contains("done") || lower.contains("complete") || lower.contains("check off") || lower.contains("finish"))) {
            val target = completeMatch.groupValues[1].trim()
            val idx = if (target.contains("task") || parseOrdinalIndex(target) != null) parseOrdinalIndex(target) else null
            return DirectNotesCommand.CompleteTask(index = idx, query = target)
        }

        // 4. Delete task: "delete task 2", "remove my third task"
        val deleteMatch = Regex("""^(?:nova\s+)?(?:delete|remove)\s+(?:my\s+)?(.+)$""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (deleteMatch != null && lower.contains("task")) {
            val target = deleteMatch.groupValues[1].trim()
            val idx = parseOrdinalIndex(target)
            return DirectNotesCommand.DeleteTask(index = idx, query = target)
        }

        // 5. Add tasks: "add these to my tasks: buy milk, call Sam", "add prepare slides to my tasks"
        val addBatchPrefix = Regex("""^(?:nova\s+)?add\s+(?:these\s+)?(?:to\s+my\s+(?:tasks|to-do list|todo list|list)\s*:?\s*|tasks?\s*:?\s*)(.+)$""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (addBatchPrefix != null) {
            val items = splitBatchItems(addBatchPrefix.groupValues[1])
            if (items.isNotEmpty()) return DirectNotesCommand.AddTasks(items)
        }

        val addSuffix = Regex("""^(?:nova\s+)?add\s+(.+?)\s+to\s+(?:my\s+)?(?:tasks|to-do list|todo list|activities)$""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (addSuffix != null) {
            val rawItems = addSuffix.groupValues[1].removePrefix("these").trim().removePrefix(":").trim()
            val items = splitBatchItems(rawItems)
            if (items.isNotEmpty()) return DirectNotesCommand.AddTasks(items)
        }

        // 6. Save note: "take a note: ...", "add a note about ..."
        val noteMatch = Regex("""^(?:nova\s+)?(?:take|make|save|create|add)\s+(?:a\s+)?note(?:\s+(?:titled|called|about)\s+|\s*:?\s+)(.+)$""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (noteMatch != null) {
            val body = noteMatch.groupValues[1].trim()
            if (body.isNotEmpty()) {
                val title = body.split('.', '\n').firstOrNull()?.take(48)?.trim().orEmpty().ifEmpty { "Quick Note" }
                return DirectNotesCommand.SaveNote(title = title, content = body)
            }
        }

        // 7. Export/share to external notes app: "send my tasks to Google Keep"
        val shareMatch = Regex("""^(?:nova\s+)?(?:send|export|save|copy)\s+my\s+(?:tasks|notes|list)\s+to\s+(.+)$""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (shareMatch != null) {
            return DirectNotesCommand.ShareToExternalApp(appName = shareMatch.groupValues[1].trim(), query = null)
        }

        return null
    }
}
