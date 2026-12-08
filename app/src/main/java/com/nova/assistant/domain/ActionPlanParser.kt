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

    fun parse(rawModelOutput: String, originalInstruction: String = ""): ParsedAssistantReply {
        val match = actionBlockRegex.find(rawModelOutput)
        val cleanText = rawModelOutput
            .replace(actionBlockRegex, "")
            .trim()

        if (match == null) {
            return ParsedAssistantReply(
                spokenAndDisplayText = cleanText.ifBlank { "I'm ready whenever you are." },
                automationPlan = null
            )
        }

        val jsonPayload = match.groupValues.getOrNull(1)
            ?.trim()
            ?.removePrefix("```json")
            ?.removePrefix("```")
            ?.removeSuffix("```")
            ?.trim()
            .orEmpty()

        val parsedPlan = runCatching {
            json.decodeFromString<AutomationPlan>(jsonPayload)
        }.getOrNull()

        val guardedPlan = parsedPlan?.takeIf { it.steps.isNotEmpty() }?.let { plan ->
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
            guardedPlan?.summary ?: "I've prepared that action for you."
        }

        return ParsedAssistantReply(
            spokenAndDisplayText = displayText,
            automationPlan = guardedPlan
        )
    }
}
