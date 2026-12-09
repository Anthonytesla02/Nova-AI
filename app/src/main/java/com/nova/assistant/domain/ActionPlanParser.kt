package com.nova.assistant.domain

import kotlinx.serialization.json.Json

object SensitiveActionGuard {

    private val sensitiveKeywords = listOf(
        "pay", "payment", "purchase", "buy", "checkout", "transfer", "send money",
        "wire", "bank", "delete", "erase", "remove", "uninstall", "factory reset",
        "reset device", "format", "send message", "send email", "send sms",
        "post publicly", "publish", "password", "pin code", "biometric",
        "security settings", "call ", "dial "
    )

    fun evaluate(instruction: String, plan: AutomationPlan): Pair<Boolean, String?> {
        if (plan.requiresConfirmation) {
            val prompt = plan.confirmationPrompt?.takeIf { it.isNotBlank() }
                ?: "This action may modify data or trigger an external action. Do you want me to proceed?"
            return true to prompt
        }

        val haystack = buildString {
            append(instruction.lowercase())
            append(' ')
            append(plan.summary.lowercase())
            plan.steps.forEach { step ->
                append(' ')
                append(step.targetText.orEmpty().lowercase())
                append(' ')
                append(step.targetDescription.orEmpty().lowercase())
                append(' ')
                append(step.inputText.orEmpty().lowercase())
            }
        }

        val matched = sensitiveKeywords.firstOrNull { keyword -> haystack.contains(keyword) }
        return if (matched != null) {
            true to "Nova detected a potentially sensitive action (\"$matched\"). Please confirm before I execute: ${plan.summary}"
        } else {
            false to null
        }
    }
}

object ActionPlanParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val actionBlockRegex = Regex(
        pattern = "<nova_action>\\s*([\\s\\S]*?)\\s*</nova_action>",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val planBlockRegex = Regex(
        pattern = "<nova_plan>\\s*([\\s\\S]*?)\\s*</nova_plan>",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    fun parse(rawModelOutput: String, originalInstruction: String = ""): ParsedAssistantReply {
        val (withoutMemories, memorySignals) = MemoryContextBuilder.extractMemorySignals(rawModelOutput)

        val planMatch = planBlockRegex.find(withoutMemories)
        val withoutPlan = withoutMemories.replace(planBlockRegex, "").trim()

        val actionMatch = actionBlockRegex.find(withoutPlan)
        val cleanText = withoutPlan.replace(actionBlockRegex, "").trim()

        val parsedTaskPlan = planMatch?.groupValues?.getOrNull(1)
            ?.let(::stripCodeFence)
            ?.takeIf { it.isNotEmpty() }
            ?.let { payload ->
                runCatching { json.decodeFromString<TaskPlan>(payload) }.getOrNull()
            }
            ?.takeIf { it.stages.isNotEmpty() }
            ?.let { plan -> evaluateTaskPlanSafety(originalInstruction, plan) }

        val parsedActionPlan = actionMatch?.groupValues?.getOrNull(1)
            ?.let(::stripCodeFence)
            ?.takeIf { it.isNotEmpty() }
            ?.let { payload ->
                runCatching { json.decodeFromString<AutomationPlan>(payload) }.getOrNull()
            }
            ?.takeIf { it.steps.isNotEmpty() }
            ?.let { plan ->
                val (requiresConfirm, reason) = SensitiveActionGuard.evaluate(originalInstruction, plan)
                if (requiresConfirm) {
                    plan.copy(
                        requiresConfirmation = true,
                        confirmationPrompt = reason ?: plan.confirmationPrompt
                    )
                } else {
                    plan
                }
            }

        val displayText = cleanText.ifBlank {
            parsedTaskPlan?.explanation?.takeIf { it.isNotBlank() }
                ?: parsedTaskPlan?.summary
                ?: parsedActionPlan?.summary
                ?: "I'm ready whenever you are."
        }

        return ParsedAssistantReply(
            spokenAndDisplayText = displayText,
            automationPlan = if (parsedTaskPlan == null) parsedActionPlan else null,
            taskPlan = parsedTaskPlan,
            memorySignals = memorySignals
        )
    }

    private fun stripCodeFence(raw: String): String {
        return raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }

    private fun evaluateTaskPlanSafety(instruction: String, plan: TaskPlan): TaskPlan {
        // Note: PREPARE_EMAIL handles its own explicit interactive approval card right before
        // opening the mail client, whereas standalone destructive UI steps still trigger upfront confirmation.
        val hasDirectSensitiveUiStep = plan.stages
            .filter { it.type == TaskStageType.UI_AUTOMATION }
            .any { stage ->
                val dummyPlan = AutomationPlan(summary = stage.explanation.ifBlank { plan.summary }, steps = stage.uiSteps)
                SensitiveActionGuard.evaluate(instruction, dummyPlan).first
            }

        return if (hasDirectSensitiveUiStep && !plan.requiresConfirmation) {
            plan.copy(
                requiresConfirmation = true,
                confirmationPrompt = plan.confirmationPrompt
                    ?: "This multi-step plan contains sensitive UI interactions. Confirm before Nova runs: ${plan.summary}"
            )
        } else {
            plan
        }
    }
}
