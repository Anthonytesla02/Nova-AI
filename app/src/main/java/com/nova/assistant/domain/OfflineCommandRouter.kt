package com.nova.assistant.domain

object OfflineCommandRouter {

    private val openAndSearchRegex = Regex(
        pattern = "^(?:nova[,\\s]+)?open\\s+([a-zA-Z0-9 .+_-]+?)\\s+and\\s+search(?:\\s+for)?\\s+(.+)$",
        option = RegexOption.IGNORE_CASE
    )
    private val openAppRegex = Regex(
        pattern = "^(?:nova[,\\s]+)?(?:open|launch|start)\\s+([a-zA-Z0-9 .+_-]+)$",
        option = RegexOption.IGNORE_CASE
    )
    private val searchRegex = Regex(
        pattern = "^(?:nova[,\\s]+)?search(?:\\s+for)?\\s+(.+)$",
        option = RegexOption.IGNORE_CASE
    )
    private val tapRegex = Regex(
        pattern = "^(?:nova[,\\s]+)?(?:tap|click|press)\\s+(.+)$",
        option = RegexOption.IGNORE_CASE
    )

    fun route(rawInput: String): ParsedAssistantReply? {
        val text = rawInput.trim()
        if (text.isBlank()) return null
        val lower = text.lowercase()

        openAndSearchRegex.find(text)?.let { match ->
            val appName = match.groupValues[1].trim()
            val query = match.groupValues[2].trim()
            val plan = AutomationPlan(
                summary = "Open $appName and search for \"$query\"",
                steps = listOf(
                    AutomationStep(
                        action = AutomationActionType.OPEN_APP,
                        appName = appName,
                        delayMs = 1500L
                    ),
                    AutomationStep(
                        action = AutomationActionType.FIND_AND_INPUT,
                        targetDescription = "Search",
                        targetText = "Search",
                        inputText = query,
                        delayMs = 700L
                    ),
                    AutomationStep(
                        action = AutomationActionType.SUBMIT_SEARCH,
                        delayMs = 600L
                    )
                )
            )
            return ParsedAssistantReply(
                spokenAndDisplayText = "I'm offline, so I'll handle that locally: opening $appName and searching for \"$query\".",
                automationPlan = plan
            )
        }

        if (lower.contains("scroll down")) {
            return ParsedAssistantReply(
                spokenAndDisplayText = "Scrolling down.",
                automationPlan = AutomationPlan(
                    summary = "Scroll down",
                    steps = listOf(
                        AutomationStep(
                            action = AutomationActionType.SCROLL,
                            direction = ScrollDirection.DOWN,
                            delayMs = 400L
                        )
                    )
                )
            )
        }

        if (lower.contains("scroll up")) {
            return ParsedAssistantReply(
                spokenAndDisplayText = "Scrolling up.",
                automationPlan = AutomationPlan(
                    summary = "Scroll up",
                    steps = listOf(
                        AutomationStep(
                            action = AutomationActionType.SCROLL,
                            direction = ScrollDirection.UP,
                            delayMs = 400L
                        )
                    )
                )
            )
        }

        if (lower == "go back" || lower == "back" || lower == "nova go back") {
            return ParsedAssistantReply(
                spokenAndDisplayText = "Going back.",
                automationPlan = AutomationPlan(
                    summary = "Navigate back",
                    steps = listOf(AutomationStep(action = AutomationActionType.PRESS_BACK))
                )
            )
        }

        if (lower == "go home" || lower == "home" || lower == "nova go home") {
            return ParsedAssistantReply(
                spokenAndDisplayText = "Going to the home screen.",
                automationPlan = AutomationPlan(
                    summary = "Navigate home",
                    steps = listOf(AutomationStep(action = AutomationActionType.PRESS_HOME))
                )
            )
        }

        if (lower.contains("read screen") || lower.contains("what's on my screen") || lower.contains("what is on screen")) {
            return ParsedAssistantReply(
                spokenAndDisplayText = "Reading the active screen elements.",
                automationPlan = AutomationPlan(
                    summary = "Inspect active screen",
                    steps = listOf(AutomationStep(action = AutomationActionType.READ_SCREEN))
                )
            )
        }

        openAppRegex.find(text)?.let { match ->
            val appName = match.groupValues[1].trim()
            return ParsedAssistantReply(
                spokenAndDisplayText = "Opening $appName locally.",
                automationPlan = AutomationPlan(
                    summary = "Open $appName",
                    steps = listOf(
                        AutomationStep(
                            action = AutomationActionType.OPEN_APP,
                            appName = appName,
                            delayMs = 1000L
                        )
                    )
                )
            )
        }

        searchRegex.find(text)?.let { match ->
            val query = match.groupValues[1].trim()
            return ParsedAssistantReply(
                spokenAndDisplayText = "Searching on screen for \"$query\".",
                automationPlan = AutomationPlan(
                    summary = "Search on current screen for \"$query\"",
                    steps = listOf(
                        AutomationStep(
                            action = AutomationActionType.FIND_AND_INPUT,
                            targetDescription = "Search",
                            targetText = "Search",
                            inputText = query,
                            delayMs = 600L
                        ),
                        AutomationStep(
                            action = AutomationActionType.SUBMIT_SEARCH,
                            delayMs = 500L
                        )
                    )
                )
            )
        }

        tapRegex.find(text)?.let { match ->
            val target = match.groupValues[1].trim()
            val plan = AutomationPlan(
                summary = "Tap \"$target\"",
                steps = listOf(
                    AutomationStep(
                        action = AutomationActionType.FIND_AND_CLICK,
                        targetText = target,
                        targetDescription = target
                    )
                )
            )
            val (sensitive, reason) = SensitiveActionGuard.evaluate(text, plan)
            return ParsedAssistantReply(
                spokenAndDisplayText = if (sensitive) reason!! else "Tapping \"$target\".",
                automationPlan = plan.copy(requiresConfirmation = sensitive, confirmationPrompt = reason)
            )
        }

        return null
    }
}
