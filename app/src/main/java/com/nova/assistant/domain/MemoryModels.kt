package com.nova.assistant.domain

import kotlinx.serialization.Serializable

enum class MemoryCategory(
    val displayName: String,
    val shortLabel: String,
    val description: String
) {
    USER_PREFERENCE(
        displayName = "User Preferences",
        shortLabel = "Preferences",
        description = "Preferred tone, apps, formatting styles, and habits."
    ),
    PERSONAL_CONTEXT(
        displayName = "Personal Context",
        shortLabel = "Personal",
        description = "Key personal details, contacts, and active projects."
    ),
    FREQUENT_APP(
        displayName = "Frequently Used Apps",
        shortLabel = "Frequent Apps",
        description = "Applications you launch and automate most often."
    ),
    PREVIOUS_TASK(
        displayName = "Previous Tasks",
        shortLabel = "Past Tasks",
        description = "Recent workflows and multi-step requests Nova completed."
    ),
    SAVED_WORKFLOW(
        displayName = "Saved Workflows",
        shortLabel = "Workflows",
        description = "Learned demonstrations and reusable skills available to Nova."
    ),
    CONVERSATION_CONTEXT(
        displayName = "Conversation Context",
        shortLabel = "Conversations",
        description = "Important topics and ongoing threads across conversations."
    );

    companion object {
        fun fromRaw(raw: String?): MemoryCategory {
            val cleaned = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_').orEmpty()
            return entries.firstOrNull {
                it.name == cleaned ||
                    it.displayName.uppercase().replace(' ', '_') == cleaned ||
                    it.shortLabel.uppercase().replace(' ', '_') == cleaned
            } ?: when {
                cleaned.contains("PREF") -> USER_PREFERENCE
                cleaned.contains("PERSONAL") -> PERSONAL_CONTEXT
                cleaned.contains("APP") -> FREQUENT_APP
                cleaned.contains("TASK") -> PREVIOUS_TASK
                cleaned.contains("WORKFLOW") || cleaned.contains("SKILL") -> SAVED_WORKFLOW
                else -> CONVERSATION_CONTEXT
            }
        }
    }
}

@Serializable
data class MemorySignal(
    val category: String = MemoryCategory.CONVERSATION_CONTEXT.name,
    val title: String = "",
    val content: String = "",
    val importance: Int = 3
)
