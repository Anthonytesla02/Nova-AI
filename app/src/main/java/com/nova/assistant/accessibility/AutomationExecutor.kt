package com.nova.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.AutomationPlan
import com.nova.assistant.domain.ScrollDirection
import kotlinx.coroutines.delay

data class AutomationExecutionResult(
    val success: Boolean,
    val stepsExecuted: Int,
    val totalSteps: Int,
    val message: String,
    val screenSummary: String? = null
)

class AutomationExecutor(private val context: Context) {

    suspend fun executePlan(
        plan: AutomationPlan,
        onStepProgress: (stepIndex: Int, totalSteps: Int, description: String) -> Unit
    ): AutomationExecutionResult {
        val steps = plan.steps
        if (steps.isEmpty()) {
            return AutomationExecutionResult(
                success = false,
                stepsExecuted = 0,
                totalSteps = 0,
                message = "No executable automation steps were provided."
            )
        }

        val needsAccessibility = steps.any { it.action != AutomationActionType.OPEN_APP && it.action != AutomationActionType.WAIT }
        val accessibility = NovaAccessibilityService.instance
        if (needsAccessibility && accessibility == null) {
            return AutomationExecutionResult(
                success = false,
                stepsExecuted = 0,
                totalSteps = steps.size,
                message = "Nova Accessibility Service is not enabled yet. Enable it in Permissions to let Nova interact with app interfaces."
            )
        }

        var completedCount = 0
        var latestScreenSummary: String? = null

        for ((index, step) in steps.withIndex()) {
            val stepDesc = describeStep(step)
            onStepProgress(index + 1, steps.size, stepDesc)

            val activeService = NovaAccessibilityService.instance
            val ok = when (step.action) {
                AutomationActionType.OPEN_APP -> {
                    val resolved = InstalledAppsResolver.resolveApp(
                        context = context,
                        appName = step.appName,
                        packageHint = step.packageName
                    )
                    if (resolved == null) {
                        return AutomationExecutionResult(
                            success = false,
                            stepsExecuted = completedCount,
                            totalSteps = steps.size,
                            message = "Could not find an installed app matching \"${step.appName ?: step.packageName ?: "unknown"}\"."
                        )
                    }
                    runCatching {
                        context.startActivity(resolved.launchIntent)
                        true
                    }.getOrElse { false }
                }

                AutomationActionType.FIND_AND_CLICK -> {
                    activeService?.findAndClick(
                        targetText = step.targetText,
                        targetDescription = step.targetDescription,
                        targetViewId = step.targetViewId
                    ) ?: false
                }

                AutomationActionType.FIND_AND_INPUT -> {
                    val textToType = step.inputText.orEmpty()
                    if (textToType.isEmpty()) {
                        false
                    } else {
                        activeService?.findAndInputText(
                            targetText = step.targetText,
                            targetDescription = step.targetDescription,
                            targetViewId = step.targetViewId,
                            inputText = textToType
                        ) ?: false
                    }
                }

                AutomationActionType.SUBMIT_SEARCH -> {
                    activeService?.submitCurrentInput() ?: false
                }

                AutomationActionType.SCROLL -> {
                    activeService?.performScroll(step.direction ?: ScrollDirection.DOWN) ?: false
                }

                AutomationActionType.SWIPE -> {
                    activeService?.performSwipeGesture(step.direction ?: ScrollDirection.DOWN) ?: false
                }

                AutomationActionType.PRESS_BACK -> {
                    activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) ?: false
                }

                AutomationActionType.PRESS_HOME -> {
                    activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) ?: false
                }

                AutomationActionType.WAIT -> true

                AutomationActionType.READ_SCREEN -> {
                    val summary = activeService?.inspectActiveScreenSummary()
                    latestScreenSummary = summary
                    !summary.isNullOrBlank()
                }
            }

            if (!ok) {
                return AutomationExecutionResult(
                    success = false,
                    stepsExecuted = completedCount,
                    totalSteps = steps.size,
                    message = "Stopped at step ${index + 1}/${steps.size} ($stepDesc). The target control wasn't available on screen."
                )
            }

            completedCount++
            if (step.delayMs > 0L && index < steps.lastIndex) {
                delay(step.delayMs.coerceIn(150L, 4000L))
            }
        }

        return AutomationExecutionResult(
            success = true,
            stepsExecuted = completedCount,
            totalSteps = steps.size,
            message = latestScreenSummary?.let { "Screen read complete:\n$it" }
                ?: "Completed: ${plan.summary}",
            screenSummary = latestScreenSummary
        )
    }

    private fun describeStep(step: com.nova.assistant.domain.AutomationStep): String {
        return when (step.action) {
            AutomationActionType.OPEN_APP -> "Opening ${step.appName ?: step.packageName ?: "app"}"
            AutomationActionType.FIND_AND_CLICK -> "Tapping ${step.targetText ?: step.targetDescription ?: "element"}"
            AutomationActionType.FIND_AND_INPUT -> "Typing \"${step.inputText.orEmpty()}\""
            AutomationActionType.SUBMIT_SEARCH -> "Submitting search"
            AutomationActionType.SCROLL -> "Scrolling ${step.direction?.name?.lowercase() ?: "down"}"
            AutomationActionType.SWIPE -> "Swiping ${step.direction?.name?.lowercase() ?: "down"}"
            AutomationActionType.PRESS_BACK -> "Navigating back"
            AutomationActionType.PRESS_HOME -> "Going home"
            AutomationActionType.WAIT -> "Waiting for UI"
            AutomationActionType.READ_SCREEN -> "Inspecting screen"
        }
    }
}
