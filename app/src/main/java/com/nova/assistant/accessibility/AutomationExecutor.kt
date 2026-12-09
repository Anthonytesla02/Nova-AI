package com.nova.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.AutomationPlan
import com.nova.assistant.domain.AutomationStep
import com.nova.assistant.domain.ScrollDirection
import kotlinx.coroutines.delay

data class AutomationExecutionResult(
    val success: Boolean,
    val stepsExecuted: Int,
    val totalSteps: Int,
    val message: String,
    val screenSummary: String? = null,
    val adaptedRecoveryUsed: Boolean = false
)

class AutomationExecutor(private val context: Context) {

    suspend fun executePlan(
        plan: AutomationPlan,
        onStepProgress: (stepIndex: Int, totalSteps: Int, description: String) -> Unit,
        onAdaptFailedStep: (suspend (step: AutomationStep, failureReason: String, screenSummary: String?) -> List<AutomationStep>?)? = null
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
                message = "Nova Accessibility Service is not enabled yet. Enable it in Setup to let Nova interact with app interfaces."
            )
        }

        var completedCount = 0
        var latestScreenSummary: String? = null
        var adaptedRecoveryUsed = false

        for ((index, step) in steps.withIndex()) {
            val stepDesc = describeStep(step)
            onStepProgress(index + 1, steps.size, stepDesc)

            val (initialOk, openAppError, capturedSummary) = executeSingleStep(step)
            if (capturedSummary != null) {
                latestScreenSummary = capturedSummary
            }
            if (openAppError != null) {
                return AutomationExecutionResult(
                    success = false,
                    stepsExecuted = completedCount,
                    totalSteps = steps.size,
                    message = openAppError,
                    screenSummary = latestScreenSummary,
                    adaptedRecoveryUsed = adaptedRecoveryUsed
                )
            }

            var ok = initialOk

            // Safe scroll recovery if a UI target is slightly off-screen
            if (!ok && (step.action == AutomationActionType.FIND_AND_CLICK || step.action == AutomationActionType.FIND_AND_INPUT)) {
                NovaAccessibilityService.instance?.performScroll(ScrollDirection.DOWN)
                delay(450L)
                ok = executeSingleStep(step).first
            }

            // Adaptive AI recovery if interface changed and recovery callback is available
            if (!ok && onAdaptFailedStep != null) {
                val activeScreen = NovaAccessibilityService.instance?.inspectActiveScreenSummary(maxItems = 24)
                onStepProgress(index + 1, steps.size, "Screen layout changed — adapting \"$stepDesc\"...")
                val replacementSteps = onAdaptFailedStep(
                    step,
                    "Target control wasn't found during $stepDesc",
                    activeScreen
                )
                if (!replacementSteps.isNullOrEmpty()) {
                    var adaptedAllOk = true
                    for (adaptedStep in replacementSteps) {
                        val (adaptedOk, _, adaptedScreen) = executeSingleStep(adaptedStep)
                        if (adaptedScreen != null) latestScreenSummary = adaptedScreen
                        if (!adaptedOk) {
                            adaptedAllOk = false
                            break
                        }
                        if (adaptedStep.delayMs > 0L) {
                            delay(adaptedStep.delayMs.coerceIn(150L, 2500L))
                        }
                    }
                    if (adaptedAllOk) {
                        ok = true
                        adaptedRecoveryUsed = true
                    }
                }
            }

            if (!ok) {
                return AutomationExecutionResult(
                    success = false,
                    stepsExecuted = completedCount,
                    totalSteps = steps.size,
                    message = "Stopped at step ${index + 1}/${steps.size} ($stepDesc). The target control wasn't available on screen.",
                    screenSummary = latestScreenSummary,
                    adaptedRecoveryUsed = adaptedRecoveryUsed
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
                ?: if (adaptedRecoveryUsed) {
                    "Completed: ${plan.summary} (adapted to updated screen layout)."
                } else {
                    "Completed: ${plan.summary}"
                },
            screenSummary = latestScreenSummary,
            adaptedRecoveryUsed = adaptedRecoveryUsed
        )
    }

    private suspend fun executeSingleStep(step: AutomationStep): Triple<Boolean, String?, String?> {
        val activeService = NovaAccessibilityService.instance
        var capturedScreen: String? = null
        val ok = when (step.action) {
            AutomationActionType.OPEN_APP -> {
                val resolved = InstalledAppsResolver.resolveApp(
                    context = context,
                    appName = step.appName,
                    packageHint = step.packageName
                )
                if (resolved == null) {
                    return Triple(
                        false,
                        "Could not find an installed app matching \"${step.appName ?: step.packageName ?: "unknown"}\".",
                        null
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

            AutomationActionType.SUBMIT_SEARCH -> activeService?.submitCurrentInput() ?: false
            AutomationActionType.SCROLL -> activeService?.performScroll(step.direction ?: ScrollDirection.DOWN) ?: false
            AutomationActionType.SWIPE -> activeService?.performSwipeGesture(step.direction ?: ScrollDirection.DOWN) ?: false
            AutomationActionType.PRESS_BACK -> activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) ?: false
            AutomationActionType.PRESS_HOME -> activeService?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) ?: false
            AutomationActionType.WAIT -> {
                delay(step.delayMs.coerceIn(150L, 4000L))
                true
            }
            AutomationActionType.READ_SCREEN -> {
                val summary = activeService?.inspectActiveScreenSummary()
                capturedScreen = summary
                !summary.isNullOrBlank()
            }
        }
        return Triple(ok, null, capturedScreen)
    }

    private fun describeStep(step: AutomationStep): String {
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
