package com.nova.assistant.domain

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

object WorkflowSerializer {

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    fun encodeDefinition(definition: WorkflowDefinition): String {
        return json.encodeToString(definition)
    }

    fun decodeDefinition(rawJson: String): WorkflowDefinition {
        return runCatching {
            json.decodeFromString<WorkflowDefinition>(rawJson)
        }.getOrElse { WorkflowDefinition() }
    }

    fun encodeStepLogs(logs: List<StepExecutionLogEntry>): String {
        return json.encodeToString(logs)
    }

    fun decodeStepLogs(rawJson: String): List<StepExecutionLogEntry> {
        return runCatching {
            json.decodeFromString<List<StepExecutionLogEntry>>(rawJson)
        }.getOrElse { emptyList() }
    }

    fun encodeParams(params: Map<String, String>): String {
        return json.encodeToString(params)
    }

    fun decodeParams(rawJson: String): Map<String, String> {
        return runCatching {
            json.decodeFromString<Map<String, String>>(rawJson)
        }.getOrElse { emptyMap() }
    }

    fun resolveStepInput(step: WorkflowStep, paramValues: Map<String, String>): String {
        val rawTemplate = step.inputText.orEmpty()
        var resolved = rawTemplate
        paramValues.forEach { (key, value) ->
            resolved = resolved.replace("{{$key}}", value)
        }
        if (!step.parameterKey.isNullOrBlank()) {
            val overrideVal = paramValues[step.parameterKey]
            if (!overrideVal.isNullOrBlank()) {
                return overrideVal
            }
        }
        return resolved
    }

    fun buildFallbackWorkflowFromDemonstration(
        interactions: List<DemonstratedInteraction>
    ): Pair<String, WorkflowDefinition> {
        val primaryApp = interactions.firstOrNull { !it.appName.isNullOrBlank() }?.appName
            ?: interactions.firstOrNull { !it.packageName.isNullOrBlank() }?.packageName?.substringAfterLast('.')
            ?: "App"

        val parameters = mutableListOf<WorkflowParameter>()
        val steps = interactions.mapIndexed { idx, item ->
            var inputText = item.inputValue
            var paramKey: String? = null

            if (item.action == AutomationActionType.FIND_AND_INPUT && item.isParameterCandidate) {
                val key = item.suggestedParamKey ?: "input_${parameters.size + 1}"
                paramKey = key
                val label = item.elementDescription
                    ?: item.elementText
                    ?: "Input ${parameters.size + 1}"
                if (parameters.none { it.key == key }) {
                    parameters += WorkflowParameter(
                        key = key,
                        label = label.take(36),
                        defaultValue = item.inputValue.orEmpty(),
                        required = true
                    )
                }
                inputText = "{{$key}}"
            }

            WorkflowStep(
                id = UUID.randomUUID().toString(),
                action = item.action,
                appName = item.appName,
                packageName = item.packageName,
                targetText = item.elementText,
                targetDescription = item.elementDescription,
                targetViewId = item.viewId,
                targetClassName = item.className,
                boundsHint = item.boundsHint,
                inputText = inputText,
                parameterKey = paramKey,
                direction = item.direction,
                delayMs = if (item.action == AutomationActionType.OPEN_APP) 1400L else 700L,
                screenStateHint = item.screenStateSummary?.take(120),
                requiresConfirmation = false
            )
        }

        val suggestedName = "$primaryApp Workflow"
        val purpose = buildString {
            append("Automates ${steps.size} recorded step(s)")
            if (primaryApp.isNotBlank()) append(" in $primaryApp")
            if (parameters.isNotEmpty()) {
                append(" with ${parameters.size} reusable parameter(s)")
            }
            append(".")
        }

        val triggers = listOf(
            "run $suggestedName".lowercase(),
            "$primaryApp routine".lowercase()
        )

        val sensitive = steps.any { step ->
            val combined = "${step.targetText.orEmpty()} ${step.targetDescription.orEmpty()}".lowercase()
            combined.contains("send") || combined.contains("pay") || combined.contains("delete") || combined.contains("submit")
        }

        return suggestedName to WorkflowDefinition(
            purpose = purpose,
            triggerPhrases = triggers,
            parameters = parameters,
            steps = steps,
            requiresConfirmation = sensitive
        )
    }
}
